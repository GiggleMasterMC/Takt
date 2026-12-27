"""Check requested instrumentation against the selected benchmark JAR"""

import json
from pathlib import Path
import re
from typing import cast
from zipfile import ZipFile


def validate_ids(ids: tuple[str, ...]) -> None:
    if len(set(ids)) != len(ids):
        raise ValueError(f"Duplicate probe ID in {ids}")
    for name in ids:
        if not re.fullmatch(r"[a-z][a-z0-9]*(?:-[a-z0-9]+)*", name):
            raise ValueError(f"Invalid probe ID {name!r}")


def check_probes(
    jar: Path, samples: tuple[str, ...] = (), replays: tuple[str, ...] = ()
) -> None:
    with ZipFile(jar) as archive:
        try:
            catalog = json.loads(archive.read("taktbench-probes.json"))
        except KeyError as error:
            raise ValueError(
                f"{jar} lacks taktbench-probes.json. Build benchmarkProbeJar"
            ) from error
    if not isinstance(catalog, dict):
        raise ValueError(f"Invalid probe catalog in {jar}")
    known: tuple[str, ...] = ()
    for kind, selection in (("samples", samples), ("replays", replays)):
        validate_ids(selection)
        ids = cast(dict[str, object], catalog).get(kind)
        if not isinstance(ids, list) or not all(
            isinstance(item, str) for item in cast(list[object], ids)
        ):
            raise ValueError(f"Invalid {kind} in {jar}")
        entries = tuple(cast(list[str], ids))
        known += entries
        if missing := set(selection).difference(entries):
            raise ValueError(f"Unknown benchmark {kind} in {jar}: {sorted(missing)}")
    validate_ids(known)
