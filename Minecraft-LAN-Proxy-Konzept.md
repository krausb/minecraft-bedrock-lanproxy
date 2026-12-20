# Konzept für einen lokalen Minecraft-Bedrock-LAN-Proxy

Stand: 29. November 2026

## Ziel

Eine Android-App macht einen eigenen Minecraft-Bedrock-Server für die PlayStation als LAN-Spiel sichtbar. Nach Auswahl des Eintrags verbindet sich die Konsole direkt mit dem Zielserver. Für Nintendo Switch ist der Beitritt über die Minecraft-Freundesliste als zweiter Weg vorgesehen. Als erstes Testziel dient ein eigener Bedrock Dedicated Server (BDS) im Heimnetz. Ein extern gehosteter Server und ein Java-Server mit kompatiblem Geyser-Endpunkt kommen danach.

## Technische Grundlage

Mojang empfiehlt seit dem Wechsel auf NetherNet einen BDS ab 26.60 mit `transport=nethernet`. Beim Standardport 19132 nennt die offizielle Anleitung TCP und UDP. NetherNet verwendet WebRTC für die Verbindung. Der LAN-Einstieg verwendet UDP 7551 zur lokalen Erkennung und eine anschließende NetherNet-Sitzung. Ein älterer RakNet-UDP-Relay wie Phantom eignet sich als historischer Vergleich. Der Prototyp setzt auf NetherNet und nutzt Bedrocks Transfer-Paket für den Wechsel zum Zielserver. [Mojang zum Server-Setup](https://help.minecraft.net/hc/en-us/articles/49914677714957) · [NetherNet-Spezifikation](https://github.com/df-mc/nethernet-spec) · [Phantom](https://github.com/jhead/phantom)

## PlayStation – LAN-Einstieg

1. In der App Zielhostname oder IP und Port eingeben und **LAN-Eintrag starten** wählen. App und Konsole befinden sich im selben lokalen Broadcast-Netz. Ein Gastnetz mit Client-Isolation kann die Erkennung verhindern.
2. Die App beantwortet NetherNet-LAN-Erkennung auf UDP 7551. Die PlayStation zeigt einen benannten LAN-Eintrag in Minecraft an.
3. Beim Beitritt übernimmt der lokale Dienst das NetherNet-Signaling, öffnet den WebRTC-Datenkanal und führt die für den jeweiligen Bedrock-Build erforderliche minimale Spielsitzung aus.
4. Sobald die Konsole einen Transfer verarbeiten kann, sendet der Dienst ein `TransferPacket` mit Zieladresse und Port. Die Konsole eröffnet eine neue Verbindung zum Zielserver. Dort greifen die normale Spieleranmeldung und die Allowlist.
5. Nach erfolgreichem Beitritt kann die App gestoppt werden. Sie veröffentlicht weitere LAN-Einträge für neue Beitritte, solange der Dienst läuft.

Der Zielserver muss aus Sicht der Konsole erreichbar sein. Bei externem Hosting sind neben dem TCP-Signaling die für WebRTC konfigurierten UDP-Ports relevant. Beim Zugriff aus dem Heimnetz kann eine interne Adresse nötig sein, wenn der Router die eigene öffentliche Adresse intern nicht zurückleitet. Port 7551 bleibt im Heimnetz. [BedrockTogether zur LAN-Erkennung](https://bedrocktogether.net/troubleshooting/) · [NetherNetProxy zur Transfer-Architektur und zu Ports](https://github.com/FlowLabsWorks/NetherNetProxy)

## Architekturübersicht vom Client zum Zielserver

```mermaid
sequenceDiagram
    participant C as PlayStation mit Minecraft Bedrock
    participant P as Android-App im Heimnetz
    participant S as Bedrock Dedicated Server

    Note over C,P: 1. LAN-Eintrag finden
    C->>P: DiscoveryRequest als UDP-Broadcast an Port 7551
    P-->>C: DiscoveryResponse mit Name und Sitzungskennung
    Note over C: Minecraft zeigt den LAN-Eintrag an

    Note over C,P: 2. LAN-Eintrag auswählen
    C->>P: NetherNet-Signaling für die ausgewählte Sitzung
    P-->>C: Antwort und WebRTC-Verbindungsdaten
    C->>P: WebRTC-Datenkanal und minimaler Bedrock-Beitritt
    P-->>C: TransferPacket mit Host und Port des Zielservers

    Note over C,S: 3. Neue Direktverbindung zum Zielserver
    C->>S: NetherNet-Signaling über TCP am Zielport
    S-->>C: WebRTC-Verbindungsdaten
    C->>S: WebRTC über UDP und Bedrock-Anmeldung
    S-->>C: Beitritt zur Welt und anschließender Spielverkehr
```

**LAN-Suche.** Die Konsole sendet ihre Suche an das lokale Broadcast-Netz. Der Pfeil im Diagramm zeigt die Android-App als Empfänger. Die Discovery-Antwort liefert den Anzeigenamen und die Kennung der lokalen Sitzung. Der LAN-Eintrag steht damit für die App im Heimnetz. [NetherNet-Spezifikation zur LAN-Erkennung](https://github.com/df-mc/nethernet-spec#lan-discovery)

**Übergabe.** Beim Auswählen des Eintrags baut Minecraft eine kurze Sitzung mit der App auf. Ein Beispiel wäre eine PlayStation unter `192.168.178.20`, eine App unter `192.168.178.30` und ein Zielserver unter `192.168.178.50:19132`. Die App liefert diese Zieladresse im `TransferPacket`. Der Zielserver ist an der LAN-Suche und der lokalen Sitzung der App unbeteiligt. [NetherNetProxy zur Transfer-Architektur](https://github.com/FlowLabsWorks/NetherNetProxy#how-it-works)

**Spielverbindung.** Die PlayStation spricht den Zielserver selbst an. Bei einem gehosteten Server führt dieser Weg über den Router ins Internet. Der TCP-Port des Servers dient dem Verbindungsaufbau. Der Spielverkehr läuft über die ausgehandelten UDP-Ports. Die App kann nach dem Beitritt beendet werden. [Mojang zum Server-Setup](https://help.minecraft.net/hc/en-us/articles/49914677714957) · [NetherNetProxy zur direkten Spielverbindung](https://github.com/FlowLabsWorks/NetherNetProxy#faq)

| Beobachtung | Zuerst prüfen |
| --- | --- |
| Der Eintrag erscheint nicht. | Broadcast zwischen Konsole und Handy, Client-Isolation, LAN-Berechtigung und UDP 7551 am Handy. |
| Der Eintrag erscheint, aber die App meldet keinen Transfer. | NetherNet-Verbindungsaufbau und Bedrock-Handshake zwischen Konsole und App. |
| Die App meldet den Transfer, aber die Welt öffnet sich nicht. | Erreichbarkeit des Ziels von der Konsole aus, TCP- und UDP-Freigaben, Bedrock-Version, Anmeldung und Allowlist. |

Das Diagramm beschreibt die geplante PlayStation-Verbindung. Der konkrete Ablauf ist noch auf der Konsole zu testen. Der Switch-Weg über die Freundesliste ist unten beschrieben.

## Nintendo Switch – Freundesliste

BedrockTogether dokumentiert für Switch einen beitretbaren Eintrag in der Minecraft-Freundesliste über ein separates Microsoft-Konto mit Xbox-Profil. Ein öffentliches NetherNetProxy-Projekt nennt Switch im Titel, weist in seinen Testergebnissen jedoch nur Xbox aus. Ein rein lokaler Switch-Beitritt bleibt deshalb eine Testhypothese. Der geplante Switch-Weg verwendet einen separaten Dienst, der einen beitretbaren Eintrag veröffentlicht, etwa mit MCXboxBroadcast als Referenz. Die Switch tritt über diesen Eintrag bei und gelangt zum konfigurierten Bedrock-Ziel. [BedrockTogether-Anleitung für Switch](https://bedrocktogether.net/how-to-join-minecraft-server-nintendo-switch/) · [NetherNetProxy-Teststand](https://github.com/FlowLabsWorks/NetherNetProxy#status-and-limitations) · [MCXboxBroadcast](https://github.com/MCXboxBroadcast/Broadcaster)

Der Dienst kann zuerst auf dem Serverhost oder einem separaten Rechner laufen. Er benötigt Internetzugang und ein für die Veröffentlichung eingerichtetes Konto. Anmeldedaten und Tokens bleiben beim Dienst. Vor einer Integration in die App sind Anmeldung, Sitzungsablauf und Wiederanmeldung mit einer echten Switch zu prüfen. Die App kann für den ersten Switch-Test entfallen.

## Aufbau und Umsetzung

| Baustein | Aufgabe |
| --- | --- |
| Android-Oberfläche | Ein Ziel speichern, LAN-Eintrag starten und stoppen, Betriebszustand und Fehler anzeigen. Kotlin ist für die App-Schicht vorgesehen. |
| Android-Dienst | Nach Nutzeraktion starten, Listener und Sitzungen verwalten und sie bei Stopp oder Netzwechsel freigeben. Für den Betrieb im Hintergrund einen passenden Foreground-Service-Typ und die Berechtigungen für die gewählte Android-Zielversion prüfen. |
| Protokollkern | Discovery, NetherNet-Signaling und minimale Bedrock-Sitzung mit Transfer. Go ist die erste Wahl für den Desktop-Prototyp. NetherNetProxy und gophertunnel dienen als Referenzen. Eine kleine native Bindung für Android wird erst nach dem Konsolentest geprüft. |
| Switch-Dienst | Xbox-Freundessitzung veröffentlichen und auf dasselbe Serverziel führen. Lebenszyklus und Anmeldung laufen unabhängig vom Android-LAN-Dienst. |

Für Android gehört die lokale Netzwerkberechtigung in die Planung. Laut Android-Dokumentation wird sie ab Android 17 für Apps mit entsprechendem Target SDK erzwungen. Im Fehlerfall zeigt die App getrennt an, ob WLAN oder LAN-Berechtigung fehlen, Port 7551 belegt ist oder der lokale Handshake scheitert. „Transfer gesendet“ bezeichnet den Übergabepunkt. Den erfolgreichen Beitritt belegt der Zielserver. [Android zur LAN-Berechtigung](https://developer.android.com/privacy-and-security/local-network-permission) · [Android zu Foreground Services](https://developer.android.com/develop/background-work/services/fgs/service-types) · [gophertunnel](https://github.com/Sandertv/gophertunnel)

## Etappen und Abnahme

| Etappe | Nachweis |
| --- | --- |
| 1. Zielserver prüfen | Mit einem Bedrock-Client auf PC oder Mobilgerät direkt verbinden. Konsolen-, Server- und Protokollversion für den Test festhalten. Zielserver und LAN-Listener für den ersten Versuch auf getrennten Geräten betreiben, damit sich Discovery-Einträge eindeutig zuordnen lassen. |
| 2. PlayStation am Desktop | Go-Prototyp im selben Netz starten. LAN-Eintrag erscheint, Transfer wird gesendet und der Spieler erreicht die Welt mit aktiviertem Online-Modus. Prototyp stoppen und prüfen, dass das Spiel weiterläuft. |
| 3. PlayStation mit Android | Dieselbe Abnahme vom Handy aus wiederholen. Zusätzlich App-Wechsel, Display aus, wiederholten Beitritt, Stopp und WLAN-Wechsel testen. |
| 4. Switch | Zuerst beobachten, ob der LAN-Eintrag im getesteten Switch-Build überhaupt erscheint. Anschließend Freundeslisten-Beitritt testen und den erfolgreichen Beitritt im Serverlog bestätigen. |
| 5. Fehlerfälle | Falschen Port, nicht erreichbaren Server, Versionskonflikt und fehlenden Allowlist-Eintrag getrennt testen. Nach einem Bedrock-Update LAN-Erkennung, Transfer und Freundeslisten-Beitritt erneut prüfen. |

Für den ersten Prototyp reicht ein festes Ziel und eine nachweislich funktionierende Kombination aus Konsolen- und Serverversion. Die größte technische Unbekannte ist der minimale Bedrock-Handshake, den der jeweilige Konsolen-Build vor dem Transfer akzeptiert. Der Desktop-Test klärt das vor dem Aufwand für Android-Oberfläche und Hintergrundbetrieb. Servertyp, konkrete Konsolenmodelle und Versionen werden beim ersten Test festgehalten.
