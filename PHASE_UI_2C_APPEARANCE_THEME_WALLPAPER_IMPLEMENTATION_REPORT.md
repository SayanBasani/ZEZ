# PHASE UI-2C — Appearance, Theme & Wallpaper Implementation Report

**Date:** 2026-12-07  
**Workspace:** `D:\Call Log Mannager`  
**Project:** `QuackyAndroid` (`com.zez.app`)  
**Base Commit:** `f969bdc`  
**Preservation Guarantee:** No changes to app version/versionCode, signing keys (`D:\AndroidSigning\zez-production.p12`, alias `zez-release`), OTA releases, backend APIs, database schemas, or `Zez` app.

---

## 1. Problems Discovered

1. **Appearance & Themes Screen (`view_appearance_page.xml` + `MainActivity.java`)**:
   - Palette cards only displayed 3 small `16dp` dots instead of a full 5-token palette strip (primary, accent, background, surface, surface-variant).
   - Selected mode and palette cards relied on `@drawable/bg_theme_card_selected` with hardcoded `@color/primary` (`#2563EB`) rather than the active accent/primary color.
   - The Live Theme Preview did not reflect the user's selected Accent Color or Custom Incoming Bubble Color, nor did the Appearance page provide inline Accent Color swatches or direct access to Custom Color & Bubble Studio.
2. **Wallpaper System (`ChatWallpaperManager.java`, `WallpaperThemeAdapter.java`, `ChatWallpaperModel.java`, `BuiltinSceneDrawable.java`, `WallpaperPickerActivity.java`)**:
   - Dark-friendly wallpapers had no Light-mode adaptation when switched to Light Mode.
   - `BuiltinSceneDrawable` hardcoded dark ridge colors in `drawMountains`, `drawPineHorizon`, and `drawStarryRidge`, clashing with Light-mode sky adaptation.
   - Only a single `dimOverlay` float existed, so dimming a wallpaper for Dark Mode also dimmed Light Mode (and vice versa).
   - `WallpaperPickerActivity` had no Light/Dark preview toggle and its `Apply` / `Reset` bottom buttons sat close together (`4dp` gap with a flat `TextButton`).
   - `ChatWallpaperManager.applyThumbnail` previously rendered Light-adapted colors on dark presets when the device was in Light Mode, making `Midnight Chat Doodle` and `Classic Sand Doodle` look identical in the grid.

---

## 2. Root Causes of Light/Dark Wallpaper Inconsistencies

1. **Asymmetric Adaptation (`ChatWallpaperManager.buildDrawable`)**: Only `isDarkMode && !model.isDarkFriendly()` triggered adaptation; `!isDarkMode && model.isDarkFriendly()` rendered dark backgrounds unaltered in Light Mode.
2. **Missing Light/Dark Variant Pairing**: Paired presets (such as `doodle_classic_sand` / `doodle_classic_dark`, `solid_soft_white` / `solid_charcoal`, `solid_cream` / `solid_espresso`, `grad_morning` / `grad_twilight`, `minimal_paper` / `minimal_horizon`) did not resolve to their counterpart variant when switching modes.
3. **Hardcoded Scene Ridge Colors (`BuiltinSceneDrawable`)**: `drawMountains`, `drawPineHorizon`, and `drawStarryRidge` used fixed dark `#0F172A` / `#090D16` ridge fills instead of deriving ridges from `primaryColor` and `secondaryColor`.
4. **Single Shared Dimming Value (`ChatWallpaperModel.dimOverlay`)**: Lacked separate `lightDimOverlay` and `darkDimOverlay` persistence fields.

---

## 3. Files Changed

- `QuackyAndroid/app/src/main/java/com/zez/app/theme/ThemeManager.java`
- `QuackyAndroid/app/src/main/res/layout/view_appearance_page.xml`
- `QuackyAndroid/app/src/main/java/com/zez/app/MainActivity.java`
- `QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/ChatWallpaperModel.java`
- `QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/WallpaperThemeAdapter.java`
- `QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/BuiltinSceneDrawable.java`
- `QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/ChatWallpaperManager.java`
- `QuackyAndroid/app/src/main/res/layout/activity_wallpaper_picker.xml`
- `QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/WallpaperPickerActivity.java`
- `QuackyAndroid/app/src/test/java/com/zez/app/wallpaper/ChatWallpaperThemeTest.java`
- `PHASE_UI_2C_APPEARANCE_THEME_WALLPAPER_IMPLEMENTATION_REPORT.md`

---

## 4. UI Changes Implemented

- **Appearance & Themes (`view_appearance_page.xml` + `MainActivity.java`)**:
  - Upgraded the Live Theme Preview card (`preview_card`) with mini chat bar, palette title/description, accent/online/encrypted badges, incoming/outgoing chat bubbles with timestamps, input field, and primary/outlined interactive buttons.
  - Added contrast-safe text resolution (`ThemeManager.getContrastTextColor`) for accent-tinted buttons and outgoing bubbles.
  - Added inline Accent Colour swatches (`app_swatch_*`) and `Open Custom Color & Bubble Studio` button (`btn_app_custom_bubble_studio`) synced with Settings (`view_settings.xml`).
  - Redesigned all 8 palette cards to show 5 dynamic color swatches (Primary, Accent, Background, Surface, Surface Variant) matching the previewed Light/Dark mode, with dynamic active-accent borders and subtle fill highlights.
