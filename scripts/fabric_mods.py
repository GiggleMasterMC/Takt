"""Read the top-level Fabric mods in a local test fixture"""

import json
from pathlib import Path
from typing import cast
from zipfile import ZipFile


def mod_id(jar: Path) -> str | None:
    with ZipFile(jar) as archive:
        try:
            raw = archive.read("fabric.mod.json")
        except KeyError:
            return None

    metadata: object = json.loads(raw)
    if isinstance(metadata, dict):
        identifier = cast(dict[str, object], metadata).get("id")
        if isinstance(identifier, str) and identifier.strip():
            return identifier
    raise ValueError(f"Missing or invalid Fabric mod ID in {jar}")


def installed_mods(directory: Path, omit: tuple[str, ...] = ()) -> dict[str, Path]:
    installed: dict[str, Path] = {}
    for jar in sorted(directory.glob("*.jar")):
        mod = mod_id(jar)
        if mod is None or mod in omit:
            continue
        if mod in installed:
            raise ValueError(f"Duplicate mod {mod}: {installed[mod]} and {jar}")
        installed[mod] = jar
    return installed
