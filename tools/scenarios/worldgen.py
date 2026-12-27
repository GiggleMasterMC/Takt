"""Measure Chunky completion over identical circles on fresh world copies"""

import re

from tools.analysis.report import WORLDGEN_METRICS
from tools.benchmark.scenario import Generation, Region
from tools.server import Console


class Worldgen(Generation):
    description = "Generate a circular region with Chunky"
    requires = ("chunky",)
    metrics = WORLDGEN_METRICS

    def setup(self, console: Console, region: Region) -> None:
        x, z = region.center
        console.query(f"chunky world {region.dimension}", r"World changed")
        console.query("chunky shape circle", r"Shape changed")
        console.query(f"chunky center {x} {z}", r"Center changed")
        console.query(f"chunky radius {region.radius}", r"Radius changed")

    def generate(self, console: Console, region: Region) -> int:
        console.query("chunky start", r"Task started", 20)
        event = console.expect(
            rf"Task finished for {re.escape(region.dimension)}\. Processed: ([\d,._ ]+) chunks",
            900,
        )
        return int(re.sub(r"\D", "", event[1]))
