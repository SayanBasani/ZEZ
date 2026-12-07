# PHASE UI-1 — GAME ANIMATION AND GAME UI AUDIT REPORT

**Date:** 2026-12-07  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid` — `com.zez.app`)  
**Scope:** Snakes & Ladders multiplayer movement animation defect, Triangle Chain limited UI/sync audit, shared Game UI inventory (no UI redesign, no version bump, no OTA release).

---

## 1. Actual Root Cause of the Movement Defect

The jump-forward → snap-back → step-by-step animation defect in Snakes & Ladders had **four interacting client-side causes**:

1. **Non-monotonic version comparison in `SLSessionSync` (`SnakesAndLaddersActivity.java`):** `ev.session.stateVersion != currentVersion` treated delayed/stale responses (`stateVersion < currentVersion`) as valid updates.
2. **Cancelled-animator callbacks firing in `SnakesLaddersDiceView.java`:** `rollDiceToValue`'s `AnimatorListenerAdapter.onAnimationEnd` did not check `cancelled`, and `stopRollingAnimation()` did not cancel pending `ViewPropertyAnimator` (`animate().cancel()`), allowing cancelled dice animations to trigger `onSettled`.
3. **Unqueued rapid successive moves (`applySessionSnapshot`):** When two moves arrived back-to-back (e.g., rolling a `6` for an immediate extra turn), the second move cancelled and clobbered the first in-flight `boardView.animateMove` while `currentSession.players` had already advanced.
4. **Premature `setStateImmediate` during dice tumble / shared-square offset snaps:** In builds prior to `1.0.76`, background poll responses with `shouldAnimate == false` called `boardView.setStateImmediate(...)` during the `650ms+` dice tumble (telegraphing `finalPosition` before `animateMove` reset back to `previousPosition`). Even when `isAnimatingMove` blocked `setStateImmediate`, `SnakesLaddersBoardView.animateMove` originally started from the un-offset square center on shared squares (e.g., square `0` at game start).

---

## 2. Files Inspected

- [SnakesAndLaddersActivity.java](QuackyAndroid/app/src/main/java/com/zez/app/games/snakesladders/SnakesAndLaddersActivity.java)
- [SnakesLaddersBoardView.java](QuackyAndroid/app/src/main/java/com/zez/app/games/snakesladders/SnakesLaddersBoardView.java)
- [SnakesLaddersDiceView.java](QuackyAndroid/app/src/main/java/com/zez/app/games/snakesladders/SnakesLaddersDiceView.java)
- [SnakesLaddersApiClient.java](QuackyAndroid/app/src/main/java/com/zez/app/games/snakesladders/SnakesLaddersApiClient.java)
- [TriangleChainActivity.java](QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainActivity.java)
- [TriangleChainBoardView.java](QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainBoardView.java)
- [activity_triangle_chain.xml](QuackyAndroid/app/src/main/res/layout/activity_triangle_chain.xml)
- [GameUiHelper.java](QuackyAndroid/app/src/main/java/com/zez/app/games/GameUiHelper.java)
- [TicTacToeActivity.java](QuackyAndroid/app/src/main/java/com/zez/app/TicTacToeActivity.java)

---

## 3. Files Modified / Added

- **Created:** [SnakesLaddersAnimationController.java](QuackyAndroid/app/src/main/java/com/zez/app/games/snakesladders/SnakesLaddersAnimationController.java) — Monotonic `stateVersion` gate, `Set<String> handledActionIds` deduplication, FIFO `ArrayDeque<QueuedMove>` animation queue, and immediate-state deferral while animating.
- **Modified:** [SnakesAndLaddersActivity.java](QuackyAndroid/app/src/main/java/com/zez/app/games/snakesladders/SnakesAndLaddersActivity.java) — Wired `SnakesLaddersAnimationController`, fixed `ev.session.stateVersion > currentVersion`, passed per-move `sessionSnapshot` to `animateMove`, and added `resetAnimations()` in `onDestroy()`.
- **Modified:** [SnakesLaddersDiceView.java](QuackyAndroid/app/src/main/java/com/zez/app/games/snakesladders/SnakesLaddersDiceView.java) — Added `cancelled` guard in `onAnimationEnd` and `animate().cancel()` in `stopRollingAnimation()`.
- **Created:** [SnakesLaddersAnimationTest.java](QuackyAndroid/app/src/test/java/com/zez/app/games/snakesladders/SnakesLaddersAnimationTest.java) — Deterministic JUnit 4 tests covering all 13 mandatory cases.

---

## 4. Before-and-After Movement Sequence

- **Before:** Dice roll → `rollDiceToValue` (650ms+) → concurrent poll/state update calls `setStateImmediate` (token jumps to `finalPosition`) → `onSettled` calls `animateMove` (token jumps back to `previousPosition`, then steps forward); rapid second roll cancels first animation mid-flight; delayed `stateVersion < currentVersion` passes `!=` check.
- **After:** Dice roll → `SnakesLaddersAnimationController.onSessionSnapshot` verifies `stateVersion >= currentVersion`, deduplicates `actionId`, locks `isAnimating = true`, and defers non-move `setStateImmediate` → `diceView.rollDiceToValue` (with `cancelled` guard) → `boardView.animateMove` steps cell-by-cell from `previousPosition` (via `computeVisualCenter`) to `normalDestination` and transitions cleanly along ladder/snake to `finalPosition` → `onAnimationCompleted()` drains next queued move or commits `latestSession`.

---

## 5. How Duplicate Animations & Stale Events Are Handled

- **Duplicate Prevention:** Every animated `move.actionId` is recorded in `handledActionIds` (`HashSet<String>`), so neither a simultaneous `/roll` response + `/events` poll nor a repeated poll can re-trigger the same move.
- **Stale Event Rejection:** `SLSessionSync` checks `ev.session.stateVersion > currentVersion`, and `onSessionSnapshot` rejects any snapshot with `session.stateVersion < currentVersion`.

---

## 6. Tests Executed & Exact Results

| Test Suite | Scope | Status | Details |
|---|---|---|---|
| `QuackyAndroid` `.\gradlew.bat assembleDebug testDebugUnitTest --no-daemon` | Automated (Build + JUnit 4) | **`PASS`** | `Q_BUILD_TEST=0`; includes `SnakesLaddersAnimationTest` (all 13 deterministic cases) & `TriangleChainBoardConfigTest` |
| `Zez-Backend` `node --test games/snakes-and-ladders/tests/*.test.js games/triangle-chain/tests/*.test.js` | Automated (Offline Node) | **`PASS`** | `14 / 14` passed, `0` failed |
| `Zez-Backend` `node tests/phase16_game_lifecycle.test.js` | Automated (Live Neon DB) | **`PASS`** | `2 / 2` passed, `0` failed |
| Two-client real-device / dual-emulator live multiplayer visual run | Physical / Live Multiplayer | **`NOT TESTED`** | Only `emulator-5556` attached; zero physical phones connected |

---

## 7. Triangle Chain — Limited Technical Findings

- **Board Scaling & Touch Targets ([TriangleChainBoardView.java](QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainBoardView.java#L161-L194)):** `pegRadiusPx = Math.max(6f, boardScale * 0.14f)` on `STANDARD_61` leaves small pegs on narrow screens; board is wrapped in a `ScrollView` ([activity_triangle_chain.xml](QuackyAndroid/app/src/main/res/layout/activity_triangle_chain.xml#L2)) where vertical band-drag gestures can compete with scroll interception.
- **Animation Consistency:** `TriangleChainBoardView.setSessionState` calls `invalidate()` directly without band-placement or triangle-claim animations.
- **Multiplayer Sync ([TriangleChainActivity.java](QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainActivity.java#L234)):** Uses `ev.session.stateVersion != currentVersion` instead of `>` (same stale-version comparison pattern to harden in a future phase).
- **Turn, Victory & Draw States:** Functional and preserved; no rules modified.

---

## 8. Shared Game UI Component Inventory (`QuackyAndroid`)

- **Shared Styling & Motion:** [GameUiHelper.java](QuackyAndroid/app/src/main/java/com/zez/app/games/GameUiHelper.java) (`stylePlayerCard`, `popMark`, `pulseWin`, semantic `?attr/colorThemeSurface`, `colorThemeBackground`, `colorThemeBorder`).
- **Chat Invitations & Picker:** [dialog_games_picker.xml](QuackyAndroid/app/src/main/res/layout/dialog_games_picker.xml), [bg_game_invite_card.xml](QuackyAndroid/app/src/main/res/drawable/bg_game_invite_card.xml), [bg_attach_circle_games.xml](QuackyAndroid/app/src/main/res/drawable/bg_attach_circle_games.xml), [ic_games.xml](QuackyAndroid/app/src/main/res/drawable/ic_games.xml), [ChatActivity.java](QuackyAndroid/app/src/main/java/com/zez/app/ChatActivity.java), [ChatMessageAdapter.java](QuackyAndroid/app/src/main/java/com/zez/app/adapter/ChatMessageAdapter.java).
- **Per-Game Views & Activities:**
  - Tic Tac Toe: `TicTacToeActivity.java` (uses `ChatApiClient` + `GameUiHelper`).
  - Snakes & Ladders: `SnakesAndLaddersActivity.java`, `SnakesLaddersBoardView.java`, `SnakesLaddersDiceView.java`, `SnakesLaddersHistoryActivity.java`, `SnakesLaddersAnimationController.java`, `activity_snakes_and_ladders.xml`, `activity_snakes_ladders_history.xml`.
  - Triangle Chain: `TriangleChainActivity.java`, `TriangleChainBoardView.java`, `activity_triangle_chain.xml`.

---

## 9. Remaining Known Issues

1. **Two-device physical multiplayer visual verification:** **`NOT TESTED`** (no physical devices connected).
2. **Triangle Chain `ScrollView` touch interception & `!=` `stateVersion` check:** Logged for future Triangle Chain UI/sync phase (unchanged in Phase UI-1 per scope).
