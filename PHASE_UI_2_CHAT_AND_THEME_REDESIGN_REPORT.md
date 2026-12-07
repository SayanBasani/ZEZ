# PHASE UI-2 — CHAT EXPERIENCE REDESIGN & THEME-AWARE DESIGN SYSTEM REPORT

**Date:** 2026-12-07  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid` — `com.zez.app`)  
**Scope:** Shared design tokens, Chat List & Conversation UI polish, Game Invitation Card & Overflow Menu refinement, and non-destructive Theme-Aware Wallpaper rendering (no backend, OTA, version, signing, or `Zez` changes).

---

## 1. Files Inspected

- [attrs.xml](QuackyAndroid/app/src/main/res/values/attrs.xml)
- [ThemeManager.java](QuackyAndroid/app/src/main/java/com/zez/app/theme/ThemeManager.java)
- [view_chats.xml](QuackyAndroid/app/src/main/res/layout/view_chats.xml)
- [item_chat_conversation.xml](QuackyAndroid/app/src/main/res/layout/item_chat_conversation.xml)
- [activity_chat.xml](QuackyAndroid/app/src/main/res/layout/activity_chat.xml)
- [item_message_incoming.xml](QuackyAndroid/app/src/main/res/layout/item_message_incoming.xml)
- [item_message_outgoing.xml](QuackyAndroid/app/src/main/res/layout/item_message_outgoing.xml)
- [bg_bubble_incoming.xml](QuackyAndroid/app/src/main/res/drawable/bg_bubble_incoming.xml) & [bg_bubble_outgoing.xml](QuackyAndroid/app/src/main/res/drawable/bg_bubble_outgoing.xml)
- [ChatMessageAdapter.java](QuackyAndroid/app/src/main/java/com/zez/app/adapter/ChatMessageAdapter.java)
- [ChatActivity.java](QuackyAndroid/app/src/main/java/com/zez/app/ChatActivity.java)
- [ChatWallpaperManager.java](QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/ChatWallpaperManager.java)
- [WallpaperPreferences.java](QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/WallpaperPreferences.java)
- [WallpaperRepository.java](QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/WallpaperRepository.java)

---

## 2. Files Modified & Created

- **Created:** [dimens.xml](QuackyAndroid/app/src/main/res/values/dimens.xml) — Centralized spacing (`space_xxs`..`space_xl`), corner-radius (`radius_card`, `radius_bubble`, `radius_bubble_tail`, `radius_bubble_grouped`, `radius_input`, `radius_pill`), typography (`text_screen_title`..`text_timestamp`), and touch-target (`touch_target_min=44dp`) tokens.
- **Created:** [bg_bubble_incoming_grouped.xml](QuackyAndroid/app/src/main/res/drawable/bg_bubble_incoming_grouped.xml) & [bg_bubble_outgoing_grouped.xml](QuackyAndroid/app/src/main/res/drawable/bg_bubble_outgoing_grouped.xml) — Tighter inner corners (`@dimen/radius_bubble_grouped`) for consecutive grouped messages.
- **Modified:** [bg_bubble_incoming.xml](QuackyAndroid/app/src/main/res/drawable/bg_bubble_incoming.xml) & [bg_bubble_outgoing.xml](QuackyAndroid/app/src/main/res/drawable/bg_bubble_outgoing.xml) — Unified `@dimen/radius_bubble` (`18dp`) & `@dimen/radius_bubble_tail` (`5dp`) with subtle `0.8dp` incoming stroke.
- **Modified:** [view_chats.xml](QuackyAndroid/app/src/main/res/layout/view_chats.xml) & [item_chat_conversation.xml](QuackyAndroid/app/src/main/res/layout/item_chat_conversation.xml) — Refined search bar proportions, `44dp` overflow touch target, and consistent `@dimen/` list row spacing.
- **Modified:** [item_message_incoming.xml](QuackyAndroid/app/src/main/res/layout/item_message_incoming.xml) & [item_message_outgoing.xml](QuackyAndroid/app/src/main/res/layout/item_message_outgoing.xml) — Added `lineSpacingExtra="2dp"` on message bodies, `maxLines`/`ellipsize` on game titles/subtitles, and theme-aware `?attr/colorThemePrimary` / `?attr/colorThemeOnPrimary` pill CTAs.
- **Created:** [WallpaperThemeAdapter.java](QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/WallpaperThemeAdapter.java) — Pure-Java non-destructive HSL/luminance adaptation (`adaptColorForDarkMode`, `adaptPatternAccentForDarkMode`, `computeEffectiveDim`, `computeEffectiveBrightness`).
- **Modified:** [ChatWallpaperManager.java](QuackyAndroid/app/src/main/java/com/zez/app/wallpaper/ChatWallpaperManager.java) — Integrated `ThemeManager.isDarkMode(context)` + `WallpaperThemeAdapter` into `applyWallpaper`, `buildDrawable`, and `applyCustomImage`.
- **Created:** [ChatWallpaperThemeTest.java](QuackyAndroid/app/src/test/java/com/zez/app/wallpaper/ChatWallpaperThemeTest.java) — Deterministic JUnit 4 verification of Dark Mode wallpaper adaptation and Light Mode preservation.

---

## 3. Existing Functionality Preserved

- All 5 bottom-navigation tabs, search, overflow menus (including `View contact`, `Search`, `Media, links, and docs`, `Mute notifications`, `Secret mode`, `Chat wallpaper`, `Clear chat`), attachment handlers, reply previews, delivery ticks, message grouping, Snakes & Ladders animation sync (Phase UI-1), Triangle Chain, calling, themes, accent colors, and font scaling remain intact.

---

## 4. Theme-Aware Wallpaper Implementation

- Original `ChatWallpaperModel` JSON preferences (`WallpaperPreferences`) and user gallery files are **never** mutated or overwritten.
- In **Light Mode**, original colors, pattern intensity, brightness, and dim values are preserved untouched.
- In **Dark Mode**, light-mode wallpapers (`!model.isDarkFriendly()`) are adapted non-destructively at render time:
  - `SOLID` / `GRADIENT` / `DOODLE` / `BUILTIN_IMAGE`: HSL lightness of `primaryColor` is clamped to `[0.10, 0.20]` (rich dark tinted surface, never flat `#000000`) and `secondaryColor` to `[0.18, 0.34]` with `patternIntensity * 0.72f`.
  - `CUSTOM_IMAGE`: Brightness is capped (`<= 0.58f`) and dim scrim floored (`>= 0.25f`) so bright photos stay recognizable without glaring white highlights.
