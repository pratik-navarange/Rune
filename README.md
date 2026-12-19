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

## 1.7.0-activity
- The result window is again a real (dialog-style) activity, but the only one: LookupActivity is singleInstance, noHistory, and
  closes any older copy of itself when a new one starts. Select > Rune, Auto Mode, pill Aa and Scan all call ResultWindow.show().
- Because it is a real activity, Android itself removes it when you take a screenshot, press Home, open Recents or switch apps.
  No Usage Access, overlay timing or screenshot-folder watching is needed any more (App Switch Detection setting removed).
- Type window: one "Paste" button. It reads the clipboard when you tap it and searches at once. Touch-and-hold in the text box
  shows Android's own Paste/Copy/Cut menu again.
- Result card is still the scan-sheet glass (full width, 26 dp corners).

## 1.7.1-autochip
- Pill: a collapsed handle now expands the moment a finger touches it (before: only after a perfectly still tap, so a small
  wobble counted as a drag). Larger touch area around the handle.
- Auto Mode: selecting text no longer opens the result by itself. A small "Explain" button appears at the top for 5 seconds;
  tap it to open the result, or ignore it and use Copy or any other option of the selection menu. Selecting something
  else or clearing the selection removes the button. Settings > Open Without Asking brings the old direct behaviour back.

## 1.7.2-steady
- "No definition found. Check your internet connection." no longer covers two different cases. Before, any miss (the word is not in
  dictionaryapi.dev, a timeout, a rate limit) showed the same internet message. Now:
  - dictionaryapi.dev is asked first (spelling variants in parallel, one automatic retry on timeout / 429 / 5xx),
    then Wiktionary (covers rare words and compounds such as "expressman", "veinlets" -> "veinlet").
  - If both have no entry and an API key is set, the AI defines the word (AI-made definitions are not saved to the offline dictionary).
  - The message now says either "Could not reach the dictionary. Check your internet connection and try again." (real network problem)
    or "No definition found for "word"." (the word does not exist in any source).
- Pronunciation speaker: the text-to-speech engine is started when the app starts and when a result window opens, the accent is set only
  when it changes, and a dead engine is restarted automatically. The first tap no longer waits for the engine to boot.
- Sentence explanation: English and Hinglish are now two small requests sent at the same time (before: one long JSON reply with both).
  English appears first, Hinglish fills in below it. Shorter token limits, one automatic retry on temporary errors, the same sentence is
  instant the second time (in-memory cache), and an auto-picked model name is remembered instead of being asked again after every restart.
- Not compiled or tested by the author's tooling.

## 1.7.3-fulldict
- Settings > Dictionary Pack > Download now works without any setup. Before, it needed `Config.PACK_URL`, which was empty, so there was nothing to download.
  The phone now downloads Princeton WordNet (about 10 MB, free, from the public NLTK data repository on GitHub) and builds the offline dictionary
  itself: about 85,000 single words with up to 3 meanings (commonest meaning of each part of speech first), examples, plus irregular forms
  (ran, mice, better ...). It takes under a minute on Wi-Fi. If the download fails, the row shows the reason (for example "HTTP 404").
- `Config.PACK_URL` is now optional: if you ever set it, that file is used instead of WordNet.
- Words from the pack have no Hinglish line or IPA. When Online AI is on, a pack word gets its Hinglish line from the AI the first time and it is
  saved on the phone, so the next lookup is offline.
- Words that WordNet does not have (names, slang, new words, rare compounds) still go to dictionaryapi.dev, Wiktionary and then the AI (1.7.2).
- Credit: WordNet 3.0 (c) Princeton University, https://wordnet.princeton.edu/license-and-commercial-use (keep this notice in the app credits if you publish).
- Not compiled or tested by the author's tooling.

## 1.7.4-pillsignal
- Auto Mode no longer shows an Explain button. Select text in another app and the floating pill expands and its Aa pulses blue
  for about 6 seconds. Tap Aa to open the result for that text; ignore it and the selection menu (Copy etc.) works as usual.
  While Aa is lit it opens the selected text, otherwise it opens the type box. Needs the Floating Bubble on.
  Settings > Open Without Asking opens the result directly instead.
