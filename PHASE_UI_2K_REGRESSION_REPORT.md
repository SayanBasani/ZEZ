# Phase UI-2K-R — Physical Device & Multiplayer Regression Report

**Date:** 2026-12-08  
**Branch:** `main`  
**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Baseline Commit:** `49bddb0` — *Phase UI-2K: Unified game selection, mode selection, and setup UX*

---

## 1. Devices Tested

| Role | Device ID / Model | Display | Installed Build | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **Physical Device (Device A)** | `10BE5P093A000F9` (`product:V2338i model:V2338`) | `1080×2408`, `440 dpi` | `com.zez.app` `versionCode=77` (`1.0.76`), release-signed (`signatures:[b05f25ac]`), updated `2026-12-08 09:41:05` | `adb install -r app-debug.apk` failed with `INSTALL_FAILED_UPDATE_INCOMPATIBLE` because the installed app is release-signed and uninstall/data-clear is prohibited; verified against the installed UI-2K release build (`Sayan Basani`). |
| **Emulator (Device B)** | `emulator-5556` (`sdk_gphone64_x86_64`) | `1080×2400`, `420 dpi` | `com.zez.app` `versionCode=77` (`1.0.76`), debug-signed (`signatures:[8616a4af]`) | Fresh `app-debug.apk` installed via `adb -s emulator-5556 install -r` (`Success`, logged in as `DevB`). |

---

## 2. Automated Verification

Command executed in `d:\Call Log Mannager\QuackyAndroid`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build result:** `BUILD SUCCESSFUL in 14s` (`42 actionable tasks: 42 up-to-date`)
- **Total tests passed:** **35 / 35** (`0` failures, `0` errors, `0` skipped) across 11 suites:
  - `GameSetupStateMachineTest`: `4`
  - `SnakesLaddersAnimationTest`: `5`
  - `TriangleChainBoardConfigTest`: `2`
  - `TriangleChainBotEngineTest`: `5`
  - `TriangleChainFeedbackEngineTest`: `4`
  - `TriangleChainLocalEngineTest`: `3`
  - `MusicRecommendationEngineTest`: `1`
  - `ColorStudioTest`: `2`
  - `SecureTokenStoreTest`: `1`
  - `TypographyPreferencesTest`: `3`
  - `ChatWallpaperThemeTest`: `5`
- **APK output path:** `QuackyAndroid/app/build/outputs/apk/debug/app-debug.apk`
- **Backend tests:** `NOT TESTED` (not executed locally during this mobile verification pass).

---

## 3. Setup Flow & Physical-Device Visual Checks (`10BE5P093A000F9` & `emulator-5556`)

| Check | Result | Evidence |
| :--- | :--- | :--- |
| Chat -> Attachment -> Games -> `GameSetupActivity` lobby | **PASS** | `reg_phys_03_attach.png`, `reg_phys_04_game_lobby.png`, `reg_emu_03_game_lobby.png` |
| Tic-Tac-Toe mode (`Play with Friend` + honest unavailable Bot/local note) | **PASS** | `reg_phys_05_ttt_mode.png` |
| Snakes & Ladders mode (`Play with Friend` + honest unavailable Bot/local note) | **PASS** | `reg_phys_06_snake_mode.png` |
| Triangle Chain mode (`Play with Friend` + `Play with Bot`) & game-switch isolation | **PASS** | `reg_phys_07_tc_mode.png` |
| Triangle Chain Board Size (`61 Pegs` / `37 Pegs`) & Difficulty (`Easy` / `Medium` / `High`) | **PASS** | `reg_phys_08_tc_board.png`, `reg_phys_09_tc_difficulty_restored.png` |
| Activity backgrounding & restoration (preserves `Compact Board (37 Pegs)`) | **PASS** | `reg_phys_09_tc_difficulty_restored.png` |
| Rapid triple-tap on `Start Bot Match` (single `TriangleChainActivity` in `dumpsys activity activities`) | **PASS** | `reg_phys_10_tc_bot_match.png` |
| Physical-device layout (no status/nav bar overlap, no text clipping, clean card touch areas) | **PASS** | `reg_phys_04_game_lobby.png` – `reg_phys_10_tc_bot_match.png` |
| `Cancel` / `Back` return to `ChatActivity` | **PASS** | `reg_emu_04_cancel_returned.png`, `reg_mp_15_phys_chat_returned.png` |
| Landscape rotation recreation | **NOT TESTED** | `GameSetupActivity` is portrait-locked (`screenOrientation="portrait"`). |

