#!/usr/bin/env python3
"""Проверка tools/metro.py: python3 tools/test_metro.py"""
import metro

assert metro.secs("05:51") == 5 * 3600 + 51 * 60
assert metro.secs("00:02:05") == 24 * 3600 + 125, "после полуночи — тот же день метро"
assert metro.span("11:00 -7:30") == [660, 450]
assert metro.span("10:00-10:15 ") == [600, 615]
# Битые данные не должны стереть прежний график.
broken = {"stops": {"features": []}, "periods": {"features": []}, "lines": {"features": []}}
assert metro.load("прежний", log=lambda *a: None, src=broken) == "прежний"
print("ok")
