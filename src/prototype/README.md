# Python-Prototyp für NetherNet im LAN

Der Prototyp beantwortet NetherNet-Suchpakete auf UDP 7551. Beim Auswählen des LAN-Eintrags beantwortet er `CONNECTREQUEST` mit `CONNECTRESPONSE` und verhandelt mit aiortc einen lokalen WebRTC-Datenkanal. Mit `--server` führt er anschließend eine minimale Bedrock-Sitzung für Protokoll 2225 (26.60) oder 2259 (26.70) aus und sendet Paket 85 mit dem konfigurierten Ziel. Danach baut die Konsole eine eigene Verbindung zum Bedrock-Server auf. Der Mock-Modus eignet sich für Discovery und WebRTC-Tests.

## Start unter Windows

Python 3.12 verwenden. Im Projektordner ausführen:

```powershell
python -m pip install --target .\src\prototype\.deps -r .\src\prototype\requirements.txt
.\src\prototype\lan-prototype.ps1 serve --name "Minecraft LAN Test"
```

Konsole und Rechner ins gleiche Heimnetz bringen und in Minecraft nach LAN-Spielen suchen. Der Standardwert für `--version` ist `1.26.60`, für `--protocol` ist es `2225`. Wenn du einen anderen Build testest, gib dessen Version und Protokollnummer an. Das prüft zunächst, ob der Eintrag angezeigt wird und ein Beitrittsversuch im Terminal ankommt. Falls der Rechner keine Anfrage sieht, kontrolliere die Windows-Firewall für UDP 7551 im privaten Netzwerk und prüfe, ob Broadcast zwischen den Geräten zugelassen ist. Mit Strg+C beendest du den Listener.

## Mock oder eigener Bedrock-Server

```powershell
.\src\prototype\lan-prototype.ps1 serve --mock --name "Minecraft LAN Test"
.\src\prototype\lan-prototype.ps1 serve --server 192.168.178.50:19132
```

```bash
bash src/prototype/lan-prototype.sh serve --mock --name "Minecraft LAN Test"
bash src/prototype/lan-prototype.sh serve --server 192.168.178.50:19132
```

Ohne Modusoption startet der Mock. `--name`, `--version` und `--protocol` gelten für diesen Modus. Mit `--server` liest das Modul [server.py](server.py) beim Start den Namen, die Version, den Weltnamen, die Spielerzahlen und den Spielmodus über `GET /v1/join`. Auf Port 443 nutzt der Proxy HTTPS mit Zertifikatsprüfung, sonst HTTP. Ohne Portangabe verwendet er TCP 19132. Für den [getesteten Switch-Zugang](../../README.md#eigenen-server-einrichten) den eigenen DNS-Namen mit `:443` als Ziel verwenden. `--port` steuert separat den lokalen UDP-Listener, standardmäßig 7551. Ist der Zielserver unerreichbar oder liefert er keine gültigen Metadaten, endet der Start mit einer Fehlermeldung. Die LAN-Karte verwendet den Stand vom Start des Prototyps. [Mojangs Beschreibung der Statusabfrage](https://mojang.github.io/bedrock-protocol-docs/guides/nether-net-onboarding-guide/#capability-check-and-server-info)

## Verbindungsablauf prüfen

Bei einem Beitritt von der Konsole zeigt das Proxy-Log die Schritte
`CONNECTREQUEST`, `CONNECTRESPONSE`, `WebRTC … connected` und
`Datenkanal offen`. Im Servermodus mit Protokoll 2225 oder 2259 folgen die verarbeiteten
Bedrock-Paketnummern und schließlich `Transfer an lokalen Datenkanal übergeben`.
Der erfolgreiche Beitritt zur Zielwelt lässt sich auf der Konsole oder im Log
des Bedrock-Servers prüfen. Im Mock-Modus erscheint die Größe des ersten
Datenpakets.
Der WebRTC-Test verwendet zusätzlich zu UDP 7551 dynamische lokale UDP-Ports.
Wenn die Antwort gesendet wurde, WebRTC aber beim Verbindungsaufbau bleibt,
prüfe, ob die Windows-Firewall eingehendes UDP für Python im privaten Netzwerk
zulässt. Für den lokalen Verbindungsaufbau sind 35 Sekunden vorgesehen.
Nach gesendetem Transfer bleibt der lokale Datenkanal bis zum Schließen durch
den Client oder höchstens 45 weitere Sekunden offen.

Die Paketvorlagen stammen aus NetherNetProxy v0.1.0-rc2 für Protokoll 2225.
Die Protokoll-2259-Erweiterungen für `NetworkSettings` und `Transfer` folgen
NetherNetProxy v0.2.1. Die Vorlagen und die zugehörige MIT-Lizenz liegen in
[fixtures](fixtures).
[NetherNetProxy-Referenz](https://github.com/FlowLabsWorks/NetherNetProxy/blob/v0.2.1/cmd/nethernet-proxy/bedrock.go)

### Aufruf über Shell-Wrapper

Die Wrapper finden den Prototyp relativ zu ihrem eigenen Speicherort und
binden `.deps` automatisch ein. Sie übernehmen alle Python-Unterbefehle und
Optionen. Unter Git Bash verwendet der Wrapper das Windows-Python. Unter
Linux oder macOS installierst du die Abhängigkeiten für das dortige Python
mit `python3 -m pip install --target src/prototype/.deps -r src/prototype/requirements.txt`.
Bei einem Wechsel zwischen Windows und Unix dieselbe `.deps`-Installation
nur mit dem Python verwenden, für das sie erstellt wurde.

```powershell
.\src\prototype\lan-prototype.ps1 serve --name "Minecraft LAN Test"
.\src\prototype\lan-prototype.ps1 probe --host 127.0.0.1
```

```bash
bash src/prototype/lan-prototype.sh serve --name "Minecraft LAN Test"
bash src/prototype/lan-prototype.sh probe --host 127.0.0.1
```

### Direkter Python-Aufruf

In einem zweiten Terminal kannst du eine Anfrage gezielt an den bereits gestarteten Listener senden:

```powershell
$env:PYTHONPATH = (Resolve-Path .\src).Path + [IO.Path]::PathSeparator + (Resolve-Path .\src\prototype\.deps).Path
python .\src\prototype\lan_prototype.py probe --host 127.0.0.1
python .\src\prototype\lan_prototype.py transfer-hex mc.example.org 443 --protocol 2259
```

Ohne `--host` sendet `probe` an den IPv4-Broadcast im LAN. Der erste Treffer wird mit Absender, Netzwerk-ID und ServerData-Hex angezeigt. Mit `--port` können beide Befehle für lokale Tests einen anderen Port verwenden. [Paketschema](../../protokoll/nethernet.md)
