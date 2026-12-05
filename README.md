# SmartKey – Custom Smart Android Keyboard & Clipboard APK

SmartKey is a native Kotlin Android Input Method Service (IME) keyboard with a persistent, 6-hour paste-locked smart clipboard built with Room, WorkManager, Jetpack Compose (Material 3), and a responsive custom-rendered Canvas IME keyboard.

## Key Features

### 1. Custom Android Keyboard (IME)
- **Full Layouts**: English QWERTY letters (with optional dedicated top number row), Shift / Caps Lock (double-tap Shift), `?123` numbers & symbols, `=\<` extended symbols, long-press accent/digit popups, and a categorized Emoji picker.
- **Customization**:
  - 6 curated color themes (`Obsidian Dark`, `Nordic Light`, `Midnight AMOLED`, `Sunset Coral`, `Oceanic Teal`, `Lavender Mist`) + `Custom Colors` palette.
  - 4 button shapes (`Rounded`, `Pill`, `Soft Square`, `Minimal Sharp`).
  - 4 font styles (`Modern Sans`, `Bold Clean`, `Monospace`, `Editorial Serif`).
  - 4 key heights (`Compact`, `Standard`, `Large`, `Extra Large`).
  - Toggleable keypress popup preview and spacebar swipe cursor navigation.
- **Sound & Vibration**: Adjustable keypress audio volume and haptic vibration duration.
- **Direct Keyboard Clipboard Button**: Located on the top keyboard toolbar with a live saved-item counter badge.

### 2. Smart Clipboard History (1000 Capacity & 6-Hour Retention)
- **Capacity**: Stores at least **1000** copied text entries and phone numbers in Room SQLite (`SmartKeyDatabase`).
- **6-Hour Retention**: Every entry remains saved for at least **6 hours** (`21,600,000 ms`) and automatically expires only after its 6-hour window elapses (cleaned up by `ClipboardCleanupWorker` and live queries).
- **Persistence**: Survives closing the keyboard, switching apps, and restarting the app/device.
- **Newest First**: Displays the most recently copied items at the top.

### 3. Paste & Swipe Lock Feature
- **Paste Never Deletes**: Tapping **Paste** on a phone number or text entry commits it to the active input field (`InputConnection.commitText`) and leaves the entry saved in history.
- **Multi-Paste Ready**: Paste the same phone number repeatedly across apps without losing it.
- **Swipe-Left-to-Delete**: Swipe left on any entry (both inside the keyboard's clipboard panel and in the main Clipboard History screen) or tap the Delete button to remove it manually.

### 4. Clipboard Management
- Search by text or normalized phone digits (e.g., `5551234` matches `+1 (555) 123-4567`).
- Filter tabs: **All**, **Phone Numbers**, **Pinned**.
- Pin/Favorite important numbers so they remain protected.
- **Copy** and **Paste** buttons on every entry.
- Live remaining retention time indicator (`5h 58m left`, `Pinned • Saved`).

### 5. Android 13, 14 & 15 Clipboard Privacy Compliance
- **No False Background Claims**: Starting with Android 10 and enforced strictly on Android 13–15, the OS blocks background apps from reading the system clipboard when they do not have window focus or active IME privilege. SmartKey captures clipboard changes reliably when it is your **active keyboard (IME)** or when the **SmartKey app window gains focus**, and clearly reports capture status in the UI.
- **Sensitive Clip Protection (Android 13+)**: Honors `ClipDescription.EXTRA_IS_SENSITIVE` so password-manager copies are ignored by default (configurable in Settings).
- **Local-Only Clipboard Privacy**: Network access (`INTERNET`, `ACCESS_NETWORK_STATE`) is used exclusively for admin-managed login, session verification, and Android Keystore one-device binding against your Vercel backend. Clipboard contents, copied phone numbers, and typed keystrokes are stored locally in Room SQLite and are never transmitted to any server.

### 6. Admin-Managed Accounts, One-Device Binding & Web Dashboard
- **Admin-Only Provisioning**: Public signup, self password changes, and self password resets are disabled. Admins create users, reset passwords (one-time reveal, `scrypt` hashed in Firestore via Firebase Admin SDK), enable/disable/delete accounts, and inspect management/auth audit logs via the Next.js Admin Dashboard in `web/`.
- **Per-Installation Device Binding**: First sign-in binds the account to a non-exportable EC P-256 key in `AndroidKeyStore`. Subsequent logins on the same installation succeed; logins from other phones/installations are rejected (`403 DEVICE_MISMATCH`) until an admin clicks **Reset Device** in the dashboard.
- **Offline Support**: After one-time online login and device binding, the keyboard and local clipboard continue working offline. Admin disable/reset actions take effect as soon as the device reconnects online.
- See [SETUP_AND_DEPLOY_GUIDE.md](SETUP_AND_DEPLOY_GUIDE.md) for complete Firebase, Admin Bootstrap, Vercel deployment, and APK build instructions.

## Project Structure
- `app/src/main/java/com/smartkey/keyboard/auth/` — `AndroidKeystoreDeviceKeyProvider`, `KeystoreBackedAuthSessionStore`, `AuthApiClient`, `AuthRepository`, `SessionSyncWorker`
- `app/src/main/java/com/smartkey/keyboard/ime/` — `SmartKeyImeService` (with auth lock gate), `DynamicKeyboardView`, `KeyboardLayoutDefinitions`, `ImeClipboardAdapter`, `EmojiAdapter`
- `app/src/main/java/com/smartkey/keyboard/data/` — Room entities/DAO/DB, `ClipboardRepository`, `KeyboardPreferences`
- `app/src/main/java/com/smartkey/keyboard/clipboard/` — `ClipboardMonitor`, `ClipboardCleanupWorker`, `PhoneNumberDetector`
- `app/src/main/java/com/smartkey/keyboard/ui/` — Compose Material 3 app (`LoginScreen`, `HomeSetupScreen`, `ClipboardHistoryScreen`, `CustomizeKeyboardScreen`, `SettingsPrivacyScreen`)
- `app/src/test/java/com/smartkey/keyboard/` — Unit & Robolectric Room database + auth/device-binding tests
- `web/` — Next.js App Router Admin Dashboard + Vercel server-side API routes + Firebase Admin SDK + Firestore rules (`web/firebase/firestore.rules`) + Admin bootstrap script (`web/scripts/bootstrap-admin.mjs`) + Vitest suite

## Building & Testing

```bash
# Run unit & Room database tests (1000-entry capacity, 6-hour expiry, paste-lock, search, layouts)
./gradlew testDebugUnitTest

# Build installable Debug APK
./gradlew assembleDebug

# Build minified Release APK
./gradlew assembleRelease
```

The generated APKs are located at:
- Debug: `app/build/outputs/apk/debug/app-debug.apk`
- Release: `app/build/outputs/apk/release/app-release.apk`

## Installation Instructions (Android Device)
1. Transfer `app-debug.apk` (or `app-release.apk`) to your Android phone or install via ADB:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
2. Open the **SmartKey** app.
3. Tap **Enable SmartKey Keyboard** and toggle **SmartKey Smart Keyboard** ON in Android's *On-screen keyboard* settings.
4. Return to SmartKey, tap **Select SmartKey as Default**, and choose **SmartKey Smart Keyboard**.
5. Tap any text field, press the **Clipboard** icon on the keyboard toolbar, and start typing and pasting!
