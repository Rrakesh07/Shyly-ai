# Shyly social login (6.0) — setup Rakesh must approve/do

Code is in the app: Google (Credential Manager), GitHub (device flow),
Facebook (OAuth browser + `shyly://auth/facebook` return), all exchanged
through Firebase Auth REST `accounts:signInWithIdp`. Nothing works until
each provider is enabled and its public client ID is added to the build
environment. No client IDs or secrets are committed.

## 1. Firebase Console (project shyly-ai)
Authentication > Sign-in method: enable **Google**, **GitHub**, **Facebook**.

## 2. Google
- Firebase: enable Google, add Android app `ai.shyly.assistant.v2` with the
  release SHA-1 (and debug SHA-1 for debug builds).
- Copy the **Web client ID** (not Android client ID).
- CI/build env: `SHYLY_GOOGLE_WEB_CLIENT_ID=<web client id>`

## 3. GitHub
- github.com > Settings > Developer settings > OAuth Apps > New OAuth App.
- Enable **Device Flow**. Callback URL can be the Firebase auth handler
  shown in Firebase when enabling GitHub.
- Paste Client ID + Client Secret into Firebase GitHub provider (secret
  stays in Firebase, never in the app).
- CI/build env: `SHYLY_GITHUB_CLIENT_ID=<client id>`

## 4. Facebook
- developers.facebook.com > create app > Facebook Login.
- Add Android platform: package `ai.shyly.assistant.v2`, key hashes
  (release + debug). Add `shyly://auth/facebook` as a valid OAuth redirect
  if the console accepts the custom scheme; otherwise Facebook login
  needs the Facebook Android SDK / App Link follow-up.
- Paste App ID + App Secret into Firebase Facebook provider.
- CI/build env: `SHYLY_FACEBOOK_APP_ID=<app id>`

## 5. Rebuild
Set the three env vars in GitHub Actions secrets / build environment and
rebuild. Until then each button shows an honest "not switched on yet"
message; email/password sign-in keeps working.
