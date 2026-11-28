# M26: Weditor without an open port (relay mode)

**Status: experimental.** Shipped in 1.4.0 behind `/velocityconduit weditor relay`; since 1.4.2 `/velocityconduit weditor`
opens through the relay by default (`editor.web.mode`). Marked experimental in the command's output, the Wiki, the
README and the reference. The protocol (`vc-relay/1`) and the settings may still change.

## Goal

Open Weditor on a proxy that cannot open or forward a port (a hosting panel, a home connection behind NAT), the way
LuckPerms opens its web editor: the proxy only connects **out**, and the browser reaches it through a public relay.

Decisions taken with the owner:

- The relay is the project's own, its source in this repository (`relay/`), deployed on Cloudflare Workers. The plugin
  uses it by default; an owner can deploy their own copy and set its URL.
- The public page is a small **loader**. Weditor's real page (HTML, scripts, styles, translations, Wiki) still comes
  from the plugin, through the tunnel, so it always matches the plugin version that is running.

## What changes for an owner

```
/velocityconduit weditor relay
  -> Weditor link: https://<relay>/#r=<channel>.<key>&pair=<token>
```

The link opens the loader, which connects to the relay, fetches Weditor from the plugin and signs in with the same
one-time pairing token as a local link. Nothing listens on the proxy. `weditor stop` closes the relay session as well;
the same idle timeout applies.

## Pieces

```
browser (loader page) ── wss ──► relay (Worker + Durable Object per channel) ◄── wss ── plugin (RelayTunnel)
          │                                                                               │
          └──────────── end-to-end AES-256-GCM, key only in the link's #fragment ─────────┘
```

1. **Relay** (`relay/`, Cloudflare Worker): serves the loader page and pipes binary WebSocket frames between one host
   (the plugin) and a few clients (browser tabs) of a channel. It never sees a key and cannot read or forge a frame.
2. **Loader** (`relay/src/loader.html` and `loader.client.js`, served by the relay): reads `#r=<channel>.<key>`, opens the client socket, fetches
   `/` through the tunnel, injects Weditor's stylesheet and scripts (as blob URLs, in order) and replaces `fetch` for
   relative URLs with a tunnel call. Weditor's own code is unchanged: it only uses `fetch` with relative paths, and
   downloads through blobs.
3. **Plugin** (`web/RelayTunnel`, `web/TunnelExchange`): connects out with `java.net.http.WebSocket` (no new
   dependency), decrypts each request, runs it through the **same** `handleApi` / `handleStatic` as a local request
   (a `TunnelExchange` is an `HttpExchange`), encrypts the answer.

## Protocol

Relay frames are binary.

- Host socket `wss://<relay>/host/<channel>?token=<hostToken>`. The first host to connect claims the channel with the
  hash of its token; only that token can reconnect. Frames to the host are `[type:1][client:16][payload]`, frames from
  the host `[client:16][payload]`; type 1 = data, 2 = client joined, 3 = client left.
- Client socket `wss://<relay>/client/<channel>`. Frames are the payload alone. At most 4 clients per channel.
- Payload = `[iv:12][AES-256-GCM ciphertext]`, associated data `"vc-relay/1|" + channel + "|" + direction` (`c2h` or
  `h2c`), so a frame cannot be moved to another channel or reflected back. The plaintext is JSON:
  - request `{"t":"req","id":n,"conn":"<random per page load>","seq":n,"method","path","headers":{},"body":"<b64>"}`
  - response `{"t":"res","id":n,"status":n,"headers":{},"body":"<b64>","part":i,"last":bool}`: bodies over 256 KiB
    come in parts.
- Replay: the plugin keeps the highest `seq` per `conn` and refuses one that is not higher.
- Limits: a frame is at most 1 MiB (the platform's limit), a request body at most the web server's own limit.

## Security

- **Who can use it**: whoever has the link. The key in the fragment never reaches the relay (browsers do not send the
  fragment), and the pairing token still signs in once and expires as before. After sign-in, the session cookie, the
  CSRF token and the console apply codes work exactly as on a local link.
- **What the relay sees**: channel ids, frame sizes and timing, the client's IP. Not the content.
- **Host, Origin and CSRF checks**: a `TunnelExchange` is let through `hostAllowed` and `sameOrigin` (they guard a
  listening socket against DNS rebinding and other pages; the tunnel has neither, its frames are authenticated by the
  key). Cookie and CSRF checks stay.
- **Rate limits**: keyed `relay:<client>` instead of an IP.
- **One origin for every proxy**: all proxies on one relay share its origin, so a modified plugin's page could reach
  what other Weditor tabs keep there. That is little by design: the key and the session cookie are in the tab's own
  `sessionStorage`, `localStorage` holds only display preferences (theme, language, Explorer width), the tabs'
  `BroadcastChannel` carries only a random tab id, and the loader's CSP forbids service workers (`worker-src 'none'`).
  An owner who wants no shared origin runs their own relay.
- **Turning it off**: `editor.web.relay.enabled: false`.

## Milestones

| | Milestone | Done when | Status |
|---|---|---|---|
| M26a | Plugin side of the tunnel | `RelayCrypto`, `TunnelExchange`, dispatch through `handleApi` / `handleStatic`, `RelayTunnel` (frames, replay guard, parts, reconnect), `editor.web.relay` config, `/velocityconduit weditor relay`; `RelayTunnelCheck` proves a sealed request signs in and edits, and that tampered, replayed, reflected and foreign frames are refused | done: `RelayTunnelCheck` |
| M26b | Relay and loader | `relay/` Worker + Durable Object and the loader page; a local Node copy of the relay with the same protocol for tests | done: `relay/` |
| M26c | End to end | the real Weditor page in Chromium, through the local relay, against a plugin web server with no listener: sign-in, list, edit, save, Wiki, export; a relay that alters a frame is refused | done: `web-relay-acceptance.cjs`; also run by hand against the Worker under `wrangler dev` (`VC_RELAY_URL`) and through real Velocity 3.3.0 and 4.3.1 proxies |
| M26d | Docs and deploy | Wiki (en/vi), CONFIGURATION_REFERENCE, README, CHANGELOG; `relay/README.md` with the owner's deploy steps; the default relay URL once it is deployed | done: `DEFAULT_RELAY_URL` is `https://relay.2c2tmc.io.vn` (the project's relay, a Custom Domain on Cloudflare Workers) |
