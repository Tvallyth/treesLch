#!/usr/bin/env python3
"""Verify a bundled native library: AArch64, 16 KB ELF LOAD alignment,
system-only DT_NEEDED, expected SONAME. Usage: verify-elf.py <file.so> [soname]
Exits non-zero on any failure. No third-party dependencies."""
import hashlib
import struct
import sys

ALLOWED_NEEDED = {
    "libandroid.so", "liblog.so", "libm.so", "libdl.so", "libc.so",
    "libEGL.so", "libGLESv2.so", "libGLESv3.so", "libvulkan.so",
    "libz.so", "libstdc++.so",
}
PT_LOAD, PT_DYNAMIC = 1, 2
DT_NEEDED, DT_SONAME, DT_STRTAB, DT_STRSZ = 1, 14, 5, 10
EM_AARCH64 = 183


def main() -> int:
    path = sys.argv[1]
    expected_soname = sys.argv[2] if len(sys.argv) > 2 else None
    data = open(path, "rb").read()
    print(f"file={path} size={len(data)} sha256={hashlib.sha256(data).hexdigest()}")
    if data[:4] != b"\x7fELF" or data[4] != 2 or data[5] != 1:
        print("FAIL: not a 64-bit little-endian ELF"); return 1
    e_machine = struct.unpack_from("<H", data, 18)[0]
    if e_machine != EM_AARCH64:
        print(f"FAIL: e_machine={e_machine}, expected AArch64 ({EM_AARCH64})"); return 1
    e_phoff = struct.unpack_from("<Q", data, 32)[0]
    e_phentsize, e_phnum = struct.unpack_from("<HH", data, 54)
    loads, dynamic = [], None
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        p_type, _flags = struct.unpack_from("<II", data, off)
        p_offset, p_vaddr, _paddr, p_filesz, _memsz, p_align = struct.unpack_from("<QQQQQQ", data, off + 8)
        if p_type == PT_LOAD:
            loads.append((p_offset, p_vaddr, p_filesz, p_align))
        elif p_type == PT_DYNAMIC:
            dynamic = (p_offset, p_filesz)
    if not loads:
        print("FAIL: no PT_LOAD segments"); return 1
    for p_offset, p_vaddr, _sz, p_align in loads:
        print(f"LOAD offset=0x{p_offset:x} vaddr=0x{p_vaddr:x} align=0x{p_align:x}")
        if p_align < 0x4000:
            print("FAIL: LOAD alignment below 16 KB (0x4000)"); return 1
        if (p_vaddr - p_offset) % 0x4000 != 0:
            print("FAIL: LOAD vaddr/offset not congruent modulo 16 KB"); return 1
    if dynamic is None:
        print("FAIL: no PT_DYNAMIC"); return 1
    dyn_off, dyn_sz = dynamic
    needed_offs, soname_off, strtab_vaddr, strsz = [], None, None, 0
    for off in range(dyn_off, dyn_off + dyn_sz, 16):
        tag, val = struct.unpack_from("<qQ", data, off)
        if tag == 0:
            break
        if tag == DT_NEEDED:
            needed_offs.append(val)
        elif tag == DT_SONAME:
            soname_off = val
        elif tag == DT_STRTAB:
            strtab_vaddr = val
        elif tag == DT_STRSZ:
            strsz = val
    # Map strtab vaddr -> file offset through LOAD segments.
    strtab_off = None
    for p_offset, p_vaddr, p_filesz, _a in loads:
        if p_vaddr <= strtab_vaddr < p_vaddr + p_filesz:
            strtab_off = p_offset + (strtab_vaddr - p_vaddr)
            break
    if strtab_off is None:
        print("FAIL: DT_STRTAB not in any LOAD segment"); return 1

    def dynstr(rel: int) -> str:
        end = data.index(b"\0", strtab_off + rel)
        return data[strtab_off + rel:end].decode()

    needed = [dynstr(o) for o in needed_offs]
    soname = dynstr(soname_off) if soname_off is not None else None
    print(f"soname={soname} needed={needed}")
    bad = [n for n in needed if n not in ALLOWED_NEEDED]
    if bad:
        print(f"FAIL: non-system DT_NEEDED: {bad}"); return 1
    if expected_soname and soname != expected_soname:
        print(f"FAIL: soname {soname} != {expected_soname}"); return 1
    print("OK: AArch64, 16 KB aligned, system-only dependencies")
    return 0


if __name__ == "__main__":
    sys.exit(main())
