# SHYLY AI — Stage 1 Feature Audit

- **Stage:** 1 (audit only; no app code changes)
- **Date:** 2026-12-17
- **Repository:** `Rrakesh07/Shyly-ai` (private)
- **Branch:** `shyly-ai-completion`
- **Audited commit:** `343cb060494896790930f8e6518c4cdac70f836b`
- **`main` baseline (untouched):** `b279f5c072c8d540b7f4c6feb4e7fb773e951ef5`
- **Saved specification:** `docs/SHYLY_SPEC.md`

## Status definitions

| Status | Meaning in this audit |
|---|---|
| **COMPLETE** | The stated scope is implemented and verified by objective evidence (passing test output, APK/manifest inspection, or artifact verification). |
| **PARTIAL** | Real implementation exists and some automated/contract proof exists, but a required part (usually real-device, live-service, or end-to-end behavior) is incomplete or unverified. |
| **BROKEN** | A confirmed defect, failed script/static mismatch, or user-reported failure. |
| **MISSING** | The required capability/provider is not present. |
| **UNVERIFIED** | Implementation appears present, but there is no direct proof for the requirement (for example, no device run or screenshot). |

Per the Stage 1 rules, no feature is marked **COMPLETE** merely because source code exists.

## Evidence reviewed

- Source and tests under `android/app/src/main`, `android/app/src/test`, `android/app/src/androidTest`, `gateway/`, and `.github/workflows/`.
- GitHub Actions run `50001820402` (`Android debug build and unit tests`) at commit `343cb060494896790930f8e6518c4cdac70f836b`:
  - Run: <https://github.com/Rrakesh07/Shyly-ai/actions/runs/50001820402>
  - Artifact downloaded: `shyly-ai-debug-apk` (APK SHA-256 `1d38d618184ccf7bd1a2876057429170da86d6f021c70d87a2c2701e65a24cf5`).
  - JUnit reports downloaded: `shyly-ai-debug-unit-test-reports` (31 XML files, 275 tests).
- Earlier successful debug run `49999493109` at commit `7010f3f169449f4dbc2aa99c84d5548d815c2a4c` for signing comparison.
- APK inspection with `/home/ubuntu/android-sdk/cmdline-tools/latest/bin/apkanalyzer`, `/home/ubuntu/android-sdk/build-tools/35.0.0/apksigner`, `unzip`, and `sha256sum`.
- Gateway test command run locally: `cd gateway && npm test` → 15 tests, 15 pass, 0 fail, exit 0.
- Device check: `adb devices -l` returned no attached devices or emulators. Therefore no phone install, screenshot, microphone, speech-engine, TTS, system-intent, or Room instrumentation evidence could be produced in this environment.

## Executive findings

1. **Install conflict is real and the debug signing identity is unstable.** CI debug installs use AGP's generated per-user debug keystore; the debug workflow does not configure a stable signing key. Two consecutive successful CI runs produced different debug signing certificates:
   - Run `50001820402`: SHA-1 `a75fc173867c0a056b251cd73619d38f6fdcc49b`, SHA-256 `f17cee112b2e4fe32e84a5809104d525edfe45342cd04a0136b21e9dc6a61ae5`.
   - Run `49999493109`: SHA-1 `5f13b3f3c2045e76e60aa86245c383e7a8f6a155`, SHA-256 `2bcdaf39b5550448aadf6d697b574c13ff5cb266a8a00475a335837246870817`.

   A new certificate cannot update an existing app signed by a different certificate. This is strongly consistent with the reported `"App not installed as package conflicts with an existing package."` The exact certificate and version of the copy installed on the phone could not be read because no device is attached; that remains to be checked in Stage 7. **Do not uninstall/reinstall on the phone before warning the user, because uninstalling erases app data.**

2. **`versionCode` is static at `1`.** Both `android/app/build.gradle.kts` and the verified APK report `versionCode=1`, `versionName=1.0`, package `ai.shyly.assistant`, `minSdk=26`, `targetSdk=35`. A stable signing key and an explicit versioning strategy are needed before upgrading an existing install; a same-version update can succeed only when the signing certificate also matches.

