# Minecraft LAN Proxy für Android

Die Android-App veröffentlicht denselben NetherNet-LAN-Einstieg wie der Python-Prototyp:

1. Eine oder mehrere Welten anhaken. **Creative** und **Survival** sind beim ersten Start vorausgewählt und verwenden HTTPS auf Port 443. Über **+ Server hinzufügen** oder **•••** lassen sich lokale Einträge anlegen, bearbeiten und löschen. Liste und Auswahl bleiben auf dem Handy gespeichert.
2. **Server im LAN starten** wählen. Die App prüft die ausgewählten Ziele per `GET /v1/join`. Erreichbare und unterstützte Ziele erhalten eigene LAN-Namen und Netzwerk-IDs. **Aktualisieren** fragt Spielerzahlen und Protokolle neu ab. Wenn beim Start kein Ziel erreichbar ist, starte den Proxy nach der Fehlerbehebung erneut.
3. Die App beantwortet Minecraft-NetherNet-Discovery auf UDP `7551`, übernimmt das lokale Signaling inklusive Reliable und ACK und sendet bei übereinstimmendem Spielprotokoll (2225 oder 2259) das Transfer-Paket. Den Python-Proxy für den Test stoppen. Die Welt auf der Switch auswählen und den Beitritt im BDS-Log mit `Player Spawned` prüfen.
4. **Proxy stoppen** oder die Aktion in der dauerhaften Android-Benachrichtigung beendet den Listener. Danach lassen sich die Einträge wieder bearbeiten.

Die HTTPS-Option gilt für die Statusabfrage der App. Wird sie abgewählt, erfolgt diese unverschlüsselt über HTTP. Bei einem HTTPS-Fehler gibt es keinen automatischen Wechsel auf HTTP. Die Konsole erhält Host und Port und bestimmt ihren Transport selbst.

Der App-Dienst läuft als Foreground-Service und hält WLAN/CPU während des Betriebs aktiv. Handy und Konsole müssen sich im selben LAN befinden; lokale Broadcasts und UDP müssen im Netzwerk erlaubt sein. Die App antwortet auf Discovery-Broadcasts der Konsole; sie sendet selbst keinen Discovery-Request.

## Versionswarnungen

Tippe auf die orange Warnung oder den Proxy-Status, um die Details zu lesen. Für Hinweise bei gesperrtem Display müssen Benachrichtigungen für die App und den Kanal **Versionswarnungen** erlaubt sein. Ob Android den Hinweis als Pop-up anzeigt, hängt von den Geräteeinstellungen ab.

- **Client und Server** – Beim lokalen Bedrock-Handshake liest die App die Protokollnummer aus `RequestNetworkSettings` (Paket 193). Weicht sie vom zuletzt gemeldeten Zielprotokoll ab, endet dieser Beitritt vor dem Transfer. Die letzte Clientwarnung bleibt bis zur Bestätigung oder zum Neustart des Proxys sichtbar. Wenn Minecraft den Beitritt schon vor Paket 193 ablehnt, kennt die App die Clientversion nicht.
- **App und Server** – Beim Start, beim Aktualisieren und während des Betriebs etwa alle 60 Sekunden prüft die App das Feld `protocol` von `GET /v1/join`. Eine Welt mit unbekanntem Protokoll wird nicht mehr angekündigt. Andere Welten laufen weiter. Eine unterstützte Antwort hebt die Warnung für das Ziel auf und macht es wieder verfügbar.

Der BDS meldet hier die Bedrock-Spielprotokollnummer, keine separate NetherNet-Version. Unterschiedliche Versionsnamen bei gleicher unterstützter Protokollnummer lösen keine Warnung aus. Ein Timeout, TLS-Fehler oder ungültiges Paket beweist keinen Versionskonflikt. Nach dem Transfer läuft der Spielverkehr direkt zwischen Client und BDS.

## Netzwerkdiagnose

