# PHASE UI-2A — COMPLETE UI INVENTORY AND DESIGN SYSTEM AUDIT

**Date:** 2026-12-07  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid` — `com.zez.app`)  
**Git Branch & Commit:** `main` @ `fc42e9e`  
**Inventory Counts:** `119` Java source files, `82` XML layout files (`14` root `Activity` classes)  
**Mode:** Inspection & Design Blueprint Only (zero source code modified)

---

## 1. Complete Screen Inventory & 2. Screen-to-Source-File Mapping

| Screen / Feature | Activity / Host | XML Layout(s) | Adapters & Custom Views | Key Java Classes & Dependencies | Visual Limitations / Findings | Tests |
|---|---|---|---|---|---|---|
| **Main Shell & Bottom Nav** | `MainActivity` (`VERIFIED`) | `activity_main.xml` | `BottomNavigationView`, `AppBar` (`tv_title`, `tv_top_badge`, `btn_music_launcher`) | `MainActivity.java`, `ThemeManager.java` | Clean shell (`OBSERVED`); tab switching swaps 5 views (`view_chats`, `view_calls`, `view_alarms`, `view_gallery`, `view_settings`) | `MainActivity` launch (`PASS` on `emulator-5556`) |
| **Chats List & Search** | `MainActivity` (`VERIFIED`) | `view_chats.xml`, `item_chat_conversation.xml` | `ChatConversationAdapter` | `MainActivity.java`, `ChatConversation.java`, `ChatApiClient.java` | Toolbar & search bar polished in UI-2 (`OBSERVED`); empty/loading states & long-name/preview truncation verified | `ui2_main_light.png`, `ui2_main_dark.png` (`OBSERVED`) |
| **Chat Conversation & Composer** | `ChatActivity` (`VERIFIED`) | `activity_chat.xml`, `item_message_incoming.xml`, `item_message_outgoing.xml`, `item_chat_date_header.xml`, `dialog_attachment_picker.xml`, `dialog_media_links_docs.xml`, `dialog_starred_messages.xml`, `dialog_delete_messages.xml`, `popup_emoji_reactions.xml` | `ChatMessageAdapter` | `ChatActivity.java`, `ChatMessage.java`, `ChatDatabaseHelper.java` | Grouped bubbles, date pills, reply previews, media cards, game cards, and pill composer verified (`OBSERVED`); expired game invite CTA pill still uses primary tint (`OBSERVED`) | `ui2_chat_light.png`, `ui2_chat_dark.png`, `ui2_chat_overflow_dark.png` (`OBSERVED`) |
| **Chat Wallpaper Picker & Preview** | `WallpaperPickerActivity` (`VERIFIED`) | `activity_wallpaper_picker.xml`, `item_wallpaper_card.xml`, `item_wallpaper_category.xml` | `WallpaperAdapter`, `WallpaperCategoryAdapter` | `ChatWallpaperManager.java`, `WallpaperThemeAdapter.java`, `WallpaperPreferences.java`, `WallpaperRepository.java`, `ChatWallpaperModel.java` | Theme-aware Dark Mode adaptation implemented in UI-2 (`VERIFIED`); `Apply to This Chat` & `Reset to Global Default` buttons sit close together at bottom (`OBSERVED`) | `ChatWallpaperThemeTest` (`PASS`), `ui2_wp_sand_light/dark.png` (`OBSERVED`) |
| **Voice & Video Calling** | `CallActivity`, `IncomingCallActivity` (`VERIFIED`) | `activity_call.xml`, `activity_incoming_call.xml`, `view_active_call_banner.xml` | WebRTC / media surface views | `CallActivity.java`, `IncomingCallActivity.java`, `ActiveCallManager.java` | Physical two-device UI & audio/video verification outstanding (`NOT TESTED`) | `NOT TESTED` on physical devices |
| **Calls History** | `MainActivity` (`VERIFIED`) | `view_calls.xml`, `item_app_call.xml` | Call log adapter | `MainActivity.java`, `CallLogHelper.java`, `CallSyncWorker.java` | Search bar height (`42dp`, `13sp`) slightly smaller than Chats search bar (`46dp`, `14.5sp`) (`VERIFIED`) | `NOT TESTED` visually in Phase UI-2A |
| **Alarms** | `MainActivity`, `AlarmFiringActivity` (`VERIFIED`) | `view_alarms.xml`, `item_alarm.xml`, `dialog_edit_alarm.xml`, `activity_alarm_firing.xml` | Alarm adapter | `AlarmHelper.java`, `AlarmRingingService.java` | Inline pill `Select` button & multi-select flow functional (`VERIFIED`) | `NOT TESTED` visually in Phase UI-2A |
| **Gallery, Albums, Viewer, Editor, Storage & PDF** | `MainActivity`, `AlbumDetailActivity`, `ImageViewerActivity`, `ImageEditActivity`, `ManageStorageActivity`, `PdfGeneratorActivity`, `QuickCameraActivity` (`VERIFIED`) | `view_gallery.xml`, `activity_album_detail.xml`, `activity_image_viewer.xml`, `activity_image_edit.xml`, `activity_manage_storage.xml`, `activity_pdf_generator.xml`, `activity_quick_camera.xml`, `dialog_gallery_popup.xml`, `dialog_pdf_files.xml` | Gallery/Album/Filmstrip/PDF adapters | `RecycleBinHelper.java`, `GalleryPopupHelper` | Chip row + TabLayout clean (`VERIFIED`); full visual sweep pending | `NOT TESTED` visually in Phase UI-2A |
| **YMusic Player** | `MusicActivity` (`VERIFIED`) | `activity_music.xml`, `bottom_sheet_music_player.xml`, `bottom_sheet_queue.xml`, `bottom_sheet_track_options.xml`, `view_music_mini_player.xml` | Track/Suggestion/Queue adapters | `MusicActivity.java`, `MusicPlayerService.java` | Launched from `btn_music_launcher` on Chats header (`OBSERVED`) | `NOT TESTED` visually in Phase UI-2A |
| **Contacts** | `ContactsActivity` (`VERIFIED`) | `activity_contacts.xml`, `item_contact_entry.xml`, `item_contact_section_header.xml`, `dialog_add_contact.xml`, `dialog_share_contact.xml`, `dialog_contact_profile.xml` | Contacts adapter | `ContactsActivity.java` | Preserved entry points (`VERIFIED`) | `NOT TESTED` visually in Phase UI-2A |
| **Settings & Sub-Pages** | `MainActivity` (`VERIFIED`) | `view_settings.xml`, `view_appearance_page.xml`, `view_font_page.xml`, `view_hardware_page.xml`, `dialog_chat_theme.xml`, `dialog_color_picker.xml` | `TelemetryGraphView` | `MainActivity.java`, `ThemeManager.java`, `PreferencesHelper.java` | `view_settings.xml` mixes hidden legacy `Spinner` with MaterialCard rows (`VERIFIED`); `Installed: v1.0.1 (Build 2)` placeholder text in XML overridden at runtime (`VERIFIED`) | `NOT TESTED` visually in Phase UI-2A |
| **Tic Tac Toe** | `TicTacToeActivity` (`VERIFIED`) | `activity_tic_tac_toe.xml`, `dialog_games_picker.xml` | 3x3 grid `TextView` cells | `TicTacToeActivity.java`, `GameUiHelper.java`, `ChatApiClient.java` | `sizeBoardCleanly()` uses fixed dp thresholds (`332dp` / `268dp`) (`VERIFIED`) | `NOT TESTED` visually in Phase UI-2A |
| **Snakes & Ladders** | `SnakesAndLaddersActivity`, `SnakesLaddersHistoryActivity` (`VERIFIED`) | `activity_snakes_and_ladders.xml`, `activity_snakes_ladders_history.xml`, `item_sl_history_match.xml` | `SnakesLaddersBoardView`, `SnakesLaddersDiceView` | `SnakesLaddersAnimationController.java`, `SnakesLaddersApiClient.java`, `SnakesLaddersCoordinates.java` | Phase UI-1 deterministic animation sync fixed (`VERIFIED`); live two-device visual check still `NOT TESTED` | `SnakesLaddersAnimationTest` (`PASS`) |
| **Triangle Chain** | `TriangleChainActivity` (`VERIFIED`) | `activity_triangle_chain.xml` | `TriangleChainBoardView` | `TriangleChainApiClient.java`, `TriangleChainBoardConfig.java`, `TriangleChainModels.java` | `Back to Chat` button text tiny with pink stroke (`OBSERVED` in `ui2_wp_sand_light/dark.png`); small pegs (`>=6px`) on `STANDARD_61` (`VERIFIED`); `ScrollView` can compete with vertical drags (`SUSPECTED`); `stateVersion != currentVersion` (`VERIFIED`) | `TriangleChainBoardConfigTest` (`PASS`) |

---

## 3. Existing Feature Preservation Checklist

All existing features, navigation targets, settings rows, and entry points (`VERIFIED` in source) MUST remain accessible:
- **Bottom Navigation (5 tabs):** Chats, Calls, Alarms, Gallery, Settings.
- **Chats & Conversation Actions:** Search, `View contact`, `Search`, `Media, links, and docs`, `Mute notifications`, `Secret mode (Disappearing messages)`, `Chat wallpaper`, `Clear chat`, Voice/Video calls, Attachment picker (Camera, Gallery, Audio, Document, Contact, Location, Games), Reply, Forward, Reactions, Star, Delete.
- **Settings Rows (`view_settings.xml`):** `Appearance & Themes`, `Accent Color`, `Custom Color & Bubble Studio`, `Font`, `Chat Wallpaper`, `Storage & Hardware`, `Backend Server URL`, `Chat Account`, `Delete Chat Account`, `Check App Updates`, `Rollback`, `ZEZ Download & Install`.
- **Games:** Tic Tac Toe, Snakes & Ladders (+ History), Triangle Chain (`61` & `37` pegs).

---

## 4. Theme & Wallpaper Architecture Assessment

- **Current Implementation (`VERIFIED`):**
  - `ThemeManager.java` applies 8 palette themes + font overlay + Material `DynamicColors` + status/navigation bar colors before `setContentView()`.
  - `attrs.xml` & `styles.xml` define 26 semantic `?attr/colorTheme*` attributes.
  - `WallpaperPreferences.java` isolates `global_wallpaper_v1` from `conv_wallpaper_<key>` per-chat overrides without storing raw bitmaps.
  - `WallpaperThemeAdapter.java` + `ChatWallpaperManager.java` (UI-2) non-destructively adapt light wallpapers in Dark Mode (`primaryColor` HSL lightness `[0.10, 0.20]`, `secondaryColor` `[0.18, 0.34]`, `CUSTOM_IMAGE` brightness `<= 0.58f` & dim `>= 0.25f`).
- **Blueprint Recommendation for Next Phase:**
  - Support optional explicit light/dark variant pairs in `ChatWallpaperModel` while keeping `WallpaperThemeAdapter` automatic fallback for legacy/gallery selections.
  - Ensure all non-chat screens (`view_calls.xml`, `view_alarms.xml`, `view_settings.xml`, dialogs) use semantic `?attr/colorTheme*` tokens consistently instead of hardcoded hex tints (e.g. `#10B981`, `#64748B`).

