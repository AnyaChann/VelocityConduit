# Contributing

## Requirements

JDK 17+ and Maven 3.9+ (see [README](README.md#for-developers)).

## Build and test

```bash
mvn clean package
```

Before opening a pull request, run the full regression suite:

```bash
tools/check/run.sh      # Linux/macOS
powershell -File tools/check/run.ps1   # Windows
```

CI runs the same suite on every push to `master` and every pull request (`.github/workflows/checks.yml`).

## Adding a command type, action, condition or trigger event

See [Extending VelocityConduit](docs/EXTENDING.md) for the registry-based checklist and which check proves each change.

## Pull requests

- Keep changes focused; split unrelated fixes into separate PRs.
- Describe what changed and why in the PR description.
- Make sure the regression suite passes before requesting review.

## Releasing

Releases are published by `.github/workflows/release.yml` when a version tag is pushed. On `master`:

1. Set the new version in all three places:
   - `<version>` in `pom.xml`
   - `VERSION` in `src/main/java/com/bachcter/velocityconduit/VelocityConduit.java` (`@Plugin` reads it)
   - "Current pre-release" and the jar name in `README.md`
2. Add a section to the top of `CHANGELOG.md`: `## 1.2.0-beta.10 — Short title (Pre-release, YYYY-MM-DD)`. Its text
   becomes the release notes, and its title (without the part in parentheses) becomes the release name.
3. Commit, then tag and push:

   ```bash
   git tag v1.2.0-beta.10
   git push origin master v1.2.0-beta.10
   ```

The workflow first checks that the tag matches `pom.xml`, `VERSION` and a `CHANGELOG.md` section, and stops within
seconds if one of them doesn't. Then it runs the whole regression suite (`checks.yml`). If the suite passes, it builds
the jar and publishes it with a `.sha256` checksum. A version with a `-` (`-beta.N`, `-rc.N`) is published as a
pre-release.

If a run fails for a reason outside the code (a network error, a flaky runner), re-run it from the Actions tab. An
existing release for the tag gets its jar, checksum and notes replaced. A re-run builds the same commit, so if the fix
needs a new commit, move the tag to it instead (`git tag -f v… && git push -f origin v…`): pushing the moved tag
starts a new run.
