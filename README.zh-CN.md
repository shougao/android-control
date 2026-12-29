# android-control

[English](README.md) | 简体中文 | [日本語](README.ja.md) | [한국어](README.ko.md) | [Deutsch](README.de.md) | [Português](README.pt-BR.md) | [Español](README.es.md)

[![CI](https://github.com/shougao/android-control/actions/workflows/ci.yml/badge.svg)](https://github.com/shougao/android-control/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

用 ESP32-S3 控制真实的 Android 手机：通过 USB 完成触摸、键盘输入和截图，由你的测试服务端下发脚本。

![架构图：测试服务端向 ESP32-S3 发送命令，ESP32-S3 通过 USB 控制 Android 手机，配套 App 通过 HTTP 上报](docs/assets/architecture.svg)

已在 Pixel 9 上用于生产环境。本项目用于自动化测试和回归测试，请只在你自己的或已获授权的手机上使用。

## 功能

- 手机把它识别为标准的 USB 触摸屏和键盘。控制手机不需要 root、ADB 或无障碍服务。
- 支持点击、长按、滑动、双指手势、文字输入、主屏幕、返回、最近任务和截图。
- 脚本是纯文本，每行一条命令，可通过 Wi-Fi、USB 串口或低功耗蓝牙发送。每条命令都有应答。
- 每块板子通过 USB 把自己的 SN 传给手机，服务端由此知道哪块板子控制哪台手机。
- 运行 ID 把每张截图和对应的测试关联起来。
- App 界面支持英文、中文、日文和韩文。

## 工作原理

### 调用流程

板子执行服务端的命令。手机上的 App 上报当前连接的是哪块板子，并上传截图。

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

### 生产使用流程

一块板子和一台手机组成一个测试单元，服务端对每个单元重复下面的循环。任务队列和结果校验由你的服务端实现，不在本仓库中。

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

## 环境要求

- 一块带 8 MB flash 和两个 USB 口（USB-UART 和原生 USB）的 ESP32-S3 开发板。编译配置针对 Freenove ESP32-S3 WROOM Lite。
- 支持 USB OTG 的手机。App 需要 Android 10 或更高版本。
- 两根 USB 数据线，其中一根支持 OTG。
- 编译需要 PlatformIO、JDK 17 和 Android SDK 36。

## 安装

**1. 烧录板子**

把 USB-UART 口接到电脑。以下命令适用于 macOS；在 Linux 上请用 `pipx install platformio` 安装 PlatformIO。

```bash
brew install platformio
git clone https://github.com/shougao/android-control.git
cd android-control
pio run -d firmware --target upload
```

**2. 安装 App**

打开手机的 USB 调试并连接电脑：

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**3. 把板子接到手机**

打开 App，允许访问照片和发送通知。填写服务端地址，点击**保存**。然后把板子的原生 USB 口接到手机，并允许 USB 访问。

## 使用

**检查板子并连接 Wi-Fi**

```console
$ pio device monitor -d firmware
ready 0.0.1
ping
ok ping
wifi_connect MyNetwork MyPassword
ok wifi_connect ssid=MyNetwork connecting=1
wifi connected ssid=MyNetwork ip=192.168.1.50 tcp=8765
```

记下这个地址，并在路由器里把它设为固定分配，避免变化。

**控制手机**

```text
config 1080 2424
tap 540 1200
type hello
```

在串口监视器中输入这些命令。`config` 设置屏幕的像素尺寸，默认是 Pixel 9 的尺寸。

**从服务端发送脚本**

```bash
nc 192.168.1.50 8765 < examples/smoke-test.txt
```

板子会逐行应答。收到最后一个 `ok` 后按 Ctrl+C。服务端必须能访问到板子，请让两者处于同一网络。全部命令见 [docs/protocol.md](docs/protocol.md)。

**向手机推送测试图片**

```bash
curl -H "Content-Type: image/png" --data-binary @sample.png http://PHONE_ADDRESS:9010/upload
```

图片会出现在相册中。手机地址显示在 App 里。

要接收心跳和截图，请在服务端实现 [docs/server-api.md](docs/server-api.md) 中的接口。

## 配置

| 选项 | 默认值 | 含义 |
|---|---|---|
| 测试服务端（在 App 中） | 空 | 接收心跳和截图的地址。留空时不发送任何数据 |
| `config <w> <h>` | `1080 2424` | 屏幕像素尺寸。板子重启后需要重新发送 |
| `wifi_connect <ssid> <password>` | 未设置 | 保存在板子上，重启后自动使用 |

## 它会改动什么

- App 在后台运行，随手机启动，并保持 CPU 唤醒。大约每秒发送一次心跳。
- 只上传设置新运行 ID 之后截取的截图。手动截图留在手机上。
- 推送到手机的图片保存在 `Pictures/AndroidControl`，约一小时后删除。截图不会被删除。
- Wi-Fi 密码以未加密的形式保存在板子上。
- 端口 8765（板子）和 9010（手机）没有密码，传输也不加密。请使用独立的测试网络，不要暴露到互联网。

## 故障排查

- **烧录时找不到板子：** 请使用 USB-UART 口和数据线。在 macOS 上可能需要安装 CH343 驱动。
- **`err ... usb_not_mounted`：** 手机没有识别到板子。请解锁手机，并确认使用的是原生 USB 口和 OTG 线。
- **点击位置不对：** 用 `config` 发送手机的实际屏幕尺寸。
- **心跳里的 SN 为空：** 打开 App，重新插入板子，并允许 USB 访问。
- **截图没有上传：** 每次 `screenshot` 之前都要发送新的 `setuuid`，并检查照片权限。
- **部分文字缺失：** `type` 只支持美式键盘布局的 ASCII 字符。

## 参与贡献

欢迎提交 issue 和 pull request。提交前请运行：

```bash
pio run -d firmware
cd android && ./gradlew assembleDebug lintDebug
```

## 支持本项目

如果 android-control 对你有帮助，可以请我喝杯咖啡。

[![Ko-fi](https://img.shields.io/badge/Ko--fi-FF5E5B?logo=kofi&logoColor=white)](https://ko-fi.com/yamada219)

## 许可证

[MIT](LICENSE)