---

## 5. Game UI & Animation Findings

- **Snakes & Ladders (`VERIFIED`):** `SnakesLaddersAnimationController` provides monotonic `stateVersion >= currentVersion` gating, `Set<String> handledActionIds` deduplication, FIFO `ArrayDeque` move queuing, and immediate-state deferral while `isAnimating` is `true`, plus `cancelled` guard in `SnakesLaddersDiceView`. Deterministic JUnit 4 suite `SnakesLaddersAnimationTest` (`PASS`) verifies all 13 cases; physical two-device visual multiplayer verification remains `NOT TESTED`.
- **Triangle Chain (`VERIFIED` / `OBSERVED`):**
  - `Back to Chat` outlined button in `activity_triangle_chain.xml` renders with tiny text and mismatched magenta/pink stroke (`OBSERVED`).
  - `TriangleChainBoardView.onTouchEvent` inside `ScrollView` lacks `getParent().requestDisallowInterceptTouchEvent(true)` during active band drag (`SUSPECTED` scroll conflict on smaller screens).
  - `TriangleChainActivity.java` L234 uses `ev.session.stateVersion != currentVersion` instead of `>` (`VERIFIED`).
- **Tic Tac Toe (`VERIFIED`):** `sizeBoardCleanly()` uses fixed dp constants (`332dp` / `268dp`) and `TicTacToeActivity` should share consistent `stateVersion > currentVersion` + `GameUiHelper` button/card styles.

