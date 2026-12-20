# Release notes — instructions for AI assistants and maintainers

Owner's rule (2026-12-20): **every build has a release note.**
A build is not done at the GitHub Actions artifact; it is done
when its GitHub Release exists with notes and the APK attached.
If you cannot publish the release yourself (no workflow-dispatch
or create-release permission), say so plainly, leave the note
ready in `CHANGELOG.md`, and record the exact publishing inputs
below so the owner or another AI can publish without guessing.

## How publishing works in this repo

- `.github/workflows/build-apk.yml` builds on every push to
  `main` and uploads artifact `aionlink-open-x-apk`.
- `.github/workflows/release-apk.yml` is manual
  (`workflow_dispatch`) with inputs:
  - `run_id` — the successful build run to take the APK from
    (empty = latest successful build; prefer the exact run)
  - `tag` — e.g. `v0.42.0.109-research`
  - `title` — e.g. `AionLink Open X 0.42.0.109-research`
- The release workflow builds the notes from the matching
  `## <version>` section of `CHANGELOG.md` on `main`, appends the
  full-changelog link and install-over-previous wording, and
  attaches the APK plus a zipped APK. So the changelog entry IS
  the release note: write it in the same commit as the build.

## Writing the note (follow the existing entries)

In `CHANGELOG.md`, newest first, under `# Changes`:

```
## 0.42.0.<build>-research — <YYYY-MM-DD>

<2-5 short lines: what changed, in owner language first, then
the mechanism. Name the symptom it fixes. State verification
honestly: "static patch, not yet hardware-verified" until the
owner tests on device/car; update that line once verified —
do not leave an outdated "not verified" in a published note.>
```

- One entry per build, version matches `versionName` in
  `android/app/build.gradle.kts` and `SERVICE_VERSION`.
- Distinguish static observation, hypothesis, and hardware
  verification (see `AGENTS.md`). Never claim a fix works
  before the owner has tested it.
- Mention behavior the owner must know: defaults, automatic
  actions, manual overrides, and anything that stops/starts.

## Pending releases (publish these)

| Build | run_id | tag | title |
|---|---|---|---|
| 106 | 50631593747 | v0.42.0.106-research | AionLink Open X 0.42.0.106-research |
| 107 | 50634124300 | v0.42.0.107-research | AionLink Open X 0.42.0.107-research |
| 108 | 50644856230 | v0.42.0.108-research | AionLink Open X 0.42.0.108-research |
| 109 | (fill from Actions) | v0.42.0.109-research | AionLink Open X 0.42.0.109-research |

Latest published release when this note was written:
0.42.0.105-research. Before publishing 107, fix its changelog
line "Static patch, not yet hardware-verified" — the owner's
2026-12-20 on-device sound test passed (245 frames captured).
Note the workflow reads `CHANGELOG.md` from current `main`, so
edit the entry first, then publish; do not create a new build
number just for a wording fix (use `[skip ci]` if needed).

## After publishing

Verify each release page exists with notes + APK assets, then
delete its row from the pending table above in the next commit.
