You are a senior Android engineer. Build a complete, production-quality **native Android app** (Kotlin, Jetpack Compose, Material 3) named **"Brand SMS Support"**. It is a **chat-only app** (look and behaviour like WhatsApp) where customers of a "Brand SMS" panel talk to the support team. Nothing else: no feeds, no calls, no groups, no status, no extra features.

Deliver the **full Android Studio project** (all Gradle files, manifest, every Kotlin file, resources, icons) so it builds with `./gradlew assembleRelease` without me editing anything except the `BASE_URL` constant listed in "Configuration". Do not leave TODOs, placeholders or pseudo-code. If the answer is too long for one reply, continue in the next replies until every file is delivered; list the files first.

## Configuration (the only things I will change)
In `app/build.gradle.kts` → `buildConfigField("String","BASE_URL","\"https://support.example.com\"")` (no trailing slash).
`applicationId = "com.brandsms.support"`, app label `Brand SMS Support`, minSdk 24, targetSdk 35, versionName 1.0.0.

## Tech stack
Kotlin, Jetpack Compose + Material 3, Navigation Compose, ViewModel + StateFlow, Retrofit + OkHttp + kotlinx.serialization (or Moshi), Room (local cache of messages so the chat opens instantly and works offline for reading), DataStore (token, user, settings), Coil (images, with the Bearer header via an OkHttp interceptor), WorkManager (retry queue for unsent messages), Firebase Cloud Messaging (push), Photo Picker + camera via `ActivityResultContracts`. Hilt is optional; plain manual DI is fine.

## Screens (only these)
1. **Splash** – logo + name, then go to Chat if a token exists, else Login.
2. **Login** – phone + password, "Login" button, link "Create account". Show server `message` text on errors. Show/hide password.
3. **Register** – full name, phone, password (min 6), optional field "Panel username (optional)". After success go straight to Chat.
4. **Chat** (the main and almost only screen) – exactly like WhatsApp:
   * Top bar: round support avatar (logo), title **Brand SMS Support**, subtitle "typing…" when `typing=true`, else "Support team". Overflow menu: Change password, Logout.
   * Message list (LazyColumn, reversed layout): my messages right in a violet bubble, support messages left in white/grey bubble, rounded corners with a small tail, time inside bubble (bottom-right), date separators ("Today", "Yesterday", date), grouped consecutive bubbles, selectable text, links clickable. Chat wallpaper = soft beige (light) / dark navy (dark).
   * Ticks on my messages: clock icon while sending (not yet saved), ✓ sent, ✓✓ grey delivered, ✓✓ blue read, red "!" + tap to retry when failed.
   * Image messages: thumbnail in bubble with caption, tap = full screen viewer with pinch-zoom and a download/save button.
   * Bottom composer: rounded text field (multi-line up to 5 lines), attach button (gallery / camera), send button (appears when there is text or an image). Image preview + caption screen before sending. **Compress images before upload**: longest side 1600 px, JPEG quality 80.
   * "Scroll to bottom" floating button with unread count when scrolled up. Pull older messages automatically when reaching the top (`before_id` paging).
   * If `conv_status == "closed"` show a small info banner "This chat was closed. Send a message to reopen it." (user can still send).
   * Empty state for a new user: friendly welcome text "Hello! 👋 How can we help you today?" (UI only, not a real message).
5. **Change password** dialog (old + new).

## Behaviour requirements
* **Optimistic sending**: when the user taps send, insert the message locally at once with a UUID `client_id` and status "sending"; upload in background; on success replace with the server message (match by `client_id`); on network failure keep it as "failed" and retry automatically with WorkManager (backoff) and manually on tap. Because `client_id` is idempotent on the server, retries never create duplicates.
* **Live updates**: while the chat screen is visible and app is in foreground poll `GET /api/messages?after_id=<maxId>&status_ts=<server_ts-1>` every 2 s (see API spec polling rules: slow to 10 s after 1 min idle, back to 2 s on activity, never overlap polls, exponential backoff on errors up to 30 s). Apply `messages`, `status_updates`, `typing`, `conv_status`. Stop polling when the app goes to background.
* **Read receipts**: when new support messages are on screen and the app is foregrounded call `POST /api/read {up_to_id}`.
* **Typing indicator**: call `POST /api/typing` at most every 3 s while the user types.
* **Push notifications (FCM)**: integrate Firebase Messaging; after login and on `onNewToken` call `POST /api/me/fcm`. Create notification channel `support_messages` (HIGH importance). Show the notification title/body from the push; tapping opens the Chat screen. Do not show a notification if the chat screen is currently open. Ask for POST_NOTIFICATIONS permission on Android 13+ at first Chat open. Include a placeholder `google-services.json` requirement in the README (I will add my own file); the project must still compile if the file is added later (apply the google-services plugin).
* **Offline**: show cached messages instantly from Room, then sync. Show a thin "Connecting…" bar when the server is unreachable.
* **Auth**: store token in DataStore (encrypted with EncryptedSharedPreferences/Tink if possible). On any HTTP 401 clear session and go to Login. On logout call `POST /api/auth/logout` and clear the Room DB.
* Dark mode follows system. Brand colour violet `#5B3DF5` (gradient to `#7C5CFF`), rounded modern look. Adaptive launcher icon: white chat-bubble with an "S" on a violet gradient background (vector drawable).
* RTL/Urdu-safe: use `TextDirection.Content` for message text so Urdu/Arabic text aligns correctly; support emoji.
* Security: HTTPS only (`usesCleartextTraffic=false`), no logging of tokens in release, ProGuard/R8 rules for Retrofit/serialization/Room, `android:allowBackup="false"`.
* Handle process death, rotation, slow network, and double taps without crashes. No ANRs: all I/O off the main thread.

## Backend API (already built and running — implement the client exactly)
Use the API specification below as the single source of truth (endpoints, fields, error format, polling rules):

<API_SPEC>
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
</API_SPEC>

## Also produce
1. A `README.md` inside the project: how to set BASE_URL, how to add `google-services.json` (Firebase Console → Project settings → Android app `com.brandsms.support`), how to generate a signed release APK/AAB in Android Studio (Build → Generate Signed Bundle/APK), and how to test.
2. A short list of every file created.

Quality bar: it must compile on the first try with the latest stable Android Studio and Gradle (use a version catalog with current stable library versions). Prefer correctness over cleverness; keep code organised in packages `data` (api, db, repo), `ui` (screens, components, theme), `push`, `work`.
