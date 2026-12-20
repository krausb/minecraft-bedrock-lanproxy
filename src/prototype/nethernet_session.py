"""Lokaler WebRTC-Verbindungsaufbau für eine NetherNet-LAN-Sitzung."""

import asyncio
import logging
import socket
import zlib

from aiortc import RTCConfiguration, RTCPeerConnection, RTCSessionDescription
from aiortc.sdp import candidate_from_sdp

from prototype.bedrock_session import BedrockSession


def compact_answer(sdp: str, peer_ip: str) -> str:
    """Beschränkt die SDP-Antwort auf den bevorzugten LAN-Pfad und SHA-256."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as route:
        route.connect((peer_ip, 9))
        local_ip = route.getsockname()[0]
    lines = sdp.splitlines()
    preferred = [
        line for line in lines
        if line.startswith("a=candidate:") and line.split()[4] == local_ip
    ]
    # Mehrere Netzwerkadapter und zusätzliche Zertifikat-Fingerprints blähen
    # die Antwort auf. SHA-256 und der Kandidat auf dem LAN-Pfad genügen.
    return "\r\n".join(
        line for line in lines
        if (not line.startswith("a=fingerprint:") or line.startswith("a=fingerprint:sha-256 "))
        and (not line.startswith("a=candidate:") or not preferred or line in preferred)
    ) + "\r\n"


async def negotiate(
    connection_id, peer, offer, signals, send_answer, *, target=None, target_protocol=None,
):
    """Verhandelt WebRTC und startet den Bedrock-Handshake für ein Ziel."""
    # Ohne externe ICE-Server sammelt aiortc nur lokale Kandidaten.
    connection = RTCPeerConnection(RTCConfiguration(iceServers=[]))
    bedrock = None
    deadline = asyncio.timeout(35)

    @connection.on("connectionstatechange")
    def log_state():
        logging.info("WebRTC %d (%s): %s", connection_id, peer[0], connection.connectionState)

    @connection.on("datachannel")
    def watch_channel(channel):
        nonlocal bedrock
        logging.info("Datenkanal offen (%d): %s", connection_id, channel.label)

        if channel.label == "ReliableDataChannel" and target is not None and bedrock is None:
            bedrock = BedrockSession(target, channel.send, target_protocol)

            @channel.on("close")
            def reliable_channel_closed():
                if not signals.full():
                    signals.put_nowait(("CHANNEL_CLOSED", ""))

            @channel.on("message")
            def receive_bedrock(message):
                awaiting_transfer = bedrock.expected is not None
                try:
                    bedrock.receive(message)
                except (ValueError, zlib.error) as error:
                    logging.warning("Bedrock-Sitzung %d: %s", connection_id, error)
                    channel.close()
                    return
                if awaiting_transfer and bedrock.expected is None:
                    # Der Client darf die lokale Sitzung beim Wechsel selbst
                    # schließen. Die Frist räumt hängen gebliebene Sitzungen auf.
                    deadline.reschedule(asyncio.get_running_loop().time() + 45)
            return

        @channel.on("message")
        def log_first_message(message):
            # Paketinhalt und Anmeldedaten bleiben außerhalb des Logs.
            logging.info("Erste Daten auf %s: %d Byte", channel.label, len(message))
            channel.remove_listener("message", log_first_message)

    try:
        async with deadline:
            # Eine Bedrock-Verbindung verwendet eine einzige SCTP-Mediensektion.
            lines = offer.splitlines()
            media = [line for line in lines if line.startswith("m=")]
            if len(media) != 1 or not media[0].startswith("m=application "):
                raise ValueError("SDP-Angebot muss genau einen Datenkanal-Transport enthalten")
            remote = "\r\n".join(line for line in lines if not line.startswith("a=identity:"))
            await connection.setRemoteDescription(RTCSessionDescription(remote + "\r\n", "offer"))
            await connection.setLocalDescription(await connection.createAnswer())
            sdp = compact_answer(connection.localDescription.sdp, peer[0])
            answer = f"CONNECTRESPONSE {connection_id} {sdp}".encode("utf-8")
            # 1140 Bytes sind die LAN-Grenze für den gesamten Signaling-Text.
            if len(answer) > 1140:
                raise ValueError(f"SDP-Antwort zu groß ({len(answer)} Byte)")
            await send_answer(answer)
            logging.info("CONNECTRESPONSE %d an %s:%d gesendet (%d Byte)", connection_id, *peer, len(answer))

            while True:
                kind, data = await signals.get()
                if kind == "CHANNEL_CLOSED":
                    phase = "nach Transfer" if bedrock.expected is None else f"wartete auf Paket {bedrock.expected}"
                    logging.info("Bedrock-Datenkanal %d geschlossen (%s)", connection_id, phase)
                    return
                if kind == "CONNECTERROR":
                    logging.info("Client meldet CONNECTERROR für Sitzung %d", connection_id)
                    return
                if kind == "CONNECTREQUEST" and data == offer:
                    await send_answer(answer)
                elif kind == "CANDIDATEADD":
                    # Signaling kann weitere Kandidaten nach dem Angebot liefern.
                    try:
                        candidate = candidate_from_sdp(data.removeprefix("a=").removeprefix("candidate:"))
                        candidate.sdpMid = connection.sctp.mid
                        candidate.sdpMLineIndex = 0
                        await connection.addIceCandidate(candidate)
                    except (AssertionError, ValueError):
                        logging.info("Ungültiger ICE-Kandidat in Sitzung %d", connection_id)
    except TimeoutError:
        if bedrock is not None and bedrock.expected is None:
            logging.info("WebRTC-Sitzung %d beendet (45 Sekunden nach Transfer)", connection_id)
        else:
            logging.info("WebRTC-Sitzung %d beendet (Testzeit abgelaufen)", connection_id)
    except Exception as error:
        logging.warning("WebRTC-Sitzung %d abgebrochen (%s)", connection_id, type(error).__name__)
        if isinstance(error, ValueError) and str(error).startswith(("SDP-Antwort", "SDP-Angebot")):
            logging.warning("%s", error)
    finally:
        await connection.close()
