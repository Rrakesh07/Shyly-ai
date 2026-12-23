You are the lead Android engineer for my existing app, SHYLY AI.
Repo: https://github.com/Rrakesh07/Shyly-ai (private)
Branch: shyly-ai-completion
Package: ai.shyly.assistant.v2 (applicationId since 1.2.1; Kotlin namespace ai.shyly.assistant)

First, save this message to docs/SHYLY_SPEC.md. Re-read it before every stage.

PRODUCT
A voice-first personal AI assistant built around one animated orb. Not a generic chatbot, tool collection or learning app.
- Orb shows idle, listening, thinking, speaking and acting states.
- Premium, minimal Compose UI with smooth animation, light/dark themes and accessibility.
- Real multi-turn, streaming chat with history through the existing SHYLY gateway. Handle network, auth and cancel errors.
- Voice in English, Hindi and Nepali: speech-to-text, natural text-to-speech, interrupt, pause/resume/repeat, language selection, mic permission. Check what the phone supports and report gaps honestly.
- Actions: open apps and websites, dialer, alarms, translate, weather and web search (real providers only, keys kept on the server). Validate input, check permissions, confirm when needed, verify and report the real result.
- Memory: add, view, edit, delete one, delete all. Never save sensitive data silently.
- Original logo as an adaptive launcher icon, including a monochrome layer.

RULES
- Read the code before changing it. Keep the Kotlin/Compose architecture, Firebase auth, Room migrations, security protections and gateway contract.
- No fake data, hardcoded AI replies, placeholders or exposed secrets.
- Preserve my uncommitted files. Never use git reset --hard, git clean, git checkout -- ., git restore or force-push.
- Never push or merge to main. No releases or tags. Keep the repo private.
- Mark something COMPLETE only with proof (test output or device screenshot). Otherwise mark it UNVERIFIED.

INSTALL BUG
"App not installed as package conflicts with an existing package."
Check signing first: CI may be creating a new debug key on each run. If so, use one stable keystore stored in GitHub Secrets (never committed), give me its SHA-1/SHA-256 for Firebase, and check versionCode. Warn me before anything that erases app data.
The old logo may be from the old installed app, so also check the icon inside the new APK.

STAGES
1. Audit every feature as COMPLETE, PARTIAL, BROKEN, MISSING or UNVERIFIED in docs/AUDIT.md. No app code changes.
2. Fix install/signing, architecture and security.
3. Chat and voice.
4. Orb, UI and logo.
5. Memory and actions.
6. Unit, migration, permission, tool and gateway tests. Fix failures.
7. Install on my phone with adb and test every feature.
8. Run CI on the branch (update the workflow if needed). Upload APK, test reports and mapping.txt (if generated) as artifacts. Give me links, package ID, version, minSdk, targetSdk and certificate.

After each stage: commit and push to shyly-ai-completion, list changed files, test results and blockers, update AUDIT.md, then STOP and wait for me.

Start Stage 1 now.
