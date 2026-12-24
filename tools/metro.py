#!/usr/bin/env python3
"""
Метро: линии, станции и график.

Источник — портал открытых данных Киева (КП «Київський метрополітен»). Поминутного графика город не публикует, есть:
  • первый и последний поезд по каждой станции — из последнего получаем время хода между станциями;
  • интервалы по часам для рабочих и выходных.
По ним приложение само расставляет поезда, поэтому их места — расчётные.

Временно закрытые участки в этих данных не отражены, их ведём вручную в tools/metro_gaps.json:
  run — между какими станциями поезда идут по графику, note — что показать пассажиру.
Открыли участок — удалить запись и запустить:
    python3 tools/metro.py [папка с уже скачанными файлами]
"""
import gzip
import io
import json
import os
import re
import sys
import time
import urllib.request
import zipfile

URL = (
    "https://data.kyivcity.gov.ua/dataset/rozklad-rukhu-miskoho-elektrychnoho-ta-avtomobilnoho-"
    "transportu-dep-transport/all-data/download"
)
HERE = os.path.dirname(os.path.abspath(__file__))
FILES = {"stops": "stopTimesUnderground.json", "periods": "timePeriodUnderground.json", "lines": "underground.geojson"}
LINES = [
    ("М1", "Святошинсько-Броварська", "Красная"),
    ("М2", "Оболонсько-Теремківська", "Синяя"),
    ("М3", "Сирецько-Печерська", "Зелёная"),
]
DIRS = ["Прямий", "Зворотній"]


def secs(s):
    p = [int(x) for x in s.strip().split(":")]
    t = p[0] * 3600 + p[1] * 60 + (p[2] if len(p) > 2 else 0)
    return t + 86400 if t < 3 * 3600 else t  # после полуночи — ещё тот же день метро


def span(s):
    """«4:30-6:30» → интервал в начале и в конце часа, секунды."""
    return [int(m) * 60 + int(c) for m, c in re.findall(r"(\d+):(\d+)", s)][:2]


def encode(points):
    out, la0, lo0 = [], 0, 0
    for la, lo in points:
        a, o = round(la * 1e5), round(lo * 1e5)
        for v in (a - la0, o - lo0):
            v = ~(v << 1) if v < 0 else v << 1
            while v >= 0x20:
                out.append(chr((0x20 | (v & 0x1F)) + 63))
                v >>= 5
            out.append(chr(v + 63))
        la0, lo0 = a, o
    return "".join(out)


def direction(name, way, src):
    segs = sorted(
        (f for f in src["lines"]["features"] if f["properties"]["num_route"] == name and f["properties"]["napryamok"] == way),
        key=lambda f: f["properties"]["order_"],
    )
    line, stops = [], []
    for f in segs:
        pts = [(la, lo) for lo, la, *_ in f["geometry"]["coordinates"]]
        p = f["properties"]
        if stops and stops[-1][0] != p["from_stop_"]:
            raise ValueError(f"{name}: разрыв {stops[-1][0]} / {p['from_stop_']}")
        if not stops:
            stops.append((p["from_stop_"], *pts[0]))
        stops.append((p["to_stop_"], *pts[-1]))
        line += pts[1:] if line else pts
    times = {
        a["name"].replace("’", "'"): a for a in (f["attributes"] for f in src["stops"]["features"])
        if a["line"] == name and a["napryamok"] == way
    }
    rows = [times[s[0].replace("’", "'")] for s in stops]
    first = [secs(a["first_trn2"]) for a in rows[:-1]]
    last = [secs(a["last_trn2"]) for a in rows[:-1]]
    run = [b - a for a, b in zip(last, last[1:])]
    if not all(60 <= r <= 600 for r in run):
        raise ValueError(f"{name}: странное время хода {run}")
    # Утром поезда выходят не только с конечной: там, где первый поезд раньше, чем доехал бы от прошлой станции.
    starts = [[0, first[0]]]
    for i in range(1, len(first)):
        if abs(first[i] - first[i - 1] - run[i - 1]) > 75:
            starts.append([i, first[i]])
    return {"stops": stops, "line": encode(line), "at": [x - last[0] for x in last], "starts": starts, "last": last[0]}


def build(src, gaps):
    out = []
    for number, name, title in LINES:
        dirs = [direction(name, w, src) for w in DIRS]
        # Время до конечной в данных нет — берём первый перегон встречного направления.
        for a, b in ((0, 1), (1, 0)):
            dirs[a]["arrive"] = dirs[a]["at"][-1] + dirs[b]["at"][1]
        for d in dirs:
            d["at"].append(d.pop("arrive"))
        hours = {}
        for f in src["periods"]["features"]:
            a = f["attributes"]
            if a["line"] == name:
                hours[int(a["timeperiod"].split(":")[0])] = a
        if sorted(hours) != list(range(6, 24)):
            raise ValueError(f"{name}: интервалы не за все часы: {sorted(hours)}")
        for d, key in zip(dirs, ("st", "rv")):
            for ours, theirs in (("work", "weekday"), ("rest", "holiday")):
                d[ours] = [span(hours[h][f"{key}_{theirs}"]) for h in range(6, 24)]
                if any(len(x) != 2 or not 90 <= min(x) <= max(x) <= 1800 for x in d[ours]):
                    raise ValueError(f"{name}: странные интервалы {d[ours]}")
        item = {"n": number, "name": title, "dirs": dirs}
        for g in gaps:
            if g["line"] == number:
                names = [s[0] for s in dirs[0]["stops"]]
                if any(s not in names for s in g["run"]):
                    raise ValueError(f"metro_gaps: нет такой станции {g['run']}")
                item["run"], item["note"] = g["run"], g["note"]
        out.append(item)
    for item in out:
        for d in item["dirs"]:
            d["stops"] = [[n, round(la, 6), round(lo, 6)] for n, la, lo in d["stops"]]
    return out


def fetch():
    req = urllib.request.Request(URL, headers={"User-Agent": "kyiv-transport-data"})
    with urllib.request.urlopen(req, timeout=180) as r:
        z = zipfile.ZipFile(io.BytesIO(r.read()))
    return {k: json.loads(z.read("resources/" + n).decode("utf-8-sig")) for k, n in FILES.items()}


def read(folder):
    return {k: json.load(open(os.path.join(folder, n), encoding="utf-8-sig")) for k, n in FILES.items()}


def load(old, log=print, src=None):
    """Свежий график, а если портал недоступен или данные странные — прежний."""
    try:
        gaps = json.load(open(os.path.join(HERE, "metro_gaps.json"), encoding="utf-8"))
        metro = build(src or fetch(), gaps)
    except Exception as e:
        log("Метро не загрузилось — график прежний:", repr(e))
        return old
    log("Метро:", ", ".join(f"{m['n']} {len(m['dirs'][0]['stops'])} станций, {m['dirs'][0]['at'][-1] // 60} мин" for m in metro))
    return metro


def main():
    path = "app/src/main/assets/routes.bin"
    data = json.load(gzip.open(path))
    metro = load(None, src=read(sys.argv[1]) if len(sys.argv) > 1 else None)
    if not metro:
        sys.exit(1)
    data["metro"] = metro
    data["built"] = time.strftime("%Y-%m-%d")
    with gzip.open(path, "wb", 9) as f:
        f.write(json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode())


if __name__ == "__main__":
    main()
