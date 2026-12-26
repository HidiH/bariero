# Bariero

**Sperrt Werbung und Tracker für das ganze Android-Gerät, direkt auf dem Gerät und ohne Root.**

Bariero beantwortet die DNS-Anfragen deiner Apps. Adressen auf einer Sperrliste führen ins Leere,
alles andere geht an den DNS-Server deiner Wahl. Durch das lokale VPN von Bariero läuft nur DNS; der
übrige Verkehr nimmt seinen gewohnten Weg und geht über keinen fremden Server.

Einige Apps, die sich mit einem VPN oft schlecht vertragen, sind ab Werk ausgenommen, darunter Play
Store, Gmail, Google Fotos, Signal und Threema. Das lässt sich unter *Apps* für jede App ändern.

Kein Konto, keine Werbung, keine Auswertung.

<p>
<img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/1.png" width="200" alt="Startseite">
<img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/2.png" width="200" alt="Aktivität">
<img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/3.png" width="200" alt="Einzelheiten zu einer Adresse">
<img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/4.png" width="200" alt="Sperrlisten">
</p>

## Was die App kann

- Anfragen live ansehen und jede Adresse mit einem Tipp sperren oder freigeben
- Zu jeder Adresse zeigen, welche Liste sie sperrt und welche App sie angefragt hat
- Rund 40 Sperrlisten direkt von ihren Autoren mit einer gemessenen Grundauswahl, dazu beliebige Listen aus dem Netz
- Pause von 5 Minuten bis 4 Stunden, ohne die Verbindung zu trennen
- Einzelne Apps ausnehmen oder nur ausgewählte Apps filtern
- 20 DNS-Server von 14 Anbietern, verschlüsselt (DNS over HTTPS) oder unverschlüsselt, oder ein eigener Server
- Namen im Heimnetz wie `fritz.box` beantwortet weiter der Router
- Sperrt ein Netzwerk deinen DNS-Server, springt auf Wunsch der vom Netzwerk ein, nur solange du dort bist
- Regeln, Listen und Einstellungen in eine Datei sichern und wiederherstellen
- Prüft, ob Android oder der Gerätehersteller den Filter im Hintergrund beenden könnte, und führt zur passenden Einstellung
- Findet eigene Regeln, die nichts mehr bewirken
- Kachel in den Schnelleinstellungen, Verknüpfungen, Steuerung durch Tasker und ähnliche Apps
- Auf Stromsparen ausgelegt: bei dunklem Bildschirm ruht die App

## Installieren

Das APK liegt unter [Releases](../../releases) und lässt sich über jede frühere Fassung installieren.

Prüfe vor der Installation, dass es von diesem Projekt stammt. Der SHA-256-Fingerabdruck des
Signaturzertifikats lautet

```
A6:D2:6F:CF:0C:88:13:F8:FF:EB:FD:64:2B:3D:B8:08:8C:5A:93:57:50:B7:46:21:EB:8B:9C:8A:4B:5F:C8:3C
```

etwa mit `apksigner verify --print-certs bariero-*.apk` oder der App AppVerifier.

Google Play erlaubt keine Apps, die Werbung in anderen Apps sperren. Deshalb gibt es Bariero dort nicht.

Technische Einzelheiten, Bauen und Mitmachen stehen in der [englischen Beschreibung](README.md).

## Mit KI geschrieben

Code, Tests und Texte von Bariero stammen größtenteils von einer KI, Claude Code von Anthropic. Ein
Mensch hat entschieden, was gebaut wird und wie sich die App verhalten soll, und benutzt sie auf den
eigenen Geräten. Automatische Tests decken den Filterkern ab. Eine unabhängige Prüfung des Codes oder
der Sicherheit gab es nicht. Wer einen Fehler findet, kann ihn gern
[melden](https://github.com/HidiH/bariero/issues).
