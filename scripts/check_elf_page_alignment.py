#!/usr/bin/env python3
"""Fail if packaged Android ELF images are not safe for 16 KB memory pages."""

from __future__ import annotations

import argparse
import struct
import sys
import zipfile


PT_LOAD = 1
ET_EXEC = 2
ET_DYN = 3
REQUIRED_ALIGNMENT = 16 * 1024


def inspect_elf(data: bytes) -> tuple[int, list[tuple[int, int, int]]]:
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
        p_type_offset, p_offset_offset, p_vaddr_offset, p_align_offset = 0, 8, 16, 48
        p_offset_fmt = p_vaddr_fmt = p_align_fmt = "Q"
    elif elf_class == 1:
        phoff = struct.unpack_from(endian + "I", data, 28)[0]
        phentsize = struct.unpack_from(endian + "H", data, 42)[0]
        phnum = struct.unpack_from(endian + "H", data, 44)[0]
        p_type_offset, p_offset_offset, p_vaddr_offset, p_align_offset = 0, 4, 8, 28
        p_offset_fmt = p_vaddr_fmt = p_align_fmt = "I"
    else:
        raise ValueError(f"unsupported ELF class: {elf_class}")

    if phentsize == 0 or phoff + phentsize * phnum > len(data):
        raise ValueError("program-header table is outside the ELF file")

    loads: list[tuple[int, int, int]] = []
    for index in range(phnum):
        offset = phoff + index * phentsize
        p_type = struct.unpack_from(endian + "I", data, offset + p_type_offset)[0]
        if p_type == PT_LOAD:
            p_offset = struct.unpack_from(endian + p_offset_fmt, data, offset + p_offset_offset)[0]
            p_vaddr = struct.unpack_from(endian + p_vaddr_fmt, data, offset + p_vaddr_offset)[0]
            p_align = struct.unpack_from(endian + p_align_fmt, data, offset + p_align_offset)[0]
            loads.append((p_offset, p_vaddr, p_align))
    return elf_type, loads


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
                elf_type, loads = inspect_elf(apk.read(name))
            except (KeyError, ValueError, struct.error) as error:
                failures.append(f"{name}: {error}")
                continue

            if elf_type not in (ET_DYN, ET_EXEC):
                failures.append(f"{name}: unexpected ELF type {elf_type}")
                continue
            checked += 1
            if not loads:
                failures.append(f"{name}: no PT_LOAD segments")
                continue

            file_failures: list[str] = []
            for index, (p_offset, p_vaddr, p_align) in enumerate(loads):
                if p_align < REQUIRED_ALIGNMENT:
                    file_failures.append(
                        f"{name} PT_LOAD[{index}]: p_align={hex(p_align)}, expected >= 0x4000"
                    )
                if p_offset % REQUIRED_ALIGNMENT != p_vaddr % REQUIRED_ALIGNMENT:
                    file_failures.append(
                        f"{name} PT_LOAD[{index}]: p_offset/p_vaddr are not congruent modulo 16 KB"
                    )

            if file_failures:
                failures.extend(file_failures)
            else:
                kind = "shared library" if elf_type == ET_DYN else "executable"
                print(f"PASS 16 KB ELF alignment ({kind}): {name}")

    if failures:
        print("16 KB ELF alignment audit failed:", file=sys.stderr)
        for failure in failures:
            print(f"  - {failure}", file=sys.stderr)
        return 1
    if checked == 0:
        print("No native ELF files were found in the APK.", file=sys.stderr)
        return 1
    print(f"16 KB ELF alignment audit passed for {checked} native ELF files.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
