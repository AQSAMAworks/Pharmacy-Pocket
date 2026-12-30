#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""What may be deleted, and what may be released."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import previews


class Previews(unittest.TestCase):
    def test_only_previews_of_this_script_are_ever_deleted(self):
        mine = [f"preview-2612{day:02}100" for day in range(10, 22)]
        others = ["v1.2.0", "v2.5", "preview-15", "legacy-preview-1", "native-preview-30000012-run12", "v3.0.0"]
        self.assertEqual(previews.outdated([*others, *mine]), ["preview-261211100", "preview-261210100"])
        self.assertEqual(previews.outdated(others), [])

    def test_a_release_needs_its_certificate_and_a_native_version(self):
        ready = {"release": {"first_version": "3.0.0", "certificate": "a" * 64}}
        for version in ("3.0.0", "3.0.0-beta.1", "3.1.0"):
            self.assertIsNone(previews.refusal(version, ready))
        # What `patch` counts on to from the Expo app's v1.2.0.
        self.assertIn("3.0.0", previews.refusal("1.2.1", ready))
        self.assertIn("certificate", previews.refusal("3.0.0", {"release": {"first_version": "3.0.0"}}))


if __name__ == "__main__":
    unittest.main()
