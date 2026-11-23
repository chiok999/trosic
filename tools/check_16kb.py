#!/usr/bin/env python3
"""Check that an APK's 64-bit native libraries support 16 KB memory pages.

Android 15 introduced 16 KB page devices, and Play requires every app targeting Android 15+
to work on them. The requirements split into two independent halves:

1. **ELF alignment.** Each `PT_LOAD` segment of each `.so` must be aligned to 16 KB
   (`p_align >= 0x4000`). This comes from the linker/NDK, not from packaging, and it is not
   optional: a library that is not aligned this way faults on a 16 KB page device.
   A `PT_GNU_RELRO` that ends inside its `LOAD` segment away from a 16 KB boundary is
   reported as an advisory warning rather than a failure: it can only be judged on a
   library linked for 16 KB pages, so it must not block a release on its own.
2. **Packaging.** There are two supported configurations, and only one involves the zip:
   * **Uncompressed** libraries (AGP 8.5.1+): each one must start at a 16 KB boundary in
     the zip, so the loader can mmap it straight out of the APK.
   * **Compressed** libraries: extracted at install, so zip alignment is irrelevant. This is
     the configuration Android documents as the safe alternative when uncompressed-and-
     aligned is unavailable, and `android/app/build.gradle` picks it deliberately for size.

   Compressed libraries therefore pass; a *stored* library that is off a 16 KB boundary
   does not.

Only 64-bit ABIs are checked: 32-bit devices run 4 KB pages, so `armeabi-v7a` and `x86` are
informational only.

Usage:  tools/check_16kb.py [--elf-only] path/to/app.apk [more.apk ...]

`--elf-only` skips the zip checks, for artifacts whose packaging is not the shipped one.

Exit:   0 all good, 1 something needs fixing, 2 the file could not be read.
"""

from __future__ import annotations

import struct
import sys
import zipfile

PAGE = 16384
BITS_64 = {"arm64-v8a", "x86_64"}

# Per ELF class: (p_vaddr offset, p_memsz offset, p_align offset, word format)
PH = {
    2: (16, 40, 48, "Q"),  # ELF64: p_type p_flags p_offset p_vaddr p_paddr p_filesz p_memsz p_align
    1: (8, 20, 28, "I"),  # ELF32: p_type p_offset p_vaddr p_paddr p_filesz p_memsz p_flags p_align
}
PT_LOAD = 1
PT_GNU_RELRO = 0x6474E552


class ElfCheck:
    """What the 16 KB rules care about in one shared library."""

    def __init__(self, min_align: int, relro_problem: str | None) -> None:
        self.min_align = min_align
        self.relro_problem = relro_problem

    @property
    def aligned(self) -> bool:
        return self.min_align >= PAGE


def elf_check(blob: bytes) -> ElfCheck | None:
    """16 KB view of one ELF file, or None when this is not an ELF file."""
    if len(blob) < 64 or blob[:4] != b"\x7fELF":
        return None
    ei_class, ei_data = blob[4], blob[5]
    if ei_class not in PH:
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

    vaddr_off, memsz_off, align_off, word = PH[ei_class]
    word_size = struct.calcsize(word)
    loads: list[tuple[int, int]] = []
    aligns: list[int] = []
    relros: list[tuple[int, int]] = []

    for i in range(phnum):
        off = phoff + i * phentsize
        if off + align_off + word_size > len(blob):
            break
        (p_type,) = struct.unpack_from(end + "I", blob, off)
        if p_type not in (PT_LOAD, PT_GNU_RELRO):
            continue
        (vaddr,) = struct.unpack_from(end + word, blob, off + vaddr_off)
        (memsz,) = struct.unpack_from(end + word, blob, off + memsz_off)
        if p_type == PT_GNU_RELRO:
            relros.append((vaddr, memsz))
            continue
        (p_align,) = struct.unpack_from(end + word, blob, off + align_off)
        aligns.append(p_align)
        loads.append((vaddr, memsz))

    if not aligns:
        return None

    # RELRO must end on a 16 KB boundary, or end exactly where its containing LOAD ends
    # (in which case no writable data can follow it inside that segment).
    problem: str | None = None
    for relro_vaddr, relro_memsz in relros:
        relro_end = relro_vaddr + relro_memsz
        if relro_end % PAGE == 0:
            continue
        holders = [l for l in loads if l[0] <= relro_vaddr < l[0] + l[1]]
        if any(l[0] + l[1] == relro_end for l in holders):
            continue
        problem = (
            f"GNU_RELRO ends at 0x{relro_end:x}, which is {relro_end % PAGE} B past a "
            "16 KB boundary and not the end of its LOAD segment"
        )
        break

    return ElfCheck(min(aligns), problem)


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
    warnings: list[str] = []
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
            # Compressed libraries are extracted at install and need no zip alignment;
            # only uncompressed ones are mmapped out of the APK and must be aligned.
            zip_ok = (not bit64) or elf_only or not stored or offset % PAGE == 0
            blob = zf.read(info.filename)
            elf = elf_check(blob)
            align = None if elf is None else elf.min_align
            elf_ok = (not bit64) or (elf is not None and elf.aligned)

            rows.append(
                "  {:<34} {:<10} {:>7} B  elf_align={:<7} {:<10} {:<9} {}{}".format(
                    info.filename,
                    abi,
                    info.file_size,
                    "-" if align is None else align,
                    "stored" if stored else "compressed",
                    "skip" if (offset < 0 and elf_only) else ("-" if offset < 0 else offset % PAGE),
                    "OK" if (zip_ok and elf_ok) else "FAIL",
                    "" if bit64 else " (32-bit, informational)",
                )
            )

            if not bit64:
                continue
            if elf is None:
                problems.append(f"{info.filename}: not an ELF file")
            else:
                if not elf.aligned:
                    problems.append(
                        f"{info.filename}: PT_LOAD aligned to {elf.min_align} B, needs "
                        f">= {PAGE} B (set ndkVersion to r27+ and AGP 8.5.1+, or link with "
                        "-Wl,-z,max-page-size=16384)"
                    )
                if elf.relro_problem is not None:
                    warnings.append(f"{info.filename}: {elf.relro_problem}")
            if elf_only:
                continue
            if stored and offset % PAGE != 0:
                problems.append(
                    f"{info.filename}: uncompressed but starts {offset % PAGE} B past a "
                    "16 KB boundary; zipalign -P 16 should have fixed it (AGP 8.5.1+ aligns "
                    "uncompressed libs), or compress the libraries instead "
                    "(useLegacyPackaging = true)"
                )

    print(f"{apk}:")
    print("\n".join(rows))
    if problems:
        print(f"  {len(problems)} problem(s):")
        for p in problems:
            print(f"    - {p}")
    else:
        print("  16 KB page compatible (64-bit ABIs)" + (" — ELF only" if elf_only else ""))
    if warnings:
        print(f"  {len(warnings)} advisory warning(s):")
        for w in warnings:
            print(f"    - {w}")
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
