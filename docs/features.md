# Features

[Back to the README](../README.md) · [Screenshots](screens.md) · [Setup](setup.md)

**On this page:** [Dials and engine data](#dials-and-engine-data) · [All-wheel drive](#all-wheel-drive) ·
[Alerts](#alerts) · [Chrono](#chrono) · [Logging](#logging) · [Map slots and ECU files](#map-slots-and-ecu-files) ·
[Fault codes](#fault-codes) · [Battery](#battery) · [Tyres](#tyres) · [Trips, tracker and texts](#trips-tracker-and-texts) ·
[Song and route](#song-and-route) · [Your car and the start-up](#your-car-and-the-start-up) ·
[Menus and controls](#menus-and-controls) · [Connections](#connections) · [Updates](#updates)

## Dials and engine data

- **Gauges:** boost (manifold pressure minus atmospheric, with a peak-hold mark and your expected peak marked),
  oil temperature, coolant, Haldex clutch temperature, Haldex lock, mode and voltage.
- **Engine data:** the same live set SimosTools logs: MAP and target, ambient, IAT, knock per cylinder, timing,
  wastegate, AFR / lambda, trims, fuel pressures, turbo speed and more.
- **Pages of tiles:** Engine data has four pages (Overview, Boost and fuel, Knock and clutch, Haldex and battery) of up
  to 16 tiles, and a fifth, Tyres, once tyres are set up. **Edit** picks what each tile shows, and adds tiles or a page.
  **Default** puts the standard pages back.
- **Clutch estimate** (manual gearbox): slip % and a clutch load bar, worked out from rpm, speed, gear and torque,
  because the car has no clutch temperature sensor. It warns when the clutch slips under load.

## All-wheel drive

Needs an [OpenHaldex-C6](https://github.com/louij2/OpenHaldex-C6) controller.

- **Modes:** switch OpenHaldex modes from the screen.
- **Live data:** clutch and module temperatures, voltage, and its health as OpenHaldex reports it (limp mode, faults,
  the AWD lamp, temperature protection), plus the car's bus rate against OpenHaldex's CAN-sleep threshold.
- **Backups:** the controller's settings are backed up whenever they change: the last 30 on the head unit, and a copy
  on a backup server if you set one. If they change a lot at once, as after a factory reset, S1 Dash warns you and
  restores a backup in one tap. Backups are the same file as OpenHaldex's own Export Config. The BLE pairing code and
  Wi-Fi passwords are never in them.

## Alerts

One list for the whole app. It only reads: nothing is sent to the car or OpenHaldex.

- **Critical, in red:** comes up across every screen with a quiet chime, and over CarPlay too (with *Display over other
  apps*). Haldex limp mode, fault or warning lamp; Haldex too hot; OpenHaldex likely to fall asleep, or not answering
  while driving; coolant or oil hot; clutch slipping; a flat battery.
- **Warnings, in amber:** knock, overboost, a new fault code, a fault stored in the Haldex.
- **Dismiss** hides an alert until it ends and comes back, or gets worse. **Next** steps through several. The knob
  works too.
- **Settings › Alerts** has the history (time, the readings then, still on / ended / dismissed, Show again), the chime
  and CarPlay switches, and an optional Expert-mode reminder.

## Chrono

- **Laps:** set the start/finish line where you are. Laps come from GPS with a live delta to your best, or by hand with
  no GPS.
- **Timers:** 0-100 km/h, 0-60 mph, 100-200, 1/8 and 1/4 mile with trap speed, and 100-0 braking distance.
- **G-force** circle beside them. GPS and g-force come from the head unit, or from a phone running S1 Dash as a sensor
  over the car's Wi-Fi.
- **Dragy:** the Timers tab opens the Dragy app when it's on this unit. Settings › Chrono & logger › Dragy › **Check**
  listens to a Dragy for 20 seconds (close its app first, it takes the only connection) and saves what it sends in
  `logs/dragy-raw.log`. That's the first step to using its 10 Hz GPS in Chrono. It never writes to the Dragy.

## Logging

- **Data logger:** CSV at 10 Hz on the head unit's storage. Every recording is also saved as a SimosTools-format CSV
  (`logs/simostools/simos_….csv`, and in `Documents/S1Dash/logs`), which YakTuner, ECUxPlot and other SimosTools log
  readers open as they are.
- **High-speed logging (HSL):** records 49 channels in one request (service 3E) through the SimosTools dongle,
  including the wastegate, flow-factor and combustion-mode channels YakTuner needs and mode 22 doesn't have.
  - It needs an ECU with the HSL patch whose RAM addresses are known: 8X0906259 software 0003 only.
  - The channel list, names, units and scaling are the same as the SimosTools list for this ECU.
  - The address table is written once, with the car stopped, into HSL's own logging buffer. Nothing else is written.
  - On another ECU version, or if HSL doesn't answer, recordings use mode 22 as before.
  - Tried on one car so far, at about 10 rows a second. Settings › Chrono & logger › Record over HSL.
- **Replay a log** on every screen: see [Where the data comes from](data-sources.md#replay-a-log).

### Sending logs to your own server

S1 Dash's own logs, and SimosTools' from a folder you pick once, go to your own log server by themselves whenever
there's internet: after each log, every 15 minutes, and on **Sync now**. The app calls it an s1-logs server.
[PullLog](https://github.com/louij2/pulllog) is a public server you can run yourself, with the same pairing and upload
API for logs and fault scans.

- **Store and forward:** logs are always kept on the unit first, with a copy in `Documents/S1Dash/logs` that outlives
  an uninstall.
- It never uploads over a Wi-Fi without internet (the OpenHaldex hotspot), and goes through a VPN such as Tailscale
  when that's on.
- Pair once with the 6-digit code from the server's Devices page. Short or idle logs don't trigger the server's alerts.
- Settings › Logs & upload.

## Map slots and ECU files

- **Map slot:** with a switch patch and the HSL logging patch on the ECU, and the SimosTools dongle, S1 Dash shows the
  active map top right on every screen (MAP 1, and your name for it). While you pick a map with the cruise stalk it
  shows MAP 1 → 3, and it blinks five times when the new map is set. It reads two RAM bytes through HSL's logger, the
  same service SimosTools logs with; the address table goes in once per connection while the car is stopped. Off by
  default: Settings › Map slots, which also has your map names and the stalk steps.
- **ECU files:** five slots for CAL files. S1 Dash checks the car, hands the file and dongle to SimosTools for the
  flash, then runs a health check when you come back.
- **Open SimosTools** from the menu. The app lets go of the dongle and takes it back when you return.

## Fault codes

Like a VCDS auto-scan, through the SimosTools dongle and the car's gateway.

- **Scan** reads the fault codes in each module you tick, one at a time: engine, ABS/ESC, airbag, instruments, Haldex,
  steering, climate, parking aid, immobiliser and more.
- **Clear** erases them in one module or all ticked ones, only with the car stopped and after a confirm. It's the
  standard clear-codes request; nothing else is written.
- **Find…** (the first time) asks each module for its name, to learn where it answers.
- **While driving** only the critical modules (engine, ABS/ESC, airbag, Haldex, instruments) are counted, one a minute.
  A new fault there shows on the centre display; the rest stay quiet.
- Older modules that use VW's TP2.0 protocol (on the A1: body control, gateway, doors, sound, MMI) need VCDS.
- With a paired log server, every scan and clear is uploaded.
- The amber engine-light indicator can be turned off. Haldex codes can also be read through OpenHaldex.

## Battery

- **Battery monitor:** reads a Leagend BM6 on the battery posts over Bluetooth: live voltage, charge and temperature
  (tile, dial, centre line, logger), the last start's voltage dip, and the overnight resting voltage from the monitor's
  own history. S1 Dash keeps the BM6's only connection, so don't use its app.
- **Battery alerts:** above 15.0 V, below 11.8 V parked, or not charging while running (checked against the ECU and
  Haldex voltages).
- **History and tests:** a battery type setting (lead-acid, AGM, lithium), day, week and month history with each start
  marked, a verdict on every start (good, fair, weak), and a guided charging-system test (idle, loads on, revs).

## Tyres

Pressures and temperatures from a cheap USB TPMS receiver (four sensors, in-wheel or screw-on caps).
Settings › Tyres (TPMS).

- **Connecting it:** plug the receiver into the unit with S1 Dash and choose **USB receiver here**. Or plug it into the
  head unit, run S1 Dash there too with **Send to the dash** on, and choose **From the head unit** on the dash: the
  tyres come over the same Wi-Fi link a phone uses.
- **Where they show:**
  - The Tyres screen shows the car from above, with each tyre's pressure, temperature and how long ago it was heard.
  - The ring menu's Tyres item shows the four pressures laid out like the car's corners.
  - The Performance screen has each pressure beside its wheel (this can be switched off).
  - Engine data has a Tyres page.
- **Colours and units:** a low, high or hot tyre is amber, an alarm red. Tyres have their own unit, psi by default
  (Settings › Units › Tyres: psi, bar or kPa), so boost can stay in bar.
- **Alerts:** 10 % under your cold target, 20 % under (alarm), 30 % over, over 85 °C, losing more than 0.2 bar a
  minute, a sensor's low battery, and a sensor quiet for 10 minutes while driving.
- **Rotation:** wheels can be swapped after a tyre rotation.
- **Not confirmed yet:** the receiver's protocol. Every byte it sends is kept in `logs/tpms-raw.log`, and **Simulated**
  tries the screens without one. The receiver is only read; nothing is sent to it or the car.

## Trips, tracker and texts

- **Trips and parking:** records each drive from the dash's GPS or a phone sending to it: date, time, distance, top
  speed and the route, plus where the car was left, with Open in Maps. It stays on the device; you can send the parked
  spot to your own Home Assistant webhook if you want.

### Track the car

Off unless you switch it on (Settings › Logs & upload). It sends where the car is to your own paired s1-logs server
and nowhere else. The server needs the tracker's positions API, which PullLog doesn't have.

- **What it sends:** a position every 5 s while the engine runs, ignition on and off, and the parked spot. If the unit
  stays powered with the engine off, it sends a heartbeat every 5 minutes.
- **What it notices:**
  - "moved while off" at the next start, if the car is more than 150 m (or twice the GPS accuracy) from where it was left
  - "GPS lost" if the fix goes
  - "jamming suspected" if GPS and mobile data drop together
- **Offline:** positions are queued on the unit and sent in batches when there's internet, never over the OpenHaldex
  Wi-Fi.
- **The Trips & tracker screen** has:
  - a small map of the current or last trip, drawn on the unit with no map tiles
  - tracking on/off, what's waiting, when it last sent, recent events and the texts answered
  - the other trackers the server knows (a LoRaWAN tag, for example): how long ago each was heard, how far it is from
    the parked spot, and its battery

### Text the car

Off unless you switch it on (Settings › Text the car). Text the unit's SIM and it answers by SMS:

- `S1 <PIN> WHERE`: the position, the time of the fix and Google/Apple Maps links.
- `S1 <PIN> STATUS`: the same, plus engine state, speed and battery voltage.

Those two read-only commands are all it knows. Only numbers on your list get a reply, and the PIN is stored as a salted
hash. It answers at most once a minute and 10 times a day, and 5 wrong PINs lock it for an hour. Anything else is
ignored without a reply. It needs the SMS permission and a SIM that takes texts, and only works while the unit has
power. S1 Dash doesn't need to be the default SMS app.

## Song and route

Like the S1's own cluster, the display between the dials has more pages. Tap it to change page.

- **Navigation:** next turn, distance and ETA from Google Maps, Waze, OsmAnd and other navigation apps. It takes over
  about 1 km before a turn.
- **Now playing:** cover, title, progress and controls. It shows each new song for a few seconds.

It needs notification access once. Settings › Display › **What S1 Dash can see** lists the players and routes it can
read.

## Your car and the start-up

- **Your car:** choose your S1's paint and contrast roof arch. The picture is a real S1 photo, recoloured to the paint
  you choose. Or use the drawing, or a photo of your own car (a cut-out PNG on a transparent background looks best):
  tap its lights so they glow with the brake and blink with the hazards.
- **Live lights:** the car pictures light their brake lights, hazards and handbrake live from OpenHaldex.
- **Start-up:** S1 Dash starts with the S1 badge, then the headlight wakes up (red accents first, then white), and the
  car turns into the Car page while its options swing in round it. Left alone, it opens Performance and the dials sweep
  to the top and back like the cluster at ignition. Touch the Car page to stay there, or tap during the start-up to
  skip it.

Settings › Your car:

| Setting | Choices |
|---|---|
| Start-up | New, Classic (just the badge with a light sweep) or Off |
| Then open | Performance, the last screen you used, or the Car page |
| Start-up logo | The S1 badge, or a picture of your own, which stays on the device |
| Headlight… | With your own car photo: where the start-up begins |
| Needle sweep | On or off |

## Menus and controls

- **Car page styles:** Classic has the menu as tiles with live values, beside your S1 with the Haldex mode, battery and
  oil temperature. Ring has your S1 in the middle with the menu round it, like the MMI's Car page: tap an item to open
  it, or use the knob, arrow keys or sideways drags to move the red highlight and press to open. Settings › Your car ›
  Car page.
- **No scrolling:** nothing scrolls up and down. A list longer than the screen flows into pages you swipe sideways like
  a carousel, with dots next to the title. The wheel or rotary keys turn the page at its edge, and the wheel's next /
  previous turn pages before screens.
- **Settings that fit the screen:** Settings opens on eighteen tiles, each showing its state.
- **Soft keys on the driver's side:** Back and Performance sit bottom right for right-hand drive (default) or bottom
  left for left-hand drive. Settings › Controls & CarPlay.
- **CarPlay and back in one tap:** see [Setup](setup.md#switching-to-carplay-and-back).

## Connections

Wi-Fi, Bluetooth, the unit's hotspot and the car's Wi-Fi repeater on one screen with big buttons, one tap from the
Wi-Fi icon by the clock or from the menu, and by knob.

- **It asks first** when something would drop: Bluetooth off while a log records or a dongle is connected, the hotspot
  off, Wi-Fi on while the hotspot is up.
- **The helper app:** Android doesn't let an app built for current versions switch these, so a small helper,
  **S1 Dash Switches** (`switches/`, no screen, answers only apps signed with the same key), does it. Without it, a tap
  opens Android's own panel. The hotspot switch needs *Modify system settings* allowed once for the helper.
- **The repeater** part talks to a small control API on the repeater (status, car only, auto, restart, reboot). It needs
  its token once, which stays on the unit.

## Updates

- S1 Dash looks for a new release on GitHub every 6 hours when there's internet (never over the OpenHaldex Wi-Fi),
  downloads it in the background and shows "Update ready" at the top of the Car menu.
- Installing takes a tap and Android's confirm, never while moving. The first time, Android asks you to allow S1 Dash to
  install apps.
- The download must match the release's SHA-256 and be signed like the installed app, or it's deleted.
- Settings › Updates & demo turns it off or checks now. **All releases** lists every release with what it changed, to
  install a newer one or reinstall this one.
