# NetherNet-Paketschema

Die Felder dieser Übersicht beziehen sich auf LAN-`ServerData` v7. UDP 7551 verbindet Client und lokalen Einstiegspunkt. Seit Bedrock 26.70 (Spielprotokoll 2259) verwenden Clients für Signaling Reliable-Pakete und Bestätigungen; der Python-Prototyp unterstützt diese Kapselung. Der minimale Bedrock-Handshake unterstützt Spielprotokoll 2225 und 2259.

## LAN-Discovery über UDP 7551

Das Datagramm besteht aus 32 Byte HMAC-SHA256 gefolgt vom AES-256-ECB-Chiffrat. Der gemeinsame, öffentliche Protokollschlüssel ist `SHA256(ef be ad de 00 00 00 00)`. Der HMAC wird über den ungepaddeten Klartext berechnet. Das Chiffrat verwendet PKCS#7-Padding mit 16-Byte-Blöcken. Alle festen Ganzzahlen im Discovery-Format sind Little Endian. Der öffentliche Schlüssel dient der Protokollkompatibilität. [Discovery-Codec](https://github.com/df-mc/go-nethernet/blob/master/discovery/packet.go) · [Schlüssel und Padding](https://github.com/df-mc/go-nethernet/blob/master/discovery/crypto.go)

| Offset im Klartext | Feld | Typ |
| --- | --- | --- |
| 0 | Deklarierte Klartextlänge einschließlich Längenfeld | u16 |
| 2 | Pakettyp | u16 |
| 4 | Netzwerk-ID des Absenders | u64 |
| 12 | Discovery-Version | u64; 0 vor 26.70, 1 ab 26.70 |
| 20 | Paketinhalt | variabel |

| Typ | Richtung | Paketinhalt |
| --- | --- | --- |
| `0x00` Request | Client → LAN-Broadcast | Leer |
| `0x01` Response | Einstiegspunkt → UDP-Absender | u32 Länge, dann ASCII-Hex der binären `ServerData` |
| `0x02` Message | Client ↔ Einstiegspunkt | u64 Empfänger-Netzwerk-ID, u32 deklarierte Textlänge, dann Signaling-Text |
| `0x03` Reliable | Client ↔ Einstiegspunkt | u64 Empfänger, u64 Nonce, u64 Sequenznummer, danach eine vollständige eingebettete Message |
| `0x04` Acknowledgement | Client ↔ Einstiegspunkt | u64 Empfänger, u64 Nonce, u64 bestätigte Sequenznummer |

