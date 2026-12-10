"""Tests of name-screenshots.py; ci-ios runs them with `python3 -m unittest discover -s scripts`."""
import importlib.util
import json
import pathlib
import tempfile
import unittest

_spec = importlib.util.spec_from_file_location(
    "name_screenshots", pathlib.Path(__file__).resolve().parent / "name-screenshots.py"
)
name_screenshots = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(name_screenshots)

UUID = "6C7A1F7E-2B1D-4E55-9A51-0D3C8E2F4B10"


class NameScreenshotsTest(unittest.TestCase):
    def temporary_directory(self) -> pathlib.Path:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        return pathlib.Path(directory.name)

    def export(self, entries: list[dict], files: list[str]) -> pathlib.Path:
        source = self.temporary_directory()
        (source / "manifest.json").write_text(json.dumps(entries))
        for file in files:
            (source / file).write_bytes(b"png")
        return source

    def test_the_suggested_name_loses_its_index_and_uuid(self):
        self.assertEqual(
            name_screenshots.readable_name(
                {"exportedFileName": f"{UUID}.png", "suggestedHumanReadableName": f"welcome-dark_0_{UUID}.png"}
            ),
            "welcome-dark.png",
        )

    def test_without_a_suggested_name_the_exported_name_stays(self):
        self.assertEqual(name_screenshots.readable_name({"exportedFileName": f"{UUID}.png"}), f"{UUID}.png")

    def test_images_are_copied_and_a_repeated_name_gets_the_test_class(self):
        entries = [
            {
                "testIdentifier": "AccessibilityUITests/test_lightThemeLabelsAndAudit()",
                "attachments": [
                    {"exportedFileName": "a.png", "suggestedHumanReadableName": f"home-light_0_{UUID}.png"},
                    {"exportedFileName": "b.txt", "suggestedHumanReadableName": f"log_1_{UUID}.txt"},
                ],
            },
            {
                "testIdentifier": "HomeUITests/test_home()",
                "attachments": [
                    {"exportedFileName": "c.png", "suggestedHumanReadableName": f"home-light_0_{UUID}.png"},
                    {"exportedFileName": "missing.png", "suggestedHumanReadableName": f"gone_0_{UUID}.png"},
                ],
            },
        ]
        source = self.export(entries, ["a.png", "b.txt", "c.png"])
        target = source / "out"
        names = name_screenshots.name_screenshots(source, target)
        self.assertEqual(names, ["home-light.png", "HomeUITests-home-light.png"])
        self.assertEqual(sorted(p.name for p in target.iterdir()), ["HomeUITests-home-light.png", "home-light.png"])

    def test_no_manifest_means_no_screenshots(self):
        source = self.temporary_directory()
        self.assertEqual(name_screenshots.name_screenshots(source, source / "out"), [])


if __name__ == "__main__":
    unittest.main()
