# Phase UI-2M — Triangle Chain Reference Audit, Gameplay Audit & Updated Implementation Roadmap

**Date:** 2026-12-08  
**Workspace:** `D:\Call Log Mannager`  
**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Branch / Baseline:** `main` @ `0b92e8c` (Phase UI-2L)  
**Scope:** Audit and roadmap only. **Zero gameplay source files were modified in this phase.**

---

## 1. Reference-Video Inspection Summary

- **File:** `triango_game_schreen_record.mp4` (`media_1796723835051_e9b791a5.mp4`)
- **Media Properties (`ffprobe`):** `720×1606` H.264 (High, progressive), `61.26s` total duration (`~36.7 fps` avg / `60 fps` timebase); Audio stream `AAC-LC 48000 Hz mono` (`155.6 kbps`).
- **Match Structure Observed:** Single-player `YOU` (Cyan, top-left, 15 reserve Y-tokens in `5-4-3-2-1` rack) vs `BOT` (Coral Red, bottom-right, 15 reserve Y-tokens in `5-4-3-2-1` rack) on a 61-peg pointy-top hexagonal board. First to **15** triangles wins (`TRIANGO!`). Includes a 30-second per-turn countdown timer beside `YOU`, `Exit`, `How to play?`, `Settings`, and a `HINT` button (with ad-banner/share-modal monetization elements that are explicitly excluded from Quacky).

---

## 2. Timestamped Gameplay Event Timeline (`00:00` – `01:01`)

| Timestamp | Before State | Player / Bot Action | Visible Animation | Sound / Voice (Observed in Audio Track) | Resulting State | Current Quacky Behavior (`0b92e8c`) | Difference |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `00:00.2` | Match start (`00`–`00`, 15 tokens each) | Initial frame + P1 places vertical center-bottom cyan band | Band snaps onto pegs; 30s turn timer counting (`27`) | Gentle marimba/synth BGM loop + crisp band-snap pop | `00`–`00`, Bot turn | Instant band fade-in (`210ms`), no BGM, no turn timer, 21 tokens per tray | Missing turn timer, 21 vs 15 tokens, different snap SFX |
| `00:01.4` | `00`–`00` | Bot places coral diagonal band across center band | Coral band appears smoothly after ~1.1s pause | Crisp band-snap pop | `00`–`00`, P1 turn | Bot responds in `650ms` (`BOT_MOVE_DELAY_MS = 650L`) | Bot response feels rushed (`650ms` vs `~1.1s`) |
| `00:03.2` | `00`–`00` | P1 drags from center peg (`29` on timer) | Glowing cyan vertical target pins + live twin-rail drag preview | Subtle UI interaction | Preview active | Glowing target rings + twin-rail preview present | Target pins vs rings (minor visual difference) |
| `00:04.2` | Preview active | P1 releases band, completing 1st triangle | **Rightmost cyan token lifts out of P1 tray (`f_05.png`), scales up with shadow, and flies/arcs into the triangle (`f_06.png`)** | Band-snap pop + ascending chime plink | `YOU: 01`, `14` left in tray, `#1` badge | Tray count decrements instantly (`setRemainingCount`); board Y-token pops in place (`OvershootInterpolator`) | **Critical:** No tray-to-board token flight |
| `00:07.2` | `YOU: 01`, `BOT: 00` | Bot places vertical coral band on far left | Band appears after ~1.2s Bot pause | Band-snap pop | `YOU: 01`, `BOT: 00` | `650ms` fixed delay | Bot pacing too fast |
| `00:12.0` | `YOU: 01`, `BOT: 00` | Bot completes 2 triangles in 1 move (`DUO`) | **2 coral tokens lift from P2 tray's left apex (`f_12.png`) and fly to board** + tilted `-28°` coral **`DUO`** with radial glow | Band-snap + chime + spoken **"Duo!"** | `YOU: 01` (`#2`), `BOT: 02` (`#1`) | `DUO` tilted text (`TriangleChainComboView`) + TTS `"Duo"`, no token flight | Missing dual token flight + P2 tray depletes from wrong corner |
| `00:29.0` | Midgame (`YOU: 06`, `BOT: 04`) | Play alternates; P1 claims 3 triangles earlier; Bot claims 3 (`TRIO`) at `00:33` | Tokens fly from tray apex inward; tilted **`TRIO`** + radial glow burst at `00:33` | Pop + chime + spoken **"Trio!"** | `YOU: 08`, `BOT: 07` | `TRIO` supported in `TriangleChainFeedbackEngine` (`delta == 3`), instant tray/board update | Missing token flight + TTS voice differs from studio voice |
| `00:56.0` | `YOU: 14` (`1` left), `BOT: 09` (`6` left) | P1 drags final band to complete 15th triangle | Last cyan token flies from P1 tray to board; tilted cyan **`TRIANGO`** with glow burst (`00:57.1`) | Pop + triumphant chime + spoken **"Triango!"** | `YOU: 15`, `BOT: 09`, match finished | `TRIANGO` + `WINNER` overlay (`21` target) | Target `21` vs `15`; no final token flight |
| `00:58.6` – `01:01` | Match finished | Victory overlay appears (`00:58.6`), followed by Share modal (`00:59`) | Dimmed backdrop, `WINNER` heading, golden trophy, `#1 YOU 15`, `REPLAY` & `HOME` buttons | Celebratory victory chord | Post-game actions | `WINNER` overlay with trophy, `#1 PLACE`, `REPLAY`, `HOME` (UI-2L) | Matches structure closely (minus third-party Share/Ad) |

