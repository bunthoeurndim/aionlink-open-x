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
| 233 | TBD after main push build | v0.42.0.233-research | 0.42.0.233-research |
| 237 | published | v0.42.0.237-research | 0.42.0.237-research |
| 242 | TBD after main push build (f651a0e) | v0.42.0.242-research | 0.42.0.242-research |
| 243 | TBD after main push build | v0.42.0.243-research | 0.42.0.243-research |
| 244 | main 8d1e14f | v0.42.0.244-research | 0.42.0.244-research |
| 245 | main 920465a (fix2, released Latest) | v0.42.0.245-research | 0.42.0.245-research |
| 246 | b8742b8 | v0.42.0.246-research | 0.42.0.246-research |
| 247 | TBD after main push build | v0.42.0.247-research | 0.42.0.247-research |
| 241 | published | v0.42.0.241-research | 0.42.0.241-research |
| 240 | published | v0.42.0.240-research | 0.42.0.240-research |
| 239 | published | v0.42.0.239-research | 0.42.0.239-research |
| 238 | published | v0.42.0.238-research | 0.42.0.238-research |
| 236 | published | v0.42.0.236-research | 0.42.0.236-research |
| 235 | TBD after main push build | v0.42.0.235-research | 0.42.0.235-research |
| 234 | TBD after main push build | v0.42.0.234-research | 0.42.0.234-research |
| 228 | published | v0.42.0.228-research | 0.42.0.228-research |
| 230 | published | v0.42.0.230-research | 0.42.0.230-research |
| 231 | published | v0.42.0.231-research | 0.42.0.231-research |
| 232 | published | v0.42.0.232-research | 0.42.0.232-research |
| 229 | published | v0.42.0.229-research | 0.42.0.229-research |
| 227 | TBD after main push build | v0.42.0.227-research | 0.42.0.227-research |
| 214 | TBD after main merge build | v0.42.0.214-research | 0.42.0.214-research |
| 216 | TBD after main push build | v0.42.0.216-research | 0.42.0.216-research |
| 217 | TBD after main push build | v0.42.0.217-research | 0.42.0.217-research |
| 218 | TBD after main push build | v0.42.0.218-research | 0.42.0.218-research |
| 222 | TBD after main push build | v0.42.0.222-research | 0.42.0.222-research |
| 226 | TBD after main push build | v0.42.0.226-research | 0.42.0.226-research |
| 225 | TBD after main push build | v0.42.0.225-research | 0.42.0.225-research |
| 224 | TBD after main push build | v0.42.0.224-research | 0.42.0.224-research |
| 223 | TBD after main push build | v0.42.0.223-research | 0.42.0.223-research |
| 221 | TBD after main push build | v0.42.0.221-research | 0.42.0.221-research |
| 215 | TBD after main push build | v0.42.0.215-research | 0.42.0.215-research |

106 and 107 were published 2026-12-20/21 (verified on the
Releases page). 214 merged to main 2026-12-29 (1c4f022); its release row stays until verified published. 215 overlay patch prepared 2026-12-29, not pushed yet; push to main auto-builds, then publish tag v0.42.0.215-research from the successful run. Earlier: none pending as of 2026-12-21: 106-113 and 115 published with notes (114 build failed on Maven Central HTTP 429, no artifact, its scroll fix is included in 115 — no 114 release) and
ready to publish as-is. Note the workflow reads `CHANGELOG.md` from
current `main`.

## After publishing

Verify each release page exists with notes + APK assets, then
delete its row from the pending table above in the next commit.
