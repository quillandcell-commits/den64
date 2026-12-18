Den64 store screenshots (Dec 15, 2026)

Content: only Quill and Cell's own demo games (tools\demorom3d: Hollow Hop, Night Hop, Dune Dash,
Frost Hop, and "Candy Isle", a .bps hack of Hollow Hop). No commercial games, no console branding.

How they were made
1. run.bat runs run.ps1, which reads steps.txt one line at a time against the PC's Android emulator
   (Medium_Phone_API_37.0) and logs to ..\screenshots\raw\log.txt.
   Commands: sh, wait, shot, dump, push, pull, tapt (tap by text), tapo (tap if present),
   tapn (tap the n-th match), seek (scroll until text shows), top (scroll to top), key,
   win, start, serial, boot, need.
2. The shoot was done in short rounds (steps.txt was rewritten for each). steps_full.txt has the
   whole sequence in order, for a re-shoot.
3. compose_d64.py (+ d64_helpers.py, Cartridge Den's helpers) turns the raw captures into the 8
   finals: python3 compose_d64.py <raw dir/> <out dir/>   (Pillow + the Inter font)

Den64 keeps its library in a Room database tied to the folder you pick, so instead of Cartridge
Den's make_shoot_lib.py the demo folder is added through the app's own "Add games" screen.