Bei `Message` kann die deklarierte Textlänge bei 1140 Byte gedeckelt sein, obwohl weitere Bytes folgen. Die deklarierte Klartextlänge ist dann 32 plus deklarierte Textlänge. Die Referenz liest den Text bis zum Ende des entschlüsselten Inhalts. Die Netzwerk-ID aus dem Header identifiziert den Absender. Die Verbindungs-ID innerhalb des Texts identifiziert einen einzelnen Verbindungsaufbau. [Response-Paket](https://github.com/df-mc/go-nethernet/blob/master/discovery/packet_response.go) · [Message-Paket](https://github.com/df-mc/go-nethernet/blob/master/discovery/packet_message.go) · [Discovery-Listener](https://github.com/df-mc/go-nethernet/blob/master/discovery/listener.go)

Reliable-Pakete werden bis zur passenden Bestätigung wiederholt. Der Empfänger bestätigt jedes gültige Paket mit Typ `0x04`; wiederholte Sequenznummern werden nicht erneut verarbeitet. Die eingebettete Message enthält ihren eigenen Header und muss dieselbe Absender- und Empfänger-ID verwenden. [Reliable-Paket](https://github.com/df-mc/go-nethernet/blob/master/discovery/packet_reliable.go) · [Bestätigung](https://github.com/df-mc/go-nethernet/blob/master/discovery/packet_acknowledgement.go)

### ServerData v7 in Wire-Reihenfolge

| Feld | Kodierung |
| --- | --- |
| Schemaversion | u8 = 7 |
| Servername | String |
| Bedrock-Protokollnummer | ZigZag-VarInt32 |
| Spielversion | String |
| Weltname | String |
| Spielerzahl, Maximum, Spielmodus | je ZigZag-VarInt32 |
| Editorwelt, Hardcore, Online-Authentifizierung erlaubt, selbstsignierte Authentifizierung erlaubt | je 1 Byte, 0 oder 1 |
| Nonce | String, typischerweise Hextext |
| Verbindungstyp | ZigZag-VarInt32, Wert 4 für LAN |

Ein String beginnt mit einer VarUInt32-Bytelänge, gefolgt von UTF-8. VarUInt32 verwendet sieben Nutzbits pro Byte und das höchstwertige Bit als Fortsetzungsmarkierung. ZigZag bildet vor der VarUInt-Kodierung vorzeichenbehaftete Werte auf vorzeichenlose Werte ab. Beispiel für einen Discovery-Request mit Sender-ID null, als Klartext vor HMAC und Verschlüsselung:

```text
14 00  00 00  00 00 00 00 00 00 00 00  00 00 00 00 00 00 00 00
```

[ServerData-Codec](https://github.com/df-mc/go-nethernet/blob/master/discovery/server_data.go) · [Binärprimitive](https://github.com/df-mc/go-nethernet/blob/master/discovery/binary.go)

## LAN-Signaling und Bedrock-Sitzung

Der Message-Text hat die Form `TYP VERBINDUNGS_ID DATEN`. `CONNECTREQUEST` enthält das SDP-Angebot des Clients, `CONNECTRESPONSE` die SDP-Antwort des Einstiegsdiensts. `CANDIDATEADD` transportiert einen ICE-Kandidaten, `CONNECTERROR` einen Fehlercode. Der ausgehandelte UDP-Pfad trägt ICE/STUN und anschließend DTLS mit SCTP-Datenkanälen. UDP 7551 dient hier dem Discovery- und Signaling-Austausch. [NetherNetProxy zum LAN-Signaling](https://github.com/FlowLabsWorks/NetherNetProxy/blob/main/docs/HOW-IT-WORKS.md)

Die Referenzimplementierung verwendet den zuverlässigen WebRTC-Datenkanal für den Bedrock-Beitritt. Dem Datenkanal-Segment geht ein Byte für die Zahl verbleibender Segmente voraus. Der Bedrock-Handshake handelt zunächst die Netzwerkeinstellungen aus, dann folgen Login, Resource-Pack-Austausch und Weltstart. Die vollständigen Feldschemas sind im versionierten Mojang-Paketindex verlinkt. [Beobachteter Ablauf in 2225](https://github.com/FlowLabsWorks/NetherNetProxy/blob/main/docs/HOW-IT-WORKS.md#4-the-bedrock-handshake) · [Mojang-Paketindex für 26.60](https://mojang.github.io/bedrock-protocol-docs/1.26.60/)

### TransferPacket 85 in den Spielprotokollen 2225 und 2259

| Feld | Kodierung |
| --- | --- |
| Paketheader für Hauptclient | VarUInt, Wert 85 |
| Zieladresse | String mit VarUInt-Bytelänge |
| Zielport | u16 Little Endian |
| Reload World | bool, 1 Byte |
| Gatherings Configuration | optional, bei Abwesenheit 0; sonst Präsenzbyte und Objekt gemäß Mojang-Schema |
| Transfer Screen Settings | ab Protokoll 2259 ein zusätzliches Präsenzbyte; 0 bedeutet nicht vorhanden |

Beispiel für Ziel `192.168.178.50:19132` in Protokoll 2225 mit beiden letzten Bytes auf null. Der Hex-Dump zeigt das innere Paket vor Bedrock-Batching und WebRTC-Verpackung. In Protokoll 2259 folgt ein weiteres Nullbyte für die nicht vorhandenen Transfer Screen Settings.

```text
55 0e 31 39 32 2e 31 36 38 2e 31 37 38 2e 35 30 bc 4a 00 00
```

[Mojangs TransferPacket-Schema](https://mojang.github.io/bedrock-protocol-docs/1.26.70/packets/transfer-packet/)

## Client → Zielserver nach dem Transfer

Der Client fragt die Serverdaten über `GET /v1/join` ab. Die Antwort ist JSON mit Metadaten wie `name`, `protocol`, `version`, `level`, `players` und `maxPlayers`. Der Client sendet sein SDP-Angebot per `POST /v1/join/{id}` und erhält das SDP der Gegenseite. Danach laufen WebRTC und die normale Bedrock-Sitzung direkt zwischen Konsole und Zielserver. [Mojangs HTTP-Signaling-Guide](https://mojang.github.io/bedrock-protocol-docs/guides/nether-net-onboarding-guide/)
