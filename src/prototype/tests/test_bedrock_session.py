import struct
import unittest
from types import SimpleNamespace

from prototype.bedrock_session import BedrockSession, decode_batch
from prototype.nethernet_discovery import transfer_packet


class BedrockSessionProtocolTests(unittest.TestCase):
    def setUp(self):
        self.target = SimpleNamespace(host="192.168.1.10", port=19132)

    def test_protocol_2259_adds_recovery_profile_and_transfer_settings(self):
        sent = []
        session = BedrockSession(self.target, sent.append, 2259)

        session.reply(193, struct.pack(">I", 2259))
        network_settings, = decode_batch(sent[0][1:], compressed=False)
        self.assertEqual(network_settings[0], 143)
        self.assertEqual(
            network_settings[1],
            struct.pack("<HHBBfB", 256, 0, 0, 0, 0, 0),
        )

        session.reply(113, b"")
        # Segment, unkomprimierter Batch, Länge, ID, String, LE-Port, drei Flags.
        self.assertEqual(sent[1], bytes.fromhex(
            "00 ff 13 55 0c 31 39 32 2e 31 36 38 2e 31 2e 31 30 bc 4a 00 00 00"
        ))

    def test_protocol_2225_keeps_legacy_packet_layout(self):
        sent = []
        session = BedrockSession(self.target, sent.append, 2225)

        session.reply(193, struct.pack(">I", 2225))
        network_settings, = decode_batch(sent[0][1:], compressed=False)
        self.assertEqual(network_settings[1], struct.pack("<HHBBf", 256, 0, 0, 0, 0))

        session.reply(113, b"")
        transfer, = decode_batch(sent[1][1:], compressed=True)
        self.assertEqual(transfer, (85, transfer_packet(self.target.host, self.target.port, 2225)[1:]))

    def test_client_protocol_must_match_target(self):
        session = BedrockSession(self.target, lambda _data: None, 2259)

        with self.assertRaisesRegex(ValueError, "passt nicht zum Zielprotokoll"):
            session.reply(193, struct.pack(">I", 2225))

    def test_unsupported_target_protocol_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "wird nicht unterstützt"):
            BedrockSession(self.target, lambda _data: None, 2260)


if __name__ == "__main__":
    unittest.main()
