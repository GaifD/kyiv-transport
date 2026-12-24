#!/usr/bin/env python3
"""Проверка tools/fleet.py: python3 tools/test_fleet.py"""
from fleet import build, load


def rec(uid, brand, model, body="", low="True", year=2020):
    return {"uid": uid, "brand": brand, "model": model, "bodyType": body, "isLowFloor": low, "year": year}


f = build([
    rec("3_4664", "МАЗ", "215-069"),
    rec("1_027", "Tatra", "Т-3М", "Трамвай одинарний", "False", 1985),
    rec("1_5014", "Татра Юг", "К1Т306", "Трамвай трисекційний"),
    rec("2_4376", "Богдан", "Т 90117", "Тролейбус зчленований", year=0),
    rec("3_9999", "Новый", "X-1"),
    rec("3_2207", " ", " "),
])
got = {k: (*f["models"][i], y) for k, (i, y) in f["cars"].items()}
assert got == {
    "3_4664": ("МАЗ-215", 1, 1, 2020),
    "1_27": ("Tatra T6B5", 0, 0, 1985),
    "1_5014": ("Татра-Юг К1Т306", 1, 1, 2020),
    "2_4376": ("Богдан Т901.17", 1, 1, 0),
    "3_9999": ("Новый X-1", 1, 0, 2020),
}, got
# Неполная выгрузка не должна стереть прежние модели.
assert load("прежние", log=lambda *a: None, records=[rec("3_1", "МАЗ", "203")]) == "прежние"
print("ok")
