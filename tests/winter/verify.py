"""Static Winter asset, Android resource and wiring checks. Does not run the app."""
from pathlib import Path
import gzip
import hashlib
import json
import re
import struct
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main"
assets = root / "assets/winter"
ui = root / "java/org/telegram/ui"
winter = ui / "jerkgram/winter"
catalog = json.loads((assets / "catalog.json").read_text())
arts = {"argent2", "chime", "cross", "frost", "kasumi", "pole", "wired"}
assert set(catalog["geometry"]) == arts
files = {"Plane.svg", "SGSnowflake.png", "catalog.json"}
for art, layout in catalog["geometry"].items():
    assert len(layout["anchor"]) == 2 and layout["sideAt120"] > 0
    for field in ("hitAt120", "motion"):
        x, y, w, h = layout[field]
        assert w > 0 and h > 0
    clips = layout["clipsInSourceOrder"]
    assert len(set(clips)) == 10
    poster = clips[0].replace("-Entry.tgs", "-Poster.png")
    files.add(poster)
    for name, kind in zip(clips, ["Entry", "Idle"] + ["Ambient"] * 3 + ["Tap"] * 3 + ["Hide", "Restore"]):
        assert "-" + art + "-" + kind in name, name
        info = catalog["clips"][name]
        data = (assets / name).read_bytes()
        assert name not in files and info["art"] == art
        assert hashlib.sha256(data).hexdigest() == info["sha256"]
        clip = json.loads(gzip.decompress(data))
        assert [clip["w"], clip["h"]] == info["size"] == [512, 512]
        assert clip["fr"] == info["fps"] == 60
        assert clip["ip"] == info["in"] == 0 and clip["op"] == info["out"] > 0
        if kind == "Idle":
            assert info["out"] == (180 if art in {"cross", "wired"} else 1)
        files.add(name)
assert len(catalog["clips"]) == 70 and files == {p.name for p in assets.iterdir()}
for path in assets.glob("*.png"):
    raw = path.read_bytes()
    assert raw.startswith(b"\x89PNG\r\n\x1a\n") and min(struct.unpack(">II", raw[16:24])) > 0
assert len(ET.parse(assets / "Plane.svg").findall(".//{*}path")) == 1
sources = "\n".join(p.read_text() for p in winter.glob("*.java"))
keys = set(re.findall(r"R\.string\.(JgWinter\w+)", sources))
for locale in ("values", "values-ru"):
    strings = ET.parse(root / "res" / locale / "strings.xml").findall("string")
    names = [s.get("name") for s in strings if s.get("name", "").startswith("JgWinter") and s.text]
    assert set(names) == keys and len(names) == len(keys)
for parent in ("JgAppearanceSettingsFragment", "JgSettingsFragment"):
    assert "WinterSettingsFragment.open(this)" in (ui / "jerkgram" / (parent + ".java")).read_text()
assert (ui / "ActionBar/BaseFragment.java").read_text().count("WinterScreen.bind(") == 1
assert (ui / "ProfileActivity.java").read_text().count("addView(winterDecoration,") == 1
assert "UserObject.isBot(user)" in sources and "user.username" not in sources
assert "sendRequest(" not in sources
assert 'getSharedPreferences("jg_winter"' in sources
assert "getClientUserId()" in sources and '"exception." + owner + "." + target' in sources
assert "removeOnPowerSaverAppliedListener" in sources and "unregisterContentObserver" in sources
assert "decoder.recycle()" in sources and "if (closed || pending)" in sources
print(f"OK: {len(files)} assets, 70 TGS, 7 decorations, {len(keys)} RU/EN strings, Android source wiring")
