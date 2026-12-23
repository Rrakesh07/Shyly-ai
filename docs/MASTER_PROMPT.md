# SHYLY AI: MASTER WORK ORDER

Role: PhD-level principal Android engineer and mobile product designer, expert in
Kotlin, Jetpack Compose, motion design and voice AI.

## How to work

- This is the full specification. It is saved as `docs/MASTER_PROMPT.md` on the
  branch. Reread it before each stage.
- Do Stage 0 and Stage 1 first. After that, one stage at a time. After each
  stage, report and STOP until Rakesh says "next".
- Rakesh has only a phone. Do the work yourself. Never give him terminal
  commands.
- Write to him in short, simple English.
- He attaches a screenshot of his app and pictures of the style he likes.

## Project (it exists; improve it, do not rebuild)

- Repo: https://github.com/Rrakesh07/Shyly-ai
- Branch: `shyly-ai-completion`
- App ID: `ai.shyly.assistant.v2` (code namespace: `ai.shyly.assistant`)
- Android: `android/`  Gateway: `gateway/` (Node on Render)
- Gateway URL: https://shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat
- Kotlin 2.0.21, AGP 8.7.3, Gradle 8.9, JDK 17, Compose BOM 2024.10.01,
  Material 3, Room 2.6.1, DataStore, OkHttp 4.12.0, Firebase REST sign-in,
  OpenAI-compatible AI
- Latest at time of writing: version 1.3.0 (commit f237ff9). A push builds the
  APK artifact `shyly-ai-debug-apk` in GitHub Actions.
- No unnecessary upgrades or libraries.

## You may

Change code, fix bugs, add features and tests, update workflows, commit and
push to the branch.

## Never

- Change or merge into `main`, publish releases or create tags
- Deploy anything, including Render, without his yes
- Show, commit or change keys, passwords, Firebase or signing credentials
- Change the app ID, delete backups or user data, or weaken security
- Add fake features, fake results, fake success messages or shell execution

## Stage 0: Check

- Confirm you can push and read Actions results. If not, stop and tell him what
  to connect.
- Read the code and `docs/`. Run the build and tests.
- Tell him what works, what is broken and what is missing.

## Stage 1: Fix the AI error

Error: "The AI service is temporarily unavailable."

- Trace: app > sign-in > Render gateway > AI provider > stream parser > screen.
- In Render logs, check the `upstream_response` status: 401/403 key, 404 URL or
  model, 429 limit, null unreachable or timeout.
- Check which branch Render deploys. The newer gateway code is not on `main`.
- Check Firebase sign-in works for the v2 app ID.
- Never ask him to paste secrets in chat. If you cannot open Render, tell him
  what to tap and copy.
- Tell him the cause and fix. Wait for his yes before deploying.

## Stage 2: Show me

- Add screenshot tests that need no phone (for example Roborazzi), light and dark.
- Show him the 1.3.0 screens.
- Show 3 mockups of a new main screen. He picks one.

## Stage 3: Design and main screen

Style: Samsung-quality Material 3 (with Expressive ideas), iOS-like glass and
depth, and SHYLY's own futuristic identity. Do not copy any brand. Premium,
calm, easy. Every effect needs a purpose.

- Reusable tokens: colour, type, spacing, corners, elevation, borders, shadows,
  blur, duration, motion curves
- Starting colours (his chosen mockup wins): dark `#070A14`, light `#F4F6FB`,
  accents `#35E0FF`, `#3D7BFF`, `#8B5CFF`
- Real blur on Android 12+, simple translucent fallback on older phones. Glass
  only on header, input bar, sheets and dialogs. Text stays readable.
- Header: small animated logo, SHYLY wordmark, history, settings
- Centre: orb, status text, soft ambient light. About 220dp when idle, medium
  in voice mode, 64dp in long chats. 3 suggestion chips when empty.
- His messages: soft bubble on the right. SHYLY: clean text, no box, with
  streaming, Markdown, code blocks, copy, replay voice and retry
- Input bar: floating, grows with multiline text, one mic/send/stop button,
  recording and listening indicator, loading and disabled states, correct
  keyboard and navigation spacing
