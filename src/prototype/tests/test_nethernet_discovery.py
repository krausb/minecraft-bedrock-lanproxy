import struct
import unittest

from prototype.nethernet_discovery import (
    ACKNOWLEDGEMENT,
    MESSAGE,
    RELIABLE,
    HEADER,
    decode,
    decode_acknowledgement,
    decode_reliable,
    encode,
    encode_acknowledgement,
    encode_reliable,
)


class ReliablePacketTests(unittest.TestCase):
    def test_reliable_message_round_trip(self):
        sender = 0x123456789ABCDEF0
        recipient = 0x0FEDCBA987654321
        nonce = 0x1122334455667788
        sequence = 7
        text = "CONNECTREQUEST 42 test-sdp"

        packet = encode_reliable(sender, recipient, nonce, sequence, text)
        kind, decoded_sender, body = decode(packet)

        self.assertEqual((kind, decoded_sender), (RELIABLE, sender))
        decoded_recipient, decoded_nonce, decoded_sequence, message = decode_reliable(
            body, sender,
        )
        self.assertEqual(
            (decoded_recipient, decoded_nonce, decoded_sequence),
            (recipient, nonce, sequence),
        )
        message_recipient, length = struct.unpack_from("<QI", message)
        self.assertEqual(message_recipient, recipient)
        self.assertEqual(message[12:12 + length].decode("utf-8"), text)

    def test_acknowledgement_round_trip(self):
        sender = 10
        recipient = 20
        nonce = 30
        sequence = 40

        packet = encode_acknowledgement(sender, recipient, nonce, sequence)
        kind, decoded_sender, body = decode(packet)

        self.assertEqual((kind, decoded_sender), (ACKNOWLEDGEMENT, sender))
        self.assertEqual(
            decode_acknowledgement(body), (recipient, nonce, sequence),
        )

    def test_reliable_message_rejects_mismatched_sender(self):
        sender = 10
        recipient = 20
        text_body = struct.pack("<QI", recipient, 1) + b"x"
        nested_message = HEADER.pack(HEADER.size + len(text_body), MESSAGE, sender + 1, 1)
        body = struct.pack("<QQQ", recipient, 30, 1) + nested_message + text_body

        with self.assertRaisesRegex(ValueError, "eingebettete NetherNet-Message"):
            decode_reliable(body, sender)


if __name__ == "__main__":
    unittest.main()
