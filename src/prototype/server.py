"""Server-Metadaten für die LAN-Karte, aus einem Mock oder vom BDS."""

import ipaddress
import json
from dataclasses import dataclass
from http.client import HTTPConnection, HTTPException, HTTPSConnection
from urllib.parse import urlsplit


@dataclass(frozen=True)
class ServerStatus:
    """Metadaten in der Reihenfolge der NetherNet-LAN-Karte."""

    name: str
    version: str
    protocol: int
    level: str
    players: int
    max_players: int
    game_type: int


@dataclass(frozen=True)
class MockServer:
    """Liefert reproduzierbare Testwerte ohne Netzwerkzugriff."""

    name: str = "Python NetherNet"
    version: str = "1.26.60"
    protocol: int = 2225

    def status(self) -> ServerStatus:
        return ServerStatus(self.name, self.version, self.protocol, self.name, 1, 8, 0)


@dataclass(frozen=True)
class NetherNetServer:
    """Liest den HTTP-Status eines konfigurierten Bedrock-Zielservers."""

    host: str
    port: int

    @classmethod
    def from_address(cls, address: str) -> "NetherNetServer":
        """Akzeptiert Host, Host:Port oder [IPv6]:Port mit Standardport 19132."""
        try:
            parsed = urlsplit("//" + address)
            host = parsed.hostname
            port = parsed.port
            if (
                not host or any(char.isspace() for char in address)
                or any(char in address for char in "/\\?#@")
                or parsed.netloc.endswith(":")
                or port == 0
            ):
                raise ValueError
            if address.startswith("["):
                ipaddress.IPv6Address(host)
                suffix = parsed.netloc.split("]", 1)[1]
                if suffix and (not suffix.startswith(":") or port is None):
                    raise ValueError
            elif "[" in address or "]" in address:
                raise ValueError
        except ValueError as error:
            raise ValueError("Server als HOST[:PORT] oder [IPv6]:PORT angeben") from error
        return cls(host, port if port is not None else 19132)

    def __str__(self) -> str:
        host = f"[{self.host}]" if ":" in self.host else self.host
        return f"{host}:{self.port}"

    def status(self) -> ServerStatus:
        """Fragt einmal GET /v1/join ab und validiert die LAN-relevanten Felder."""
        # Traefik terminiert TLS auf 443. Direkte BDS-Ziele behalten HTTP.
        transport = HTTPSConnection if self.port == 443 else HTTPConnection
        connection = transport(self.host, self.port, timeout=3)
        try:
            connection.request("GET", "/v1/join", headers={"Accept": "application/json"})
            response = connection.getresponse()
            if not 200 <= response.status < 300:
                raise ValueError(f"Server {self}: /v1/join antwortet mit HTTP {response.status}")
            raw = response.read(16385)
        except (OSError, HTTPException) as error:
            raise ValueError(f"Server {self}: /v1/join konnte nicht gelesen werden ({error})") from error
        finally:
            connection.close()

        try:
            if len(raw) > 16384:
                raise ValueError
            data = json.loads(raw)
            if not isinstance(data, dict):
                raise ValueError
            labels = [data[key] for key in ("name", "version", "level")]
            if any(not isinstance(label, str) or len(label.encode("utf-8")) > 1024 for label in labels):
                raise ValueError
            numbers = [data[key] for key in ("protocol", "players", "maxPlayers", "gameType")]
            if any(type(number) is not int or not 0 <= number <= 0x7FFFFFFF for number in numbers):
                raise ValueError
            name, version, level = labels
            protocol, players, max_players, game_type = numbers
            return ServerStatus(name, version, protocol, level, players, max_players, game_type)
        except (ValueError, KeyError) as error:
            raise ValueError(f"Server {self}: ungültige oder unvollständige /v1/join-Metadaten") from error
