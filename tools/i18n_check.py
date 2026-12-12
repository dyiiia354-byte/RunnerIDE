#!/usr/bin/env python3
"""
CI verification script for Android string resources (EN default + RU).

Checks:
1. Valid XML in res/values/strings.xml and res/values-ru/strings.xml
2. No duplicate <string name="..."> keys within a file
3. Complete key parity between default (EN) and Russian (RU) translations
4. No empty translation values
5. Format specifier parity (e.g., %1$d, %1$s, %s, %d)
"""

from __future__ import annotations

import pathlib
import re
import sys
import xml.etree.ElementTree as ET

FORMAT_SPEC_RE = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]")


def parse_strings(path: pathlib.Path) -> tuple[dict[str, str], list[str]]:
    errors: list[str] = []
    if not path.is_file():
        return {}, [f"Missing file: {path}"]
    try:
        tree = ET.parse(path)
    except ET.ParseError as exc:
        return {}, [f"XML parse error in {path}: {exc}"]

    root = tree.getroot()
    if root.tag != "resources":
        return {}, [f"Expected <resources> root in {path}, got <{root.tag}>"]

    entries: dict[str, str] = {}
    for elem in root.findall("string"):
        name = elem.attrib.get("name", "").strip()
        if not name:
            errors.append(f"{path}: <string> without name attribute")
            continue
        if name in entries:
            errors.append(f"{path}: duplicate string key '{name}'")
            continue
        value = "".join(elem.itertext())
        if not value.strip():
            errors.append(f"{path}: empty value for key '{name}'")
        entries[name] = value

    return entries, errors


def extract_placeholders(value: str) -> list[str]:
    # Strip escaped literal percent signs (%%) before extracting format specifiers
    cleaned = value.replace("%%", "")
    return sorted(FORMAT_SPEC_RE.findall(cleaned))


def main() -> int:
    repo_root = pathlib.Path(__file__).resolve().parent.parent
    en_path = repo_root / "app" / "src" / "main" / "res" / "values" / "strings.xml"
    ru_path = repo_root / "app" / "src" / "main" / "res" / "values-ru" / "strings.xml"

    en_map, en_errors = parse_strings(en_path)
    ru_map, ru_errors = parse_strings(ru_path)
    errors = en_errors + ru_errors

    en_keys = set(en_map.keys())
    ru_keys = set(ru_map.keys())

    missing_in_ru = sorted(en_keys - ru_keys)
    extra_in_ru = sorted(ru_keys - en_keys)

    if missing_in_ru:
        errors.append(f"Missing in values-ru/strings.xml ({len(missing_in_ru)}): {', '.join(missing_in_ru)}")
    if extra_in_ru:
        errors.append(f"Extra keys in values-ru/strings.xml ({len(extra_in_ru)}): {', '.join(extra_in_ru)}")

    for key in sorted(en_keys & ru_keys):
        en_ph = extract_placeholders(en_map[key])
        ru_ph = extract_placeholders(ru_map[key])
        if en_ph != ru_ph:
            errors.append(
                f"Placeholder mismatch for '{key}': EN={en_ph} vs RU={ru_ph}"
            )

    if errors:
        print("i18n check FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    print(f"i18n check PASSED: {len(en_keys)} keys verified across EN and RU.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
