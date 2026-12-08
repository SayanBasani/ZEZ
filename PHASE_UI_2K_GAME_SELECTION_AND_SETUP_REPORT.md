# Phase UI-2K — Unified Game Selection, Mode Selection & Setup UX Report

**Date:** 2026-12-08  
**Branch:** `main`  
**App:** `QuackyAndroid` (`com.zez.app`)  
**Baseline:** Phase UI-2J (`14f86ea`)

---

## 1. Executive Summary

Phase UI-2K replaces the fragmented `AlertDialog` game-launch sequence in `ChatActivity` with a dedicated, multi-step setup flow in `GameSetupActivity` backed by a pure-Java `GameSetupStateMachine`. Users now move coherently through:

1. **Game Lobby** (`Triangle Chain`, `Tic-Tac-Toe`, `Snakes & Ladders`)
2. **Play Mode** (`Play with Friend`, and `Play with Bot` for Triangle Chain)
3. **Board Size** (`Standard Board (61 Pegs)` / `Compact Board (37 Pegs)` for Triangle Chain)
4. **Bot Difficulty** (`Easy`, `Medium`, `High` for Triangle Chain Bot mode)

All 35 unit tests (`GameSetupStateMachineTest` + existing suites) pass, the debug APK builds cleanly, and 10 live screenshots on `emulator-5556` verify the setup flow end-to-end.

---

## 2. Game Capabilities Verified

| Game | Supported Modes | Configuration Options | Honest Capability Handling | Status |
| :--- | :--- | :--- | :--- | :--- |
| **Triangle Chain** | `Play with Friend` (`MULTIPLAYER`), `Play with Bot` (`BOT`) | Board size: `Standard Board (61 Pegs)` (`STANDARD_61`), `Compact Board (37 Pegs)` (`COMPACT_37`); Bot difficulty: `Easy`, `Medium`, `High` | Both modes available; Bot works independently of peer presence | **PASS** |
| **Tic-Tac-Toe** | `Play with Friend` (`MULTIPLAYER`) only | `3×3` live grid | `Play with Bot` card hidden; displays explicit notice that single-player AI Bot and local 2-player modes are not yet available | **PASS** |
| **Snakes & Ladders** | `Play with Friend` (`MULTIPLAYER`) only | `10×10` live board + dice | `Play with Bot` card hidden; displays explicit notice that single-player AI Bot and local 2-player modes are not yet available | **PASS** |

---

## 3. Architecture & Modified Files

- `QuackyAndroid/app/src/main/java/com/zez/app/games/GameSetupStateMachine.java` — Pure-Java state machine managing `GameType`, `PlayMode`, `SetupStep`, `PresenceState`, `FriendLaunchOutcome`, back navigation, game-switch state reset, unsupported-mode guards, `acquireLaunchLock()`/`releaseLaunchLock()`, and `restoreState(...)`.
- `QuackyAndroid/app/src/main/java/com/zez/app/games/GameSetupActivity.java` — Unified portrait setup Activity with `onSaveInstanceState`, presence badge rendering (`Online` / `Offline` / `Unavailable`), visual selectable cards, and launch of `TriangleChainActivity` (BOT) or result return (`ACTION_START_MULTIPLAYER` / `ACTION_RETRY_PRESENCE`) to `ChatActivity`.
- `QuackyAndroid/app/src/main/res/layout/activity_game_setup.xml` — Dark `#111624` multi-step setup layout (`step_game_lobby`, `step_mode_select`, `step_board_select`, `step_difficulty_select`, `btn_setup_back`, `btn_setup_cancel`, `tv_setup_step_badge`).
- `QuackyAndroid/app/src/main/AndroidManifest.xml` — Registered `.games.GameSetupActivity` (`screenOrientation="portrait"`, `theme="@style/Theme.Zez"`).
- `QuackyAndroid/app/src/main/java/com/zez/app/ChatActivity.java` — Registered `gameSetupLauncher` and updated `showGamesPickerDialog()` to launch `GameSetupActivity` with `EXTRA_PRESENCE_STATE`; preserved `startNewTicTacToeMatch`, `startNewSnakesLaddersChallenge`, `startNewTriangleChainChallenge`, and invite open handlers.
- `QuackyAndroid/app/src/test/java/com/zez/app/games/GameSetupStateMachineTest.java` — Unit tests covering bot flow, back navigation, state preservation, multiplayer presence outcomes, unsupported mode rejection, game-switch reset, launch lock, and `restoreState`.

---

## 4. State Machine & Navigation Behavior

