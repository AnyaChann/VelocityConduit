# Publishing on Modrinth

VelocityConduit is published on Modrinth from GitHub: every release tag (`release.yml`) also runs
`.github/workflows/modrinth.yml`, which uploads the released jar as a Modrinth version, with the GitHub release notes as
its changelog, and copies [DESCRIPTION.md](DESCRIPTION.md) to the project page. Edit the page here, not on Modrinth:
the next release overwrites it.

## Setting it up once

1. **Create the project** on [modrinth.com](https://modrinth.com) (Create a project → Plugin), with the values below. It
   starts as a draft, visible only to you.
2. **Fill in the project settings** (below): icon, summary, categories, environment, license, links, gallery. The
   description can stay empty: step 5 fills it in.
3. **Create a personal access token** (Settings → Personal access tokens) with the scopes *Create versions*,
   *Read versions*, *Write versions*, *Read projects* and *Write projects* (*Write versions* marks each version as
   server-only). Add it to the GitHub repository as the **secret**
   `MODRINTH_TOKEN` (Settings → Secrets and variables → Actions → Secrets).
4. Add the **variable** `MODRINTH_PROJECT_ID` (same page, Variables tab): the project's ID (project settings) or its
   slug, `velocityconduit`.
5. **Publish the current release**: Actions → Modrinth → Run workflow, with the tag of the latest release (for example `v1.8.5`). It uploads that jar and the page
   text. Running it again does not upload a version twice.
6. On Modrinth, **submit the project for review**. Once approved it is public; from then on each release appears there
   by itself.

Without the secret and the variable the Modrinth step only notes that it is not set up; the GitHub release is not
affected.

## Project settings

| Field | Value |
|---|---|
| Name | Velocity Conduit |
| Slug | `velocityconduit` |
| Project type | Plugin |
| Summary | Welcomes, restart warnings, vote and rank messages and your own commands for your whole Velocity network. No plugin to write, and it tells you why something did not run. |
| Categories | Utility, Management |
| Environment | Server-side only (client: unsupported, server: required) |
| License | MIT |
| Source code | https://github.com/AnyaChann/VelocityConduit |
| Issue tracker | https://github.com/AnyaChann/VelocityConduit/issues |
| Wiki | https://wiki.2c2tmc.io.vn |
| Icon | [docs/images/logo-512.png](../images/logo-512.png) |
| Gallery | [weditor-trigger.png](../images/weditor-trigger.png) (a first-join welcome, step by step), [weditor-runs.png](../images/weditor-runs.png) (what ran, what was skipped and why), [weditor-review.png](../images/weditor-review.png) (the exact change, before it is saved), [weditor-animation.png](../images/weditor-animation.png) (a title that moves, on a game screen), [weditor-phone.png](../images/weditor-phone.png) (presets, on a phone) |

What each version gets (set by `tools/release/modrinth.py`): loader **Velocity**; environment **server only**; game versions **every Minecraft
release from 1.7.2 on**, read from Modrinth when it runs (Velocity proxies them all); version type *release*, or *beta*
for a version with a `-` (`1.7.0-beta.1`); no dependencies (VeloAuth is optional and not on Modrinth).

## The pictures

They come from a small network that really runs, not from sample data: the `pictures` scenario starts a proxy with two
servers and LuckPerms, lets players join, and photographs Weditor in both themes. Take them again when a release changes
what they show, look at each one, then copy them to `docs/images/`:

```
VC_PICTURES_DIR=<a folder> NODE_PATH=<tmp>/node-tools/node_modules \
  node tools/check/real-proxy-acceptance.cjs pictures
```

`M39bPagesCheck` keeps the numbers, preset names, plugins and pictures of the page and the README true.

## The clip

About 15 seconds, recorded in a real Minecraft client, to show what a player sees. A window of 1280 × 720, GUI scale 3,
music off, no other mods or names on the screen that should not be public.

| Seconds | On screen |
|---|---|
| 0 to 5 | Weditor: **Welcome new players**, the network's name typed in, **Save**, and the panel that says who gets it |
| 5 to 8 | Minecraft: a player who has never been there presses **Join Server** |
| 8 to 12 | the network's name unfolds in big letters, with a greeting below it and its sound |
| 12 to 15 | the message *Have fun! Questions? Ask our staff.* arrives in chat |

To record it again with the same player, run `/vc state forget <player>` first: they then count as new. Keep the clip
under 10 MB as a GIF or MP4. It goes at the top of the README and the page, above the first picture.

## The open beta

While VelocityConduit is in open beta, the repository **variable** `MODRINTH_VERSION_TYPE` is `beta`: every version
goes to Modrinth's beta channel, and running the Modrinth workflow again for a version already there moves it to
that channel too. The page ([DESCRIPTION.md](DESCRIPTION.md)) and the [README](../../README.md) say *Open beta* at the top.

To leave the beta: set `MODRINTH_VERSION_TYPE` to `release` (or delete it: then a version with a `-` is a beta and
any other a release), remove the *Open beta* lines from DESCRIPTION.md and the README, and release a version.

## Before going public

- **The relay and the Wiki are on a temporary domain** (`relay.2c2tmc.io.vn`, `wiki.2c2tmc.io.vn`). The page says so
  under *Network use*. When they move, change `WebConfig.DEFAULT_RELAY_URL`, the relay's `WIKI_URL`, and the addresses
  in DESCRIPTION.md and above, and release a version; servers still on an older one can set `editor.web.relay.url`.
- Modrinth's reviewers read the page: keep *Network use* true. The plugin connects out only to the relay while Weditor
  is open in relay mode; it has no telemetry and no update check.

## Trying it without publishing

```
TAG=<tag> JAR=<a jar> RELEASE_JSON=<gh release view <tag> --json name,body,isPrerelease> \
  DESCRIPTION=docs/modrinth/DESCRIPTION.md python3 tools/release/modrinth.py --dry-run
```

prints what would be sent. `MODRINTH_API=https://staging-api.modrinth.com/v2` sends it to Modrinth's staging site
instead, with a token and project made there.