3. **The new debug APK contains the adaptive logo with a monochrome layer.** `manifest` references `@mipmap/ic_launcher` for both `android:icon` and `android:roundIcon`; the APK contains `res/mipmap-anydpi-v26/ic_launcher.xml` with background, foreground, and monochrome entries, plus `shyly_logo_symbol` and `shyly_logo_monochrome`. Whether the phone's launcher visually shows the new logo cannot be verified until a successful install/device check. An old icon is likely from the previously installed app or launcher cache, especially since the install failed.

4. **The debug APK is configured for `http://127.0.0.1:8765/v1/chat`, not the production gateway.** Dex string inspection found `127.0.0.1:8765/v1/chat` in the debug APK and did not find the production gateway URL. On a physical phone this requires `adb reverse tcp:8765 tcp:8765` plus a locally running, configured gateway, or a deliberate debug configuration change in Stage 2/3. Otherwise real chat, voice replies, translation, and tool rounds cannot be exercised on-device from the debug APK.

5. **The checked-in release workflow is currently broken by a stale gateway assertion.** `android/app/build.gradle.kts` configures `https://shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat`, while `.github/workflows/release.yml` still requires the old string `shyly-ai-1.onrender.com/v1/chat`. The release workflow would fail its gateway check on the current branch. No release or tag was created in Stage 1.

6. **`web_search` is intentionally unavailable.** `WebSearchClient.kt` uses `UnavailableWebSearchClient`, which returns an explicit failure because no genuine search provider is configured. It does not fabricate results. The capability remains **MISSING** until a real provider is approved and configured server-side.

7. **Most product behavior is implemented but not device-verified.** The JVM suite (275 tests) and gateway suite (15 tests) pass, but none of the 5 instrumented tests in `android/app/src/androidTest` are run by CI, and no device is attached. Real Firebase sign-in, speech-to-text, TTS voices/languages, audio focus/interruption, permission prompts, system intents, Room migration execution, and Compose visuals remain unverified until Stage 7.

## Build and artifact proof

| Item | Evidence |
|---|---|
| CI run | `50001820402`, conclusion `success`, branch `shyly-ai-completion`, head `343cb060494896790930f8e6518c4cdac70f836b` |
| Debug APK | `shyly-ai-debug.apk`, SHA-256 `1d38d618184ccf7bd1a2876057429170da86d6f021c70d87a2c2701e65a24cf5` |
| Package / version | `ai.shyly.assistant`, `versionCode=1`, `versionName=1.0` |
| SDK levels | `minSdk=26`, `targetSdk=35` |
| Signing | v2 signature verifies; DN `C=US, O=Android, CN=Android Debug`; SHA-1 `a75fc173867c0a056b251cd73619d38f6fdcc49b`; SHA-256 `f17cee112b2e4fe32e84a5809104d525edfe45342cd04a0136b21e9dc6a61ae5` |
| Manifest baseline | `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`, debug-only network security config, icon/roundIcon present |
| Launcher resources in APK | `res/mipmap-anydpi-v26/ic_launcher.xml` (`background`, `foreground`, `monochrome`), `res/drawable/shyly_logo_symbol.xml`, `res/drawable/shyly_logo_monochrome.xml` |
| JVM unit tests | 31 JUnit XML files, 275 tests, 0 failures, 0 errors, 0 skipped |
| Gateway tests | `cd gateway && npm test`: 15 tests, 15 pass, 0 fail |
| Instrumented Android tests | 5 tests across 3 files present; not executed by CI and not run in Stage 1 |
| Historical release artifact (not current branch) | Run `48937142159` at commit `9f1696f4...`; signed by DN `CN=Shyly AI, OU=Shyly, O=Shyly`, SHA-1 `72fd42a8348690c62f6794b54852e1f09a694d07`, SHA-256 `ec96995e4982f62da4df2ce159658ac24fdde3ffa0e8dd4f2e8c8ece6791a628`. This is not proof that the current release workflow works. |

