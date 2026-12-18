Den64 demo games: Hollow Hop, Night Hop, Dune Dash, Frost Hop (+ "Candy Isle.bps", a ROM-hack-style patch for Hollow Hop)
Small original 3D scenes made for Den64's store screenshots and as free demos.
Copyright (c) 2026 Quill and Cell LLC. Original code (main.c); every model and colour is made in code.

How it runs: bare metal, no SDK and no RSP microcode. The CPU transforms, lights and clips the
scene and sends shaded, z-buffered triangles straight to the RDP. So it works in Den64's normal
setup (GLideN64 + HLE RSP), and HD upscaling / widescreen / filters apply to it.
Credits: triangle setup maths adapted from libdragon's rdpq_tri.c (public domain, the Unlicense,
https://github.com/DragonMinded/libdragon). Boot code: krom's IPL3 (public domain, see
..\testrom\krom-LICENSE-Unlicense.txt). No Nintendo code or data.

Build (Linux, any mips64-elf gcc, e.g. libdragon's toolchain in /opt/libdragon):
  ./build.sh          -> Hollow Hop.z64, Night Hop.z64, Dune Dash.z64, Frost Hop.z64, candyhack.z64
  python3 ../demorom/make_bps.py "Hollow Hop.z64" candyhack.z64 "Candy Isle.bps"
Controls: stick / D-pad walk, A hop, C-left / C-right turn the camera, Start resets the coins.
No input for ~3 seconds: Pip walks the coin path by itself (attract mode).
Speed: about 5 frames a second (all 3D maths on the main CPU). Fine for screenshots; for a
bundled "try it" demo it would need lighter scenes.
Covers (Hollow Hop.png etc.): made from the games' own frames, title in Archivo Black (SIL Open Font License).

Cheat codes for Hollow Hop (they work in Den64's Cheats panel):
  Always 9 coins        8100E53E 0009
  Float like a cloud    8100D9C4 4000
