from tools.fixtures.datapack import Datapack
from tools.scenarios.tnt import Tnt, create_tnt_pack


class TntDrops(Tnt):
    description = "Compare empty, single and multi-stack blasts in the same wave"
    feature = "mixin.explosiondrops"
    probes = (*Tnt.probes, "explosion-drops")
    bursts = ()

    def build(self, pack: Datapack) -> None:
        create_tnt_pack(pack, single_drop=True)
