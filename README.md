# Veneer

<img src="docs/screenshots/app-icon.png" width="96" align="right" alt="Veneer's icon: a red spider lily blooming out of a dark island pill">

A home-screen app for Android that lets you restyle what you see every day: every app icon, the fonts, the widgets, the Apps screen, the wallpaper and the system colors that follow it.

There are no ready-made themes. Everything starts plain, and you build your own look one piece at a time: icon shape, icon style and colors, font, text and dock colors, widgets, wallpaper, and then each single app on its own.

| Start | Icon shape | Icon colors | Font | Text and dock | Single apps |
| --- | --- | --- | --- | --- | --- |
| ![Start](docs/screenshots/home-default.png) | ![Teardrop icons](docs/screenshots/step-1-shape.png) | ![Themed icons in pink](docs/screenshots/step-2-icon-colors.png) | ![Quicksand font](docs/screenshots/step-3-font.png) | ![Text and dock colors](docs/screenshots/step-4-colors.png) | ![Maps and Music with their own look](docs/screenshots/step-5-single-apps.png) |

### Examples of what you can build

Six home screens made only with Veneer's settings. They are examples, not presets: the app doesn't ship any.

| Minimal | Pastel | Neon |
| --- | --- | --- |
| ![Minimal](docs/screenshots/example-minimal.png) | ![Pastel](docs/screenshots/example-pastel.png) | ![Neon](docs/screenshots/example-neon.png) |
| Circle icons in one gray, names hidden, Inter, plain dark wallpaper, see-through dock | Teardrop icons in pink, Quicksand bold, your photo in a widget, glass weather and calendar | Hexagon icons in extra-vivid color, Orbitron, flip clock, battery ring, cyan accent |

| Cozy | Every app its own color | Retro |
| --- | --- | --- |
| ![Cozy](docs/screenshots/example-cozy.png) | ![Every app its own color](docs/screenshots/example-each-app.png) | ![Retro](docs/screenshots/example-retro.png) |
| Lora serif, brown-on-cream icons, greeting, analog clock, month calendar, at a glance | Each app given its own icon color under Your apps; Music is also a circle | Square icons in terminal green, a pixel font, square dock and cards, a text widget |

| Glass icons | Island: charging | Island: music |
| --- | --- | --- |
| ![Glass icons and folder](docs/screenshots/home-glass.png) | ![Island charging](docs/screenshots/island-charging.png) | ![Island music controls](docs/screenshots/island-music-open.png) |

| Customize | Colors | One app's own look |
| --- | --- | --- |
| ![Customize](docs/screenshots/customize.png) | ![Colors](docs/screenshots/customize-colors.png) | ![Edit one app](docs/screenshots/edit-app-look.png) |

| Photo, weather, month | Clocks and battery ring | Red look with the edge glow |
| --- | --- | --- |
| ![Photo, weather and month widgets](docs/screenshots/widgets-photo-weather.png) | ![Flip clock, at a glance, analog clock, battery ring](docs/screenshots/widgets-clocks.png) | ![Edge glow on unlock](docs/screenshots/home-red-glow.png) |

![Every icon shape in each icon style](docs/screenshots/icon-shapes.png)

| Folders | Stacks and music | Search does sums |
| --- | --- | --- |
| ![A folder](docs/screenshots/folder.png) | ![Widget stack and music widget](docs/screenshots/widgets.png) | ![Calculator in search](docs/screenshots/drawer-calculator.png) |

