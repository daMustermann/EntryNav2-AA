# Copyright (c) 2026 CallMeLewis
"""Publish the release archive as a GitHub release for Mini-AA.

  python tools/publish_github.py [--repo OWNER/REPO] [--notes-file FILE] [--dry-run]

Mini-AA does not need an update for a new Android Auto release. It reads the releases of daMustermann/EntryNav2-AA
(UpdateClient.DEFAULT_RELEASES_URL in mini-aa/), takes the newest one with an armhf archive and downloads the archive
and its .sha256. This script creates that release with the `gh` command, signed in to GitHub, after
`python tools/package_release.py` has built artifacts/entrynav2-aa-<VERSION>-armhf.tar.
"""

import argparse
import hashlib
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from pathlib import Path
from typing import Optional

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
import release_version  # noqa: E402

DEFAULT_REPO = "daMustermann/EntryNav2-AA"
CHANGELOG = ROOT / "CHANGELOG.md"
HEADING = re.compile(r"^## \[([^\]]+)\].*$", re.M)
LINK = re.compile(r"^\[[^\]]+\]: ", re.M)
NOTE = re.compile(r"<!--\s*Flare Drive:(.*?)-->", re.S)


def section_notes(text: str, name: str) -> Optional[str]:
    """The body of the CHANGELOG section called ``name``, without its Flare Drive comment and link lines."""
    headings = list(HEADING.finditer(text))
    for index, heading in enumerate(headings):
        if heading.group(1) != name:
            continue
        end = headings[index + 1].start() if index + 1 < len(headings) else len(text)
        chunk = LINK.split(text[heading.end() : end], maxsplit=1)[0]
        return NOTE.sub("", chunk).strip()
    return None


def release_notes(version: str) -> str:
    """The version's CHANGELOG section, else the Unreleased section, else a bare title."""
    if CHANGELOG.is_file():
        text = CHANGELOG.read_text(encoding="utf-8")
        body = section_notes(text, version) or section_notes(text, "Unreleased")
        if body:
            return body
    return f"EntryNav2-AA {version}"


def check_archive(version: str, archive: Path, checksum: Path) -> None:
    """Refuse an archive whose checksum file or recorded VERSION does not match."""
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    parts = checksum.read_text(encoding="utf-8").split()
    if not parts or parts[0].lower() != digest:
        sys.exit(f"FAIL: {checksum.name} does not match {archive.name}.")
    try:
        with tarfile.open(archive) as tar:
            member = tar.extractfile(f"entrynav2-aa-{version}/opt/aa/VERSION")
            recorded = member.read().decode().strip() if member is not None else None
    except (tarfile.TarError, KeyError, OSError, UnicodeDecodeError) as error:
        sys.exit(f"FAIL: cannot read opt/aa/VERSION from {archive.name}: {error}")
    if recorded != version:
        sys.exit(f"FAIL: the archive says {recorded}, not {version}.")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", default=DEFAULT_REPO, help=f"GitHub repository (default: {DEFAULT_REPO})")
    parser.add_argument("--notes-file", help="release notes file (default: the VERSION section of CHANGELOG.md)")
    parser.add_argument("--dry-run", action="store_true", help="print the gh command and write nothing")
    args = parser.parse_args()

    version = (ROOT / "VERSION").read_text(encoding="utf-8").strip()
    if not release_version.is_valid(version):
        sys.exit(f"FAIL: VERSION says {version}, which is not {release_version.FORMAT}.")
    archive = ROOT / "artifacts" / f"entrynav2-aa-{version}-armhf.tar"
    checksum = archive.with_name(archive.name + ".sha256")
    if not archive.is_file():
        sys.exit(f"FAIL: {archive} missing: run python tools/package_release.py first.")
    if not checksum.is_file():
        sys.exit(f"FAIL: {checksum} missing: run python tools/package_release.py first.")
    check_archive(version, archive, checksum)
    if shutil.which("gh") is None:
        sys.exit("FAIL: the GitHub CLI (gh) is not installed.")
    tag = f"v{version}"
    if not args.dry_run:
        if subprocess.run(["gh", "auth", "status"], capture_output=True).returncode != 0:
            sys.exit("FAIL: gh is not signed in. Run: gh auth login")
        if subprocess.run(["gh", "release", "view", tag, "--repo", args.repo], capture_output=True).returncode == 0:
            sys.exit(f"FAIL: release {tag} already exists in {args.repo}. Raise VERSION for a new release.")

    with tempfile.TemporaryDirectory() as folder:
        if args.notes_file:
            notes_file = Path(args.notes_file)
        else:
            notes_file = Path(folder) / "notes.md"
            notes_file.write_bytes((release_notes(version) + "\n").encode("utf-8"))
        command = [
            "gh",
            "release",
            "create",
            tag,
            str(archive),
            str(checksum),
            "--repo",
            args.repo,
            "--title",
            f"EntryNav2-AA {version}",
            "--notes-file",
            str(notes_file),
        ]
        if release_version.is_prerelease(version):
            command.append("--prerelease")
        print("+", " ".join(command), flush=True)
        if args.dry_run:
            return
        try:
            subprocess.run(command, cwd=ROOT, check=True)
        except subprocess.CalledProcessError as error:
            sys.exit(f"FAIL: gh release create exited with {error.returncode}. Nothing was published.")
    print(f"Published EntryNav2-AA {version} in {args.repo}. Mini-AA checks it on its next start.")


if __name__ == "__main__":
    main()
