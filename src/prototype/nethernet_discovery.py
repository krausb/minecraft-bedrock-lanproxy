"""Binärformate für NetherNet-Discovery und den Transfer in Bedrock 2225/2259.

Die Funktionen arbeiten auf Bytes. Den UDP-Austausch übernimmt lan_prototype.py.
Feldreihenfolge und Hex-Beispiele stehen in protokoll/nethernet.md.
"""

import hashlib
import hmac
import struct

from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

PORT = 7551
REQUEST, RESPONSE, MESSAGE, RELIABLE, ACKNOWLEDGEMENT = range(5)
DISCOVERY_VERSION = 1
# Little Endian: Länge, Typ, Absender-ID und Discovery-Version.
HEADER = struct.Struct("<HHQQ")
# NetherNet leitet den gemeinsamen Schlüssel aus der öffentlichen Anwendungs-ID
# im u64-Format ab. AES-ECB und HMAC gehören hier zum Discovery-Wire-Format.
KEY = hashlib.sha256(struct.pack("<Q", 0xDEADBEEF)).digest()
CIPHER = Cipher(algorithms.AES(KEY), modes.ECB())


def encode(kind: int, sender: int, body: bytes = b"", *, version: int = DISCOVERY_VERSION) -> bytes:
    """Packt Header und Nutzdaten in ein vollständiges Discovery-Datagramm."""
    # Die deklarierte Länge zählt den gesamten Klartext inklusive Längenfeld.
    payload = HEADER.pack(HEADER.size + len(body), kind, sender, version) + body
    # PKCS#7 erwartet die Blockgröße in Bit. Der HMAC erfasst den Klartext
    # vor dem Padding und steht im Datagramm vor dem AES-Chiffrat.
    padder = padding.PKCS7(128).padder()
    encryptor = CIPHER.encryptor()
    ciphertext = encryptor.update(padder.update(payload) + padder.finalize())
    return hmac.digest(KEY, payload, "sha256") + ciphertext + encryptor.finalize()


def decode(packet: bytes) -> tuple[int, int, bytes]:
    """Liefert Pakettyp, Netzwerk-ID des Absenders und unverschlüsselte Nutzdaten.

    Ein fehlerhafter Umschlag löst ValueError aus. Die Auswertung der
    typspezifischen Nutzdaten liegt beim Aufrufer.
    """
    digest, ciphertext = packet[:32], packet[32:]
    if not ciphertext or len(ciphertext) % 16:
        raise ValueError("Ungültige AES-Länge")
    decryptor = CIPHER.decryptor()
    padded = decryptor.update(ciphertext) + decryptor.finalize()
    unpadder = padding.PKCS7(128).unpadder()
    payload = unpadder.update(padded) + unpadder.finalize()
    # Erst nach dem Entschlüsseln und Entfernen des Paddings kann der
    # Empfänger denselben HMAC wie der Absender berechnen.
    if not hmac.compare_digest(digest, hmac.digest(KEY, payload, "sha256")):
        raise ValueError("Ungültiger HMAC")
    if len(payload) < HEADER.size:
        raise ValueError("Discovery-Header fehlt")
    size, kind, sender, _version = HEADER.unpack_from(payload)
    # Signaling-Nachrichten können mehr Bytes enthalten als deklariert.
    # Deshalb prüfen wir die Untergrenze und geben alle Nutzdaten zurück.
    if not HEADER.size <= size <= len(payload):
        raise ValueError("Ungültige Discovery-Länge")
    return kind, sender, payload[HEADER.size:]


def encode_reliable(sender: int, recipient: int, nonce: int, sequence: int, text: str) -> bytes:
    """Packt Signaling in ein zuverlässig zugestelltes NetherNet-Paket."""
    encoded = text.encode("utf-8")
    message_body = struct.pack("<QI", recipient, len(encoded)) + encoded
    message = HEADER.pack(
        HEADER.size + len(message_body), MESSAGE, sender, DISCOVERY_VERSION,
    ) + message_body
    body = struct.pack("<QQQ", recipient, nonce, sequence) + message
    return encode(RELIABLE, sender, body)