---

## 3. Visual Comparison: Reference vs Current 4 Screenshots

| Screenshot | Current Visual Observation | Reference Comparison | Gap |
| :--- | :--- | :--- | :--- |
| **Full Game** (`media_1796723859903_f6336e62.jpg`) | Dark `#111624` arena, `37 PEGS`, `You 1/21` (`#2`), `AI Bot (Easy) 3/21` (`#1`), `Your Turn` status box, clean pointy-top hex board & interlocking trays | Reference uses `61` pegs by default (`5-6-7-8-9-8-7-6-5`), `15`-token trays (`5-4-3-2-1`), 30s turn timer badge beside P1 card, and `Exit` / `How to play?` pills | Target score `21` vs `15` (backend contract), missing turn timer UI |
| **Player 1 Tray** (`media_1796723859815_d927d9a6.png`) | Right-pointing cyan rack (`21` slots: `6+5+4+3+2+1`). Rightmost apex slot is empty (`1` claimed). Crisp 3D Y-tokens | Matches Triango P1 orientation and apex-first depletion (`f_06.png`), except `21` slots vs `15` and no animated token lift-off | Missing animated token lift-off (`f_05.png`) |
| **Player 2 Tray** (`media_1796723859815_9e18f5c8.png`) | Left-pointing coral rack (`21` slots: `1+2+3+4+5+6`). **Empty slots are at the bottom-right corner** (`3` claimed) | **Mismatch:** In Triango (`f_12.png`, `f_16.png`, `f_29.png`), P2's tray empties from the **left apex inward**, mirroring P1! | **Bug in `TriangleChainTokenTrayView.java`:** `filled = index < remainingCount` iterates `c = 0..5` left-to-right for both trays, so P2 empties from `c=5` (bottom-right) instead of `c=0` (left apex) |
| **Hexagonal Playground** (`media_1796723859816_063b1b12.png`) | Pointy-top beveled hex board, `180°/-60°/+60°` Y-slots, hollow twin-rail neon bands, 3D Y-tokens in claimed triangles, glowing cyan target rings | Very high visual fidelity to Triango (`ref_03_valid_targets.png`, `ref_29_trio.png`) | Target rings vs raised cyan pins (cosmetic); claimed tokens pop in place instead of flying from tray |

---

## 4. Critical Issue A — Token Tray-to-Board Movement Analysis

### Current Architecture Findings
1. **No reserve-token identity or slot-coordinate API:** `TriangleChainTokenTrayView.java` draws `21` slots inline inside `onDraw()` using `index < remainingCount`. It does not expose `getSlotCenterInWindow(int slotIndex)` or allow hiding specific in-flight slot indices while preserving remaining slots.
2. **P2 depletion direction bug:** In `TriangleChainTokenTrayView.onDraw()` (L147–156), `c` runs `0..5` (left-to-right). For `pointRight = false` (P2), `c = 0` is the **left apex** (`1` slot) and `c = 5` is the **right base** (`6` slots). Because `filled = index < remainingCount`, when `remainingCount` drops from `21` to `18`, slots `18, 19, 20` (bottom-right) empty instead of slots `0, 1, 2` (left apex)!
3. **No board triangle center API:** `TriangleChainBoardView.java` computes triangle centroids `(cx, cy)` inline inside `onDraw()` (L415–425) and does not expose `getTriangleCenterInWindow(int triangleId)` or `setHiddenAnimatingTriangles(Set<Integer>)`.
4. **Instantaneous state coupling:** `TriangleChainActivity.applySessionSnapshot()` updates `p1TrayView.setRemainingCount(...)`, `p2TrayView.setRemainingCount(...)`, and `boardView.setSessionState(...)` synchronously in the same frame, so tokens vanish from the tray and appear on the board instantaneously.

