#!/usr/bin/env python3
"""把背包图鉴每一行的内部大小（宽×深×高）按物品清单重写一遍，页首放一行说明。

    python3 scripts/bag_guide_sizes.py

改了清单里的 inside，或者图鉴加了新行，跑一次；GameTest BagGuideGameTest 会核对两边一致。
"""
import json
import re
from pathlib import Path

RESOURCES = Path(__file__).resolve().parent.parent / "server/src/main/resources"
GUIDE = RESOURCES / "data/bs3d/dialog/bag_guide.json"
NOTE = {"type": "minecraft:plain_message", "contents": {"translate": "guide.bs3d.bags.size_note"}}
ITEM = re.compile(r'^  id: "([^"]+)"|^    inside \{ width: (\d+) height: (\d+) depth: (\d+) \}', re.M)

sizes = {}
for registry in sorted(RESOURCES.glob("bs3d/*/items.txtpb")):
    item = None
    for match in ITEM.finditer(registry.read_text(encoding="utf-8")):
        if match[1]:
            item = match[1]
        else:
            width, height, depth = match.group(2, 3, 4)
            sizes[item] = f"{width}×{depth}×{height}"

guide = json.loads(GUIDE.read_text(encoding="utf-8"))
body = [entry for entry in guide["body"] if entry != NOTE]
for entry in body:
    if entry["type"] == "minecraft:item":
        entry["description"]["contents"]["extra"][0]["text"] = f"  {sizes[entry['item']['id']]}  "
guide["body"] = [NOTE] + body
GUIDE.write_text(json.dumps(guide, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(sum(entry["type"] == "minecraft:item" for entry in body), "行")
