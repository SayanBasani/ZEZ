# Triangle Chain — Reference Video Analysis & Gap Comparison

**Reference Source:** `Screenrecording_20261207_215159_com.highqualitygames.triango.mp4` (60 seconds, `00:00`–`01:00`)  
**Comparison Target:** `QuackyAndroid` (`TriangleChainActivity.java`, `TriangleChainBoardView.java`, `TriangleChainBoardConfig.java`, `activity_triangle_chain.xml`)  
**Status:** Analysis Only — **No source code modified; awaiting approval before implementation.**

---

## 1. Confirmed Reference Video Observations (Step-by-Step)

### A. Visual & Board Geometry (`00:00`–`00:03`)
- **Theme & Palette:** Dark navy/midnight slate UI (`#161D2E`–`#283248`) with a 3D-beveled hexagonal board.
- **Board Lattice:** **61-peg hexagonal grid** (5 pegs along top/bottom flat edges, widening to 9 pegs across the middle row: `5+6+7+8+9+8+7+6+5 = 61`).
- **Peg Sockets:** Recessed 3-pronged Y-shaped dark sockets rather than plain dots.
- **Player Colors:**
  - **Player 1 (`YOU`, Top-Left):** Cyan / electric sky blue glowing bands and triangular wedge tokens.
  - **Player 2 (`BOT`, Bottom-Right):** Coral red / neon red glowing bands and triangular wedge tokens.
- **Token Trays & Player Cards:**
  - Each player has a triangular token tray holding **15 triangular tokens** (`1+2+3+4+5 = 15`), positioned at the top-left (Player 1) and bottom-right (Player 2) corners around the hex board.
  - Player cards display: player label (`YOU` / `BOT`), avatar, live rank badge (`#1` / `#2` swapping dynamically as scores change), score (`00`..`15`), and a **30-second turn countdown** (`29`, `28`, `27`, `26`, `25`...).
- **Top Controls (`00:00`):** Settings (`⚙`), `Exit`, `How to play?`, and `HINT` button (top-right). (Bottom banner ad is third-party monetization and not applicable to QuackyAndroid.)

### B. Gameplay Flow & Interactions (`00:00`–`00:57`)
1. **Band Placement (`00:00`–`00:03`):**
   - Players take turns stretching a **4-peg straight band** (3 unit steps).
   - Touching a start peg (`00:03`) highlights valid 3-step destination pegs with **glowing blue rings** and draws a live glowing band preview to the finger.
   - Releasing on a valid peg snaps the band onto the board (`00:04`).
2. **Token Claiming & Scoring (`00:04`–`00:56`):**
   - Whenever a placed band completes one or more unit triangles, triangular tokens **fly/animate from that player's tray onto the claimed board triangles**, and the tray count decreases while the score increments (`00 -> 01`, `01 -> 03`, etc.).
   - **Combo Announcements (Observed Every Time Multiple Triangles Are Claimed in One Move):**
     - **+1 triangle (`00:04`):** Subtle `"pop"` sound only; no voice banner.
     - **+2 triangles in one move (`00:12`, `00:20`, `00:24`, `00:35`, `00:51`):** Floating **`DUO`** text burst near the claiming player's tray + spoken **`"DUO"`** voice announcement.
     - **+3 triangles in one move (`00:29`, `00:39`, `00:43`, `00:48`):** Floating **`TRIO`** text burst near the claiming player's tray + spoken **`"TRIO"`** voice announcement.
     - *(Note: +4 triangles in one move was not observed in the recording.)*
3. **Win Condition & End-of-Game (`00:56`–`01:00`):**
   - At `00:56`, Player 1 is at `14` with 1 blue token remaining in the tray.
   - Placing the final band claims 1 triangle (`14 -> 15`), emptying Player 1's tray.
   - **`TRIANGO`** banner + spoken **`"TRIANGO"`** announcement plays (`00:57`), followed by a **`WINNER`** trophy overlay (`00:58`) with `REPLAY` and `HOME` actions (plus a `SHARE NOW` promo popup at `00:59`).

### C. Sound & Audio Cues Observed
- Soft background music loop throughout gameplay.
- Crisp `"pop"` / `"snap"` SFX on band placement and token placement (`00:04`–`00:56`).
- Spoken female voice clips for **`"DUO"`** (`+2` move), **`"TRIO"`** (`+3` move), and **`"TRIANGO"`** (win at `15`).
- Victory fanfare chime at `00:58`–`00:59`.

### D. Unclear / Not Observed in Recording
- Invalid-move visual/audio feedback (no invalid move was attempted in the video).
- Behavior of `HINT` button, `Settings` dialog, or `How to play?` modal (none were tapped).
- Whether `+4` or `+5` single-move combos have a distinct voice clip (`QUAD` etc.), as none occurred.
- Exact behavior when a 30-second turn timer expires (`00:00`–`00:57` all moves happened within 5 seconds).

