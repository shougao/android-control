# android-control

English | [简体中文](README.zh-CN.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Deutsch](README.de.md) | [Português](README.pt-BR.md) | [Español](README.es.md)

[![CI](https://github.com/shougao/android-control/actions/workflows/ci.yml/badge.svg)](https://github.com/shougao/android-control/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Control real Android phones with an ESP32-S3: touch, keyboard and screenshots over USB, scripted by your test server.

![Architecture: a test server sends commands to an ESP32-S3, which controls an Android phone over USB; the companion app reports back over HTTP](docs/assets/architecture.svg)

Used in production on Pixel 9. It is made for automated and regression testing of phones you own or are allowed to test.

## Features

- The phone sees a standard USB touchscreen and keyboard. Control needs no root, ADB or accessibility service.
- Tap, long press, swipe, two-finger gestures, text input, Home, Back, Recents and screenshots.
- Scripts are plain text, one command per line, sent over Wi-Fi, USB serial or Bluetooth LE. Every command is answered.
- Each board passes its SN to the phone over USB, so your server knows which board controls which phone.
- A run ID links each screenshot to the test that took it.
- The app is in English, Chinese, Japanese and Korean.

## How it works

### Call flow

The board does what the server tells it. The app on the phone reports which board is attached and uploads the screenshots.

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

### Production flow

One board and one phone form a test unit. The server repeats this loop for each unit. Job queues and result checks belong to your server and are not part of this repository.

```mermaid
flowchart TD
    subgraph Setup["Set up each phone once"]
        A[Flash the ESP32-S3] --> B[Connect the board to Wi-Fi]
        B --> C[Install the app and enter the server address]
        C --> D[Plug the board into the Pixel 9]
    end
    D --> E{Heartbeat shows the expected SN?}
    E -- No --> F[Check cable and USB access] --> E
    E -- Yes --> G[Server takes the next test job]
    G --> H[Optional: push a test image to the phone]
    H --> I[Send the script line by line]
    I --> J{Every reply ok?}
    J -- Yes --> K[setuuid, then screenshot]
    J -- No --> L[Record the failure]
    L --> K
    K --> M[App uploads the screenshot with the run ID]
    M --> N{Server check passes?}
    N -- Yes --> O[Mark passed]
    N -- No --> P[Mark failed]
    O --> Q[Return to the home screen]
    P --> Q
    Q --> E
```

## Requirements

- An ESP32-S3 board with 8 MB flash and two USB ports: USB-UART and native USB. The build is set up for the Freenove ESP32-S3 WROOM Lite.
- A phone with USB OTG. The app needs Android 10 or later.
- Two USB data cables, one of them suitable for OTG.
- To build: PlatformIO, JDK 17 and Android SDK 36.

## Install

**1. Flash the board**

Connect the USB-UART port to your computer. These commands are for macOS; on Linux, install PlatformIO with `pipx install platformio`.

```bash
brew install platformio
git clone https://github.com/shougao/android-control.git
cd android-control
pio run -d firmware --target upload
```

**2. Install the app**

Connect the phone to your computer with USB debugging on:

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**3. Connect the board to the phone**

Open the app and allow photos and notifications. Enter your server address and select **Save**. Then plug the board's native USB port into the phone and allow USB access.

## Usage

**Check the board and join Wi-Fi**

```console
$ pio device monitor -d firmware
ready 0.0.1
ping
ok ping
wifi_connect MyNetwork MyPassword
ok wifi_connect ssid=MyNetwork connecting=1
wifi connected ssid=MyNetwork ip=192.168.1.50 tcp=8765
```

Note the address. Reserve it in your router so that it does not change.

**Control the phone**

```text
config 1080 2424
tap 540 1200
type hello
```

Type these in the monitor. `config` sets the screen size in pixels; the default is the Pixel 9 size.

**Send a script from a server**

```bash
nc 192.168.1.50 8765 < examples/smoke-test.txt
```

The board answers each line. Press Ctrl+C after the last `ok`. The server must be able to reach the board, so keep both on the same network. All commands are in [docs/protocol.md](docs/protocol.md).

**Push a test image to the phone**

```bash
curl -H "Content-Type: image/png" --data-binary @sample.png http://PHONE_ADDRESS:9010/upload
```

The image appears in Photos. The app shows the phone's address.

To receive heartbeats and screenshots, implement the endpoints in [docs/server-api.md](docs/server-api.md).

## Configuration

| Option | Default | Meaning |
|---|---|---|
| Test server (in the app) | empty | Address for heartbeats and screenshots. Nothing is sent while it is empty |
| `config <w> <h>` | `1080 2424` | Screen size in pixels. Send it again after the board restarts |
| `wifi_connect <ssid> <password>` | not set | Saved on the board and used after a restart |

## What it changes

- The app runs in the background, starts with the phone and keeps the CPU awake. It sends a heartbeat about once a second.
- It uploads only screenshots taken after a new run ID. Manual screenshots stay on the phone.
- Images pushed to the phone are saved in `Pictures/AndroidControl` and deleted after about an hour. Screenshots are never deleted.
- The Wi-Fi password is stored unencrypted on the board.
- Ports 8765 (board) and 9010 (phone) have no password, and traffic is not encrypted. Use a separate test network and never expose them to the internet.

## Troubleshooting

- **The board is not found when flashing:** use the USB-UART port and a data cable. On macOS, the board may need the CH343 driver.
- **`err ... usb_not_mounted`:** the phone does not see the board. Unlock the phone and check that the native USB port and an OTG cable are used.
- **Taps land in the wrong place:** send `config` with the phone's real screen size.
- **The SN is empty in heartbeats:** open the app, plug the board in again and allow USB access.
- **A screenshot is not uploaded:** send a new `setuuid` before each `screenshot`, and check the photo permission.
- **Some text is missing:** `type` supports only ASCII on a US keyboard layout.

## Contributing

Issues and pull requests are welcome. Before opening one, run:

```bash
pio run -d firmware
cd android && ./gradlew assembleDebug lintDebug
```

## Support

If android-control is useful to you, you can buy me a coffee.

[![Ko-fi](https://img.shields.io/badge/Ko--fi-FF5E5B?logo=kofi&logoColor=white)](https://ko-fi.com/yamada219)

## License

[MIT](LICENSE)
