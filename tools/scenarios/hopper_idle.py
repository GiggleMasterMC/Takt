from tools.fixtures.hoppers import HopperBank
from tools.scenarios.hopper_transfer import HopperTransfer


class HopperIdle(HopperTransfer):
    description = "Redstone-locked hoppers between stocked and empty barrels"
    bank = HopperBank(locked=True)
