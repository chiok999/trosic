#!/usr/bin/env python3
"""Check that an APK's 64-bit native libraries support 16 KB memory pages.

Android 15 introduced 16 KB page devices, and Play requires every app targeting Android 15+
to work on them. Two separate things have to be true, and they fail independently:

1. **ELF alignment.** Each `PT_LOAD` segment of each `.so` must be aligned to 16 KB
   (`p_align >= 0x4000`). This comes from the linker/NDK, not from packaging.
2. **Zip alignment.** Native libraries must be stored *uncompressed* and their data must
   start at a 16 KB boundary, so the loader can `mmap` them straight out of the APK.

Only 64-bit ABIs are checked: 32-bit devices run 4 KB pages, so `armeabi-v7a` and `x86` are
informational only.

Usage:  tools/check_16kb.py [--elf-only] path/to/app.apk [more.apk ...]

`--elf-only` skips the zip checks. Debug APKs compress their native libraries on purpose
(they are extracted at install), so packaging checks only make sense on a release APK.

Exit:   0 all good, 1 something needs fixing, 2 the file could not be read.
"""

from __future__ import annotations

import struct
import sys
import zipfile

PAGE = 16384
BITS_64 = {"arm64-v8a", "x86_64"}

# ELF program header fields we need, per class: (p_align offset, word format)
PH_ALIGN = {
    2: (48, "Q"),  # ELF64: p_type p_flags p_offset p_vaddr p_paddr p_filesz p_memsz p_align
    1: (28, "I"),  # ELF32: p_type p_offset p_vaddr p_paddr p_filesz p_memsz p_flags p_align
}


def elf_min_load_align(blob: bytes) -> int | None:
    """Smallest `p_align` among the PT_LOAD segments, or None if this is not an ELF file."""
    if len(blob) < 64 or blob[:4] != b"\x7fELF":
        return None
    ei_class, ei_data = blob[4], blob[5]
    if ei_class not in PH_ALIGN:
        return None
    end = "<" if ei_data == 1 else ">"
    if ei_class == 2:
        (phoff,) = struct.unpack_from(end + "Q", blob, 0x20)
        phentsize, phnum = struct.unpack_from(end + "HH", blob, 0x36)
    else:
        (phoff,) = struct.unpack_from(end + "I", blob, 0x1C)
        phentsize, phnum = struct.unpack_from(end + "HH", blob, 0x2A)
    if phoff == 0 or phentsize == 0:
        return None

    align_off, word = PH_ALIGN[ei_class]
    aligns: list[int] = []
    for i in range(phnum):
        off = phoff + i * phentsize
        if off + align_off + struct.calcsize(word) > len(blob):
            break
        (p_type,) = struct.unpack_from(end + "I", blob, off)
        if p_type != 1:  # PT_LOAD
            continue
        (p_align,) = struct.unpack_from(end + word, blob, off + align_off)
        aligns.append(p_align)
    return min(aligns) if aligns else None


def data_offset(zf: zipfile.ZipFile, info: zipfile.ZipInfo) -> int:
    """Where the entry's bytes actually start: after the local header, name and extra."""
    zf.fp.seek(info.header_offset)
    header = zf.fp.read(30)
    if len(header) != 30:
        return -1
    name_len, extra_len = struct.unpack_from("<HH", header, 26)
    return info.header_offset + 30 + name_len + extra_len


def abi_of(name: str) -> str | None:
    parts = name.split("/")
    if len(parts) >= 3 and parts[0] == "lib" and name.endswith(".so"):
        return parts[1]
    return None


def check(apk: str, elf_only: bool = False) -> list[str]:
    """Returns the list of problems; empty means this APK is 16 KB clean."""
    problems: list[str] = []
    rows: list[str] = []

    with zipfile.ZipFile(apk) as zf:
        libs = sorted(
            (i for i in zf.infolist() if abi_of(i.filename) is not None),
            key=lambda i: i.filename,
        )
        if not libs:
            print(f"{apk}: no native libraries (nothing to check)")
            return problems

        for info in libs:
            abi = abi_of(info.filename) or "?"
            bit64 = abi in BITS_64
            stored = info.compress_type == zipfile.ZIP_STORED
            offset = data_offset(zf, info) if (stored and not elf_only) else -1
            zip_ok = (not bit64) or elf_only or (stored and offset % PAGE == 0)
            blob = zf.read(info.filename)
            align = elf_min_load_align(blob)
            elf_ok = (not bit64) or (align is not None and align >= PAGE)

            rows.append(
                "  {:<34} {:<10} {:>7} B  elf_align={:<7} zip_off={:<9} {}{}".format(
                    info.filename,
                    abi,
                    info.file_size,
                    "-" if align is None else align,
                    "skip" if (offset < 0 and elf_only) else ("-" if offset < 0 else offset % PAGE),
                    "OK" if (zip_ok and elf_ok) else "FAIL",
                    "" if bit64 else " (32-bit, informational)",
                )
            )

            if not bit64:
                continue
            if align is None:
                problems.append(f"{info.filename}: not an ELF file")
            elif align < PAGE:
                problems.append(
                    f"{info.filename}: PT_LOAD aligned to {align} B, needs >= {PAGE} B "
                    "(set ndkVersion to r27+ and AGP 8.5.1+)"
                )
            if elf_only:
                continue
            if not stored:
                problems.append(
                    f"{info.filename}: compressed in the APK; native libraries must be "
                    "stored uncompressed (android:extractNativeLibs=\"false\", "
                    "packagingOptions.jniLibs.useLegacyPackaging = false)"
                )
            elif offset % PAGE != 0:
                problems.append(
                    f"{info.filename}: data starts {offset % PAGE} B past a 16 KB boundary; "
                    "zipalign -P 16 should have fixed it (AGP 8.5.1+ aligns uncompressed libs)"
                )

    print(f"{apk}:")
    print("\n".join(rows))
    if problems:
        print(f"  {len(problems)} problem(s):")
        for p in problems:
            print(f"    - {p}")
    else:
        print("  16 KB page compatible (64-bit ABIs)" + (" — ELF only" if elf_only else ""))
    return problems


def main(argv: list[str]) -> int:
    args = argv[1:]
    elf_only = "--elf-only" in args
    args = [a for a in args if a != "--elf-only"]
    if not args:
        print(__doc__)
        return 2
    rc = 0
    for apk in args:
        try:
            if check(apk, elf_only=elf_only):
                rc = 1
        except (OSError, zipfile.BadZipFile) as error:
            print(f"{apk}: could not read: {error}")
            rc = 2
    return rc


if __name__ == "__main__":
    sys.exit(main(sys.argv))
