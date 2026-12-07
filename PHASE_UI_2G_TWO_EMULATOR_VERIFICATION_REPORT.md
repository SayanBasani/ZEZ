# Phase UI-2G — Triangle Chain Visual Audit, Two-Emulator Multiplayer Verification & Corrections Report

**Project:** `QuackyAndroid` (`com.zez.app`)  
**Workspace:** `D:\Call Log Mannager`  
**Branch:** `main`  
**Baseline UI-2F Commit:** `f9605f7`  
**Reference Recording:** `Screenrecording_20261207_215159_com.highqualitygames.triango.mp4`  

---

## 1. Build and APK Details

- **Build Command:** `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon`
- **APK Path:** `D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\debug\app-debug.apk`
- **Build Timestamp:** `2026-12-07 23:37:27` (post-UI-2G visual corrections)
- **Version Name:** `1.0.76`
- **Version Code:** `77`
- **SHA-256 Checksum:** `F9FB692DCF831CE5C676198E064C1860783D28D0CD9736348B22D07EAD1D29B1`

---

## 2. Emulator IDs and Installation Results

- **`emulator-5556`:** **PASS** — Confirmed `com.zez.app` was manually uninstalled prior to Phase 2; installed freshly built `app-debug.apk` (`Performing Streamed Install -> Success`) and launched `MainActivity` without crash.
- **`emulator-5554`:** **PASS** — Confirmed `com.zez.app` was manually uninstalled prior to Phase 2; installed freshly built `app-debug.apk` (`Performing Streamed Install -> Success`) and launched `MainActivity` without crash.

---

## 3. Account A and Account B Verification

- **Account A (`emulator-5556`):** **PASS**
  - Name: `Dev A`
  - Masked Phone: `******0001`
  - User ID: `306c392c-8c3b-4a3e-acf1-b77d1df1f469`
  - Persistence after `am force-stop` + restart: **PASS** (chat list loaded with `DevB` conversation).
- **Account B (`emulator-5554`):** **PASS**
  - Name: `DevB`
  - Masked Phone: `******0002`
  - User ID: `f0c04c4a-0891-4f16-ab1f-13dec2f7b2b6`
  - Persistence after `am force-stop` + restart: **PASS** (chat list loaded with `Dev A` conversation).

---

## 4. Two-Account Session & Cross-Emulator Sync Investigation

- **Status:** **BLOCKED** (Cloned Emulator `device_id` Collision)
- **Observed Evidence:**
  - Although `emulator-5556` and `emulator-5554` have different `persistent_uuid` values (`6fdb9245-feed-453f-8c71-edddc8133b42` vs `f8d6bb3b-d2a4-4ccf-98a5-fd7a42e4fec6`), `/api/devices/register` assigned **both** emulators the same `device_id` (`1fd44125-cafe-455c-8ef7-716ba94233e0`) because both cloned AVD emulators share the same app-scoped `ANDROID_ID` in Android's SSAID store.
  - Because `Zez-Backend` rotates the `device_token` per `device_id` on registration, whichever emulator registers most recently holds the active token while the other emulator receives `HTTP 401` (`Invalid or revoked device token` / `W AlarmHelper: Alarm sync failed: HTTP 401`).
  - Consequently, `ping` sent from `emulator-5554` at `11:32 PM` and `pong` sent from `emulator-5556` at `11:32 PM` stayed local on each emulator and did not deliver across emulators, and `emulator-5554` could not receive or accept `emulator-5556`'s live Triangle Chain invitation.

---

## 5. Multiplayer & Other Games Test Cases

| Test Case | Status | Notes |
|---|---|---|
| Initial board rendering (`61 PEGS`) on `emulator-5556` | **PASS** | Renders `Waiting for opponent`, `61 PEGS` pill, `Player 1` / `Player 2` cards, token trays, and 61-peg hex board. |
| Live two-emulator Triangle Chain session join (`Dev A` + `DevB`) | **BLOCKED** | Blocked by cloned-emulator `device_id` token rotation (`HTTP 401` on second emulator). |
| Player A / Player B alternating band placement & sync | **NOT TESTED** | Dependent on two-emulator session join. |
| Valid destination peg highlighting & drag preview | **NOT TESTED** | Interactive turn requires opponent acceptance (`ACTIVE` session). |
| Invalid move rejection | **NOT TESTED** | Dependent on active two-emulator session. |
| Triangle claiming (`+1`, `DUO`, `TRIO`, `TRIANGO`) | **NOT TESTED (live)** | Verified in `TriangleChainFeedbackEngineTest` (`4/4` unit tests); not exercised live. |
| Score, remaining-token, & rank badge updates | **NOT TESTED (live)** | Verified in unit tests; live match blocked. |
| Disconnection / reconnection | **NOT TESTED** | Dependent on active two-emulator session. |
| Victory / Result overlay & Rematch | **NOT TESTED** | Dependent on active two-emulator session. |
| Back to Chat (`Exit` button) | **PASS** | Verified returning cleanly from `TriangleChainActivity` to `ChatActivity` on `emulator-5556`. |
| Snakes & Ladders (`Accept Game` -> `SnakesLaddersActivity`) | **PASS (launch & render)** | Verified opening existing `Snakes & Ladders` session on `emulator-5556` (`DevB` vs `Dev A (You)`, `Winner: DevB · Ended by resignation`, captured in `extra_snakes_and_ladders.png`); live two-emulator dice sync **BLOCKED** by same `device_id` collision. |
| Ludo | **NOT TESTED (NOT PRESENT)** | `Play Together` Games sheet in `QuackyAndroid` contains `Tic Tac Toe`, `Snakes & Ladders`, and `Triangle Chain` only; there is no `Ludo` game module in the app. |

