# VelocityConduit public Wiki

The Wiki that Weditor shows after sign-in, as a public website. `build.mjs` writes it as plain static files: no
program runs on the server, so any web server can host it. The relay's `/wiki` leads here (`WIKI_URL` in
`relay/wrangler.toml`). Design: [docs/M28_PUBLIC_WIKI_SCOPE.md](../docs/M28_PUBLIC_WIKI_SCOPE.md).

## What goes in it

| Source | In the site |
|---|---|
| `docs/wiki/index.json`, `docs/wiki/<lang>/*.md` | `wiki/…`, every page in every language |
| `src/main/resources/lang/*.yml` | `i18n/index.json`, `i18n/<lang>.json` |
| `src/main/resources/web/js/core.js`, `wire-sheet.js`, `brand.js`, `wiki.js`, `style.css` | copied unchanged: the same renderer and look as Weditor |
| helpers that `wiki.js` and the line use from other Weditor files | `js/borrowed.js`, taken by name (`BORROWED` in `build.mjs`) |
| `tools/check/fixtures/reference-catalog.json` | `data/reference.json`: the reference pages (types, events, conditions, placeholders) |
| `tools/check/fixtures/help.json` | `data/help.json`: the step-by-step page |
| `src/index.html`, `src/public-wiki.js`, `src/_headers` | the page, its shell (language, theme, address, where the line goes) and its security headers |

The two fixtures are exported by `M17ReferenceCheck` from the plugin itself, and the checks fail when they are stale
(`VC_UPDATE_FIXTURES=1` refreshes them), so the site always describes the code it was built from. The footer names
that version.

## Build

Node.js 18 or newer, no packages:

```bash
node wiki-site/build.mjs            # writes wiki-site/dist/
node wiki-site/build.mjs /some/dir  # or anywhere else
```

`tools/check/wiki-site-acceptance.cjs` builds it, opens it in Chromium and checks it (run.sh and run.ps1 run it).

## Addresses

The site must be served from the root of its host (`https://wiki.example.org/`, not `/docs/`).

| Address | Opens |
|---|---|
| `/` | the overview, in the reader's language (or the one they chose before) |
| `/#<page>` | a page, for example `/#chains` |
| `/#<page>/<anchor>` | a section or a reference entry, for example `/#action-types/run-trigger` |
| `/?lang=vi#<page>` | a page in a language |

On the relay: `/wiki`, `/wiki/<page>` and `/wiki/<lang>/<page>` redirect to these.

## Deploy on Cloudflare (now)

The project's Wiki is `https://wiki.2c2tmc.io.vn` (temporary domain). `wrangler.toml` makes it a Worker with static
assets only: Cloudflare serves the files and runs no script.

### From the repository (Workers Builds)

1. Cloudflare dashboard → **Workers & Pages** → **Create** → **Import a repository** → this repository.
2. Settings:

   | Setting | Value |
   |---|---|
   | Project name | `velocityconduit-wiki` (the `name` in `wrangler.toml`) |
   | Production branch | `master` |
   | Root directory | `wiki-site` |
   | Build command | *(empty)* |
   | Deploy command | `npx wrangler deploy` |

   `wrangler deploy` builds the site itself first (`[build]` in `wrangler.toml`), so the build command may stay empty.

3. **Settings → Build → Build watch paths**, include: `wiki-site/*`, `docs/wiki/*`, `src/main/resources/lang/*`,
   `src/main/resources/web/*`, `tools/check/fixtures/*`, `src/main/java/com/bachcter/velocityconduit/VelocityConduit.java`.
4. Check it: open `https://wiki.2c2tmc.io.vn/`, then `https://relay.2c2tmc.io.vn/wiki`, which should land there.

The build reads files outside `wiki-site/` (`docs/`, `src/`, `tools/check/fixtures/`); Workers Builds clones the whole
repository, so they are there.

### From your computer

```bash
cd wiki-site
npm install
npx wrangler login
npm run deploy        # wrangler deploy: runs node build.mjs, then uploads dist/
```

## Host it yourself (later)

Copy `dist/` to the server and serve it as a static site. Send the headers of `dist/_headers` with every file (Cloudflare
reads that file; other servers need them in their own configuration). nginx:

```nginx
server {
    listen 443 ssl;
    server_name wiki.example.org;
    root /srv/velocityconduit-wiki;   # the contents of dist/
    index index.html;

    add_header Content-Security-Policy "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'" always;
    add_header X-Content-Type-Options nosniff always;
    add_header X-Frame-Options DENY always;
    add_header Referrer-Policy no-referrer always;
    add_header Permissions-Policy "camera=(), microphone=(), geolocation=(), usb=(), payment=(), interest-cohort=()" always;
    add_header Cross-Origin-Opener-Policy same-origin always;
    add_header Cross-Origin-Resource-Policy same-origin always;
    add_header Strict-Transport-Security "max-age=31536000" always;

    types { text/markdown md; application/json json; }
    location = /_headers { return 404; }
    location / { try_files $uri =404; }
}
```

Then set the relay's `WIKI_URL` to the new address (`relay/wrangler.toml` on Cloudflare, or the `WIKI_URL`
environment variable of a self-hosted relay).

## Changing the domain

1. `wiki-site/wrangler.toml`: the host name in `routes`.
2. `relay/wrangler.toml`: `WIKI_URL`.

Nothing else names it.
