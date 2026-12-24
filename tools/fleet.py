#!/usr/bin/env python3
"""
Модель машины по бортовому номеру.

Источник — реестр транспортных средств Департамента транспорта на портале открытых данных Киева
(Open Data Licence, обновляется ежемесячно). Ключ записи «3_4664»: вид транспорта и бортовой номер.

Отдельный запуск дописывает модели в готовый routes.bin, не пересобирая маршруты:
    python3 tools/fleet.py [путь к уже скачанному vehicles.json]
"""
import collections
import gzip
import io
import json
import re
import sys
import time
import urllib.request
import zipfile

URL = (
    "https://data.kyivcity.gov.ua/dataset/vidomosti-pro-transportni-zasoby-iaki-obsluhovuiut-"
    "pasazhyrski-avtobusni-troleibusni-t-dep-transport/all-data/download"
)
MIN_CARS = 700  # меньше — реестр выгрузили не полностью

# В реестре кириллица и латиница перемешаны («Т-3», «K3R-N»), поэтому сравниваем по латинским двойникам.
TWINS = str.maketrans("АВЕКМНОРСТХІ", "ABEKMHOPCTXI")

# (вид, начало модели без знаков) → (как показывать, гармошка). Первое совпадение побеждает.
# Гармошка None — смотреть на «вид ТЗ» в реестре.
NAMES = [
    ("1", "71414", "PESA 71-414K", None),
    ("1", "T3UA3", "Tatra T3UA-3", None),
    ("1", "T3MT6A5", "Tatra T6A5", None),
    ("1", "T3M", "Tatra T6B5", None),
    ("1", "T3", "Tatra T3", None),
    ("1", "TR843", "Богдан TR843", None),
    ("1", "T5B64", "Электрон T5B64", None),
    ("1", "K3RNNP", "Каштан K3R-NNP", None),
    ("1", "K3RN", "Tatra KT3UA", None),
    ("1", "K1T306", "Татра-Юг К1Т306", None),
    ("1", "K1M8", "Татра-Юг К1М8", None),
    ("1", "K1M6", "Татра-Юг К1М6", None),
    ("1", "K1M", "Татра-Юг К1М", None),
    ("1", "K1", "Татра-Юг К1", None),
    ("2", "T70110", "Богдан Т701.10", None),
    ("2", "T70117", "Богдан Т701.17", None),
    ("2", "T90110", "Богдан Т901.10", None),
    ("2", "T90117", "Богдан Т901.17", None),
    ("2", "183E", "ЛАЗ Е183", None),
    ("2", "E301", "ЛАЗ Е301", None),
    ("3", "B120CITIPORT", "Isuzu Citiport 12", False),
    ("3", "IRISBUSCITELIS", "Irisbus Citelis 12", False),
    ("3", "A39", "MAN Lion's City DD", False),
    ("3", "NG313", "MAN NG313", True),
    ("3", "NL280", "MAN NL280", False),
    ("3", "O530G", "Mercedes-Benz Citaro G", True),
    ("3", "O530", "Mercedes-Benz Citaro", False),
    ("3", "A183", "ЛАЗ А183", False),
    ("3", "A292", "ЛАЗ А292", True),
    ("3", "A092", "Богдан А092", False),
    ("3", "103", "МАЗ-103", False),
    ("3", "105", "МАЗ-105", True),
    ("3", "107", "МАЗ-107", False),
    ("3", "203", "МАЗ-203", False),
    ("3", "215", "МАЗ-215", True),
]


def squash(s):
    return re.sub(r"[^0-9A-ZА-ЯЄІЇҐ]", "", s.upper().translate(TWINS))


def describe(kind, brand, model, body):
    """Название для пассажира и сочленённая ли машина. None — модель в реестре не указана."""
    brand, model = (brand or "").strip(), (model or "").strip()
    if not model:
        return None
    joint = bool(re.search(r"секційн|зчленован", body or ""))
    m = squash(model)
    for k, prefix, name, bend in NAMES:
        if k == kind and m.startswith(prefix):
            return name, joint if bend is None else bend
    return f"{brand} {model}".strip(), joint


def board_key(kind, board):
    """В потоке машин ведущих нулей нет: «027» из реестра там «27»."""
    return f"{kind}_{board.lstrip('0') or '0'}"


def build(records):
    models, cars = {}, {}
    for r in records:
        kind, _, board = str(r.get("uid") or "").partition("_")
        if kind not in ("1", "2", "3") or not board.strip():
            continue
        d = describe(kind, r.get("brand"), r.get("model"), r.get("bodyType"))
        if not d:
            continue
        low = str(r.get("isLowFloor")).lower() == "true"
        i = models.setdefault((d[0], int(low), int(d[1])), len(models))
        year = r.get("year")
        year = int(year) if str(year).isdigit() and 1950 < int(year) < 2100 else 0
        cars[board_key(kind, board.strip())] = [i, year]
    return {"models": [list(m) for m in models], "cars": dict(sorted(cars.items()))}


def fetch():
    req = urllib.request.Request(URL, headers={"User-Agent": "kyiv-transport-data"})
    with urllib.request.urlopen(req, timeout=120) as r:
        z = zipfile.ZipFile(io.BytesIO(r.read()))
    records = []
    for n in z.namelist():
        if n.startswith("resources/") and n.endswith(".json"):
            records += json.loads(z.read(n).decode("utf-8-sig"))
    return records


def load(old, log=print, records=None):
    """Свежие модели, а если реестр недоступен или неполный — прежние."""
    try:
        fleet = build(records if records is not None else fetch())
        if len(fleet["cars"]) < MIN_CARS:
            raise ValueError(f"всего {len(fleet['cars'])} машин")
    except Exception as e:
        log("Реестр машин не загрузился — модели прежние:", e)
        return old
    names = collections.Counter(fleet["models"][i][0] for i, _ in fleet["cars"].values())
    log("Реестр машин:", len(fleet["cars"]), dict(names.most_common()))
    return fleet


def main():
    path = "app/src/main/assets/routes.bin"
    records = json.load(open(sys.argv[1], encoding="utf-8-sig")) if len(sys.argv) > 1 else None
    data = json.load(gzip.open(path))
    fleet = load(None, records=records)
    if not fleet:
        sys.exit(1)
    data["fleet"] = fleet
    data["built"] = time.strftime("%Y-%m-%d")
    with gzip.open(path, "wb", 9) as f:
        f.write(json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode())


if __name__ == "__main__":
    main()
