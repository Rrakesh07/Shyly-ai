# SHYLY AI — Feature Audit and Stage Status

- **Date:** 2026-12-18
- **Repository:** `Rrakesh07/Shyly-ai` (private)
- **Work branch:** `shyly-ai-completion` (never merged or pushed to `main`)
- **Untouched `main` baseline:** `b279f5c072c8d540b7f4c6feb4e7fb773e951ef5`
- **Original Stage 1 audited commit:** `343cb060494896790930f8e6518c4cdac70f836b`
- **Specification:** `docs/SHYLY_SPEC.md`
- **Code commit audited and verified by CI:** `67714c2b63eed2c53cdec4f1a7beedc065264321` on `shyly-ai-completion`; the docs-only audit-evidence commit follows it (see `git log`).

## Status definitions

| Status | Meaning in this audit |
|---|---|
| **COMPLETE** | The stated scope is implemented and verified by objective evidence (passing test output, APK/manifest inspection, or artifact verification). |
| **PARTIAL** | Real implementation exists and some automated/contract proof exists, but a required part (usually real-device, live-service, or end-to-end behavior) is incomplete or unverified. |
| **BROKEN** | A confirmed defect, failed script/static mismatch, or user-reported failure. |
| **MISSING** | The required capability/provider is not present. |
| **UNVERIFIED** | Implementation appears present, but there is no direct proof for the requirement (for example, no device run or screenshot). |
| **NOT TESTED** | No test or observation has been performed for the requirement. |

No product behavior is marked **COMPLETE** merely because source code exists. In particular, every feature that needs a real phone (install/update, live sign-in, speech engines, system intents, visual UI, accessibility) remains **PARTIAL** or **UNVERIFIED** because no device or emulator is available in this environment.

## Evidence collected

| Check | Result |
|---|---|
| Local Android JVM tests (`:app:testDebugUnitTest`) | **PASS** — 32 JUnit XML files, **285 tests**, 0 failures, 0 errors, 0 skipped |
| Local instrumented-test compilation (`:app:compileDebugAndroidTestKotlin`) | **PASS** (compiles only; the 5 `androidTest` tests are still not executed) |
| Local Android lint (`:app:lintDebug`) | **PASS** — 0 errors, 19 warnings, 2 informational (listed below) |
| Local debug build (`:app:assembleDebug`) | **PASS** — `android/app/build/outputs/apk/debug/app-debug.apk` produced with `SHYLY_DEBUG_CHAT_URL` set to the production gateway |
| Gateway offline tests (`cd gateway && npm test`) | **PASS** — 15 tests, 15 pass, 0 failures, 0 skipped |
| Deployed gateway health (`https://shyly-ai-gateway-rakesh-2027.onrender.com/healthz`) | **PASS** — HTTP 200, body `{"status":"ok"}` (health endpoint only; no live sign-in/provider chat verified) |
| GitHub Actions debug workflow on current changes | **PASS** — two consecutive runs (`50209913575`, `50209925474`) on commit `67714c2` succeeded; both produced bit-identical debug APKs signed with the same stable certificate (see CI signing verification) |
| Real device / emulator verification | **NOT TESTED** — no attached device, no emulator system image, no `/dev/kvm`; bundled `adb` is x86 and fails on this arm64 host |
| Release build/signing workflow | **NOT TESTED** — not run by instruction (no releases or tags); local release build also lacks protected signing/Firebase secrets |

### Local debug APK inspection

