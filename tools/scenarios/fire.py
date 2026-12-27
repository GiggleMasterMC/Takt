from tools.benchmark.metrics import Metric, Role, Source
from tools.fixtures.datapack import StressSetup, count_entities
from tools.fixtures.entities import FIRE_PEN, fire_animals
from tools.fixtures.structures import pen
from tools.scenarios._arena import Arena


class Fire(Arena):
    description = "Burning sheep with regeneration in a covered pen"
    expected = {"fire_animals": FIRE_PEN.size, "burning_animals": FIRE_PEN.size}
    metrics = (
        Metric("fire_animals", "sheep", Role.WORK, Source.SNAPSHOT),
        Metric("burning_animals", "sheep", Role.WORK, Source.SNAPSHOT),
    )

    def populate(self, setup: StressSetup) -> None:
        setup.terrain.extend(pen(-48, -22, -48, -28))
        setup.spawn.extend(fire_animals())
        setup.counters.extend(
            [
                count_entities("fire_animals", "@e[tag=tbs_fire]"),
                count_entities(
                    "burning_animals", "@e[tag=tbs_fire,predicate=takt_stress:burning]"
                ),
            ]
        )
        setup.pack.predicate(
            "burning",
            {
                "type": "minecraft:entity_properties",
                "entity": "this",
                "predicate": {"flags": {"is_on_fire": True}},
            },
        )
