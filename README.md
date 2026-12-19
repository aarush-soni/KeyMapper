# KeyMapper

Play touch games with a keyboard and mouse. Maps keys to taps, a virtual joystick, mouse look and mouse clicks.

## Features
- Tap buttons (hold or toggle), WASD-style joystick, mouse look, left/right click
- Visual editor over the game: drag, copy, undo, key-conflict warning
- Per-game key maps, auto-loaded; backup/restore to a file
- Floating K button: draggable, snaps to edges, adjustable size/opacity

## Hotkeys
F11 editor - F12 on/off - ` mouse look

## Keeping the same signing key (so updates install over the old app)
Add these GitHub repo secrets (Settings > Secrets and variables > Actions):
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Never commit the keystore file. Keep `applicationId` unchanged and raise `versionCode` each release.
