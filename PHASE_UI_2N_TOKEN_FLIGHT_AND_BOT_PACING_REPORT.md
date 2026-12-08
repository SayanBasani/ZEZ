# Phase UI-2N — Triangle Chain Token Flight, Player 2 Tray Correction & Bot Pacing Report

**Date:** 2026-12-08  
**Branch:** `main`  
**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Baseline Commit:** `da780d2`

---

## 1. Exact Files Modified / Added

- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainTokenTrayView.java` — Fixed Player 2 apex-first depletion (`isSlotFilled`, `getConsumedSlotIndex`), added `setInFlightHiddenSlots(...)`, `getSlotCenterInWindow(...)`, and `getTokenArmPx()`.
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainBoardView.java` — Added `setInFlightHiddenTriangles(...)`, `getTriangleCenterInWindow(...)`, and `getTriangleTokenArmPx()`.
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainTokenFlightView.java` *(new)* — Lightweight non-interactive `Canvas` + `ValueAnimator` overlay animating 1..N reserve Y-tokens along a curved Bezier arc with lift-off scaling (`1.0 -> 1.28 -> 1.0`), drop shadow, and arrival ring.
- `QuackyAndroid/app/src/main/res/layout/activity_triangle_chain.xml` — Added `tc_token_flight_view` above the board/trays inside the arena `FrameLayout`.
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainActivity.java` — Coordinated token flight with tray/board masking, interaction lock (`isTokenFlightActive`), combo/win timing, lifecycle cleanup (`cancelTokenFlightAndPendingUi`), and natural Bot pacing (`BOT_THINK_NORMAL_MS = 1050L`, `BOT_THINK_AFTER_CLAIM_MS = 1150L`).
- `QuackyAndroid/app/src/test/java/com/zez/app/games/trianglechain/TriangleChainTokenTrayViewTest.java` *(new)* — Unit tests verifying Player 1 & Player 2 apex-first depletion and full 21-slot uniqueness.

---

## 2. Original Player 2 Depletion Defect

In `TriangleChainTokenTrayView.onDraw()`, columns always iterate left-to-right (`c = 0..5`). For Player 2 (`pointRight = false`), `c = 0` is the **left apex** (`1` slot) and `c = 5` is the **right base** (`6` slots). The previous check `filled = index < remainingCount` emptied slots `20, 19, 18...` (bottom-right base) instead of `0, 1, 2...` (left apex).

---

## 3. Corrected Player 1 & Player 2 Tray Ordering

- **Player 1 (`pointRight = true`):** `isSlotFilled` uses `slotIndex < remainingCount` and `getConsumedSlotIndex` consumes `20, 19, 18...` (right apex inward). Preserved unchanged.
- **Player 2 (`pointRight = false`):** `isSlotFilled` uses `slotIndex >= (TOTAL_TOKENS - remainingCount)` and `getConsumedSlotIndex` consumes `0, 1, 2...` (left apex inward), matching Triango (`f_12.png`, `f_29.png`). Verified live in `06_p2_apex_depletion_and_bot_move.png`.

---

## 4. Token Source / Destination Mapping

1. `TriangleChainTokenTrayView.getConsumedSlotIndex(prevRem, step, isP1)` identifies the exact apex-most reserve slot(s).
2. `getSlotCenterInWindow(slotIdx, startXY)` and `boardView.getTriangleCenterInWindow(triId, endXY)` map both endpoints into window coordinates and translate into `TriangleChainTokenFlightView`'s local coordinate space.
3. Those tray slots and claimed board triangles are temporarily hidden via `setInFlightHiddenSlots` / `setInFlightHiddenTriangles` while in flight, preventing duplicate or premature tokens.

---

## 5. Animation Implementation Details

- **Trajectory:** Quadratic Bezier arc (`arcLift = 28dp`) from tray slot to triangle centroid.
- **Scale & Shadow:** Smooth lift-off scale `1.0 -> 1.28 -> 1.0` (`sin(PI * t)`) with dynamic shadow offset and arrival ring (`t >= 0.82f`), matching Triango `f_05.png`.
- **Duration:** `380ms` per token (`SINGLE_FLIGHT_DURATION_MS`) with `AccelerateDecelerateInterpolator`.
- **Accessibility & Lifecycle:** Skips animation cleanly when `ANIMATOR_DURATION_SCALE <= 0`; cancels all animators and clears hidden masks on `onStop()`, `onDestroy()`, `startNewLocalBotMatch()`, and `triggerRematch()`.