### Required Token Flight Architecture (Reference-Accurate)
1. **Determine source slots:** When `TriangleChainFeedbackEngine.EvaluationResult` returns `newlyClaimedTriangleIds` (size `k`, e.g., `1`, `2` for `DUO`, `3` for `TRIO`) for `scoringPlayerIndex`:
   - Identify the `k` apex-most filled slots in `p1TrayView` or `p2TrayView` (`oldRemaining - 1` down to `oldRemaining - k` once P2 indexing is fixed to apex-first).
   - Mark those `k` tray slots and `newlyClaimedTriangleIds` as **in-flight hidden** in the tray and board views so no duplicate or missing token appears.
2. **Coordinate mapping:** Add `getSlotScreenPosition(int slotIndex, int[] outXY)` on `TriangleChainTokenTrayView` and `getTriangleScreenPosition(int triId, int[] outXY)` on `TriangleChainBoardView` (using `getLocationInWindow`).
3. **Overlay Animator (`TriangleChainTokenFlightView`):** A lightweight, non-interactive `View` spanning the `arena` `FrameLayout` that draws `k` 3D Y-tokens (same stroke geometry as tray/board) animating along a slight quadratic Bezier arc (`340ms`–`420ms`, `AccelerateDecelerateInterpolator`, scale `1.0 -> 1.28 -> 1.0`, staggered by `65ms` for `DUO`/`TRIO`), with drop shadow.
4. **Completion & Safety:** On animation end (or `cancel()` on `onDestroy` / rematch / rapid snapshot), clear in-flight hidden sets and commit visual state so tray count, board ownership, and score **always** match authoritative `SessionState` even if cancelled mid-flight.

---

## 5. Critical Issue B — Gameplay Animation Gap Analysis

| Event | Existing Implementation | Reference Behavior | Missing Behavior & Required Animation | Approx. Ref Duration | Required Sound | State Changes & Required Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Select valid move / peg highlight** | `TriangleChainBoardView` draws cyan target rings + `pulseAnimator` (`900ms`) | Glowing cyan vertical pins on 3-step targets + radial aura | Optional raised pin cap on target pegs; existing ring pulse is functional | Continuous (`~900ms`) | Subtle click/none | Local UI selection state only; `BoardView` selection test |
| **Band placed & revealed** | `bandAnimator` (`210ms` `DecelerateInterpolator` endpoint interpolation) | Band snaps cleanly around end pegs | Already matches well; coordinate end with token flight start | `~180–220ms` | Band-snap pop | `coveredEdges` & `placedBands` updated; `LocalEngine` test |
| **Triangle completed & claimed** | `claimAnimator` (`300ms` `OvershootInterpolator`) scales Y-token in place | Token lifts from tray, flies to triangle, lands with subtle glow | **Missing:** `TriangleChainTokenFlightView` Bezier arc (`380ms`) + landing pop (`140ms`) | `~380–450ms` | Chime / marimba plink | Hide in-flight tri IDs until flight lands; `FeedbackEngine` + flight cancel test |
| **Reserve token moves to board** | Instant `setRemainingCount()` redraw | Token lifts (`1.25x` scale) out of apex slot & flies to board | **Missing:** `getSlotScreenPosition` + hidden in-flight slot mask + flight view | `~380ms` | Included in claim chime | `p2` apex-first slot ordering fix + `TokenTrayView` slot unit test |
| **Score changes** | `tvP1Score.setText(...)` instant update | Score increments as token lands, rank pill `#1`/`#2` swaps | Sync score/rank bump pulse (`180ms` scale `1.15 -> 1.0`) when token lands | `~180ms` | None extra | Authoritative score unchanged; rank swap unit test |
| **Combo announcement (`DUO`/`TRIO`/`TRIANGO`)** | `TriangleChainComboView` (`-28°` tilt, radial glow, `220ms` in + `1200ms` hold + `260ms` out) | Tilted chunky text near scoring tray with radial glow burst | Already implemented in UI-2L; align trigger with token flight landing | `~1400ms` | Spoken `"Duo"` / `"Trio"` / `"Triango"` | `TriangleChainFeedbackEngineTest` (5/5 passing) |
| **Turn changes** | `styleDarkPlayerCard` border highlight + `tvTurnBanner` text update | Active tray rim glows bright; inactive dims; timer resets to `30s` | Add tray border glow intensity toggle (`setActiveTurn(boolean)`) | `~150ms` | None | Turn index flips only on server/local engine snapshot |
| **Bot thinking & move** | `BOT_MOVE_DELAY_MS = 650L` (`TriangleChainActivity.java:36`) | Bot waits `~1.0–1.2s` after human move/claim finishes before placing | Increase presentation delay to `1050ms` + wait for active token flight to finish | `~1050–1300ms` | Band-snap pop on placement | Must NOT delay multiplayer; cancel cleanly on `onDestroy`/exit |
| **Game ends** | `layout_tc_result_overlay` (`260ms` alpha/scale fade) | Dimmed backdrop + `WINNER` + trophy + `#1` score + `REPLAY`/`HOME` | Implemented in UI-2L; ensure victory overlay waits `~500ms` after final `TRIANGO` token lands | `~260ms` | Victory fanfare | `hasHandledFinish()` prevents duplicate overlay/audio |
| **Replay starts** | `startNewLocalBotMatch()` / `rematch()` resets state immediately | Clean `00`–`00` board and full trays | Cancel any active `TokenFlightView` animations before resetting | Immediate | None | `resetForNewSession` + zero stale flight particles |

