# Connecting and staying connected

## Open the editor

1. In the proxy console or in chat, run `/velocityconduit weditor` (or `/vc weditor`). It needs `editor.web.enabled: true` and the edit permission; the console always qualifies. By default it opens Weditor [through the relay](#without-a-port-the-relay), with no port open on the proxy; `/velocityconduit weditor mode local` opens the listener on this machine instead (see below). `editor.web.mode` sets which way plain `weditor` uses, and `weditor mode` shows it.
2. Open the one-time link it prints. Players get a **Copy link** button, and the line says how long the link lasts. A link works once.
3. Stop it with `/velocityconduit weditor stop`; that revokes every session and code.

## When the session is about to end

A session ends after 30 idle minutes, or at the 8-hour sign-in limit; the listener closes after 30 minutes without browser activity. A clock in the top bar always shows how long is left if you do nothing: it turns amber in the last two minutes and red in the last half minute, together with the line that runs from it through the page. A press on it adds 15 minutes to the session and to the time before the web editor closes itself (press again to add more, up to one hour ahead). At the 8-hour limit it cannot be extended, so there is no **+** and a banner offers **Sign in again** instead. Whatever you do on the page renews the time, moving the mouse too. A page that is only open does not, and neither does a hidden tab; the clock catches up when you return. While a code waits for the console, the page keeps the session until the code is used or runs out.

When the time is over, the page says so by itself and shows the command to run with a **Copy** button and a box that takes the printed link (or just the token). Paste it and you are signed in again in the same tab, back where you were. Opening the link in a new tab starts at the [Overview](editor#overview) instead.

## Your session

Press the round picture at the top right to see your session. It has the first letter of your name, and a dot: green when you may edit, grey when you may only look.

| Row | Shows |
|---|---|
| your name | the player, with their UUID, or **Console** when the link came from the proxy console |
| **Permissions** | view, edit, privileged actions |
| **Connection** | through the relay (its address, encrypted end to end), or straight to this proxy (its address) |
| **Signed in** | when, and how long ago |
| **Ends** | how long is left without use; any use renews it |
| **Limit** | 8 hours after sign-in, and how long is left |

**+15 minutes** extends the session, like a press on the clock. **Sign out** ends it at once.

## Nothing is lost on a reload

Weditor remembers where you were (list, open action, folds, collapsed files). Text you typed but did not save is kept in this tab and offered back with **Restore** / **Discard**; see [Commands and Triggers](editor). If the server is briefly unreachable the page retries by itself (2, 4, 8, 15, then 30 seconds, twelve attempts) and continues into the saved workspace. After the last attempt it asks for a new link. A draft lives in the server's memory: stopping and starting the listener keeps it, but it is lost after 10 minutes without activity, when the player disconnects, and when the proxy restarts — unless the administrator turned on the draft journal (`editor.drafts.journal: true`), which keeps open drafts on disk so they come back after a restart. A restored draft is an ordinary pending draft: Weditor says so, you review it, and it is refused if the file changed meanwhile. While you are using the page (you move the mouse, press or type) your own draft is kept alive; a hidden or abandoned tab keeps nothing alive. After you sign in again the page tells you the draft is still open and how many minutes it has left.

If you saved a draft that needs the console (one with console or backend actions) and reload the page before running the command, the page shows the same command again and notices when the console confirms it.

If Weditor is open in a second tab of the same browser, both tabs show a note: they share the same drafts, so a change saved in one can conflict with the other. Nothing is synchronised; use one tab for editing.

## Opening it from another machine

The local way (`weditor mode local`, or `editor.web.mode: local`) listens only on the proxy's own machine by default. Pick the line that matches where the proxy runs:

| Where the proxy runs | What to do |
|---|---|
| your own computer | nothing: open the printed link |
| anywhere you cannot open or forward a port (a hosting panel, a home connection) | `/velocityconduit weditor`, the default: see [Without a port](#without-a-port-the-relay) below |
| a VPS or dedicated server you reach over SSH | `ssh -L 38123:127.0.0.1:38123 you@server`, then open the link on your computer. Any free local port works (`-L 8080:127.0.0.1:38123`, then use `localhost:8080` in the link) |
| Docker you run yourself | `bind: auto` already listens inside the container; publish the port to the host's loopback (`-p 127.0.0.1:38123:38123`, or another host port) and open the link on the host, or through SSH as above |
| a home or office network, or a VPN (Tailscale, ZeroTier, WireGuard) | `bind: 0.0.0.0` and `allow-lan-http: true`. The link uses this machine's private address. For a name such as `mypc.local` or a MagicDNS name, list it in `lan-hosts` |
| a hosting panel (Pterodactyl, Pelican and the like) | keep `bind: auto` (or set `0.0.0.0`), set `port` to a port the panel gives you, `public-base-url` to `http://IP:PORT` with the server's IP and that port, and `allow-insecure-http: true` |
| a domain with HTTPS (nginx, Caddy, Cloudflare Tunnel) | a reverse proxy to `127.0.0.1:38123` and `public-base-url: https://your.domain`; list the proxy in `trusted-proxies` |

All of these are under `editor.web` in `config.yaml`; run `/velocityconduit reload` after a change.

The LAN and hosting panel lines use plain http, so the link, the session and your edits are **not encrypted**. Weditor then shows **Not encrypted** in its top bar, and the console and `weditor check` say so too. On your own LAN or VPN that is usually fine. On a hosting panel it crosses the Internet: stop the editor with `/velocityconduit weditor stop` when you are done, and use a domain with HTTPS when you can. The LAN line accepts only private addresses (`192.168.x`, `10.x`, `172.16-31.x`, `100.64-127.x`), never the server's public address.

## Without a port: the relay

**Experimental.** It works, but it is new: if something goes wrong, use one of the ways above and [report it](https://github.com/AnyaChann/VelocityConduit/issues).

`/velocityconduit weditor` (or `weditor mode relay` when `editor.web.mode` is `local`) opens Weditor with nothing listening on the proxy, the way LuckPerms opens its editor. The proxy connects **out** to a relay, and the link it prints opens the relay's page, which reaches the proxy through that connection. It needs the same permission as `weditor start`.

- **Private**: the page and every change are encrypted end to end. The key is in the link after `#`, a part of the address the browser never sends to the relay, so the relay only passes along data it cannot read or change. Treat the link like a local one: it signs in once and expires the same way.
- **Same Weditor**: the page itself still comes from your proxy, so it always matches the plugin version you run. Sign-in, the session clock, drafts and console confirmations work as on a local link.
- **This tab**: a reload keeps you signed in; another tab or browser needs a new link.
- **Stopping**: `/velocityconduit weditor stop`, or the idle timeout, closes the relay connection too. `weditor status` shows `relay=` and `listener=`.
- **If the relay is gone**: only this way of opening Weditor stops. Your commands and triggers never use the relay, and `/velocityconduit weditor mode local`, the chat editor and the YAML files keep working. Anyone can run [a relay of their own](https://github.com/AnyaChann/VelocityConduit/blob/master/relay/README.md#your-own-copy).

The relay is set under `editor.web.relay` in `config.yaml`: `enabled` (on by default) and `url` (empty for the project's relay, or the address of your own copy). A failed start names the setting to change.

## Signing in with a short code

If the administrator set `editor.web.short-code: true`, `/velocityconduit weditor code` prints a code such as `K7M2-QX9R` instead of a link. Open the address it shows on any device and type the code in the sign-in box (the same box that takes a pasted link). The code works once and expires in at most 2 minutes. A code has far fewer possible values than a link, so after 5 wrong codes every outstanding code is revoked and you run the command again. Prefer the link unless you really cannot copy it.

## When it will not start or will not open

A failed start says why and which setting to change:

| Reason | Fix |
|---|---|
| feature off | set `editor.web.enabled: true` and reload |
| a remote bind with no way in | an https `public-base-url`, `allow-lan-http: true` on a trusted LAN or VPN, or `allow-insecure-http: true` on a hosting panel (see above) |
| port already in use | stop the other program or change `editor.web.port` |
| not allowed to listen | use a port above 1024 or another address |
| address not on this machine | fix `editor.web.bind` |
| relay turned off, or no relay set | `editor.web.relay.enabled: true`, and a `url` if the project's relay is not set |
| the relay did not answer | check that the proxy can reach the relay's address (an outgoing firewall), then try again; `weditor mode local` opens the listener meanwhile |

There is no automatic port change: a moving port breaks bookmarks and firewall rules.

Run `/velocityconduit weditor check` (players also get a **Check** button on `status`). It lists the connection settings, explains known bad combinations and tests that the listener answers. It prints no token and is available only to someone allowed to open the listener. Typical hints:

- a LAN or wildcard bind with `allow-lan-http: false`: a browser on `http://<ip>` is refused; open the public URL or opt in on a trusted LAN;
- in a container without a public URL: the hosting panel steps above;
- plain http to another machine: a warning that the connection is not encrypted;
- a loopback bind with a `public-base-url`: reachable only through a reverse proxy on this machine;
- an https `public-base-url` with empty `trusted-proxies`: every visitor shares one rate-limit bucket;
- https means a `Secure` cookie: open it over https.

## Related

- [First steps](overview)
- [Backups and recovery](backups)
