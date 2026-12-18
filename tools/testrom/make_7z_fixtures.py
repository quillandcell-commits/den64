#!/usr/bin/env python3
"""
Builds the .7z fixtures for the device tests from our own test ROM (pip install py7zr):
  app/src/androidTest/assets/n64-av-test.7z      single game, LZMA2 (7-Zip's default)
  app/src/androidTest/assets/n64-av-collection.7z  solid: readme + two games (z64 + v64 byte order)
"""
import os, py7zr, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
rom = open(os.path.join(ROOT, "homebrew-test-roms/n64-av-test.z64"), "rb").read()
v64 = bytearray(rom)
v64[0::2], v64[1::2] = rom[1::2], rom[0::2]
out = os.path.join(ROOT, "app/src/androidTest/assets")
with tempfile.TemporaryDirectory() as t:
    for name, data in (("n64-av-test.z64", rom), ("Test (Europe).v64", bytes(v64)), ("readme.txt", b"hello")):
        open(os.path.join(t, name), "wb").write(data)
    cwd = os.getcwd(); os.chdir(t)
    with py7zr.SevenZipFile(os.path.join(out, "n64-av-test.7z"), "w") as z:
        z.write("n64-av-test.z64")
    with py7zr.SevenZipFile(os.path.join(out, "n64-av-collection.7z"), "w") as z:
        for n in ("readme.txt", "n64-av-test.z64", "Test (Europe).v64"):
            z.write(n)
    os.chdir(cwd)
print("ok")
