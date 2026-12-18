#!/usr/bin/env python3
"""Generate n64core/src/main/cpp/core_sources.cmake from upstream's Makefile.common, so the
CMake build compiles exactly the files upstream's Android build does.
Only needed when updating the pinned core.  Linux/macOS/WSL (needs GNU make):
    python3 tools/gen_sources.py <extracted core dir> n64core/src/main/cpp/core_sources.cmake
"""
import os, subprocess, sys
core = sys.argv[1]; out = sys.argv[2]
def dump(**kv):
    args = ["make","-s","-f",os.path.join(os.path.dirname(os.path.abspath(__file__)), "dump.mk"),f"CORE={core}","ROOT_DIR=@M64P@"]+[f"{k}={v}" for k,v in kv.items()]
    res = {}
    for line in subprocess.check_output(args, cwd=core, text=True).splitlines():
        k,_,v = line.partition("=")
        res[k] = v.split()
    return res
base = dump(WITH_DYNAREC="", LLE="0")
a64  = dump(WITH_DYNAREC="aarch64", LLE="0")
lle  = dump(WITH_DYNAREC="", LLE="1")
neon = dump(WITH_DYNAREC="", LLE="0", HAVE_NEON="1")
def diff(a,b,k): return [x for x in a[k] if x not in b[k]]
def lst(name, items):
    items = [i.replace("@M64P@","${M64P}") for i in items]
    return f"set({name}\n    " + "\n    ".join(items) + "\n)\n"
# NEON swaps 3DMath.cpp for Neon variants; we keep the portable C++ path everywhere
# (aarch64 compilers auto-vectorise it) so no NEON list is emitted.
with open(out,"w") as f:
    f.write("# GENERATED from upstream Makefile.common by tools/gen_sources.py - do not edit.\n")
    f.write(lst("M64P_SOURCES_C", base["SRC_C"]))
    f.write(lst("M64P_SOURCES_CXX", base["SRC_CXX"]))
    f.write(lst("M64P_AARCH64_DYNAREC_C", diff(a64,base,"SRC_C")))
    f.write(lst("M64P_AARCH64_DYNAREC_ASM", a64["SRC_ASM"]))
    f.write(lst("M64P_LLE_C", diff(lle,base,"SRC_C")))
    f.write(lst("M64P_LLE_CXX", diff(lle,base,"SRC_CXX")))
    inc = [i[2:] for i in base["INC"]+base["CORE"] if i.startswith("-I")]
    f.write(lst("M64P_INCLUDE_DIRS", inc))
print("C", len(base["SRC_C"]), "CXX", len(base["SRC_CXX"]), "A64C", diff(a64,base,"SRC_C"), "LLE", len(diff(lle,base,"SRC_C")), len(diff(lle,base,"SRC_CXX")))