def decode_reliable(body: bytes, sender: int) -> tuple[int, int, int, bytes]:
    """Entpackt die eingebettete Message aus einem Reliable-Paket."""
    minimum_size = 24 + HEADER.size + 12
    if len(body) < minimum_size:
        raise ValueError("NetherNet-Reliable-Paket ist zu kurz")
    recipient, nonce, sequence = struct.unpack_from("<QQQ", body)
    if not sequence:
        raise ValueError("NetherNet-Reliable-Sequenznummer ist null")

    message = body[24:]
    size, kind, message_sender, _version = HEADER.unpack_from(message)
    if kind != MESSAGE or message_sender != sender:
        raise ValueError("Ungültige eingebettete NetherNet-Message")
    if not HEADER.size + 12 <= size <= len(message):
        raise ValueError("Ungültige Länge der eingebetteten NetherNet-Message")

    message_body = message[HEADER.size:]
    message_recipient, text_length = struct.unpack_from("<QI", message_body)
    if message_recipient != recipient or text_length > len(message_body) - 12:
        raise ValueError("Ungültiger Empfänger oder Textlänge im Reliable-Paket")
    return recipient, nonce, sequence, message_body


def encode_acknowledgement(sender: int, recipient: int, nonce: int, sequence: int) -> bytes:
    """Erzeugt die Bestätigung für ein zuverlässig zugestelltes Paket."""
    return encode(
        ACKNOWLEDGEMENT, sender, struct.pack("<QQQ", recipient, nonce, sequence),
    )


def decode_acknowledgement(body: bytes) -> tuple[int, int, int]:
    """Liest Empfänger, Nonce und Sequenznummer aus einem ACK-Paket."""
    if len(body) != 24:
        raise ValueError("Ungültige NetherNet-Bestätigung")
    return struct.unpack("<QQQ", body)


def varuint(value: int) -> bytes:
    """Kodiert einen u32 als Folge von Bytes mit je sieben Nutzbits."""
    if not 0 <= value <= 0xFFFFFFFF:
        raise ValueError("Wert außerhalb von uint32")
    result = bytearray()
    # Die niederwertigste Gruppe kommt zuerst. Bit 7 zeigt an, dass ein
    # weiteres Byte folgt. Im letzten Byte bleibt dieses Bit frei.
    while value >= 128:
        result.append((value & 127) | 128)
        value >>= 7
    result.append(value)
    return bytes(result)


def varint(value: int) -> bytes:
    """Kodiert einen vorzeichenbehafteten i32 per ZigZag und VarUInt."""
    # ZigZag lässt kleine positive und negative Werte kurz bleiben.
    # Die ersten Werte werden als 0 → 0, -1 → 1 und 1 → 2 abgebildet.
    return varuint((value << 1) ^ (value >> 31))


def string(value: str) -> bytes:
    """Schreibt die UTF-8-Bytelänge als VarUInt, gefolgt vom Text."""
    encoded = value.encode("utf-8")
    return varuint(len(encoded)) + encoded


def response_body(
    name: str, version: str, protocol: int, nonce: str, *,
    level: str | None = None, players: int = 1, max_players: int = 8, game_type: int = 0,
) -> bytes:
    """Baut den Inhalt eines DiscoveryResponse mit einer ServerData-v7-Karte."""
    card = (
        # Schemaversion, Anzeigename des Servers und Version des Spielprotokolls.
        b"\x07" + string(name) + varint(protocol) + string(version)
        # Weltname, aktuelle Spielerzahl, Maximum und Spielmodus (0 = Survival).
        + string(name if level is None else level)
        + varint(players) + varint(max_players) + varint(game_type)
        # Editorwelt, Hardcore, Online-Auth und selbstsignierte LAN-Auth.
        # Danach folgen die Nonce der Weltkarte und Verbindungstyp 4 für LAN.
        + bytes((0, 0, 0, 1)) + string(nonce) + varint(4)
    )
    # Die Antwort trägt die Karte als ASCII-Hex. Ihr u32-Präfix zählt die
    # Hex-Zeichen in Bytes, also doppelt so viele wie in der binären Karte.
    hex_text = card.hex().encode("ascii")
    return struct.pack("<I", len(hex_text)) + hex_text


def transfer_packet(host: str, port: int, protocol: int) -> bytes:
    """Erzeugt Transfer-Paket 85 für die unterstützten Bedrock-Protokolle."""
    if protocol not in (2225, 2259):
        raise ValueError(f"Transfer für Spielprotokoll {protocol} wird nicht unterstützt")
    if not host or not 1 <= port <= 65535:
        raise ValueError("Host und gültigen TCP-Zielport angeben")
    # Nach Paket-ID und Zieladresse folgen Port, Reload- und Gathering-Flags.
    packet = varuint(85) + string(host) + struct.pack("<HBB", port, 0, 0)
    if protocol >= 2259:
        packet += b"\x00"
    return packet


def transfer_packet_2225(host: str, port: int) -> bytes:
    """Kompatibilitäts-Wrapper für Transfer-Paket 85 in Protokoll 2225."""
    return transfer_packet(host, port, 2225)
