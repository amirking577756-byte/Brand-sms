# Brand SMS Support (Android)

Native Kotlin + Jetpack Compose + Material 3 customer support chat client for **Brand SMS**.

## 1. Configure `BASE_URL`

Open `app/build.gradle.kts` and update the `BASE_URL` `buildConfigField` inside `android.defaultConfig` (no trailing slash):

```kotlin
buildConfigField("String", "BASE_URL", "\"https://your-support-domain.com\"")
```

Cleartext HTTP is disabled (`android:usesCleartextTraffic="false"`), so `BASE_URL` must use `https://`.

## 2. Add `google-services.json` (Firebase Cloud Messaging)

The Google Services Gradle plugin is already applied in `app/build.gradle.kts` (`missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN` allows the project to compile before the file is added, while push notifications require the file at runtime).

To enable FCM push notifications:
1. Open the [Firebase Console](https://console.firebase.google.com/) and select or create your project.
2. Go to **Project settings** -> **Your apps** -> **Add app** -> **Android**.
3. Enter Android package name: `com.brandsms.support`.
4. Download `google-services.json` and place it at:
   ```
   app/google-services.json
   ```
5. Ensure your backend uses the same Firebase project's service account to send pushes to channel ID `support_messages` (HIGH importance).

## 3. Build a Signed Release APK or AAB

### In Android Studio
1. Open **Build** -> **Generate Signed Bundle / APK...**.
2. Choose **Android App Bundle** (`.aab` for Google Play) or **APK** (`.apk` for direct installation).
3. Select or create your upload keystore (`.jks`), enter your passwords and key alias, and select the **release** build variant.
4. Click **Create**.

### Via Command Line
Set your signing environment variables and run Gradle:

```bash
export KEYSTORE_PATH=/path/to/your-upload-key.jks
export STORE_PASSWORD=your_store_password
export KEY_PASSWORD=your_key_password
./gradlew assembleRelease
```

The output APK is written to `app/build/outputs/apk/release/`.

## 4. Testing

Run local JVM unit and Robolectric tests:

```bash
./gradlew :app:testDebugUnitTest
```

### Manual Verification Checklist
- **Auth**: Register a new account (or login with digits-only phone), verify token persists across app restarts, verify HTTP 401 returns to Login.
- **Chat**: Send text and photo messages (images are compressed to max 1600px, JPEG quality 80), verify optimistic clock -> single tick -> double grey -> double blue status transitions.
- **Offline Retry**: Enable Airplane Mode, send a message (shows failed `!`), restore connectivity, and verify WorkManager (or tapping the failed bubble) delivers it without duplicates (`client_id` idempotency).
- **Push Notifications**: Background the app, send an agent reply from the backend, confirm the `support_messages` notification opens the Chat screen when tapped, and confirm no notification is shown while Chat is already open in the foreground.
