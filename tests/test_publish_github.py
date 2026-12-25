# Copyright (c) 2026 CallMeLewis
"""tools/publish_github.py: release notes and archive checks for the GitHub release Mini-AA reads."""

import contextlib
import hashlib
import io
import os
import subprocess
import sys
import tarfile
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import publish_github as pg  # noqa: E402

failures = 0


def check(condition, what):
    global failures
    if not condition:
        failures += 1
        print(f"FAIL: {what}")


def make_archive(folder, version, recorded=None, bad_checksum=False):
    name = f"entrynav2-aa-{version}-armhf.tar"
    archive = folder / name
    data = ((recorded or version) + "\n").encode()
    with tarfile.open(archive, "w") as tar:
        info = tarfile.TarInfo(f"entrynav2-aa-{version}/opt/aa/VERSION")
        info.size = len(data)
        tar.addfile(info, io.BytesIO(data))
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    checksum = folder / (name + ".sha256")
    if bad_checksum:
        digest = "0" * 64
    checksum.write_text(f"{digest}  {name}\n", encoding="utf-8", newline="\n")
    return archive, checksum


def formatted():
    section = (
        "Action needed: do the\n"
        "thing now.\n\n"
        "### Added\n\n"
        "- A change that\n"
        "  wraps onto another line.\n"
        "- Another change.\n\n"
        "### Fixed\n\n"
        "- A fix.\n"
    )
    expected = (
        "> [!IMPORTANT]\n"
        "> Do the thing now.\n\n"
        "## Added\n\n"
        "- A change that wraps onto another line.\n"
        "- Another change.\n\n"
        "## Fixed\n\n"
        "- A fix."
    )
    check(pg.format_notes(section) == expected, "GitHub notes use a callout, ## headings and one line per bullet")
    check(
        pg.format_notes("A summary that\nwraps.\n") == "A summary that wraps.",
        "plain paragraphs unwrap onto one line",
    )


def cli_notes_file():
    with tempfile.TemporaryDirectory() as folder, tempfile.TemporaryDirectory() as work:
        root = Path(folder)
        artifacts = root / "artifacts"
        artifacts.mkdir()
        (root / "VERSION").write_text("1.2.3-test.1\n", encoding="utf-8")
        make_archive(artifacts, "1.2.3-test.1")
        supplied = Path(work) / "custom-notes.md"
        original_notes = b"> [!NOTE]\n> Given as is.\n"
        supplied.write_bytes(original_notes)
        calls = []

        def fake_run(command, **kwargs):
            calls.append(command)
            if command[:2] == ["gh", "auth"]:
                return subprocess.CompletedProcess(command, 0)
            if command[:3] == ["gh", "release", "view"]:
                return subprocess.CompletedProcess(command, 1)
            return subprocess.CompletedProcess(command, 0)

        original = (pg.ROOT, pg.subprocess.run, pg.shutil.which, os.getcwd(), sys.argv)
        try:
            pg.ROOT = root
            pg.subprocess.run = fake_run
            pg.shutil.which = lambda name: "gh"
            os.chdir(work)
            sys.argv = ["publish_github.py", "--notes-file", "custom-notes.md"]
            with contextlib.redirect_stdout(io.StringIO()):
                pg.main()
        finally:
            pg.ROOT, pg.subprocess.run, pg.shutil.which, cwd, sys.argv = original
            os.chdir(cwd)
        create = next((command for command in calls if command[:3] == ["gh", "release", "create"]), None)
        check(create is not None, "main calls gh release create")
        if create is not None:
            path = Path(create[create.index("--notes-file") + 1])
            check(path == supplied.resolve(), "--notes-file resolves from the caller's directory")
            check(supplied.read_bytes() == original_notes, "--notes-file is passed unchanged")


def notes():
    original = pg.CHANGELOG
    try:
        with tempfile.TemporaryDirectory() as folder:
            pg.CHANGELOG = Path(folder) / "CHANGELOG.md"
            pg.CHANGELOG.write_text(
                "# Changelog\n\n"
                "## [1.2.3-test.1] - 2026-12-25\n\n"
                "Action needed: do the thing.\n\n"
                "### Added\n\n"
                "- A change.\n\n"
                "## [Unreleased]\n\n"
                "Still open.\n\n"
                "[1.2.3-test.1]: https://example.invalid/tree/v1.2.3-test.1\n",
                encoding="utf-8",
                newline="\n",
            )
            body = pg.release_notes("1.2.3-test.1")
            check(
                body.startswith("> [!IMPORTANT]\n> Do the thing."),
                "version notes start with the callout, not the date",
            )
            check("2026-12-25" not in body, "version notes leave out the date")
            check("## Added\n\n- A change." in body, "version notes raise headings and keep the bullets")
            check(pg.release_notes("9.9.9") == "Still open.", "a missing version section uses Unreleased")
            pg.CHANGELOG.write_text("# Changelog\n\nNothing yet.\n", encoding="utf-8", newline="\n")
            check(pg.release_notes("9.9.9") == "EntryNav2-AA 9.9.9", "no notes section gives the bare title")
            pg.CHANGELOG.unlink()
            check(pg.release_notes("9.9.9") == "EntryNav2-AA 9.9.9", "no CHANGELOG gives the bare title")
    finally:
        pg.CHANGELOG = original


def archives():
    with tempfile.TemporaryDirectory() as folder:
        folder = Path(folder)
        good, checksum = make_archive(folder, "1.2.3-test.1")
        try:
            pg.check_archive("1.2.3-test.1", good, checksum)
        except SystemExit as error:
            check(False, f"a matching archive passes: {error}")
        cases = (
            (
                "a wrong checksum file is refused",
                good,
                make_archive(folder, "1.2.3-test.1", bad_checksum=True)[1],
                "1.2.3-test.1",
            ),
            (
                "an archive with another VERSION is refused",
                *make_archive(folder, "1.2.3-test.1", recorded="1.2.2"),
                "1.2.3-test.1",
            ),
            ("an archive for another release is refused", good, checksum, "9.9.9"),
        )
        for label, archive, sums, version in cases:
            try:
                pg.check_archive(version, archive, sums)
                check(False, label)
            except SystemExit:
                pass


formatted()
cli_notes_file()
notes()
archives()
if failures:
    sys.exit(f"test_publish_github: {failures} failure(s)")
print("PASS publish_github: notes format for GitHub, and a mismatched archive or checksum is refused")