- Result window closes smoothly (fade) as soon as you go Home, open Recents or switch apps, so it no longer hangs over the
  Recents card and vanishes mid-transition.
- Auto Mode toggled off and on: the same word selected again within 3 seconds was ignored as a duplicate. The duplicate check is
  now 1 second and is reset whenever the selection is cleared or Auto Mode is off.

- 1.7.4b: build fix, added the missing `animateFloat` import in BubbleService.kt (Unresolved reference at line 253).

## 1.7.5-ioshot
- Lit-up Aa (Auto Mode): no more pulsing. It is now an iOS-style system-blue squircle (soft top-to-bottom blue gradient, thin light edge,
  white semibold "Aa") that springs in once and stays calm.
- Result window vs Recents: during the Recents swipe Android kept the finishing window on screen until the animation ended, then removed it
  abruptly. The window now becomes invisible immediately and the task is removed (finishAndRemoveTask) from the earliest signal:
  window focus lost, no longer top activity, user-leave hint or pause.

## 1.7.6-recents
- Recents swipe bounced back while a result card was open. Cause (seen frame by frame in the screen recording): 1.7.5 removed the
  card's task (finishAndRemoveTask) in the middle of the Recents animation, so Android cancelled the animation. Now the card only
  fades out (110 ms) at the first leave signal (window focus lost, no longer top activity, user-leave hint, pause) and the activity
  is finished later, in onStop, when the transition is over. If the swipe is cancelled the card fades back in.
- Known limit: while the swipe is running Android still treats the card's task as the top task, so the task header can show "Rune"
  for a moment. That is an Android behaviour of a separate floating task; only a window that is not an activity would avoid it.

## 1.7.7-edgeguard
- Checked against screen recordings: select > Rune on 1.7.6 already swipes to Recents cleanly (no bounce, header "Chrome"), but the card
  still rides on the shrinking Chrome for about 150 ms before fading, because the activity callbacks only arrive after the shrink began.
- New edge guard: while the card is visible and the keyboard is down, a 28 dp invisible overlay strip at the bottom edge sees the first
  touch of the Recents/Home swipe and fades the card out before the shrink starts. If the touch ends without leaving the app, the card
  fades back after 0.6 s. Needs "Display over apps" (the pill already requires it); without it nothing changes.
- Taps in the bottom 28 dp of the screen are swallowed while a card is open (the strip is touchable on purpose).

- 1.7.7b: build fix, added the missing `android.view.View` import in LookupActivity.kt.

## 1.7.8-taskcard
- Frame-by-frame look at the Aa recording (6-8 s): Android shows the floating result card's own task ("Rune" icon, then a black card)
  as the first Recents card, with a stale Chrome picture, until that task is removed. Select > Rune does not show this.
  - The result task now has a blank name, a transparent icon and a white placeholder; no screenshot is taken of it
    (setTaskDescription, setRecentsScreenshotEnabled(false), res/drawable/ic_blank.xml).
  - The task is removed in onPause (when Android has committed to leave) instead of onStop, so the blank card lives a few frames shorter.
- Edge guard removed: in the recording the bottom-edge strip never saw the swipe on this phone, and it only swallowed taps.

## 1.7.9-blend
- The result task's Recents placeholder follows the phone theme: white in light mode, black in dark mode (was always white).
  Name and icon stay blank, no screenshot. Re-applied on every open and resume so a theme change is picked up.

## 1.7.9b-safe
- 1.7.8/1.7.9 made Aa crash on open ("Rune failed to start several times"). The Recents cosmetics (task name, icon, colour, no screenshot)
  are now wrapped so they can never crash the app, and the task is removed in onStop again (as in 1.7.7b, which ran fine).
  The earlier removal in onPause was dropped.
- Crash recorder: the last uncaught exception is stored and shown in Settings > About > Last Crash (Copy). Paste that text to find the exact cause.

