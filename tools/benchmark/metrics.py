"""Metric descriptions shared by benchmark definitions and offline reports"""

from dataclasses import asdict, dataclass
from enum import StrEnum
import re
from typing import cast


class Role(StrEnum):
    WORK = "work"
    PERFORMANCE = "performance"
    DIAGNOSTIC = "diagnostic"


class Source(StrEnum):
    SNAPSHOT = "snapshot"
    DELTA = "delta"
    PROBE = "probe"


@dataclass(frozen=True, slots=True)
class Metric:
    name: str
    unit: str
    role: Role
    source: Source
    file: str = ""

    def __post_init__(self) -> None:
        if not re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_]*", self.name):
            raise ValueError(f"Invalid metric name: {self.name!r}")
        if not self.unit.strip() or not self.unit.isprintable():
            raise ValueError(f"Invalid unit for {self.name}")
        if self.source is Source.PROBE:
            if not re.fullmatch(r"taktbench-[a-zA-Z0-9_-]+\.json", self.file):
                raise ValueError(f"Invalid probe file for {self.name}")
        elif self.file:
            raise ValueError(f"Unexpected file for {self.name}")

    @property
    def keys(self) -> tuple[str, ...]:
        if self.source is Source.SNAPSHOT:
            return f"start_{self.name}", f"end_{self.name}"
        return (self.name,)


def validate_metrics(metrics: tuple[Metric, ...]) -> None:
    if not any(m.role is Role.WORK for m in metrics):
        raise ValueError("A benchmark needs at least one work metric")
    keys = [key for metric in metrics for key in metric.keys]
    if len(set(keys)) != len(keys) or len({m.name for m in metrics}) != len(metrics):
        raise ValueError("Duplicate metric name or output key")


def describe(metrics: tuple[Metric, ...]) -> list[dict[str, str]]:
    validate_metrics(metrics)
    return [asdict(metric) for metric in metrics]


def parse_metrics(raw: object) -> tuple[Metric, ...]:
    if not isinstance(raw, list):
        raise ValueError("Expected a saved metrics array")
    result: list[Metric] = []
    for value in cast(list[object], raw):
        if not isinstance(value, dict):
            raise ValueError("Expected a metric object")
        fields = cast(dict[str, str], value)
        if fields.keys() != {"name", "unit", "role", "source", "file"} or any(
            type(field) is not str for field in fields.values()
        ):
            raise ValueError(f"Invalid metric fields: {fields!r}")
        result.append(
            Metric(
                fields["name"],
                fields["unit"],
                Role(fields["role"]),
                Source(fields["source"]),
                fields["file"],
            )
        )
    metrics = tuple(result)
    validate_metrics(metrics)
    return metrics
