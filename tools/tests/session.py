"""One test case owns one server, including any restarts"""

from dataclasses import dataclass
import json

from tools.matrix import ModSet
from tools.server import Console, Server
from tools.takt import FeatureStatus, RuntimeState
from tools.variant import ResolvedVariant


@dataclass(frozen=True, slots=True)
class Case:
    name: str
    mods: tuple[str, ...] = ("fabric-api", "carpet")
    disable: tuple[str, ...] = ()
    enable: tuple[str, ...] = ()
    exclude: tuple[str, ...] = ()
    starts: int = 1
    expected: tuple[tuple[str, FeatureStatus], ...] = ()


@dataclass(frozen=True, slots=True)
class Session:
    server: Server
    case: Case
    mods: ModSet
    variant: ResolvedVariant

    def start(self, log_name: str) -> Console:
        console = self.server.start(log_name)
        if "BLOCK_TRAVERSAL_PARITY_OK" not in console.read_log():
            raise AssertionError(f"Missing traversal probe result in {console.log}")
        state = RuntimeState.capture(self.server, self.variant)
        console.log.with_suffix(".json").write_text(
            json.dumps(state.as_dict(), indent=2) + "\n", encoding="utf-8"
        )
        state.validate(
            self.variant,
            self.mods.required,
            self.mods.environment.mods.exclude,
            dict(self.case.expected),
        )
        return console
