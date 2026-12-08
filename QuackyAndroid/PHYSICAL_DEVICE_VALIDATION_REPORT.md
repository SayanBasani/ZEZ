# Stage 1 — Quacky Physical Android Device Validation Report

**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Branch:** `main`  
**Latest Audit Commit:** `79bd24b`  
**Game Implementation Baseline:** `fd8a8f5`  
**Stage:** Stage 1 (Testing-Only, No Code Changes, No OTA Published)

---

## 1. Device Model & Android Version

- **ADB Serial:** `10BE5P093A000F9`
- **Manufacturer / Model:** `vivo` `V2338` (`product:V2338i`)
- **Android Version:** Android `16` (API Level `36`)
- **Display:** `1080×2408`, density `440 dpi`

---

## 2. Installed Application Version & `versionCode`

- **Package:** `com.zez.app`
- **Version Name:** `1.0.76`
- **Version Code:** `77` (`minSdk=26`, `targetSdk=34`)
- **Last Update Time on Device:** `2026-12-08 09:41:05`

> [!IMPORTANT]
> Because `lastUpdateTime` is `2026-12-08 09:41:05`, the release-signed APK currently installed on `10BE5P093A000F9` predates **Phase UI-2P** (Tic-Tac-Toe Bot) and **Phase UI-2Q** (Snakes & Ladders Bot). Per Stage 1 safety rules, `com.zez.app` was **NOT** uninstalled, cleared, or overwritten.

---

## 3. Signing Verification Result

- **Installed Package Signature (`dumpsys package com.zez.app`):** `PackageSignatures{4835ad6 version:2, signatures:[b05f25ac], past signatures:[]}` (release-signed).
- **Data & Signing Safety:** Preserved 100% intact; no uninstall, data clear, signing migration, or APK overwrite was performed.

---

## 4. Tests Actually Performed

1. **App Launch & Session Restoration:** Launched `com.zez.app/.MainActivity`; confirmed active logged-in session (`Chats`, `Calls`, `Alarms`, `Gallery`, `Settings`), bottom-tab switching, and opening `DevB` chat (`ChatActivity`).
2. **Unified Game Setup (`GameSetupActivity`):** Opened `Attach → Games` (`Play Together`); verified `Triangle Chain` (`2P · AI BOT`), `Tic-Tac-Toe` (`2P LIVE`), `Snakes & Ladders` (`2P LIVE`), and `Play with Friend` (`Online` presence badge).
3. **Triangle Chain Gameplay (`TriangleChainActivity`):**
   - Selected `Play with Bot` → `Compact Board (37 PEGS)` → tested both `Easy` and `High` difficulty.
   - Tested invalid move rejection (`1` step apart), valid `4`-peg band swipe (`(500, 810) → (500, 1300)`), Bot automatic `4`-peg reply, tray/turn UI, backgrounding (`KEYCODE_HOME`) and foreground restoration (`am start`), and `Exit Match` confirmation back to `ChatActivity`.
4. **Tic-Tac-Toe & Snakes & Ladders Setup Inspection:** Opened `Choose Play Mode` for both games and confirmed `Play with Friend (Online)` is active while Bot mode is absent in the `09:41:05` installed build.

---

## 5. Per-Game Results (On Installed `09:41:05` Build)

| Game | Status on Physical Device | Notes |
| :--- | :--- | :--- |
| **General App & Setup Shell** | **PASS** | Smooth launch, session preserved, responsive touch & navigation, zero crashes. |
| **Triangle Chain** | **PASS (Partial / Bot 37-Peg)** | `37 PEGS` Bot (`Easy` & `High`), invalid-move rejection, `4`-peg band drag, Bot reply, background/resume, and `Exit Match` verified. `61 PEGS`, `Medium`, full win/`DUO`/`TRIO`/`TRIANGO` combo, and multiplayer not exercised in this short session. |
| **Tic-Tac-Toe** | **NOT TESTED (Bot UI-2P absent in installed APK)** | Setup screen (`Play with Friend · Online`) verified; UI-2P Bot mode is not in the `09:41:05` installed APK. |
| **Snakes & Ladders** | **NOT TESTED (Bot UI-2Q absent in installed APK)** | Setup screen (`Play with Friend · Online`) verified; UI-2Q Bot mode is not in the `09:41:05` installed APK. |

