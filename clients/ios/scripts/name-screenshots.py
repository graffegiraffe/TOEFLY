#!/usr/bin/env python3
"""Names the screenshots exported from the UI test result bundle after their attachments.

`xcrun xcresulttool export attachments` writes every attachment under a UUID file name and lists it in manifest.json
with a suggested name `<attachment name>_<index>_<UUID>.<ext>`. This script copies each image to
`<attachment name>.<ext>`, so `welcome-dark.png` can be read without Xcode (ci-ios.yml, docs/12 phase 12 DoD).

Usage: name-screenshots.py <exported attachments dir> <output dir>
"""
import json
import pathlib
import re
import shutil
import sys

IMAGE_SUFFIXES = {".png", ".jpg", ".jpeg", ".heic"}
_SUGGESTED = re.compile(r"^(?P<name>.+?)_\d+_[0-9A-Fa-f-]{36}(?P<ext>\.\w+)$")


def readable_name(attachment: dict) -> str:
    """The attachment name with its extension; the exported file name when no suggested name is given."""
    suggested = attachment.get("suggestedHumanReadableName") or attachment["exportedFileName"]
    match = _SUGGESTED.match(suggested)
    return match.group("name") + match.group("ext") if match else suggested


def test_class(test_identifier: str) -> str:
    return test_identifier.split("/")[0] if test_identifier else "unknown"


def name_screenshots(source: pathlib.Path, target: pathlib.Path) -> list[str]:
    """Copies the images and returns their new names; a name used twice gets the test class as a prefix."""
    target.mkdir(parents=True, exist_ok=True)
    manifest = source / "manifest.json"
    entries = json.loads(manifest.read_text()) if manifest.exists() else []
    written: list[str] = []
    for entry in entries:
        for attachment in entry.get("attachments", []):
            exported = source / attachment["exportedFileName"]
            name = readable_name(attachment)
            if not exported.exists() or pathlib.Path(name).suffix.lower() not in IMAGE_SUFFIXES:
                continue
            if name in written:
                name = f"{test_class(entry.get('testIdentifier', ''))}-{name}"
            shutil.copyfile(exported, target / name)
            written.append(name)
    return written


def main(argv: list[str]) -> int:
    if len(argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    names = name_screenshots(pathlib.Path(argv[1]), pathlib.Path(argv[2]))
    print(f"{len(names)} screenshots in {argv[2]}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