---

## 2. Comparison with Existing `QuackyAndroid` Implementation

| Feature / Area | Reference Video (`Triango`) | Current `QuackyAndroid` (`TriangleChain*`) | Status / Gap |
|---|---|---|---|
| **Board Geometry** | 61-peg hex (`5-6-7-8-9-8-7-6-5`) | `STANDARD_61` (`radius=4`) + `COMPACT_37` (`radius=3`) | **Partial match** — geometry matches; lacks 3D beveled hex board & Y-slot peg aesthetic. |
| **Target Win Score** | **15 triangles** (`1+2+3+4+5` tray) | **`TARGET_SCORE = 21`** (`TriangleChainBoardConfig.java` & backend) | **Different** — keeping `21` preserves backend/UI-2B rules unless explicitly changed. |
| **Player Colors** | Cyan Blue (`YOU`) vs Coral Red (`BOT`) | Blue `#2563EB` vs Red `#EF4444` | **Matches** (can refine glow/neon contrast to match dark board). |
| **Token Trays & Rank Badges** | Corner triangular trays showing remaining tokens + live `#1`/`#2` badge | Standard rectangular P1/P2 score cards (`0 / 21`) | **Missing** — no corner token trays, flying token animation, or `#1`/`#2` rank swap. |
| **Touch / Drag Interaction** | Tap/drag start peg -> glowing target rings + live band preview | Tap/drag start peg -> green target rings + live band preview (fixed in UI-2B) | **Matches** functionally; can polish band glow & peg ring animation. |
| **Combo & Milestone Feedback** | **`DUO`** (`+2` move), **`TRIO`** (`+3` move), **`TRIANGO`** (win) visuals + voice | None | **Missing** — no combo detection, floating text burst, or voice/SFX feedback. |
| **Sound Effects & Voice** | Pop SFX, voice (`DUO`, `TRIO`, `TRIANGO`), victory chime, mute toggle | None | **Missing** — no sound effects, TTS/audio clips, or sound toggle in `TriangleChainActivity`. |
| **End-of-Game & Rematch** | `WINNER` trophy overlay with `REPLAY` & `HOME` | Turn banner updates to `You Won!`, bottom `Rematch` & `Back to Chat` buttons | **Partial** — lacks dedicated Victory/Result overlay with animations & confetti/glow. |
| **Turn Timer UI** | 30s countdown per turn | None on client | **Not implemented** (would require backend timer or client-side display only). |

---

## 3. Recommendations for Phase UI-2F (Awaiting Approval)

1. **Preserve Backend Rules (`TARGET_SCORE = 21`) & UI-2B Fixes:** Keep server-authoritative `21`-triangle win target, `STANDARD_61` / `COMPACT_37` topologies, monotonic `stateVersion` sync, and `ScrollView` touch-interception fixes intact.
2. **Board & Visual Upgrade (`TriangleChainBoardView.java` + `activity_triangle_chain.xml`):**
   - Adopt the reference dark-navy beveled hex board aesthetic with Y-shaped/recessed peg sockets, glowing Cyan (`#22B8FF`) and Coral Red (`#FF4D4D`) bands with rounded caps, and animated target peg rings.
   - Add corner player token indicators / `#1` & `#2` rank badges and `How to Play` + `Sound` toggle buttons in the top bar.
3. **Gameplay Animations:**
   - Smooth band-snap & newly-claimed triangle fill/pop animation driven strictly by authoritative `SessionState` diffs (never mutating state locally, and guarded against duplicate `stateVersion` events).
4. **Combo & Milestone Feedback (Matching Reference):**
   - Detect authoritative single-move score delta (`delta == 2` -> **`DUO`**, `delta == 3` -> **`TRIO`**, `delta >= 4` -> **`QUAD+`** extension, game win -> **`TRIANGO / WINNER`**) only when `stateVersion` advances.
   - Display floating animated combo badge near the scoring player's card + play crisp local sound effects and TTS/voice announcements (`DUO`, `TRIO`, `TRIANGO`) with mute toggle & full lifecycle cleanup.
5. **Victory / Completion Overlay:**
   - Present a clean `WINNER` / `MATCH DRAW` result overlay with final scores, trophy/victory animation, `Rematch` (`REPLAY`), and `Back to Chat` (`HOME`), guarded so a game cannot finish or announce twice.

---

**Ready for your approval:** Please confirm if you would like me to proceed with implementing these Phase UI-2F changes (keeping the backend `21`-triangle rule intact, or let me know if you want `15` instead).
