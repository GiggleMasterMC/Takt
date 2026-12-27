from tools.scenarios.tnt import Tnt


class TntWaves(Tnt):
    description = "Trace visibility and server work in 13-TNT waves"
    feature = "mixin.explosionvisibility"
    bursts = ()
    probes = (*Tnt.probes, "tnt-waves")
