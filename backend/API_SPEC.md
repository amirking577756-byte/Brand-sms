# Brand SMS Support — API (v1)

Base URL: `https://YOUR-SUPPORT-DOMAIN` (all paths below start with `/api`).
All requests/responses are JSON (`Content-Type: application/json`) except image upload (multipart).
Authenticated calls send header: `Authorization: Bearer <token>`.
Every response has `"ok": true|false`. On error: `{"ok":false,"error":"<code>","message":"<human text to show the user>"}`.
HTTP 401 → token invalid/expired → go to login screen. 429 → show message, retry later.

## Auth
| Call | Body | Response |
|---|---|---|
| `POST /api/auth/register` | `name, phone, password, panel_username (optional), device (optional)` | `{token, user:{id,name,phone,role}}` |
| `POST /api/auth/login` | `phone, password, device` | same as above |
| `POST /api/auth/logout` | `fcm_token (optional)` | `{ok:true}` |
| `GET  /api/me` | – | `{user}` |
| `POST /api/me/fcm` | `fcm_token` | `{ok:true}` (call after login and whenever FCM token refreshes) |
| `POST /api/me/password` | `old_password, new_password` | `{ok:true}` |

Phone: user types `0300 1234567`; server keeps digits only. Use the same phone to login.
Error codes: `bad_name, bad_phone, bad_password, exists (409), bad_credentials (401), blocked (403), rate_limited (429)`.

## Chat (the user has exactly ONE conversation with support)
### `GET /api/messages`
* First load (no `after_id`): latest page → `?limit=50`
* Older page (scroll up): `?before_id=<oldest id on screen>&limit=50`
* Live update (poll): `?after_id=<highest message id you have>&status_ts=<server_ts from previous response minus 1>`

Response:
```json
{"ok":true,
 "messages":[{"id":12,"from":"agent","text":"Salam","image":null,"client_id":null,"time":1797576557,"status":"delivered"}],
 "status_updates":[{"id":11,"status":"read"}],   // ticks of YOUR sent messages that changed
 "typing":false,                                  // support agent is typing now
 "conv_status":"open",                            // open | closed
 "unread":1,"has_more":true,"server_ts":1797576560}
```
Messages are always oldest→newest. `from`: `user` (me) or `agent` (support). `time` = unix seconds (UTC).
`status` (for my messages only): `sent` ✓ → `delivered` ✓✓ grey → `read` ✓✓ blue.
`image`: `{"url":"/api/file/12","w":800,"h":600}` – load with the Bearer header (or `?token=<token>`).

### `POST /api/messages` – send
* Text: JSON `{"text":"hello","client_id":"<uuid>"}`
* Photo: multipart form fields `image` (jpg/png/webp/gif, ≤ 6 MB), optional `text` (caption), `client_id`
* Response `{message:{...}}`. **`client_id` makes retries safe**: sending the same client_id again returns the same message (no duplicates). Always generate a UUID per message.

### `POST /api/read` – body `{"up_to_id":<highest agent message id seen>}` → marks support messages as read (call when chat screen is open and messages are visible).
### `POST /api/typing` – call at most once every 3 s while the user is typing.
### `GET /api/file/{messageId}` – image bytes (needs auth).

## Polling rules
* Chat screen open + app foreground: `GET /api/messages?after_id=…` every **2 s**.
* Otherwise rely on FCM push (data field `type=message`). Opening a notification opens the chat screen.
* Slow down to 10 s after 1 minute of no new messages; back to 2 s when the user sends/receives.
* Never run two polls at once. On failure double the delay (max 30 s).

## Push (FCM)
Server sends a notification (`title: "Brand SMS Support"`, `body: message text or "📷 Photo"`) with Android channel id **`support_messages`** (the app must create this channel, importance HIGH) and data `{type:"message", conv_id, message_id}`.