---

## 6. Critical Issue C — Bot Pacing & Difficulty Analysis

### Current Implementation Audit (`TriangleChainBotEngine.java` & `TriangleChainActivity.java`)
- **Decision Computation:** Runs off the UI thread on `botExecutor` (`Executors.newSingleThreadExecutor()`).
  - **EASY (`chooseEasyMove`):** Uniformly random pick from `getLegalMoves()`.
  - **MEDIUM (`chooseMediumMove`):** 1-ply evaluation (`claims * 100 - newTwoEdgeThreats * 18 + centrality * 1.5 + jitter(1.8)`), with immediate winning-move shortcut (`botScore + eval.claims >= targetScore`).
  - **HIGH (`chooseHighMove`):** Sorts all legal moves by 1-ply `quickScore`, then performs **2-ply lookahead** on the top `24` (`HIGH_TOP_CANDIDATES`) candidates, penalizing the opponent's strongest immediate reply (`- oppMaxClaims * 95`).
- **Verdict on Difficulty Differentiation:** **Genuine algorithmic differentiation exists** across Easy, Medium, and High (`TriangleChainBotEngineTest`: 5/5 passing).
- **Presentation Pacing Problem:** `TriangleChainActivity.java:36` hardcodes `BOT_MOVE_DELAY_MS = 650L` measured from `handleLocalBotHumanMove()` **before** animations finish. When a human claims a triangle (`300ms`–`420ms` animation + combo banner), `650ms` expires almost immediately as the animation ends, making the Bot feel rushed.
- **Required Improvement:** Separate `BotTurnPresentationPolicy`:
  1. Compute `botEngine.chooseMove()` immediately in background (`0ms` artificial compute throttle).
  2. Schedule presentation **after** human band + token flight animations complete (`~420ms` if claiming, `~220ms` if non-claiming) **plus** a natural thinking window (`900ms`–`1250ms` depending on phase/difficulty), while keeping `isBotThinking = true` and showing `"AI Bot Thinking..."`.
  3. **Multiplayer untouched:** Online multiplayer still applies server snapshots immediately on receipt.

---

## 7. Critical Issue D — Rules, Scoring & Draw Conditions Analysis

### Explicit Rules Table (Triango Reference vs Quacky Implementation)