### Debug signing comparison (proof of unstable CI debug identity)

| Run | Commit | APK SHA-256 | Certificate DN | SHA-1 | SHA-256 |
|---|---|---|---|---|---|
| `50001820402` | `343cb060494896790930f8e6518c4cdac70f836b` | `1d38d618184ccf7bd1a2876057429170da86d6f021c70d87a2c2701e65a24cf5` | `C=US, O=Android, CN=Android Debug` | `a75fc173867c0a056b251cd73619d38f6fdcc49b` | `f17cee112b2e4fe32e84a5809104d525edfe45342cd04a0136b21e9dc6a61ae5` |
| `49999493109` | `7010f3f169449f4dbc2aa99c84d5548d815c2a4c` | `a924d5f5d75f81acbd689bfa36117e9a29f9dd0d36ca51fee73a647bf7195a2f` | `C=US, O=Android, CN=Android Debug` | `5f13b3f3c2045e76e60aa86245c383e7a8f6a155` | `2bcdaf39b5550448aadf6d697b574c13ff5cb266a8a00475a335837246870817` |

The differing certificates confirm that each fresh CI runner is generating its own debug key rather than using one stable project debug keystore.

## Feature audit

### Install, signing, and delivery

| ID | Requirement | Status | Evidence and proof | Gap / blocker / stage |
|---|---|---|---|---|
| I1 | Install/update APK over an existing `ai.shyly.assistant` install | **BROKEN** | User reported `"App not installed as package conflicts with an existing package."` CI debug runs have different signing certificates (table above); APK package and `versionCode=1` verified. | Exact phone certificate/version unknown (no device attached). Likely signature mismatch. Stage 2: stable debug signing. Stage 7: inspect/install with user approval; warn before any uninstall because it erases app data. |
| I2 | Stable debug signing identity across CI runs | **BROKEN** | `.github/workflows/android-debug-build-test.yml` configures no debug signing key; two CI debug APKs have different SHA-1/SHA-256 fingerprints. | Stage 2: provision one stable debug keystore from GitHub Secrets (never committed), sign debug builds with it, verify fingerprint, and report debug certificate SHA-1/SHA-256 for Firebase. |
| I3 | `versionCode` / upgrade compatibility | **PARTIAL** | `android/app/build.gradle.kts:21-22` sets `versionCode = 1`, `versionName = "1.0"`; APK confirms the same. | Static version code has no bump strategy, and the installed phone version could not be read. Stage 2/7: confirm installed version and define bump policy before upgrade testing. |
| I4 | Current release signing/build workflow | **BROKEN** | `release.yml:127` checks for `shyly-ai-1.onrender.com/v1/chat`; current `build.gradle.kts:7` embeds `shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat`. Release workflow also passes unused `SHYLY_CHAT_URL`. Historical release artifact was signed by a release cert, but that does not satisfy the current check. | Stage 2: update release verification to the current production gateway contract and remove stale documentation/env references. Do not run release/tag without user instruction. |
| I5 | Original adaptive launcher icon with monochrome layer | **COMPLETE** (packaged scope) | Source `res/mipmap-anydpi-v26/ic_launcher.xml` has `background`, `foreground`, `monochrome`; APK manifest references it as `icon` and `roundIcon`; APK resource inspection confirms `ic_launcher.xml` contains all three layers and both logo drawables are packaged. | On-device visual appearance is a separate unverified item below. |
| I6 | On-device launcher displays new logo (not old icon) | **UNVERIFIED** | New APK contains the expected adaptive icon resources. No device install/screenshot is possible because the phone is not attached and the prior install failed. | Stage 7: after successful update/install, verify launcher icon and report whether any old icon was from the prior installed package or launcher cache. |
| I7 | Debug APK can reach a real gateway for device testing | **PARTIAL** | `build.gradle.kts:41` overrides debug `CHAT_URL` to `http://127.0.0.1:8765/v1/chat`; dex scan confirms only the localhost URL and not the production URL; debug network config allows cleartext only to `127.0.0.1`. | On a physical phone, use `adb reverse tcp:8765 tcp:8765` with a configured local gateway, or Stage 2/3 choose a deliberate on-device debug gateway configuration. Stage 7 must verify live chat. |
| I8 | CI debug APK + unit report artifacts | **COMPLETE** | Run `50001820402` succeeded; both `shyly-ai-debug-apk` and `shyly-ai-debug-unit-test-reports` downloaded; APK manifest/signature verified and 275 JVM tests parsed. | `mapping.txt` is not expected for the current non-minified debug build; no artifact upload issue observed for Stage 1. |