---

## 6. Performance & Usability Findings

- **Frame Timing (`dumpsys gfxinfo com.zez.app` during active Triangle Chain session):**
  - `Total frames rendered: 496`
  - `Janky frames: 32 (6.45%)`
  - `90th percentile: 28ms`, `95th percentile: 36ms`, `99th percentile: 101ms`
  - `90th gpu percentile: 7ms`, `95th gpu percentile: 8ms`, `99th gpu percentile: 10ms`
- **Layout & Touch:** No layout clipping, text overflow, or unresponsive controls observed on `1080×2408` (`440 dpi`). Noticeable drag-to-stretch band input worked reliably on the physical touchscreen.
- **Thermal / Battery / ANR:** Normal short-session behavior; no freezes or ANRs.

---

## 7. Crashes, ANRs & Log Findings

- `adb -s 10BE5P093A000F9 logcat -d -s AndroidRuntime:E`: **Zero** uncaught runtime exceptions or crashes observed across the entire test session.

---

## 8. Screenshots & Evidence (`QuackyAndroid/physical-device-validation-evidence/`)

All saved screenshots were inspected and contain no private messages or sensitive account details:

- `01_phys_game_lobby.png` — `Play Together` lobby on vivo V2338 (`Triangle Chain 2P · AI BOT`, `Tic-Tac-Toe 2P LIVE`, `Snakes & Ladders 2P LIVE`)
- `02_phys_tc_37_bot_start.png` — Triangle Chain `37 PEGS`, `Offline Bot · Easy` initial board
- `03_phys_tc_37_played.png` — Triangle Chain `37 PEGS`, `Offline Bot · High` after human `4`-peg band + Bot `4`-peg reply
- `04_phys_ttt_setup_installed_apk.png` — Tic-Tac-Toe `Choose Play Mode` on `09:41:05` APK (`Play with Friend · Online`, pre-UI-2P)
- `05_phys_sl_setup_installed_apk.png` — Snakes & Ladders `Choose Play Mode` on `09:41:05` APK (`Play with Friend · Online`, pre-UI-2Q)

---

## 9. Explicit `NOT TESTED` Items

1. **Phase UI-2P (Tic-Tac-Toe Bot Mode & Winning-Line Animation)** on `10BE5P093A000F9` (not present in `09:41:05` installed APK).
2. **Phase UI-2Q (Snakes & Ladders Bot Mode)** on `10BE5P093A000F9` (not present in `09:41:05` installed APK).
3. **Live Two-Device Multiplayer** across all 3 games (deferred to Stage 2).
4. **Full Triangle Chain `61 PEGS` victory / `DUO` / `TRIO` / `TRIANGO` / BGM & TTS voice playback** on `10BE5P093A000F9`.

---

## 10. Confirmed Bugs & Severity

- **New Crashes / Functional Bugs Found on Device:** **None.**
- **Environment / Build-Version Discrepancy (Informational):** The release-signed `com.zez.app` (`versionCode=77`, `09:41:05`) on `10BE5P093A000F9` does not yet include `fd8a8f5` (UI-2P & UI-2Q). A properly signed release build from `fd8a8f5` (with bumped `versionCode` when ready for release) is required to validate UI-2P/UI-2Q on the physical device.

---

## 11. Final Status

**Status: `PASS WITH LIMITATIONS`**

- General app stability, session restoration, layout/touch responsiveness, Triangle Chain `37 PEGS` Bot gameplay, and background/foreground resume **PASS** on vivo V2338 (`Android 16`) with zero crashes.
- Full physical-device validation of **Tic-Tac-Toe Bot (UI-2P)** and **Snakes & Ladders Bot (UI-2Q)** remains **`NOT TESTED`** on `10BE5P093A000F9` because the installed `09:41:05` release APK predates those phases and could not be overwritten under Stage 1 rules.
