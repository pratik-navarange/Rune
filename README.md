# Rune - Tap to know (Android)

A floating word assistant. The UI is custom and iOS-style (liquid glass, spring animations, iOS dark mode).
It deliberately does NOT use Material or Android dynamic colors. Look and feel match the interactive prototype.

## Build and run
1. Android Studio (Ladybug or newer): Open this folder, let Gradle sync, Run on a phone (USB debugging on).
2. No laptop tools? Push this folder to a private GitHub repository. `.github/workflows/build.yml` builds
   release and debug APKs in the cloud (Actions tab > Build APK > artifact "Rune-apk").
3. On the phone: Rune > Home > turn on Floating Bubble > allow "Display over apps".
   Then select a word in any app and choose Rune from the selection menu.

## Features in this version
| Area | Feature | Where |
|---|---|---|
| Lookup | Selection menu item "Rune" (only when text is selectable) | LookupActivity (ACTION_PROCESS_TEXT) |
| Lookup | Type a Word from the pill (Aa) with Paste suggestion | LookupActivity |
| Result | One shared result window (select, Aa, scan, Auto Mode): meaning, Hinglish line, Example sentence (On/Off), IPA, meaning chips 1 2 | ResultContent in Ui.kt |
| Result | Pronunciation speaker (Android TTS, US/UK accent) | Speaker in System.kt |
| Pill | iPhone volume-HUD style capsule, spring slide-in, auto-hide, drag, snap to edge, left/right | BubbleService.kt |
| App | Home, History, Saved, Settings (all settings from the prototype) | MainActivity.kt |
| App | Appearance: System / Light / Dark (iOS dark colors) | Ui.kt (Theme, colors) |
| System | Quick Settings tile, Start at Boot, Haptic Feedback | System.kt, Ui.kt |
| Scan | Text scan (OCR): pill search icon, frozen screenshot, drag a box, on-device ML Kit, result sheet | Scan.kt |
| Data | Offline dictionary in SQLite (39 sample words with IPA and examples) | assets/dict.tsv |

## Not finished yet
- Dictionary Pack download: needs `Config.PACK_URL` (see tools/README.md).
- Share to Rune and Reverse lookup were removed on request.

## Settings map (Prefs in Data.kt)
Appearance, Snap to Edge, Auto-Hide, Side, Animation, Explanation Style, English Definition, Example Sentence,
Online AI, Answer Length, Accent, Show Phonetics, Haptic Feedback, Start at Boot, Paste Suggestion,
Save History, History Limit. Changing Side, Animation, Auto-Hide, Haptic or Snap rebuilds the pill live.

## Dictionary format (assets/dict.tsv)
`word <TAB> ipa <TAB> pos|english|hinglish|example [<TAB> pos|english|hinglish|example ...]`
More than one sense tab-separated gives the meaning chips. Add your full dictionary here (check data licences).

## Project map
- Data.kt: settings, dictionary, history, saved. Ui.kt: colors, glass, switches, result card.
- ResultWindow.kt: the ONE result window (an overlay view). LookupActivity.kt: result card UI plus the selection-menu entry that forwards to ResultWindow. BubbleService.kt: floating pill. MainActivity.kt: app screens.
- System.kt: Bubble start/stop, Speaker, BootReceiver, RuneTileService.

## Notes
- Not compiled by the author's tooling. If the first build fails, read the first error in the log and fix it.
- Typography: the default Android font is used. For a closer iOS look, add an open font (for example Inter in
  res/font) and set `RuneFont` in Ui.kt.
- Release builds use the debug key for personal use. Create a real keystore before publishing.

## Fixes in this build (from phone testing)
- Toggles could be turned on but not off again (stale tap callback). Fixed in `Modifier.tap`.
- Pill: sits at the screen edge, no rectangle artifact around the capsule, the collapsed handle expands on tap.
- Popover: lighter, more transparent glass tint that works even when the phone disables real blur; the result opens
  smoothly (database write moved off the main thread, no window resizing animation).
- Quick Settings "Add" and other messages use an in-app glass notice instead of the plain Android toast.

## Phase 2: text scan (this build)
- Tap the search icon on the pill. Android asks permission to capture the screen (every time, this is an Android rule).
- A frozen screenshot appears. Drag the box (corners resize, inside moves), tap Scan.
- Recognized text goes through the same result card. A single word shows the dictionary entry.
- The screenshot only lives in memory and is never saved to disk. Only English (Latin) text is read for now.
- Still pending: Online AI for sentences (needs a server and an API key kept off the phone) and the Dictionary Pack download (needs hosting).

## 1.2.1-smooth
- Settings opens and responds faster: Settings is now a lazy list, and changing pill settings no longer rebuilds the pill
  (only "Side" does, debounced).