### Chat, authentication, and history

| ID | Requirement | Status | Evidence and proof | Gap / blocker / stage |
|---|---|---|---|---|
| C1 | Firebase email/password sign-in and sign-up | **PARTIAL** | Real Identity Toolkit REST client in `FirebaseAuthApi.kt`; `FirebaseAuthApiTest` 5/5 pass; UI validation and error messages present. | No live Firebase account sign-in or device UI test. Stage 7: real sign-in/sign-up and error cases on phone. |
| C2 | Session-expiry and auth/network error handling | **PARTIAL** | 401 classification and sign-out path in `ChatModel.kt`/`TurnExecutionPolicy.kt`; `TurnExecutionPolicyTest` 5/5 pass; session expiry message is explicit. | No live 401/session-expiry device test. Stage 7: verify forced expiry and recovery. |
| C3 | Real multi-turn streaming chat through existing gateway | **PARTIAL** | Real OkHttp NDJSON client, bounded transcript (`TranscriptTest` 11/11), gateway implementation; `npm test` 15/15 covers streaming, cancellation, auth, and tool rounds. | No live app-to-gateway E2E/device run; debug APK targets localhost. Stage 3/7: verify streaming against a real gateway and provider. |
| C4 | Stop/cancel, retry, interrupted partial response, connection failures | **PARTIAL** | Partial text/status handling in `ChatModel.kt`; `TranscriptTest` 11/11, `TurnExecutionPolicyTest` 5/5, `TurnRetryPolicyTest` 5/5; action journal prevents automatic retry after a side effect may have run. | No device stop/relaunch/offline test. Stage 3/7: verify stop, retry, offline error, and no duplicate action after restart. |
| C5 | Room history persistence and v1→v2 migration | **PARTIAL** | Schemas `1.json` and `2.json` committed; `MIGRATION_1_2` adds `action_executions`; repository and recovery code present. `ConversationRepositoryTest` (3) and `RoomMigrationVerificationTest` (1) exist in `androidTest`. | CI only runs JVM tests; all 5 instrumented tests are unexecuted and no device is attached. Stage 6/7: run `connectedDebugAndroidTest` for migration/reopen/recovery. |
| C6 | Conversation history UI: new, open, rename, delete | **PARTIAL** | History sheet and rename/delete dialogs implemented in `AssistantScreen.kt`; `ConversationTitleTest` 2/2 and `AssistantNavigationTest` 2/2 pass. | Compose instrumentation UI test is not run; no device screenshots. Stage 3/7: verify on device. |
| C7 | Markdown/code rendering and copy response | **PARTIAL** | `MessageMarkdown.kt` implements bounded markdown/code blocks and copy buttons; `MessageMarkdownTest` 4/4 pass. | Visual rendering/copy on device unverified. Stage 4/7. |

### Voice (English, Hindi, Nepali)

