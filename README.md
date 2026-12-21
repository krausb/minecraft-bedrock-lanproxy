# Minecraft Bedrock LAN Proxy

Mit dem LAN-Proxy erscheint ein eigener **Bedrock Dedicated Server (BDS)** in der LAN-Liste von Minecraft. Handy oder PC und Konsole müssen im selben lokalen Netz sein. Der Server darf zu Hause oder im Internet stehen.

Der Proxy vermittelt den Beitritt. Nach dem Wechsel zur Zielwelt spielt die Konsole direkt auf dem BDS. Du kannst den Proxy dann stoppen und für den nächsten Beitritt wieder starten. Für den hier getesteten Switch-Zugang brauchst du weder ein zusätzliches Bot-Konto noch eine Änderung der DNS-Einstellungen auf der Konsole.

[Android-APK herunterladen](https://github.com/krausb/minecraft-bedrock-lanproxy/releases/latest) · [Eigenen Server einrichten](#eigenen-server-einrichten) · [Python starten](#python-starten) · [Fehlersuche](#fehlersuche)

## Schnellstart mit Android

<img src="LanProxy-Android.png" align="right" width="216" alt="Serverauswahl der Android-App mit Creative und Survival">

1. Installiere die signierte APK aus den **Assets** des [aktuellen Releases](https://github.com/krausb/minecraft-bedrock-lanproxy/releases/latest) auf einem Gerät ab Android 8. Beim Wechsel von einer Debug-APK zuerst eigene Einträge notieren und die alte App deinstallieren. Die Signaturen unterscheiden sich.
2. Verbinde Handy und Konsole mit demselben Heimnetz. Ein Gast-WLAN mit Geräteisolation verhindert oft die LAN-Suche.
3. Tippe auf **+ Server hinzufügen**. Gib einen Anzeigenamen, den Hostnamen ohne `https://` und den Port ein. Für das unten beschriebene Setup verwendest du `mc.example.org`, Port **443** und aktivierst **HTTPS**. Ersetze den Beispielnamen durch deine eigene Domain.
4. Wähle die gewünschten Welten aus und tippe auf **Server im LAN starten**. Die voreingestellten Profile **Creative** und **Survival** zeigen auf die Server des Projekts. Über **•••** kannst du sie vor dem Start bearbeiten oder löschen.
5. Öffne in Minecraft die LAN-Spiele und wähle deine Welt. Wenn du im Spiel bist und das BDS-Log `Player Spawned` meldet, war der Beitritt erfolgreich.

<br clear="right">

Die App speichert Liste und Auswahl lokal. **Aktualisieren** fragt die Spielerzahlen neu ab. Beim Start veröffentlicht die App nur erreichbare Ziele mit unterstütztem Protokoll. Wird ein Server erst später verfügbar, stoppe und starte den Proxy erneut.

Der Android-Dienst läuft mit einer Benachrichtigung im Vordergrund. Du kannst das Display ausschalten. Falls die LAN-Suche bei gesperrtem Gerät aussetzt, prüfe die Akku- und WLAN-Einstellungen des Handys. Über **Proxy stoppen** oder die Benachrichtigung beendest du den Dienst.

## Was ist getestet?

Stand 21. Dezember 2026 · [Release v1.5](https://github.com/krausb/minecraft-bedrock-lanproxy/releases/tag/v1.5)

| Kombination | Nachweis |
| --- | --- |
| Nintendo Switch → Python-Proxy → externer BDS 1.26.71.1 | Erfolgreicher Beitritt über die LAN-Liste mit HTTPS auf Port 443 und Spielprotokoll 2259. Der BDS meldete `Player Spawned`. |
| Android-App | Im Android-15-Emulator lieferten beide vorkonfigurierten Server Status und Spielerzahlen über HTTPS. Der Discovery-Test erhielt zwei Antworten auf eine Suchanfrage. |
| Zwei Welten gleichzeitig | Mit der Android-App v1.4 auf einem Xiaomi-Handy waren Creative und Survival in Minecraft für Windows sichtbar. Die Anzeige beider Welten auf einer echten Switch ist noch offen. |
| Weitere Geräte | Ein vollständiger Beitritt über die Android-App, der Betrieb mit ausgeschaltetem Display sowie PlayStation und Xbox sind noch nicht auf echten Geräten bestätigt. |

Beide Implementierungen unterstützen **2225** (26.60) und **2259** (26.70 und der getestete 26.71-Build). Client und Server müssen dasselbe unterstützte Spielprotokoll sprechen. Entscheidend ist das Feld `protocol` in der Serverantwort. Der Proxy übersetzt keine Spielversionen.

## Eigenen Server einrichten

Das folgende Beispiel verwendet einen privaten Server mit Zugangsliste. Für die Switch ist der erprobte Weg ein DNS-Name mit gültigem HTTPS-Zertifikat. Ein erfolgreicher HTTP-Abruf vom PC allein reicht als Nachweis für die Konsole nicht aus.

### 1. Bedrock Dedicated Server konfigurieren

Lade den [Bedrock Dedicated Server](https://www.minecraft.net/en-us/download/server/bedrock) für dein System herunter. Prüfe vor einem Update die oben unterstützten Spielprotokolle. Sichere bei einer bestehenden Installation die Welt und die Konfiguration. Stoppe den BDS, passe die vorhandenen Einträge in `server.properties` an und starte ihn neu.

```properties
server-name=Familienwelt
transport=nethernet
server-port=19132
online-mode=true
allow-list=true
max-players=10
```

Lass `level-name` bei einer bestehenden Welt unverändert. Füge in der **BDS-Konsole** jeden zugelassenen Xbox-Gamertag hinzu. Namen mit Leerzeichen stehen in Anführungszeichen.

```text
allowlist add "Mein Gamertag"
allowlist list
```

Die Anmeldung und die Zugangsliste prüft der BDS. Der Anzeigename in der App ändert weder die Welt noch die Berechtigungen. Siehe [Mojangs Serveranleitung](https://help.minecraft.net/hc/en-us/articles/49914677714957) und [Microsofts Anleitung zur Allowlist](https://learn.microsoft.com/en-us/minecraft/creator/documents/bedrockserver/getting-started?view=minecraft-bedrock-stable).

### 2. Den Status am BDS prüfen

Auf dem Server selbst, sofern der BDS dort auf dem Loopback-Interface erreichbar ist:

```bash
curl -fsS http://127.0.0.1:19132/v1/join
```

Bei Containern verwendest du aus dem passenden Netz die interne Adresse des BDS. Eine passende Antwort sieht beispielsweise so aus:

```json
{"name":"Familienwelt","protocol":2259,"version":"1.26.71","level":"Meine Welt","players":0,"maxPlayers":10,"gameType":1}
```

Für einen reinen LAN-Test mit einem HTTP-fähigen Client kannst du die LAN-Adresse des BDS und Port `19132` eintragen und HTTPS in der App deaktivieren. Die Option steuert nur die Statusabfrage der App. Die Konsole entscheidet nach dem Transfer selbst, ob sie TLS verwendet.

### 3. HTTPS für die Konsole bereitstellen

1. Lege für `mc.example.org` einen DNS-Eintrag an, der auf deinen Server oder den vorgeschalteten HTTPS-Endpunkt zeigt. Veröffentliche einen IPv6-Eintrag nur bei funktionierender IPv6-Erreichbarkeit.
2. Richte auf TCP **443** ein öffentlich vertrauenswürdiges Zertifikat für diesen Namen ein, zum Beispiel von Let's Encrypt. Der Reverse-Proxy muss den BDS intern per HTTP erreichen.
3. Leite **beide** Pfade mit unveränderter Methode, Anfrage und Antwort weiter. `GET /v1/join` liefert die Metadaten. `POST /v1/join/{networkId}` tauscht die WebRTC-Verbindungsdaten aus. Eine vorgeschaltete Browser-Anmeldung oder eine HTML-Weiterleitung verhindert diesen Austausch. Siehe [Mojangs NetherNet-Signaling](https://mojang.github.io/bedrock-protocol-docs/guides/nether-net-onboarding-guide/).

Beispiel für einen bestehenden NGINX-Server mit bereits ausgestelltem Zertifikat und BDS auf demselben Host. Passe Domain, Zertifikatspfade und Backend-Adresse an.

```nginx
server {
    listen 443 ssl;
    server_name mc.example.org;

    ssl_certificate     /etc/letsencrypt/live/mc.example.org/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/mc.example.org/privkey.pem;

    location ~ ^/v1/join(/|$) {
        proxy_pass http://127.0.0.1:19132;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
    }

    location / { return 404; }
}
```

Prüfe die Konfiguration vor dem Neuladen mit `nginx -t`. Der [NGINX-Upstream ohne angehängten URI](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_pass) erhält den vollständigen Pfad.

**Getestete Variante mit K3s.** Traefik nimmt HTTPS am EntryPoint `websecure` an. Eine `IngressRoute` je Host leitet den Pfad `/v1/join` und alle Unterpfade unter `/v1/join/` an einen HTTP-Service auf TCP 19132 weiter. cert-manager erstellt das TLS-Secret im Namespace der Route. Für zwei Welten können zwei DNS-Namen denselben HTTPS-Port verwenden. Jedes Ziel braucht zusätzlich einen eigenen erreichbaren UDP-Pfad.

Prüfe den **öffentlichen** Namen aus dem Netz der Konsole. Lass die Zertifikatsprüfung eingeschaltet.

```bash
curl -fsS https://mc.example.org/v1/join
```

Die Antwort sollte dieselbe Welt und dasselbe Protokoll wie die interne Abfrage zeigen. Wenn du HTTPS über 443 verwendest, muss der interne HTTP-Port 19132 für diesen Weg nicht öffentlich zugänglich sein.

### 4. UDP für den Spielverkehr einrichten

| Verbindung | Transport | Wo muss sie funktionieren? |
| --- | --- | --- |
| Konsole ↔ Handy oder PC | UDP 7551 und dynamische lokale WebRTC-Ports | Im Heimnetz. Für 7551 ist keine Weiterleitung aus dem Internet nötig. |
| App bzw. PC und Konsole → HTTPS-Endpunkt | TCP 443 | Aus dem Netz der Konsole bis zum Reverse-Proxy |
| Reverse-Proxy → BDS | TCP 19132 im Beispiel | Intern auf dem Host oder im Cluster |
| Konsole ↔ BDS | UDP über die ausgehandelten ICE-Kandidaten | Direkt zwischen Konsole und Server, auch durch Firewall und NAT |

Wenn ausgehendes UDP und der Rückverkehr erlaubt sind, beginne ohne `server-udp-ports`. Der BDS kann dann dynamische Ports verwenden. Verlangt dein Hosting feste Weiterleitungen, müssen die angekündigte Adresse, die Portzuordnung und die tatsächlichen Firewall- und NAT-Regeln zusammenpassen.

Beispiel für einen Server hinter NAT mit öffentlicher **Beispieladresse** `203.0.113.10`. Ersetze die Adresse und verwende die tatsächlich zugewiesenen Ports:

```properties
server-udp-ports=203.0.113.10:19132-19141:32000-32009
```

Leite dazu UDP 19132–19141 außen auf UDP 32000–32009 innen jeweils in derselben Reihenfolge weiter. Der Eintrag in `server.properties` erstellt diese Regeln nicht. Bei mehreren Instanzen auf derselben öffentlichen IP müssen die externen UDP-Bereiche getrennt sein. Im getesteten K3s-Setup ist UDP separat über `hostPort` angebunden. Ein HTTP-Ingress allein deckt den Spielverkehr nicht ab. [Mojangs Beispiele für UDP und NAT](https://help.minecraft.net/hc/en-us/articles/49914677714957)

## Python starten

Für einen einzelnen Server kannst du statt des Handys einen PC mit Python 3.12 verwenden. Öffne PowerShell im Projektstamm und ersetze `mc.example.org` durch deinen Hostnamen.

```powershell
python -m pip install --target .\src\prototype\.deps -r .\src\prototype\requirements.txt
.\src\lan-prototype.ps1 serve --server mc.example.org:443
```

Der Python-Proxy nutzt auf Port 443 HTTPS mit Zertifikatsprüfung, sonst HTTP. Ohne Portangabe gilt 19132. Die Option `--port` legt den lokalen Discovery-Port fest. Mit `Strg+C` beendest du den Proxy. Weitere Beispiele für Linux, macOS, Mock-Modus und Paketdiagnose stehen in der [Python-Anleitung](src/prototype/README.md).

## Wie der Beitritt funktioniert

```mermaid
sequenceDiagram
    participant C as Konsole
    participant P as Android oder Python im LAN
    participant H as HTTPS-Endpunkt
    participant B as Bedrock Dedicated Server
    P->>H: GET /v1/join je Ziel
    H->>B: Status per HTTP abrufen
    B-->>H: Metadaten
    H-->>P: JSON mit Spielprotokoll und Spielerzahlen
    C->>P: Discovery-Broadcast auf UDP 7551
    P-->>C: LAN-Karte je Welt mit eigener Netzwerk-ID
    C->>P: CONNECTREQUEST für die gewählte ID
    P-->>C: CONNECTRESPONSE
    C->>P: Lokale WebRTC- und Bedrock-Sitzung
    P-->>C: TransferPacket mit Host und Port
    C->>H: GET /v1/join und POST mit SDP-Angebot
    H->>B: Signaling weiterleiten
    B-->>H: SDP-Antwort mit ICE-Kandidaten
    H-->>C: SDP-Antwort
    C->>B: WebRTC über UDP und Bedrock-Anmeldung
    B-->>C: Spieler betritt die Welt
```

Die Android-App beantwortet eine Suche auf einem gemeinsamen UDP-Socket. Jede veröffentlichte Welt hat eine eigene Netzwerk-ID. Die Empfänger-ID der Signaling-Nachricht bestimmt, für welches Ziel die lokale Sitzung das Transferpaket erzeugt.

Beide Implementierungen verarbeiten klassische Meldungen sowie Reliable-Nachrichten mit Bestätigung und Wiederholung. Für 2259 enthalten `NetworkSettings` und `Transfer` jeweils ein zusätzliches Nullbyte. Nach der lokalen Initialisierung (Paket 113) übergibt der Proxy das Transferpaket (85) an den Datenkanal. Der Client bekommt darin Host und Port, kein URL-Schema. Die Details stehen im [Paketformat](protokoll/nethernet.md).

## Fehlersuche

Ab v1.5 zeigt die Android-App **Versionswarnungen** direkt über dem Proxy-Status, im Statusdialog und als Android-Benachrichtigung. Ein Unterschied zwischen Client und Zielserver betrifft nur diesen Beitritt. Meldet der Server ein von der App nicht unterstütztes Spielprotokoll, setzt sie die Veröffentlichung dieser Welt bis zur nächsten erfolgreichen Kompatibilitätsprüfung aus. [Details und Grenzen der Erkennung](src/app/README.md#versionswarnungen)

Ab v1.4 zeigt **Netzwerkdiagnose** die WLAN-Adressen des Handys, den lokalen UDP-Listener, Zähler und die letzte Suchanfrage. Öffne die Diagnose, tippe auf **Zurücksetzen** und öffne dann nur auf dem zu prüfenden Gerät die LAN-Liste. Bei zwei aktiven Welten sollte eine gültige Suche zwei Antworten auslösen. [Direktvergleich mit der Python-Probe](src/app/README.md#netzwerkdiagnose)

**Der entscheidende Nachweis ist der Beitritt auf dem Zielserver.** Ein grüner Status belegt die Metadatenabfrage des Proxys. Ein Transfer-Log belegt die lokale Übergabe des Pakets. Der lokale Kanal darf sich danach schließen.

| Beobachtung | Nächster Schritt |
| --- | --- |
| App meldet „Nicht erreichbar“ | Auf **Details** tippen. Host, Port und HTTPS prüfen. Die öffentliche URL mit `curl` testen und die Antwort mit dem internen BDS vergleichen. |
| Server ist online, fehlt aber in der LAN-Liste | Auswahl prüfen, Proxy neu starten, Gastnetz und Client-Isolation ausschließen. UDP 7551 im privaten Netz prüfen. Zum Eingrenzen nur einen Proxy betreiben. |
| `CONNECTREQUEST` erscheint, WebRTC verbindet sich nicht | Lokale Firewall und dynamische UDP-Ports prüfen. Einzelne fehlgeschlagene ICE-Kandidaten sind unkritisch, wenn ein anderes Paar erfolgreich ist und WebRTC `connected` meldet. |
| Client und Ziel melden unterschiedliche Protokolle | Versionsstände abgleichen. Im Python-Mock wird kein Transfer ausgeführt. |
| „initial connection 115“ nach Transfer | Prüfen, ob der HTTPS-Endpunkt beim Beitritt eine neue Verbindung erhält. Im Switch-Test scheiterte TLS direkt auf TCP 19132 mit Alert 40. Ein gültiges Zertifikat am DNS-Namen auf 443 löste diesen Fall. Der Fehlercode allein identifiziert die Ursache nicht. |
| GET funktioniert, POST scheitert | Pfad inklusive Netzwerk-ID, HTTP-Methode und Weiterleitung des SDP-Inhalts prüfen. Bei mehreren Welten müssen GET und POST desselben Hosts denselben BDS erreichen. |
| Signaling erfolgreich, kein Spielbeitritt | ICE-Adressen, UDP-Zuordnung, Firewall und BDS-Log prüfen. Bei abgewiesener Anmeldung Gamertag und Allowlist kontrollieren. |

## Entwicklung

| Bereich | Einstieg |
| --- | --- |
| Android | [Java-App](src/app/README.md) mit Foreground-Service, WebRTC und lokaler Serververwaltung |
| Desktop | [Python-Prototyp](src/prototype/README.md) mit aiortc und Diagnosebefehlen |
| Protokoll | [Paketaufbau und Beispiele](protokoll/nethernet.md) |
| Veröffentlichung | [GitHub Actions](.github/workflows/android-release.yml) baut bei einem zur App-Version passenden Versions-Tag die APK, signiert sie und veröffentlicht sie mit SHA-256-Prüfsumme. |

Für den Android-Build werden JDK 21, Gradle 8.13 und Android SDK 35 verwendet. Die folgenden Prüfungen laufen in PowerShell im Projektstamm mit installierten Python-Abhängigkeiten. Der Java-Test benötigt nur ein JDK ab 17.

```powershell
$env:PYTHONPATH = (Resolve-Path .\src).Path + [IO.Path]::PathSeparator + (Resolve-Path .\src\prototype\.deps).Path
python -m unittest discover -s .\src\prototype\tests

$src = "src/app/app/src/main/java/de/minecraft/lanproxy"
javac --release 17 -encoding UTF-8 -d src/app/build/check "$src/domain/*.java" "$src/protocol/*.java" src/app/tests/ProtocolTest.java
java -ea -cp src/app/build/check ProtocolTest
```

## Lizenz und Referenzen

Für das Projekt gilt die [GNU GPL v3](LICENSE). Die Bedrock-Paketvorlagen stammen aus [NetherNetProxy](https://github.com/FlowLabsWorks/NetherNetProxy). Die zugehörigen MIT-Lizenzhinweise liegen bei den [Android-Assets](src/app/app/src/main/assets/NetherNetProxy-LICENSE.txt) und den [Python-Vorlagen](src/prototype/fixtures/NetherNetProxy-LICENSE.txt).

[archnovation.dev](https://archnovation.dev)