---

## 6. DUO & TRIO Token-Flight Behavior

- Multiple claimed triangles in a single move launch `k` parallel `ActiveFlight` items staggered by `65ms` (`MULTI_FLIGHT_STAGGER_MS`), keeping `isTokenFlightActive = true` and `boardView` locked until all `k` tokens land.
- Verified live on `DUO` (+2) in `duo_flight.mp4` and extracted frames `03_p1_duo_mid_flight.png` -> `05_p1_duo_landed_and_bot_waiting.png`.

---

## 7. Bot Timing Before & After & 8. Human-to-Bot Turn Sequence

- **Before:** Fixed `BOT_MOVE_DELAY_MS = 650L` started immediately when the human move applied, overlapping claim animations.
- **After:**
  1. Human move applies; if tokens are claimed, `isTokenFlightActive = true` locks input and runs token flight (`~445ms` for DUO).
  2. When flight finishes, claimed triangles pop-land, combo banner (`DUO`/`TRIO`/`TRIANGO`) displays, and `scheduleBotTurn(..., true)` begins.
  3. Bot computes its move immediately in `botExecutor`, then presents after `1050ms` (normal move) or `1150ms` (after human claim) while `"AI Bot Thinking..."` is shown.
  4. Bot move runs its own band + token-flight animation (`06_p2_apex_depletion_and_bot_move.png`) before human turn unlocks.
  5. Online multiplayer synchronization is untouched.

---

## 9. Unit-Test & 10. Debug Build Results

Command executed in `d:\Call Log Mannager\QuackyAndroid`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build result:** `BUILD SUCCESSFUL in 13s`
- **Unit tests:** **39 / 39 passed**, `0` failures, `0` errors, `0` skipped across 12 suites (`TriangleChainTokenTrayViewTest`: `3` passed).

---

## 11. Emulator & 12. Physical-Device Results

- **`emulator-5556` (`sdk_gphone64_x86_64`):** **PASS** — Verified 61-Peg normal board (`01_normal_61_board.png`), 37-Peg normal board (`02_normal_37_board.png`), real `+2` `DUO` 2-token flight (`03_p1_duo_mid_flight.png` – `05_p1_duo_landed_and_bot_waiting.png`, `duo_flight.mp4`), rapid taps during flight ignored cleanly, Bot pacing + P2 left-apex depletion (`06_p2_apex_depletion_and_bot_move.png`), and clean Exit (`07_exit_clean.png`).
- **`10BE5P093A000F9` (Physical `V2338`):** **NOT TESTED** — Release-signed installation (`b05f25ac`) was left untouched per the no-uninstall / no-data-clear rule.

---

## 13. Performance Observations

- `TriangleChainTokenFlightView` pre-allocates all 4 `Paint` instances and runs a single `ValueAnimator` (`60fps`, zero per-frame allocations, no UI-thread sleeps).

---

## 14. Evidence Paths

Stored in `QuackyAndroid/phase-ui-2n-evidence/`:
- `01_normal_61_board.png`, `02_normal_37_board.png`
- `03_p1_duo_mid_flight.png`, `04_p1_duo_arc_approach.png`, `05_p1_duo_landed_and_bot_waiting.png`
- `06_p2_apex_depletion_and_bot_move.png`
- `07_exit_clean.png`
- `duo_flight.mp4`

---

## 15. Explicit `NOT TESTED` Items

- Live `TRIO` (`3`-token) flight capture in gameplay (code path shares the same `k`-token staggered `launchFlights` loop verified on `DUO`).
- Live physical-device (`10BE5P093A000F9`) installation/verification of UI-2N.
- Live Replay triggered mid-flight on the UI-2N APK (`cancelTokenFlightAndPendingUi()` wired and code-verified in `startNewLocalBotMatch()` and `triggerRematch()`).

---

## 16. Git Commit & Push Status

- Committed and pushed focused implementation, unit tests, `graphify-out/`, `PHASE_UI_2N_TOKEN_FLIGHT_AND_BOT_PACING_REPORT.md`, and `QuackyAndroid/phase-ui-2n-evidence/` to `origin/main`.