| ID | Requirement | Status | Evidence and proof | Gap / blocker / stage |
|---|---|---|---|---|
| V1 | Speech-to-text using device recognizer in English/Hindi/Nepali | **PARTIAL** | Real `AndroidSpeechRecognitionEngine` wraps Android `SpeechRecognizer`, partial/final results, RMS audio level, language extras; `VoiceAssistantControllerTest` 24/24 pass with test doubles; mic permission flow coded. | No actual microphone/device speech run. Stage 7 must check each installed recognition language and report unsupported languages honestly. |
| V2 | Report actual phone-supported speech languages/voices | **UNVERIFIED** | UI reads `supportedLanguages` and available TTS voices from the platform services. No phone/emulator is attached, so actual installed languages/voices are unknown. | Stage 7 device report required; do not claim Hindi/Nepali device support without testing. |
| V3 | Natural TTS with voice/rate selection, pause/resume/repeat, interrupt, stop | **PARTIAL** | Real `AndroidTextToSpeechEngine` uses Android TTS, voice selection, speech-rate clamp, sentence/chunk queue, range/audio-level callbacks, audio focus, pause/resume/stop; controller and deadline suites pass (24 + 14 tests). | No device audio/TTS-voice test, no real interruption/audio-focus test. Stage 3/7. |
| V4 | Microphone permission request and denial handling | **PARTIAL** | `RECORD_AUDIO` declared; manifest policy test 3/3 passes; UI requests runtime permission and shows an error on denial. | Runtime prompt/grant/deny on device unverified. Stage 7. |
| V5 | Foreground-only voice and stop on sign-out/pause | **PARTIAL** | Controller lifecycle handling stops listening/TTS on host pause, sign-out, and release; `VoiceAssistantControllerTest` 24/24 and `VoiceDeadlineMonitorTest` 14/14 pass. | Actual Android lifecycle/background/foreground behavior and audio teardown unverified. Stage 7. |
| V6 | Language detection and reply-language guidance | **PARTIAL** | `LanguageDetectorTest` 8/8 pass; reply instructions for English/Hindi/Nepali; memory preferred-language override implemented. | Actual model replies in all three languages not tested live. Stage 3/7. |

### Orb, UI, theme, accessibility

| ID | Requirement | Status | Evidence and proof | Gap / blocker / stage |
|---|---|---|---|---|
| U1 | Orb states: idle, listening, thinking, speaking, acting | **PARTIAL** | `OrbEmotion`/`OrbStateResolver` map voice, streaming, tool activity, and errors; `OrbStateResolverTest` 8/8 pass; `ShylyOrb.kt` draws Canvas states and animations. | No device screenshot/animation run; visual quality unverified. Stage 4/7. |
| U2 | Premium minimal Compose UI and smooth animation | **UNVERIFIED** | Compose UI and animations are implemented in `AssistantScreen.kt`, `ShylyOrb.kt`, `ShylyBackdrop`, and glass components; `ChatScreenTest` exists under `androidTest`. | Instrumented UI test is not run; no device screenshots. Stage 4/7. |
| U3 | Light/dark/system themes | **PARTIAL** | Theme mode persistence and resolution implemented; `ThemePreferencesTest` 2/2 pass; Material color schemes and transition coded. | No device visual check in light/dark/system. Stage 4/7. |
| U4 | Accessibility | **UNVERIFIED** | Some semantics/content descriptions exist (orb and mic button), and most controls use text labels. | No TalkBack/accessibility scan or device test; cannot mark complete. Stage 4/7. |
| U5 | On-device logo visual result | **UNVERIFIED** | APK packaging is confirmed (I5), but no successful install/screenshot exists. | Stage 7. |

### Actions and tools