## 1.7.10-recentscolor
- Dark-mode recording (1 to 2 s): the Recents carousel first shows the floating card's own task with the Chrome picture, then that
  card turns blank for about 0.15 s, then the real app card appears. A black blank card on a light page looks like a jolt;
  in light mode the white blank card disappears into the page.
- New Settings > RECENTS FLASH: colour of that blank card: White (default, blends with the usual light page even in dark mode),
  Phone theme (white in light mode, black in dark mode), Black (for dark pages).
- Task description no longer uses the icon resource (suspected cause of the earlier crash). Handled errors of this cosmetic step are
  stored and shown in Settings > About > Last Error.

## 1.7.11-earlyremove
- A black blank card can never blend with a light page: the jolt is the page picture switching off, not the colour. White is the
  colour that hides it; Black is only right for dark pages.
- New experimental switch (Settings > RECENTS FLASH > Remove card earlier): removes the floating card task in onPause (when Recents has
  opened) instead of onStop (about 0.4 s later). Off by default. Wrapped in try/catch; errors are stored in Settings > About > Last Error.
  If the Recents swipe bounces back with it on, turn it off.

## 1.8.0-overlay
- Settings > WINDOW FOR AA & SCAN: Card (default, as before) or Overlay. Overlay (ResultOverlay.kt) is a plain overlay view for Aa and
  scan results: no task, so nothing in Recents (no blank card, no "Rune" header, no stale picture). Select > Rune and Auto Mode always
  use the card. Trade-off: the overlay does not shrink with the app in the Recents swipe and Android does not remove it; it closes on a
  tap outside, Back, when a scan starts, and when the screen turns off.
- Recents flash colour: the card now has White and Black variants (LookupWhiteActivity / LookupBlackActivity with their own theme
  colorBackgroundFloating), chosen from Settings > RECENTS FLASH, in addition to the task description colour. Before, only the task
  description set the colour and this launcher did not follow it when Black was chosen.

## 1.9.0-bubble
- Settings > RESULT WINDOW: Card / Overlay / Bubble. Bubble (Bubble.kt) shows the result as an Android Bubble (Android 11+), used for select > Rune,
  Auto Mode, Aa and scan. Android itself collapses/removes it on Home, Recents and screenshots; there is no Recents task for it.
  - Needs Bubbles allowed for Rune: Settings > Bubble settings > Open (Android: Notifications > Bubbles). If not allowed or Android < 11, the card is used.
  - Bubble icon: iOS-style blue gradient with a soft gloss and "Aa" (adaptive icon, Android masks it into the circle). Its size and the bubble's
    own motion are controlled by Android and cannot be changed by the app. The expanded height can: Settings > Bubble size (280 / 380 / 500 dp).
  - Expanded view is painted by Rune only (own colours, opaque base), with a Siri-like colour sweep around the edge once when it opens.
  - Posted from an invisible foreground activity (BubbleLauncherActivity) so Android can auto-expand it; otherwise one extra tap on the bubble.
  - Each new result replaces the previous bubble.

- 1.9.0b: build fix, added the missing `androidx.compose.ui.graphics.nativeCanvas` import in Bubble.kt (Unresolved reference at line 250).

## 1.9.1-bubblesize
- Bubble size did not change the bubble: Android keeps one bubble per conversation shortcut and reused the old bubble (with its old expanded
  height) for every result. Each result now gets its own shortcut id (the previous one is removed) and its own bubble, so the height chosen in
  Settings > Bubble size (280 / 380 / 500 dp) is used when the next bubble opens.

## 2.0.0-bubble (clean-up)
- Result window is now a bubble only. Removed: the Overlay mode (ResultOverlay.kt), the White/Black card variants, the Recents flash colour
  setting, "Remove card earlier", App Switch Detection (AppSwitch.kt and the Usage Access permission), the Recents task-description code and
  all card fade/vanish logic.
- Kept: LookupActivity as a small fallback card (Android older than 11, or bubbles switched off for Rune) and as the entry of the selection menu
  item "Rune", which hands the text to a bubble when it can.
- Settings: RESULT BUBBLE (Bubble size, Bubble settings). The floating pill's own settings stay under BUBBLE & MOTION.

