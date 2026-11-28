# Sidekick — Screen-Aware Android AI Assistant

**Sidekick** is a Kotlin + Jetpack Compose Android app (min SDK 26, target SDK 35) that floats over any app (WhatsApp, Facebook, games, browsers, system settings) and provides instant, context-aware help powered by the multimodal Gemini API.

---

## Features (MVP)

- **Floating Overlay Bubble (`SYSTEM_ALERT_WINDOW` / `TYPE_APPLICATION_OVERLAY`)**
  - Draggable across the screen, snaps smoothly to the left or right edge, and remembers its position across rotations and restarts.
  - Fades to 50% opacity when idle and wakes to 100% on touch.
  - Automatically hides when an app on your **"Don't use in these apps"** privacy list (banking apps, password managers) is open.
- **Full-Screen Capture (`MediaProjection`)**
  - Hides the bubble/panel for ~150ms before capturing so Sidekick never appears in the screenshot.
  - Screenshots stay **in memory only** and are never written to disk.
  - Detects `FLAG_SECURE` black frames and tells you: `"This app doesn't allow screen capture."`
  - Handles `MediaProjection.Callback.onStop()` with a **"Tap to reconnect"** prompt that seamlessly re-requests permission.
  - Onboarding includes a visual preview of the Android 14+ capture dialog guiding you to select **"Entire screen"** instead of "A single app".
- **Adaptive Two-Step AI Flow**
  1. **DETECT**: Sends the screenshot (+ optional foreground app hint) to Gemini in JSON-only mode: `{"context": "...", "user_goal": "...", "confidence": 0.0-1.0}`.
  2. **HELP**: Routes to the matching plug-in `Skill` (falling back to `GeneralSkill` if `confidence < 0.6` or no skill matches). Typing a question overrides the detected goal.
  - Concise answer style: one-line headline answer first, then at most 3 short steps.
- **5-Turn Conversation Memory**
  - Ask follow-ups like `"why?"` or `"what next?"` without taking a new screenshot, or tap **"Refresh screen"** to capture a fresh frame.
- **Privacy & Reliability**
  - Gemini API key stored in `EncryptedSharedPreferences`.
  - Foreground service declares both `mediaProjection` and `specialUse` types, requests `POST_NOTIFICATIONS`, requests battery-optimization exemption, and includes a **"Stop Sidekick"** button right in the notification.

---

## Project Structure

```text
Sidekick/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── resources/META-INF/services/com.sidekick.app.skills.Skill
│   └── java/com/sidekick/app/
│       ├── MainActivity.kt                      # Onboarding, Home, Settings navigation & permission launchers
│       ├── ScreenCapturePermissionActivity.kt   # Transparent activity for "Tap to reconnect"
│       ├── SidekickApplication.kt               # App-scoped singletons
│       ├── ai/                                  # Gemini REST client, JSON parser, DETECT -> HELP orchestrator
│       ├── awareness/                           # Optional UsageStats foreground app detector + app hints
│       ├── capture/                             # MediaProjection manager, black-frame detector, in-memory payload
│       ├── data/                                # EncryptedSharedPreferences, preferences, blocklist, 5-turn memory
│       ├── overlay/                             # Floating bubble, Compose panel, WindowManager controller
│       ├── service/                             # SidekickOverlayService (foreground service)
│       ├── skills/                              # Plug-in Skill interface, ServiceLoader SkillRegistry, 5 built-in skills
│       ├── ui/                                  # Compose screens (Onboarding + Android 14 mockup, Home, Settings)
│       └── util/                                # Permission & network helpers
└── app/src/test/java/com/sidekick/app/          # JVM unit tests
```

---

## Setup & Build

### Prerequisites
- Android Studio Ladybug+ (or Gradle 8.8 + JDK 17/21 + Android SDK 35)
- A Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey)

### Build from CLI
```bash
cd Sidekick
gradle assembleDebug
gradle testDebugUnitTest
```
The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

### Install on a Device
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### First-Run Setup on Device
1. Open **Sidekick** and complete the onboarding steps:
   - Allow **Display over other apps**
   - Allow **Notifications**
   - Enable **Screen capture** — on Android 14+, make sure **"Entire screen"** is selected in the system dialog
   - (Recommended) Allow **Battery optimization exemption**
   - (Optional) Grant **Usage Access** for foreground app hints (WhatsApp, Messenger, Facebook, Instagram) and auto-hiding in banking/password apps
2. Open **Settings** (gear icon) and paste your **Gemini API key** (stored in `EncryptedSharedPreferences`).
3. Tap **Start Sidekick** and switch to any app. Tap the floating bubble whenever you need help!

---

## How to Add a New Skill

Sidekick uses a plug-in `Skill` interface auto-discovered by `SkillRegistry` via Java `ServiceLoader`.

### 1. Create a class implementing `Skill`
Create a new file in `app/src/main/java/com/sidekick/app/skills/`, for example `ShoppingSkill.kt`:

```kotlin
package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

class ShoppingSkill : Skill {
    override val id: String = "shopping"
    override val displayName: String = "Shopping"
    override val priority: Int = 25 // lower runs earlier; GeneralSkill is Int.MAX_VALUE

    override fun matches(context: SkillContext): Boolean {
        return context.normalizedContext == "shopping"
    }

    override fun buildPrompt(question: String?, screenshot: ScreenshotData?): String {
        val focus = question?.takeIf { it.isNotBlank() }
            ?: "Compare the product or deal on screen and spot any hidden costs or red flags."
        return """
            Skill: Smart Shopping Helper
            $focus
            - Give a one-line verdict first (buy, compare, or watch out).
            - Follow with at most 3 short bullet points (price/value, specs, or red flags).
        """.trimIndent()
    }
}
```

