"""Read stack samples and GC events from JDK Flight Recorder output"""

from __future__ import annotations

from collections import Counter
from datetime import datetime
from pathlib import Path
import re
from statistics import median
import subprocess
from threading import Timer
from typing import IO, TYPE_CHECKING
from xml.etree import ElementTree as ET

if TYPE_CHECKING:
    from tools.analysis.report import TickSample


JFR_DURATION = re.compile(r"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?")
JFR_TIMEOUT_SECONDS = 300
STACK_DEPTH = 24


def duration_millis(value: object) -> float:
    match = JFR_DURATION.fullmatch(value) if isinstance(value, str) else None
    if match is None or not any(match.groups()):
        raise ValueError(f"Invalid JFR duration: {value!r}")
    hours, minutes, seconds = (float(part or 0) for part in match.groups())
    return (hours * 3600 + minutes * 60 + seconds) * 1000


def stack_path(event: ET.Element) -> tuple[str, ...]:
    frames: list[str] = []
    for method in event.iterfind(
        "struct[@name='stackTrace']/array[@name='frames']/struct/struct[@name='method']"
    ):
        owner = method.findtext("struct[@name='type']/value[@name='name']")
        name = method.findtext("value[@name='name']")
        if owner and name:
            frames.append(f"{owner.replace('/', '.')}.{name}")
    return tuple(frames)


def summarize_events(
    source: IO[bytes],
    window: tuple[int, int] | None,
    slow_ticks: tuple[TickSample, ...],
) -> str:
    threads: Counter[str] = Counter()
    paths: Counter[tuple[str, ...]] = Counter()
    worst = max(slow_ticks, key=lambda tick: tick.nanos, default=None)
    worst_paths: Counter[tuple[str, ...]] = Counter()
    heap: list[int] = []
    pauses: list[float] = []
    pause_windows: list[tuple[float, float]] = []
    # JFR expands class metadata for every frame, so release each event immediately
    for _, event in ET.iterparse(source):
        if event.tag != "event":
            continue
        timestamp = event.findtext("value[@name='startTime']")
        if not timestamp:
            raise ValueError("JFR event is missing its start time")
        instant = datetime.fromisoformat(timestamp)
        if instant.tzinfo is None:
            raise ValueError(f"JFR event has no offset: {timestamp}")
        millis = instant.timestamp() * 1000
        if window is not None and not window[0] <= millis <= window[1]:
            event.clear()
            continue
        kind = event.get("type")
        if kind == "jdk.ExecutionSample":
            thread = event.findtext(
                "struct[@name='sampledThread']/value[@name='javaName']"
            )
            threads[thread or "unknown"] += 1
            path = stack_path(event)
            if path:
                paths[path[:3]] += 1
                if (
                    worst is not None
                    and thread == "Server thread"
                    and 0 <= millis * 1e6 - worst.start_epoch_nanos < worst.nanos
                ):
                    worst_paths[path] += 1
        elif (
            kind == "jdk.GCHeapSummary"
            and event.findtext("value[@name='when']") == "After GC"
        ):
            used = int(event.findtext("value[@name='heapUsed']") or "-1")
            if used < 0:
                raise ValueError("Invalid JFR heapUsed")
            heap.append(used)
        elif kind == "jdk.GCPhasePause":
            duration = duration_millis(event.findtext("value[@name='duration']"))
            pauses.append(duration)
            pause_windows.append((millis, millis + duration))
        event.clear()
    scope = (
        "measurement window, by event start"
        if window is not None
        else "recording-wide, no measurement timestamps"
    )
    heap_text = (
        f"{median(heap) / 2**20:.2f} MiB median ({len(heap)} events)"
        if heap
        else "no after-GC samples"
    )
    max_pause = f"{max(pauses):.3f} ms" if pauses else "n/a (no pause events)"
    summary = (
        f"JFR ({scope}) heap after GC: {heap_text} | "
        f"GC pauses: {len(pauses)}, total {sum(pauses):.3f} ms, max {max_pause}"
    )
    if slow_ticks:
        paused = [
            sample
            for sample in slow_ticks
            if any(
                sample.start_epoch_nanos / 1e6 < pause_end
                and (sample.start_epoch_nanos + sample.nanos) / 1e6 > pause_start
                for pause_start, pause_end in pause_windows
            )
        ]
        summary += (
            f" | GC overlap at or above p99: {len(paused)}/{len(slow_ticks)} ticks"
        )
        if any(sample.queue_growths for sample in slow_ticks):
            summary += f" | Growths on overlapping ticks: {sum(s.queue_growths for s in paused)}"
    summary += f" | Execution samples: {threads.total()}"
    if threads:
        summary += " | Threads: " + ", ".join(
            f"{name}={count}" for name, count in threads.most_common(5)
        )
    for frames, count in paths.most_common(3):
        summary += f"\n    {count} samples: {' <- '.join(frames)}"
    if worst is not None:
        summary += f"\n    Server stack at tick {worst.tick}: "
        if worst_paths:
            frames, count = worst_paths.most_common(1)[0]
            summary += f"{count}/{worst_paths.total()} samples: {' <- '.join(frames)}"
        else:
            summary += "no samples"
    return summary


def jfr_summary(
    tool: Path,
    path: Path,
    window: tuple[int, int] | None,
    slow_ticks: tuple[TickSample, ...],
) -> str:
    if not path.is_file():
        raise ValueError(f"Missing {path.name}")
    command = (
        tool,
        "print",
        "--xml",
        "--stack-depth",
        str(STACK_DEPTH),
        "--events",
        "jdk.GCHeapSummary,jdk.GCPhasePause,jdk.ExecutionSample",
        path,
    )
    with subprocess.Popen(command, stdout=subprocess.PIPE) as process:
        assert process.stdout is not None
        timer = Timer(JFR_TIMEOUT_SECONDS, process.kill)
        timer.start()
        try:
            summary = summarize_events(process.stdout, window, slow_ticks)
            if process.wait():
                raise subprocess.CalledProcessError(process.returncode, command)
            return summary
        except ET.ParseError as error:
            raise ValueError(f"Invalid or truncated JFR output: {error}") from error
        finally:
            timer.cancel()
            if process.poll() is None:
                process.kill()