---

## 6. Proposed Design Tokens & 7. Reusable Component Specifications

Already seeded in [dimens.xml](QuackyAndroid/app/src/main/res/values/dimens.xml) and [attrs.xml](QuackyAndroid/app/src/main/res/values/attrs.xml); expand consistently to all non-chat screens:
- **Spacing:** `4dp`, `8dp`, `12dp`, `16dp`, `24dp` (`space_xs`–`space_xl`).
- **Radii:** `14dp` cards (`radius_card`), `18dp` / `5dp` / `10dp` bubbles, `24dp` search/composer inputs, `999dp` pill badges.
- **Typography:** `20sp` Screen Title, `16sp` Card Title, `15sp` Body (`lineSpacingExtra=2dp`), `13sp` Supporting, `11sp` Caption, `10.5sp` Timestamp (all respecting `ThemeManager.wrapContext` font scale and user font family).
- **Touch Targets:** Minimum `44dp x 44dp` (`touch_target_min`) for all icon buttons and interactive pills.
- **Reusable Components:** Unified Search Bar (`46dp` height, `14.5sp`, `bg_search_input`), Settings Row (`16dp` padding, `24dp` leading icon, 2-line text, `20dp` chevron), Game Invite Card (muted slate pill for `Expired`/`Declined`, primary accent pill for active `Join`/`Accept Game`/`Open`), and standardized `MaterialCardView` (`14dp` radius, `0dp` elevation, `1dp` `?attr/colorThemeBorder`).

