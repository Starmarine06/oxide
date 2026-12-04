# Plan: device picker and live remote control

Builds on "Continue here". Not started.

## The biggest problem first

A remote has to feel instant, and the free `ntfy.sh` relay allows 250 messages
a day for a whole home network, shared with the Jam. Twenty minutes of skipping,
seeking and volume changes can use that up. Building the picker on the free
relay alone would give a remote that stops working in the evening.

## Recommended route: direct on the same Wi-Fi first

Remote control happens almost always at home, with both devices on one network.

1. Each device listens on a local port while paired.
2. They find each other by sending their local address inside the sealed relay
   message they already exchange.
3. Commands and state then go straight between them, sealed with the same
   pairing key. Instant, no limits, nothing leaves the house.
4. Away from home, or if the network blocks devices from each other (guest and
   college Wi-Fi often do), fall back to "Continue here" only.

Other routes, and why not first:

- **Own relay server:** works anywhere, but you host and pay for it.
- **iroh:** works anywhere with no server of yours, and hides addresses less
  than the relay does. Worth a spike if people ask for remote control away from
  home. Needs a real test on Android battery.

## What the user sees

- A devices button in the player on both apps.
- A list: "This phone", "PC (playing)", each with a tick on the one in charge.
- Tapping another device moves the music there.
- While controlling the other one: play, pause, next, previous, seek, volume
  and the queue, with "Playing on PC" under the song.

## Steps

1. Protocol in `crates/oxide-jam`: commands (play, pause, next, previous, seek,
   volume, play this song), a live state message, and a counter so an old
   command can't be replayed. Unit tests.
2. Local connection on desktop and in the Android library: listen, connect,
   reconnect after sleep. Test two copies on one PC.
3. Desktop: devices button and remote mode in the page.
4. Android: devices button, remote mode in the player, and media keys and the
   notification acting on the PC while it is in charge.
5. Real tests: phone and PC on home Wi-Fi, PC asleep, phone locked for an hour,
   switching Wi-Fi to mobile data.

## Risks to check early

- Windows Firewall asks the first time the app listens. People who click Cancel
  get no remote, so the app has to say so.
- Android may stop a paused app, so the PC cannot wake the phone. The picker
  should show "Open Oxide on your phone" instead of failing quietly.
- More than two devices: the pairing today is for two. The picker needs either
  several pairings or one shared group key. Decide before step 1.

## Question to answer before building

Is home Wi-Fi only acceptable for the remote? If it has to work anywhere, the
choice is between running a relay and trying iroh.
