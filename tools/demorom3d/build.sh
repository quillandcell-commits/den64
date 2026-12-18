#!/bin/sh
# Builds the Den64 demo ROMs. Needs a mips64-elf gcc (e.g. libdragon's toolchain in /opt/libdragon).
set -e
CC=${CC:-/opt/libdragon/bin/mips64-elf-gcc}
OBJCOPY=${OBJCOPY:-/opt/libdragon/bin/mips64-elf-objcopy}
CFLAGS="-march=vr4300 -mtune=vr4300 -mabi=32 -mfp32 -mhard-float -mno-abicalls -fno-pic -G0 -O2 -ffreestanding -fno-strict-aliasing -fno-math-errno -Wall -Wno-misleading-indentation"
mkdir -p build
for spec in "0 hollowhop" "1 nighthop" "2 dunedash" "3 candyhack" "4 frosthop"; do
  set -- $spec
  $CC $CFLAGS -DTHEME=$1 -nostdlib -T link.ld -o build/$2.elf crt0.S main.c -lgcc
  $OBJCOPY -O binary build/$2.elf build/$2.bin
done
python3 pack.py
