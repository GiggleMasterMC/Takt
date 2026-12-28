from tools.benchmark.metrics import Metric, Role, Source
from tools.fixtures.pistons import PistonLayout
from tools.scenarios.pistons import Pistons


OUTPUT = "taktbench-pistons.json"


class PistonFarm(Pistons):
    description = "Alternating slime and honey rows with concrete tips"
    probes = ("piston-movement",)
    metrics = (
        *Pistons.metrics,
        Metric("movements", "moves", Role.WORK, Source.PROBE, OUTPUT),
        Metric("resolutions", "calls", Role.DIAGNOSTIC, Source.PROBE, OUTPUT),
        Metric("airNeighbors", "blocks", Role.DIAGNOSTIC, Source.PROBE, OUTPUT),
        Metric("pistonTicks", "ticks", Role.WORK, Source.PROBE, OUTPUT),
        Metric(
            "pistonListeners", "registrations", Role.DIAGNOSTIC, Source.PROBE, OUTPUT
        ),
        Metric(
            "otherListeners", "registrations", Role.DIAGNOSTIC, Source.PROBE, OUTPUT
        ),
        Metric("resolveNanos", "ns", Role.PERFORMANCE, Source.PROBE, OUTPUT),
        Metric("moveNanos", "ns", Role.PERFORMANCE, Source.PROBE, OUTPUT),
    )
    layout = PistonLayout(sticky_blocks=10)
