# Where the data comes from

[Back to the README](../README.md) · [Setup](setup.md)

| Data | Source | Notes |
|---|---|---|
| Haldex mode, lock, clutch / module temp, voltage, codes | [OpenHaldex-C6](https://github.com/louij2/OpenHaldex-C6) over its Wi-Fi (default `192.168.1.1`) | Turn on **Enable Live Diagnostics** in OpenHaldex for the temps and voltage. |
| Engine data (boost, oil, coolant, knock, …) and engine codes | The Simos18 ECU through a Bluetooth dongle | **SimosTools dongle** (BLE ISO-TP bridge, found by name `BLE_TO_ISOTP20` or by MAC), or an **ELM327** dongle by MAC, for example the steering wheel's while the wheel is switched off. |
| Tyre pressures and temperatures | A USB TPMS receiver (CH340 / CP210x / PL2303 / FTDI serial), on this unit or on the head unit and sent over Wi-Fi | Read with [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android). The decoder is a first guess from [cedricp/USB-TPMS](https://github.com/cedricp/USB-TPMS) and [SamSkjord/TPMS](https://github.com/SamSkjord/TPMS) until a real receiver's bytes (logs/tpms-raw.log) confirm it. |
| Clutch slip and load estimate | Worked out from engine data | An estimate, not a reading. Gear ratios are learned while cruising. |
| Demo mode | Built in | Made-up readings, or a [real log replayed](#replay-a-log), for trying it without the car. |

## Dongles

Only one app can use a dongle at a time. ELM327 adapters must be Bluetooth Classic,
not Bluetooth LE or Wi-Fi. If an adapter is slow, the app polls the core dials first and
says so in Settings, and it fetches the other values only where a screen needs them.
The ELM327 path asks for one value per
request, because clone ELMs mangle multi-frame replies; reading the full engine
code list needs the SimosTools dongle.

The ECU identifiers and scaling come from SimosTools' mode-22 list
(Switchleg1/SimosTools, `PID/PIDList22-USA.csv`), converted to metric.

## Replay a log

**Replay a log** (Settings › Updates & demo › Demo › Replay a log) plays a real log at its own timing on every
screen, alert and Android Auto tile: one from the paired s1-logs server, an S1 Dash or SimosTools CSV picked on the
unit, or the built-in made-up sample. A red REPLAY badge shows in every header; tap it for play / pause, ½× to 4×,
seek, loop and close. It stops by itself as soon as real data comes in from the ECU or OpenHaldex or the car moves
(over 3 km/h), and the logger, trips, tracker, texts and flash checks only ever see real readings. In the browser
demo: `index.html?replay=sample` (add `&still&rpos=14` for a fixed frame), `?replay=<CSV address>`, or Open a file….
