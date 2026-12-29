# android-control

[English](README.md) | [简体中文](README.zh-CN.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | Deutsch | [Português](README.pt-BR.md) | [Español](README.es.md)

[![CI](https://github.com/shougao/android-control/actions/workflows/ci.yml/badge.svg)](https://github.com/shougao/android-control/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Echte Android-Telefone mit einem ESP32-S3 steuern: Touch, Tastatur und Screenshots über USB, per Skript von Ihrem Testserver.

![Architektur: Ein Testserver sendet Befehle an einen ESP32-S3, der ein Android-Telefon über USB steuert; die Begleit-App meldet per HTTP zurück](docs/assets/architecture.svg)

Auf dem Pixel 9 im Produktiveinsatz. Das Projekt ist für automatisierte Tests und Regressionstests gedacht. Verwenden Sie es nur mit eigenen Telefonen oder mit Erlaubnis.

## Funktionen

- Das Telefon erkennt einen normalen USB-Touchscreen und eine Tastatur. Die Steuerung braucht weder Root noch ADB noch Bedienungshilfen.
- Tippen, langes Drücken, Wischen, Zwei-Finger-Gesten, Texteingabe, Startbildschirm, Zurück, letzte Apps und Screenshots.
- Skripte sind reiner Text mit einem Befehl pro Zeile, gesendet über WLAN, USB-Seriell oder Bluetooth LE. Jeder Befehl wird beantwortet.
- Jedes Board übergibt seine SN per USB an das Telefon. So weiß Ihr Server, welches Board welches Telefon steuert.
- Eine Lauf-ID ordnet jeden Screenshot dem zugehörigen Test zu.
- Die App gibt es auf Englisch, Chinesisch, Japanisch und Koreanisch.

## Kein besonderer Zugriff auf dem Telefon nötig

Die Steuerung per Touch und Tasten funktioniert, sobald das Board angeschlossen ist:

- **Keine Berechtigungen:** Auf dem Telefon muss nichts installiert oder erlaubt werden.
- **Keine Bedienungshilfen und kein Root:** Einstellungen und System des Telefons bleiben unverändert.
- **Nicht von Beschränkungen der Bildschirmaufnahme betroffen:** Die Steuerung nimmt den Bildschirm weder auf noch liest sie ihn aus.
- **In jeder App gleich:** Eingaben kommen als normale USB-Touch- und Tastensignale an und hängen daher nicht von Einschränkungen einzelner Apps ab, etwa bei Banking-Apps.

Zwei Dinge sind anders. Die Begleit-App ist nur für SN, Screenshot-Upload und Bildempfang nötig und fragt nach Zugriff auf USB, Fotos und Benachrichtigungen. Screenshots nutzen die Android-Funktion. Apps, die Screenshots sperren, wie viele Banking-Apps, sperren sie also weiterhin.

## Funktionsweise

### Aufrufablauf

Das Board führt die Befehle des Servers aus. Die App auf dem Telefon meldet das angeschlossene Board und lädt die Screenshots hoch.

```mermaid
sequenceDiagram
    participant S as Test server
    participant E as ESP32-S3
    participant P as Android phone
    participant A as Companion app
    A->>S: POST /api/devices/heartbeat (SN, phone address)
    S->>E: TCP: config 1080 2424
    E-->>S: ok config
    S->>E: tap / swipe / type
    E->>P: USB touch and key reports
    E-->>S: ok, or err with a reason
    S->>E: setuuid run-0001
    E-->>S: ok setuuid
    S->>E: screenshot
    E->>P: Volume Down + Power
    P->>A: New screenshot in Photos
    A->>E: USB: read run ID
    E-->>A: run-0001
    A->>S: POST /api/screenshots (run-0001, image)
    A->>S: POST /api/events (upload_success)
```

### Ablauf im Produktivbetrieb

Ein Board und ein Telefon bilden eine Testeinheit. Der Server wiederholt diesen Ablauf für jede Einheit. Auftragswarteschlange und Ergebnisprüfung übernimmt Ihr Server; sie sind nicht Teil dieses Repositorys.

![Ablauf im Produktivbetrieb](docs/assets/production-flow.svg)

## Voraussetzungen

- Ein ESP32-S3-Board mit 8 MB Flash und zwei USB-Anschlüssen: USB-UART und natives USB. Der Build ist für das Freenove ESP32-S3 WROOM Lite eingerichtet.
- Ein Telefon mit USB-OTG. Die App benötigt Android 10 oder neuer.
- Zwei USB-Datenkabel, eines davon OTG-fähig.
- Zum Bauen: PlatformIO, JDK 17 und Android SDK 36.

## Installation

**1. Board flashen**

Verbinden Sie den USB-UART-Anschluss mit Ihrem Computer. Die Befehle gelten für macOS; unter Linux installieren Sie PlatformIO mit `pipx install platformio`.

```bash
brew install platformio
git clone https://github.com/shougao/android-control.git
cd android-control
pio run -d firmware --target upload
```

**2. App installieren**

Verbinden Sie das Telefon mit aktiviertem USB-Debugging mit Ihrem Computer:

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**3. Board mit dem Telefon verbinden**

Öffnen Sie die App und erlauben Sie Fotos und Benachrichtigungen. Geben Sie die Serveradresse ein und tippen Sie auf **Save**. Schließen Sie dann den nativen USB-Anschluss des Boards an das Telefon an und erlauben Sie den USB-Zugriff.

## Verwendung

**Board prüfen und mit dem WLAN verbinden**

```console
$ pio device monitor -d firmware
ready 0.0.1
ping
ok ping
wifi_connect MyNetwork MyPassword
ok wifi_connect ssid=MyNetwork connecting=1
wifi connected ssid=MyNetwork ip=192.168.1.50 tcp=8765
```

Notieren Sie die Adresse. Reservieren Sie sie im Router, damit sie sich nicht ändert.

**Telefon steuern**

```text
config 1080 2424
tap 540 1200
type hello
```

Geben Sie dies im Monitor ein. `config` legt die Bildschirmgröße in Pixeln fest; voreingestellt ist die Größe des Pixel 9.

**Skript von einem Server senden**

```bash
nc 192.168.1.50 8765 < examples/smoke-test.txt
```

Das Board beantwortet jede Zeile. Drücken Sie nach dem letzten `ok` Strg+C. Der Server muss das Board erreichen können, beide gehören also in dasselbe Netzwerk. Alle Befehle stehen in [docs/protocol.md](docs/protocol.md).

**Testbild an das Telefon senden**

```bash
curl -H "Content-Type: image/png" --data-binary @sample.png http://PHONE_ADDRESS:9010/upload
```

Das Bild erscheint in der Fotos-App. Die App zeigt die Adresse des Telefons an.

Um Heartbeats und Screenshots zu empfangen, implementieren Sie die Endpunkte aus [docs/server-api.md](docs/server-api.md).

## Konfiguration

| Option | Standard | Bedeutung |
|---|---|---|
| Testserver (in der App) | leer | Adresse für Heartbeats und Screenshots. Ist sie leer, wird nichts gesendet |
| `config <w> <h>` | `1080 2424` | Bildschirmgröße in Pixeln. Nach einem Neustart des Boards erneut senden |
| `wifi_connect <ssid> <password>` | nicht gesetzt | Wird auf dem Board gespeichert und nach einem Neustart verwendet |

## Was geändert wird

- Die App läuft im Hintergrund, startet mit dem Telefon und hält die CPU wach. Etwa einmal pro Sekunde sendet sie einen Heartbeat.
- Sie lädt nur Screenshots hoch, die nach einer neuen Lauf-ID entstehen. Manuelle Screenshots bleiben auf dem Telefon.
- An das Telefon gesendete Bilder werden in `Pictures/AndroidControl` gespeichert und nach etwa einer Stunde gelöscht. Screenshots werden nie gelöscht.
- Das WLAN-Passwort wird unverschlüsselt auf dem Board gespeichert.
- Die Ports 8765 (Board) und 9010 (Telefon) haben kein Passwort, und die Übertragung ist unverschlüsselt. Verwenden Sie ein separates Testnetzwerk und machen Sie die Ports nie aus dem Internet erreichbar.

## Fehlerbehebung

- **Das Board wird beim Flashen nicht gefunden:** Verwenden Sie den USB-UART-Anschluss und ein Datenkabel. Unter macOS ist eventuell der CH343-Treiber nötig.
- **`err ... usb_not_mounted`:** Das Telefon erkennt das Board nicht. Entsperren Sie das Telefon und prüfen Sie, ob der native USB-Anschluss und ein OTG-Kabel verwendet werden.
- **Tippen trifft die falsche Stelle:** Senden Sie mit `config` die tatsächliche Bildschirmgröße.
- **Die SN fehlt im Heartbeat:** Öffnen Sie die App, schließen Sie das Board erneut an und erlauben Sie den USB-Zugriff.
- **Ein Screenshot wird nicht hochgeladen:** Senden Sie vor jedem `screenshot` ein neues `setuuid` und prüfen Sie die Fotoberechtigung.
- **Teile des Textes fehlen:** `type` unterstützt nur ASCII mit US-Tastaturlayout.

## Mitwirken

Issues und Pull Requests sind willkommen. Führen Sie vorher Folgendes aus:

```bash
pio run -d firmware
cd android && ./gradlew assembleDebug lintDebug
```

## Unterstützung

Wenn Ihnen android-control hilft, können Sie mir einen Kaffee spendieren.

[![Ko-fi](https://img.shields.io/badge/Ko--fi-FF5E5B?logo=kofi&logoColor=white)](https://ko-fi.com/yamada219)

## Lizenz

[MIT](LICENSE)
