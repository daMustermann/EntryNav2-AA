# Copyright (c) 2026 CallMeLewis
"""tools/publish_github.py: release notes and archive checks for the GitHub release Mini-AA reads."""

import hashlib
import io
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


def notes():
    original = pg.CHANGELOG
    try:
        with tempfile.TemporaryDirectory() as folder:
            pg.CHANGELOG = Path(folder) / "CHANGELOG.md"
            pg.CHANGELOG.write_text(
                "# Changelog\n\n"
                "## [1.2.3-test.1] - 2026-12-25\n\n"
                "<!-- Flare Drive:\nshort note\n-->\n\n"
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
            check(body.startswith("Action needed: do the thing."), "version notes start at the text, not the date")
            check("2026-12-25" not in body, "version notes leave out the date")
            check("short note" not in body, "version notes leave out the Flare Drive note")
            check("- A change." in body, "version notes keep the bullets")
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


notes()
archives()
if failures:
    sys.exit(f"test_publish_github: {failures} failure(s)")
print("PASS publish_github: notes skip the date and Flare Drive note, and a mismatched archive or checksum is refused")
