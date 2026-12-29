# android-control

[English](README.md) | [简体中文](README.zh-CN.md) | 日本語 | [한국어](README.ko.md) | [Deutsch](README.de.md) | [Português](README.pt-BR.md) | [Español](README.es.md)

[![CI](https://github.com/shougao/android-control/actions/workflows/ci.yml/badge.svg)](https://github.com/shougao/android-control/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

ESP32-S3 で実機の Android スマートフォンを操作します。タッチ、キー入力、スクリーンショットを USB 経由で行い、テストサーバーからスクリプトを送れます。

![構成図：テストサーバーが ESP32-S3 にコマンドを送り、ESP32-S3 が USB で Android スマートフォンを操作し、付属アプリが HTTP で報告します](docs/assets/architecture.svg)

Pixel 9 の本番環境で使用しています。自動テストと回帰テストのためのツールです。自分の端末、または許可を得た端末でのみ使用してください。

## 機能

- スマートフォンからは標準の USB タッチスクリーンとキーボードに見えます。操作に root、ADB、ユーザー補助サービスは不要です。
- タップ、長押し、スワイプ、2 本指のジェスチャー、文字入力、ホーム、戻る、最近使ったアプリ、スクリーンショットに対応しています。
- スクリプトは 1 行 1 コマンドのテキストです。Wi-Fi、USB シリアル、Bluetooth LE で送信でき、コマンドごとに応答が返ります。
- 各ボードは自分の SN を USB 経由でスマートフォンに渡します。どのボードがどの端末を操作しているかをサーバーで把握できます。
- 実行 ID により、スクリーンショットとテストを対応付けます。
- アプリは英語、中国語、日本語、韓国語に対応しています。

## 仕組み

### 呼び出しの流れ

ボードはサーバーの指示どおりに動作します。スマートフォンのアプリは、接続中のボードを報告し、スクリーンショットを送信します。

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

### 本番環境での流れ

ボード 1 枚とスマートフォン 1 台で 1 つのテストユニットになります。サーバーはユニットごとに次の処理を繰り返します。ジョブの管理と結果の判定はご自身のサーバーで行うもので、このリポジトリには含まれません。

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

## 必要なもの

- 8 MB のフラッシュと 2 つの USB ポート（USB-UART とネイティブ USB）を備えた ESP32-S3 ボード。ビルド設定は Freenove ESP32-S3 WROOM Lite 向けです。
- USB OTG に対応したスマートフォン。アプリには Android 10 以降が必要です。
- USB データケーブル 2 本。うち 1 本は OTG 対応のものが必要です。
- ビルドには PlatformIO、JDK 17、Android SDK 36 が必要です。

## インストール

**1. ボードに書き込む**

USB-UART ポートをパソコンに接続します。以下は macOS 用のコマンドです。Linux では `pipx install platformio` で PlatformIO をインストールしてください。

```bash
brew install platformio
git clone https://github.com/shougao/android-control.git
cd android-control
pio run -d firmware --target upload
```

**2. アプリをインストールする**

USB デバッグを有効にしたスマートフォンをパソコンに接続します。

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**3. ボードをスマートフォンに接続する**

アプリを開き、写真と通知を許可します。サーバーのアドレスを入力して**保存**を押します。次に、ボードのネイティブ USB ポートをスマートフォンに接続し、USB アクセスを許可します。

## 使い方

**ボードを確認して Wi-Fi に接続する**

```console
$ pio device monitor -d firmware
ready 0.0.1
ping
ok ping
wifi_connect MyNetwork MyPassword
ok wifi_connect ssid=MyNetwork connecting=1
wifi connected ssid=MyNetwork ip=192.168.1.50 tcp=8765
```

表示されたアドレスを控えてください。変わらないように、ルーターで固定割り当てにしておきます。

**スマートフォンを操作する**

```text
config 1080 2424
tap 540 1200
type hello
```

モニターで入力します。`config` は画面サイズをピクセル単位で設定します。既定値は Pixel 9 のサイズです。

**サーバーからスクリプトを送る**

```bash
nc 192.168.1.50 8765 < examples/smoke-test.txt
```

ボードは 1 行ごとに応答します。最後の `ok` を受け取ったら Ctrl+C を押してください。サーバーからボードに接続できる必要があるため、同じネットワークに置いてください。全コマンドは [docs/protocol.md](docs/protocol.md) にあります。

**テスト画像をスマートフォンに送る**

```bash
curl -H "Content-Type: image/png" --data-binary @sample.png http://PHONE_ADDRESS:9010/upload
```

画像は写真アプリに表示されます。スマートフォンのアドレスはアプリで確認できます。

ハートビートとスクリーンショットを受け取るには、[docs/server-api.md](docs/server-api.md) のエンドポイントをサーバーに実装してください。

## 設定

| 項目 | 既定値 | 意味 |
|---|---|---|
| テストサーバー（アプリ内） | 空 | ハートビートとスクリーンショットの送信先です。空の場合は何も送信しません |
| `config <w> <h>` | `1080 2424` | 画面サイズ（ピクセル）です。ボードの再起動後は送り直してください |
| `wifi_connect <ssid> <password>` | 未設定 | ボードに保存され、再起動後も使われます |

## 変更される内容

- アプリはバックグラウンドで動作し、端末の起動時に自動で起動して CPU をスリープさせません。約 1 秒ごとにハートビートを送信します。
- 新しい実行 ID を設定した後のスクリーンショットだけを送信します。手動で撮ったものは端末に残ります。
- スマートフォンに送った画像は `Pictures/AndroidControl` に保存され、約 1 時間後に削除されます。スクリーンショットは削除しません。
- Wi-Fi のパスワードは暗号化されずにボードに保存されます。
- ポート 8765（ボード）と 9010（スマートフォン）にはパスワードがなく、通信も暗号化されません。専用のテスト用ネットワークで使い、インターネットには公開しないでください。

## トラブルシューティング

- **書き込み時にボードが見つからない：** USB-UART ポートとデータケーブルを使ってください。macOS では CH343 ドライバーが必要な場合があります。
- **`err ... usb_not_mounted`：** スマートフォンがボードを認識していません。ロックを解除し、ネイティブ USB ポートと OTG ケーブルを使っているか確認してください。
- **タップの位置がずれる：** `config` で実際の画面サイズを送ってください。
- **ハートビートの SN が空になる：** アプリを開いてボードを接続し直し、USB アクセスを許可してください。
- **スクリーンショットが送信されない：** `screenshot` の前に毎回新しい `setuuid` を送り、写真の権限も確認してください。
- **文字の一部が入力されない：** `type` は US キーボード配列の ASCII 文字だけに対応しています。

## コントリビュート

Issue と Pull Request を歓迎します。送る前に次を実行してください。

```bash
pio run -d firmware
cd android && ./gradlew assembleDebug lintDebug
```

## サポート

android-control が役に立ったら、コーヒーをおごっていただけるとうれしいです。

[![Ko-fi](https://img.shields.io/badge/Ko--fi-FF5E5B?logo=kofi&logoColor=white)](https://ko-fi.com/yamada219)

## ライセンス

[MIT](LICENSE)