### 2. Register it for auto-loading
Add the fully-qualified class name to:
```text
app/src/main/resources/META-INF/services/com.sidekick.app.skills.Skill
```
For example:
```text
com.sidekick.app.skills.GamesSkill
com.sidekick.app.skills.MessagingSkill
com.sidekick.app.skills.FormsSkill
com.sidekick.app.skills.SettingsHelpSkill
com.sidekick.app.skills.ShoppingSkill
com.sidekick.app.skills.GeneralSkill
```

That's it — `SkillRegistry` automatically discovers and loads it on startup, and it will appear in the **Loaded Skills** section of Settings and Home.

---

## Digimon Alysion Skill

Sidekick ships with a dedicated **`DigimonAlysionSkill`** (`priority = 1`, which wins over `GamesSkill` at `10` and `GeneralSkill` at `Int.MAX_VALUE`). It automatically activates whenever a Digimon card battle is detected (memory gauge, security stack, breeding area, Digimon cards, or app package).

- **Full Rules Awareness**: Encodes deck limits, win condition, turn phases (`Unsuspend -> Draw -> Breeding -> Main`), Breeding options, Level 3+ battle area rule, same-turn attacks, color/level Digivolve rules, shared Memory Gauge math, DP battle outcomes, and Security checks.
- **No Invented Effects**: Reads card name, level, color, cost, DP, and effect text directly from the screenshot. If text is too small to read, it asks you to open the card detail view and tap **Refresh screen**.
- **Coach vs. Practice Mode (toggle in the overlay panel)**:
  - **Coach**: Recommends the best single play for the current phase, up to 3 ordered steps, where the memory gauge ends up, `"Don't play: ..."`, risky-play warnings with safer alternatives, and on-screen highlights for the card to play / Digimon to attack with.
  - **Practice**: First asks `"What would you play?"` and waits for your typed answer, then compares it with the best play in 2 sentences.
- **Follow-ups (`"why?"`)**: Explains using memory math, security count/risk, and DP comparisons.

---

## Highlight Overlay ("Point to it")

All skills return structured JSON (`headline`, `steps`, `highlights`, `position_hint`) with normalized `box_2d` (`0..1000`) coordinates.

- **Pass-Through Full-Screen Overlay**: Drawn in a separate `TYPE_APPLICATION_OVERLAY` window with `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE` so your taps go straight to the app underneath. Sidekick only points — you tap the card yourself.
- **Accurate Coordinate Mapping**: `HighlightCoordinateMapper` converts `box_2d` using the exact screenshot dimensions, physical display bounds, and status bar / navigation bar / display cutout offsets, padding each ring ~8% larger than the detected box with a pulsing glow, numbered badge (`1`, `2`, `3`), and short label.
- **Safe Fallbacks**: Invalid or off-screen boxes are skipped automatically and the panel displays `position_hint` instead. Invalid JSON falls back cleanly to raw text.
- **Lifecycle & Capture Hygiene**:
  - Auto-dismisses after **8 seconds** or immediately when you tap **Clear highlights** in the panel.
  - Both the floating bubble **and** the highlight overlay are hidden for ~150ms before every screen capture so neither appears in screenshots.
  - Follow-up questions (`"why?"`) do not redraw highlights unless you tap **Refresh screen**.
- **Settings**: Toggle **Show highlights** on/off and choose your **Highlight ring color** in **Settings**.

---

## Self-Updates & Publishing an Update

Sidekick checks `https://api.github.com/repos/{owner}/{repo}/releases/latest` (unauthenticated — **never** embed a GitHub token in the app) on app launch, every 24 hours via `WorkManager`, and on demand via **Settings → About & Updates → Check for updates**.

### How to Publish a New Update
1. **Bump the version** in `app/build.gradle.kts`:
   - Increment `versionCode` (e.g., `1` → `2`)
   - Increment `versionName` (e.g., `"1.0.0"` → `"1.1.0"`)
2. **Build a signed release APK** using the **same** release keystore (stored outside the repo):
   ```bash
   export SIDEKICK_KEYSTORE_PROPERTIES=/path/to/keystore.properties
   gradle assembleRelease
   cp app/build/outputs/apk/release/app-release.apk sidekick.apk
   sha256sum sidekick.apk > sidekick.apk.sha256
   ```
   *(Every future release must be signed with the exact same keystore so Android allows seamless in-place updates.)*
3. **Create a GitHub Release** tagged `vX.Y.Z` (e.g. `v1.1.0`) with clear release notes and attach `sidekick.apk` (plus the optional `sidekick.apk.sha256`):
   ```bash
   gh release create v1.1.0 sidekick.apk sidekick.apk.sha256 \
     --title "Sidekick v1.1.0" \
     --notes "Describe what changed in this release."
   ```
4. Users will automatically see the update pop-up (or background notification) and can install in place; on first launch after updating, Sidekick shows a **What's new** dialog and a **"Sidekick updated. Tap to reconnect"** notification.

---

## Phase 2 Roadmap (Next Steps)

- **Chess Skill (`chess`)**: Use Gemini Vision to extract the board state into FEN, run a bundled Stockfish binary (NDK/UCI) for the true best move, and highlight the suggested move in the overlay panel.
- **Voice Input**: Add a mic button in `AssistantPanelContent` using `SpeechRecognizer` so you can ask questions hands-free.
- **Preferences Memory**: Persist lightweight user preferences (tone per contact/app, favorite games, language) for even sharper proactive help.
