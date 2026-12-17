"""Проверка городских API: что реально отдают GTFS Static и GTFS Realtime. Пишет отчёт в probe/report.txt."""
import io, json, os, sys, zipfile, csv, collections, urllib.request, time

OUT = "probe"
os.makedirs(OUT, exist_ok=True)
rep = open(f"{OUT}/report.txt", "w", encoding="utf-8")
def p(*a):
    s = " ".join(str(x) for x in a); print(s); rep.write(s + "\n")

def get(url):
    t = time.time()
    req = urllib.request.Request(url, headers={"User-Agent": "KyivTransport-probe"})
    with urllib.request.urlopen(req, timeout=120) as r:
        body = r.read()
        p(f"GET {url} -> {r.status} {dict(r.headers)} {len(body)} bytes {time.time()-t:.1f}s")
        return body

# ---------- static ----------
st = get("http://193.23.225.211:8002/export-gtfs-static")
open(f"{OUT}/static.bin", "wb").write(st)
p("static head:", st[:300])
tables = {}
if st[:2] == b"PK":
    z = zipfile.ZipFile(io.BytesIO(st))
    for n in z.namelist():
        tables[n] = z.read(n).decode("utf-8-sig", "replace")
else:
    try:
        j = json.loads(st)
        p("static is JSON, keys:", list(j)[:20] if isinstance(j, dict) else type(j))
        if isinstance(j, dict):
            for k, v in j.items():
                p(f"  {k}: {type(v).__name__} len={len(v) if hasattr(v,'__len__') else '-'}")
                if isinstance(v, str): tables[k] = v
                elif isinstance(v, list): p("    sample:", json.dumps(v[:2], ensure_ascii=False)[:600])
    except Exception as e:
        p("static not zip/json:", e)

for n, txt in tables.items():
    lines = txt.splitlines()
    p(f"\n== {n}: {len(lines)} lines, {len(txt)//1024} KB")
    for l in lines[:4]: p("   ", l[:300])

def rows(name):
    for n, t in tables.items():
        if n.lower().startswith(name):
            return list(csv.DictReader(io.StringIO(t)))
    return []

routes, trips, shapes, stops = rows("routes"), rows("trips"), rows("shapes"), rows("stops")
if routes:
    p("\nroute_type counts:", collections.Counter(r.get("route_type") for r in routes))
    p("route sample ids:", [(r.get("route_id"), r.get("route_short_name"), r.get("route_type"), r.get("route_color")) for r in routes[:15]])
if trips:
    p("trips:", len(trips), "with shape:", sum(1 for t in trips if t.get("shape_id")), "dir values:", collections.Counter(t.get("direction_id") for t in trips))
    per = collections.defaultdict(set)
    for t in trips: per[t["route_id"]].add((t.get("direction_id"), t.get("shape_id")))
    p("shapes per route (first 10):", {k: sorted(v)[:6] for k, v in list(per.items())[:10]})
    p("max distinct shapes per route:", max(len(v) for v in per.values()))
if shapes:
    ids = collections.Counter(s["shape_id"] for s in shapes)
    p("shapes:", len(ids), "points:", len(shapes), "avg pts:", len(shapes)//max(1,len(ids)))

# ---------- realtime ----------
rt = get("http://193.23.225.214:732/api/realtime")
open(f"{OUT}/realtime.bin", "wb").write(rt)
p("rt head hex:", rt[:40].hex())
from google.transit import gtfs_realtime_pb2
fm = gtfs_realtime_pb2.FeedMessage(); fm.ParseFromString(rt)
p("header:", fm.header)
ents = list(fm.entity)
p("entities:", len(ents))
for e in ents[:4]: p(str(e))
vs = [e.vehicle for e in ents if e.HasField("vehicle")]
p("with bearing:", sum(1 for v in vs if v.position.bearing), "with speed:", sum(1 for v in vs if v.position.speed),
  "with trip_id:", sum(1 for v in vs if v.trip.trip_id), "with direction:", sum(1 for v in vs if v.trip.HasField("direction_id")),
  "with stop_id:", sum(1 for v in vs if v.stop_id))
rt_routes = collections.Counter(v.trip.route_id for v in vs)
p("rt route_ids sample:", rt_routes.most_common(10))
if routes:
    ids = {r["route_id"] for r in routes}
    p("rt route_ids found in routes.txt:", sum(1 for r in rt_routes if r in ids), "of", len(rt_routes))
if trips:
    tids = {t["trip_id"] for t in trips}
    p("rt trip_ids found in trips.txt:", sum(1 for v in vs if v.trip.trip_id in tids), "of", len(vs))
# second sample for movement
time.sleep(20)
rt2 = get("http://193.23.225.214:732/api/realtime")
fm2 = gtfs_realtime_pb2.FeedMessage(); fm2.ParseFromString(rt2)
a = {e.vehicle.vehicle.id: e.vehicle for e in fm.entity}
moved = same = 0
for e in fm2.entity:
    o = a.get(e.vehicle.vehicle.id)
    if not o: continue
    if (o.position.latitude, o.position.longitude) != (e.vehicle.position.latitude, e.vehicle.position.longitude): moved += 1
    else: same += 1
p("after 20s moved:", moved, "same:", same)
