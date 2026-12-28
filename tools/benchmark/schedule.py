"""One balanced order for previews, measurements and analysis"""

from dataclasses import dataclass
from typing import TypeVar

from tools.variant import ResolvedVariant, Variant


WARMUP_TICKS = 7_200
MEASUREMENT_TICKS = 2_400

T = TypeVar("T")


def orders(baseline: T, candidate: T) -> tuple[tuple[T, T], tuple[T, T]]:
    return (baseline, candidate), (candidate, baseline)


@dataclass(frozen=True, slots=True)
class Comparison:
    baseline: Variant
    candidate: Variant

    def __post_init__(self) -> None:
        if self.baseline.name.casefold() == self.candidate.name.casefold():
            raise ValueError("Variant labels must be unique ignoring case")

    def resolve(self) -> tuple[ResolvedVariant, ResolvedVariant]:
        left, right = self.baseline.resolve(), self.candidate.resolve()
        if left.build == right.build:
            # A group owns switches but does no work of its own
            if left.enabled - left.groups == right.enabled - right.groups:
                raise ValueError(
                    "No build or feature changes after applying defaults and group switches"
                )
        return left, right

    def schedule(self) -> tuple[Variant, ...]:
        return tuple(v for pair in orders(self.baseline, self.candidate) for v in pair)
