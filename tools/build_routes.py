"""
Готовит данные о маршрутах для приложения: линии маршрутов по направлениям, остановки, конечные.

Откуда:
  • GTFS Static КП «Київпастранс» (data.kyivcity.gov.ua) — маршруты, направления, остановки и их порядок,
    грубые линии (точки через 0,5–2 км, срезают повороты);
  • OpenStreetMap (Overpass API) — точные линии по улицам. Берём, только если линия OSM
    совпадает с городской (точки GTFS лежат рядом с ней), иначе остаётся линия GTFS.

Результат: app/src/main/assets/routes.bin и отчёт tools/out/routes_report.txt.
"""
import collections
import csv
import gzip
import io
import json
import math
import os
import sys
import time
import urllib.parse
import urllib.request
import zipfile

from fleet import load as load_fleet
from metro import load as load_metro
from refine import refine

GTFS_URL = "http://193.23.225.211:8002/export-gtfs-static"
OVERPASS = ["https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter", "https://maps.mail.ru/osm/tools/overpass/api/interpreter"]
KYIV_AREA = 3600421866  # relation 421866 «Київ»
OUT = "app/src/main/assets/routes.bin"
REPORT_DIR = "tools/out"
KIND = {"1": 1, "2": 2, "3": 3}  # первая цифра route_id: 1 трамвай, 2 троллейбус, 3 автобус
OSM_ROUTE = {1: "tram", 2: "trolleybus", 3: "bus"}

rep = None


def log(*a):
    s = " ".join(str(x) for x in a)
    print(s)
    if rep:
        rep.write(s + "\n")


def http(url, data=None, timeout=240):
    req = urllib.request.Request(url, data=data, headers={"User-Agent": "KyivTransport-app-build (github.com/GaifD/kyiv-transport)"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


# ───────────── геометрия ─────────────
def xy(lat, lon):
    """Метры в локальной плоскости вокруг Киева."""
    return lon * 70_913.0, lat * 111_320.0


def seg_dist(p, a, b):
    ax, ay = a
    bx, by = b
    px, py = p
    dx, dy = bx - ax, by - ay
    L = dx * dx + dy * dy
    t = 0.0 if L == 0 else max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / L))
    cx, cy = ax + t * dx, ay + t * dy
    return math.hypot(px - cx, py - cy), t


def nearest_on_line(p, line_xy):
    """Расстояние до линии и положение вдоль неё (номер сегмента + доля)."""
    best = (1e18, 0.0)
    for i in range(len(line_xy) - 1):
        d, t = seg_dist(p, line_xy[i], line_xy[i + 1])
        if d < best[0]:
            best = (d, i + t)
    return best


def length(line):
    pts = [xy(*p) for p in line]
    return sum(math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(pts, pts[1:]))


def simplify(pts, tol=4.0):
    """Дуглас — Пекер в метрах."""
    if len(pts) < 3:
        return pts
    P = [xy(*p) for p in pts]
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        i, j = stack.pop()
        best, idx = 0.0, -1
        for k in range(i + 1, j):
            d, _ = seg_dist(P[k], P[i], P[j])
            if d > best:
                best, idx = d, k
        if best > tol and idx > 0:
            keep[idx] = True
            stack += [(i, idx), (idx, j)]
    return [p for p, k in zip(pts, keep) if k]


def encode(points):
    """Google encoded polyline, точность 1e-5."""
    out = []
    plat = plon = 0
    for lat, lon in points:
        ilat, ilon = round(lat * 1e5), round(lon * 1e5)
        for v in (ilat - plat, ilon - plon):
            v = ~(v << 1) if v < 0 else v << 1
            while v >= 0x20:
                out.append(chr((0x20 | (v & 0x1F)) + 63))
                v >>= 5
            out.append(chr(v + 63))
        plat, plon = ilat, ilon
    return "".join(out)


# ───────────── GTFS ─────────────
def load_gtfs():
    raw = http(GTFS_URL)
    z = zipfile.ZipFile(io.BytesIO(raw))

    def rows(name):
        return list(csv.DictReader(io.StringIO(z.read(name).decode("utf-8-sig"))))

    return {n: rows(f"{n}.txt") for n in ["routes", "trips", "stops", "stop_times", "shapes", "feed_info"]}


# ───────────── OSM ─────────────
def load_osm():
    q = f"""[out:json][timeout:200];
area({KYIV_AREA})->.k;
relation["type"="route"]["route"~"^(tram|trolleybus|bus)$"](area.k)->.r;
.r out geom;
node(r.r);
out;"""
    last = None
    for url in OVERPASS:
        for attempt in range(3):
            try:
                t = time.time()
                raw = http(url, data=urllib.parse.urlencode({"data": q}).encode(), timeout=260)
                j = json.loads(raw)
                els = j.get("elements", [])
                rels = [e for e in els if e["type"] == "relation"]
                nodes = {e["id"]: e for e in els if e["type"] == "node"}
                log(f"OSM: {url} {len(raw)//1024} КБ за {time.time()-t:.0f} с, отношений {len(rels)}, узлов {len(nodes)}")
                return rels, nodes
            except Exception as e:
                last = e
                log(f"OSM: {url} попытка {attempt+1} не удалась: {e}")
                time.sleep(15)
    log("OSM недоступен, все линии из GTFS:", last)
    return [], {}


