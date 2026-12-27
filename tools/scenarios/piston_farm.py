from tools.fixtures.pistons import PistonLayout
from tools.scenarios.pistons import Pistons


class PistonFarm(Pistons):
    description = "Alternating slime and honey rows with concrete tips"
    probes = ("piston-movement",)
    layout = PistonLayout(sticky_blocks=10)