---

## 4. Two-Device Multiplayer Regression (`10BE5P093A000F9` vs `emulator-5556`)

| Step | Action & Observation | Result | Evidence |
| :--- | :--- | :--- | :--- |
| 1 | `10BE5P093A000F9` (`Sayan Basani`) selects `Triangle Chain` -> `Play with Friend` (`Online`) -> `Standard Board` -> `Send Challenge` | **PASS** | `reg_mp_02_challenge_sent.png` |
| 2 | `emulator-5556` (`DevB`) receives invitation card and taps `Accept Game` -> `ACCEPT` | **PASS** | `reg_mp_03_emu_challenge_received.png`, `reg_mp_04_phys_started.png`, `reg_mp_05_emu_started.png` |
| 3 | Move 1 (`Sayan Basani`, blue vertical 4-peg band) syncs to `emulator-5556` and flips turn indicator to `DevB (You)` | **PASS** | `reg_mp_06_phys_select_peg.png`, `reg_mp_07_phys_move1.png`, `reg_mp_08_emu_move1_sync.png` |
| 4 | Move 2 (`DevB`, red diagonal 4-peg band) syncs to `10BE5P093A000F9` and flips turn indicator to `Sayan Basani (You)` | **PASS** | `reg_mp_09_emu_select_peg.png`, `reg_mp_10_emu_move2.png`, `reg_mp_11_phys_move2_sync.png` |
| 5 | `DevB` taps `Exit` -> `RESIGN & EXIT`; `10BE5P093A000F9` displays `WINNER — You Won! Match ended by resignation.` | **PASS** | `reg_mp_12_emu_resign_dialog.png`, `reg_mp_13_phys_win.png` |
| 6 | Both devices return cleanly to `ChatActivity`; chat shows resignation summary | **PASS** | `reg_mp_14_emu_chat_returned.png`, `reg_mp_15_phys_chat_returned.png` |
| 7 | Tic-Tac-Toe challenge sent from `GameSetupActivity` on `10BE5P093A000F9` and received on `emulator-5556` | **PASS** | `reg_mp_16_ttt_phys_sent.png`, `reg_mp_17_ttt_emu_received.png` |
| 8 | Live match reconnect/re-entry & full Tic-Tac-Toe / Snakes & Ladders move-by-move rounds | **NOT TESTED** | Not executed in this pass. |

---

## 5. Defects Found & Fixes Made

- **Defects found:** None in `GameSetupActivity`, `GameSetupStateMachine`, or Triangle Chain multiplayer synchronization.
- **Code changes made:** None (verification-only pass).

---

## 6. Evidence Paths

All regression screenshots captured in this run are stored under:
- `QuackyAndroid/phase-ui-2k-regression-evidence/reg_phys_01_home.png` through `reg_phys_10_tc_bot_match.png`
- `QuackyAndroid/phase-ui-2k-regression-evidence/reg_emu_01_home.png` through `reg_emu_04_cancel_returned.png`
- `QuackyAndroid/phase-ui-2k-regression-evidence/reg_mp_01_check.png` through `reg_mp_17_ttt_emu_received.png`

---

## 7. Explicit `NOT TESTED` & `BLOCKED` Items

- **NOT TESTED:**
  - Debug-signed APK installation on `10BE5P093A000F9` (blocked from overwrite without uninstall due to release signature `b05f25ac`; tested against installed release-signed UI-2K build instead).
  - Landscape rotation on `GameSetupActivity` (portrait-locked in `AndroidManifest.xml`).
  - Live match mid-game reconnect/re-entry, and full move-by-move Snakes & Ladders / Tic-Tac-Toe rounds.
  - Local backend test suite execution.
- **BLOCKED:** None.

---

## 8. Constraints & Release Status

- `versionCode` (`77`) and `versionName` (`1.0.76`) unchanged.
- Signing configuration, keys, backend, and database schemas untouched.
- **OTA release:** `NOT PUBLISHED`