def chain_ways(rel):
    """Собираем линию маршрута из путей отношения по порядку."""
    ways = [m["geometry"] for m in rel.get("members", [])
            if m.get("type") == "way" and m.get("geometry")
            and not (m.get("role") or "").startswith("platform")
            and (m.get("role") or "") not in ("stop", "stop_entry_only", "stop_exit_only")]
    ways = [[(g["lat"], g["lon"]) for g in w] for w in ways if len(w) >= 2]
    if not ways:
        return None

    def near(a, b):
        return abs(a[0] - b[0]) < 1e-6 and abs(a[1] - b[1]) < 1e-6

    line = list(ways[0])
    if len(ways) > 1:
        n = ways[1]
        # первый путь разворачиваем, если ко второму примыкает его начало
        if near(line[0], n[0]) or near(line[0], n[-1]):
            line.reverse()
    for w in ways[1:]:
        end = line[-1]
        if near(end, w[0]):
            line += w[1:]
        elif near(end, w[-1]):
            line += list(reversed(w))[1:]
        else:
            # разрыв: берём ту ориентацию, что ближе
            d0 = math.dist(xy(*end), xy(*w[0]))
            d1 = math.dist(xy(*end), xy(*w[-1]))
            line += w if d0 <= d1 else list(reversed(w))
    return line


def osm_stops(rel, nodes):
    """Остановки маршрута из OSM по порядку: места остановки, а если их нет — платформы."""
    def pick(prefix):
        res = []
        for m in rel.get("members", []):
            if m.get("type") != "node" or not (m.get("role") or "").startswith(prefix):
                continue
            n = nodes.get(m["ref"])
            if not n:
                continue
            name = n.get("tags", {}).get("name") or n.get("tags", {}).get("name:uk")
            if not name:
                continue
            if res and res[-1][0] == name:
                continue
            res.append((name, n["lat"], n["lon"]))
        return res
    s = pick("stop")
    p = pick("platform")
    return s if len(s) >= len(p) * 0.6 and s else p


def match_score(gtfs_line, osm_line):
    """Насколько линия OSM повторяет городскую: среднее расстояние точек GTFS до OSM и порядок вдоль неё."""
    O = [xy(*p) for p in osm_line]
    ds, pos = [], []
    for p in gtfs_line:
        d, t = nearest_on_line(xy(*p), O)
        ds.append(d)
        pos.append(t)
    mean = sum(ds) / len(ds)
    worst = sorted(ds)[int(len(ds) * 0.9)] if len(ds) > 3 else max(ds)
    # то же направление: позиции вдоль OSM в основном растут
    inc = sum(1 for a, b in zip(pos, pos[1:]) if b >= a - 0.5)
    forward = inc / max(1, len(pos) - 1)
    return mean, worst, forward


