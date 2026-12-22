"""
Доводит данные маршрутов до ума. В городском GTFS у большинства маршрутов только 3–6 контрольных точек
и грубая линия, срезающая повороты. Здесь:
  1. грубые линии притягиваются к улицам и рельсам OpenStreetMap (map matching: Витерби + Дейкстра);
  2. остановки берутся из OSM — все, что стоят вдоль линии по ходу движения, справа от неё.

Запуск отдельно (доработать уже собранный файл):  python3 tools/refine.py
"""
import collections
import gzip
import heapq
import json
import math
import os
import re
import sys
import time
import urllib.parse
import urllib.request

ASSET = "app/src/main/assets/routes.bin"
OVERPASS = ["https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter", "https://maps.mail.ru/osm/tools/overpass/api/interpreter"]
MX, MY = 70_913.0, 111_320.0
CELL = 100.0


def xy(lat, lon):
    return lon * MX, lat * MY


def ll(p):
    return p[1] / MY, p[0] / MX


# ───────────── polyline ─────────────
def decode(s):
    out, i, lat, lon = [], 0, 0, 0
    while i < len(s):
        v = []
        for _ in range(2):
            sh = r = 0
            while True:
                b = ord(s[i]) - 63
                i += 1
                r |= (b & 31) << sh
                sh += 5
                if b < 32:
                    break
            v.append(~(r >> 1) if r & 1 else r >> 1)
        lat += v[0]
        lon += v[1]
        out.append((lat / 1e5, lon / 1e5))
    return out


def project(p, a, b):
    """Расстояние до отрезка, доля вдоль него и насколько точка выходит за его концы (м)."""
    dx, dy = b[0] - a[0], b[1] - a[1]
    l2 = dx * dx + dy * dy
    raw = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / l2 if l2 else 0.0
    t = min(1.0, max(0.0, raw))
    over = abs(raw - t) * math.sqrt(l2)
    return math.hypot(p[0] - a[0] - t * dx, p[1] - a[1] - t * dy), t, over


