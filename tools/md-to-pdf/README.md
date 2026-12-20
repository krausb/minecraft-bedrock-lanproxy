# Markdown als PDF

Der Konverter läuft lokal unter Windows mit Node.js ab Version 22 und Microsoft Edge. Er erzeugt A4-PDFs mit Überschriften, Tabellen, Links, Codeblöcken, lokalen Bildern und gerenderten Mermaid-Diagrammen.

## Installation

Im Projektordner einmal ausführen. npm benötigt dafür Internetzugang.

```powershell
npm.cmd --prefix .\tools\md-to-pdf ci
```

## Konvertierung

```powershell
node .\tools\md-to-pdf\convert.mjs ".\Minecraft-LAN-Proxy-Konzept.md"
```

Das PDF entsteht neben der Markdown-Datei. Mit `--output "Pfad\Datei.pdf"` lässt sich ein anderer Speicherort wählen. Der Zielordner muss existieren. Mit `--force` kann eine vorhandene PDF überschrieben werden.

Bilder über relative Pfade aus dem Dokumentordner oder seinen Unterordnern einbinden. Ein Beispiel ist `![Vorschau](bild.png)`. Externe Bilder vorab lokal speichern. Externe Links im Dokument bleiben anklickbar. Ein fehlerhaftes Mermaid-Diagramm oder ein fehlendes Bild bricht den Export mit einer Fehlermeldung ab.
