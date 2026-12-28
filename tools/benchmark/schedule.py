"""Balanced orders shared by previews, measurements and offline analysis"""

from dataclasses import dataclass
from enum import StrEnum
from typing import TypeVar

from tools.variant import ResolvedVariant, Variant


WARMUP_TICKS = 7_200
MEASUREMENT_TICKS = 2_400


def tick_windows(continuous: bool) -> tuple[int, int]:
    return (40_800, 12_000) if continuous else (WARMUP_TICKS, MEASUREMENT_TICKS)


T = TypeVar("T")


class Order(StrEnum):
    ABBA = "ABBA"
    BAAB = "BAAB"
    AAAA = "AAAA"
    BBBB = "BBBB"

    @property
    def control(self) -> bool:
        return self in (Order.AAAA, Order.BBBB)

    def pairs(self, baseline: T, candidate: T) -> tuple[tuple[T, T], tuple[T, T]]:
        a, b, c, d = self.sequence(baseline, candidate)
        return (a, b), (c, d)

    def sequence(self, baseline: T, candidate: T) -> tuple[T, ...]:
        return tuple(baseline if label == "A" else candidate for label in self)


@dataclass(frozen=True, slots=True)
class Comparison:
    baseline: Variant
    candidate: Variant
    order: Order = Order.ABBA

    def __post_init__(self) -> None:
        if self.baseline.name.casefold() == self.candidate.name.casefold():
            raise ValueError("Variant labels must be unique ignoring case")

    def resolve(self) -> tuple[ResolvedVariant, ResolvedVariant]:
        left, right = self.baseline.resolve(), self.candidate.resolve()
        if not self.order.control and left.build == right.build:
            # A group owns switches but does no work of its own
            if left.enabled - left.groups == right.enabled - right.groups:
                raise ValueError(
                    "No build or feature changes after applying defaults and group switches"
                )
        return left, right

    def schedule(self) -> tuple[Variant, ...]:
        return self.order.sequence(self.baseline, self.candidate)
