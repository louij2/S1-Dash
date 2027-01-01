<p align="center"><img src="docs/logo.svg" width="224" alt="S1 Dash logo"></p>

<h1 align="center">S1 Dash</h1>

<p align="center">
An in-car dashboard for the Audi S1 / A1 (8X) that runs on an Android head unit,<br>
styled like the car's own instrument cluster and MMI.
</p>

<p align="center">
<a href="https://github.com/louij2/S1-Dash/releases/latest"><b>Download</b></a> ·
<a href="#install">Install</a> ·
<a href="docs/features.md">All features</a> ·
<a href="docs/screens.md">Screenshots</a> ·
<a href="#documentation">Documentation</a>
</p>

![Performance screen: boost and oil dials with the centre display, and engine data beside them](docs/screens/perf-1920x720.png)

| Car menu | All-wheel drive | Chrono |
|---|---|---|
| ![Car menu as a ring round the car](docs/screens/menu-ring.png) | ![Haldex modes and live Haldex data](docs/screens/awd.png) | ![Lap timer and g-force](docs/screens/chrono.png) |

## What it does

- **Dials and engine data:** boost, oil, coolant, knock, fuelling and more, live from the ECU.
- **All-wheel drive:** see and switch OpenHaldex modes, with lock, temperatures and health.
- **Alerts:** overheating, Haldex faults, knock, a slipping clutch or a flat battery, on any screen and over CarPlay.
- **Chrono:** lap timer, 0-60 and quarter-mile timers, g-force.
- **Data logger:** logs that SimosTools log readers such as YakTuner and ECUxPlot can open, and replay on the dials.
- **Fault codes:** scan and clear the car's modules, one by one or together.
- **Battery, tyres and trips:** a Bluetooth battery monitor, a USB tyre-pressure receiver, drives and where you parked.
- **Made for the car:** song and route between the dials, a CarPlay button, knob control, three themes, left- or right-hand drive.

[Every feature in detail](docs/features.md) · [More screenshots](docs/screens.md)

## See it in the car

![S1 Dash in the car: picking a map on the stalk, high-speed logging, the dials, all-wheel drive, Chrono, the logger and the three themes](docs/video/s1-dash.webp)

*38 seconds, no sound ([full-size video](https://github.com/louij2/S1-Dash/raw/main/docs/video/s1-dash.mp4), a 7 MB download).
The dash screens were added in the edit, with demo data.*

## What you need

| For | You need |
|---|---|
| The app | An Android 9 or newer head unit, CarPlay / Android box, tablet or phone |
| Engine data | A Simos18 ECU and a Bluetooth OBD dongle (SimosTools dongle or ELM327) |
| Haldex data and modes | An [OpenHaldex-C6](https://github.com/louij2/OpenHaldex-C6) controller |
| Map slots, high-speed logging | A patched ECU and the SimosTools dongle |
| Just a look | Nothing: turn on **Demo mode** |

## Install

1. Download `S1-Dash-<version>.apk` from the [latest release](https://github.com/louij2/S1-Dash/releases/latest),
   on the head unit itself or onto a **FAT32** USB stick.
2. Open it and allow "install unknown apps" when asked.
3. Open **S1 Dash**, then set up **OpenHaldex** and **Engine ECU** in **Menu › Settings**, or turn on **Demo mode**.

Updates install over the old version and keep your settings. The [setup guide](docs/setup.md) has each step in
full, plus CarPlay switching and Android Auto.

## Documentation

| Page | What's in it |
|---|---|
| [Features](docs/features.md) | Every feature in detail, and where its settings are |
| [Screenshots](docs/screens.md) | All the screens, settings pages and screen shapes |
| [Setup](docs/setup.md) | Head units, installing, CarPlay and back, Android Auto |
| [Where the data comes from](docs/data-sources.md) | Dongles, OpenHaldex, tyre receiver, replaying a log |
| [Building it](docs/building.md) | Build the app, run it in a browser, how releases are made |
| [Design notes](docs/DESIGN.md) | How it's put together, and the original mockup |

## Related projects

- [Audi A1 / S1 how-to guides](https://github.com/louij2/audi-a1-s1-howto): servicing, fuses, Haldex, VCDS coding,
  SimosTools setup and more, including [how OpenHaldex and S1 Dash fit together](https://github.com/louij2/audi-a1-s1-howto/blob/main/guides/openhaldex-and-s1-dash.md).
- [OpenHaldex-C6](https://github.com/louij2/OpenHaldex-C6): our fork of the
  [Forbes Automotive](https://github.com/Forbes-Automotive/OpenHaldex-C6) Haldex controller firmware.
- [PullLog](https://github.com/louij2/pulllog): a self-hosted server that checks tuning logs and charts them in Grafana.
- [car-labels](https://github.com/louij2/car-labels): reprint worn car part stickers.

## Disclaimer

A hobby project, not affiliated with or endorsed by Audi AG or the Volkswagen
Group. Audi, S1, A1 and quattro are their trademarks, used here only to say
which cars this is for. Use at your own risk and keep your eyes on the road:
set it up while parked.

The app only reads data, apart from changing the OpenHaldex mode or restoring its settings, clearing fault codes, and
setting up ECU logging (a table in the logger's own memory). It never flashes the ECU itself: SimosTools does that,
and a failed flash can stop the car starting, so use a battery charger and a file you trust.

## Credits and licence

MIT, see [LICENSE](LICENSE). ECU identifiers, scaling and the dongle protocol come from
[SimosTools](https://github.com/Switchleg1/SimosTools), and Haldex data from
[OpenHaldex-C6](https://github.com/louij2/OpenHaldex-C6). Fonts: Barlow and Barlow Semi Condensed
([SIL Open Font License](app/src/main/assets/ui/fonts/OFL.txt)), standing in for Audi's own.