---

## 8. Responsive Layout Rules

- **Small Phones (`< 360dp` width or `< 720dp` height):** Scale game boards proportionally (`min(width - 32dp, availableHeight)`), enable `requestDisallowInterceptTouchEvent(true)` on custom drag boards, keep `maxLines`/`ellipsize="end"` on all headers/cards.
- **Large Phones / Tablets & Landscape:** Cap message bubble `maxWidth` (`300dp`–`340dp`) and center/constrain settings & game boards cleanly.
- **Keyboard & System Insets:** Maintain `adjustResize` / `clipToPadding="false"` on chat `RecyclerView` and composer `minHeight="46dp"`, `maxLines="5"`.

---

## 9. Prioritized Redesign Roadmap

1. **P0 — Game UI Polish:** Fix Triangle Chain `Back to Chat` button style, add `requestDisallowInterceptTouchEvent(true)` in `TriangleChainBoardView`, fix `stateVersion > currentVersion` in `TriangleChainActivity`, and mute `Expired`/`Declined` game invite CTA pills in `ChatMessageAdapter`.
2. **P1 — Main Tabs Consistency:** Align `view_calls.xml`, `view_alarms.xml`, and `view_gallery.xml` search bars, headers, and spacing to `@dimen/` tokens.
3. **P2 — Settings & Sub-Pages:** Standardize `view_settings.xml`, `view_appearance_page.xml`, `view_font_page.xml`, `view_hardware_page.xml`, and `activity_wallpaper_picker.xml` button/card hierarchy without removing any row or setting.
4. **P3 — Calling & Media Screens:** Polish `activity_call.xml`, `activity_incoming_call.xml`, `activity_music.xml`, and gallery viewer/editor controls.

---

## 10. Regression Test Plan & 11. Risks / Dependencies

- **Automated Baseline (`PASS` in Phase UI-2A):** `.\gradlew.bat testDebugUnitTest --no-daemon` (`UNIT_EXIT=0` — `SnakesLaddersAnimationTest`, `ChatWallpaperThemeTest`, `TriangleChainBoardConfigTest`).
- **Required Before Any Future Release:** Full `Zez-Backend` `42/42` suite, `QuackyAndroid` `assembleDebug` + `assembleRelease` (signed strictly with `D:\AndroidSigning\zez-production.p12`, alias `zez-release`), and physical two-device verification for calling (`NOT TESTED`), Snakes & Ladders multiplayer (`NOT TESTED`), and Triangle Chain (`NOT TESTED`).
- **Key Risks:** Changing hardcoded XML IDs breaks Java view bindings (`MainActivity`, `ChatActivity`); modifying `WallpaperPreferences` keys would lose user wallpapers; touching `SnakesLaddersAnimationController` without running `SnakesLaddersAnimationTest` risks reintroducing animation snaps.