| Check | Behavior | Status |
| :--- | :--- | :--- |
| Bot flow (Triangle Chain) | `GAME_LOBBY` -> `MODE_SELECT` -> `BOARD_SIZE` -> `DIFFICULTY` -> `TriangleChainActivity` | **PASS** |
| Friend flow (Triangle Chain) | `GAME_LOBBY` -> `MODE_SELECT` -> `BOARD_SIZE` -> `ACTION_START_MULTIPLAYER` | **PASS** |
| Friend flow (Tic-Tac-Toe / Snakes & Ladders) | `GAME_LOBBY` -> `MODE_SELECT` -> `ACTION_START_MULTIPLAYER` (skips board/difficulty) | **PASS** |
| Back & Cancel | Step-by-step back preserves previous selections; switching games resets prior selections; Cancel returns cleanly to `ChatActivity` | **PASS** |
| Double-tap launch guard | `acquireLaunchLock()` prevents duplicate launches; `releaseLaunchLock()` resets on resume/cancel | **PASS** |
| Presence handling | `ONLINE` launches challenge; `CONFIRMED_OFFLINE` / `UNAVAILABLE` surfaces offline status without blocking `Play with Bot` | **PASS** |

---

## 5. Build & Unit Test Results

Command executed in `d:\Call Log Mannager\QuackyAndroid`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build result:** `BUILD SUCCESSFUL in 19s` (`42 actionable tasks: 42 up-to-date`)
- **Unit tests:** **35 / 35 passed**, `0` skipped, `0` failures, `0` errors across 11 suites:
  - `GameSetupStateMachineTest`: `4` passed
  - `SnakesLaddersAnimationTest`: `5` passed
  - `TriangleChainBoardConfigTest`: `2` passed
  - `TriangleChainBotEngineTest`: `5` passed
  - `TriangleChainFeedbackEngineTest`: `4` passed
  - `TriangleChainLocalEngineTest`: `3` passed
  - `MusicRecommendationEngineTest`: `1` passed
  - `ColorStudioTest`: `2` passed
  - `SecureTokenStoreTest`: `1` passed
  - `TypographyPreferencesTest`: `3` passed
  - `ChatWallpaperThemeTest`: `5` passed

---

## 6. Live Emulator Verification & Visual Evidence (`emulator-5556`)

All 10 screenshots in `QuackyAndroid/phase-ui-2k-evidence/` were captured on `emulator-5556` and visually inspected:

| Screenshot | Screen / Flow Verified | Status |
| :--- | :--- | :--- |
| `01_game_lobby.png` | Step 1 Game Lobby (Triangle Chain, Tic-Tac-Toe, Snakes & Ladders cards) | **PASS** |
| `02_tc_mode_select.png` | Step 2 Triangle Chain Play Mode (`Play with Friend` + `Play with Bot`) | **PASS** |
| `03_tc_board_select.png` | Step 3 Triangle Chain Board Size (`61 Pegs` Recommended + `37 Pegs`) | **PASS** |
| `04_tc_difficulty_select.png` | Step 4 Triangle Chain Bot Difficulty (`Easy`, `Medium`, `High`) | **PASS** |
| `05_tc_bot_61_match.png` | Live 61-Peg Triangle Chain Bot match launched from setup | **PASS** |
| `06_tc_bot_37_match.png` | Live 37-Peg Triangle Chain Bot match (`Offline Bot · High`, `37 PEGS`) | **PASS** |
| `07_tc_multiplayer_board_flow.png` | Triangle Chain `Play with Friend` board selection + `Send Challenge` CTA | **PASS** |
| `08_tictactoe_setup.png` | Tic-Tac-Toe mode screen (`Play with Friend` + honest unavailable note) | **PASS** |
| `09_snake_setup.png` | Snakes & Ladders mode screen (`Play with Friend` + honest unavailable note) | **PASS** |
| `10_back_and_cancel.png` | Clean return to `ChatActivity` on Back / Cancel | **PASS** |

---

## 7. Device Coverage & Limitations

| Target | Coverage | Status |
| :--- | :--- | :--- |
| `emulator-5556` (Android Emulator) | Full setup flow, bot matches (61 & 37 pegs), mode switching, back/cancel | **PASS** |
| Physical Android device | No physical device attached during verification | **NOT TESTED** |
| Live two-device multiplayer round-trip from new setup UI | Not executed end-to-end on two live devices in this phase (`ChatActivity` challenge senders preserved unchanged) | **PARTIAL** |

---

## 8. Constraints & Non-Regression Confirmation

- App `versionCode` / `versionName` unchanged.
- Signing keys, `keystore.properties`, backend APIs, database schemas, and OTA releases untouched.
- Triangle Chain board rendering, peg geometry, and band/triangle animations untouched.
- No APKs, keystores, or secrets staged for commit.

---

## 9. Next Steps / Recommendations

1. Smoke-test `GameSetupActivity` on a physical Android device across smaller display densities (`NOT TESTED` here).
2. Optional future phase: implement AI Bot or local pass-and-play modes for Tic-Tac-Toe and Snakes & Ladders so `card_mode_bot` can be enabled uniformly.
