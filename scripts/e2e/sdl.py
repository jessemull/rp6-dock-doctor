"""Builds a virtual controller from its entry in the app's bundled controller database."""

import pathlib

import pads

DATABASE = pathlib.Path(__file__).resolve().parents[2] / "android/data/src/main/assets/gamecontrollerdb.txt"


# What Android's uinput command reports as the driver version of a virtual pad.
VERSION = 1


def entry(vendor, product, version=VERSION):
    """The entry the app picks for this USB pad: its exact version, else the first one listed."""
    little = lambda number: f"{number & 0xff:02x}{number >> 8:02x}0000"
    matches = []
    for line in DATABASE.read_text().splitlines():
        guid = line.split(",", 1)[0].lower()
        # Characters 4-8 hold a name checksum; 28-32 name the driver variant and are left empty.
        if (len(guid) == 32 and guid[:4] == "0300" and guid[8:16] == little(vendor)
                and guid[16:24] == little(product) and guid[28:] == "0000"
                and "platform:Linux" in line):
            matches.append((guid[24:28] == little(version)[:4], line))
    if not matches:
        raise LookupError(f"no Linux entry for {vendor:04x}:{product:04x}")
    line = next((line for exact, line in matches if exact), matches[0][1])
    return dict(part.split(":", 1) for part in line.split(",")[2:] if ":" in part)


def controller(name, identity):
    """A pad with exactly the keys and axes its entry refers to, and that entry."""
    mapping = entry(*identity)
    values = [value.lstrip("+-~").rstrip("~") for key, value in mapping.items() if key != "platform"]
    buttons = max(int(v[1:]) for v in values if v.startswith("b")) + 1
    axes = max(int(v[1:]) for v in values if v.startswith("a")) + 1
    # SDL numbers keys from BTN_GAMEPAD upwards, and axes by their code with the hat left out.
    keys = [304 + index for index in range(buttons)]
    codes = list(range(axes))
    if any(v.startswith("h") for v in values):
        codes += [pads.HAT_X, pads.HAT_Y]
    pad = pads.Pad(name, identity, keys, codes)
    pad.triggers = tuple(
        codes[int(mapping[k].lstrip("+-~").rstrip("~")[1:])]
        for k in ("lefttrigger", "righttrigger") if mapping.get(k, "").lstrip("+-~").startswith("a")
    )
    return pad, mapping
