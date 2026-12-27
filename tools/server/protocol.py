"""Offline login through configuration on the local Minecraft 26.3 test server"""

import json
import socket
import struct
import uuid
from contextlib import contextmanager
from time import monotonic
from pathlib import Path
from typing import BinaryIO, Generator
from zipfile import ZipFile

from .config import LOOPBACK, SERVER_JAR

PROTOCOL = 777  # Minecraft 26.3 protocol version


def varint(value: int) -> bytes:
    encoded = bytearray()
    while value >= 128:
        encoded.append(128 | (value & 127))
        value >>= 7
    return bytes(encoded) + bytes([value])


def text(value: str) -> bytes:
    data = value.encode("utf-8")
    return varint(len(data)) + data


def read_varint(stream: BinaryIO) -> int:
    result = 0
    for shift in range(0, 35, 7):
        if not (byte := stream.read(1)):
            raise EOFError("Server closed the connection during login")
        result |= (byte[0] & 127) << shift
        if byte[0] < 128:
            return result
    raise ValueError("Invalid VarInt")


def receive(stream: BinaryIO) -> tuple[int, bytes]:
    size = read_varint(stream)
    if not 0 < size <= 8 * 1024 * 1024:
        raise ValueError(f"Unexpected packet size: {size}")
    packet = stream.read(size)
    if len(packet) != size:
        raise EOFError("Incomplete login packet")
    return packet[0], packet[1:]


@contextmanager
def login(directory: Path, name: str) -> Generator[None, None, None]:
    with ZipFile(directory / SERVER_JAR) as archive:
        version = json.loads(archive.read("version.json"))
    if version["protocol_version"] != PROTOCOL:
        raise ValueError(
            f"Expected protocol {PROTOCOL}, got {version['protocol_version']}"
        )
    properties = (
        (directory / "server.properties").read_text(encoding="utf-8").splitlines()
    )
    port = int(
        next(
            line.split("=")[1] for line in properties if line.startswith("server-port=")
        )
    )
    with socket.create_connection((LOOPBACK, port), timeout=15) as connection:

        def send(packet_id: int, body: bytes = b"") -> None:
            packet = varint(packet_id) + body
            connection.sendall(varint(len(packet)) + packet)

        with connection.makefile("rb") as stream:
            send(
                0,
                varint(PROTOCOL) + text(LOOPBACK) + struct.pack(">H", port) + varint(2),
            )
            send(0, text(name) + uuid.uuid4().bytes)
            packet_id, body = receive(stream)
            if packet_id != 2:
                raise RuntimeError(f"Login rejected: {packet_id} {body[:160]!r}")
            send(3)
            send(0, text("en_us") + bytes([4, 0, 1, 127, 1, 0, 1, 0]))
            deadline = monotonic() + 30
            while monotonic() < deadline:
                packet_id, body = receive(stream)
                if packet_id == 3:
                    send(3)
                    break
                if packet_id == 2:
                    raise RuntimeError(f"Configuration rejected: {body[:160]!r}")
                if packet_id in (4, 5):
                    send(packet_id, body)
                if packet_id == 15:
                    send(7, b"\0")
            else:
                raise TimeoutError("Server did not finish login configuration")
            yield
