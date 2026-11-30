# SmartKey – Firebase, Vercel & Android Setup & Operations Guide

This guide explains how to configure Firebase, bootstrap an administrator, deploy the web Admin Dashboard & Server API to Vercel, build the Android APK, issue user credentials, and manage one-device bindings.

> **Important Architecture Note:** Vercel hosts the web Admin Dashboard and trusted server-side authentication APIs. The Android keyboard itself remains a native Android APK installed on users' phones. Clipboard history, copied phone numbers, and typed keystrokes stay strictly on the Android device and are never uploaded to Firebase or Vercel.

---

## 1. Firebase Project Setup

1. Go to the [Firebase Console](https://console.firebase.google.com/) and create (or select) a project.
2. **Enable Firebase Authentication (Admins Only)**:
   - Open **Build → Authentication → Sign-in method**.
   - Enable **Email/Password** (do **not** enable Email link / anonymous / public self-signup workflows in your UI; app users do **not** use Firebase client Auth).
3. **Create Firestore Database**:
   - Open **Build → Firestore Database → Create database**.
   - Choose **Production mode** (which starts locked down) and pick a region close to your users.
4. **Deploy Least-Privilege Firestore Rules & Indexes**:
   - All Firestore reads and writes happen **exclusively** through the Firebase Admin SDK inside Vercel server-side API routes.
   - Deploy `web/firebase/firestore.rules` (which denies all direct client `read` and `write` access) and `web/firebase/firestore.indexes.json`:
     ```bash
     cd web/firebase
     firebase login
     firebase use <your-firebase-project-id>
     firebase deploy --only firestore
     ```
     *(Alternatively, copy the contents of `web/firebase/firestore.rules` directly into **Firestore → Rules** in the Firebase Console and publish.)*
5. **Get Firebase Web App Config (for Admin Login UI)**:
   - In **Project Settings → General → Your apps**, register a **Web app** (`</>`) and copy:
     - `apiKey` → `NEXT_PUBLIC_FIREBASE_API_KEY`
     - `authDomain` → `NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN`
     - `projectId` → `NEXT_PUBLIC_FIREBASE_PROJECT_ID`
     - `appId` → `NEXT_PUBLIC_FIREBASE_APP_ID`
6. **Generate Firebase Admin SDK Service Account (Server-Side Only)**:
   - In **Project Settings → Service accounts → Generate new private key**, download the JSON file.
   - **Never** commit this JSON file to Git or embed it in the Android APK.
   - Extract `project_id`, `client_email`, and `private_key` for Vercel environment variables.

---

## 2. Bootstrap the First Admin Account

Admin privileges are assigned strictly via a trusted server-side script setting the Firebase custom claim `{ admin: true }`. Neither the public web app nor the Android app can create admins.

1. Create `web/.env.local` from `web/.env.example` and fill in `FIREBASE_PROJECT_ID`, `FIREBASE_CLIENT_EMAIL`, and `FIREBASE_PRIVATE_KEY` (or `FIREBASE_SERVICE_ACCOUNT_JSON`).
2. Run the bootstrap script:
   ```bash
   cd web
   npm install
   node scripts/bootstrap-admin.mjs --email admin@yourcompany.com --password "YourStrongAdminPassword#2026"
   ```
3. You should see:
   `Assigned custom claim { admin: true } to admin@yourcompany.com`.

---

## 3. Configure Environment Variables & Deploy to Vercel

1. Generate a strong `SESSION_JWT_SECRET` (at least 64 hex characters):
   ```bash
   node -e "console.log(require('crypto').randomBytes(48).toString('hex'))"
   ```
2. Push this repository to GitHub/GitLab/Bitbucket (verify `.env.local` and service account JSON files are gitignored!).
3. In [Vercel](https://vercel.com/), create a **New Project** importing the repo:
   - Set **Root Directory** to `web`.
   - Framework Preset: **Next.js** (auto-detected).
4. Add these **Environment Variables** in Vercel Project Settings:
   - `NEXT_PUBLIC_FIREBASE_API_KEY`
   - `NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN`
   - `NEXT_PUBLIC_FIREBASE_PROJECT_ID`
   - `NEXT_PUBLIC_FIREBASE_APP_ID`
   - `FIREBASE_PROJECT_ID`
   - `FIREBASE_CLIENT_EMAIL`
   - `FIREBASE_PRIVATE_KEY` *(keep quotes/newlines intact or paste the full private key)*
   - `SESSION_JWT_SECRET`
   - *(Optional)* `APP_ACCESS_TOKEN_TTL_SECONDS=900` (15 minutes)
   - *(Optional)* `APP_REFRESH_SESSION_TTL_DAYS=30`
5. Click **Deploy**.
6. Verify deployment:
   - Open `https://<your-vercel-domain>/api/health` → should return `{"ok":true,"service":"smartkey-auth-api",...}`.
   - Open `https://<your-vercel-domain>/admin` and sign in with your bootstrapped admin email & password.

---

## 4. Configure Server URL & Build Android APK

The Android app reads the Vercel API base URL at build time into `BuildConfig.API_BASE_URL` (no secrets are ever placed in the APK).

1. Open `local.properties` at the repository root and add your deployed Vercel URL:
   ```properties
   sdk.dir=C\:\\Users\\MEGA LAPTOP\\AppData\\Local\\Android\\Sdk
   SMARTKEY_API_BASE_URL=https://your-smartkey-admin.vercel.app
   ```
   *(Or pass `-PsmartkeyApiBaseUrl=https://your-smartkey-admin.vercel.app` directly to Gradle.)*
2. Build the APK:
   ```bash
   # Run unit tests first
   ./gradlew testDebugUnitTest

   # Build Debug APK
   ./gradlew assembleDebug

   # Build Release APK (minified & HTTPS-only)
   ./gradlew assembleRelease
   ```
   Output APKs:
   - `app/build/outputs/apk/debug/app-debug.apk`
   - `app/build/outputs/apk/release/app-release.apk`
   *(Note: For Play Store or production distribution, configure a release signing keystore in `app/build.gradle.kts` instead of the debug keystore.)*
3. Install / Share APK:
   - Via ADB: `adb install -r app/build/outputs/apk/release/app-release.apk`
   - Or share the `.apk` file directly to the user's Android phone and install it (allow "Install unknown apps" if sideloading).

---

## 5. Issuing User Credentials & Activating on Phone

1. Open `https://<your-vercel-domain>/admin` and sign in as Admin.
2. Click **Create User**, enter the user's Login ID / Email and Display Name, and choose **Generate secure random password** (or enter a manual password ≥ 8 characters).
3. Copy the **One-Time Password** shown in the modal and send it securely to the user.
   - **Important:** Passwords are hashed on the server with `scrypt` + per-user random salt and can **never** be viewed again later.
4. On the Android phone:
   - Open **SmartKey** and sign in with the admin-issued Login ID and password (internet required for initial sign-in and device binding).
   - Enable **SmartKey Smart Keyboard** in Android Settings and select it as the active keyboard.
   - After this one-time online activation, the keyboard and local 4-hour clipboard continue working **even when internet is turned off**.

---

## 6. Password Resets, Disabling, & Device Binding Resets

- **User Forgot Password**: Users cannot self-reset or change passwords in the app. In `/admin`, click **Reset Password** on the user row, issue a new password (one-time display), and share it with the user. All old sessions are automatically revoked.
- **Second Phone / Installation Blocked**: On first login, the account binds to the Android app installation's non-exportable EC P-256 key in **Android Keystore**. If someone tries to log in from another phone or a reinstalled copy, the server rejects login (`403 DEVICE_MISMATCH`) and instructs them to contact the administrator.
- **When Device Binding Reset Is Needed**:
  - Uninstalling and reinstalling the app, clearing app data, or replacing/factory-resetting the phone deletes the app's Android Keystore keypair and causes the new installation to generate a new key.
  - Device binding is a per-installation cryptographic key binding in Android Keystore (not an impossible-to-bypass physical hardware lock).
  - To move an account to a new installation/phone, click **Reset Device** in `/admin`. This releases the old binding, revokes all active sessions, and logs an audit event so the next sign-in binds the new installation.
- **Disabling an Account & Offline Limitation**:
  - Clicking **Disable** in `/admin` immediately marks the user `disabled` in Firestore and revokes all active server sessions.
  - If the user's phone is **online**, the app/IME locks as soon as it checks the server (on app resume, periodic background sync, or IME activation).
  - If the user's phone is **offline**, local keyboard features continue working until the device reconnects to the internet and verifies its session with the server, at which point it locks immediately.
