# SHYLY AI — native Android chat

SHYLY AI uses Firebase sign-in and an HTTPS gateway in release builds. Production setup requires a live gateway, an Android release signing key, and an independently stored encrypted backup.

Build from `shyly-ai/android` using JDK 17, Android SDK platform 35 and build-tools 34.0.0. The wrapper pins Gradle 8.9 and verifies its download. On a workstation:

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n ai.shyly.assistant.v2/ai.shyly.assistant.MainActivity
./gradlew :app:connectedDebugAndroidTest
```

On this Android/ARM64 build host use `export ANDROID_HOME="$HOME/.local/share/shyly-sdk"` and invoke `sh gradlew --max-workers=2 -Dorg.gradle.native=false -Pkotlin.compiler.execution.strategy=in-process -Pandroid.aapt2FromMavenOverride="$PREFIX/bin/aapt2"` followed by the same Gradle tasks. Local debug builds use AGP's generated per-user debug keystore; CI restores one stable debug keystore from GitHub Secrets (`SHYLY_DEBUG_KEYSTORE_BASE64`, `SHYLY_DEBUG_KEY_ALIAS`, `SHYLY_DEBUG_STORE_PASSWORD`, `SHYLY_DEBUG_KEY_PASSWORD`) and passes its path with `-PSHYLY_DEBUG_KEYSTORE_PATH=...`. Do not distribute a debug private key or use it for production. Reinstalling an APK signed by a different key fails unless the old app is uninstalled, which erases its app data.

Optional Gradle properties `SHYLY_VERSION_CODE` and `SHYLY_VERSION_NAME` override the default `versionCode = 12` and `versionName = 1.3.0`; bump `versionCode` for each distributed update. `SHYLY_DEBUG_CHAT_URL` (Gradle property or environment variable) overrides the debug gateway URL; it accepts an HTTPS `/v1/chat` URL or `http://127.0.0.1:<port>/v1/chat`.

## Production setup

### Signing

Create the first release key on your phone with JDK 17 `keytool` after choosing a separate backup location. Run these commands in an interactive terminal and choose a strong, unique password at the prompts.

```sh
umask 077
mkdir -p "$HOME/.local/share/shyly-signing"
keytool -genkeypair -keystore "$HOME/.local/share/shyly-signing/release.p12" \
  -storetype PKCS12 -alias shyly-release -keyalg RSA -keysize 3072 -validity 10000
```

Keep the original in that private directory. For a separate encrypted backup, add the password-protected PKCS#12 file as an attachment to an encrypted password-manager vault or encrypt a copy in a phone app that supports authenticated file encryption and save it to a separate drive or account. Keep the keystore password and alias in your password manager. Restore a copy to private storage and verify its public certificate fingerprint with `keytool -list -v -keystore /path/to/restored.p12 -alias shyly-release` before relying on the backup. Keep both copies out of Git and shared Downloads. App-private storage can be erased by uninstalling the terminal app or clearing its data.

Gradle reads `SHYLY_KEYSTORE_PATH`, `SHYLY_KEY_ALIAS`, `SHYLY_STORE_PASSWORD` and `SHYLY_KEY_PASSWORD` from the build environment. Supply them from protected secrets or enter passwords through non-echoing prompts in a trusted terminal. PKCS#12 uses the same password for both settings in this workflow. The release workflow restores the keystore from GitHub Secrets (`SHYLY_KEYSTORE_BASE64`, `SHYLY_KEY_ALIAS`, `SHYLY_STORE_PASSWORD`, `SHYLY_KEY_PASSWORD`) and builds on manual dispatch or `v*` tags; tags publish a GitHub Release. After signing, use `apksigner verify --print-certs` and compare the certificate fingerprint to the saved identity. The expected signed output is `android/app/build/outputs/apk/release/app-release.apk`.

### Firebase and Render

1. In Firebase Console, enable Authentication → Email/Password and create the first user in Authentication → Users. Register `ai.shyly.assistant.v2` as an Android app (applicationId changed from `ai.shyly.assistant` in 1.2.1 so the build installs alongside the older copy signed with a different key; the Kotlin namespace remains `ai.shyly.assistant`). If the Firebase API key has Android app restrictions, add `ai.shyly.assistant.v2` with the release signing certificate SHA-1, or sign-in requests will be rejected. Obtain the Firebase project ID and the public API key for this project's client configuration. The app signs in through Firebase's HTTPS Identity Toolkit API, keeps the ID token in memory, and prompts for sign-in again when the session expires. Ensure any API key restrictions permit Identity Toolkit requests from this REST client.
2. In Render, connect a repository containing this source and create a Node Web Service. Choose root directory `shyly-ai/gateway` if the repository starts at the current workspace, or `gateway` if the repository contains only SHYLY AI. An equivalent Blueprint is in `shyly-ai/render.yaml` with `rootDir` relative to the repository root, so adjust it if importing from the workspace root. Use `npm ci` for build, `npm start` for start, `/healthz` for health, and `HOST=0.0.0.0`. Render provides `PORT` and public HTTPS.
3. In Render, set `FIREBASE_PROJECT_ID`, `SHYLY_UPSTREAM_URL` (full HTTPS OpenAI-compatible Chat Completions endpoint), `SHYLY_UPSTREAM_MODEL` and `SHYLY_UPSTREAM_KEY`. Keep the provider key in Render. The gateway verifies Firebase ID tokens with Google's public keys and needs no service-account credential. It limits requests to 20 per user and 60 total per minute, with two concurrent requests per process. Run a single instance if relying on these process-local limits. A disabled Firebase account's existing ID token may remain valid through expiration.
4. Set the Android build variable `SHYLY_FIREBASE_CLIENT_KEY` to the Firebase public API key. The production gateway URL is the HTTPS constant `gateway` in `android/app/build.gradle.kts` (`https://shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat`); update both that constant and the matching check in `.github/workflows/release.yml` if the gateway host changes. Only these public client settings are embedded in the APK. Local debug builds default to `http://127.0.0.1:8765/v1/chat`; on a physical device run `adb reverse tcp:8765 tcp:8765` and start a configured local gateway to exercise chat. The CI debug workflow sets `SHYLY_DEBUG_CHAT_URL` to the production HTTPS gateway so its downloadable debug APK reaches the live backend directly.

Run local gateway tests with `npm ci` and `npm test` from `shyly-ai/gateway`. For a local gateway, keep environment secrets outside the repository and use `node --env-file=/absolute/private/file server.js`. Verify the deployed `/healthz`, then verify sign-in and a streamed reply against the live provider before distributing the APK.

On device, send a nonprivate prompt, watch text arrive, stop a second response, rotate/relaunch and inspect retained history. Stop the gateway and send again to exercise the offline path. Verify that a stopped response does not resume. Voice input asks for the microphone permission only when you tap the orb or microphone button; the app does not need camera or storage runtime grants. Check the Voice settings sheet to see which recognition languages and text-to-speech voices the device actually reports, and expect a visible gap notice when a selected language is not installed. Record actual device, OS, screenshots, launch timing and results before declaring the build ready.

`web_search` remains unavailable by design until a genuine server-side search provider is configured; it returns an explicit failure and never fabricates results.
