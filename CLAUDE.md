# ReelsBlocker — project rules

## Attribution
- Never add Claude (or Anthropic) as a co-author, contributor or author anywhere publicly visible:
  no `Co-Authored-By:` trailers, no "Generated with Claude Code" lines, no session links in
  commit messages, PR titles/descriptions, issues, release notes, README, code comments or app text.
- Commits are authored by the repository owner only.

## Build and check
- `./gradlew testDebugUnitTest assembleDebug lintDebug` — all JVM tests, the debug APK, lint.
  Lint must stay at 0 errors (`app/build/reports/lint-results-debug.xml`).
- Pure rules live in plain Kotlin classes with JVM tests (`app/src/test/.../engine`, `.../garden`):
  `Allowance`, `UnlockBudget`, `GardenEngine`, `SecretRules`, `TimeOfDay`/`Moon`. Put new rules there,
  with a test, rather than in services or activities.

## How it works
Instagram only (`com.instagram.android`). Package `com.reelsblocker.app`.

- `service/ReelsAccessibilityService` — the core. Every Instagram accessibility event queues one
  evaluation on a worker thread (`workerHandler`); `evaluateNow()` reads `rootInActiveWindow` with
  `engine/NodeMatcher` and `handle(eval)` decides. Order in `handle`:
  1. No reel on screen → stop spending, hide the block screen (debounced for the reel viewer),
     update the feed video covers, remember whether a chat was showing.
  2. A reel opened from a DM chat → let it play, don't count it (see below).
  3. The schedule's daily window is open → allow.
  4. Unlocked minutes (`UnlockBudget`), else today's allowance (`Allowance`) left → allow and spend
     it while the reel is on screen; the `SessionPill` shows what's left.
  5. Otherwise → show the block screen (`OverlayService`) in the current `BlockMode`.
- `service/OverlayService` — the block screen (TYPE_APPLICATION_OVERLAY): garden, "Turn back",
  "Watch anyway" → breathing → reason (≥ 20 chars) → 5/10/15 min. Unlocking wilts a growing plant.
- `service/SessionPill` — the "4:58 left" / "12:40 left today" pill (TYPE_ACCESSIBILITY_OVERLAY).
- `service/FeedVideoCovers` — "Video paused" cards over home-feed videos while Reels are closed
  (no window, no unlocked minutes, allowance used). Instagram's feed has no pause, so they cover.
  Non-touchable window. While the feed scrolls, the service re-reads only the video bounds every
  16 ms (`coverRead`, a few ms each) and the covers extrapolate with the speed measured between reads.
- `service/Grayscale` — greys Instagram via the daltonizer secure settings; needs
  `adb shell pm grant com.reelsblocker.app android.permission.WRITE_SECURE_SETTINGS`.
- `engine/ScheduleEngine` — the daily window (`isWindowOpenNow`) and `reelsOpenDuring` for planting.
- `data/AppPreferences` — prefs `rb_settings` (block mode, schedule, allowance `allowance_*`,
  unlock `unlock_left_ms`/`unlock_day`, `muted_by_block`, debug `garden_fast_clock`/`garden_tod`).
  Room DB `reels_blocker.db` (block events, intentions, struggling log, garden stretches/plants).
- `garden/` + `ui/garden/` — the seasonal garden: time-promise plants, clearings, living scene
  (`GardenLife`), hidden things (`Secrets`, prefs `rb_secrets`), widget. UI layers draw in 390×640
  design units; animation frames use `postInvalidateDelayed` and stop off screen.

## Detecting Instagram
View IDs come from the remote config (`ConfigFetcher`, gist `node_labels.json`) with bundled
defaults in `NodeMatcher`; an ID without `:` means `com.instagram.android:id/<id>`.

| What | ID(s) | Config key |
|---|---|---|
| Reels tab selected | `clips_tab` (selected) | `reels_tab_ids` |
| Fullscreen reel viewer | `clips_viewer_view_pager` (visible) | `reel_viewer_ids` |
| Bottom tab bar | `tab_bar` | `tab_bar_ids` |
| Home tab | `feed_tab` | `home_tab_ids` |
| Feed video | `video_container` | `feed_video_ids` |
| DM chat open | `direct_thread_header`, `thread_view_root` | `direct_thread_ids` |
| Long-press preview | `peek_container` | `peek_ids` |
| …it's a video | `indicator` (sound toggle) | `peek_sound_ids` |
| …it's a photo | `row_feed_photo_imageview` | `peek_photo_ids` |

Facts learned on a real phone (Instagram, Dec 2026):
- Reels from DMs and from Search open in `com.instagram.modal.ModalActivity`; the window can't tell
  them apart, so "from a chat" means the last non-reel screen was a chat.
- The long-press preview lives in Instagram's main window under a separate "Pop-Up Window" (the
  menu), which is the active window. Hence `flagRetrieveInteractiveWindows` and
  `reelPreviewUnderPopup()`.
- A full evaluation takes ~150–250 ms (many ID lookups, each an IPC). One lookup takes 4–16 ms.
- The feed sends `TYPE_VIEW_SCROLLED` with `scrollDeltaY` in ~110 ms batches.
- During a fast fling Instagram doesn't bind video posts (`video_container` absent) until the scroll
  slows; those posts are unplayed thumbnails meanwhile.
