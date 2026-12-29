# android-control

[English](README.md) | [简体中文](README.zh-CN.md) | [日本語](README.ja.md) | 한국어 | [Deutsch](README.de.md) | [Português](README.pt-BR.md) | [Español](README.es.md)

[![CI](https://github.com/shougao/android-control/actions/workflows/ci.yml/badge.svg)](https://github.com/shougao/android-control/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

ESP32-S3로 실제 Android 휴대전화를 제어합니다. 터치, 키 입력, 스크린샷을 USB로 처리하고 테스트 서버에서 스크립트를 보낼 수 있습니다.

![구성도: 테스트 서버가 ESP32-S3에 명령을 보내고, ESP32-S3가 USB로 Android 휴대전화를 제어하며, 함께 제공되는 앱이 HTTP로 보고합니다](docs/assets/architecture.svg)

Pixel 9에서 실제 운영 환경에 사용하고 있습니다. 자동화 테스트와 회귀 테스트를 위한 도구이며, 본인 소유이거나 허가받은 휴대전화에서만 사용해야 합니다.

## 기능

- 휴대전화는 표준 USB 터치스크린과 키보드로 인식합니다. 제어에 루팅, ADB, 접근성 서비스가 필요하지 않습니다.
- 탭, 길게 누르기, 스와이프, 두 손가락 제스처, 텍스트 입력, 홈, 뒤로, 최근 앱, 스크린샷을 지원합니다.
- 스크립트는 한 줄에 명령 하나씩 적는 텍스트입니다. Wi-Fi, USB 시리얼, Bluetooth LE로 보낼 수 있고 모든 명령에 응답합니다.
- 각 보드는 자신의 SN을 USB로 휴대전화에 전달하므로, 어느 보드가 어느 휴대전화를 제어하는지 서버에서 알 수 있습니다.
- 실행 ID로 스크린샷과 해당 테스트를 연결합니다.
- 앱은 영어, 중국어, 일본어, 한국어를 지원합니다.

## 작동 방식

### 호출 흐름

보드는 서버가 보낸 명령을 실행합니다. 휴대전화의 앱은 연결된 보드를 보고하고 스크린샷을 업로드합니다.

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

### 운영 환경 흐름

보드 하나와 휴대전화 하나가 테스트 단위 하나를 이룹니다. 서버는 단위마다 다음 과정을 반복합니다. 작업 대기열과 결과 확인은 사용자의 서버가 맡으며 이 저장소에는 포함되지 않습니다.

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

## 요구 사항

- 8 MB 플래시와 USB 포트 두 개(USB-UART, 네이티브 USB)가 있는 ESP32-S3 보드. 빌드 설정은 Freenove ESP32-S3 WROOM Lite 기준입니다.
- USB OTG를 지원하는 휴대전화. 앱에는 Android 10 이상이 필요합니다.
- USB 데이터 케이블 두 개. 그중 하나는 OTG를 지원해야 합니다.
- 빌드에는 PlatformIO, JDK 17, Android SDK 36이 필요합니다.

## 설치

**1. 보드에 펌웨어 쓰기**

USB-UART 포트를 컴퓨터에 연결합니다. 아래 명령은 macOS용입니다. Linux에서는 `pipx install platformio`로 PlatformIO를 설치합니다.

```bash
brew install platformio
git clone https://github.com/shougao/android-control.git
cd android-control
pio run -d firmware --target upload
```

**2. 앱 설치**

USB 디버깅을 켠 휴대전화를 컴퓨터에 연결합니다.

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**3. 보드를 휴대전화에 연결**

앱을 열고 사진과 알림을 허용합니다. 서버 주소를 입력하고 **저장**을 누릅니다. 그런 다음 보드의 네이티브 USB 포트를 휴대전화에 연결하고 USB 접근을 허용합니다.

## 사용법

**보드 확인 및 Wi-Fi 연결**

```console
$ pio device monitor -d firmware
ready 0.0.1
ping
ok ping
wifi_connect MyNetwork MyPassword
ok wifi_connect ssid=MyNetwork connecting=1
wifi connected ssid=MyNetwork ip=192.168.1.50 tcp=8765
```

표시된 주소를 적어 둡니다. 주소가 바뀌지 않도록 공유기에서 고정 할당합니다.

**휴대전화 제어**

```text
config 1080 2424
tap 540 1200
type hello
```

모니터에 입력합니다. `config`는 화면 크기를 픽셀 단위로 설정하며, 기본값은 Pixel 9의 크기입니다.

**서버에서 스크립트 보내기**

```bash
nc 192.168.1.50 8765 < examples/smoke-test.txt
```

보드는 줄마다 응답합니다. 마지막 `ok`를 받은 뒤 Ctrl+C를 누릅니다. 서버가 보드에 접속할 수 있어야 하므로 같은 네트워크에 두어야 합니다. 전체 명령은 [docs/protocol.md](docs/protocol.md)에 있습니다.

**휴대전화로 테스트 이미지 보내기**

```bash
curl -H "Content-Type: image/png" --data-binary @sample.png http://PHONE_ADDRESS:9010/upload
```

이미지는 사진 앱에 나타납니다. 휴대전화 주소는 앱에 표시됩니다.

하트비트와 스크린샷을 받으려면 [docs/server-api.md](docs/server-api.md)의 엔드포인트를 서버에 구현합니다.

## 설정

| 항목 | 기본값 | 의미 |
|---|---|---|
| 테스트 서버(앱 안) | 비어 있음 | 하트비트와 스크린샷을 받을 주소입니다. 비어 있으면 아무것도 보내지 않습니다 |
| `config <w> <h>` | `1080 2424` | 화면 크기(픽셀)입니다. 보드를 다시 시작하면 다시 보내야 합니다 |
| `wifi_connect <ssid> <password>` | 설정 안 됨 | 보드에 저장되며 다시 시작한 뒤에도 사용됩니다 |

## 변경되는 내용

- 앱은 백그라운드에서 실행되고 휴대전화가 켜질 때 함께 시작하며 CPU를 깨어 있게 합니다. 약 1초마다 하트비트를 보냅니다.
- 새 실행 ID를 설정한 뒤 찍은 스크린샷만 업로드합니다. 직접 찍은 스크린샷은 휴대전화에 남습니다.
- 휴대전화로 보낸 이미지는 `Pictures/AndroidControl`에 저장되고 약 1시간 뒤 삭제됩니다. 스크린샷은 삭제하지 않습니다.
- Wi-Fi 비밀번호는 암호화되지 않은 상태로 보드에 저장됩니다.
- 포트 8765(보드)와 9010(휴대전화)에는 비밀번호가 없고 통신도 암호화되지 않습니다. 별도의 테스트 네트워크를 사용하고 인터넷에 노출하지 않아야 합니다.

## 문제 해결

- **펌웨어를 쓸 때 보드를 찾을 수 없음:** USB-UART 포트와 데이터 케이블을 사용합니다. macOS에서는 CH343 드라이버가 필요할 수 있습니다.
- **`err ... usb_not_mounted`:** 휴대전화가 보드를 인식하지 못했습니다. 잠금을 해제하고 네이티브 USB 포트와 OTG 케이블을 사용했는지 확인합니다.
- **탭 위치가 어긋남:** `config`로 휴대전화의 실제 화면 크기를 보냅니다.
- **하트비트의 SN이 비어 있음:** 앱을 열고 보드를 다시 연결한 뒤 USB 접근을 허용합니다.
- **스크린샷이 업로드되지 않음:** `screenshot` 전에 매번 새 `setuuid`를 보내고 사진 권한을 확인합니다.
- **텍스트 일부가 빠짐:** `type`은 미국식 키보드 배열의 ASCII 문자만 지원합니다.

## 기여하기

이슈와 풀 리퀘스트를 환영합니다. 보내기 전에 다음을 실행합니다.

```bash
pio run -d firmware
cd android && ./gradlew assembleDebug lintDebug
```

## 후원

android-control이 도움이 되었다면 커피 한 잔을 후원할 수 있습니다.

[![Ko-fi](https://img.shields.io/badge/Ko--fi-FF5E5B?logo=kofi&logoColor=white)](https://ko-fi.com/yamada219)

## 라이선스

[MIT](LICENSE)
