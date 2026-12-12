#!/bin/bash
# Installs the simulator build, checks that it stays up and takes a picture of each screen.
set -euo pipefail
app=build/Build/Products/Release-iphonesimulator/Oxide.app
id=dev.oxide.spike
device=$(xcrun simctl list devices available | grep -E 'iPhone 1[67]' | head -1 | grep -oE '[0-9A-F-]{36}')
xcrun simctl boot "$device"
xcrun simctl bootstatus "$device" -b
xcrun simctl install "$device" "$app"
data=$(xcrun simctl get_app_container "$device" "$id" data)
mkdir -p "$data/Documents" shots
python3 - "$data/Documents/library.json" <<'PY'
import json, sys
songs = [
    {"id": i, "title": t, "artist": a, "artwork": f"https://i.ytimg.com/vi/{i}/maxresdefault.jpg", "duration": d}
    for i, t, a, d in [
        ("dQw4w9WgXcQ", "Never Gonna Give You Up", "Rick Astley", 213),
        ("9bZkp7q19f0", "Gangnam Style", "PSY", 252),
        ("kJQP7kiw5Fk", "Despacito", "Luis Fonsi", 282),
        ("fJ9rUzIMcZQ", "Bohemian Rhapsody", "Queen", 355),
    ]
]
json.dump({"liked": songs[:2], "history": songs, "queue": songs, "index": 0}, open(sys.argv[1], "w"))
PY
shot() {
    name=$1
    shift
    xcrun simctl terminate "$device" "$id" 2>/dev/null || true
    xcrun simctl launch "$device" "$id" -theme 2 "$@" >/dev/null
    sleep 12
    xcrun simctl io "$device" screenshot "shots/$name.png" >/dev/null
    # A simulator app is an ordinary process on the Mac.
    if ! pgrep -f 'Oxide.app/Oxide' >/dev/null; then
        echo "Oxide stopped on the $name screen"
        cp ~/Library/Logs/DiagnosticReports/Oxide* shots/ 2>/dev/null || true
        xcrun simctl spawn "$device" log show --last 2m --predicate 'process == "Oxide"' > shots/log.txt 2>&1 || true
        grep -iE 'exception|fatal|terminat|crash' shots/log.txt | tail -40 || true
        head -c 6000 shots/Oxide*.ips 2>/dev/null || true
        exit 1
    fi
}
shot home -screen home
shot library -screen library
shot search -screen search
shot genres -screen genres
shot jam -screen jam
shot settings -screen settings
shot appearance -screen appearance
shot player -screen player
shot play -screen play
shot lyrics -screen lyrics
shot queue -screen queue
shot home-liquid -screen home -look glossy -shine liquid
shot home-lacquer -screen home -look glossy -shine lacquer
shot player-lacquer -screen player -look glossy -shine lacquer
shot home-matte -screen home -look matte
shot home-colours -screen home -background 1 -gradientTop 2078384 -gradientBottom 725542
shot home-light -screen home -background 1 -gradientTop 16771289 -gradientBottom 16756912
shot home-cover -screen home -background 2
shot home-list -screen home -homeSections shortcuts,playlists,list,liked -background 1
shot home-cards -screen home -homeSections cards,recent -background 1
shot edit-home -screen edithome
shot library-colours -screen library -background 1
shot player-disc -screen player -disc 1
shot appearance-colours -screen appearance -background 1
