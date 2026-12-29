# Server API

This repository does not include a server. The app calls these endpoints on the server address you enter in it. Any 2xx status means success; the app ignores the response body.

## `POST /api/devices/heartbeat`

JSON, about once a second while the phone has a local IPv4 address.

| Field | Meaning |
|---|---|
| `device_id`, `device_name` | Random ID created on first start, and the phone model |
| `ip`, `port`, `upload_url` | Where to push images |
| `esp32_connected` | Whether a board is attached |
| `sn` | The board's SN. Present only with a board attached; empty until USB access is allowed |
| `uuid` | The last run ID read. Absent before the first one |
| `screenshot_watcher`, `screenshot_status`, `photo_auth_status`, `last_result` | App state |
| `esp32_*` | USB IDs, names and the last attach or detach event |

Use `sn` to know which phone is connected to which board.

## `POST /api/screenshots`

`multipart/form-data`, sent for a screenshot taken after a new `setuuid`.

| Part | Meaning |
|---|---|
| `uuid` | The run ID |
| `filename` | `yyyyMMdd-HHmm-<uuid>.<ext>` |
| `file` | The image |

Each run ID is used for one screenshot. Send a new `setuuid` before every `screenshot`, and do not change it until the upload arrives. Screenshots without a new run ID are treated as manual and stay on the phone.

## `POST /api/events`

JSON, after a successful screenshot upload: `sn`, `event_type` (`upload_success`), `event_at` (milliseconds), `device_id`, `device_name`, `payload` (a JSON string with the image details) and `uuid`.

## Pushing an image to the phone

The app listens on port 9010 of the phone:

- `GET /health` returns `{"ok":true}`.
- `POST /upload` saves the request body, up to 20 MB, to `Pictures/AndroidControl`. Set `Content-Type` to the image type.

The app deletes images received this way after about an hour. This port has no password, so use it only on a network you control.