| Rule | Reference Evidence (`triango_game_schreen_record.mp4`) | Current Implementation (`TriangleChainLocalEngine.java`, `TriangleChainBoardConfig.java`) | Difference / Risk |
| :--- | :--- | :--- | :--- |
| **Triangle completion** | Unit triangle claimed when all 3 bounding unit edges are covered | `coveredEdges.contains(tri.e0 && tri.e1 && tri.e2)` (`L161–163`) | **Match** |
| **Score awarded per triangle** | `+1` point per newly claimed unclaimed triangle | `score += claimedIds.size()` (`L170`) | **Match** |
| **Multiple triangles in 1 move** | Allowed (`DUO` = `+2`, `TRIO` = `+3`) | Loops over all `topology.triangles`, claims all newly completed (`L159–167`) | **Match** |
| **DUO / TRIO scoring** | `+2` (`DUO` at `00:12`), `+3` (`TRIO` at `00:33`) | `delta == 2 -> COMBO_DUO`, `delta == 3 -> COMBO_TRIO`, `delta >= 4 -> CLAIM_MULTI_SILENT` | **Match** |
| **TRIANGO condition** | Triggered when player reaches `15` triangles (`00:57.1`) | Triggered when `score >= targetScore` (`21`) and status becomes `FINISHED` | **Target score differs (`15` vs `21`)** |
| **Player turn after scoring** | **Alternates** every move (`YOU` scores at `00:05`, Bot still moves next at `00:07`; Bot scores `DUO` at `00:12`, `YOU` still moves next) | Alternates every move (`next.currentTurnIndex = (playerIdx == 0) ? 1 : 0`, `L203`) | **Match** |
| **Win condition** | First to `15` (`TARGET_SCORE = 15`) | First to `21` (`TARGET_SCORE = 21`, `L186`) | **Target score differs (`15` vs `21`, preserved for backend parity)** |
| **Draw condition** | Not observed in 61s recording | `getLegalMoves().isEmpty()` AND `p0Score == p1Score` (`L190–201`) | **Unresolved in video; safe in `LocalEngine`** |
| **No valid moves (non-tie)** | Not observed in 61s recording | `getLegalMoves().isEmpty()` -> higher score wins (`L192–198`) | **Safe in `LocalEngine`** |
| **Resignation** | Not observed in 61s recording | `ABANDONED`, `winnerId` = non-resigning player, `FeedbackEvent.RESIGNED` (UI-2L) | **Safe** |

### Investigation of User-Reported Scoring / Draw Concern
- **Can scoring `+2`, `+3`, or `+4` cause a false draw in `TriangleChainLocalEngine`?**
  - **No** in `TriangleChainLocalEngine.java` (`L186–201`): `score >= targetScore` (`21`) is checked **before** `getLegalMoves().isEmpty()`, and `isDraw` is only `true` when `getLegalMoves().isEmpty() && p0Score == p1Score`.
  - **Potential edge case on Compact 37-Peg board (`54` triangles total):** Because `54` is small, if both players reach `20–20` (`40` triangles claimed) and one player claims `+2` (`22 >= 21`), `score >= 21` wins cleanly. However, in `TriangleChainFeedbackEngine`, `delta >= 4` emits `CLAIM_MULTI_SILENT` (no combo banner), which could confuse a player expecting feedback on a 4-triangle move, and **multiplayer backend** rules live on the server (`TriangleChainApiClient` only parses server `SessionState` — backend source is not in this workspace or was not modified).
  - **Already-claimed protection:** `if (next.triangleOwners.containsKey(tri.id)) continue;` (`L160`) protects already-claimed triangles.
  - **Bot & Human rule parity:** Both call `TriangleChainLocalEngine.applyMove(...)` (`L636`, `L672`), so rule validation is identical.

---

## 8. Critical Issue E — Audio Event Inventory (`triango_audio.mp3` vs `TriangleChainAudioManager.java`)

