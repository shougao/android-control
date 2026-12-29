# Command protocol

One command per line, ending with `\n`, up to 255 characters. The board runs commands in order and answers each one with a single line that starts with `ok <command>` or `err <command> <reason>`. A new TCP or BLE connection first receives `ready <version>`.

## Transports

All three accept the same commands.

| Transport | How to connect | Use |
|---|---|---|
| UART | The board's USB-UART port, 115200 baud | Flashing, first setup |
| TCP | Port 8765 on the board's Wi-Fi address, one client at a time | Commands and scripts from a server |
| BLE | Nordic UART Service, device name `android-control`, after `ble_start` | Control without Wi-Fi |

TCP and BLE have no password and no encryption. Use them only on a network you control.

## Touch

Coordinates are screen pixels in the size set by `config`. The default is 1080 × 2424, the Pixel 9 screen.

| Command | Effect |
|---|---|
| `config <w> <h>` | Set the screen size. Lost on restart |
| `tap <x> <y> [id] [hold_ms]` | Tap. `id` defaults to 1, `hold_ms` to 60 (maximum 5000). Use a long hold for a long press |
| `swipe <x1> <y1> <x2> <y2> [ms]` | Swipe with one finger. `ms` defaults to 250 (maximum 5000) |
| `down <x> <y> [id]`, `move <x> <y> [id]`, `up <x> <y> [id]` | Build your own one-finger gesture |
| `mt_down <slot> <x> <y> [id]`, `mt_move <slot> <x> <y> [id]`, `mt_up <slot>` | Two-finger gestures. `slot` is 0 or 1; give each finger its own `id` |
| `mt_release` | Lift all fingers |

## Keys and text

| Command | Effect |
|---|---|
| `type <text>` | Type ASCII text on a US keyboard layout. Other characters are skipped and counted |
| `home`, `back`, `recents` | System navigation |
| `screenshot` | Hold Volume Down and Power for 350 ms |
| `kdown <modifier> <usage>...`, `kup` | Press up to six HID key usages, then release |
| `chord <bits>` | Consumer keys. Volume Down 0x01, Volume Up 0x02, Power 0x04, Play 0x08, Home 0x10, Back 0x20. Send `chord 0` to release |

## Identity

| Command | Effect |
|---|---|
| `sn` | Return the board's SN: its factory MAC address as 12 uppercase hex digits |
| `setuuid <text>` | Set the run ID the phone can read, up to 39 characters. Lost on restart |
| `getuuid` | Return the run ID |

The phone reads the SN from the USB serial number, and the run ID from HID feature report `0x20` on the third HID interface.

## Scripts and status

| Command | Effect |
|---|---|
| `delay <ms>` | Wait, up to 10000 ms |
| `ping` | Answer `ok ping` |
| `status` | USB state, SN and firmware version |

A script is a text file of commands. The board does not stop at an error, so a server that needs to stop should send one line at a time and check each reply.

## Wi-Fi and BLE

| Command | Effect |
|---|---|
| `wifi_connect <ssid> <password>` | Save the network and connect. The SSID cannot contain spaces. The password is stored unencrypted in the board's flash |
| `wifi_status` | Connection state, address and signal |
| `wifi_disconnect`, `wifi_forget` | Disconnect, or delete the saved network |
| `ble_start`, `ble_stop`, `ble_status` | Control BLE advertising |
