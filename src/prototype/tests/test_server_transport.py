import unittest
from unittest.mock import patch

from prototype.server import NetherNetServer


class StatusTransportTests(unittest.TestCase):
    def test_status_transport_and_transfer_target(self):
        for port, transport in ((443, "HTTPSConnection"), (19132, "HTTPConnection")):
            with self.subTest(port=port), patch("prototype.server.HTTPSConnection") as tls, \
                    patch("prototype.server.HTTPConnection") as plain:
                factory, unused = (tls, plain) if transport == "HTTPSConnection" else (plain, tls)
                target = NetherNetServer.from_address(f"mc.example.org:{port}")
                client = factory.return_value
                client.getresponse.return_value.status = 503
                with self.assertRaisesRegex(ValueError, "HTTP 503"):
                    target.status()
                factory.assert_called_once_with("mc.example.org", port, timeout=3)
                unused.assert_not_called()
                client.request.assert_called_once_with("GET", "/v1/join", headers={"Accept": "application/json"})
                client.close.assert_called_once()
                self.assertEqual((target.host, target.port), ("mc.example.org", port))
