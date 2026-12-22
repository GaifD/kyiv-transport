"""Проверка refine.py на игрушечном городе: сетка улиц 200×200 м.  python3 tools/test_refine.py"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import refine as R

X0, Y0 = R.xy(50.45, 30.52)
N = 12


def at(x, y):
    return X0 + x, Y0 + y


def city():
    nodes = {i * 100 + j: at(i * 200, (j - 1) * 200) for i in range(N) for j in range(N)}
    ways = [{"id": i, "nodes": [i * 100 + j for j in range(N)], "tags": {"highway": "secondary"}} for i in range(N)]
    ways += [{"id": 100 + j, "nodes": [i * 100 + j for i in range(N)], "tags": {"highway": "secondary"}} for j in range(N)]
    return R.Net(ways, nodes, set(), False)


def stop(name, x, y, **t):
    la, lo = R.ll(at(x, y))
    return {"type": "node", "lat": la, "lon": lo, "tags": {"highway": "bus_stop", "name": name, **t}}


net = city()
# Грубая линия: на восток по нижней улице, потом на север; угол срезан.
line = net.match([at(0, 3), at(700, -4), at(1500, 5), at(1597, 700), at(1604, 1500)])
L = R.Line(line)
assert abs(L.m[-1] - 3100) < 15, L.m[-1]
assert L.dist(at(1600, 0))[0] < 1, "угол должен быть пройден по улицам"

stops = R.load_stops([
    stop("Перша", 100, -8),                       # справа по ходу на восток
    stop("Перша", 100, 8),                        # другая сторона улицы
    stop("вул. Друга", 900, -8),
    stop("Друга вулиця", 905, 0, public_transport="stop_position", highway=""),  # дубль на дороге
    stop("Поперечна", 408, -25),                  # на поперечной улице у перекрёстка
    stop("Третя", 1610, 900),                     # справа по ходу на север
    stop("Далека", 900, -120),
    stop("За поворотом", 1700, -8),               # улица та же, но маршрут уже свернул
    stop("", 500, -8),                            # без названия и без соседа
])
index = R.Grid()
for i, s in enumerate(stops):
    index.add(s["p"], s["p"], i)
got = [g[1] for g in R.stops_along(L, stops, index, net, 3)]
assert got == ["Перша", "вул. Друга", "Третя"], got
# Обратно — другая сторона.
back = R.Line(line[::-1])
assert [g[1] for g in R.stops_along(back, stops, index, net, 3)] == ["Друга вулиця", "Перша"]

# Одностороннее движение: по встречной ехать нельзя.
nodes = {1: at(0, 0), 2: at(500, 0), 3: at(500, 60), 4: at(0, 60)}
ow = R.Net([{"id": 1, "nodes": [1, 2], "tags": {"highway": "primary", "oneway": "yes"}},
            {"id": 2, "nodes": [3, 4], "tags": {"highway": "primary", "oneway": "yes"}},
            {"id": 3, "nodes": [2, 3], "tags": {"highway": "primary"}}], nodes, set(), False)
m = ow.match([at(480, 25), at(20, 25)])
assert m[-1][1] > Y0 + 55, m

# Против одностороннего: строгий граф отказывается, запасной справляется.
two = [{"id": 1, "nodes": [2, 1], "tags": {"highway": "primary", "oneway": "yes"}}]
assert R.Net(two, nodes, set(), False).match([at(5, 0), at(250, 0), at(495, 0)]) is None
assert R.Net(two, nodes, set(), False, loose=True).match([at(5, 0), at(250, 0), at(495, 0)])

# Одна точка у дороги, с которой не съехать, не должна губить весь маршрут.
nodes2 = {**{i: at(i * 300, 0) for i in range(8)}, 90: at(1000, 90), 91: at(1100, 90)}
island = R.Net([{"id": 1, "nodes": list(range(8)), "tags": {"highway": "primary"}},
                {"id": 2, "nodes": [90, 91], "tags": {"highway": "primary"}}], nodes2, set(), False)
m = island.match([at(5, 0), at(600, 3), at(1050, 88), at(1500, 0), at(2090, 0)])
assert m and abs(R.Line(m).m[-1] - 2085) < 10, m
print("ok")
