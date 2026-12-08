# Phase UI-2O — Triangle Chain Audio, Turn Pacing & Active Player Feedback Report

**Date:** 2026-12-08  
**Branch:** `main`  
**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Baseline Commit:** `85b87a9`

---

## 1. Files Changed / Added

- `QuackyAndroid/app/src/main/res/raw/tc_sfx_band_place.wav` *(new)* — Original synthesized rubber-band snap (`~85ms`)
- `QuackyAndroid/app/src/main/res/raw/tc_sfx_token_launch.wav` *(new)* — Original synthesized upward launch chirp (`~110ms`)
- `QuackyAndroid/app/src/main/res/raw/tc_sfx_token_land.wav` *(new)* — Original synthesized marimba landing plink (`~140ms`)
- `QuackyAndroid/app/src/main/res/raw/tc_sfx_combo_duo.wav` *(new)* — Original 2-note major chime (`~280ms`)
- `QuackyAndroid/app/src/main/res/raw/tc_sfx_combo_trio.wav` *(new)* — Original 3-note major triad (`~360ms`)
- `QuackyAndroid/app/src/main/res/raw/tc_sfx_combo_triango.wav` *(new)* — Original 4-note arpeggio (`~520ms`)
- `QuackyAndroid/app/src/main/res/raw/tc_sfx_victory.wav` *(new)* — Original celebratory major-9th fanfare (`~680ms`)
- `QuackyAndroid/app/src/main/res/raw/tc_bgm_marimba_loop.wav` *(new)* — Original `8.0s` `120 BPM` marimba loop (`22.05kHz` mono)
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainAudioManager.java` — Replaced `ToneGenerator` with preloaded `SoundPool` (`USAGE_GAME`), async `TextToSpeech` (`"Duo"`, `"Trio"`, `"Triango"`) with BGM ducking, optional looping `MediaPlayer` BGM (default OFF), and independent persisted `SFX`/`Voice`/`Music` preferences.
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainTokenTrayView.java` — Added `setActiveTurn(boolean)` smooth rim glow (`ValueAnimator`, `1100ms` reverse, `ANIMATOR_DURATION_SCALE` respected, quieter inactive tray).
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainActivity.java` — Wired 3-toggle audio dialog (`btn_tc_sound`), token launch/land/combo audio cues, `onResume()`/`onPause()`/`onDestroy()` audio & glow lifecycle, active tray glow updates, and refined Bot pacing (`BOT_THINK_NORMAL_MS = 1250L`, `BOT_THINK_AFTER_CLAIM_MS = 1400L`).
- `QuackyAndroid/app/src/test/java/com/zez/app/games/trianglechain/TriangleChainAudioManagerTest.java` *(new)* — Unit tests for defaults, independent toggle policies, and lifecycle/silent-ringer guards.

---

## 2. Reference Audio Analysis

Reference recording located at: `C:/Users/sayan/.gemini/antigravity/brain/97278b46-9257-4d65-9637-46e468489916/.user_uploaded/media_1796723835051_e9b791a5.mp4` (`triango_game_schreen_record.mp4`); extracted track at `scratch/triango_audio.mp3`.

| Event | Approx. Ref Timestamp | Sound Characteristics | Implementation |
| :--- | :--- | :--- | :--- |
| **Background Music** | `00:00` – `01:01` | Gentle marimba/synth loop | Original `tc_bgm_marimba_loop.wav` via `MediaPlayer` (default OFF) |
| **Band Placement** | `00:00.5`, `00:01.4`, `00:07.2` | Crisp rubber-band snap | `tc_sfx_band_place.wav` via `SoundPool` |
| **Token Launch / Land** | `00:04.2`, `00:12.0` | Ascending plink/chime | `tc_sfx_token_launch.wav` + `tc_sfx_token_land.wav` via `SoundPool` |
| **DUO** | `00:12.0`, `00:19.2` | Chime + spoken `"Duo!"` | `tc_sfx_combo_duo.wav` + `TextToSpeech.speak("Duo")` |
| **TRIO** | `00:33.2`, `00:37.2` | Chime + spoken `"Trio!"` | `tc_sfx_combo_trio.wav` + `TextToSpeech.speak("Trio")` |
| **TRIANGO & Victory** | `00:57.1`, `00:58.6` | Fanfare chord + `"Triango!"` | `tc_sfx_combo_triango.wav` + `tc_sfx_victory.wav` + `TextToSpeech.speak("Triango")` |

---

## 3. Audio Implementation, TTS & Lifecycle

- **`SoundPool`:** Uses `AudioAttributes.USAGE_GAME`, `maxStreams = 5`, `OnLoadCompleteListener` (`loadedSampleIds` guard prevents playing unloaded sounds), and `45ms` per-sample deduplication.
- **`TextToSpeech`:** Async initialization (`Locale.US`), `450ms` speech deduplication, BGM volume ducking (`0.24f -> 0.08f` for `850ms`), and graceful fallback if TTS is unavailable.
- **Preferences (`zez_tc_audio_prefs`):** `tc_sound_enabled` (default `true`), `tc_voice_enabled` (default `true`), `tc_music_enabled` (default `false`).
- **Lifecycle:** `onActivityResumed()` / `onActivityPaused()` / `release()` pause/stop `MediaPlayer`, `TextToSpeech`, and `SoundPool` cleanly. Verified via `dumpsys audio` on `emulator-5556` (`MediaPlayer` `state:started` while BGM ON, zero `state:started` players after exit).

---

## 4. Bot Timing Before / After & Active Tray Glow

- **Bot Pacing:** Increased from `1050ms` / `1150ms` to `BOT_THINK_NORMAL_MS = 1250L` and `BOT_THINK_AFTER_CLAIM_MS = 1400L` (always starting **after** human token-flight finishes), aligning with the `~1.1–1.4s` reference rhythm while keeping Easy/Medium/High AI algorithms unchanged and multiplayer untouched.
- **Active Tray Glow:** `TriangleChainTokenTrayView.setActiveTurn(boolean)` animates a soft outer rim glow (`alpha 55..135` in Cyan/Coral) and bright `2.2dp` border on the active player's tray, while keeping the inactive tray quieter (`alpha 95`, `1.4dp`). Verified live on `emulator-5556` for both Player 1 (`01_p1_tray_glow_and_initial.png`) and Player 2 (`04_p2_tray_glow_bot_thinking.png`).

---

## 5. Tests & Build Results

Command executed in `d:\Call Log Mannager\QuackyAndroid`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build result:** `BUILD SUCCESSFUL in 15s`
- **Unit tests:** **42 / 42 passed**, `0` failures, `0` errors, `0` skipped across 13 suites (`TriangleChainAudioManagerTest`: `3` passed).

---

## 6. Emulator & Physical-Device Verification

- **`emulator-5556`:** **PASS** for UI, audio settings defaults/toggles (`02_audio_settings_dialog.png`, `03_music_enabled_dialog.png`), `dumpsys audio` verification of `SoundPool` (`USAGE_GAME`) & `MediaPlayer` (`state:started`, `22050Hz`), active tray glow switching (`01_p1_tray_glow_and_initial.png`, `04_p2_tray_glow_bot_thinking.png`), and clean audio stop on Exit (`05_exit_audio_stopped.png`).
- **Physical Device (`10BE5P093A000F9`) & Speaker Listening:** **NOT TESTED** — Physical device remains on release-signed package `b05f25ac`; audible speaker output was not listened to on physical hardware.

---

## 7. Explicit `NOT TESTED` Items

- Physical-device (`10BE5P093A000F9`) installation and speaker listening of SFX, TTS `"Duo"`/`"Trio"`/`"Triango"`, and marimba BGM.
- Live peak-frame `TRIO` (`+3`) audio+visual trigger in this phase.

---

## 8. Git Commit & Push Status

- Committed and pushed all UI-2O source changes, 8 WAV assets, `TriangleChainAudioManagerTest.java`, `graphify-out/`, `PHASE_UI_2O_AUDIO_PACING_AND_TRAY_FEEDBACK_REPORT.md`, and `QuackyAndroid/phase-ui-2o-evidence/` to `origin/main`.
