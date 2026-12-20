"""Advertise a test world and inspect the first NetherNet join signal."""

import argparse
import asyncio
import logging
import secrets
import socket
import struct
from time import monotonic
from functools import partial

from prototype.nethernet_discovery import (
    ACKNOWLEDGEMENT, MESSAGE, PORT, RELIABLE, REQUEST, RESPONSE, decode,
    decode_acknowledgement, decode_reliable, encode, encode_acknowledgement,
    encode_reliable, response_body, transfer_packet,
)
from prototype.server import MockServer, NetherNetServer
from prototype.bedrock_session import SUPPORTED_PROTOCOLS, templates


async def serve(args: argparse.Namespace) -> None:
    """Veröffentlicht die LAN-Karte und beantwortet lokale WebRTC-Angebote."""
    from prototype.nethernet_session import negotiate

    # Die Karte behält während der Laufzeit dieselbe Netzwerk-ID und Nonce.
    # Ein Client kann eine gefundene Karte über die Netzwerk-ID adressieren.
    network_id = secrets.randbelow(2**64 - 1) + 1
    if args.server is None:
        defaults = MockServer()
        source = MockServer(
            args.name if args.name is not None else defaults.name,
            args.version if args.version is not None else defaults.version,
            args.protocol if args.protocol is not None else defaults.protocol,
        )
        logging.info("Mock-Modus mit lokalen Serverdaten")
    else:
        source = NetherNetServer.from_address(args.server)
        logging.info("Lese Serverdaten von %s", source)
    status = source.status()
    target = None
    target_protocol = None
    if isinstance(source, NetherNetServer):
        if status.protocol in SUPPORTED_PROTOCOLS:
            templates()  # Vorlagen prüfen, bevor der LAN-Eintrag sichtbar wird.
            target = source
            target_protocol = status.protocol
        else:
            logging.warning(
                "Server meldet Protokoll %d. Unterstützt werden derzeit %s.",
                status.protocol, ", ".join(map(str, sorted(SUPPORTED_PROTOCOLS))),
            )
    card = response_body(
        status.name, status.version, status.protocol, secrets.token_hex(16),
        level=status.level, players=status.players,
        max_players=status.max_players, game_type=status.game_type,
    )
    response = encode(RESPONSE, network_id, card)
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        # IPv4-UDP empfangen. 0.0.0.0 bindet an alle lokalen IPv4-Schnittstellen.
        sock.bind((args.bind, args.port))
        logging.info("Discovery auf %s:%d, Netzwerk-ID %d", args.bind, args.port, network_id)
        sock.setblocking(False)
        loop = asyncio.get_running_loop()
        sessions = {}
        reliable_nonce = secrets.randbits(64)
        reliable_sequence = 0
        pending_acknowledgements = {}
        received_reliable = {}

        async def send_legacy_signal(peer, recipient, text):
            body = struct.pack("<QI", recipient, len(text)) + text
            await loop.sock_sendto(sock, encode(MESSAGE, network_id, body, version=0), peer)

        async def send_reliable_signal(peer, recipient, text):
            nonlocal reliable_sequence
            reliable_sequence += 1
            sequence = reliable_sequence
            packet = encode_reliable(
                network_id, recipient, reliable_nonce, sequence, text.decode("utf-8"),
            )
            key = (peer, recipient, reliable_nonce, sequence)
            acknowledged = asyncio.Event()
            pending_acknowledgements[key] = acknowledged
            try:
                for delay in (0.1, 0.2, 0.4, 0.5, 0.5, 0.5, 0.5):
                    await loop.sock_sendto(sock, packet, peer)
                    try:
                        await asyncio.wait_for(acknowledged.wait(), timeout=delay)
                        return
                    except TimeoutError:
                        pass
                logging.warning(
                    "Keine NetherNet-Bestätigung für Nachricht %d an %s:%d",
                    sequence, *peer,
                )
            finally:
                pending_acknowledgements.pop(key, None)

        try:
            while True:
                packet, peer = await loop.sock_recvfrom(sock, 65535)
                try:
                    kind, sender, body = decode(packet)
                except ValueError:
                    continue
                if sender == network_id:
                    continue
                if kind == REQUEST and not body:
                    await loop.sock_sendto(sock, response, peer)
                    logging.info("LAN-Karte an %s:%d gesendet", *peer)
                elif kind == MESSAGE and len(body) >= 12:
                    handle_signal(
                        body, sender, peer, network_id, sessions, send_legacy_signal,
                        partial(negotiate, target=target, target_protocol=target_protocol),
                    )
                elif kind == RELIABLE:
                    try:
                        recipient, nonce, sequence, message_body = decode_reliable(body, sender)
                    except ValueError as error:
                        logging.warning("Ungültiges Reliable-Paket von %s:%d (%s)", *peer, error)
                        continue
                    acknowledgement = encode_acknowledgement(
                        network_id, sender, nonce, sequence,
                    )
                    await loop.sock_sendto(sock, acknowledgement, peer)
                    if recipient != network_id:
                        continue
                    reliable_key = (peer, sender, nonce, sequence)
                    now = loop.time()
                    received_reliable = {
                        key: timestamp for key, timestamp in received_reliable.items()
                        if now - timestamp < 15
                    }
                    if reliable_key in received_reliable:
                        continue
                    received_reliable[reliable_key] = now
                    if len(received_reliable) > 1024:
                        received_reliable.pop(next(iter(received_reliable)))
                    handle_signal(
                        message_body, sender, peer, network_id, sessions,
                        send_reliable_signal,
                        partial(negotiate, target=target, target_protocol=target_protocol),
                    )
                elif kind == ACKNOWLEDGEMENT:
                    try:
                        recipient, nonce, sequence = decode_acknowledgement(body)
                    except ValueError:
                        continue
                    key = (peer, sender, nonce, sequence)
                    if recipient == network_id and key in pending_acknowledgements:
                        pending_acknowledgements[key].set()
        finally:
            tasks = [task for task, _ in sessions.values()]
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)