- `ChatActivity.onResume()` refreshes `applyEffectiveWallpaper()` immediately on Light/Dark/System mode switches.

---

## 5. Tests Executed & Exact Results

| Check | Scope | Status | Details |
|---|---|---|---|
| `QuackyAndroid` `.\gradlew.bat assembleDebug testDebugUnitTest --no-daemon` | Automated (Build + JUnit 4) | **`PASS`** | `Q_UI2_BUILD=0` (includes `ChatWallpaperThemeTest`, `SnakesLaddersAnimationTest`, `TriangleChainBoardConfigTest`) |
| `emulator-5556` install & Light/Dark UI verification | Emulator UI | **`PASS`** | Installed `app-debug.apk`; verified Chats list, Conversation, Overflow Menu, Wallpaper Picker, and Classic Sand Doodle Light -> Dark live adaptation |
| Physical multi-device & full accent/font matrix | Physical Hardware | **`NOT TESTED`** | Only `emulator-5556` attached |

---

## 6. Screenshots Captured & Visually Inspected

1. `ui2_main_light.png` & `ui2_main_dark.png` — Chats list in Light Mode & Dark Mode (`PASS`).
2. `ui2_chat_light.png` & `ui2_chat_dark.png` — Long conversation with text, date separators, game invitation cards, and game summaries in Light & Dark Mode (`PASS`).
3. `ui2_chat_overflow_dark.png` — Chat overflow menu with all 7 preserved actions in Dark Mode (`PASS`).
4. `ui2_wallpaper_picker.png` — Wallpaper Picker with categories, preview, and per-chat controls (`PASS`).
5. `ui2_wp_sand_light.png` & `ui2_wp_sand_dark.png` — Same `Classic Sand Doodle` wallpaper in Light Mode (`#EFEAE2`) vs Dark Mode (rich warm-dark adapted surface with visible doodle pattern and high bubble contrast) (`PASS`).

---

## 7. Known Limitations

- Two-device physical testing and exhaustive testing across all 8 theme palettes x 7 accent colors remain `NOT TESTED` on physical hardware.
- In `ui2_chat_light.png`, expired game invite pills still use the active CTA tint; muting `"Expired"`/`"Declined"` CTA tint can be added cleanly in a follow-up pass.
