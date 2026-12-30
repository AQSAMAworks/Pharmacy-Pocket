#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Pharmacy Pocket Preview, the app beside Pharmacy Pocket, and what a release must meet here.

    scripts/previews.py publish FOLDER ...   (in ci.yml) put what was merged on the releases page
    scripts/previews.py comment --pull 12    (in apk.yml) say on the pull request where its APK is
    scripts/previews.py releasable 3.0.0     (in release.yml) refuse a release before it is built, not after

What it shares with the other repositories is in ship.py.
"""
import argparse
import os
import re
from pathlib import Path
import tempfile

import ship

KEPT = 10
TAG = re.compile(r"preview-(\d{9})")  # Neither preview-15 of the Expo app nor native-preview-30000012-run12.


def outdated(tags):
    """The previews that may go. Only ones published by this script are ever among them."""
    return sorted((t for t in tags if TAG.fullmatch(t)), reverse=True)[KEPT:]


def refusal(version, settings):
    """Why this version cannot be released, or None."""
    first = settings["release"]["first_version"]
    core = ship.VERSION.fullmatch(version.split("-")[0])
    if ship.precedence(core) < ship.precedence(ship.VERSION.fullmatch(first)):
        return f"{version} would come before {first}, the first native version. Ask for {first} by its number."
    if not re.fullmatch(r"[0-9a-f]{64}", settings["release"].get("certificate", "")):
        return "ship.toml does not name the certificate of the release key yet; docs/RELEASING.md says how."
    return None


def command_releasable(args):
    if reason := refusal(args.version, ship.config()):
        ship.fail(reason)


def command_publish(args):
    repo, name, tag = os.environ["GITHUB_REPOSITORY"], ship.config()["name"].replace("-", " "), f"preview-{args.code}"
    past = ship.api(f"repos/{repo}/releases?per_page=100") or []
    before = next((r["tag_name"] for r in past if not r["draft"] and re.match(r"(native-)?preview-\d{8}", r["tag_name"])), None)
    request = ["-X", "POST", "-f", f"tag_name={tag}", "-f", f"target_commitish={args.commit}"]
    if before:
        request += ["-f", f"previous_tag_name={before}"]
    generated = ship.api(f"repos/{repo}/releases/generate-notes", *request, allow_failure=True) or {}
    files = [f for f in sorted(Path(args.folder).iterdir()) if f.suffix == ".apk" or f.name == "SHA256SUMS"]
    apks = [f.name for f in files if f.suffix == ".apk"]
    text = ship.page(f"https://github.com/{repo}/releases/download/{tag}", apks, {}, generated.get("body"), args.commit, args.code,
                     f"{name} Preview is an app of its own: it stands beside {name}, with data of its own, and installs over "
                     "the preview you have.")
    with tempfile.TemporaryDirectory() as directory:
        notes = Path(directory) / "notes.md"
        notes.write_text(text, encoding="utf-8")
        ship.gh("release", "create", tag, *files, "--repo", repo, "--target", args.commit, "--draft", "--prerelease",
                "--title", f"{name} Preview {args.version}", "--notes-file", notes)
    ship.gh("release", "edit", tag, "--repo", repo, "--draft=false")
    for old in outdated([tag, *(r["tag_name"] for r in past)]):
        ship.gh("release", "delete", old, "--repo", repo, "--cleanup-tag", "--yes")
    ship.summary(f"### [{args.version}](https://github.com/{repo}/releases/tag/{tag}) is out")


def command_comment(args):
    repo, run = os.environ["GITHUB_REPOSITORY"], os.environ["GITHUB_RUN_ID"]
    link = next((link for name, link in ship.links(repo, run) if name.endswith(".apk")), None)
    if not link:
        ship.fail("This run links no APK")
    ship.gh("pr", "comment", args.pull, "--repo", repo, "--edit-last", "--create-if-none", "--body",
            f"### [Download the APK]({link})\n\nPharmacy Pocket Preview with this pull request, at {args.commit}. It installs over "
            "the preview on a phone and keeps its data. The link works for a day, and every push makes a new one while the "
            "label `apk` is on.")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    publish = commands.add_parser("publish")
    publish.add_argument("folder")
    for option in ("--version", "--code", "--commit"):
        publish.add_argument(option, required=True)
    comment = commands.add_parser("comment")
    for option in ("--pull", "--commit"):
        comment.add_argument(option, required=True)
    commands.add_parser("releasable").add_argument("version")
    args = parser.parse_args()
    globals()[f"command_{args.command}"](args)


if __name__ == "__main__":
    main()