## 1.4.0-lookup
- Words missing from the 39-word offline sample now come from a free online dictionary (dictionaryapi.dev) and are saved
  on the phone, so the offline dictionary grows as you use it. Settings > Dictionary & AI > Online Lookup turns this off.
- Online AI now uses your own Anthropic API key, entered in Settings > Dictionary & AI > API Key (stored only on the phone).
  With a key: sentences get an explanation, and new words get a Hinglish meaning. No server is needed.
- One lookup window only: tapping Aa while a popover is open replaces it instead of stacking a second window.
- Settings > Result Transparency: the Solid end now looks like the frosted card (not flat white); it also fills the Aa box.
- Haptics use the vibrator directly (VIBRATE permission) so they work on phones that mute view haptics.
- Lighter drawing (no shadows on every card and switch) for smoother scrolling. Use the RELEASE apk.
- A real offline dictionary (WordNet or Wiktionary based) still needs to be prepared and bundled as dict.tsv.

## 1.5.0-auto
- Fixed stacked popovers: the lookup window had an empty task affinity, which makes Android open a brand new window every time.
  It now has its own affinity, so Aa, Rune from the selection menu and Auto Mode all reuse one window.
- Light mode glass is tinted (lavender) so it reads as glass on white pages, like the scan result sheet. Dark mode is unchanged.
- Auto Mode (Accessibility service `AutoModeService`): opens the meaning right after you select text. Settings > Permissions > Auto Mode.
  It reads only selection events (no window content), ignores passwords and Rune itself. Android 13+ blocks accessibility
  for sideloaded apps until you open Settings > Apps > Rune > menu (three dots) > Allow restricted settings.
- Dictionary Pack: real downloader and importer (`Pack.kt`). Build the pack with `tools/build_pack.py`, host it, set `Config.PACK_URL`.

## 1.6.0-onewindow
- ONE result window for everything. Select > Rune, Auto Mode, the pill's Aa (word or sentence) and the screen scan all open
  the same wide glass window (the scan look: full width, 26 dp corners). A new request replaces the content.
  After Scan, the screenshot closes and the result appears in that same window.
- Online AI works with any of these API keys: Claude, Gemini, Grok (xAI), OpenAI, Groq, OpenRouter, DeepSeek, Mistral.
  The provider is detected from the key's start; pick it manually in Settings > Dictionary & AI > API Key if needed.
  Optional "Model" field there. If the default model name is rejected, Rune asks the provider for its model list and
  picks a fast one. Failed requests now show the provider's error text in the result window.

## 1.6.1-overlay
- The result window is now a single overlay view (ResultWindow.kt) instead of an activity, so two result windows can
  no longer exist at the same time. Select > Rune, Auto Mode, pill Aa and Scan all call ResultWindow.show().
- It needs the same "Display over apps" permission as the pill. Tap outside or press Back to close it.
- Look: the scan-sheet glass (full width, 26 dp corners). Text readability on busy pages depends on
  Settings > Result Transparency (move it toward Solid for a more opaque card).

## 1.6.2-readable
- Result card is more opaque (default Result Transparency gives about 85% instead of 70%), so page text behind it no longer
  disturbs reading. Slider still works: Solid is nearly opaque, the other end is the most see-through.
- Bubble start: when Android asks for the notification permission, the bubble now starts only after that dialog is closed.
- Collapsed pill handle has a larger tap area.
- If the result window cannot open, a message with the reason is shown instead of failing silently.

## 1.6.3-keyboard
- Long answers no longer hide behind the keyboard: the keyboard closes when you tap Search, and the result area is capped to the
  free space (above the keyboard if it is open) and scrolls.
- Back with the keyboard open only closes the keyboard; Back again closes the window.
- The type window now closes cleanly (keyboard hidden, window removed immediately, composition disposed) and also closes when it loses
  focus (screenshot editor, another app), so it cannot stay on top of anything.

## 1.6.4-leave
- The result window (an overlay) no longer stays on top of Recents, Home or the screenshot editor. It closes when you press
  Home or Recents, when the screen turns off, and when a new image is saved (a screenshot). Tapping outside and Back still close it.

## 1.6.5-appswitch
- Reliable close on Home / Recents / app switch. Settings > Permissions > App Switch Detection > Allow opens Android's
  Usage access list: choose Rune and switch it on. While a result window is open, Rune checks twice a second which app came
  to the foreground; if it is a different app than the one you were in, the window closes. It reads nothing else.
- Without that permission the older signals (Home/Recents broadcast, screen off, screenshot saved) and tap-outside / Back still apply.

## 1.6.6-capture
- A result window is closed before any screen scan starts (pill search icon, permission screen, capture service), so earlier
  result windows can no longer appear in the scanned screenshot as ghost layers.
- Type window: the paste suggestion is read again every time the window opens and gains focus (it used to appear once).
  Hold / tap in the text field now shows Paste, Copy, Cut and Select all as a small row inside the window, because
  Android's own text menu cannot be shown from an overlay window.