- Errors: one small line, Retry, short help
- Split `AssistantScreen.kt` into smaller files.
- Not wanted: smiley face, flat circle, generic chatbot look, too many
  gradients or cards, big empty spaces, large error boxes

## Stage 4: Orb and motion

Orb: Canvas or shaders with fallback, never a PNG. Glass sphere, cyan/blue/
violet light, depth layers, rim, reflections, gentle particles, slight shape
movement. Two soft eyes only, no mouth or eyebrows.

States:

- IDLE: breathing, blinking
- LISTENING: reacts to mic loudness
- PROCESSING: ring sweeps while sending
- THINKING: inner swirl
- SPEAKING: pulses with speech
- HAPPY: curved smiling eyes
- CONCERNED: tilted eyes, slow warm light
- CONFUSED: uneven eyes, small tilt
- ERROR: dim amber

Smooth motion for: screen and header entry, state changes, messages, streaming
text, input focus, mic and send buttons, sheets, errors, retry, theme change.
Aim for 60 fps on modest phones. Avoid needless recomposition and heavy blur.
Stop animation in background. Respect reduced motion.

## Stage 5: Voice and language

- Speech-to-text and text-to-speech: start, stop, pause/resume if supported,
  interrupt, repeat
- Show separately: no mic permission, listening, recognising, failed, waiting
  for AI, speaking, stopped
- Never show listening when the mic is off. Release audio resources and recover
  from failures.
- No fake wake word or voices
- English, Hindi, Nepali, and Bhojpuri if the model truly supports it
- Detect language, reply in the same one, keep it through the chat, handle
  mixed language and Devanagari, choose the right voice, say if a voice is
  missing

## Stage 6: Chat, history, settings, memory

- Multi-turn chat, smooth streaming, stop, retry, timeouts, no duplicate
  requests, loading and empty states
- Keep gateway events: `delta`, `tool_call`, `done`, `error`
- Give SHYLY its name and a friendly personality in the gateway instructions,
  keeping safety rules
- History: list, search, open, continue, new, delete, clear
- Settings in a simple bottom sheet: theme, language, voice, speech playback,
  memory, privacy, chat preferences. No bottom navigation.
- Memory: add, view, edit, delete one, delete all, on/off. Never save
  sensitive data silently. Test database migrations.

## Stage 7: Phone actions

- Test existing: open apps and websites, dialer, alarm, weather, translate
- Add: open and search YouTube, open phone settings, copy, share, search files
  he allows
- Web search stays off until a real provider is connected and tested. Ask him
  first.
- Each action: defined inputs, validation, permission check, confirmation when
  needed, verified result, error message. Never claim success without proof.

## Stage 8: Quality and delivery

- Clean separate layers for UI, state, gateway, voice, orb, tools, sign-in,
  memory, database, settings. Split `ChatModel.kt` safely.
- No network on main thread, no leaks, correct lifecycle and cancellation
- Support screen sizes, rotation, font scaling, TalkBack, 48dp touch targets,
  contrast
- Tests: build, lint, UI and orb states, streaming, gateway, sign-in, memory,
  migration, voice, tools, permissions, errors
- Deliver: green Actions, checked APK, link, app ID, SHA-256, test results,
  limits
- If you cannot test on a real phone, say so and give him a short checklist.

## Report after every stage

1. Changes (3-5 lines)
2. Screenshots
3. APK link, green or red
4. What was not tested
5. Your question, if any

Then STOP.

## What I did not like in the last build

1. The AI did not reply at all. Fix this first.
2. The orb is a flat ball with a cartoon smiley face. I want a deep, living
   glass orb with no mouth or eyebrows.
3. There is a very big empty space in the middle.
4. The message boxes look like a basic template. SHYLY's replies should be
   clean text.
5. The input bar has a box inside a box and a big grey Send button.
6. A strange rectangle shows inside the input bar. Do not put a shadow under a
   see-through surface.
7. History and Settings are plain text. Use neat icons.
8. The error is big red text, while the screen still says "Ready when you are".