class Grid:
    def __init__(self):
        self.g = collections.defaultdict(set)

    def add(self, a, b, item):
        n = max(1, int(math.dist(a, b) / (CELL / 2)) + 1)
        for i in range(n + 1):
            x, y = a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n
            self.g[(int(x // CELL), int(y // CELL))].add(item)

    def near(self, p):
        cx, cy = int(p[0] // CELL), int(p[1] // CELL)
        out = set()
        for i in (-1, 0, 1):
            for j in (-1, 0, 1):
                out |= self.g.get((cx + i, cy + j), set())
        return out


# ───────────── OSM ─────────────
def overpass(q, log):
    last = None
    for url in OVERPASS:
        for attempt in range(2):
            try:
                req = urllib.request.Request(url, data=urllib.parse.urlencode({"data": q}).encode(),
                                             headers={"User-Agent": "transit-route-data-build/1.0"})
                t = time.time()
                with urllib.request.urlopen(req, timeout=320) as r:
                    raw = r.read()
                j = json.loads(raw)
                if j.get("remark", "").startswith("runtime error"):
                    raise RuntimeError(j["remark"])
                log(f"OSM: {len(raw) // 1024} КБ за {time.time() - t:.0f} с")
                return j["elements"]
            except Exception as e:
                last = e
                log(f"OSM: {url} попытка {attempt + 1}: {e}")
                time.sleep(10)
    raise RuntimeError(f"OSM недоступен: {last}")


def fetch(bbox, log):
    b = ",".join(f"{v:.4f}" for v in bbox)
    roads = overpass(f"""[out:json][timeout:300][bbox:{b}];
relation["type"="route"]["route"~"^(tram|light_rail|trolleybus|bus)$"]->.r;
way(r.r)[highway]->.t;
(.t; way["highway"~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|busway|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"];
 way["railway"~"^(tram|light_rail)$"];)->.w;
.w out body qt;
node(w.w); out skel qt;
.t out ids;""", log)
    stops = overpass(f"""[out:json][timeout:200][bbox:{b}];
(node["highway"="bus_stop"]; nwr["public_transport"="platform"]; nwr["railway"="platform"]["tram"="yes"];
 node["public_transport"="stop_position"]["train"!="yes"]["subway"!="yes"]; node["railway"="tram_stop"];
 node["railway"~"^(station|halt|stop)$"]["station"="light_rail"]; node["railway"~"^(station|halt|stop)$"]["light_rail"="yes"];);
out center tags qt;""", log)
    return roads, stops


class Net:
    """Граф улиц (или трамвайных путей)."""

    COST = {"residential": 1.5, "living_street": 1.8, "unclassified": 1.3, "service": 1.6}

    def __init__(self, ways, nodes, transit, tram, loose=False):
        """loose — запасной вариант: против одностороннего движения можно, но дорого (в OSM бывают ошибки и разрывы)."""
        self.adj = collections.defaultdict(list)
        self.pos = nodes
        self.grid = Grid()
        for w in ways:
            t = w.get("tags", {})
            if tram != (t.get("railway") in ("tram", "light_rail")):
                continue
            ow = t.get("oneway")
            if ow is None and (t.get("junction") == "roundabout" or t.get("highway") == "motorway"):
                ow = "yes"
            if any(t.get(k) == "no" for k in ("oneway:psv", "oneway:bus")) or \
                    any("opposite" in t.get(k, "") for k in ("busway", "busway:left", "busway:right")):
                ow = "no"
            f = self.COST.get(t.get("highway"), 1.1) if w["id"] not in transit else 1.0
            for a, c in zip(w["nodes"], w["nodes"][1:]):
                if a not in nodes or c not in nodes or a == c:
                    continue
                d = math.dist(nodes[a], nodes[c])
                for u, v, ok in ((a, c, ow != "-1"), (c, a, ow not in ("yes", "1", "true"))):
                    if ok or loose:
                        g = f if ok else f * 4
                        self.adj[u].append((v, d, g))
                        self.grid.add(nodes[a], nodes[c], (u, v, g))

    def candidates(self, p, limit, count):
        res = []
        for a, b, f in self.grid.near(p):
            d, t, _ = project(p, self.pos[a], self.pos[b])
            if d <= limit:
                res.append((d + (f - 1) * 15, d, a, b, t))
        res.sort()
        return [r[1:] for r in res[:count]]

    def routes(self, src, avoid, targets, cutoff):
        """Кратчайшие пути из узла к набору узлов; разворот на месте сильно штрафуем."""
        dist, prev, left = {src: 0.0}, {}, set(targets)
        q = [(0.0, src)]
        done = set()
        while q and left:
            d, u = heapq.heappop(q)
            if u in done:
                continue
            done.add(u)
            left.discard(u)
            if d > cutoff:
                break
            for v, l, f in self.adj.get(u, ()):
                nd = d + l * f + (400 if u == src and v == avoid else 0)
                if nd < dist.get(v, 1e18):
                    dist[v] = nd
                    prev[v] = u
                    heapq.heappush(q, (nd, v))
        return {t: dist[t] for t in targets if t in done}, prev

    def match(self, pts):
        """Линия по улицам, повторяющая грубую линию pts, или None."""
        P = [pts[0]]
        for p in pts[1:]:
            if math.dist(P[-1], p) > 25:
                P.append(p)
        layers, used = [], []
        for p in P:
            c = self.candidates(p, 70, 8)
            if c:
                layers.append(c)
                used.append(p)
        if len(layers) < 2 or len(layers) < len(P) * 0.7:
            return None
        score = [c[0] ** 2 / 800 for c in layers[0]]
        back = []
        kept, skipped = 0, 0  # последняя принятая точка и сколько точек пропустили
        order = [0]
        for i in range(1, len(layers)):
            straight = math.dist(used[kept], used[i])
            best = [(1e18, -1, None)] * len(layers[i])
            targets = {c[1] for c in layers[i]}
            for ai, (_, a, b, t) in enumerate(layers[kept]):
                if score[ai] >= 1e17:
                    continue
                la = math.dist(self.pos[a], self.pos[b])
                dist, prev = self.routes(b, a, targets, straight * 2.5 + 900)
                for bi, (d2, a2, b2, t2) in enumerate(layers[i]):
                    if (a, b) == (a2, b2) and t2 >= t - 5 / max(la, 1):
                        cost, path = max(0.0, (t2 - t) * la), None
                    elif a2 in dist:
                        cost = (1 - t) * la + dist[a2] + t2 * math.dist(self.pos[a2], self.pos[b2])
                        path = (b, a2, prev)
                        if a2 != b and prev.get(a2) == b2:
                            cost += 400
                    else:
                        continue
                    s = score[ai] + d2 ** 2 / 800 + max(0.0, cost - straight) / 60
                    if s < best[bi][0]:
                        best[bi] = (s, ai, path)
            if min(b[0] for b in best) >= 1e17:
                # К этой точке не проехать (часто она на соседней дороге) — попробуем сразу к следующей.
                skipped += 1
                if skipped > 2 + len(layers) * 0.12:
                    return None
                continue
            kept = i
            order.append(i)
            score = [b[0] for b in best]
            back.append(best)
        if len(order) < 2 or math.dist(used[order[-1]], used[-1]) > 400:
            return None
        layers = [layers[i] for i in order]
        j = min(range(len(score)), key=score.__getitem__)

        def point(c):
            a, b = self.pos[c[1]], self.pos[c[2]]
            return a[0] + (b[0] - a[0]) * c[3], a[1] + (b[1] - a[1]) * c[3]

        rev = [point(layers[-1][j])]
        for i in range(len(back) - 1, -1, -1):
            _, ai, path = back[i][j]
            if path:
                src, u, prev = path
                while True:
                    rev.append(self.pos[u])
                    if u == src:
                        break
                    u = prev[u]
            j = ai
        rev.append(point(layers[0][j]))
        out = [rev[-1]]
        for p in reversed(rev[:-1]):
            if math.dist(p, out[-1]) > 0.5:
                out.append(p)
        return out if len(out) >= 2 else None


# ───────────── остановки ─────────────
WORDS = {"вул": "вулиця", "просп": "проспект", "пр": "проспект", "пл": "площа", "бул": "бульвар", "ст": "станція",
         "м": "метро", "пров": "провулок", "мкрн": "мікрорайон", "мих": "михайлівська"}
FILLER = {"вулиця", "проспект", "площа", "бульвар", "станція", "метро", "провулок", "зупинка", "імені"}


def norm(name):
    s = re.sub(r"['’ʼ`\"«»“”]", "", name.lower())
    w = [WORDS.get(x, x) for x in re.findall(r"[\w]+", s)]
    core = [x for x in w if x not in FILLER]
    return " ".join(core or w)


def load_stops(elements):
    raw = []
    for e in elements:
        t = e.get("tags", {})
        if any(t.get(k) in ("yes", "disused") for k in ("disused", "abandoned")):
            continue
        c = e.get("center") or e
        if "lat" not in c:
            continue
        name = (t.get("name:uk") or t.get("name") or "").strip()
        tram = t.get("tram") == "yes" or t.get("railway") in ("tram_stop", "platform", "station", "halt", "stop") \
            or t.get("light_rail") == "yes"
        road = t.get("highway") == "bus_stop" or t.get("bus") == "yes" or t.get("trolleybus") == "yes"
        onroad = t.get("public_transport") == "stop_position" or \
            (t.get("railway") in ("tram_stop", "station", "halt", "stop") and t.get("public_transport") != "platform")
        raw.append({"name": name, "p": xy(c["lat"], c["lon"]), "onroad": onroad,
                    "tram": tram, "road": road or not tram})
    named = Grid()
    for i, s in enumerate(raw):
        if s["name"]:
            named.add(s["p"], s["p"], i)
    # Безымянная платформа берёт имя у соседа (обычно рядом стоит подписанная точка той же остановки).
    for s in raw:
        if not s["name"]:
            c = sorted((math.dist(s["p"], raw[i]["p"]), i) for i in named.near(s["p"]))
            if c and c[0][0] < 40:
                s["borrowed"] = raw[c[0][1]]["name"]
    for s in raw:
        s["name"] = s["name"] or s.get("borrowed", "")
    return [s for s in raw if s["name"]]


def angle(a, b):
    d = abs(a - b) % math.pi
    return min(d, math.pi - d)


class Line:
    def __init__(self, pts):
        self.p = pts
        self.m = [0.0]
        for a, b in zip(pts, pts[1:]):
            self.m.append(self.m[-1] + math.dist(a, b))
        self.grid = Grid()
        for i in range(len(pts) - 1):
            self.grid.add(pts[i], pts[i + 1], i)

    def dist(self, p):
        """(расстояние, метр вдоль линии)"""
        best = (1e18, 0.0)
        for i in range(len(self.p) - 1):
            d, t, _ = project(p, self.p[i], self.p[i + 1])
            if d < best[0]:
                best = (d, self.m[i] + t * (self.m[i + 1] - self.m[i]))
        return best


def stops_along(line, stops, index, net, kind):
    """Остановки по ходу линии: справа от неё (или прямо на ней) и на той же улице, не на поперечной."""
    cand = set()
    for a, b in zip(line.p, line.p[1:]):
        n = int(math.dist(a, b) / CELL) + 1
        for k in range(n + 1):
            cand |= index.near((a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n))
    found = []
    for i in cand:
        s = stops[i]
        if not (s["tram"] if kind == 1 else s["road"]):
            continue
        p = s["p"]
        best = None
        for j in line.grid.near(p):
            a, b = line.p[j], line.p[j + 1]
            d, t, over = project(p, a, b)
            right = (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) <= 0
            if over > 12 or d > (8 if s["onroad"] else 15 if kind == 1 else 32):
                continue
            if not right and d > (4 if kind != 1 else 8):
                continue
            if best is None or d < best[0]:
                best = (d, line.m[j] + t * (line.m[j + 1] - line.m[j]), math.atan2(b[1] - a[1], b[0] - a[0]))
        if not best:
            continue
        if kind != 1:
            road = net.candidates(p, 40, 1)
            if road:
                a, b = net.pos[road[0][1]], net.pos[road[0][2]]
                if angle(math.atan2(b[1] - a[1], b[0] - a[0]), best[2]) > math.radians(40):
                    continue
        found.append((best[1], s["onroad"], best[0], i))
    found.sort()
    out = []
    for m, onroad, d, i in found:
        dup = next((k for k in range(len(out) - 1, -1, -1)
                    if m - out[k][0] < (260 if norm(stops[out[k][3]]["name"]) == norm(stops[i]["name"]) else 25)), None)
        if dup is None:
            out.append((m, onroad, d, i))
        elif (onroad, d) < (out[dup][1], out[dup][2]):
            out[dup] = (m, onroad, d, i)
    out.sort()
    return [(m, stops[i]["name"], *ll(stops[i]["p"])) for m, _, _, i in out]


def refine(data, log=print):
    from build_routes import encode, simplify
    lines = {}
    las, los = [], []
    for rid, r in data["routes"].items():
        for d in r["dirs"]:
            pts = decode(d["line"])
            lines[(rid, d["d"])] = pts
            las += [p[0] for p in pts]
            los += [p[1] for p in pts]
    bbox = (max(min(las), 50.15) - .005, max(min(los), 29.95) - .005, min(max(las), 50.80) + .005, min(max(los), 31.15) + .005)
    roads, stop_el = fetch(bbox, log)
    nodes = {e["id"]: xy(e["lat"], e["lon"]) for e in roads if e["type"] == "node"}
    ways = {e["id"]: e for e in roads if e["type"] == "way" and "nodes" in e}
    transit = {e["id"] for e in roads if e["type"] == "way" and "nodes" not in e}
    street = Net(ways.values(), nodes, transit, False)
    rails = Net(ways.values(), nodes, transit, True)
    street2 = Net(ways.values(), nodes, transit, False, loose=True)
    rails2 = Net(ways.values(), nodes, transit, True, loose=True)
    stops = load_stops(stop_el)
    index = Grid()
    for i, s in enumerate(stops):
        index.add(s["p"], s["p"], i)
    log(f"Улиц и путей {len(ways)}, узлов {len(nodes)}, остановок в OSM {len(stops)}")

    old = data["stops"]
    table, new_stops = {}, []
    st = collections.Counter()

    def put(name, la, lo):
        k = (name, round(la, 5), round(lo, 5))
        if k not in table:
            table[k] = len(new_stops)
            new_stops.append([name, round(la, 6), round(lo, 6)])
        return table[k]

    for rid, r in data["routes"].items():
        net = rails if r["k"] == 1 else street
        for d in r["dirs"]:
            gl = [xy(*p) for p in lines[(rid, d["d"])]]
            had = [old[i] for i in d["stops"]]
            pts = gl
            if d["src"] == "gtfs":
                why = "нет пути по улицам"
                for graph in (net, rails2 if r["k"] == 1 else street2):
                    m = graph.match(gl)
                    if not m:
                        continue
                    L = Line(m)
                    off = sorted(L.dist(p)[0] for p in gl)
                    p90, ratio = off[int(len(off) * 0.9)], L.m[-1] / max(1.0, Line(gl).m[-1])
                    if p90 < 90 and 0.85 < ratio < 1.5:
                        pts = [xy(*p) for p in simplify([ll(p) for p in m], 2.5)]
                        d["src"] = "match"
                        d["line"] = encode([ll(p) for p in pts])
                        break
                    why = f"притянуть не вышло, p90 {p90:.0f} м, длина ×{ratio:.2f}"
                if d["src"] == "gtfs":
                    log(f"{rid:>8} №{r['n']:<5} dir {d['d']}: {why}")
            L = Line(pts)
            got = stops_along(L, stops, index, net, r["k"]) if d["src"] != "gtfs" else []
            if len(got) * 0.8 > len(had) or (d["src"] == "match" and len(got) >= len(had)):
                # Конечные берём из городских данных, если в OSM рядом с концом линии ничего нет.
                if had and got[0][0] > 350:
                    off, m0 = L.dist(xy(*had[0][1:]))
                    if off < 150 and m0 < got[0][0] - 200:
                        got.insert(0, (m0, *had[0]))
                if had and L.m[-1] - got[-1][0] > 350:
                    off, m1 = L.dist(xy(*had[-1][1:]))
                    if off < 150 and m1 > got[-1][0] + 200:
                        got.append((m1, *had[-1]))
                res = [g[1:] for g in got]
                st["новые остановки"] += 1
            else:
                # Список из отношения OSM верный, но те же платформы подменяем общими, чтобы не двоились на карте.
                res = []
                for name, la, lo in had:
                    c = [(math.dist(xy(la, lo), xy(g[2], g[3])), g) for g in got]
                    c = [x for x in c if x[0] < (70 if norm(x[1][1]) == norm(name) else 25)]
                    s = min(c)[1][1:] if c else (name, la, lo)
                    if not res or res[-1] != s:
                        res.append(s)
                st["остановки как были"] += 1
            d["stops"] = [put(*s) for s in res]
            st["линия " + d["src"]] += 1
            km = L.m[-1] / 1000
            log(f"{rid:>8} №{r['n']:<5} dir {d['d']}: {d['src']:<5} {km:5.1f} км, остановок {len(had)} → {len(res)}"
                + ("  ← редко" if km / max(1, len(res) - 1) > 1.2 else ""))
    data["stops"] = new_stops
    log("Доработка:", dict(st), "остановок", len(new_stops))
    return data


if __name__ == "__main__":
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    with gzip.open(ASSET) as f:
        j = json.load(f)
    refine(j)
    with gzip.open(sys.argv[1] if len(sys.argv) > 1 else ASSET, "wb", 9) as f:
        f.write(json.dumps(j, ensure_ascii=False, separators=(",", ":")).encode())
