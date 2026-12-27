"""Local-only mod settings and per-launch CPU affinity"""

from collections.abc import Generator
from contextlib import contextmanager
import ctypes
from ctypes import wintypes
import json
import os
from pathlib import Path
import socket
import sys
from typing import cast

from tools.server.config import LOOPBACK, local_port, write_properties


def configure_mods(directory: Path) -> None:
    # Simple Voice Chat opens a separate UDP listener even when Minecraft uses port zero
    port = local_port(socket.SOCK_DGRAM)
    write_properties(
        directory / "config/voicechat/voicechat-server.properties",
        {
            "bind_address": LOOPBACK,
            "port": port,
            "voice_host": f"{LOOPBACK}:{port}",
        },
    )
    spark = directory / "config/spark/config.json"
    spark.parent.mkdir(parents=True, exist_ok=True)
    config = (
        cast(dict[str, object], json.loads(spark.read_text(encoding="utf-8")))
        if spark.is_file()
        else {}
    )
    config["backgroundProfiler"] = False
    spark.write_text(json.dumps(config, indent=4) + "\n", encoding="utf-8")


@contextmanager
def pinned_process(cpus: tuple[int, ...]) -> Generator[None]:
    if sys.platform == "linux":
        allowed = os.sched_getaffinity(0)
        requested = set(cpus)
        if not requested.issubset(allowed):
            raise ValueError(
                f"CPUs {cpus} are outside the process affinity mask {sorted(allowed)}"
            )
        core_ids = {
            Path(f"/sys/devices/system/cpu/cpu{cpu}/topology/thread_siblings_list")
            .read_text(encoding="utf-8")
            .strip()
            for cpu in cpus
        }
        if len(core_ids) != len(cpus):
            raise ValueError("Select one CPU per physical core")
        os.sched_setaffinity(0, requested)
        try:
            yield
        finally:
            os.sched_setaffinity(0, allowed)
        return
    if sys.platform != "win32":
        raise ValueError("CPU affinity is supported on Windows and Linux")

    # Child processes inherit the launcher's temporary affinity mask on Windows
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.GetCurrentProcess.restype = wintypes.HANDLE
    kernel.GetProcessAffinityMask.argtypes = (
        wintypes.HANDLE,
        ctypes.POINTER(ctypes.c_size_t),
        ctypes.POINTER(ctypes.c_size_t),
    )
    kernel.SetProcessAffinityMask.argtypes = (wintypes.HANDLE, ctypes.c_size_t)
    process = kernel.GetCurrentProcess()
    allowed, system = ctypes.c_size_t(), ctypes.c_size_t()
    if not kernel.GetProcessAffinityMask(
        process, ctypes.byref(allowed), ctypes.byref(system)
    ):
        raise ctypes.WinError(ctypes.get_last_error())
    mask = sum(1 << cpu for cpu in cpus)
    if mask & ~allowed.value:
        raise ValueError(
            f"CPUs {cpus} are outside the process affinity mask {allowed.value:#x}"
        )
    get_cores = kernel.GetLogicalProcessorInformationEx
    get_cores.argtypes = (ctypes.c_int, ctypes.c_void_p, ctypes.POINTER(wintypes.DWORD))
    get_cores.restype = wintypes.BOOL
    record_size = wintypes.DWORD()
    get_cores(0, None, ctypes.byref(record_size))
    records = ctypes.create_string_buffer(record_size.value)
    if not get_cores(0, records, ctypes.byref(record_size)):
        raise ctypes.WinError(ctypes.get_last_error())
    # The core record header is followed by a GROUP_AFFINITY for its logical CPUs
    offset = 0
    matched = 0
    while offset < record_size.value:
        kind, length = (ctypes.c_uint32 * 2).from_buffer(records, offset)
        if kind == 0:
            core = ctypes.c_size_t.from_buffer(records, offset + 32).value
            group = ctypes.c_uint16.from_buffer(
                records, offset + 32 + ctypes.sizeof(ctypes.c_size_t)
            ).value
            if group == 0 and mask & core:
                matched += 1
        offset += length
    if matched != len(cpus):
        raise ValueError(
            "Select one CPU per physical core in the first Windows processor group"
        )
    if not kernel.SetProcessAffinityMask(process, mask):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        yield
    finally:
        if not kernel.SetProcessAffinityMask(process, allowed.value):
            raise ctypes.WinError(ctypes.get_last_error())