| Event | Reference Has Audio? | Approx. Timestamp(s) | Sound Character & Type | Existing Quacky Equivalent (`TriangleChainAudioManager.java`) | Gap / Recommendation |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Background Music** | **Yes** | `00:00` – `01:01` | Gentle upbeat marimba/synth loop (Music) | None | Optional low-volume toggleable loop (requires user approval + original asset) |
| **Button Interaction** | Not distinctly audible over BGM | — | — | None | Optional subtle UI click (`SoundEffect` / haptic) |
| **Peg / Move Selection** | Not distinctly audible | `00:03` | Silent / subtle | Haptic feedback in `BoardView` | Keep haptic; no noisy beep needed |
| **Band Placement** | **Yes** | `00:00.5`, `00:01.4`, `00:07.2` | Crisp rubber-band **pop/snap** (`~80ms`, SFX) | `ToneGenerator(TONE_PROP_BEEP, 55ms)` | Replace harsh DTMF/prop `ToneGenerator` beep with clean original OGG/WAV pop SFX (`SoundPool`) |
| **Token Movement / Claim** | **Yes** | `00:04.2`, `00:12.0` | Ascending marimba **plink/chime** (`~140ms`, SFX) | Shares `TONE_PROP_BEEP` with band placement! | Separate `claim` chime from `band_place` pop using `SoundPool` |
| **DUO** | **Yes** | `00:12.0`, `00:19.2` | Chime + clear spoken **"Duo!"** (Voice + SFX) | `TONE_PROP_ACK` + Android `TextToSpeech.speak("Duo")` | `TextToSpeech` voice quality varies by device; pre-recorded original voice/chime cue or improved chime recommended (pending user approval) |
| **TRIO** | **Yes** | `00:33.2`, `00:37.2` | Chime + clear spoken **"Trio!"** (Voice + SFX) | `TONE_PROP_ACK` + `TextToSpeech.speak("Trio")` | Same as DUO |
| **TRIANGO** | **Yes** | `00:57.1` | Fanfare chord + spoken **"Triango!"** (Voice + SFX) | `playVictoryChime()` + `TextToSpeech.speak("Triango")` | Upgrade to clean `SoundPool` fanfare chord |
| **Victory / Draw** | **Yes** | `00:58.6` | Celebratory chord tail | `playVictoryChime()` / `TONE_PROP_BEEP2` | Replace `ToneGenerator` with `SoundPool` chime |
| **Audio Overlap / Mute** | — | — | Clean mixing | `tts.stop()` interrupts prior speech; `isSoundEnabled` + `RINGER_MODE_SILENT` respected; works on both Human & Bot turns | `SoundPool` (`maxStreams = 4`) prevents `ToneGenerator` clipping/cutoff |

---

## 9. Critical Issue F — Board, Tray & Screen Layout Comparison

