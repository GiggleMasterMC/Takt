from tools.fixtures.pistons import PistonLayout
from tools.scenarios.piston_farm import PistonFarm


class PistonSingle(PistonFarm):
    description = "Sixteen isolated sticky pistons pushing one concrete block each"
    parameter = None
    layout = PistonLayout(isolated=True)
