#!/bin/sh
# Render the README screenshots from the real UI and its browser demo data.
# Usage: docs/screens/render.sh [path-to-headless-chrome]
# The demo data is made up. replay-log.csv is 45 s of a real SimosTools log (a third-gear pull),
# engine readings only: no GPS or speed columns, the clock starts at 0.
set -e
here=$(cd "$(dirname "$0")" && pwd)
ui="file://$here/../../app/src/main/assets/ui/index.html"
chrome=${1:-$(ls -d "$HOME"/.cache/ms-playwright/chromium_headless_shell-*/chrome-linux/headless_shell 2>/dev/null | tail -1)}
[ -x "$chrome" ] || { echo "headless Chrome not found" >&2; exit 1; }
shot() { # shot <out.png> <width,height> <query>
  rm -f "$here/$1"
  "$chrome" --no-sandbox --hide-scrollbars --disable-gpu --allow-file-access-from-files \
    --window-size="$2" --virtual-time-budget=6000 \
    --screenshot="$here/$1" "$ui?still&$3" >/dev/null 2>&1
  [ -s "$here/$1" ] || { echo "$1 didn't render" >&2; exit 1; }
  echo "$1"
}
log="replay=../../../../../docs/screens/replay-log.csv&rpos=19&rphide"   # the real log at the top of the pull, bar folded away
sms="smsEnabled=1&smsNumbers=07700900123"                          # a made-up number
slots="mapSlotNames=Daily%7CTrack%7CRain%7CValet"

# Main screens
shot perf-800x480.png   800,480   "screen=perf&$log"
shot perf-1920x720.png  1920,720  "screen=perf&$log"
shot perf-portrait.png  1080,1920 "screen=perf&theme=quattro"
shot perf-tablet.png    1280,800  "screen=perf"
shot perf-clutch.png    800,480   "screen=perf&slip"
shot perf-lhd.png       800,480   "screen=perf&lhd"
shot replay.png         800,480   "screen=perf&replay=../../../../../docs/screens/replay-log.csv&rpos=19"
shot menu-ring.png      800,480   "screen=menu&ring&ringSel=tyres"
shot menu-tiles.png     800,480   "screen=menu"
shot menu-tiles-wide.png 1012,480 "screen=menu&fromring"   # a phone in landscape (2.1:1), after switching from the ring
# Classic after the ring keeps the car in its own area on the right, even with a stale ring placement on it
# (12-12: the car sat on the tiles). Checked at 800x480, a phone in landscape and a tall phone.
for size in 800,480 1012,480 1100,480; do
  x=$("$chrome" --no-sandbox --disable-gpu --allow-file-access-from-files --window-size=$size --virtual-time-budget=6000 \
    --dump-dom "$ui?still&screen=menu&fromring" 2>/dev/null | sed -n 's/.*data-carx="\([0-9.]*\)".*/\1/p' | head -1)
  awk -v x="${x:-0}" 'BEGIN { exit !(x >= 0.5) }' || { echo "Classic menu at $size: the car isn't on the right (x=$x)" >&2; exit 1; }
done
shot engine.png         1024,600  "screen=engine&$log"
shot awd.png            800,480   "screen=awd"
shot chrono.png         800,480   "screen=sport"
shot battery.png        800,480   "screen=battery"
shot tyres.png          800,480   "screen=tyres"
shot tyres-leak.png     800,480   "screen=tyres&tyreleak"
shot trips.png          800,480   "screen=trips&trackCar=1"
shot logger.png         800,480   "screen=logger&autoLog=pedal"
shot logger-auto.png    800,480   "screen=logger&autoLog=pedal&autorec"   # blue dot: auto-record caught a WOT pull
shot perf-autorec.png   800,480   "screen=perf&autorec"                    # the blue WOT chip in the top bar
shot logger-slot.png    800,480   "screen=logger&autoLog=both&autoLogSlot=2"   # auto-record on WOT and while MAP 2 runs
shot perf-chips.png     800,480   "screen=perf&autorec&ecudown&ohdown&upwait"  # every top bar chip at once
shot faults.png         800,480   "screen=faults"
shot connections.png    800,480   "screen=connect"                        # in the car: hotspot on, Wi-Fi off
shot connections-home.png 800,480 "screen=connect&lk=home"               # docked at home, without the Switches helper

# Settings: the page list, then the pages
shot settings.png        800,480  "screen=settings&$slots"
shot set-dials.png       800,480  "screen=settings&cat=dials"
shot set-slots.png       800,480  "screen=settings&cat=slots&$slots"
shot set-battery.png     800,480  "screen=settings&cat=battery"
shot set-tyres.png       800,480  "screen=settings&cat=tyres"
shot set-units.png       800,480  "screen=settings&cat=units"
shot set-logs.png        800,480  "screen=settings&cat=logs"
shot set-sms.png         800,480  "screen=settings&cat=sms&$sms"
shot set-controls.png    800,480  "screen=settings&cat=controls"
shot set-system.png      800,480  "screen=settings&cat=system"

# ECU files and the flash hand-off
shot ecu-files.png      800,480   "screen=tune"
shot flash-checks.png   800,480   "screen=tune&flash=check"
shot flash-handoff.png  800,480   "screen=tune&flash=handoff"
shot flash-health.png   800,480   "screen=tune&flash=verify"
