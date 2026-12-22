"""Готовит файлы для GitHub Release: python3 tools/release.py <apk> <папка>
Печатает номер версии. update.json читает приложение (data/Updater.kt)."""
import hashlib
import json
import pathlib
import re
import shutil
import sys

apk, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
gradle = pathlib.Path("app/build.gradle.kts").read_text(encoding="utf-8")
name = re.search(r'versionName = "([^"]+)"', gradle)[1]
code = int(re.search(r"versionCode = (\d+)", gradle)[1])
news = re.search(rf"^## {re.escape(name)}\n(.*?)(?=^## |\Z)", pathlib.Path("NEWS.md").read_text(encoding="utf-8"), re.M | re.S)
if not news or not news[1].strip():
    sys.exit(f"В NEWS.md нет раздела «## {name}»")
notes = news[1].strip()

out.mkdir(parents=True, exist_ok=True)
data = apk.read_bytes()
shutil.copy(apk, out / f"kyiv-transport-v{name}.apk")
(out / "notes.md").write_text(notes + "\n", encoding="utf-8")
(out / "update.json").write_text(json.dumps(
    {"code": code, "name": name, "notes": notes, "size": len(data), "sha256": hashlib.sha256(data).hexdigest()},
    ensure_ascii=False, indent=1), encoding="utf-8")
print(name)