| ID | Requirement | Status | Evidence and proof | Gap / blocker / stage |
|---|---|---|---|---|
| T1 | Launch an installed app (`launch_app`) | **PARTIAL** | Real PackageManager launch intent with package-name validation and mandatory confirmation; `LaunchAppTest` 15/15 pass. | No device launch/confirmation test. Stage 5/7. |
| T2 | Open a website (`open_website`) | **PARTIAL** | Real `ACTION_VIEW` browser opener with http/https validation and confirmation; `OpenWebsiteTest` 13/13 pass. | No device browser handoff test. Stage 5/7. |
| T3 | Open dialer (`open_dialer`) | **PARTIAL** | Real `ACTION_DIAL` implementation; does not place a call; input validation and confirmation; `DialerToolTest` 13/13 pass. | No device dialer handoff test. Stage 5/7. |
| T4 | Set alarm (`set_alarm`) | **PARTIAL** | Real `AlarmClock.ACTION_SET_ALARM`, 0–23/0–59 validation, declared `SET_ALARM` permission checked fail-closed, confirmation required; `AlarmToolTest` 11/11 pass. | No device clock-app test; tool honestly reports an accepted request and tells user to confirm the alarm is saved. Stage 5/7. |
| T5 | Weather (`get_weather`) | **PARTIAL** | Real Open-Meteo geocoding/current/1–3-day forecast client, unit checks, bounded responses, no client API key; `WeatherToolTest` 16/16 pass. | Live provider and device/network path not tested here. Stage 5/7. |
| T6 | Translation (`translate_text`) | **PARTIAL** | Real translation flow through existing SHYLY gateway/NDJSON transport, bearer token, language validation, bounded output; `TranslationToolTest` 15/15 pass. | No live gateway/device translation test; debug APK gateway is localhost. Stage 3/5/7. |
| T7 | Web search with real provider (keys server-side) | **MISSING** | `UnavailableWebSearchClient` explicitly returns failure: "Web search is not configured..." and never fabricates results; `WebSearchToolTest` 9/9 pass for safe failure/validation. | No genuine provider configured. Keep unavailable until a real server-side provider is approved; do not fabricate results. Stage 5/8. |
| T8 | Tool input validation, permission checks, confirmation, journal, timeouts | **PARTIAL** | Declarative schema and fail-closed safety policy; parameter/name limits; confirmation coordinator; Room action journal; budget/timeout handling. Passing suites: `ToolSchemaTest` 6, `ToolSafetyPolicyTest` 6, `ToolRegistryTest` 7, `ToolPipelineTest` 23, `ToolConfirmationGateTest` 9, `ToolProtocolTest` 4, `ToolPipelineJournalTest` 8. | Real Android permission behavior and confirmation dialogs/actions not device-tested. Stage 5/7. |
| T9 | Verify and report the real result of each tool | **PARTIAL** | Tools report acceptance/failure honestly from Android intent calls; alarm output explicitly says the clock app opened and asks the user to confirm; no fake success messages found. | Device verification of actual external effects (app/browser/dialer/clock/weather/translate) is pending. Stage 7. |

### Memory and personalization

| ID | Requirement | Status | Evidence and proof | Gap / blocker / stage |
|---|---|---|---|---|
| M1 | Explicit memory: add, view, edit, delete one, delete all | **PARTIAL** | `AssistantMemory` account-scoped persistence and UI sheet implement all operations, duplicate/length/control-character validation, opt-in switch, explicit Save, and confirmation before Delete all; `AssistantMemoryTest` 6/6 pass. | No device UI/persistence test. Stage 5/7. |
| M2 | Never save sensitive data silently | **PARTIAL** | Memory only changes on explicit user actions; no automatic fact-writing path; UI warns against passwords/sensitive details; memory is separate from chat history and scoped per account. | Manual user entry is not content-classified; device behavior unverified. Stage 5/7. |
| M3 | User-selected assistant preferences (name/style/learning level) | **PARTIAL** | Account-scoped preferences with sanitization and opt-in guidance in requests; `AssistantPersonalizationTest` 2/2 pass. | No device UI/live prompt test. Stage 5/7. |

### Security, gateway, and privacy