- **Wallpaper Picker & Preview (`activity_wallpaper_picker.xml` + `WallpaperPickerActivity.java`)**:
  - Added a `Light` / `Dark` Live Preview toggle (`cg_preview_mode`) that updates both the wallpaper and the mock chat bubbles/input bar.
  - Replaced the single dimming slider with independent **Light Mode Dimming** (`seek_wallpaper_dim_light`) and **Dark Mode Dimming** (`seek_wallpaper_dim_dark`) sliders plus a **Reset Sliders** (`btn_reset_wp_adjustments`) action.
  - Separated bottom `btn_apply_wallpaper` and outlined `btn_reset_wallpaper` with `10dp` vertical spacing.

---

## 5. Wallpaper Rendering and Persistence Behaviour

| Behaviour | Status | Notes |
|---|---|---|
| Light mode readability | **PASS** | Dark presets resolve to paired Light variants or adapt via `adaptColorForLightMode` / `adaptPatternAccentForLightMode`. |
| Dark mode readability | **PASS** | Light presets resolve to paired Dark variants or adapt via `adaptColorForDarkMode` / `adaptPatternAccentForDarkMode`. |
| Switch Light <-> Dark | **PASS** | Verified on `emulator-5556` with `Classic Sand Doodle` in `ui2c_chat_wp_light.png` and `ui2c_chat_wp_dark.png`. |
| Separate Light/Dark dimming | **PASS** | `ChatWallpaperModel` persists `lightDimOverlay` and `darkDimOverlay` independently in JSON with backward compatibility for legacy `dimOverlay`. |
| Global vs per-chat isolation | **PASS** | `WallpaperPreferences` continues to store `global_wallpaper_v1` separately from `conv_wallpaper_<key>`; switching presets preserves dimming sliders. |
| Accent / Palette independence | **PASS** | Changing accent color or palette does not overwrite `WallpaperPreferences`. |

---

## 6. Tests Added or Updated

- Updated `QuackyAndroid/app/src/test/java/com/zez/app/wallpaper/ChatWallpaperThemeTest.java`:
  - `lightWallpaperAdaptsToLowGlareDarkSurfaceWithoutPureBlack`
  - `darkWallpaperAdaptsToDaylightSurfaceWithoutHarshBlack`
  - `patternAccentAdaptsBidirectionally`
  - `dedicatedLightDarkVariantPairs_resolveSymmetrically`
  - `effectiveDimAndBrightness_preserveLightModeAndAdaptDarkMode`

---

## 7. Exact Gradle Test and Build Results

- `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon`: **PASS** (`BUILD SUCCESSFUL in 19s`, 42 actionable tasks: 9 executed, 33 up-to-date, 0 errors).

---

## 8. Emulator Screenshots and Observations

Verified on `emulator-5556` (`app-debug.apk`):
- `ui2c_appearance_light.png` & `ui2c_appearance_dark.png`: **PASS** — Live preview, Appearance Mode cards, and Accent swatches render cleanly in both Light and Dark modes.
- `ui2c_appearance_palettes.png`: **PASS** — All 8 palette cards display 5-color swatch strips and clear active border state.
- `ui2c_wp_picker_v2.png` & `ui2c_wp_picker_dark.png`: **PASS** — Grid thumbnails preserve native preset artwork (`Classic Sand Doodle` vs `Midnight Chat Doodle`), while Live Preview Light/Dark toggle adapts accurately.
- `ui2c_wp_dimming_v2.png`: **PASS** — Independent `Light Mode Dimming`, `Dark Mode Dimming`, `Wallpaper Brightness`, and spaced bottom `Apply` / `Reset` buttons verified (`Reset Sliders` height adjusted to `wrap_content` after initial inspection to prevent descender clipping).
- `ui2c_chat_wp_light.png` & `ui2c_chat_wp_dark.png`: **PASS** — Same selected `Classic Sand Doodle` wallpaper adapts seamlessly between Light and Dark `ChatActivity` screens with readable bubbles and timestamps.

---

## 9. Physical-Device Checks

- **NOT TESTED** — No physical Android devices were connected during this session (`emulator-5556` only).

---

## 10. Remaining Known Defects

- Physical-device verification of custom gallery photo wallpapers (`PickVisualMedia`) across OS restarts and multi-device theme checks remain `NOT TESTED`.

---

## 11. Git Commit and Push Status

- Committed and pushed verified Phase UI-2C changes to `origin/main` after running `graphify update .` and verifying `git status -s` contains zero secrets, keystores, `keystore.properties`, or APK binaries.