Der Button über dem Proxy-Status öffnet die Live-Ansicht. Sie zeigt die WLAN-Adressen, den Zustand des UDP-Listeners auf Port 7551, die Zahl der angebotenen Welten und die letzten zwölf Ereignisse. Eine IPv6-Adresse dient zur Information. Die LAN-Suche verwendet IPv4.

1. Starte den Proxy, öffne **Netzwerkdiagnose** und tippe auf **Zurücksetzen**. Das leert die Zähler und den Verlauf, während der Proxy weiterläuft.
2. Öffne in Minecraft die LAN-Liste. Prüfe, ob die letzte Suchanfrage die IP des Clients zeigt. Der Zähler für empfangene UDP-Pakete umfasst auch Signaling und unlesbare Nachrichten. Nur gültige Suchanfragen lösen Weltantworten aus.
3. Für einen Vergleich vom PC aus installiere die [Python-Abhängigkeiten](../prototype/README.md) und führe im Projektstamm nacheinander die beiden Befehle aus. Ersetze die erste Adresse durch die WLAN-IPv4 des Handys. Setze die Zähler zwischen den Versuchen zurück.

```powershell
.\src\lan-prototype.ps1 probe --host 192.168.2.46
.\src\lan-prototype.ps1 probe
```

Die erste Probe adressiert das Handy direkt, die zweite sendet einen Broadcast. Der PC zeigt jeweils nur die erste lesbare Antwort. Steigen die Suchanfragen nur beim ersten Test, kommt die Broadcast-Suche nicht als gültige Anfrage in der App an. Die App kann die Zieladresse eines empfangenen Pakets nicht unterscheiden. Führe die Tests daher getrennt aus.

**Kopieren** übernimmt den Bericht inklusive IP-Adressen in die Zwischenablage. Entferne persönliche Daten vor dem Teilen. Die App speichert den Verlauf nur im Arbeitsspeicher. Ein neuer Proxy-Start beginnt mit leeren Zählern. Eine gesendete Antwort belegt die Übergabe an den lokalen Socket. Ein Beitrittsversuch zählt eine neu angeforderte Sitzung, der erfolgreiche Beitritt ist am BDS zu prüfen.

## Android-App bauen

Getestete Konfiguration für den Build mit Gradle 8.13 ist ein JDK 21 und Android SDK 35. Unter PowerShell im Projektstamm:

```powershell
gradle -p .\src\app :app:assembleDebug
```

Die APK liegt danach unter `src\app\app\build\outputs\apk\debug\app-debug.apk`.

## Signierte Releases auf GitHub

Die installierbare APK und ihre SHA-256-Prüfsumme stehen unter [Releases](https://github.com/krausb/minecraft-bedrock-lanproxy/releases). Beim Umstieg von der Debug-APK eigene Serverdaten vorher notieren. Android verlangt wegen der anderen Signatur eine Deinstallation, die lokale Einstellungen löscht.

Für eine neue Version in `src/app/app/build.gradle` den `versionCode` erhöhen und den `versionName` setzen. Nach dem Commit auf `main` einen passenden Tag pushen, beispielsweise für Version 1.6

```powershell
git tag -a v1.6 -m "Minecraft LAN Proxy 1.6"
git push origin v1.6
```

Der Workflow prüft die Protokolle und gleicht den Tag mit der APK-Version ab. Der separate Veröffentlichungsjob benötigt die Repository-Secrets `LANPROXY_KEYSTORE_BASE64` (PKCS12 mit Alias `lanproxy`) und `LANPROXY_KEYSTORE_PASSWORD`. Für alle Updates denselben Schlüssel verwenden und außerhalb des Repositories sichern.

## Separater PowerShell-Modus

Der [Python-Prototyp](../prototype/README.md) kann auch ohne Handy einen Server veröffentlichen. Ersetze den Beispielnamen durch deinen HTTPS-Host und starte im Projektstamm:

```powershell
.\src\lan-prototype.ps1 serve --server mc.example.org:443
```

Der Wrapper leitet Argumente an `src\prototype\lan-prototype.ps1` weiter. Android startet diesen Windows-Befehl nicht; beide Startwege führen unabhängig denselben NetherNet-Ablauf aus.