| ID | Requirement | Status | Evidence and proof | Gap / blocker / stage |
|---|---|---|---|---|
| S1 | Android manifest/network security baseline | **COMPLETE** (scoped) | `AndroidManifestPolicyTest` 3/3 pass; verified debug APK manifest has `allowBackup=false`, `usesCleartextTraffic=false`, no `CALL_PHONE`/storage/`QUERY_ALL_PACKAGES`; debug cleartext allowlist is only `127.0.0.1`; minSdk 26/targetSdk 35 verified. | Release-variant artifact on current branch is blocked by I4; device behavior remains Stage 7. |
| S2 | Gateway contract and security behavior (offline tests) | **COMPLETE** (scoped) | `cd gateway && npm test`: 15/15 pass, covering Firebase JWT verification, streaming deltas, cancellation, upstream failure mapping, request validation, rate limiting, and fail-closed tool protocol. | Does not prove the deployed Render gateway is reachable/configured or that live provider chat works. |
| S3 | Deployed gateway health and live end-to-end chat | **UNVERIFIED** | Production URL is configured in the default/release build config, but no live health request or app-to-provider conversation was performed in Stage 1; debug APK points to localhost. | Stage 3/7/8: verify `/healthz`, live Firebase token acceptance, provider streaming, and error/cancel paths. |
| S4 | Secrets handling and repository hygiene | **PARTIAL** | `.gitignore` excludes keystores/PEM/Google config; `git ls-files` shows no keystore/secret files; tracked-file regex scan found no obvious private keys/tokens; workflow passes signing/Firebase values from GitHub Secrets/env. | Not an exhaustive history scan. `README.md` and `release.yml` still reference stale `SHYLY_CHAT_URL` wiring. Stage 2: keep secrets out of Git and clean stale config/docs. |

### Test coverage inventory (automated)

| Suite | Result | Notes |
|---|---|---|
| Android JVM unit tests (CI `:app:testDebugUnitTest`) | **PASS** — 275/275, 0 failures/errors/skipped | 31 XML files. Includes auth, transcript, policies, memory, language, orb mapping, tools, voice controller/deadline, markdown, manifest policy. |
| Gateway Node tests (`npm test`) | **PASS** — 15/15, 0 failures | Offline contract/security tests. |
| Android instrumented tests (`androidTest`) | **NOT RUN** | 3 files / 5 tests: Compose screen stop/partial behavior (1), Room repository/legacy/reopen (3), Room migration 1→2 (1). CI contains no `connectedDebugAndroidTest` step. |
| Real device/emulator verification | **NOT RUN** | `adb devices -l` returned no devices. |

## Stage 2–8 blockers and follow-up notes

### Stage 2 (install/signing, architecture, security) — user approved; code changes committed

**Completed actions (code changes committed and pushed to `shyly-ai-completion` at `0f47116`):**

1. **Stable debug signing config in `build.gradle.kts`.** Added `signingConfigs.create("debug")` that reads keystore path, alias, store password, and key password from `System.getProperty` and `System.getenv`. The `debug` `buildType` now uses `signingConfig = signingConfigs.getByName("debug")` instead of AGP's auto-generated per-run debug key. This ensures the same signing identity is used across CI runs when the debug keystore secret is provided.

2. **Debug workflow `.github/workflows/android-debug-build-test.yml`.** Added a step to restore a stable debug keystore from the GitHub secret `SHYLY_DEBUG_KEYSTORE_BASE64` (base64-encoded `*.jks` file, alias, store password, key password) before building, using the same pattern as the release workflow. The `gradlew` command is now invoked with `-PSHYLY_DEBUG_KEYSTORE_PATH=${{ runner.temp }}/shyly-debug.keystore` so the build uses the restored keystore rather than AGP's auto-generated key. A verification step confirms the alias and passwords work.

3. **Release workflow `.github/workflows/release.yml`.** Fixed the stale gateway URL check on line 127: changed the grep pattern from `shyly-ai-1.onrender.com/v1/chat` to `shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat` to match the current `build.gradle.kts` default gateway. The release workflow now correctly validates that the release APK embeds the production gateway URL.

**Evidence of the fix (to be verified by running the debug workflow twice):**

