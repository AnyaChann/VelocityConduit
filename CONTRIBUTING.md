# Contributing

## Requirements

JDK 17+ and Maven 3.9+ (see [README](README.md#quick-start)).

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
