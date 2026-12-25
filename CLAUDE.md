# Notes for coding agents

Write commit messages following [docs/commit-messages.md](docs/commit-messages.md). Write the CHANGELOG following [docs/release-notes.md](docs/release-notes.md). Run all generated prose through the `unslop` skill before finalizing.

## Settings

Keep settings easy for drivers to use without SSH. Prefer automatic behaviour with safe defaults over adding a new file in `/var/local/data/AA`. Never gate a user-facing feature behind a diagnostic flag or require multiple files to turn one feature on. Whenever a user-facing setting file is added or changed in `platform/service_contract.hpp`, wire it into Mini-AA (`mini-aa/`) so drivers can change it from the app.

## Publishing

`tools/publish_github.py` creates the GitHub Release that Mini-AA reads, with the archive, its checksum and the notes from `CHANGELOG.md`. Run `tools/package_release.py` first. `bash mini-aa/build.sh` rebuilds the app when the app or its bundled archive changes.

## Tests

CI runs only the checks that need no copy of the car's system. `make check` runs style checks, content checks, `verify_tests`, and the PC suite. Everything else runs in `python tools/verify_arm.py`, including the ARM build, the ARM tests under QEMU, and the release program checks.

* The pre-push hook runs `ruff` and `verify_arm.py` on every commit pushed to `main` or `release/*`, each on the pushed commit alone. It uses `uvx ruff@0.6.9` when available or `ruff` on `PATH`, and refuses the push if ruff is missing or either check fails. Run `git config core.hooksPath .githooks` after cloning to enable it.

* Run `tools/verify_arm.py` before `tools/package_release.py` and a release.

* A push that changes documentation only starts no CI run, and the hook skips `ruff` and `verify_arm.py` for it. Documentation is every Markdown file and everything under `docs/`, except `NOTICE.md`. The rule is in `tools/code_changes.py` and in the `paths` of `.github/workflows/ci.yml`; change both together.

Run `verify_arm.py` yourself before committing a change to anything that only builds for ARM. This applies to any `tests/test_*.cpp` file that `make test-host` does not build, such as `test_wireless_lifecycle.cpp`, or code that only those tests cover. On 11 November 2026, a test added to `test_wireless_lifecycle.cpp` passed CI and stopped a publish, which is why the hook runs it.

Wire every new test into `make test-host` or into `test-arm-all` and `tests/run_qemu.py`. `tools/verify_tests.py` fails CI when a test runs nowhere. Put any test that can only run by hand in its `MANUAL` list, along with the reason.

Don't promote a test build that changes `hmiapp/` until `python tools/smoke_check.py` passes on a diagnostic report from the car. Take the report after at least ten minutes connected, with one switch to the radio and back, and without restarting the head unit. The iDrive app runs inside iDrive, and no check on the PC or under QEMU calls into it. 0.1.9-test.1 and test.2 passed all of those checks, yet iDrive died seconds after each connection.