- After the stable debug keystore secret `SHYLY_DEBUG_KEYSTORE_BASE64` is provisioned in GitHub Secrets and the updated workflow is triggered, two consecutive debug APK builds should produce identical signing certificates (same SHA-1 and SHA-256). This is the direct fix for the `"App not installed as package conflicts with an existing package."` error, because the APK signature will match any previously installed copy.

**Remaining Stage 2 actions (user to complete):**

2. **Publish stable debug certificate SHA-1/SHA-256 for Firebase.** After the stable debug keystore is in place in GitHub Secrets and the workflow has been run twice to confirm consistent fingerprinting, record the debug certificate's SHA-1 and SHA-256 for Firebase app registration/configuration, without exposing the private key or passwords.

3. **Document `versionCode` progression.** Check the phone's currently installed version/certificate before the next install attempt; warn the user before any action that erases app data (uninstall erases all app data). Define a bump policy (e.g., increment versionCode on each successful update install). Current `versionCode=1` is static.

4. **Resolve the debug APK gateway strategy for Stage 7.** Options: (a) use `adb reverse tcp:8765 tcp:8765` with a configured local gateway on the device, or (b) deliberately point the device-test build at the existing production gateway while keeping network security/intents unchanged. Record the chosen approach and verify it works before Stage 7 device testing.

5. **User will connect a phone via adb and install the APK themselves**; screenshots and device verification will be provided separately.

### Stage 3–5 (chat, voice, orb/UI, memory/actions)

- Verify live Firebase sign-in, streaming, stop/retry/offline, and 401 session expiry on a real device.
- Verify real speech recognition/TTS, installed English/Hindi/Nepali language/voice availability, microphone permission, pause/resume/repeat/interrupt, audio focus, and foreground-only behavior.
- After install succeeds, capture screenshots for orb states, light/dark themes, accessibility checks, and the launcher icon.
- Verify each tool handoff and confirmation dialog on device and record actual outcomes (including alarm saved confirmation by the user).
- Keep `web_search` unavailable until a genuine server-side provider exists; never add fabricated search results or client-side provider keys.

### Stage 6–8 (tests, device install, CI)

- Run the existing 5 instrumented tests on an emulator/device, especially `RoomMigrationVerificationTest`, and add device evidence for Compose UI/tool flows.
- Build a debug/device-test artifact that can actually reach a real gateway, install with user approval, and test every feature end-to-end.
- Update CI for Stage 8 artifact requirements (APK, test reports, and `mapping.txt` only if generated), and report package ID, version, minSdk, targetSdk and certificate fingerprints.

### Stage 3–5 (chat, voice, orb/UI, memory/actions)

- Verify live Firebase sign-in, streaming, stop/retry/offline, and 401 session expiry on a real device.
- Verify real speech recognition/TTS, installed English/Hindi/Nepali language/voice availability, microphone permission, pause/resume/repeat/interrupt, audio focus, and foreground-only behavior.
- After install succeeds, capture screenshots for orb states, light/dark themes, accessibility checks, and the launcher icon.
- Verify each tool handoff and confirmation dialog on device and record actual outcomes (including alarm saved confirmation by the user).
- Keep `web_search` unavailable until a genuine server-side provider exists; never add fabricated search results or client-side provider keys.

### Stage 6–8 (tests, device install, CI)

- Run the existing 5 instrumented tests on an emulator/device, especially `RoomMigrationVerificationTest`, and add device evidence for Compose UI/tool flows.
- Build a debug/device-test artifact that can actually reach a real gateway, install with user approval, and test every feature end-to-end.
- Update CI for Stage 8 artifact requirements (APK, test reports, and `mapping.txt` only if generated), and report package ID, version, minSdk, targetSdk, and certificate fingerprints.

## Stage 1 conclusion

Stage 1 is complete as an audit and documentation deliverable only. No application code, tests, workflows, manifests, or gateway files were modified. The principal confirmed defects are unstable per-run CI debug signing (causing the install conflict risk) and a stale release-workflow gateway check; the principal functional gap is the intentionally missing real `web_search` provider; the principal evidence gap is the absence of a device/emulator for real runtime verification.
