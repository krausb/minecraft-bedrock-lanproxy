# Minecraft LAN Proxy für Android

Die Android-App veröffentlicht denselben NetherNet-LAN-Einstieg wie der Python-Prototyp:

1. Eine oder mehrere Welten anhaken. **Creative** und **Survival** sind beim ersten Start vorausgewählt und verwenden HTTPS auf Port 443. Über **+ Server hinzufügen** oder **•••** lassen sich lokale Einträge anlegen, bearbeiten und löschen. Liste und Auswahl bleiben auf dem Handy gespeichert.
2. **Server im LAN starten** wählen. Die App prüft die ausgewählten Ziele per `GET /v1/join`. Erreichbare und unterstützte Ziele erhalten eigene LAN-Namen und Netzwerk-IDs. **Aktualisieren** fragt die Spielerzahlen in der App neu ab. Die LAN-Karten werden beim Start erstellt. Falls ein Server erst später verfügbar ist, den Proxy neu starten.
3. Die App beantwortet Minecraft-NetherNet-Discovery auf UDP `7551`, übernimmt das lokale Signaling inklusive Reliable und ACK und sendet bei übereinstimmendem Spielprotokoll (2225 oder 2259) das Transfer-Paket. Den Python-Proxy für den Test stoppen. Die Welt auf der Switch auswählen und den Beitritt im BDS-Log mit `Player Spawned` prüfen.
4. **Proxy stoppen** oder die Aktion in der dauerhaften Android-Benachrichtigung beendet den Listener. Danach lassen sich die Einträge wieder bearbeiten.

Die HTTPS-Option gilt für die Statusabfrage der App. Wird sie abgewählt, erfolgt diese unverschlüsselt über HTTP. Bei einem HTTPS-Fehler gibt es keinen automatischen Wechsel auf HTTP. Die Konsole erhält Host und Port und bestimmt ihren Transport selbst.

Der App-Dienst läuft als Foreground-Service und hält WLAN/CPU während des Betriebs aktiv. Handy und Konsole müssen sich im selben LAN befinden; lokale Broadcasts und UDP müssen im Netzwerk erlaubt sein. Die App antwortet auf Discovery-Broadcasts der Konsole; sie sendet selbst keinen Discovery-Request.

## Android-App bauen

Getestete Konfiguration für den Build mit Gradle 8.13 ist ein JDK 21 und Android SDK 35. Unter PowerShell im Projektstamm:

```powershell
gradle -p .\src\app :app:assembleDebug
```

Die APK liegt danach unter `src\app\app\build\outputs\apk\debug\app-debug.apk`.

## Signierte Releases auf GitHub

Die installierbare APK und ihre SHA-256-Prüfsumme stehen unter [Releases](https://github.com/krausb/minecraft-bedrock-lanproxy/releases). Beim Umstieg von der Debug-APK eigene Serverdaten vorher notieren. Android verlangt wegen der anderen Signatur eine Deinstallation, die lokale Einstellungen löscht.

Für eine neue Version in `src/app/app/build.gradle` den `versionCode` erhöhen und den `versionName` setzen. Nach dem Commit auf `main` einen passenden Tag pushen, beispielsweise für Version 1.3

```powershell
git tag -a v1.3 -m "Minecraft LAN Proxy 1.3"
git push origin v1.3
```

Der Workflow prüft die Protokolle und gleicht den Tag mit der APK-Version ab. Der separate Veröffentlichungsjob benötigt die Repository-Secrets `LANPROXY_KEYSTORE_BASE64` (PKCS12 mit Alias `lanproxy`) und `LANPROXY_KEYSTORE_PASSWORD`. Für alle Updates denselben Schlüssel verwenden und außerhalb des Repositories sichern.

## Separater PowerShell-Modus

Der [Python-Prototyp](../prototype/README.md) kann auch ohne Handy einen Server veröffentlichen. Ersetze den Beispielnamen durch deinen HTTPS-Host und starte im Projektstamm:

```powershell
.\src\lan-prototype.ps1 serve --server mc.example.org:443
```

Der Wrapper leitet Argumente an `src\prototype\lan-prototype.ps1` weiter. Android startet diesen Windows-Befehl nicht; beide Startwege führen unabhängig denselben NetherNet-Ablauf aus.