| Item | Evidence |
|---|---|
| APK | `android/app/build/outputs/apk/debug/app-debug.apk` (built locally with `SHYLY_DEBUG_CHAT_URL=https://shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat`); SHA-256 `ac9243b5b11de83a7448c1ed474f9568ff4e519c91091bda33af83bc62fe4500` |
| Package / version / SDK | `ai.shyly.assistant`, `versionCode=1`, `versionName=1.0`, label `SHYLY AI`, minSdk 26, targetSdk 35 (verified with `aapt2 dump badging` wrapper and `apkanalyzer`) |
| Launcher resources | `res/mipmap-anydpi-v26/ic_launcher.xml` contains `background`, `foreground`, and `monochrome`; `shyly_logo_symbol` and `shyly_logo_monochrome` packaged |
| Network baseline | Merged manifest: `allowBackup=false`, `usesCleartextTraffic=false`; source permissions are `INTERNET`, `RECORD_AUDIO`, `SET_ALARM` (merged APK also carries AndroidX's signature-level `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`); no `CALL_PHONE`, storage, or `QUERY_ALL_PACKAGES`; debug cleartext allowlist is only `127.0.0.1` |
| Gateway URL | Local build with `SHYLY_DEBUG_CHAT_URL` set: dex contains `shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat` and does not contain `127.0.0.1:8765`. The CI debug workflow sets the same override and enforces the same dex check. Local default without the override still uses localhost. |
| Signing | Debug-signed, APK Signature Scheme v2 verifies. This local APK was signed by AGP's per-user debug key (`C=US, O=Android, CN=Android Debug`, SHA-1 `7f794c9877e457977ad309c3acef63d18e787614`, SHA-256 `310e48c9a998dca23ee698151126fa3bcf38a810491edd4d2e3330f1b0cf4d5d`), not the CI stable debug key. CI stable-key fingerprints are recorded under CI signing verification. |

## Stage history and changes made on this branch

### Stage 1 — audit only

Confirmed issues from the original audit:

1. CI debug APKs were signed with a fresh per-run debug key, producing different certificates on consecutive runs (run `50001820402`: SHA-1 `a75fc173867c0a056b251cd73619d38f6fdcc49b`; run `49999493109`: SHA-1 `5f13b3f3c2045e76e60aa86245c383e7a8f6a155`). This is consistent with the reported `"App not installed as package conflicts with an existing package."` error.
2. `versionCode` was static at `1`, `versionName` at `1.0`.
3. The adaptive icon with monochrome layer was packaged, but the on-device visual result was unverified.
4. The debug APK targeted `http://127.0.0.1:8765/v1/chat`, not the production gateway.
5. The release workflow checked for the stale gateway URL `shyly-ai-1.onrender.com/v1/chat` while the app used `shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat`.
6. `web_search` was intentionally unavailable (`UnavailableWebSearchClient` explicitly fails; no results are fabricated).
7. Most product behavior was implemented but not device-verified; the 5 instrumented tests were not run.

### Stage 2 — install/signing, architecture, security

- `android/app/build.gradle.kts`:
  - Optional stable debug signing: when `SHYLY_DEBUG_KEYSTORE_PATH` is supplied via Gradle property or environment variable, the build requires `SHYLY_DEBUG_KEY_ALIAS`, `SHYLY_DEBUG_STORE_PASSWORD`, and `SHYLY_DEBUG_KEY_PASSWORD`, verifies the keystore file exists, and applies the existing `debug` signing config. Without those settings, Gradle keeps AGP's normal debug signing so local builds/tests work without secrets. This corrects defects in the earlier Stage 2 commit (`0f47116`), which always overrode debug signing with an empty path and read the wrong password variable.
  - Release signing guard requires all four release signing variables or none, and release tasks require `SHYLY_FIREBASE_CLIENT_KEY`.
  - `SHYLY_VERSION_CODE` and `SHYLY_VERSION_NAME` Gradle properties allow explicit version overrides; defaults remain `1` / `1.0`.
  - `SHYLY_DEBUG_CHAT_URL` (Gradle property or env) sets the debug `CHAT_URL`; accepted values are HTTPS `/v1/chat` or `http://127.0.0.1:<port>/v1/chat`. Local default remains the localhost gateway.
  - Room androidTest assets include `schemas/` and the `androidx.room:room-testing` test dependency is declared so the migration test can compile.
- `.github/workflows/android-debug-build-test.yml`:
  - Restores a stable debug keystore from GitHub Secrets (`SHYLY_DEBUG_KEYSTORE_BASE64`, `SHYLY_DEBUG_KEY_ALIAS`, `SHYLY_DEBUG_STORE_PASSWORD`, `SHYLY_DEBUG_KEY_PASSWORD`), validates the alias with `keytool`, builds `:app:assembleDebug` with `-PSHYLY_DEBUG_KEYSTORE_PATH=...`, and verifies the APK signature with `apksigner`.
  - Sets `SHYLY_DEBUG_CHAT_URL` to the production HTTPS gateway for the CI debug build and verifies in the APK dex that the production gateway is embedded and `127.0.0.1:8765` is absent.
  - Uploads the debug APK and JVM unit-test reports as artifacts.
- `.github/workflows/release.yml`:
  - Gateway URL assertion updated to `shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat`.
  - Removed the unused `SHYLY_CHAT_URL` environment variable. Release signing/gateway/dex verification checks remain in place; the workflow was not executed (no releases or tags per instructions).
- `README.md`: documented stable CI debug signing, optional version overrides, `SHYLY_DEBUG_CHAT_URL`, release/Debug gateway behavior, microphone permission timing, voice-language gap notices, and `web_search` unavailability.
- `.gitignore`: ignores generated `.kotlin/` build directories.

### Stage 3 — chat and voice

- `ChatModel.kt`:
  - `loadAccount` clears stale sign-in errors and refreshes UI state only after account/message state is fully assigned.
  - `signOut` clears voice state, audio level, voice error, response text, tool activity, pending confirmations, and partial transcript so previous-account UI cannot leak after sign-out.
  - `requestReply` immediately clears the previous repeatable reply text and refreshes the UI when creating a streaming assistant message, so the old "Repeat" control disappears right away.
  - `createConversation` and `openConversation` clear `responseTextForUi` and refresh the UI so a repeat control cannot replay another conversation's reply.
- `VoiceAssistantController.kt`: `playResponse()` now restarts speech from the beginning for `IDLE`, `SPEAKING`, and `PAUSED` states (requires non-blank response text and ready TTS), instead of doing nothing while speaking and resuming instead of repeating while paused. Covered by `repeatWhileSpeakingOrPausedRestartsFromTheBeginning`.
- `SpeechLanguageMatcher.kt` (new): BCP-47-aware primary-language matching, deterministic voice selection, and support checks bridging compact UI tags (`hi`, `ne`) and device tags (`hi-IN`, `ne-NP`). Unit tests in `SpeechLanguageMatcherTest.kt` (5 tests).
- `AndroidTextToSpeechEngine.kt`: uses `SpeechLanguageMatcher.selectVoice`; resets `tts.language` to the default locale when the engine exposes no voice list; clears listener/chunks/audio focus and notifies the listener when `tts.speak` returns `ERROR`, on async `onError`, on audio-focus loss, and when resume cannot regain focus.
- `AndroidSpeechRecognitionEngine.kt`: `supportedLanguages` no longer claims the device-default language when the engine is unavailable, returns an error, or reports nothing; filters blank/duplicate tags.
- `AssistantScreen.kt`:
  - Voice settings sheet clears an incompatible selected voice when the language changes, shows device-reported recognition languages and installed TTS voice languages, and displays gap notices when the selected language or voice is not supported by the device. The UI reports engine capabilities; it does not claim Hindi/Nepali support that the device did not report.
  - Shows "Repeat" while speaking/paused and "Repeat last reply" when idle and response text exists.
- `AssistantMemory.kt`: `preferredLanguage()` returns `UNKNOWN` whenever memory is disabled, so a stored preference cannot leak into prompts after the user turns memory off. Covered by `disabledMemoryIgnoresStoredLanguagePreference`.
- `AssistantScreen.kt` navigation bar theme: `android:windowLightNavigationBar` moved to `res/values-v27/themes.xml` to clear the lint error on API 26.

### Stage 4 — orb, UI, and logo

- Verified the adaptive icon resources (`mipmap-anydpi-v26/ic_launcher.xml` with background/foreground/monochrome plus logo drawables) are packaged in the local debug APK.
- Reviewed orb state mapping, Compose theme, glass/backdrop, markdown, and layout code; no new visual code changes were needed beyond the voice sheet and theme lint fix above.
- On-device visuals, animations, light/dark appearance, accessibility behavior, and launcher icon rendering remain **UNVERIFIED** because no device is available.

### Stage 5 — memory and actions

- Memory add/view/edit/delete/delete-all flows and explicit opt-in persistence remain implemented with validation tests (`AssistantMemoryTest`).
- Hardened tool numeric argument validation against Long→Int narrowing overflow (a huge JSON integer could wrap into an in-range value):
  - `AlarmTool.kt`: validates `hour` as Long in `0..23` and `minute` as Long in `0..59` before converting to Int.
  - `WeatherTool.kt`: validates `forecastDays` as Long in `0..3` before converting to Int.
  - `WebSearchTool.kt`: clamps `limit` as Long to `1..5` before converting to Int.
  - Added regression tests: `oversizedHoursAndMinutesRejectedWithoutNarrowingOverflow`, `oversizedForecastDaysLongRejectedWithoutNarrowingOverflow`, `oversizedLimitLongIsClampedBeforeNarrowing`.
- `web_search` remains deliberately **MISSING** a real provider: `UnavailableWebSearchClient` returns an explicit failure and never fabricates results. No provider key is stored on the client.

### Stage 6 — tests

- JVM suite grew to 32 XML files / 285 tests (all passing), covering auth, transcript, policies, memory, language, orb mapping, tools, voice controller/deadline, speech-language matching, markdown, and manifest policy.
- Android instrumented test sources compile, including the Room migration test (5 tests across 3 files), but they are not executed in this environment or in the debug CI workflow.
- Gateway Node tests remain 15/15 passing offline.

## CI signing verification

Two consecutive manual `Android debug build and unit tests` runs were dispatched on `shyly-ai-completion` after commit `67714c2`. On 2026-12-18, the first two dispatch attempts (`50209660800`, `50209669493`) failed in the "Restore stable debug keystore from secret" step because the existing `SHYLY_DEBUG_STORE_PASSWORD` secret resolved to an empty value (the other debug secrets were present). The four debug-only keystore secrets were rotated together to a fresh, consistent keystore (`SHYLY_DEBUG_KEYSTORE_BASE64`, `SHYLY_DEBUG_KEY_ALIAS`, `SHYLY_DEBUG_STORE_PASSWORD`, `SHYLY_DEBUG_KEY_PASSWORD`; no keystore or password is committed). No successful CI run had used the previous debug keystore secret. The next two runs succeeded:

| Item | Run 1 | Run 2 |
|---|---|---|
| Run ID | `50209913575` | `50209925474` |
| URL | <https://github.com/Rrakesh07/Shyly-ai/actions/runs/50209913575> | <https://github.com/Rrakesh07/Shyly-ai/actions/runs/50209925474> |
| Commit | `67714c2b63eed2c53cdec4f1a7beedc065264321` | `67714c2b63eed2c53cdec4f1a7beedc065264321` |
| Result | success | success |
| Artifact APK SHA-256 | `7a20d69eaa2cec4006597f0dde7af802917d4f3fe627990682871811b44b2bf4` | `7a20d69eaa2cec4006597f0dde7af802917d4f3fe627990682871811b44b2bf4` |
| Certificate DN | `CN=SHYLY AI Debug, OU=Debug, O=SHYLY AI, C=US` | `CN=SHYLY AI Debug, OU=Debug, O=SHYLY AI, C=US` |
| Certificate SHA-1 | `8e0676b32942d5fad299a4296ca6dd12aa44232d` | `8e0676b32942d5fad299a4296ca6dd12aa44232d` |
| Certificate SHA-256 | `b7f638ecefd3442dca17a7b51ddea220b0cc17256cb8df0e0d568b494a85a39a` | `b7f638ecefd3442dca17a7b51ddea220b0cc17256cb8df0e0d568b494a85a39a` |

Both downloaded APKs were inspected locally: package `ai.shyly.assistant`, `versionCode=1`, `versionName=1.0`, label `SHYLY AI`, targetSdk 35 (minSdk 26), v2 signature verifies, `allowBackup=false`, `usesCleartextTraffic=false`, adaptive icon `ic_launcher.xml` contains `background`/`foreground`/`monochrome`, logo drawables and `res/mipmap-anydpi-v26/ic_launcher.xml` are packaged, dex contains the production gateway and not `127.0.0.1:8765`, and each downloaded unit-test-report artifact contains 32 XML files / 285 tests with 0 failures/errors/skipped. The CI workflow also ran `:app:testDebugUnitTest`, `apksigner verify`, and the dex gateway assertions.

**Stable debug certificate for Firebase registration (public fingerprints only):**

- DN: `CN=SHYLY AI Debug, OU=Debug, O=SHYLY AI, C=US`
- SHA-1: `8E:06:76:B3:29:42:D5:FA:D2:99:A4:29:6C:A6:DD:12:AA:44:23:2D`
- SHA-256: `B7:F6:38:EC:EF:D3:44:2D:CA:17:A7:B5:1D:DE:A2:20:B0:CC:17:25:6C:B8:DF:0E:0D:56:8B:49:4A:85:A3:9A`

This debug certificate is for debug/CI installs only and must not be used for production release signing.

## Feature audit

### Install, signing, and delivery

| ID | Requirement | Status | Evidence and proof | Gap / blocker |
|---|---|---|---|---|
| I1 | Install/update APK over an existing `ai.shyly.assistant` install | **PARTIAL** | Original user-reported conflict was consistent with the proven per-run debug certificate mismatch. Stable CI debug signing is implemented and the debug workflow verifies the signature. | No device is attached; actual update install over the phone's existing package is **UNVERIFIED**. The phone's currently installed certificate/version is unknown. Uninstalling would erase app data and requires explicit user approval first. |
| I2 | Stable debug signing identity across CI runs | **COMPLETE** (CI debug scope) | Two consecutive workflow runs (`50209913575`, `50209925474`) on commit `67714c2` produced bit-identical APKs (`7a20d69e…`) signed by the same v2 certificate (SHA-256 `b7f638ec…`); debug workflow restores a fixed keystore from secrets and `build.gradle.kts` uses it only when `SHYLY_DEBUG_KEYSTORE_PATH` is supplied. | Local developer builds still use AGP's per-user debug key by design; only CI debug APKs share the stable identity. On-device update over the existing phone install remains untested (I1). |
| I3 | `versionCode` / upgrade compatibility | **PARTIAL** | Defaults are `versionCode=1`, `versionName=1.0`; `SHYLY_VERSION_CODE` and `SHYLY_VERSION_NAME` Gradle properties now allow explicit overrides. | Default remains static at `1`; the phone's installed version is unknown; bump policy not automated. |
| I4 | Release signing/build workflow | **UNVERIFIED** | Release signing guard and release gateway assertion fixed; `.github/workflows/release.yml` builds signed release APK only on manual dispatch or `v*` tags (publish only on tags). GitHub release secrets are present. | No release build was run (releases/tags were out of scope for this task); release APK signing, dex check, credential scan, and runtime behavior are unverified. |
| I5 | Original adaptive launcher icon with monochrome layer | **COMPLETE** (packaged scope) | `res/mipmap-anydpi-v26/ic_launcher.xml` declares `background`, `foreground`, `monochrome`; manifest `icon` and `roundIcon` reference it; local debug APK contains the adaptive icon and both logo drawables. | On-device visual appearance is tracked separately in I6/U5. |
| I6 | On-device launcher displays new logo | **UNVERIFIED** | Icon resources are packaged in the APK. | No device install or screenshot possible. Old launcher icons may be from a previously installed package or launcher cache until a successful update is observed. |
| I7 | Debug APK can reach a real gateway for device testing | **PARTIAL** | `SHYLY_DEBUG_CHAT_URL` lets the debug build target the production HTTPS gateway; both CI debug APKs embed the production gateway in dex and contain no `127.0.0.1:8765`; production `/healthz` returned HTTP 200. | No app-to-gateway streaming conversation from a device or host was run; live Firebase token acceptance by the gateway is unverified. Local default debug builds still point at `127.0.0.1:8765` (requires `adb reverse` + local gateway). |
| I8 | CI debug APK + unit report artifacts | **COMPLETE** (debug scope) | Runs `50209913575` and `50209925474` succeeded; `shyly-ai-debug-apk` and `shyly-ai-debug-unit-test-reports` were downloaded from both; each APK SHA-256 `7a20d69eaa2cec4006597f0dde7af802917d4f3fe627990682871811b44b2bf4` verified, each report set has 32 XML / 285 passing tests. | No `mapping.txt` exists for non-minified debug builds; release artifact/mapping and release workflow artifacts are not built (I4). |

### Chat, authentication, and history

| ID | Requirement | Status | Evidence and proof | Gap / blocker |
|---|---|---|---|---|
| C1 | Firebase email/password sign-in and sign-up | **PARTIAL** | Real Identity Toolkit REST client in `FirebaseAuthApi.kt`; `FirebaseAuthApiTest` passes; UI validation and error messages present. CI embeds `FIREBASE_KEY` from a secret. | No live Firebase sign-in/sign-up or device UI test; account/session behavior unverified. |
| C2 | Session-expiry and auth/network error handling | **PARTIAL** | 401 classification and sign-out path in `ChatModel.kt`/`TurnExecutionPolicy.kt`; `TurnExecutionPolicyTest` passes; sign-out now clears all voice/tool/transcript UI state. | No live 401/session-expiry test. |
| C3 | Real multi-turn streaming chat through existing gateway | **PARTIAL** | Real OkHttp NDJSON client, bounded transcript (`TranscriptTest` passes), gateway streaming implementation; gateway `npm test` 15/15; production `/healthz` returns 200. | No live app-to-provider end-to-end conversation; CI debug signing/Firebase token acceptance by live gateway unverified; no device run. |
| C4 | Stop/cancel, retry, interrupted partial response, connection failures | **PARTIAL** | Partial text/status handling, stop/retry policies, action journal preventing retry after possible side effect; JVM suites pass. | No device stop/background/offline/relaunch verification; streaming placeholder now refreshes immediately but visual behavior unverified. |
| C5 | Room history persistence and v1→v2 migration | **PARTIAL** | Schemas `1.json`, `2.json` shipped; `MIGRATION_1_2` adds `action_executions`; repository/recovery code present; instrumented tests (`ConversationRepositoryTest`, `RoomMigrationVerificationTest`) compile with Room test assets. | All instrumented tests are unexecuted; migration and persistence on a real device are unverified. |
| C6 | Conversation history UI: new, open, rename, delete | **PARTIAL** | History sheet and rename/delete dialogs implemented; `ConversationTitleTest` and `AssistantNavigationTest` pass; new/open conversation now clear repeatable response text. | Compose UI instrumentation test (`ChatScreenTest`) not run; no device screenshots. |
| C7 | Markdown/code rendering and copy response | **PARTIAL** | `MessageMarkdown.kt` bounded markdown/code rendering and copy actions; `MessageMarkdownTest` passes. | Visual rendering and clipboard copy on device unverified. |

### Voice (English, Hindi, Nepali)

| ID | Requirement | Status | Evidence and proof | Gap / blocker |
|---|---|---|---|---|
| V1 | Speech-to-text using device recognizer in English/Hindi/Nepali | **PARTIAL** | Real `AndroidSpeechRecognitionEngine` wraps Android `SpeechRecognizer` (partial/final results, RMS level, language extras); `VoiceAssistantControllerTest` 25/25 passes with test doubles; runtime mic permission flow coded. | No real microphone/speech-engine run; actual installed language support on the phone unknown. Hindi/Nepali recognition must not be claimed until device-tested. |
| V2 | Report actual phone-supported speech languages/voices and gaps honestly | **PARTIAL** | `AndroidSpeechRecognitionEngine.supportedLanguages` no longer claims an unverified default; `SpeechLanguageMatcher` matches BCP-47 tags; voice sheet shows device-reported recognition and TTS languages and gap/mismatch warnings; 5 matcher tests pass. | Real device capability list and UI behavior unverified; results depend on the phone's installed speech/TTS packages. |
| V3 | Natural TTS with voice/rate selection, pause/resume/repeat, interrupt, stop | **PARTIAL** | Real Android TTS engine with deterministic voice selection, default-locale fallback when no voice list exists, speech-rate clamp, sentence/chunk queue, audio focus, pause/resume/stop; repeat now restarts from the beginning while speaking/paused; engine state is cleared on error/focus loss; controller tests 25/25 and deadline tests pass. | No device audio, voice-installation, interruption, or audio-focus test; TTS engine Android wrapper is not covered by JVM instrumentation here. |
| V4 | Microphone permission request and denial handling | **PARTIAL** | `RECORD_AUDIO` declared; manifest policy test passes; UI requests runtime permission and reports denial; voice settings sheet explains permissions implicitly through flow. | Runtime permission prompt/grant/deny on device unverified. |
| V5 | Foreground-only voice and stop on sign-out/pause | **PARTIAL** | Controller stops/cancels capture and speech on host pause, sign-out, release; sign-out clears UI voice state; controller/deadline suites pass. | Real Android lifecycle/background audio teardown unverified. |
| V6 | Language detection and reply-language guidance | **PARTIAL** | `LanguageDetectorTest` passes; English/Hindi/Nepali reply guidance; memory language preference now only applies when memory is enabled. | Actual live replies in all three languages and device speech interaction untested. |

### Orb, UI, theme, accessibility

| ID | Requirement | Status | Evidence and proof | Gap / blocker |
|---|---|---|---|---|
| U1 | Orb states: idle, listening, thinking, speaking, acting | **PARTIAL** | `OrbEmotion`/`OrbStateResolver` map voice, streaming, tool activity, and errors; `OrbStateResolverTest` passes; `ShylyOrb.kt` draws animated Canvas states. | No device animation/screenshot evidence. |
| U2 | Premium minimal Compose UI and smooth animation | **UNVERIFIED** | Compose screens/backdrop/glass/orb components implemented; `ChatScreenTest` exists but is not run. | No device visual/performance review; cannot claim complete. |
| U3 | Light/dark/system themes | **PARTIAL** | Theme mode persistence and resolution implemented; `ThemePreferencesTest` passes; Material color schemes and transition present; API-26/27 navigation-bar theme resources fixed for lint. | No device appearance check in light/dark/system. |
| U4 | Accessibility | **UNVERIFIED** | Some semantics/content descriptions and text-labeled controls exist. | No TalkBack/accessibility scanner or device test. |
| U5 | On-device logo visual result | **UNVERIFIED** | Icon resources packaged (I5). | No device screenshot/install. |

### Actions and tools

| ID | Requirement | Status | Evidence and proof | Gap / blocker |
|---|---|---|---|---|
| T1 | Launch an installed app (`launch_app`) | **PARTIAL** | Real PackageManager launch intent with package-name validation and mandatory confirmation; `LaunchAppTest` 15/15 passes. | No device launch/confirmation test. |
| T2 | Open a website (`open_website`) | **PARTIAL** | Real `ACTION_VIEW` browser opener with http/https validation and confirmation; `OpenWebsiteTest` passes. | No device browser handoff test. |
| T3 | Open dialer (`open_dialer`) | **PARTIAL** | Real `ACTION_DIAL` (never places a call), input validation, confirmation; `DialerToolTest` passes. | No device dialer handoff test. |
| T4 | Set alarm (`set_alarm`) | **PARTIAL** | Real `AlarmClock.ACTION_SET_ALARM`; Long-range validation of hour/minute before Int narrowing; declared `SET_ALARM` permission checked fail-closed; confirmation required; `AlarmToolTest` passes including overflow regression. | No device clock-app test; tool honestly states the request was accepted and asks the user to confirm the alarm is saved. |
| T5 | Weather (`get_weather`) | **PARTIAL** | Real Open-Meteo geocoding/current/forecast client, unit checks, bounded responses, no client API key; Long validation of `forecastDays`; `WeatherToolTest` passes including overflow regression. | Live provider/device/network path not tested here. |
| T6 | Translation (`translate_text`) | **PARTIAL** | Real translation flow through the SHYLY gateway/NDJSON transport with bearer token, language validation, bounded output; `TranslationToolTest` passes. | No live gateway/device translation test; CI debug URL now targets production gateway but not exercised end-to-end. |
| T7 | Web search with real provider (keys server-side) | **MISSING** | `UnavailableWebSearchClient` explicitly returns a "not configured" failure; `WebSearchToolTest` verifies failure, validation, timeout handling, and safe URL filtering; no fabricated results. | No genuine server-side provider configured. Must remain unavailable until one is approved and configured. |
| T8 | Tool input validation, permission checks, confirmation, journal, timeouts | **PARTIAL** | Declarative schema, fail-closed safety policy, parameter limits, Long narrowing validation fixes, confirmation gate, Room action journal, timeout/budget handling; `ToolSchemaTest`, `ToolSafetyPolicyTest`, `ToolRegistryTest`, `ToolPipelineTest`, `ToolConfirmationGateTest`, `ToolProtocolTest`, `ToolPipelineJournalTest` pass. | Real Android permission/confirmation behavior on device unverified. |
| T9 | Verify and report the real result of each tool | **PARTIAL** | Tools report acceptance/failure from actual intent calls; alarm text explicitly asks user to confirm; no fake success messages found. | Device verification of external effects (app/browser/dialer/clock/weather/translate) pending. |

### Memory and personalization

| ID | Requirement | Status | Evidence and proof | Gap / blocker |
|---|---|---|---|---|
| M1 | Explicit memory: add, view, edit, delete one, delete all | **PARTIAL** | Account-scoped `AssistantMemory` and settings UI implement all operations with duplicate/length/control-character validation, opt-in switch, explicit Save, confirmation before Delete all; preferred language is ignored while memory is disabled; `AssistantMemoryTest` passes. | No device UI/persistence test. |
| M2 | Never save sensitive data silently | **PARTIAL** | Memory mutates only on explicit user actions; no automatic fact-writing path; UI warns against passwords/sensitive details; memory is separate from chat history and per-account; disabling memory removes stored language guidance. | Free-form manual entries are not content-classified; device behavior unverified. |
| M3 | User-selected assistant preferences (name/style/learning level) | **PARTIAL** | Account-scoped preferences with sanitization and prompt guidance; `AssistantPersonalizationTest` passes. | No device UI/live prompt test. |

### Security, gateway, and privacy

| ID | Requirement | Status | Evidence and proof | Gap / blocker |
|---|---|---|---|---|
| S1 | Android manifest/network security baseline | **COMPLETE** (scoped) | `AndroidManifestPolicyTest` 3/3 passes; APK manifest has `allowBackup=false`, `usesCleartextTraffic=false`, no `CALL_PHONE`/storage/`QUERY_ALL_PACKAGES`; debug cleartext allowlist is only `127.0.0.1`. | Runtime device behavior remains Stage 7. |
| S2 | Gateway contract and security behavior (offline tests) | **COMPLETE** (scoped) | `cd gateway && npm test`: 15/15 pass (Firebase JWT verification, streaming deltas, cancellation, upstream errors, request validation, rate limiting, fail-closed tool protocol). | Does not prove live provider chat works end-to-end. |
| S3 | Deployed gateway health and live end-to-end chat | **PARTIAL** | Production `GET /healthz` returned HTTP 200 `{"status":"ok"}` on 2026-12-18; production URL configured in release default and CI debug override. | No live Firebase ID token/provider stream/auth-expiry/cancel conversation executed; live gateway behavior unverified. |
| S4 | Secrets handling and repository hygiene | **PARTIAL** | `.gitignore` excludes keystores/PEM/Google config and `.kotlin/`; `git ls-files` has no keystore/secret files; workflows pass signing/Firebase values from GitHub Secrets; debug keystore secrets rotated to a consistent set and verified by two successful CI runs (values never printed/committed); stale `SHYLY_CHAT_URL` removed from `release.yml`/README; unused GitHub secret `SHYLY_CHAT_URL` still exists but is not referenced by workflows. | Not an exhaustive Git history scan; release signing workflow unrun. |
| S5 | No hardcoded/fake AI or search data in production code | **COMPLETE** (scoped) | Source review: chat/translation/weather clients call real endpoints; `UnavailableWebSearchClient` fails explicitly; no hardcoded assistant reply payloads or sample production data found. Test doubles live only under `src/test`. | Scoped to reviewed source; does not verify live AI provider responses. |

### Test coverage inventory

| Suite | Status | Details |
|---|---|---|
| Android JVM unit tests (`:app:testDebugUnitTest`) | **PASS** — 285/285, 0 failures/errors/skipped | 32 JUnit XML files. |
| Android lint (`:app:lintDebug`) | **PASS** — 0 errors, 19 warnings, 2 info | Warnings: 11 `GradleDependency`, 3 `ApplySharedPref` (intentional synchronous writes in `ChatModel.kt`), 3 `ObsoleteSdkInt`, 1 `DataExtractionRules`, 1 `KaptUsageInsteadOfKsp`; info: `AutoboxingStateCreation`, `KtxExtensionAvailable`. |
| Android instrumented tests (`:app:connectedDebugAndroidTest`) | **NOT TESTED** | 3 files / 5 tests: `ChatScreenTest` (1), `ConversationRepositoryTest` (3), `RoomMigrationVerificationTest` (1). Sources compile; no device/emulator to run. |
| Gateway Node tests (`npm test`) | **PASS** — 15/15 | Offline contract/security tests. |
| Real device/emulator flow | **NOT TESTED** | No attached device; no emulator/KVM; packaged `adb` x86 binary fails on arm64 host. |

### Remaining blockers and required follow-ups

1. **Device verification (Stage 7) not possible here.** Install the CI debug APK on the phone with user approval (do **not** uninstall an existing app without warning that it erases app data), compare its signing certificate against the currently installed package with `adb shell dumpsys package ai.shyly.assistant` / `apksigner`, then test:
   - Firebase sign-in/sign-up, wrong password, session expiry/401 sign-out, offline error and retry.
   - Streaming chat, stop mid-response, partial text retention, relaunch/history, new/open/rename/delete conversation, markdown/copy.
   - Orb states and animations in light/dark/system themes, accessibility (TalkBack), launcher icon rendering.
   - Microphone permission allow/deny, speech recognition in English/Hindi/Nepali as installed, voice-language gap notices, TTS naturalness, pause/resume/repeat/interrupt/stop, audio focus/headset interruption, foreground-only behavior.
   - App launch, website open, dialer (no call placed), alarm creation and Clock confirmation, live weather, live translation with the production gateway.
   - Memory add/view/edit/delete/delete-all persistence across relaunch and sign-out/sign-in.
2. **Run the 5 instrumented tests** on a device/emulator (`./gradlew :app:connectedDebugAndroidTest`), especially Room migration 1→2 and Compose stop/partial behavior.
3. **Live gateway E2E** with a valid Firebase user ID token and provider stream: verify `/v1/chat` accepts the token, streams text, cancels on disconnect, and handles tool rounds/errors. `/healthz` alone is not E2E proof.
4. **Register and use the stable debug certificate**: CI debug signing is now proven stable (two identical runs; SHA-1 `8E:06:76:B3:29:42:D5:FA:D2:99:A4:29:6C:A6:DD:12:AA:44:23:2D`, SHA-256 `B7:F6:38:EC:EF:D3:44:2D:CA:17:A7:B5:1D:DE:A2:20:B0:CC:17:25:6C:B8:DF:0E:0D:56:8B:49:4A:85:A3:9A`). Register this debug fingerprint in Firebase only if Firebase app registration requires it. The phone's installed certificate is still unknown; if the installed app was signed by a different key (old per-run debug run or a release key), an update over it will still fail and uninstalling would erase app data — confirm with the user first.
5. **`versionCode`**: bump above the version currently installed on the phone before distributing an update; default is still `1`.
6. **Release workflow (Stage 8)**: not executed by instruction (no releases/tags). Before publishing a release, run a non-tag manual dispatch or verify `release.yml` in a safe branch context, confirm signed release APK passes its dex/signature/credential checks, and record package, version, minSdk, targetSdk, certificate fingerprints, and whether `mapping.txt` exists (release build has no minification configured, so likely none).
7. **`web_search` provider** remains **MISSING** until a genuine server-side provider is selected, configured with server-side keys, and covered by gateway/tool tests. Do not substitute fabricated results or put provider keys in the client.
8. **Non-blocking lint warnings** (19 warnings / 2 info) remain: dependency update suggestions, intentional synchronous SharedPreferences writes, obsolete SDK checks, data extraction rules, Kapt vs KSP, autoboxing/information hints.

## Stage 1 conclusion

Stage 1 is complete as an audit and documentation deliverable only. The principal confirmed defects were unstable per-run CI debug signing (causing the install conflict risk) and a stale release-workflow gateway check; the principal functional gap is the intentionally missing real `web_search` provider; the principal evidence gap is the absence of a device/emulator for real runtime verification.

## Current conclusion

Significant implementation and hardening work is complete and passing all available offline checks (285 JVM tests, 15 gateway tests, lint with 0 errors, debug APK build, local APK resource/manifest inspection). The app is **not** verified end-to-end on a device: install/signing on the phone, live Firebase/gateway chat, voice engines, system intents, Compose visuals/accessibility, Room instrumentation, and the release signing workflow remain unverified or untested. `web_search` remains missing by design. Do not describe the build as fully tested or release-verified until the device, CI signing, and release checks above are completed.
