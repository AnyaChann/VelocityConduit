# VelocityConduit relay

The relay lets `/velocityconduit weditor` open Weditor on a proxy that has no port open: the plugin connects out
to the relay, the browser opens the relay's page, and the relay passes frames between them. It cannot read or change
them: they are encrypted end to end with a key that only the link's `#fragment` carries. Design and protocol:
[docs/M26_RELAY_MODE_SCOPE.md](../docs/M26_RELAY_MODE_SCOPE.md).

It runs on Cloudflare Workers with one Durable Object per channel. The Workers free plan is enough for a normal
community: an idle channel costs nothing while it waits (WebSocket hibernation), and a Weditor session is a few hundred
small frames.

## Files

| File | What it is |
|---|---|
| `src/worker.js` | the Worker (loader page, routing) and the `Channel` Durable Object |
| `src/channel-core.js` | the framing, the limits and the `/wiki` rule, shared with the local copy |
| `src/loader.html`, `src/loader.client.js` | the page the link opens; it loads Weditor from the plugin through the channel, and links to the Wiki when there is nothing to load |
| `test/local-relay.mjs` | the same relay on Node, for `tools/check/web-relay-acceptance.cjs` |
| `wrangler.toml` | the Worker's settings, with the project's host name |
| `package.json` | pins the `wrangler` version the deploy uses |

## Deploy

The project's relay is `https://relay.2c2tmc.io.vn`, the plugin's default (`DEFAULT_RELAY_URL` in
`src/main/java/com/bachcter/velocityconduit/web/WebConfig.java`). `wrangler.toml` holds that host name as a Custom
Domain (`routes`), so every deploy keeps it; its zone must be in the same Cloudflare account.

### From the repository (Workers Builds)

Cloudflare builds and deploys the relay on every push that touches `relay/`:

1. Cloudflare dashboard → **Workers & Pages** → **Create** → **Import a repository** → GitHub (allow the Cloudflare
   app on this repository; a private repository works) → choose the repository.
2. Settings:

   | Setting | Value |
   |---|---|
   | Project name | `velocityconduit-relay` (the `name` in `wrangler.toml`) |
   | Production branch | `master` |
   | Root directory | `relay` |
   | Build command | *(empty)* |
   | Deploy command | `npx wrangler deploy` |

3. After the first build, under the Worker's **Settings → Build → Build watch paths**, include only `relay/*`, so a
   change elsewhere in the repository does not redeploy the relay.
4. Check it: `curl https://relay.2c2tmc.io.vn/health` answers `ok`.

If the host name already has a DNS record (for example an old `A` or `CNAME`), the first deploy says so: delete that
record in the zone's **DNS** tab and run the build again.

### From your computer

You need Node.js 18 or newer.

```bash
cd relay
npm install
npx wrangler login
npx wrangler deploy
```

`npm run check` builds without deploying (`wrangler deploy --dry-run`).

### Your own copy

Change the host name in `routes` in `wrangler.toml` to one of yours (or remove `routes` to use
`https://velocityconduit-relay.<your-subdomain>.workers.dev`), deploy, then point your proxies at it, under `editor.web`
in `config.yaml`:

```yaml
relay:
  url: "https://relay.your-domain.example"
```

and run `/velocityconduit reload`.

## Limits

| Limit | Value | Where |
|---|---|---|
| frame size | 1 MiB | the platform; the plugin splits larger answers |
| browser tabs per channel | 4 | `MAX_CLIENTS` |
| frames per tab | 300 per 10 s | `CLIENT_FRAMES_PER_WINDOW` |
| channel lifetime | 24 h after the plugin claimed it | `CHANNEL_LIFETIME_MS` |

A channel belongs to the plugin that opened it: the plugin sends a random token on its first connection and the relay
keeps only its SHA-256, so nobody else can take the channel over or listen as the plugin.

## The Wiki: /wiki

The relay leads to the public Wiki (M28, [wiki-site/](../wiki-site/README.md)); the Wiki is its own site, never served
from the relay's origin, whose page holds the end-to-end key.

| Request | Answer |
|---|---|
| `/wiki` | `302` to `WIKI_URL` |
| `/wiki/<page>` | `302` to `WIKI_URL#<page>` |
| `/wiki/<lang>/<page>` | `302` to `WIKI_URL?lang=<lang>#<page>` |
| anything else under `/wiki/`, or no valid `WIKI_URL` | `404` |

`WIKI_URL` is a `[vars]` entry in `wrangler.toml` on Cloudflare, and the `WIKI_URL` environment variable for the local
relay. It must be an `https://` address (plain `http://` only for `localhost` and `127.0.0.1`). The relay's own page (a
tab opened without a link, or a link that could not be loaded) shows a link to `/wiki`.

## What the relay sees

Channel ids, the size and timing of frames, and the IP addresses of the proxy and the browser. Not the page, not a
request, not a token or a cookie. The loader page is served with a strict Content Security Policy and loads nothing
from anywhere else.

## Run it locally

```bash
NODE_PATH=<a folder with the ws package> node relay/test/local-relay.mjs 8787
```

Then set `relay.url: "http://127.0.0.1:8787"` (plain http is accepted only for this machine) and run
`/velocityconduit weditor`. `WIKI_URL=https://… node relay/test/local-relay.mjs 8787` also gives it a `/wiki`.
