# Bariero

Sperrt Werbung und Tracker für das ganze Android-Gerät, direkt auf dem Gerät und ohne Root.
Bariero beantwortet die DNS-Anfragen aller Apps: Adressen auf einer Sperrliste führen ins Leere,
alles andere geht an den DNS-Server deiner Wahl.

Unabhängiger Ableger von [Blokada 5](https://github.com/blokadaorg/five-android) der Blocka AB.
Es besteht keine Verbindung zur Blocka AB.

## Was die App kann

- Anfragen live ansehen und jede Adresse mit einem Knopf sperren oder freigeben
- Zu jeder Adresse zeigen, welche Liste sie sperrt und welche App sie angefragt hat
- Rund 40 Sperrlisten direkt vom Anbieter mit einer gemessenen Grundauswahl, dazu beliebige eigene Listen aus dem Netz
- Pause für 5 Minuten bis 4 Stunden, ohne die Verbindung zu trennen
- Einzelne Apps ausnehmen oder nur ausgewählte Apps filtern
- 20 DNS-Anbieter, verschlüsselt (DNS over HTTPS), oder ein eigener Server
- Namen im Heimnetz wie `fritz.box` beantwortet weiter der Router
- Regeln, Listen und Einstellungen in eine Datei sichern und wiederherstellen
- Prüft, ob Android oder der Gerätehersteller den Filter im Hintergrund beenden könnte, und führt zur passenden Einstellung
- Überflüssige eigene Regeln finden und entfernen
- Kachel in den Schnelleinstellungen, Verknüpfungen, Steuerung durch Tasker und ähnliche Apps

Kein Konto, keine Werbung, keine Auswertung.

## Bauen

```sh
export JAVA_HOME=<JDK 17>
./gradlew :app:testDebugUnitTest            # Tests des Filterkerns
./gradlew :app:assembleRelease              # app/build/outputs/apk/release/
```

Ohne `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) entsteht ein
unsigniertes APK. Der Prüflauf gegen echte Listen: `LISTEN=/pfad/a.txt,/pfad/b.txt ./gradlew :app:testDebugUnitTest -i`

## Aufbau

| Ordner | Inhalt |
|---|---|
| `core/` | Filterregeln, Listenformate, DNS, Pakete, Statistik, Sicherung. Ohne Android, mit Tests |
| `data/` | Speichern, Listen laden und übersetzen, Katalog der Listen und DNS-Anbieter |
| `vpn/` | Tunnel, Weiterleitung, Benachrichtigung, Start nach Neustart, Kachel |
| `ui/` | Oberfläche in Jetpack Compose |

Der Tunnel nimmt nur DNS auf. Der übrige Verkehr läuft daran vorbei und geht über keinen fremden Server.

## Eigene Listen gehören nicht ins Repo

`tools/git-hooks` bricht jeden Commit und Push ab, der einen Eintrag aus deinen eigenen Listen, einen
Schlüssel, eine Sicherung oder ein APK enthält. Verglichen wird mit `gesperrt.txt` und `erlaubt.txt`
in einem Ordner außerhalb des Repos:

```sh
git config core.hooksPath tools/git-hooks
git config bariero.privat /pfad/zum/ordner
```

## Steuerung durch andere Apps

In den Einstellungen erlauben, dann einen Broadcast an das Paket `de.hidi.bariero` schicken:
`de.hidi.bariero.ON`, `.OFF`, `.RESUME` oder `.PAUSE` (Zusatz `minutes`, Ganzzahl, sonst 5).

## Lizenz

[Mozilla Public License 2.0](LICENSE). Teile stammen aus Blokada 5, Copyright © 2021 Blocka AB,
geschrieben von Karol Gusak und anderen. „Blokada“ ist eine Marke der Blocka AB. Die Sperrlisten
gehören ihren Autoren und unterliegen deren Lizenzen; die App lädt sie nur herunter.
