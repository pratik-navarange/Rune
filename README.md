# Rune - Tap to know (Android)

A floating word assistant. The UI is custom and iOS-style (liquid glass, spring animations, iOS dark mode).
It deliberately does NOT use Material or Android dynamic colors. Look and feel match the interactive prototype.

## Build and run
1. Android Studio (Ladybug or newer): Open this folder, let Gradle sync, Run on a phone (USB debugging on).
2. No laptop tools? Push this folder to a private GitHub repository. `.github/workflows/build.yml` builds
   `app-debug.apk` in the cloud (Actions tab > Build APK > artifact "Rune-debug-apk").
3. On the phone: Rune > Home > turn on Floating Bubble > allow "Display over apps".
   Then select a word in any app and choose Rune from the selection menu.

## Features in this version
| Area | Feature | Where |
|---|---|---|
| Lookup | Selection menu item "Rune" (only when text is selectable) | LookupActivity (ACTION_PROCESS_TEXT) |
| Lookup | Type a Word from the pill (Aa) with Paste suggestion | LookupActivity |
| Result | Meaning, Hinglish line, Example sentence (On/Off), IPA, meaning chips 1 2 | ResultContent in Ui.kt |
| Result | Pronunciation speaker (Android TTS, US/UK accent) | Speaker in System.kt |
| Pill | iPhone volume-HUD style capsule, spring slide-in, auto-hide, drag, snap to edge, left/right | BubbleService.kt |
| App | Home, History, Saved, Settings (all settings from the prototype) | MainActivity.kt |
| App | Appearance: System / Light / Dark (iOS dark colors) | Ui.kt (Theme, colors) |
| System | Quick Settings tile, Start at Boot, Haptic Feedback | System.kt, Ui.kt |
| Data | Offline dictionary in SQLite (39 sample words with IPA and examples) | assets/dict.tsv |

## Not in this version (shown as "not available yet")
- Text scanning (OCR): needs MediaProjection and ML Kit. The pill search icon and Scan Text card show a notice.
- Online AI for sentences: needs a server. Sentences show a notice. The Online AI and Answer Length settings are stored for later.
- Dictionary Pack download: button shows a notice. Needs hosting and the Internet permission.
- Auto Mode (Accessibility): switch is disabled.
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
- LookupActivity.kt: popover window. BubbleService.kt: floating pill. MainActivity.kt: app screens.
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