def main():
    global rep
    os.makedirs(REPORT_DIR, exist_ok=True)
    rep = open(f"{REPORT_DIR}/routes_report.txt", "w", encoding="utf-8")
    g = load_gtfs()
    version = g["feed_info"][0].get("feed_version", "") if g["feed_info"] else ""
    log("GTFS версия", version, "маршрутов", len(g["routes"]))

    stops = {s["stop_id"]: s for s in g["stops"]}
    shapes = collections.defaultdict(list)
    for s in g["shapes"]:
        shapes[s["shape_id"]].append((int(s["shape_pt_sequence"]), float(s["shape_pt_lat"]), float(s["shape_pt_lon"])))
    shapes = {k: [(a, b) for _, a, b in sorted(v)] for k, v in shapes.items()}

    stop_seq = collections.defaultdict(list)
    for st in g["stop_times"]:
        stop_seq[st["trip_id"]].append((int(st["stop_sequence"]), st["stop_id"]))

    # для каждого (маршрут, направление) — самая частая форма рейса и самая частая последовательность остановок
    by_dir = collections.defaultdict(list)
    for t in g["trips"]:
        if t["direction_id"] not in ("0", "1"):
            continue
        by_dir[(t["route_id"], t["direction_id"])].append(t)

    osm, osm_nodes = load_osm()
    if not osm:
        # Без OSM линии были бы грубыми — оставляем прошлые данные, попробуем в следующий раз.
        log("OSM не загрузился — данные не меняем")
        sys.exit(1)
    osm_by = collections.defaultdict(list)  # (kind, ref) -> relations with line
    for rel in osm:
        tags = rel.get("tags", {})
        kind = {v: k for k, v in OSM_ROUTE.items()}.get(tags.get("route"))
        ref = (tags.get("ref") or "").strip().lower()
        if not kind or not ref:
            continue
        line = chain_ways(rel)
        if line and len(line) >= 2:
            line = simplify(line, 4.0)
            osm_by[(kind, ref)].append((rel["id"], tags, line, rel))

    log("OSM по видам:", collections.Counter(k for k, _ in osm_by), "всего с линией:", sum(len(v) for v in osm_by.values()))
    out_routes = {}
    all_stops = {}  # (имя, lat, lon) -> номер
    stats = collections.Counter()
    for r in g["routes"]:
        rid = r["route_id"]
        kind = KIND.get(rid.split("_")[0])
        if not kind:
            continue
        dirs = []
        for d in ("0", "1"):
            trips = by_dir.get((rid, d))
            if not trips:
                continue
            shape_id = collections.Counter(t["shape_id"] for t in trips).most_common(1)[0][0]
            seqs = collections.Counter(
                tuple(sid for _, sid in sorted(stop_seq.get(t["trip_id"], []))) for t in trips
            )
            seq = list(seqs.most_common(1)[0][0]) if seqs else []
            seq = [s for s in seq if s in stops]
            gl = shapes.get(shape_id) or [(float(stops[s]["stop_lat"]), float(stops[s]["stop_lon"])) for s in seq]
            if len(gl) < 2:
                continue
            line, src, note = gl, "gtfs", ""
            cands = osm_by.get((kind, r["route_short_name"].strip().lower()), [])
            best = None
            for oid, tags, ol, rel in cands:
                mean, worst, fwd = match_score(gl, ol)
                lr = length(ol) / max(1.0, length(gl))
                # GTFS срезает углы, поэтому p90 до ~300 м — нормально; длиннее в 1,4 раза — это кольцо «туда и обратно» одним отношением
                ok = mean < 80 and worst < 320 and fwd > 0.85 and 0.75 < lr < 1.4
                cand = (not ok, mean, oid, ol, worst, fwd, lr, rel)
                if best is None or cand < best:
                    best = cand
            stop_pts = [(stops[x]["stop_name"], float(stops[x]["stop_lat"]), float(stops[x]["stop_lon"])) for x in seq]
            if best and not best[0]:
                line, src = best[3], "osm"
                os_ = osm_stops(best[7], osm_nodes)
                if len(os_) > len(stop_pts):
                    stop_pts = os_
                note = f"osm r{best[2]} mean {best[1]:.0f} m, p90 {best[4]:.0f} m"
            elif best:
                note = f"osm отклонён r{best[2]}: mean {best[1]:.0f} p90 {best[4]:.0f} fwd {best[5]:.2f} len×{best[6]:.2f}"
            else:
                note = "в OSM нет"
            stats[src] += 1
            head = stops[seq[-1]]["stop_name"] if seq else (stop_pts[-1][0] if stop_pts else "")
            sids = []
            for name, la, lo in stop_pts:
                key = (name, round(la, 4), round(lo, 4))
                if key not in all_stops:
                    all_stops[key] = len(all_stops)
                sids.append(all_stops[key])
            dirs.append({"d": int(d), "h": head, "src": src, "line": encode(line), "stops": sids})
            note += f", остановок {len(sids)}"
            log(f"{rid:>8} №{r['route_short_name']:<5} dir {d}: {src} {len(line)} тчк — {note}")
        if dirs:
            out_routes[rid] = {"n": r["route_short_name"], "k": kind, "name": r.get("route_long_name", ""), "dirs": dirs}

    out = {
        "v": version,
        "built": time.strftime("%Y-%m-%d"),
        "stops": [[n, round(la, 6), round(lo, 6)] for (n, la, lo), _ in sorted(all_stops.items(), key=lambda kv: kv[1])],
        "routes": out_routes,
    }
    # Грубые линии — на улицы, остановки — все из OSM.
    try:
        refine(out, log)
    except Exception as e:
        log("Доработка не удалась — данные не меняем:", e)
        sys.exit(1)
    old = json.load(gzip.open(OUT)) if os.path.exists(OUT) else {}
    for key, load in (("fleet", load_fleet), ("metro", load_metro)):
        fresh = load(old.get(key), log)
        if fresh:
            out[key] = fresh
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    data = json.dumps(out, ensure_ascii=False, separators=(",", ":")).encode()
    with gzip.open(OUT, "wb", 9) as f:
        f.write(data)
    log(f"\nИтого направлений: OSM {stats['osm']}, GTFS {stats['gtfs']}; маршрутов {len(out_routes)}, остановок {len(out['stops'])}; {len(data)//1024} КБ → {os.path.getsize(OUT)//1024} КБ gz")


if __name__ == "__main__":
    main()
