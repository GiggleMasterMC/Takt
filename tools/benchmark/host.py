"""Host counters at phase boundaries, outside the server's tick loop"""

from collections.abc import Generator
from contextlib import contextmanager
import ctypes
from pathlib import Path
import sys
from time import monotonic_ns, time_ns

import psutil

from tools.benchmark.inputs import write_json


def process_times(server: int) -> dict[tuple[int, float, str], float]:
    totals: dict[tuple[int, float, str], float] = {}
    for process in psutil.process_iter():
        if process.pid in (0, server):
            continue
        try:
            with process.oneshot():
                cpu = process.cpu_times()
                totals[process.pid, process.create_time(), process.name()] = (
                    cpu.user + cpu.system
                )
        except psutil.Error:
            continue
    return totals


def temperature() -> float | None:
    if sys.platform == "linux":
        sensors = psutil.sensors_temperatures()
        return max(
            (
                s.current
                for key in ("coretemp", "k10temp", "zenpower")
                for s in sensors.get(key, [])
            ),
            default=None,
        )
    return None


class Performance(ctypes.Structure):
    _fields_ = [("status", ctypes.c_uint32), ("value", ctypes.c_double)]


@contextmanager
def performance_counters(cpus: tuple[int, ...]) -> Generator[dict[int, float]]:
    """Windows reports active frequency relative to nominal, including boost above 100%"""
    values: dict[int, float] = {}
    if sys.platform != "win32":
        yield values
        return
    pdh = ctypes.WinDLL("pdh")
    query = ctypes.c_void_p()
    if pdh.PdhOpenQueryW(None, 0, ctypes.byref(query)):
        yield values
        return
    try:
        handles: dict[int, ctypes.c_void_p] = {}
        for cpu in cpus:
            counter = ctypes.c_void_p()
            name = rf"\Processor Information(0,{cpu})\% Processor Performance"
            if not pdh.PdhAddEnglishCounterW(query, name, 0, ctypes.byref(counter)):
                handles[cpu] = counter
        initial = pdh.PdhCollectQueryData(query)
        yield values
        if initial or pdh.PdhCollectQueryData(query):
            return
        for cpu, handle in handles.items():
            result = Performance()
            # PDH_FMT_DOUBLE | PDH_FMT_NOCAP100
            status = pdh.PdhGetFormattedCounterValue(
                handle, 0x8200, None, ctypes.byref(result)
            )
            if not status and result.status in (0, 1):
                values[cpu] = result.value
    finally:
        pdh.PdhCloseQuery(query)


@contextmanager
def observe(path: Path, cpus: tuple[int, ...]) -> Generator[None]:
    with performance_counters(cpus) as performance:
        psutil.cpu_percent(percpu=True)
        epoch = time_ns()
        start = monotonic_ns()
        yield
        elapsed = monotonic_ns() - start
        load = psutil.cpu_percent(percpu=True)
    write_json(
        path,
        {
            "startEpochNanos": epoch,
            "elapsedNanos": elapsed,
            "cpuPercent": load,
            "performancePercent": performance,
            "cpuTemperatureC": temperature(),
            "availableBytes": psutil.virtual_memory().available,
        },
    )


@contextmanager
def background_load(directory: Path, server: int) -> Generator[None]:
    # Enumerating processes between phases gives the compiler extra time before measurement
    before = process_times(server)
    start = monotonic_ns()
    yield
    elapsed = monotonic_ns() - start
    busy = sorted(
        (
            (seconds - before[key], key[2])
            for key, seconds in process_times(server).items()
            if key in before and seconds > before[key]
        ),
        reverse=True,
    )
    write_json(
        directory / "taktbench-background.json",
        {
            "elapsedNanos": elapsed,
            "otherProcesses": [
                {"name": name, "cpuMillis": round(delta * 1000, 2)}
                for delta, name in busy[:5]
            ],
        },
    )