| Apps screen | A to Z | Sort and settings |
| --- | --- | --- |
| ![Apps screen in pages](docs/screenshots/apps-screen-pages.png) | ![Apps screen in alphabetical order](docs/screenshots/apps-screen-alphabetical.png) | ![The Apps screen's menu](docs/screenshots/apps-screen-menu.png) |

| Hold an app | Edit one app | Widgets |
| --- | --- | --- |
| ![An app's menu in the Apps screen](docs/screenshots/apps-screen-app-menu.png) | ![Edit an app](docs/screenshots/edit-app.png) | ![Widget picker](docs/screenshots/widget-picker.png) |

| Island: a call | Island: a timer | Island settings |
| --- | --- | --- |
| ![Island during a call](docs/screenshots/island-call.png) | ![Island counting down a timer](docs/screenshots/island-timer.png) | ![Island settings with the Status panel](docs/screenshots/island-settings-working.png) |

| Icons | Fonts | Wallpaper |
| --- | --- | --- |
| ![Icon settings](docs/screenshots/customize-icons.png) | ![Font settings](docs/screenshots/customize-fonts.png) | ![Wallpaper settings](docs/screenshots/customize-wallpaper.png) |

The screenshots are produced by the test suite (see [Building](#building)), with sample apps and a generated wallpaper.

## What you can change

Each Customize page has a live preview at the top that shows what that page changes:
- **Home screen**: a small copy of your whole home screen: your wallpaper, your first page on the grid you picked, page dots, the status bar (hidden, light or dark icons), the dock with every spot, its color and roundness, the darkening, and sample notification dots. Turning on the edge glow plays it around the preview, and changing a gesture shows what it does for 2 seconds.
- **Apps screen**: a small copy of the Apps screen with your grid, order, names, blur, dimming and text color.
- **Icons, Colors, Fonts and Wallpaper**: a close-up of the home screen at its real size over your wallpaper, with a folder and an older app's icon where a setting only shows on those, and a piece of the Apps screen on Colors and Fonts. A gradient you're making shows behind it before you set it.
- **Island**: the island in each state; changing a setting jumps to the state that shows it. Size, position, roundness, color and outline change on the preview and on the real island at the same time.
- Tap any preview to see it full screen; tap again to go back.

<p>
<img src="docs/screenshots/preview-home.png" width="200" alt="Home screen page with a small copy of the home screen">
<img src="docs/screenshots/preview-drawer-changed.png" width="200" alt="Apps screen page with a small copy of the Apps screen">
<img src="docs/screenshots/preview-icons.png" width="200" alt="Icons page with the close-up preview">
<img src="docs/screenshots/preview-wallpaper-trying-on.png" width="200" alt="Wallpaper page trying on a gradient">
</p>


**Icons**
- Thirteen shapes: system, circle, squircle, rounded (with a roundness slider), square, teardrop, leaf, hexagon, pebble, octagon, flower, arch and diamond.
- Seven styles, each shown on your own apps before you pick: full color, extra vivid, themed (one symbol color on one background), tinted (each app's own soft color with a deep symbol), color symbols (each app's symbol in its own color on your background), pastel and grayscale.
- Backgrounds from solid to clear, and a two-color gradient for themed and color-symbol icons.
- An outline in any color and thickness, a soft shadow, and a symbol size that zooms the picture inside its shape.
- A color tint that pulls every icon toward one color, from a hint to fully matched.
- Notification dots in any color, with the number of waiting notifications if you like.
- Icon size, any icon pack in the common ADW/Nova format (most packs on the Play Store), and a matching background for old-style square icons.
- Restyling is quick: each app's original icon is kept in memory, nearby sizes share one drawing, and the home screen redraws once when you come back instead of with every change. New looks fade in with a small bounce.

![Newer icon options](docs/screenshots/icon-options.png)

**Glass finish**
- Puts every icon on a glossy 3D piece of glass: a soft shadow underneath, shading top to bottom, a reflection across the top and a bright rim.
- Pick the glass color, how see-through it is, and how strong the shine and depth are. Folders turn to the same glass.
- With the Themed style, symbols sit on glass of one color (for example purple symbols on dark glass). With full color, each icon becomes glass in its own colors.
- Works for single apps too.

**Each app on its own** (Customize → Your apps, or hold an app → Edit)
- A new name, an icon from any pack, or your own picture as its icon.
- Its own icon shape, style and finish, different from the rest.
- Its own icon colors: the app's symbol in one color on a background of another.
- Its own name color on the home screen.
- Hide it from the Apps screen.

**Fonts**
- 13 bundled fonts (Inter, Outfit, Space Grotesk, Quicksand, Comfortaa, Playfair Display, Lora, JetBrains Mono, Orbitron, Bebas Neue, Caveat, Pacifico, Press Start 2P) plus the phone's built-in families.
- Import any `.ttf` or `.otf` file from your phone.
- App name size, color, weight and shadow, or hide names entirely.

**Widgets**
- Any widget from your other apps: add, move, resize, open its settings.
- Veneer's own widgets: clock, date, clock with date, greeting, text, search bar, battery (dots or a ring), music (art, title and play controls for whatever's playing) and calendar agenda (your next events in each calendar's color).
- The most popular widget types from setup galleries: photo (your own picture, framed as a rounded card, pill, circle or square, optionally black and white), weather (a square tile or a slim bar), month calendar, analog clock, flip clock and "at a glance" (date, weather and your next event).
- Each one has its own font, size, color, alignment and roundness, and a card behind it: none, frosted glass, dark or your accent color.
- Widget stacks: several widgets in one spot. Swipe up and down to switch between them.

**Home screen and dock**
- Folders: drop one app on another. Name them, color them, ungroup them.
- App shortcuts: hold an app to jump straight to things like "New message" (from the app's own shortcuts).
- Notification dots on apps and folders with unread notifications.
- Gestures: pick what swipe up, swipe down and double-tap do: Apps screen, search, notifications, quick settings, lock screen, Customize, or open any app.
- Search that also does sums: type `12*3+4` and get the answer.
- Grid from 3×3 to 8×10, any number of pages, page dots.
- Dock with 3 to 7 apps, any color or opacity, any roundness, or no dock.
- Darken the wallpaper, hide the status bar or pick light or dark status bar icons.

**Apps screen** (swipe up on the home screen)
- Opens and closes with your finger: it slides up as you swipe up, and swiping down closes it.
- Your wallpaper, blurred and dimmed, behind it. Where Android can blur behind windows (Android 12 and newer on most phones) it blurs whatever wallpaper you have; elsewhere Veneer blurs wallpapers you set in Veneer, and others are only dimmed.
- A grid of icons with names in 4×5, 4×6, 5×5 or 5×6.
- Custom order (the default): pages you swipe left and right through, with dots at the bottom. New apps go at the end. Alphabetical order: every app A to Z in one list you scroll down.
- Search at the bottom, with sums and a web search: a tap anywhere on the bar starts typing. It sits above the navigation bar or gesture area. The ⋮ beside it has Sort, Show hidden apps and Settings.
- While it's open, nothing on the home screen underneath can be tapped (the dock, icons and widgets are switched off, not just hidden), so a tap on the Apps screen never opens something else.
- Hold an app for its shortcuts, App info, Edit, Hide and Uninstall. Keep holding and move it to drop it on the home screen.
- Smooth at your screen's full refresh rate: the screen is built once and kept, every icon is drawn at its final size before it first opens, and the app list is only worked out again when an app is installed, removed or updated.

**Island**
- A small black pill that always sits on the front camera, centered on the hole, over every app and the home screen. It grows to show what's happening and shrinks back when it's over:
  - plugging in: a bolt that pulses once and a battery fill that slides up to the level
  - music: the song's cover as a small round record on the left, turning slowly (once every 8 seconds) while it plays, and the moving bars on the right. Paused, the cover and bars stand still and the music island stays for 1:30 ("Keep music showing after pause": 30 seconds, 1:30, 3 or 5 minutes), so pressing play picks right back up; after that it goes back to resting. Tap it for the full controls: the cover, the song, a progress bar you can drag with the time so far and the song's length, previous / play-pause / next, Lyrics, and Wi-Fi, Bluetooth, flashlight and Do not disturb. Where Android doesn't let apps switch a setting (Wi-Fi, Bluetooth), its button opens Android's own panel for it. Tap outside or swipe up to fold it back. On the lock screen the card shows only the music.
  - new notifications: within a second, with the app's icon, the title or sender and a one-line preview. They drop down from the camera with a small bounce, and the app's icon pops in last. Tap to open the notification. On the lock screen only "New notification".
  - calls: answer and decline buttons when the phone rings, then the call's length while you talk
  - timers counting down, and ringing alarms with their buttons
  - alarms: a small bubble beside the pill when an alarm is set for the next 12 hours
- Only music changes the island. Videos (YouTube, Netflix, Twitch, TikTok, videos in a browser and so on) leave it as it is. Veneer knows the common music and video apps, judges others by the song's details, and lets you pick Music or Video for any app under "Music or video?".
- Lyrics: a Lyrics button on the open music card and on the lock screen player. Lyrics come from [LRCLIB](https://lrclib.net) (free, no account) only when you open them, follow the song line by line when they're timed, and jump the song to a line you tap. Without lyrics it says "No lyrics found for this song". Each song is looked up once and kept on the phone.
- Quick actions: tap the resting island, or swipe down on it any time, for a drop-down of round tiles (Wi-Fi, Bluetooth, flashlight, Do not disturb, auto-rotate, mobile data, location, power saving, airplane mode, hotspot, screenshot, lock screen, power menu) with brightness and volume sliders. Tiles show the real state and update live. Android doesn't let apps switch Wi-Fi, mobile data, airplane mode, Bluetooth, location, hotspot or power saving themselves, so those tiles (marked with a small arrow) open Android's own pop-up or page. Pick, add and drag tiles into order in Customize → Island.
- Opening and closing is one smooth motion of about 0.3 seconds, straight to the new size with no bounce, at the screen's full refresh rate. The island's window is resized once per change (not on every frame) and only the island's visible shape takes taps. Animations turn off with Android's "Remove animations".
- Customize → Island, under "Customize: look": width, height, corner roundness, color and transparency, text and highlight colors, an outline or glow in its own color, and a nudge up, down, left or right, with "Snap to camera" to center it again. Changes show on the preview and on the real island as you make them.
- Under "Customize: behavior": what opens it (charging, music, notifications, timers and alarms, calls), which apps are allowed on the island, "Hide message text", how long it stays open (2 to 10 seconds), what a tap and a long press do (open the app, expand the island or nothing), "Hide in full screen apps" (off unless you turn it on), and "Reset to defaults".
- A Status panel at the top of Island settings shows whether "Appear on top" and notification access are granted, whether Android has connected Veneer's notification listener, whether the island is running, the last notification it got and the last time it opened. Anything missing gets a warning with the button that fixes it, and "Send test notification" tries it out. The "Show the island" switch only shows on when the island can actually run.
- It keeps running after you close Veneer or turn the screen off, and comes back by itself after a restart or an update. When the phone is turned, it moves to the side with the camera.
- **Above the status bar:** Samsung draws its status bar over other apps' windows, so with only "Appear on top" the status bar covers the island and takes your taps. Android lets only accessibility services draw above it, so Customize → Island walks you through turning on Veneer's, including Android's "Allow restricted settings" step for apps installed from a file. With it on, the island is above everything, taps on it work on the home screen, the lock screen and in every app, and they never open the notification shade.

**Lock screen player**
- While music plays, Veneer's full-size player is already on the lock screen when you turn the screen on (power button, lift to wake, double tap). No tap needed.
- The clock and date at the top, the big cover with rounded corners, the song and artist, and a card with where the sound plays ("This phone", headphones or a Bluetooth device) and a Media output button, a progress bar with the time so far and the song's length, and Like, Previous, Play/Pause, Next and Shuffle. Like and Shuffle are the music app's own buttons (Spotify's heart, for example) and hide when the app doesn't have them. A Lyrics button shows the lyrics in place of the cover.
- It's in place before the screen turns on: when the screen goes off while music plays, Veneer waits for the lock to engage (checking every 50 ms; Samsung phones take a moment longer than others) and opens the player then, with no animation, under the dark screen.
- Background: your wallpaper behind the player, blurred and dimmed. "Background transparency" goes from 0% (solid dark, tinted with the cover's colors) to 100% (only the wallpaper), 50% to begin with, and Blur is a switch. Only the wallpaper shows through: the lock screen's own clock, notifications and Now Bar stay hidden behind the player. Android lets apps show the home screen wallpaper but not a separate lock screen one, so if yours differ, pick the lock screen picture under "Your picture" (it's blurred the same way). Blurring the wallpaper needs Android 12 or newer and pauses in power saving.
- While locked only the music can be controlled. Swipe up to unlock with your PIN, pattern or fingerprint as usual; once the phone is unlocked the player closes and you're back where you were.
- When the music stops, the next time you turn the screen on the normal lock screen shows.
- Turn it off, and set the background, in Customize → Island → Lock screen. It needs notification access (to see the music), and "Appear on top" or the accessibility service (to open over the lock screen on its own).

**Colors**
- One screen with every color: accent, app names and widget text, icon symbol and background, dock, Apps screen. Or take them all from your wallpaper in one tap.

**Wallpaper and system colors**
- Any picture from your phone as the wallpaper, for the home screen, lock screen or both.
- Wallpaper shuffle: pick any number of your own pictures and Veneer rotates them every time you lock, every hour or every day, on the home screen, lock screen or both. It switches while the screen is off.
- Or make one: solid, vertical, diagonal, glow, aurora (soft overlapping glows) or tendrils, in two or three colors you pick.
- Three free photos are included too (Spider lilies, Lone lily and Mirror sky, from Wikimedia Commons; credits in the app and below).
- Edge glow: a light sweeps around the screen edge when you unlock, and in green, blue or red when the sound mode changes (like Samsung's edge lighting routines).
- On Android 12 and newer the phone takes its system colors (quick settings, Settings, keyboard, Material You apps) from the wallpaper, so the gradient maker doubles as a system color picker.

**Saving and backup**
- Save the look you built, switch between your saved looks, or export one to a file for another phone.
- Back up and restore your whole setup.

## What Android doesn't allow

No app can restyle the system itself or the inside of other apps, so Veneer works as your home screen:

- **System UI** (quick settings, the Settings app, the keyboard): only through wallpaper colors on Android 12+.
- **System font** (the font inside other apps): only your phone's own settings can change it. Samsung, Xiaomi, OPPO, vivo, OnePlus and others have a font picker there, and Veneer links to it.
- **Icons elsewhere** (notifications, the share sheet, recent apps) come from the system and keep their original look.

## Install

1. Download `app-release.apk` to your phone and open it. Allow your browser or file manager to install apps when Android asks.
2. Open **Veneer** from your app list and tap **Set as home app**.
3. Press the home button.

To switch back, go to Settings → Apps → Default apps → Home app.

## Updates

Veneer updates itself, so you never download APK files by hand after the first install:

1. Every time the version in `app/build.gradle.kts` changes, GitHub builds Veneer from this repository and publishes it under [Releases](https://github.com/thatonecrazy/Android-custom/releases), signed with the same key as every release before (the key in `app/debug.keystore`; its fingerprint starts AC:B9:CB:8E). Each release also has a higher build number, so Android always takes it as an update.
2. **Customize → Updates** shows the version on your phone, the newest version on GitHub, when Veneer last checked, and **Check now**. Veneer also checks by itself whenever you open it (at most every half hour) and once a day in the background, and sends a notification when there's a new version. You can turn automatic checks off there.
3. Tap **Download and install**: a progress bar shows the download, Veneer makes sure it's a newer Veneer signed with the same key, and Android's install window opens. Confirm it, and Veneer opens again on the new version. The first time, Android also asks you once to let Veneer install apps (**Open setting**); the update carries on by itself when you come back.
4. If anything goes wrong, the Updates page says what and how to fix it, with the button for it: no internet, GitHub's hourly limit (60 checks an hour per internet connection), a download that broke off (**Retry**), "Install unknown apps" not allowed (**Open setting**), and every reason Android gives for "App not installed" (a different signing key, not enough space, a damaged download, Play Protect or Samsung's Auto Blocker). Safe Mode can update Veneer too, in case a new version is what fixes a crash.

Veneer reads the releases without a GitHub account, so this works while the repository is public. Apps like [Obtainium](https://github.com/ImranR98/Obtainium) can follow the same releases if you prefer.

## If Veneer stops working

Veneer is built so a bug can't lock you out of your phone:

- **Safe Mode.** If Veneer crashes or freezes twice, each time within a minute of starting, the next start opens Safe Mode instead of the home screen, from the home button and from Veneer's icon alike. In Safe Mode the island is off, the screen says what happened, and it has three buttons: **Open default home app settings** (to switch to another home app), **Show crash details** (with a Copy button) and **Try normal mode again**.
- **Last crash.** Every crash and freeze is saved on the phone. Customize → Last crash shows the latest one with a **Copy** button, so you can paste it into a message without a computer.
- **The island can't take Veneer down.** If something goes wrong inside the island, only the island stops: the error is saved under Last crash, Customize → Island says so, and **Try again** brings it back.
- **The home screen draws right away.** Your apps and icons load in the background; until an icon is ready, a soft placeholder holds its spot.
- Veneer only asks to become your home app when you tap **Set as home app**, never on its own.

To switch to another home app at any time: Settings → Apps → Default apps → Home app.

## Using it

| Do this | To get |
| --- | --- |
| Swipe up | The Apps screen, following your finger (swipe down to close it), or whatever you pick |
| Swipe down | Notifications, or whatever you pick |
| Double-tap an empty spot | Nothing until you pick something, like locking the screen |
| Hold an empty spot | Widgets, wallpaper, Customize, add or remove pages |
| Hold an app or widget | Its menu and shortcuts; keep holding and drag to move it, or drop it on the dock |
| Drop an app on another app | A folder (drop more apps on it to add them) |
| Hold a widget, then "Stack another widget here" | A widget stack you swipe through |
| Hold near the screen edge while dragging | Move to the next page |
| Hold an app in the Apps screen | Its shortcuts, App info, edit, hide, uninstall; keep holding and move it to drop it on the home screen |
| Tap the clock, date or battery widget | Alarms, calendar, battery settings |
| Tap a photo widget | Pick its picture (hold it, then "Edit style" to change it later) |
| Tap a weather widget | Weather settings: your location or a city, °C or °F |

**Veneer** in the Apps screen opens all the customization screens.

### Optional permissions

Veneer asks for these only when you turn on the feature that needs them:

- **Notification access** for notification dots, the music widget and the island's notifications, calls, timers and music (Android shares notifications and media sessions only with apps that have it).
- **Appear on top** ("Display over other apps") for the island, so it can show over every app. The island's window is only as big as the island and lets every tap around it through.
- **Notifications** (Android 13 and newer) only for "Send test notification" in Island settings.
- **Calendar** for the calendar agenda and "at a glance" widgets.
- **Approximate location** for the weather widgets, if you'd rather not pick a city. Only a rough position (rounded to about 1 km) is sent to [Open-Meteo](https://open-meteo.com), a free weather service that needs no account. Without it, weather works from the city you choose.
- **Internet** is used for the weather, for lyrics (only when you open them) and for checking GitHub for Veneer updates.
- **Install apps** lets Veneer install its own updates. Android asks for it once, the first time you update.
- **Accessibility service** ("Veneer"), for the island: with it on, the island draws above the status bar and on the lock screen, and taps on it always reach it. With only "Appear on top", Samsung's status bar covers it. Customize → Island walks you through turning it on. Also needed if you pick "Lock screen" for a gesture. Android only lets accessibility services draw above the status bar and lock the screen; Veneer's reads nothing on screen.
- **Modify system settings** and **Do Not Disturb access**, asked for the first time you use the island's auto-rotate, brightness or Do not disturb tiles. The tile says why and opens the right Android page.

## Building

Needs JDK 17 or newer and the Android SDK (platform 37, build-tools 37). Put the SDK path in `local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.

```bash
./gradlew :app:assembleRelease      # app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest    # unit and Robolectric UI tests; writes docs/screenshots/
```

The UI tests run the real home screen and customization screens in Robolectric with native graphics: launching, swiping the Apps screen open with a finger, its pages and search, long-press menus, drag-and-drop, building a look step by step, changing a single app, and rendering every icon shape and style. `PreviewsTest` changes every setting on each Customize page with a preview and checks the preview shows it, as a picture, a 2-second label or the edge glow; the latest results are in [docs/preview-checks.md](docs/preview-checks.md).

`.github/workflows/release.yml` builds and publishes a release on GitHub whenever the version changes.

Builds are signed with `app/debug.keystore`, a project-specific debug key committed on purpose so every build installs over the previous one. Use your own private key before publishing to a store.

## Project layout

| Path | What it holds |
| --- | --- |
| `data/` | Saved state (look, layout, per-app changes) and grid placement logic |
| `apps/` | The list of installed apps across profiles, launching, uninstalling |
| `icons/` | Icon shapes, rendering (shapes, themed, grayscale), icon pack parsing, icon cache |
| `fonts/` | Built-in, bundled and imported fonts |
| `widgets/` | Hosting other apps' widgets |
| `system/` | Wallpaper generation, notification shade, system settings shortcuts, the island's window, status and notification reading, quick actions, music-or-video rules, lyrics lookup, self-updates |
| `ui/launcher/` | Home screen, dock, drag and drop, the Apps screen, widget picker, Veneer widgets |
| `ui/island/` | The island, its animations, the quick actions drop-down and lyrics |
| `ui/customize/` | Every customization screen, and the previews at the top of them (`Previews.kt`) |
| `ui/common/` | Shared controls, color picker, font picker, per-app editor |

## Licenses

The bundled wallpaper photos come from Wikimedia Commons: "Lycoris Radiata 2017 2" by Chihiro H (CC BY 3.0), "Red spider lily (Lycoris radiata)" by Offnfopt (public domain) and "Uyuni Salt Lake (Salar de Uyuni), Bolivia, 12-2022" by Abel Maestro Garcia (public domain). They are cropped and recolored; full credits and links are in `app/src/main/assets/photo_credits.txt` and in the app under Backup → Photo and weather credits.

Weather data comes from [Open-Meteo](https://open-meteo.com) (CC BY 4.0).

The bundled fonts are under the SIL Open Font License 1.1; their full license texts are in `app/src/main/assets/font_licenses.txt` and shown in the app under Backup and about.
