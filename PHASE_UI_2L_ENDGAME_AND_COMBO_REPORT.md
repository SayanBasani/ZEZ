# Phase UI-2L — Triangle Chain Endgame & Combo Feedback Report

**Date:** 2026-12-08  
**Branch:** `main`  
**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Baseline Commit:** `68f13e4`

---

## 1. Reference Differences Found

Comparing the Triango reference frames (`ref_12_duo.png`, `ref_57_triango.png`, `ref_58_winner_real.png`) against the pre-UI-2L implementation revealed:
1. **Combo Announcement Treatment:** Previously used a flat pill `TextView` (`tv_tc_combo_banner` with `bg_pill_badge`, `"DUO! +2"`, `"TRIO! +3"`, `"TRIANGO!"`) centered directly over the hex board. The reference uses bold chunky arcade display text (`DUO`, `TRIO`, `TRIANGO`) with a thick `#080C16` outline, player-colored fill, radial glow burst, and `-28°` tilt positioned along the scoring player's tray edge so the board remains unobstructed.
2. **Resignation Incorrectly Triggering `TRIANGO!`:** `TriangleChainFeedbackEngine.evaluateSnapshot()` previously returned `FeedbackEvent.WIN_TRIANGO` for any non-draw finished session, including `"ABANDONED"` (resignations).
3. **Duplicate Post-Game Action Buttons & Missing Dimmed Backdrop:** `layout_tc_result_overlay` lacked a full-arena dimmed backdrop (`#DC0B101D`), used a tiny emoji (`🏆 WINNER`) instead of a crisp trophy vector, and left `layout_tc_bottom_actions` visible simultaneously—producing two identical sets of `Replay` / `Back to Chat` buttons.

---

## 2. Files Changed & Why

- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainComboView.java` *(new)* — Custom non-interactive `View` rendering `-28°` tilted `DUO` / `TRIO` / `TRIANGO` text with `#080C16` outline, player-colored fill, and radial glow burst (`Math.min(w, h) * 0.48f` to avoid edge clipping).
- `QuackyAndroid/app/src/main/res/drawable/ic_tc_trophy.xml` *(new)* — Golden vector trophy graphic for the Victory overlay.
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainFeedbackEngine.java` — Added `FeedbackEvent.RESIGNED` and routed `"ABANDONED"` sessions to `RESIGNED` so forfeits never emit `WIN_TRIANGO`.
- `QuackyAndroid/app/src/main/res/layout/activity_triangle_chain.xml` — Replaced `tv_tc_combo_banner` with `tc_combo_view` and redesigned `layout_tc_result_overlay` with a full-screen dimmed backdrop (`#DC0B101D`), `WINNER` heading, golden trophy (`iv_tc_result_trophy`), `#1 PLACE` winner card (`card_tc_result_winner`), and `REPLAY` / `HOME` buttons.
- `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainActivity.java` — Wired `TriangleChainComboView` positioning near the scoring player's tray edge, hid `layout_tc_bottom_actions` when `layout_tc_result_overlay` is shown, added `isRematchInFlight` and `finishOnce()` double-tap guards on `REPLAY` and `HOME`, and populated resignation vs target-score victory copy.
- `QuackyAndroid/app/src/test/java/com/zez/app/games/trianglechain/TriangleChainFeedbackEngineTest.java` — Added `abandonedResignation_emitsResignedOnceNotTriango()` regression test.

---

## 3. Combo Event Verification Results

