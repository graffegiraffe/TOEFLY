#!/usr/bin/env python3
"""Relays push payloads of the UI tests to the simulator with `xcrun simctl push` (docs/12, phase 12e).

A UI test cannot run `xcrun`; it writes `<udid>.<name>.apns` into the folder (the simulator shares the file system of
the Mac) and waits for the banner. This relay pushes each file to that simulator and renames it `.sent` or `.failed`,
so the test knows whether a relay runs at all. The payload is in the format of the demo push adapter of
notification-service (`.apns` for `xcrun simctl push`, phase 11b).

Usage (on the Mac or in ci-ios, before the UI tests):
  python3 clients/ios/scripts/push-relay.py [/tmp/toefly-push]
"""
import pathlib
import subprocess
import sys
import time

BUNDLE = "app.toefly.ios"


def relay(folder: pathlib.Path) -> None:
    for path in sorted(folder.glob("*.apns")):
        udid = path.name.split(".", 1)[0] or "booted"
        result = subprocess.run(
            ["xcrun", "simctl", "push", udid, BUNDLE, str(path)],
            capture_output=True,
            text=True,
            check=False,
        )
        outcome = "sent" if result.returncode == 0 else "failed"
        print(f"{path.name}: {outcome} {result.stdout.strip()} {result.stderr.strip()}", flush=True)
        path.rename(path.with_suffix(f".{outcome}"))


def main() -> int:
    folder = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/toefly-push")
    folder.mkdir(parents=True, exist_ok=True)
    print(f"relaying {folder}/*.apns to xcrun simctl push", flush=True)
    while True:
        relay(folder)
        time.sleep(0.5)


if __name__ == "__main__":
    sys.exit(main())