def handle_signal(body, sender, peer, network_id, sessions, send_signal, negotiate):
    """Ordnet Nachrichten anhand von Absender und Verbindungs-ID zu."""
    recipient, length = struct.unpack_from("<QI", body)
    if recipient != network_id or length > len(body) - 12 or not sender:
        return
    try:
        kind, raw_id, data = body[12:].decode("utf-8").split(" ", 2)
        if not raw_id.isascii() or not raw_id.isdecimal() or len(raw_id) > 20:
            return
        connection_id = int(raw_id)
        if connection_id >= 2**64:
            return
    except ValueError:
        return
    key = (peer, sender, connection_id)
    if key in sessions:
        _, signals = sessions[key]
        if kind in ("CONNECTREQUEST", "CANDIDATEADD", "CONNECTERROR") and not signals.full():
            signals.put_nowait((kind, data))
    elif kind == "CONNECTREQUEST" and len(sessions) < 16:
        logging.info("CONNECTREQUEST %d von %s:%d", connection_id, *peer)
        signals = asyncio.Queue(maxsize=32)
        task = asyncio.create_task(negotiate(
            connection_id, peer, data, signals, partial(send_signal, peer, sender),
        ))
        sessions[key] = task, signals
        task.add_done_callback(lambda _: sessions.pop(key, None))


def probe(args: argparse.Namespace) -> None:
    """Sendet einen Discovery-Request und zeigt die erste lesbare Antwort an."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        # Erlaubt die Broadcast-Zieladresse. Mit --host funktioniert derselbe
        # Request auch direkt gegen eine konkrete IPv4-Adresse.
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        sock.sendto(encode(REQUEST, 0), (args.host, args.port))
        # Eine monotone Gesamtfrist hält die Wartezeit auch bei mehrfachen
        # Antworten oder ungültigen Datagrammen bei höchstens drei Sekunden.
        deadline = monotonic() + 3
        while (remaining := deadline - monotonic()) > 0:
            sock.settimeout(remaining)
            try:
                packet, peer = sock.recvfrom(65535)
            except TimeoutError:
                break
            try:
                kind, sender, body = decode(packet)
                if kind != RESPONSE or len(body) < 4:
                    continue
                # Die ersten vier Bytes sind die deklarierte Hex-Textlänge.
                # Wie die Referenz liest die Probe den Hex-Text bis zum Ende.
                card = bytes.fromhex(body[4:].decode("ascii"))
            except ValueError:
                continue
            if card:
                # Das erste Byte der dekodierten Karte ist die Schemaversion.
                print(f"{peer[0]}:{peer[1]} Netzwerk-ID={sender} ServerData-v{card[0]} {card.hex()}")
                return
        raise ValueError("Innerhalb von 3 Sekunden keine Discovery-Antwort erhalten")


def main() -> int:
    """Liest den Unterbefehl und liefert den passenden Prozess-Exitcode."""
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    server = commands.add_parser("serve", help="LAN-Eintrag veröffentlichen")
    server.add_argument("--bind", default="0.0.0.0")
    server.add_argument("--port", type=int, default=PORT)
    mode = server.add_mutually_exclusive_group()
    mode.add_argument("--mock", action="store_true", help="Lokale Testdaten verwenden (Standard)")
    mode.add_argument("--server", metavar="HOST[:PORT]", help="Status über HTTPS auf Port 443, sonst HTTP (Standard 19132)")
    server.add_argument("--name", help="Anzeigename im Mock-Modus")
    server.add_argument("--protocol", type=int, help="Protokollnummer im Mock-Modus")
    server.add_argument("--version", help="Spielversion im Mock-Modus")
    client = commands.add_parser("probe", help="Eine Discovery-Anfrage senden")
    client.add_argument("--host", default="255.255.255.255")
    client.add_argument("--port", type=int, default=PORT)
    transfer = commands.add_parser("transfer-hex", help="Paket 85 offline als Hex ausgeben")
    transfer.add_argument("host")
    transfer.add_argument("port", type=int)
    transfer.add_argument("--protocol", type=int, choices=sorted(SUPPORTED_PROTOCOLS), default=2225,
                          help="Spielprotokoll (Standard: 2225)")
    args = parser.parse_args()
    if args.command == "serve" and args.server is not None:
        if any(value is not None for value in (args.name, args.protocol, args.version)):
            server.error("--name, --protocol und --version gelten nur im Mock-Modus")
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    # serve empfängt laufend, probe führt eine einzelne Suche aus und
    # transfer-hex serialisiert das Bedrock-Paket lokal ohne Netzwerkzugriff.
    try:
        if args.command == "serve":
            asyncio.run(serve(args))
        elif args.command == "probe":
            probe(args)
        else:
            print(transfer_packet(args.host, args.port, args.protocol).hex(" "))
    except KeyboardInterrupt:
        return 0
    except (OSError, ValueError) as error:
        logging.error("%s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