## 2.0.1-bubblelook
- Removed the Siri-like glow around the bubble.
- Bubble content now uses the result card's own colours and diagonal gradient (light: lavender-white to soft blue; dark: grey), opaque, without the
  thin square border that did not fit the bubble's rounded corners.

## 2.0.2-bubblesize
- Recording (Realme UI 3): the bubble window has the same size for Small, Medium and Large; Realme's floating bubble window ignores the
  requested height. Also my inner limit of "size minus 110 dp" cut the answer short and left a blank area.
- The card now draws its own height (Small 280 / Medium 380 / Large 500 dp, or the room that is left) and the window below it is
  transparent; the inner limit is gone (the content scrolls instead). Theme.Rune.Bubble has a transparent window background.

## 1.8.0-related
- Phrasal verbs and idioms are in the Dictionary Pack and can be looked up as a whole ("give up", "break the ice").
- Related chips under a meaning: phrasal verbs, idioms and a commonly confused word, each with a small type tag. Tap one to open it; the ‹ arrow goes back.
- Harder words inside a meaning are highlighted; tap one to see its meaning (back with ‹). These lookups are not added to History.
- Verb forms line ("run · ran · running"), shown for verb meanings only.
- IPA for Dictionary Pack words (from CMUdict, US pronunciation). The speaker still reads the word, not the IPA.
- Settings: TEXT SIZE for the result window; DICTIONARY PACK now has Cached Online Words (Clear) and Dictionary Update.
- Existing packs need Settings > Dictionary Pack > Update once to get phrases, forms and IPA.

## 1.8.1-ipaspeak
- Settings > Pronunciation > Speak from IPA (off by default, US accent only): the speaker sends the word with its IPA as SSML.
  Settings > Pronunciation > Test IPA Speech plays read / read (IPA) / bass / bass (IPA) to check that your phone's speech engine honours it.

## 2.1.1-suggest
- Aa box: phrasal verbs and idioms that start with what you type appear as chips before you search ("give" -> give up, give in).
- A changed word opens its base word with a note: "ran" shows "run" (Showing run (ran)). Save, forms and related chips follow the base word.

## 2.1.3-suggest-glass
- Build fix: Pack.kt line 85 had an empty character literal (now an escaped apostrophe).
- Result bubble: faux glass look (soft white gloss fading from the top plus a thin light edge on the opaque gradient). Real see-through glass is not possible in a bubble window.

## 2.1.4-bubblefix
- Result bubble opened empty and closed again for Select > Rune, Scan and pasted sentences. Likely cause (unconfirmed, no device here): the result screen reads the word-forms table, which an older database may lack. Database version is now 4 (creates missing tables) and every word-forms/related/suggest lookup is wrapped so a database error can never close the bubble; such errors are written to Settings > About > Last Error.
- Bubble size: this phone's bubble window has a fixed height that the app cannot change, so a shorter card left the window's dark grey showing below it. The card now fills the whole window (no grey strip). Small/Medium/Large only apply on phones that honour the requested height.

## 2.1.5-heightres
- Experiment for Bubble size on Realme: the expanded height is now given to Android as a dimen resource (setDesiredHeightResId, values in res/values/dimens.xml) instead of a plain dp number. Some phones honour this when they ignore the number; Realme may still not. If Small/Medium/Large still look the same, the phone fixes the window height and nothing in the app can change it.

## 2.1.6-resultfix
- Real cause of the bubble opening empty and closing (Select > Rune, Scan, pasted sentence): the result area had a height limit of 100000 dp. At this phone's screen density that is more than Compose can represent (about 262143 px), so showing any result crashed; the empty type box never reaches that code. The limit is now 4000 dp. Bubble height on Realme is unchanged: the phone fixes the window height.

## 2.1.7-layouttest
- Experiment: BubbleActivity now declares a manifest <layout> (defaultHeight 380dp, minHeight 200dp). If this phone reads it, the bubble window should get shorter than before. Test only: the value is fixed, the Bubble size setting does not change it. If the window looks the same as before, Realme ignores it too.