---

## 6. Visual Comparison Table (`Triango` Reference vs `QuackyAndroid`)

| UI element | Reference appearance | Actual emulator appearance (UI-2F baseline) | Difference | Required correction |
|---|---|---|---|---|
| 1. Board proportions & 3D bevel | Large rounded-corner hex board with deep bottom 3D extrusion & top specular rim | Smaller sharp-cornered flat double-hex outline | Too flat, sharp corners, extra unused margin | **Corrected:** Added `CornerPathEffect(14dp)`, bottom shadow + extruded bevel + `#384666` rim, enlarged `outerR` to `0.492f`. |
| 2. 61-peg hexagonal geometry | 5-6-7-8-9-8-7-6-5 hex lattice | 5-6-7-8-9-8-7-6-5 hex lattice | Geometry matches | Preserved (`STANDARD_61` & `COMPACT_37`). |
| 3. Peg socket shape & depth | Large bold 3-pronged Y-shaped cutouts on clean slate surface, no outer circles, no grid lines | Small circular holes with thin rim + thin Y-lines + lattice grid lines | Circular rims & grid lines cluttered the board and obscured Y-slots | **Corrected:** Removed `gridPaint` lattice lines and circular peg rims; rendered bold recessed 3-pronged Y-slots with subtle bevel. |
| 4. Band thickness, glow & colors | Glowing cyan (`#22B8FF`) & coral (`#FF4D4D`) bands with bright center & soft aura | Single flat-looking cyan/coral stroke + faint outer glow | Lacked bright specular core | **Corrected:** Added `bandCoreHighlightPaint` specular center + stronger neon aura (`11.5dp` glow + `4.8dp` core). |
| 5. Board-to-screen sizing & spacing | Hex board centered between top-left P1 tray and bottom-right P2 tray | Two side-by-side rectangular cards at top, large empty space at bottom | Unbalanced vertical spacing | **Corrected:** Placed P1 tray + card top-left, compact turn pill, large centered hex board, and P2 card + tray bottom-right. |
| 6. Player cards & token trays | Triangular corner racks with depleting wedge tokens + score + `#1`/`#2` badge | Rectangular cards only (`21 left` text, no visual token rack) | Missing triangular token trays | **Corrected:** Added `TriangleChainTokenTrayView.java` (`1+2+3+4+5+6 = 21` triangular wedge slots) at top-left & bottom-right. |
| 7. Rank badges & turn indication | Dynamic `#1` / `#2` rank badges + turn border highlight | Dynamic `#1` / `#2` rank badges + active card stroke | Matches functionally (card layout refined) | Preserved & integrated into top-left / bottom-right player cards. |
| 8. Destination rings & drag preview | Bright glowing cyan circular halos + center dot on valid targets | Outline ring around circular socket | Missing bright center dot & halo contrast | **Corrected:** Added bright glowing halo + ring + center dot on valid target pegs (`onDraw`). |
| 9. Claimed triangle appearance | Crisp 3D rounded triangular wedge token centered inside triangle, no muddy full-triangle wash | Translucent `alpha=90` fill across entire triangle + small sharp inner triangle | Full-triangle wash looked flat/muddy | **Corrected:** Removed full-triangle wash; added rounded 3D wedge token (`CornerPathEffect(3.2dp)`) with drop shadow & top highlight facet. |
| 10. Combo announcements | Floating `DUO` / `TRIO` / `TRIANGO` burst | `tv_tc_combo_banner` (`DUO! +2`, `TRIO! +3`, `TRIANGO!`) | Live combo not triggered due to blocked 2-player session | Kept & ready; live trigger **NOT TESTED**. |
| 11. Victory overlay | Trophy `WINNER` overlay with `REPLAY` & `HOME` | `layout_tc_result_overlay` with `🏆 WINNER`, scores, `Replay`, `Back to Chat` | Live victory not triggered due to blocked 2-player session | Kept & ready; live trigger **NOT TESTED**. |
| 12. Header controls | Compact top bar (`Sound`, `How to Play`, `Exit`) | Back, title, `Waiting for opponent`, `61 PEGS` pill, Sound, Info, `Exit` | Clean hierarchy | Preserved (`61 PEGS` single-line pill verified). |

