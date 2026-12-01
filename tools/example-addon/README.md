# ConduitExample: a plugin that uses VelocityConduit's API

A small Velocity plugin that adds to VelocityConduit (M32): an action, an event, a placeholder and a condition. The
guide is [docs/API.md](../../docs/API.md); this is the code it describes.

| It adds | Written as |
|---|---|
| an action that greets the player and counts it (privileged, like every action from another plugin) | `- type: conduit_example_greet` with `text:` |
| the event it fires after each greeting | `on: conduit_example_greeted`, value `%conduit_example_greeting%` |
| a placeholder | `%conduit_example_greetings%` |
| a condition | `- conduit_example_greeted_before: true` or `false` |

`ConduitExample` (the main class) never names the API; `ConduitHook` does, and is only loaded when VelocityConduit is
installed, so the plugin also runs without it.

## Build

```bash
mvn package
```

This reads the API from JitPack (`com.github.AnyaChann:VelocityConduit`, classifier `api`, a release tag from
`v1.7.0` on). To build against a VelocityConduit you built yourself, install its API jar under the same coordinates
first:

```bash
mvn -f ../../pom.xml package
mvn install:install-file -Dfile=../../target/velocity-conduit-<version>-api.jar \
  -DgroupId=com.github.AnyaChann -DartifactId=VelocityConduit -Dversion=v1.7.0 -Dclassifier=api -Dpackaging=jar
```

## Try it on a proxy

1. Put `target/conduit-example-1.0.0.jar` and VelocityConduit in the proxy's `plugins` folder and start it. The
   console says `ConduitExample <version>: active` under *Integrations*, and later
   `VelocityConduit … is ready with N triggers`.
2. Add the triggers from `ConduitHook`'s Javadoc to `plugins/velocityconduit/triggers/`, then
   `/velocityconduit reload` (saving them from Weditor asks for the console confirmation: the action is privileged).
3. Join: you are greeted once, then told how many times. `/velocityconduit history` shows both triggers.
4. `integrations.conduit_example: off` in `config.yaml` and a restart: the triggers still load, but `welcome` is
   skipped (a condition from a plugin that is off is not met), the placeholder is empty, and the greet action, used
   anywhere else, fails with "ConduitExample is not active" (which `on_failure` can show).

The regression suite compiles this code against the API jar alone and runs it with the plugin (`M32eCheck`).
`tools/check/real-proxy-acceptance.cjs` does the steps above on a real Velocity with a bot player (see
[Contributing](../../CONTRIBUTING.md#changing-the-public-api)).
