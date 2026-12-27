"""Read the top-level Fabric mods in a local test fixture"""

from collections.abc import Mapping
import json
import shutil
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
        if mod is None:
            continue
        if mod in installed:
            raise ValueError(f"Duplicate mod {mod}: {installed[mod]} and {jar}")
        installed[mod] = jar
    return {mod: jar for mod, jar in installed.items() if mod not in omit}


def check_jar_names(mods: Mapping[str, Path]) -> None:
    """All selected JARs share one directory, including on Windows"""
    owners: dict[str, str] = {}
    for mod, jar in mods.items():
        name = jar.name.casefold()
        if name in owners:
            raise ValueError(
                f"JAR name collision for {owners[name]} and {mod}: {jar.name}"
            )
        owners[name] = mod


class Mods:
    def __init__(self, directory: Path):
        self.directory = directory

    def disable(self, identifier: str) -> None:
        installed_mods(self.directory)[identifier].unlink()

    def install(self, jar: Path) -> None:
        identifier = mod_id(jar)
        if not identifier:
            raise ValueError(f"No Fabric mod in {jar}")
        if identifier in installed_mods(self.directory):
            raise ValueError(f"Already installed: {identifier}")
        self.directory.mkdir(exist_ok=True)
        with jar.open("rb") as source, (self.directory / jar.name).open("xb") as target:
            shutil.copyfileobj(source, target)
