"""Bedrock-Batches und minimale LAN-Sitzung für Spielprotokolle 2225 und 2259."""

import json
import logging
import struct
import zlib
from functools import cache
from pathlib import Path

from prototype.nethernet_discovery import transfer_packet, varuint

PROTOCOL_2259 = 2259
SUPPORTED_PROTOCOLS = frozenset((2225, PROTOCOL_2259))
MAX_BATCH = 4 << 20
COMPRESSION_THRESHOLD = 256


@cache
def templates() -> dict[str, bytes]:
    """Lädt Paketnutzdaten aus der versionierten NetherNetProxy-Referenz."""
    path = Path(__file__).with_name("fixtures") / "bedrock-2225.json"
    return {name: bytes.fromhex(value) for name, value in json.loads(path.read_text("utf-8")).items()}


def read_varuint(data: bytes, offset: int) -> tuple[int, int]:
    """Liest einen VarUInt32 und liefert den Offset des nächsten Feldes."""
    value = 0
    for shift in range(0, 35, 7):
        if offset == len(data):
            break
        byte = data[offset]
        offset += 1
        if shift == 28 and byte > 15:
            break
        value |= (byte & 127) << shift
        if byte < 128:
            return value, offset
    raise ValueError("Ungültiger Bedrock-VarUInt32")


def encode_batch(packets: tuple[bytes, ...], compressed: bool) -> bytes:
    """Rahmt innere Pakete und setzt nach NetworkSettings die Algorithmuskennung."""
    data = b"".join(varuint(len(packet)) + packet for packet in packets)
    if not compressed:
        return data
    if len(data) < COMPRESSION_THRESHOLD:
        return b"\xff" + data
    # Bedrock verwendet rohes DEFLATE ohne zlib- oder gzip-Header.
    return b"\x00" + zlib.compress(data, wbits=-15)


def decode_batch(data: bytes, compressed: bool):
    """Liefert Paket-ID und Nutzdaten je Frame im Datenkanal-Batch."""
    if not data:
        raise ValueError("Leerer Bedrock-Batch")
    if compressed:
        if data[0] == 0:
            inflate = zlib.decompressobj(wbits=-15)
            data = inflate.decompress(data[1:], MAX_BATCH + 1)
            if not inflate.eof or inflate.unused_data or len(data) > MAX_BATCH:
                raise ValueError("Ungültiger oder zu großer DEFLATE-Batch")
        elif data[0] == 255:
            data = data[1:]
        else:
            raise ValueError("Unbekannter Bedrock-Kompressionsalgorithmus")
    offset = 0
    while offset < len(data):
        size, start = read_varuint(data, offset)
        offset = start + size
        if not size or offset > len(data):
            raise ValueError("Ungültige Bedrock-Paketlänge")
        packet = data[start:offset]
        header, body = read_varuint(packet, 0)
        yield header & 0x3FF, packet[body:]


class BedrockSession:
    """Antwortet auf dem zuverlässigen Datenkanal bis zum Servertransfer."""

    def __init__(self, target, send, target_protocol: int):
        self.target = target
        self.send = send
        self.target_protocol = target_protocol
        if target_protocol not in SUPPORTED_PROTOCOLS:
            raise ValueError(f"Bedrock-Zielprotokoll {target_protocol} wird nicht unterstützt")
        self.template = templates()
        self.expected = 193  # RequestNetworkSettings
        self.compressed = False
        self.pending = bytearray()
        self.remaining = 0
        self.protocol = None

    def receive(self, message: bytes) -> None:
        """Setzt NetherNet-Segmente zusammen und verarbeitet vollständige Batches."""
        if self.expected is None:
            return
        if not isinstance(message, bytes) or len(message) < 2:
            raise ValueError("Ungültiges NetherNet-Datenkanalsegment")
        remaining = message[0]
        if self.remaining and remaining != self.remaining - 1:
            raise ValueError("Unerwartete NetherNet-Segmentnummer")
        if len(self.pending) + len(message) - 1 > MAX_BATCH:
            raise ValueError("NetherNet-Batch zu groß")
        self.pending.extend(message[1:])
        self.remaining = remaining
        if remaining:
            return
        batch = bytes(self.pending)
        self.pending.clear()
        for packet_id, payload in decode_batch(batch, self.compressed):
            if packet_id == self.expected:
                self.reply(packet_id, payload)

    def send_frames(self, *frames: tuple[int, bytes]) -> None:
        packets = tuple(varuint(packet_id) + payload for packet_id, payload in frames)
        self.send_batch(packets)

    def send_batch(self, packets: tuple[bytes, ...]) -> None:
        # Diese Antworten passen in eine Datenkanalnachricht. Das erste Byte
        # meldet null weitere NetherNet-Segmente.
        self.send(b"\x00" + encode_batch(packets, self.compressed))

    def reply(self, packet_id: int, payload: bytes) -> None:
        if packet_id == 193:
            if len(payload) != 4:
                raise ValueError("Ungültige Bedrock-RequestNetworkSettings-Nutzdaten")
            protocol = struct.unpack(">I", payload)[0]
            if protocol not in SUPPORTED_PROTOCOLS:
                raise ValueError(
                    f"Bedrock-Handshake unterstützt nur {sorted(SUPPORTED_PROTOCOLS)}, "
                    f"Client meldet {protocol}"
                )
            if protocol != self.target_protocol:
                raise ValueError(
                    f"Bedrock-Clientprotokoll {protocol} passt nicht zum Zielprotokoll "
                    f"{self.target_protocol}"
                )
            network_settings = struct.pack(
                "<HHBBf", COMPRESSION_THRESHOLD, 0, 0, 0, 0,
            )
            if protocol == PROTOCOL_2259:
                network_settings += b"\x00"
            self.send_frames((143, network_settings))
            self.protocol = protocol
            self.compressed = True
            self.expected = 1
        elif packet_id == 1:
            # Der Zielserver übernimmt später die Anmeldung. Der Prototyp
            # verwendet den Inhalt des lokalen Login-Pakets für keine Antwort.
            self.send_frames((2, b"\x00" * 4))
            self.send_frames((6, self.template["tplPacksInfo"]))
            self.expected = 8
        elif packet_id == 8:
            status, _ = read_varuint(payload, 0)
            if status == 0:
                raise ValueError("Client hat Resource Packs abgelehnt")
            if status == 3:
                self.send_frames(
                    (313, self.template["tpl313"]), (337, self.template["tpl337"]),
                    (11, self.template["tplStartGame"]), (162, self.template["tplItemRegistry"]),
                )
                self.expected = 69
            elif status in (1, 2):
                self.send_frames((7, self.template["tplPackStack"]))
            else:
                raise ValueError(f"Unbekannter Resource-Pack-Status {status}")
        elif packet_id == 69:
            self.send_frames(
                (70, self.template["tplChunkRadius"]), (2, b"\x00\x00\x00\x03"),
                (145, self.template["tpl145"]),
            )
            self.expected = 113
        elif packet_id == 113:
            if self.protocol is None:
                raise ValueError("Bedrock-Transfer vor der Protokollverhandlung angefordert")
            packet = transfer_packet(self.target.host, self.target.port, self.protocol)
            self.send_batch((packet,))
            self.expected = None
            logging.info("Transfer an lokalen Datenkanal übergeben (keine Clientbestätigung). "
                         "Ziel %s, Protokoll %d, Paket %s", self.target, self.protocol, packet.hex(" "))
        logging.info("Bedrock-Paket %d verarbeitet", packet_id)
