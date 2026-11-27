# VelocityConduit relay

The relay lets `/velocityconduit weditor relay` open Weditor on a proxy that has no port open: the plugin connects out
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
| `src/channel-core.js` | the framing and limits, shared with the local copy |
| `src/loader.html`, `src/loader.client.js` | the page the link opens; it loads Weditor from the plugin through the channel |
| `test/local-relay.mjs` | the same relay on Node, for `tools/check/web-relay-acceptance.cjs` |
| `wrangler.toml` | the Worker's settings |

## Deploy

You need a Cloudflare account and Node.js 18 or newer.

```bash
cd relay
npx wrangler login
npx wrangler deploy
```

`wrangler deploy` prints the address, for example `https://velocityconduit-relay.<your-subdomain>.workers.dev`.
Check it with `curl https://<that address>/health` (it answers `ok`), then either:

- set it on one proxy, under `editor.web` in `config.yaml`:
  ```yaml
  relay:
    url: "https://velocityconduit-relay.<your-subdomain>.workers.dev"
  ```
  and run `/velocityconduit reload`; or
- make it the default for everyone: `DEFAULT_RELAY_URL` in
  `src/main/java/com/bachcter/velocityconduit/web/WebConfig.java`.

A custom domain works too: add a route in the Cloudflare dashboard (Workers → your Worker → Settings → Domains &
Routes), then use that `https://` address.

## Limits

| Limit | Value | Where |
|---|---|---|
| frame size | 1 MiB | the platform; the plugin splits larger answers |
| browser tabs per channel | 4 | `MAX_CLIENTS` |
| frames per tab | 300 per 10 s | `CLIENT_FRAMES_PER_WINDOW` |
| channel lifetime | 24 h after the plugin claimed it | `CHANNEL_LIFETIME_MS` |

A channel belongs to the plugin that opened it: the plugin sends a random token on its first connection and the relay
keeps only its SHA-256, so nobody else can take the channel over or listen as the plugin.

## What the relay sees

Channel ids, the size and timing of frames, and the IP addresses of the proxy and the browser. Not the page, not a
request, not a token or a cookie. The loader page is served with a strict Content Security Policy and loads nothing
from anywhere else.

## Run it locally

```bash
NODE_PATH=<a folder with the ws package> node relay/test/local-relay.mjs 8787
```

Then set `relay.url: "http://127.0.0.1:8787"` (plain http is accepted only for this machine) and run
`/velocityconduit weditor relay`.
