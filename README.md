# S1-Dash

An in-car dashboard for the Audi S1 / A1 (8X, PQ25) that runs on an Android
head unit, styled like the car's own instrument cluster and MMI, so it reads
as OEM+.

![S1 Dash in the car: picking a map on the stalk, high-speed logging, the dials, all-wheel drive, Chrono, the logger and the three themes](docs/video/s1-dash.webp)

*38 seconds, no sound ([full-size video](https://github.com/louij2/S1-Dash/raw/main/docs/video/s1-dash.mp4), a 7 MB download). The dash screens were added in the edit, with demo data. Engine data
needs a Simos18 ECU and a Bluetooth OBD dongle; map slots and high-speed logging need a patched ECU; Haldex data
needs OpenHaldex. No car? [Download the app](https://github.com/louij2/S1-Dash/releases/latest) and try Demo mode.*

- **Gauges**: boost (manifold pressure minus atmospheric, with a peak-hold mark and your expected peak marked),
  oil temp, coolant, Haldex clutch temp, Haldex lock, mode and voltage.
- **Engine data**: the same live set SimosTools logs: MAP and target, ambient, IAT, knock per cylinder,
  timing, wastegate, AFR / lambda, trims, fuel pressures, turbo speed and more.
- **Haldex**: switch OpenHaldex modes from the screen; clutch / module temps, voltage, and its health as OpenHaldex reports it (limp mode, faults, the AWD lamp, temperature protection), plus the car's bus rate against OpenHaldex's CAN-sleep threshold.
- **Alerts**: one list for the whole app. A critical alert (Haldex limp mode, fault or warning lamp, Haldex too hot, OpenHaldex likely to fall asleep or stopping answering while driving, coolant or oil hot, clutch slipping, a flat battery) comes up in red across every screen with a quiet chime, and over CarPlay too (with *Display over other apps*); warnings (knock, overboost, a new fault code, a fault stored in the Haldex) in amber. Dismiss hides one until it ends and comes back, or gets worse; Next steps through several; the knob works too. Settings › Alerts has the history (time, the readings then, still on / ended / dismissed, Show again), the chime and CarPlay switches, and an optional Expert-mode reminder. Read-only: nothing is sent to the car or OpenHaldex.
- **Chrono**: a lap timer (set the start/finish line where you are, laps from GPS with a live delta to your best, or by hand with no GPS) and performance timers (0-100 km/h, 0-60 mph, 100-200, 1/8 and 1/4 mile with trap speed, 100-0 braking distance), beside the g-force circle. GPS and g-force come from the head unit, or from a phone running S1 Dash as a sensor over the car's Wi-Fi.
- **Your car**: choose your S1's paint and contrast roof arch. The picture is a real S1 photo, recoloured to the paint you choose; or use a photo of your own car (a cut-out PNG on a transparent background looks best) and tap its lights so they glow with the brake and blink with the hazards, or the drawing. S1 Dash starts with the S1 badge, then the headlight wakes up (red accents first, then white), and the car turns into the Car page while its options swing in round it. Left alone, it opens Performance and the dials sweep to the top and back like the cluster at ignition; touch the Car page to stay there, or tap during the start-up to skip it. Settings › Your car › Start-up has New, Classic (just the badge with a light sweep) and Off, Then open picks Performance, the last screen you used or the Car page, and Start-up logo swaps the badge for a picture of your own, which stays on the device. With your own car photo, tap Headlight… to mark where the start-up begins. The Car menu fits on one screen as tiles with their live values, beside your S1 with the Haldex mode, battery and oil temperature, and the car pictures light their brake lights, hazards and handbrake live from OpenHaldex. The start-up and the needle sweep can be switched off in Settings › Your car.
- **Song and route on the centre display**: like the S1's own cluster, the display between the dials gets a navigation page (next turn, distance, ETA from Google Maps, Waze, OsmAnd and other navigation apps) that takes over about 1 km before a turn, and a now-playing page (cover, title, progress, controls) that shows each new song for a few seconds. Tap the display to change page. Needs notification access once; Settings › Display › What S1 Dash can see lists the players and routes it can read.
- **Tyres** (Settings › Tyres (TPMS), #982): pressures and temperatures from a cheap USB TPMS receiver (four sensors, in-wheel or screw-on caps). Plug the receiver into the unit with S1 Dash and choose "USB receiver here", or into the head unit, run S1 Dash there too with "Send to the dash" on, and choose "From the head unit" on the dash: the tyres come over the same Wi-Fi link a phone uses. The Tyres screen (Car menu) shows the car from above with each tyre's pressure, temperature and how long ago it was heard; the ring menu's Tyres item shows the four pressures as a square laid out like the car's corners (FL FR over RL RR, with temperatures under the car when it's picked), the Performance screen's Haldex car has each pressure beside its wheel (Settings › Tyres can switch that off), and Engine data has a Tyres page. A low, high or hot tyre is amber, an alarm red. Tyre pressures have their own unit, psi by default (Settings › Units › Tyres: psi, bar or kPa), so boost can stay in bar. Alerts: 10 % under your cold target, 20 % under (alarm), 30 % over, over 85 °C, losing more than 0.2 bar a minute, a sensor's low battery, and a sensor quiet for 10 minutes while driving. Wheels can be swapped after a tyre rotation. The receiver's protocol isn't confirmed yet: every byte it sends is kept in logs/tpms-raw.log, and "Simulated" tries the screens without one. The receiver is only read; nothing is sent to it or the car.
- **Battery monitor**: reads a Leagend BM6 on the battery posts over Bluetooth: live voltage, charge and temperature (tile, dial, centre line, logger), alerts above 15.0 V, below 11.8 V parked or not charging while running (checked against the ECU and Haldex voltages), the last start's voltage dip, and the overnight resting voltage from the monitor's own history. S1 Dash keeps the BM6's only connection, so don't use its app.
- **Soft keys on the driver's side**: Back / Performance sit bottom right for right-hand drive (default) or bottom left for left-hand drive. Settings › Controls & CarPlay.
- **Car page styles**: Classic (tiles beside the car) or Ring: your S1 in the middle with the menu round it, like the MMI's Car page. Tap an item to open it; the knob or arrow keys (and sideways drags) move the red highlight round the ring and press opens. Settings › Your car › Car page.
- **Logs to s1-logs**: S1 Dash's own logs, and SimosTools' from a folder you pick once, go to an s1-logs server by themselves whenever there's internet: after each log, every 15 minutes (WorkManager), and on Sync now. Store and forward: logs are always kept on the unit first, with a copy in Documents/S1Dash/logs that outlives an uninstall. It never uploads over a Wi-Fi without internet (the OpenHaldex hotspot) and goes through a VPN such as Tailscale when that's on. Pair once with the 6-digit code from the server's Devices page; short or idle logs don't trigger the server's alerts. Settings › Logs & upload.
- **Track the car** (off unless you switch it on, Settings › Logs & upload): sends where the car is to your own paired s1-logs server and nowhere else: a position every 5 s while the engine runs, ignition on and off, and the parked spot. At the next start it says "moved while off" if the car is more than 150 m (or twice the GPS accuracy) from where it was left, "GPS lost" if the fix goes, and "jamming suspected" if GPS and mobile data drop together. If the unit stays powered with the engine off, it sends a heartbeat every 5 minutes. Positions are queued on the unit and sent in batches when there's internet, never over the OpenHaldex Wi-Fi. The **Trips & tracker** screen (Car menu) shows it: a small map of the current or last trip, the parked spot and your other trackers (drawn on the unit, no map tiles), Track the car on/off with what's waiting and when it last sent, the recent events (engine on/off, parked, moved while off, GPS lost, jamming), the texts answered, and the other trackers the server knows (for example a LoRaWAN tag), with how long ago each was heard, how far from the parked spot, and battery.
- **Text the car** (off unless you switch it on, Settings › Text the car): text the unit's SIM "S1 <PIN> WHERE" and it answers by SMS with the position, the time of the fix and Google/Apple Maps links; "S1 <PIN> STATUS" adds engine state, speed and battery voltage. Read-only: those two commands are all it knows. Only numbers on your list get a reply, the PIN is stored as a salted hash, it answers at most once a minute and 10 times a day, and 5 wrong PINs lock it for an hour; anything else is ignored without a reply. It needs the SMS permission and a SIM that takes texts, and only works while the unit has power. S1 Dash doesn't need to be the default SMS app.
- **Map slot (ECU switch patch)**: with a switch patch and the HSL logging patch on the ECU and the SimosTools dongle, S1 Dash shows the active map top right on every screen (MAP 1, and your name for it). While you pick a map with the cruise stalk it shows MAP 1 → 3, and it blinks five times when the new map is set. It reads two RAM bytes through HSL's logger (the same 3E service SimosTools logs with); the address table goes in once per connection while the car is stopped. Off by default: Settings › Map slots, which also has your map names and the stalk steps.
- **No scrolling, pages you swipe**: nothing scrolls up and down. A list longer than the screen (battery history, trips, fault codes, recordings, pickers) flows into pages you swipe sideways like a carousel (past the last page comes the first again), with dots next to the title; the wheel or rotary keys turn the page at its edge, and the wheel's next / previous turn pages before screens. Engine data has four pages (Overview, Boost and fuel, Knock and clutch, Haldex and battery; a fifth, Tyres, with tyres set up) of up to 16 tiles: Edit picks what each tile shows, adds tiles or a page, and Default puts the standard pages back.
- **Settings that fit the screen**: Settings opens on eighteen tiles (Display, Units, Dials, Centre display, Your car, Map slots, OpenHaldex, Engine ECU, ECU information, Battery & trips, Tyres (TPMS), Chrono & logger, Logs & upload, Text the car, Alerts, Controls & CarPlay, Permissions, Updates & demo), each showing its state; the list and every page fit the screen without scrolling.
- **Dragy**: Chrono's Timers tab opens the Dragy app when it's on this unit. Settings › Chrono & logger › Dragy › Check listens to a Dragy for 20 seconds (close its app first, it takes the only connection) and saves what it sends in logs/dragy-raw.log, the first step to using its 10 Hz GPS in Chrono. It never writes to the Dragy.
- **Updates inside the app**: S1 Dash looks for a new release on GitHub every 6 hours when there's internet (never over the OpenHaldex Wi-Fi), downloads it in the background and shows "Update ready" at the top of the Car menu. Installing takes a tap and Android's confirm, never while moving. The download must match the release's SHA-256 and be signed like the installed app, or it's deleted. Settings › Updates & demo turns it off or checks now, and All releases lists every release with what it changed, to install a newer one or reinstall this one. The first time, Android asks you to allow S1 Dash to install apps.
- **Battery like the BM6 app, and where you parked**: battery type setting (lead-acid, AGM, lithium), day, week and month history with each start marked, a verdict on every start (good, fair, weak), and a guided charging-system test (idle, loads on, revs). Trips and parking records each drive from the dash's GPS or a phone sending to it: date, time, distance, top speed and the route, plus where the car was left, with Open in Maps. It all stays on the device; you can send the parked spot to your own Home Assistant webhook if you want.
- **OpenHaldex backups**: the controller's settings are backed up whenever they change (the last 30 on the head unit, and a copy on a backup server if you set one). If they change a lot at once, as after a factory reset, S1 Dash warns and restores a backup in one tap. Backups are the same file as OpenHaldex's own Export Config; the BLE pairing code and Wi-Fi passwords are never in them.
- **Fault memory, every module**: like a VCDS auto-scan, through the SimosTools dongle and the car's gateway. Scan reads the fault codes in each module you tick (engine, ABS/ESC, airbag, instruments, Haldex, steering, climate, parking aid, immobiliser and more), one at a time; Clear erases them in one module or all ticked ones, only with the car stopped and after a confirm (the standard clear-codes request, nothing else is written). The first time, **Find…** asks each module for its name to learn where it answers. While driving only the critical ones (engine, ABS/ESC, airbag, Haldex, instruments) are counted, one a minute, and a new fault there shows on the centre display; the rest stay quiet. Older modules that use VW's TP2.0 protocol (on the A1: body control, gateway, doors, sound, MMI) need VCDS. With a paired s1-logs server every scan and clear is uploaded. The amber engine-light indicator can be turned off; Haldex codes can also be read through OpenHaldex.
- **Clutch estimate** (manual gearbox): slip % and a clutch load bar, worked out from rpm, speed, gear and
  torque because the car has no clutch temperature sensor. Warns when the clutch slips under load.
- **Data logger**: CSV at 10 Hz on the head unit's storage. Every recording is also saved as a SimosTools-format CSV (`logs/simostools/simos_….csv`, and in Documents/S1Dash/logs), which YakTuner, ECUxPlot and other SimosTools log readers open as they are.
- **HSL logging**: on an ECU with the HSL patch whose RAM addresses are known (8X0906259 software 0003 only), recordings come over HSL (service 3E) through the SimosTools dongle: 49 channels in one request, including the wastegate, flow-factor and combustion-mode channels YakTuner needs and mode 22 doesn't have. The channel list, names, units and scaling are the same as the SimosTools list for this ECU. The address table is written once, with the car stopped, and is HSL's own logging buffer; nothing else is written. If the ECU is another version or HSL doesn't answer, recordings use mode 22 as before. Settings › Chrono & logger › Record over HSL. The addresses were found in the ECU's code and haven't been checked in the car yet.
- **ECU files**: five slots for CAL files. S1 Dash checks the car, hands the file and dongle to SimosTools
  for the flash, then runs a health check when you come back.
- **Open SimosTools** from the menu; the app lets go of the dongle and takes it back when you return.
- **Connections**: Wi-Fi, Bluetooth, the unit's hotspot and the car's Wi-Fi repeater on one screen with big buttons, one tap from the Wi-Fi icon by the clock or from the menu, and by knob. It asks first when something would drop: Bluetooth off while a log records or a dongle is connected, the hotspot off, Wi-Fi on while the hotspot is up. Android doesn't let an app built for current versions switch these, so a small helper app, **S1 Dash Switches** (`switches/`, no screen, answers only apps signed with the same key), does it; without it a tap opens Android's own panel. The hotspot switch needs *Modify system settings* allowed once for the helper. The repeater part talks to a small control API on the repeater (status, car only, auto, restart, reboot) and needs its token once, which stays on the unit.

## Screens

Rendered from the app's own UI by `docs/screens/render.sh`. The dials and engine data play back 45 s of a
real SimosTools log (a third-gear pull, engine readings only); everything else is the made-up demo data.

| Performance (800×480) | Wide screen (1920×720) |
|---|---|
| ![](docs/screens/perf-800x480.png) | ![](docs/screens/perf-1920x720.png) |

| Menu (ring) | Menu (tiles) | Engine data |
|---|---|---|
| ![](docs/screens/menu-ring.png) | ![](docs/screens/menu-tiles.png) | ![](docs/screens/engine.png) |

| All-wheel drive | Chrono | Data logger |
|---|---|---|
| ![](docs/screens/awd.png) | ![](docs/screens/chrono.png) | ![](docs/screens/logger.png) |

| Battery (BM6) | Tyres (TPMS) | Tyre warnings |
|---|---|---|
| ![](docs/screens/battery.png) | ![](docs/screens/tyres.png) | ![](docs/screens/tyres-leak.png) |

| Trips & tracker | Fault memory | Replaying a log |
|---|---|---|
| ![](docs/screens/trips.png) | ![](docs/screens/faults.png) | ![](docs/screens/replay.png) |

| Connections, in the car | Connections, at home without the helper |
|---|---|
| ![](docs/screens/connections.png) | ![](docs/screens/connections-home.png) |

| Clutch slipping warning | Left-hand drive keys | ECU files |
|---|---|---|
| ![](docs/screens/perf-clutch.png) | ![](docs/screens/perf-lhd.png) | ![](docs/screens/ecu-files.png) |

| Before the flash | In SimosTools | Health check |
|---|---|---|
| ![](docs/screens/flash-checks.png) | ![](docs/screens/flash-handoff.png) | ![](docs/screens/flash-health.png) |

### Settings

| All settings | Dials | Map slots |
|---|---|---|
| ![](docs/screens/settings.png) | ![](docs/screens/set-dials.png) | ![](docs/screens/set-slots.png) |

| Battery & trips | Tyres (TPMS) | Logs & upload |
|---|---|---|
| ![](docs/screens/set-battery.png) | ![](docs/screens/set-tyres.png) | ![](docs/screens/set-logs.png) |

| Text the car | Controls & CarPlay | Updates & demo |
|---|---|---|
| ![](docs/screens/set-sms.png) | ![](docs/screens/set-controls.png) | ![](docs/screens/set-system.png) |

[Units](docs/screens/set-units.png). [Classic menu on a phone in landscape, 2.1:1](docs/screens/menu-tiles-wide.png). [Tablet, 16:10](docs/screens/perf-tablet.png). Portrait screens stack the full engine data set under the dials:
[A1 quattro theme, 1080×1920](docs/screens/perf-portrait.png). Themes: **S1 cluster**, **A1 quattro**, **MMI black**.
Only the Performance screen has its own wide layout; the other screens keep their 800×480 layout, scaled to fit.

## Android Auto (experimental)

For cars that only have Android Auto, through a wireless dongle or the factory screen. S1 Dash
runs on the phone and adds an icon with live readings and Haldex modes as simple lists. Android
Auto doesn't allow the dials.

1. Install S1 Dash on the phone, open it once, allow Bluetooth and set up your adapters.
2. In Android Auto's settings, tap the version 10 times to unlock developer settings. Then, from the
   three-dot menu, open **Developer settings** and turn on **Unknown sources**. This can reset after updates.
3. Reconnect to the car. The S1 Dash icon is with the other apps; you may need to enable it in Android Auto's launcher settings.

Wireless Android Auto may stop the phone joining OpenHaldex's Wi-Fi, which would leave Haldex readings empty.

## Which head units

One APK for all of them (Android 9 and newer):

- **MITM box behind the original fold-down screen** (Android 9).
- **Carlinkit T-Box style boxes** (Android 13), which can hold several Bluetooth links at once.
- **Big replacement screens** (10", 13", landscape or portrait) and **phones** mirrored to the car's screen.

The UI picks the largest size that fits the screen, whatever its shape. Wider screens get an
extra column of engine data, and portrait screens stack it under the dials. If the edges are
hidden, or you'd like more on screen, **Settings › Display › Screen size** makes it smaller.

## Switching to CarPlay and back

On a head unit that shows CarPlay through an app (ZLink, AutoKit, Carlinkit and similar):

1. **Settings › Controls & CarPlay › CarPlay app › Choose…** and pick the app that shows CarPlay. Apps that look like CarPlay are listed first.
2. A **CarPlay ↗** button then sits in the top bar of every screen (and in the Car menu). One tap opens CarPlay.
3. To come back, tap the round **S1** button floating over CarPlay. Drag it wherever it's out of the way and it stays there. The first time, Settings asks you to allow "draw over other apps".
4. Many Android head units can also launch an app from a steering-wheel or hardware key (look for "key learning", "steering wheel keys" or "custom key" in the head unit's car settings). Assigning one key to S1 Dash gives a one-press way back as well.

## Where the data comes from

| Data | Source | Notes |
|---|---|---|
| Haldex mode, lock, clutch / module temp, voltage, codes | [OpenHaldex-C6](https://github.com/louij2/OpenHaldex-C6) over its Wi-Fi (default `192.168.1.1`) | Turn on **Enable Live Diagnostics** in OpenHaldex for the temps and voltage. |
| Engine data (boost, oil, coolant, knock, …) and engine codes | The Simos18 ECU through a Bluetooth dongle | **SimosTools dongle** (BLE ISO-TP bridge, found by name `BLE_TO_ISOTP20` or by MAC), or an **ELM327** dongle by MAC, for example the steering wheel's while the wheel is switched off. |
| Tyre pressures and temperatures | A USB TPMS receiver (CH340 / CP210x / PL2303 / FTDI serial), on this unit or on the head unit and sent over Wi-Fi | Read with [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android). The decoder is a first guess from [cedricp/USB-TPMS](https://github.com/cedricp/USB-TPMS) and [SamSkjord/TPMS](https://github.com/SamSkjord/TPMS) until a real receiver's bytes (logs/tpms-raw.log) confirm it. |
| Clutch slip and load estimate | Worked out from engine data | An estimate, not a reading. Gear ratios are learned while cruising. |
| Demo mode | Built in | Made-up readings, or a real log replayed (below), for trying it without the car. |

**Replay a log** (Settings › Updates & demo › Demo › Replay a log) plays a real log at its own timing on every
screen, alert and Android Auto tile: one from the paired s1-logs server, an S1 Dash or SimosTools CSV picked on the
unit, or the built-in made-up sample. A red REPLAY badge shows in every header; tap it for play / pause, ½× to 4×,
seek, loop and close. It stops by itself as soon as real data comes in from the ECU or OpenHaldex or the car moves
(over 3 km/h), and the logger, trips, tracker, texts and flash checks only ever see real readings. In the browser
demo: `index.html?replay=sample` (add `&still&rpos=14` for a fixed frame), `?replay=<CSV address>`, or Open a file….

Only one app can use a dongle at a time. ELM327 adapters must be Bluetooth Classic,
not Bluetooth LE or Wi-Fi. If an adapter is slow, the app polls the core dials first and
says so in Settings, and it fetches the other values only where a screen needs them.
The ELM327 path asks for one value per
request, because clone ELMs mangle multi-frame replies; reading the full engine
code list needs the SimosTools dongle.

The ECU identifiers and scaling come from SimosTools' mode-22 list
(Switchleg1/SimosTools, `PID/PIDList22-USA.csv`), converted to metric.

## Install

1. Download `S1-Dash-<version>.apk` from the [latest release](https://github.com/louij2/S1-Dash/releases/latest).
2. Get it onto the head unit: download it there, or copy it to a **FAT32** USB stick
   (many head units can't read exFAT) and open it with the file manager.
   Allow "install unknown apps" when asked.
3. Open **S1 Dash** and allow Bluetooth (and Location on Android 9) when asked.
4. **Menu › Settings**:
   - **OpenHaldex**: on, address `192.168.1.1`, and join the head unit to the controller's Wi-Fi.
   - **Engine ECU**: pick the dongle type, then **Choose…** to pick it from the paired Bluetooth devices
     (pair it in Android's Bluetooth settings first).
   - No car handy? Turn on **Demo mode**.

New versions install over the old one and keep your settings.
For the "Open SimosTools" button, install [SimosTools](https://github.com/Switchleg1/SimosTools) as well.

## Build

```sh
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
```

JDK 17 and the Android SDK (API 34). The UI is plain HTML/JS in
`app/src/main/assets/ui/` and also runs in a desktop browser with demo data:
open `index.html?screen=perf&theme=s1`. CI builds a debug APK on every push, and
every merge that changes the app publishes a signed release with the next patch
version. Docs-only merges don't. The release key is not in the repo, so builds you
make yourself won't install over an official release (uninstall it first).

Design notes: [docs/DESIGN.md](docs/DESIGN.md). Original mockup: [docs/mockup/](docs/mockup/).
README screenshots: `docs/screens/render.sh`.

## Disclaimer

A hobby project, not affiliated with or endorsed by Audi AG or the Volkswagen
Group. Audi, S1, A1 and quattro are their trademarks, used here only to say
which cars this is for. Use at your own risk and keep your eyes on the road:
set it up while parked. The app only reads data, apart from changing the
OpenHaldex mode and clearing fault codes, which you ask for on screen. It never
flashes the ECU itself: SimosTools does that, and a failed flash can stop the car
starting, so use a battery charger and a file you trust.

ECU identifiers and scaling come from
[SimosTools](https://github.com/Switchleg1/SimosTools)' mode-22 list; the
SimosTools dongle protocol is documented there too. Haldex data comes from
[OpenHaldex-C6](https://github.com/louij2/OpenHaldex-C6). Fonts: Barlow and
Barlow Semi Condensed (SIL Open Font License, `app/src/main/assets/ui/fonts/OFL.txt`),
standing in for Audi's own.

## Licence

MIT, see [LICENSE](LICENSE).
