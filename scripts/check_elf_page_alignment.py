#!/usr/bin/env python3
"""Fail if any packaged Android shared library lacks 16 KB ELF PT_LOAD alignment."""

from __future__ import annotations

import argparse
import struct
import sys
import zipfile


PT_LOAD = 1
ET_DYN = 3
REQUIRED_ALIGNMENT = 16 * 1024


def inspect_elf(data: bytes) -> tuple[int, list[int]]:
    if len(data) < 64 or data[:4] != b"\x7fELF":
        raise ValueError("not a valid ELF file")
    elf_class = data[4]
    endian_tag = data[5]
    if endian_tag == 1:
        endian = "<"
    elif endian_tag == 2:
        endian = ">"
    else:
        raise ValueError(f"unsupported ELF byte order: {endian_tag}")

    elf_type = struct.unpack_from(endian + "H", data, 16)[0]
    if elf_class == 2:
        phoff = struct.unpack_from(endian + "Q", data, 32)[0]
        phentsize = struct.unpack_from(endian + "H", data, 54)[0]
        phnum = struct.unpack_from(endian + "H", data, 56)[0]
        p_type_offset, p_align_offset, p_align_fmt = 0, 48, "Q"
    elif elf_class == 1:
        phoff = struct.unpack_from(endian + "I", data, 28)[0]
        phentsize = struct.unpack_from(endian + "H", data, 42)[0]
        phnum = struct.unpack_from(endian + "H", data, 44)[0]
        p_type_offset, p_align_offset, p_align_fmt = 0, 28, "I"
    else:
        raise ValueError(f"unsupported ELF class: {elf_class}")

    if phentsize == 0 or phoff + phentsize * phnum > len(data):
        raise ValueError("program-header table is outside the ELF file")

    load_alignments: list[int] = []
    for index in range(phnum):
        offset = phoff + index * phentsize
        p_type = struct.unpack_from(endian + "I", data, offset + p_type_offset)[0]
        if p_type == PT_LOAD:
            load_alignments.append(
                struct.unpack_from(endian + p_align_fmt, data, offset + p_align_offset)[0]
            )
    return elf_type, load_alignments


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", help="Release APK to inspect")
    args = parser.parse_args()

    failures: list[str] = []
    checked = 0
    with zipfile.ZipFile(args.apk) as apk:
        for name in apk.namelist():
            if not name.startswith("lib/") or not name.endswith(".so"):
                continue
            try:
                elf_type, alignments = inspect_elf(apk.read(name))
            except (KeyError, ValueError, struct.error) as error:
                failures.append(f"{name}: {error}")
                continue

            # Stockfish is an executable named .so for extraction from nativeLibraryDir.
            # The Android 16 KB shared-library rule applies to ET_DYN objects.
            if elf_type != ET_DYN:
                print(f"SKIP non-shared ELF (type={elf_type}): {name}")
                continue

            checked += 1
            if not alignments:
                failures.append(f"{name}: no PT_LOAD segments")
            elif any(alignment < REQUIRED_ALIGNMENT for alignment in alignments):
                failures.append(
                    f"{name}: PT_LOAD alignments {', '.join(hex(a) for a in alignments)}"
                )
            else:
                print(f"PASS 16 KB PT_LOAD alignment: {name}")

    if failures:
        print("16 KB ELF alignment audit failed:", file=sys.stderr)
        for failure in failures:
            print(f"  - {failure}", file=sys.stderr)
        return 1
    if checked == 0:
        print("No shared native libraries were found in the APK.", file=sys.stderr)
        return 1
    print(f"16 KB ELF alignment audit passed for {checked} shared libraries.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