| Event | Trigger & Behavior | Status | Evidence |
| :--- | :--- | :--- | :--- |
| **DUO** | Real `+2` move in 37-Peg Easy Bot match rendered `DUO` tilted `-28°` near Player 1's tray edge with cyan fill, `#080C16` outline, and radial glow; faded cleanly to `GONE` | **PASS** | `02_duo_combo.png` |
| **TRIO** | Event threshold (`delta == 3 -> COMBO_TRIO`) and duplicate suppression verified in `TriangleChainFeedbackEngineTest`; live visual frame not captured at peak hold during the 37-Peg Bot match | **NOT TESTED** (live visual capture) / **PASS** (unit test) | `TriangleChainFeedbackEngineTest` |
| **TRIANGO** | Triggered on real `21 / 21` score-based win in 37-Peg Easy Bot match (`TRIANGO` visible behind dimmed victory backdrop) | **PASS** | `05_winner_overlay.png` |
| **Resignation suppression** | `"ABANDONED"` emits `FeedbackEvent.RESIGNED` once (not `WIN_TRIANGO`) | **PASS** | `TriangleChainFeedbackEngineTest` |

---

## 4. Victory Overlay, Replay & Home Verification

- **Score-Based Victory Overlay (`05_winner_overlay.png`):** Verified via real `21 / 21` win (`You: 21 · AI Bot (Easy): 11`). Displays dimmed backdrop, `WINNER` heading, golden trophy, `#1 PLACE` badge, `You Won!`, `First to 21 triangles`, and a single `REPLAY` / `HOME` button pair (no duplicate bottom bar).
- **Replay Flow (`07_replay_fresh_board.png`):** Tapping `REPLAY` starts a fresh `0 / 21` Bot match with all 21 tokens restored in both trays and zero stale bands or overlays.
- **Home / Return Flow (`08_home_returned.png`):** Exits cleanly back to `ChatActivity` with `finishOnce()` double-tap guard.
- **Resignation-Based Winner Overlay (UI-2L APK):** `NOT TESTED` live on the updated UI-2L APK (physical device `10BE5P093A000F9` remained on its release-signed build per no-uninstall rule).

---

## 5. Unit Tests & Build Results

Command executed in `d:\Call Log Mannager\QuackyAndroid`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build result:** `BUILD SUCCESSFUL in 18s`
- **Unit tests:** **36 / 36 passed**, `0` failures, `0` errors, `0` skipped across 11 suites (`TriangleChainFeedbackEngineTest`: `5` passed).

---

## 6. Emulator & Physical-Device Results

- **`emulator-5556` (`sdk_gphone64_x86_64`):** **PASS** — Installed updated `app-debug.apk` and verified normal board, real `+2` `DUO`, `21 / 21` `TRIANGO` + `WINNER` overlay, `REPLAY`, and `HOME` return.
- **`10BE5P093A000F9` (Physical `V2338`):** **NOT TESTED** — Release-signed installation (`b05f25ac`) cannot be overwritten with `app-debug.apk` without uninstalling/clearing data.

---

## 7. Evidence Screenshot Paths

All genuine captures stored in `QuackyAndroid/phase-ui-2l-evidence/`:
- `01_normal_board.png` — Initial 37-Peg Easy Bot board
- `02_duo_combo.png` — Real `+2` `DUO` announcement
- `05_winner_overlay.png` — Real `21 / 21` `WINNER` overlay (with `TRIANGO` behind dimmed backdrop)
- `07_replay_fresh_board.png` — Clean `0 / 21` board after `REPLAY`
- `08_home_returned.png` — Clean return to `ChatActivity`

---

## 8. Explicit `NOT TESTED` Items

- Live peak-frame visual capture of `TRIO` (`delta == 3`) during gameplay.
- Live UI-2L resignation-based winner overlay screenshot on the updated APK.
- Physical-device verification of the UI-2L APK (`10BE5P093A000F9` on release signature).
- Player 2 (Coral Red) combo announcement positioning in a live match.

---

## 9. Git Commit & Push Status

- Committed and pushed focused source changes, tests, `graphify-out/`, `PHASE_UI_2L_ENDGAME_AND_COMBO_REPORT.md`, and `QuackyAndroid/phase-ui-2l-evidence/` to `origin/main` (unrelated `phase-ui-2k-regression-evidence` untracked files untouched).
