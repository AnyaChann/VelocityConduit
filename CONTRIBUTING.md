# Contributing

## Requirements

JDK 21+ and Maven 3.9+ to build (see [README](README.md#for-developers)). The full regression suite needs JDK 25:
its step 7 runs the checks on Velocity 4.x's API, which is Java 25 bytecode, and skips that part on an older JDK.

## Build and test

```bash
mvn clean package
```

Before opening a pull request, run the full regression suite:

```bash
tools/check/run.sh      # Linux/macOS
powershell -File tools/check/run.ps1   # Windows
```

What each check proves is listed, one line per program, in [tools/check/README.md](tools/check/README.md). That page is
generated from the header every check program opens with: change a header, then refresh the page with
`VC_UPDATE_FIXTURES=1` (`ChecksMapCheck` fails while the page is out of date or a program has no header). On Windows the
suite runs to the end and prints one summary of what failed, instead of stopping at the first failure.

A check must not depend on how fast the computer is. Wait for something to be there instead of for a number of
milliseconds, and give a limit on time ten times what you measure, or more: CI has been 14 times slower than a desktop
computer. What cannot do without the clock goes through [tools/check/timed.cjs](tools/check/timed.cjs). How long something
takes (`soon`) may be too long in one of ten checks, which is printed as `LATE`. What is seen while something moves
(`glimpse`) is right when nine of ten pictures are, and is looked at again when they are not, printed as `AGAIN`; wrong three
times in a row is a fault.

CI runs the same suite on every push to `master` and every pull request (`.github/workflows/checks.yml`), as five
parts side by side, so it takes about as long as the longest part. Beside them it builds the plugin once with JDK 21, as
the release and JitPack do.

`run.sh` runs the Java checks several at a time (`VC_CHECK_JOBS`, the number of cores by default, at most 8;
`VC_CHECK_JOBS=1` runs them one by one) and can run only some parts (`VC_STEPS`, a comma list): `java` (the logic
checks), `runtime` (the runtime checks on both Adventures), `web-browser` (the two longest browser checks), `web-rest`
(the others and jsdom), `web` (both), `velocity-oldest`, `velocity-newest`, `velocity` (both). Without `VC_STEPS` it runs
everything. For example, while working on Weditor:

```bash
VC_STEPS=web tools/check/run.sh
```

The plugin is built against the Velocity API in `pom.xml` (`velocity.version`), and the suite also runs the built
plugin on the oldest and the newest Velocity it supports (3.3.0 and 4.4.2, step 7). When a new Velocity is released,
raise `velocity_newest` in `run.sh` and `$velocityNewest` in `run.ps1` together, and the Java version next to them
(and CI's JDK in `checks.yml`) if its API needs a newer one.

## Words

One word for one thing, in English and in Vietnamese: [docs/GLOSSARY.md](docs/GLOSSARY.md) lists the terms and the
words that are not used. Look a term up before you add a text, and add both languages in the same commit;
`M34bGlossaryCheck` fails on a second word, on the other Vietnamese tone-mark style (`xoá`, `hoà`, `huỷ`, `tuỳ`) and on
a leftover `(s)`.

## Adding a command type, action, condition or trigger event

See [Extending VelocityConduit](docs/EXTENDING.md) for the registry-based checklist and which check proves each change.

## Changing the public API

`com.bachcter.velocityconduit.api` (and `api.event`) is what other plugins compile against ([M32](docs/M32_PUBLIC_API_SCOPE.md)).
`ApiBoundaryCheck` keeps it to the API itself, `java.*`, the Velocity API and Adventure, and compares every public
signature with `tools/check/fixtures/api-signatures.txt`. Within an `apiVersion` the API only grows: add methods with a
default, never remove, rename or repurpose one. After a deliberate addition, refresh the fixture (and the other
fixtures, which stay as they are when nothing changed) and review its diff:

```bash
VC_UPDATE_FIXTURES=1 VC_STEPS=java tools/check/run.sh
```

The build also makes the API's Javadoc (`-api-javadoc.jar`); a Javadoc error fails it. Keep the guide
([docs/API.md](docs/API.md)) and the example plugin ([tools/example-addon](tools/example-addon/)) in step with the API:
`M32eCheck` compiles the example against the `-api` jar alone and runs it with the plugin.

Before a release that touches the API or the integrations, also run the real-proxy acceptance. It starts the plugin as
built and the example on a real Velocity, with a real backend (NanoLimbo) and a bot player (mineflayer), and checks the
example's action, event, placeholder and condition, then the same with `integrations.conduit_example: off`. It is not
in `run.sh`, `run.ps1` or CI: it downloads Velocity and NanoLimbo (checksums verified) and opens two local ports.

```bash
mvn clean package
npm install --prefix /tmp/node-tools mineflayer@4.39.0
NODE_PATH=/tmp/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs
```

`VC_VELOCITY_VERSION` picks the Velocity (3.5.1 by default; 4.3.1 passes too). The other settings are at the top of the
script.

Before a release that touches VeloAuth or the login events, run its second scenario too. It uses VeloAuth from
Modrinth (newest release, sha512 verified) on Velocity 4.3.1. A bot registers and logs in through VeloAuth's auth
server, and `veloauth_auth_success` must run once per visit:

```bash
NODE_PATH=/tmp/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs veloauth
```

Before a release that touches how the players are kept, run `state`: a released 1.10.1, the new build, a kill, 1.10.1
again and the new build again, with players who must not get anything twice.

Each built-in plugin integration (M33) has a scenario of its own, run the same way with its name (`luckperms` …); see
the top of the script for the list.

## Pull requests

- Keep changes focused; split unrelated fixes into separate PRs.
- Describe what changed and why in the PR description.
- Make sure the regression suite passes before requesting review.
- `master` is protected: a pull request needs the `regression` check to pass, the maintainer's approval and every review
  conversation resolved. It is merged by squash or rebase, so the history stays linear. A new push withdraws an earlier
  approval. Version tags (`v*`) are created by the maintainer only.

## Releasing

**Version numbers.** Since `1.2.0` (after the last pre-release, `1.2.0-beta.12`), versions are plain release numbers
(`MAJOR.MINOR.PATCH`): the patch number for fixes and small changes (`1.3.1`), the minor number for a large update
(`1.4.0`), and the major number for a change that makes existing YAML or settings need editing (`2.0.0`). A `-rc.N` suffix stays available
for a release candidate, and is published as a pre-release.

Releases are published by `.github/workflows/release.yml` when a version tag is pushed. On `master`:

1. Set the new version in all three places:
   - `<version>` in `pom.xml`
   - `VERSION` in `src/main/java/com/bachcter/velocityconduit/VelocityConduit.java` (`@Plugin` reads it)
   - "Current version" and the jar name in `README.md`
2. Add a section to the top of `CHANGELOG.md`: `## 1.2.1 — Short title (Release, YYYY-MM-DD)`. Its text
   becomes the release notes, and its title (without the part in parentheses) becomes the release name.
3. Run the suite (`ReleaseVersionCheck` fails while one of the three places, or the CHANGELOG section, still names
   another version). Commit and push `master`, and **tag only once CI on that commit is green**: a tag whose suite
   fails is never published, and its version number is then skipped (as `1.8.4` was).

   ```bash
   git push origin master
   # CI green on that commit, then:
   git tag -a v1.2.1 -m "1.2.1"
   git push origin v1.2.1
   ```

The workflow first checks that the tag matches `pom.xml`, `VERSION` and a `CHANGELOG.md` section, and stops within
seconds if one of them doesn't. Then it runs the whole regression suite (`checks.yml`). If the suite passes, it builds
the jar and publishes it with a `.sha256` checksum. A version with a `-` (`-beta.N`, `-rc.N`) is published as a
pre-release.

Then it publishes the same jar and notes on Modrinth (`.github/workflows/modrinth.yml`), and copies
`docs/modrinth/DESCRIPTION.md` to the project page. Setting that up, and publishing a release that is already on GitHub:
[docs/modrinth/README.md](docs/modrinth/README.md).

If a run fails for a reason outside the code (a network error, a flaky runner), re-run it from the Actions tab. An
existing release for the tag gets its jar, checksum and notes replaced. A re-run builds the same commit, so if the fix
needs a new commit, move the tag to it instead (`git tag -f v… && git push -f origin v…`): pushing the moved tag
starts a new run.
