# Writing release notes

Follow these when writing or editing release notes, which every version needs.

## Where they live

Everything is written in one place: the release's section of [CHANGELOG.md](../CHANGELOG.md), newest at the top. It is
for people running EntryNav2-AA, whether through Mini-AA or by hand with `setup.sh`, not a record of every change: that
record is the git history, written following [commit-messages.md](commit-messages.md).

`tools/publish_github.py` takes the GitHub Release's text from the same section: an `Action needed:` paragraph loses
its label, has its first character uppercased and becomes a `> [!IMPORTANT]` callout; `###` headings become `##`; and
each paragraph or bullet goes on one line, since GitHub shows hard line breaks. A file given with `--notes-file` goes
to GitHub as it is. Mini-AA reads the release's version and assets, not its notes.

Changes collect under `## [Unreleased]` as they land. For a release, move them into a section `## [X.Y.Z] - YYYY-MM-DD`
with a `[X.Y.Z]:` link to the tag at the end of the file, and commit it with `VERSION` as `Release X.Y.Z: <summary>`.

## The CHANGELOG section

```
## [0.1.1] - 2026-11-11

The iDrive switches to Bluetooth audio as the phone connects, and the service's log can no longer fill the head unit's
memory. Only the iDrive app (`libAAEntryNav.so`) changes.

### Added

- **The iDrive switches to Bluetooth audio as the phone connects**, with the `select-bt-audio` file or *Sound über
  WLAN* in Mini-AA. ...
```

- The heading is `## [X.Y.Z]`, ` - `, then the release date (YYYY-MM-DD).
- The CHANGELOG doesn't say whether a release or a change has run in a car: no "Verified" or "Unverified" anywhere.
- A build to try before X.Y.Z is `X.Y.Z-test.N` or `X.Y.Z-beta.N`, with a section of its own. Test builds come before
  beta builds, and X.Y.Z itself is above both, so Mini-AA offers X.Y.Z as an update over them
  (`tools/release_version.py`). A beta or test build is a pre-release on GitHub. X.Y.Z's section says everything that
  changed since the previous stable build, betas included: most people never saw them. It leaves out fixes for bugs
  that only a test or beta build had.
- Promoting X.Y.Z to stable means: date and publish its section today. After that, take its test and beta sections and
  their links out of the CHANGELOG, and delete their GitHub Releases and tags.
- Then a short paragraph: what the release does for someone in the car, and which programs change. Anything that needs
  the reader to act goes in a paragraph of its own before it (see Action needed below).
- Then [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) categories as `### ` headings, in this order, skipping
  empty ones: Added, Changed, Fixed, Removed, Security.
- Each bullet opens with its point in bold, then the detail. Markdown is fine here: GitHub renders it.
- A version links to its tag, `vX.Y.Z`, in the links at the end of the file. Versions up to 0.1.5 link to their commit
  instead.

## Writing them

- Describe what changed from the point of view of someone in the car: what they can now do, what behaves differently,
  or what problem is gone. Lead with the result, not how it was built.
  Prefer "The steering wheel voice button starts your phone's assistant on a short hold." over "Map the PTT key's long
  press to the assistant request."
- Say where to find anything new: a control in Mini-AA, the Android Auto row in iDrive's Media menu, a file in
  `/var/local/data/AA` for someone installing by hand.
- Use plain language and the car's and Mini-AA's own words. In the CHANGELOG, file names and commands are fine
  where the reader acts on them by hand (creating `usb`, running `setup.sh status`); internal function, class and
  variable names are not.
- When a change only affects one firmware or one way of connecting, say so: "Over the cable, ...", "On
  202111011321, ...".
- Keep each bullet to a sentence or two, and be specific and factual. No "various improvements", "general bug fixes"
  or "improved performance" when you know what actually improved, no marketing language, and don't exaggerate how big
  a change is.
- Leave out anything nobody in the car can notice: refactoring, tests, CI, build, packaging and release tooling.
- Nothing that identifies a car: no password, VIN, addresses or vehicle IDs.

## One bullet per change

A change appears once, however much work went into it. A new feature gets one bullet that says what it does, including
its knock-on effects elsewhere (a new control in Mini-AA, a different iDrive screen). The same kind of change in
several places is one bullet too.

The test: would someone in the car consider this a separate change? If not, merge it. Don't combine unrelated changes
just because they were made together, either.

## Action needed

A change that needs the reader to do something, such as restarting the head unit, turning a setting on again or
updating Mini-AA first, goes first: in a paragraph of its own at the start of the CHANGELOG section. Start it with
"Action needed:" and say what changed, who it affects and what to do. For example: "Action needed: sound over Wi-Fi is
now on by default. To use Bluetooth audio instead, turn it off in Mini-AA under *Ton über WLAN* before you drive."

## Crediting contributors

When a change came from a pull request by someone other than the maintainer, credit them at the end of its bullet with
their GitHub username: "Thanks to @username." Credit the people whose pull request made the change, not those who
reported or suggested it, and keep the credit when the change was reworked before it was merged.

## Final check

- Is every bullet something a person in the car can notice, in the car's and Mini-AA's own words?
- Does every new feature say where to find it?
- Is anything that needs the reader to act first, starting with "Action needed:"?
- Is anything that identifies a car left out?
- Does the section read as the GitHub Release text you expect?
