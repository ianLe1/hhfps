#!/usr/bin/env python3
"""Generate the bundled offline catalog + attachment table from a TaCZ gun pack.

The client only receives TaCZ's common index from the server (gun pack sync on join), so an offline
main menu cannot classify guns or list attachments by itself. We therefore ship a snapshot of the
default pack as resources:
  assets/hhfps/default_catalog.txt      slot|itemId|display        (display = K:<langKey> or literal)
  assets/hhfps/default_attachments.txt  gunId|attachmentId|type
Regenerate after a TACZ/addon update:  python3 tools/gen-default-catalog.py [pack-dir]
"""
import json
import os
import sys

PACK = sys.argv[1] if len(sys.argv) > 1 else "run/tacz/tacz_default_gun/data/tacz"
OUT_CATALOG = "src/main/resources/assets/hhfps/default_catalog.txt"
OUT_ATTACH = "src/main/resources/assets/hhfps/default_attachments.txt"

PRIMARY = {"rifle", "smg", "dmr", "sniper", "shotgun", "mg"}
SECONDARY = {"pistol", "melee", "revolver"}
TACTICAL = {"rpg", "throwable", "grenade", "heavy"}

THROWABLES = ["lrtactical:m67", "lrtactical:rgn", "lrtactical:smoke_grenade",
              "lrtactical:flash_grenade", "lrtactical:molotov", "lrtactical:c4"]
THROWABLE_NAMES = {
    "lrtactical:m67": "M67 手雷", "lrtactical:rgn": "RGN 手雷",
    "lrtactical:smoke_grenade": "M18 烟雾弹", "lrtactical:flash_grenade": "闪光弹",
    "lrtactical:molotov": "燃烧瓶", "lrtactical:c4": "C4 遥控炸药",
}
MELEE = ["lrtactical:karambit", "lrtactical:dagger", "lrtactical:baseball_bat"]
MELEE_NAMES = {"lrtactical:karambit": "爪刀", "lrtactical:dagger": "军用匕首", "lrtactical:baseball_bat": "棒球棍"}
SPECIALS = [
    ("hhfps:reactive_armor", "爆反装甲"), ("hhfps:mag_deflect", "磁偏转"),
    ("hhfps:supply_pack", "综合补给包"), ("hhfps:silent_boots", "静步鞋"),
    ("hhfps:exoskeleton", "外骨骼"), ("hhfps:defibrillator", "起搏器"),
    ("hhfps:rage_serum", "狂暴针剂"), ("hhfps:jet_pack", "喷气背包"),
    ("hhfps:hypersense_headset", "超感耳机"), ("hhfps:blast_canister", "自爆冷罐"),
    ("hhfps:flare", "信号弹"),
]


def load(path):
    with open(path, encoding="utf-8") as f:
        text = f.read()
    # the pack uses // comments; strip them for json parsing
    lines = [ln for ln in text.splitlines() if not ln.strip().startswith("//")]
    return json.loads("\n".join(lines))


def load_tags(tag_root):
    """tag name -> set of concrete ids (tags may reference other tags with a leading #)."""
    tags = {}
    for name in sorted(os.listdir(tag_root)):
        if not name.endswith(".json"):
            continue
        tag_id = "tacz:" + name[:-5]
        try:
            entries = load(os.path.join(tag_root, name))
        except Exception:
            continue
        tags[tag_id] = entries if isinstance(entries, list) else []

    def resolve(tag_id, seen=None):
        seen = seen or set()
        if tag_id in seen:
            return set()
        seen.add(tag_id)
        out = set()
        for entry in tags.get(tag_id, []):
            if not isinstance(entry, str):
                continue
            if entry.startswith("#"):
                out |= resolve(entry[1:], seen)
            else:
                out.add(entry if ":" in entry else "tacz:" + entry)
        return out

    return {tid: resolve(tid) for tid in tags}


def main():
    guns_dir = os.path.join(PACK, "index", "guns")
    att_dir = os.path.join(PACK, "index", "attachments")
    tag_dir = os.path.join(PACK, "tacz_tags", "attachments", "allow_attachments")

    tag_index = load_tags(os.path.join(PACK, "tacz_tags", "attachments"))

    attach_type = {}
    for name in sorted(os.listdir(att_dir)):
        if not name.endswith(".json"):
            continue
        att_id = "tacz:" + name[:-5]
        try:
            data = load(os.path.join(att_dir, name))
            attach_type[att_id] = str(data.get("type", "")).lower()
        except Exception:
            continue

    catalog = []
    attachments = []
    gun_count = {"primary": 0, "secondary": 0, "tactical": 0}
    for name in sorted(os.listdir(guns_dir)):
        if not name.endswith(".json"):
            continue
        gun_id = "tacz:" + name[:-5]
        try:
            data = load(os.path.join(guns_dir, name))
        except Exception:
            continue
        gtype = str(data.get("type", "")).lower()
        name_key = data.get("name") or f"tacz.gun.{name[:-5]}.name"
        if gtype in SECONDARY:
            slot = "secondary"
        elif gtype in TACTICAL:
            slot = "tactical"
        elif gtype in PRIMARY or not gtype:
            slot = "primary"
        else:
            continue
        gun_count[slot] += 1
        catalog.append(f"{slot}|{gun_id}|K:{name_key}")

        # compatibility from the pack's own tag file (only explicit ids are usable offline)
        tag_path = os.path.join(tag_dir, name)
        if os.path.isfile(tag_path):
            try:
                allowed = load(tag_path)
            except Exception:
                allowed = []
            expanded = set()
            for entry in allowed:
                if not isinstance(entry, str):
                    continue
                if entry.startswith("#"):
                    expanded |= tag_index.get(entry[1:], set())
                else:
                    expanded.add(entry if ":" in entry else "tacz:" + entry)
            for att in sorted(expanded):
                t = attach_type.get(att)
                if t in (None, "", "none"):
                    continue
                attachments.append(f"{gun_id}|{att}|{t}")

    for item in MELEE:
        catalog.append(f"secondary|{item}|{MELEE_NAMES[item]}")
    for item in THROWABLES:
        catalog.append(f"tactical|{item}|{THROWABLE_NAMES[item]}")
    for item, cn in SPECIALS:
        catalog.append(f"special|{item}|{cn}")

    os.makedirs(os.path.dirname(OUT_CATALOG), exist_ok=True)
    with open(OUT_CATALOG, "w", encoding="utf-8") as f:
        f.write("\n".join(catalog) + "\n")
    with open(OUT_ATTACH, "w", encoding="utf-8") as f:
        f.write("\n".join(attachments) + "\n")

    print(f"guns: primary={gun_count['primary']} secondary={gun_count['secondary']} tactical={gun_count['tactical']}")
    print(f"catalog lines: {len(catalog)}  attachment pairs: {len(attachments)}")
    print(f"-> {OUT_CATALOG}\n-> {OUT_ATTACH}")


if __name__ == "__main__":
    main()