---

## 7. Identified UI Defects & 8. Corrections Made

- **Added:** `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainTokenTrayView.java` — custom 21-token triangular corner rack (`1+2+3+4+5+6`) matching Triango's depleting token trays.
- **Modified:** `QuackyAndroid/app/src/main/java/com/zez/app/games/trianglechain/TriangleChainBoardView.java` — rounded 3D-beveled hex board, removed lattice grid lines & circular peg rims, bold recessed Y-shaped peg sockets, 3D rounded wedge tokens with shadow/highlight, and specular neon band highlights.
- **Modified:** `QuackyAndroid/app/src/main/res/layout/activity_triangle_chain.xml` & `TriangleChainActivity.java` — wired top-left P1 tray + card and bottom-right P2 card + tray around the centered hex board.

---

## 9. Screenshots and Evidence Paths

Saved under `QuackyAndroid/phase-ui-2g-evidence/`:
- `QuackyAndroid/phase-ui-2g-evidence/01_player_a_game_lobby.png` (Account A lobby / initial `Invalid or revoked device token` observation)
- `QuackyAndroid/phase-ui-2g-evidence/02_player_b_game_lobby.png` (Account B chat & game cards)
- `QuackyAndroid/phase-ui-2g-evidence/03_initial_board_player_a.png` (Corrected Phase UI-2G Triangle Chain board with 3D beveled hex, Y-sockets, and top-left / bottom-right 21-token triangular racks)
- `QuackyAndroid/phase-ui-2g-evidence/extra_snakes_and_ladders.png` (`Snakes & Ladders` launch & board rendering verification on `emulator-5556`)

Not captured (due to `BLOCKED` live two-emulator session join): `04_initial_board_player_b.png`, `05_player_a_move.png`, `06_player_b_synced_board.png`, `07_triangle_claim.png`, `08_duo_or_trio_feedback.png`, `09_midgame_board.png`, `10_victory_overlay.png`, `11_rematch_or_result_screen.png`, and gameplay video recording.

---

## 10. Test Results

- **Android Unit Tests (`.\gradlew.bat testDebugUnitTest --no-daemon`):** **PASS** — **23/23 tests passed, 0 skipped, 0 failed, 0 errors**:
  - `SnakesLaddersAnimationTest`: 5/5 passed
  - `TriangleChainBoardConfigTest`: 2/2 passed
  - `TriangleChainFeedbackEngineTest`: 4/4 passed
  - `MusicRecommendationEngineTest`: 1/1 passed
  - `ColorStudioTest`: 2/2 passed
  - `SecureTokenStoreTest`: 1/1 passed
  - `TypographyPreferencesTest`: 3/3 passed
  - `ChatWallpaperThemeTest`: 5/5 passed
- **Android Debug Build (`assembleDebug`):** **PASS** (`BUILD SUCCESSFUL`).
- **Backend Triangle Chain Tests (`node --test games/triangle-chain/tests/*.test.js`):** **PASS** — **7/7 passed, 0 failed, 0 skipped**.

---

## 11. What Was Not Tested & 12. Remaining Limitations

- **Two-Emulator Live Gameplay & Sync:** **BLOCKED** — `emulator-5556` and `emulator-5554` are cloned AVDs sharing the same app-scoped `ANDROID_ID`, causing `/api/devices/register` to assign both the same `device_id` (`1fd44125-cafe-455c-8ef7-716ba94233e0`) and revoke one emulator's `device_token` (`HTTP 401`) whenever the other registers.
- **Ludo:** **NOT TESTED** — No `Ludo` game exists in `QuackyAndroid`.
- **Audio Output:** **NOT TESTED** audibly on emulator speakers.
- **Physical Devices:** **NOT TESTED** (no physical Android devices attached).
- **Recommendation to unblock live two-device testing:** Connect a physical Android device or create a fresh non-cloned AVD with a distinct SSAID/`ANDROID_ID` for one of the two accounts.

---

## 13. Git Commit & Push

- Updated `graphify-out/` (`graphify update .`) and committed UI-2G corrections, evidence screenshots, and this report to `origin/main` (commit hash recorded in final reply).