- **Matches Reference Well:** Deep `#111624` arena, pointy-top `5-6-7-8-9-8-7-6-5` (61-peg) & `4-5-6-7-6-5-4` (37-peg) hex board, `180°/-60°/+60°` Y-sockets, hollow twin-rail bands, 3D Y-tokens, interlocking top-left P1 & bottom-right P2 trays, compact P1/P2 score cards, and UI-2L tilted combo + victory overlay.
- **Materially Different / Missing:**
  1. **P2 tray depletion order** (`TriangleChainTokenTrayView.java` empties from bottom-right instead of left apex).
  2. **21 tokens vs 15 tokens** (driven by Quacky's `TARGET_SCORE = 21` backend rule).
  3. **30-second turn timer indicator** beside P1/active card (present in Triango, absent in Quacky).
  4. **Active tray rim glow:** Triango brightens the active player's tray border (`f_03.png` vs `f_16.png`); Quacky only highlights the player card, not the tray border.

---

## 10. Tic-Tac-Toe Bot Implementation Roadmap (Future Phase)

- **Current State (`TicTacToeActivity.java`):** `3×3` grid (`TextView[9]`), tightly coupled to `ChatApiClient` (polling/SSE + HTTP moves), no local engine, no bot, no cell pop or winning-line strike animation.
- **Proposed Architecture (preserves Friend Multiplayer 100%):**
  1. **`TicTacToeLocalEngine.java`** (pure Java): Immutable-copy `GameState` (`board[9]`, `currentTurn`, `status`, `winnerSymbol`, `winningLine[3]`, `scores`, `round`), legal move validation, win-line detection (8 triples), draw detection (9 filled, no winner).
  2. **`TicTacToeBotEngine.java`** (pure Java):
     - **EASY:** Random empty cell (with slight center/corner avoidance).
     - **MEDIUM:** Win-in-1, block-in-1, else random/center.
     - **HARD:** Full **Minimax with depth penalty** (unbeatable; prefers fastest win / slowest loss).
  3. **`TicTacToeActivity.java` updates:** Add `EXTRA_GAME_MODE` (`MULTIPLAYER` / `BOT`) & `EXTRA_BOT_DIFFICULTY`; branch move/rematch/end-game on `GameMode` (mirroring `TriangleChainActivity`), add `650–900ms` bot thinking delay (`isBotThinking` lock), cell `OvershootInterpolator` pop animation (`200ms`), and a lightweight winning-line overlay view (`280ms` stroke reveal).
  4. **Setup Integration:** Enable `card_mode_bot` + `DIFFICULTY` step for `GameType.TIC_TAC_TOE` in `GameSetupStateMachine` & `GameSetupActivity`.

---

## 11. Snakes & Ladders Bot Implementation Roadmap (Future Phase)

- **Current State (`SnakesAndLaddersActivity.java`):** Already has `SnakesLaddersBoardConfig`, `SnakesLaddersBoardView`, `SnakesLaddersDiceView`, and `SnakesLaddersAnimationController` (versioned snapshots + `actionId` deduplication + sequential queue). Only `SnakesLaddersApiClient` networking is missing an offline counterpart.
- **Proposed Architecture (preserves Friend Multiplayer 100%):**
  1. **`SnakesLaddersLocalEngine.java`** (pure Java): Local `SessionState` (`1..100` positions, dice roll `1..6`, exact-100 finish rule, snake/ladder transitions from `SnakesLaddersBoardConfig`, extra-turn-on-6 if matching backend rule, `stateVersion++`, unique `actionId`).
  2. **Difficulty Handling:** Snakes & Ladders is pure chance (`1–6` dice). **Do NOT invent fake difficulty levels** (no rigged dice!). Support a single `"Play with Bot"` mode (skipping `DIFFICULTY` step in `GameSetupStateMachine`!).
  3. **Bot Turn Presentation:** After human's `SnakesLaddersAnimationController` finishes step-by-step movement + snake/ladder slide (`onQueueDrained`), wait `800ms` (`"AI Bot Rolling..."`), trigger `diceView` roll animation (`~550ms`), then feed bot's `SessionState` into the exact same `animationController.onSessionSnapshot(afterBot, true)` so step-by-step hop, snake descent, ladder climb, and sound work identically to multiplayer!

---

## 12. Architecture & Performance Recommendations

- **Do NOT add heavy game engines (Unity/LibGDX/Lottie bloat).** Use native Android `ValueAnimator` + `Canvas` (`TriangleChainTokenFlightView`, `SoundPool`).
- **Pre-allocate all `Paint` and `Path` objects** outside `onDraw()` (zero per-frame allocations during 60fps flight).
- **Lifecycle & Cancellation:** Cancel all animators and `Handler` callbacks in `onDestroy()` / `onDetachedFromWindow()` / `startNewLocalBotMatch()` / `rematch()`, and guard callbacks with `!isFinishing() && !isDestroyed()`.
- **Accessibility:** Respect `Settings.Global.ANIMATOR_DURATION_SCALE == 0` (skip flight duration and commit immediately if system animations are disabled).

---

## 13. File-by-File Implementation Map & Priority Matrix

| Priority | Problem | Impact | Required Phase | Dependency |
| :--- | :--- | :--- | :--- | :--- |
| **P0** | **P2 Tray Depletion Order Bug** (`TriangleChainTokenTrayView.java` empties bottom-right instead of left apex) | Visual correctness mismatch on every P2 claim | **UI-2N** | None |
| **P0** | **Token Tray-to-Board Flight Animation** (`TriangleChainTokenFlightView` + slot/triangle screen coords + in-flight masking) | Core reference feel ("tokens fly from tray to board") | **UI-2N** | P2 tray slot indexing fix |
| **P1** | **Bot Pacing & Animation Sequencing** (decouple `BOT_MOVE_DELAY` from `650ms` fixed timer; wait for token flight + `~1050ms` thinking window) | Eliminates rushed Bot turns | **UI-2N** | Token flight completion callback |
| **P1** | **Audio Upgrade (`SoundPool` SFX)** (distinct band-snap, claim-plink, and fanfare cues replacing `ToneGenerator` beeps) | Crisp, non-harsh arcade audio | **UI-2O** | User approval on original SFX/voice |
| **P2** | **Active Tray Rim Glow & 4+ Combo Feedback** (`setActiveTurn` on tray + `4+` combo banner check) | Polish & clarity | **UI-2O** | None |
| **P2** | **Tic-Tac-Toe Bot Mode** (`TicTacToeLocalEngine`, `TicTacToeBotEngine` Easy/Med/Hard, cell/win animations, `GameSetupStateMachine` wiring) | Playable offline Tic-Tac-Toe vs Bot | **UI-2P** | None (independent) |
| **P2** | **Snakes & Ladders Bot Mode** (`SnakesLaddersLocalEngine`, Bot roll loop into `SnakesLaddersAnimationController`, `GameSetupStateMachine` wiring) | Playable offline Snakes & Ladders vs Bot | **UI-2Q** | None (independent) |

---

## 14. Test Plan & Acceptance Criteria (For Upcoming Phases)

- **UI-2N:** `TriangleChainTokenTrayViewTest` (P1 & P2 apex-first slot mapping), `BotTurnPacingTest` (no premature bot move during flight; cancellation on destroy), live emulator capture of token mid-flight (`P1` and `P2` `DUO`).
- **UI-2O:** `TriangleChainAudioManagerTest` (mute, silent ringer, no overlap crash, Human & Bot turn parity).
- **UI-2P:** `TicTacToeLocalEngineTest` + `TicTacToeBotEngineTest` (Hard Minimax never loses; win-line & draw detection) + live emulator verification.
- **UI-2Q:** `SnakesLaddersLocalEngineTest` (exact-100, snakes/ladders, no rigged dice) + live emulator verification.

---

## 15. Unresolved Questions & Approval Checklist (Section 12)

### A. What is already correct
- Pointy-top 61-peg & 37-peg hex board geometry, `180°/-60°/+60°` Y-sockets, hollow twin-rail neon bands, 3D Y-tokens, P1 tray orientation & apex-first depletion, `TriangleChainLocalEngine` rules & `TriangleChainBotEngine` 3-difficulty AI, `GameSetupActivity` setup flow, and UI-2L tilted `DUO`/`TRIO`/`TRIANGO` + `WINNER` overlay.

### B. What is incomplete
- Reserve token tray-to-board flight animation (`TriangleChainTokenFlightView` + coordinate hooks).
- Bot pacing coordination with human claim animations (`~1050ms` after animation end vs `650ms` overlapping).
- Active tray border glow and clean `SoundPool` SFX assets.
- Bot modes for Tic-Tac-Toe and Snakes & Ladders.

### C. What is demonstrably incorrect
- **`TriangleChainTokenTrayView.java` P2 depletion order:** Coral tokens empty from the bottom-right (`index 20 -> 0`) instead of the left apex (`index 0 -> 20`), visible in `media_1796723859815_9e18f5c8.png` vs reference `f_12.png`/`f_29.png`.

### D. What cannot be established from the reference
- Whether Triango declares a **draw** if the board fills without reaching target score, or awards victory to the higher score.
- Exact **resignation** behavior and UI in Triango (not present in the 61s video).
- Exact **multiplayer** network sync behavior in Triango (video shows `YOU` vs `BOT`).

### E. What requires the user's decision
1. **Target Score (`21` vs `15`):** Keep Quacky's `TARGET_SCORE = 21` (matching existing backend multiplayer & `6-5-4-3-2-1` trays) or change both client & backend to `15` (`5-4-3-2-1` trays like Triango)? *(Recommended: keep `21` to avoid breaking backend/multiplayer contracts.)*
2. **30-Second Turn Timer:** Should Quacky add a 30s turn countdown timer in Bot/Multiplayer modes, or keep untimed turns?
3. **Audio Assets & BGM:** Approve replacing `ToneGenerator` beeps with original open/synthesized `SoundPool` pop/chime/fanfare WAV/OGG assets, and confirm whether you want a toggleable marimba BGM loop and whether to keep Android `TextToSpeech` or use synthesized/recorded `"Duo"` / `"Trio"` / `"Triango"` cues.

### F. Recommended Implementation Order
1. **Phase UI-2N:** Fix P2 tray depletion order + implement `TriangleChainTokenFlightView` + natural Bot pacing (`~1050ms` post-animation).
2. **Phase UI-2O:** Upgrade `TriangleChainAudioManager` to `SoundPool` SFX + active tray rim glow (+ optional 30s timer if approved).
3. **Phase UI-2P:** Implement Tic-Tac-Toe Bot mode (`Easy` / `Medium` / `High` Minimax) + animations.
4. **Phase UI-2Q:** Implement Snakes & Ladders Bot mode (honest single-mode AI reusing `SnakesLaddersAnimationController`).
