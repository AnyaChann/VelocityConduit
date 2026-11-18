# Connecting and staying connected

## Open the editor

1. In the proxy console or in chat, run `/velocityconduit weditor start` (or `/vc weditor start`). It needs `editor.web.enabled: true` and the edit permission; the console always qualifies.
2. Open the one-time link it prints. Players get a **Copy link** button, and the line says how long the link lasts. A link works once.
3. Stop it with `/velocityconduit weditor stop`; that revokes every session and code.

## When the session is about to end

A session ends after 30 idle minutes, or at the 8-hour sign-in limit; the listener closes after 30 minutes without browser activity. A small clock next to the language picker always shows how long is left if you do nothing: it turns amber in the last two minutes and red in the last half minute, and the **+** button beside it adds 15 minutes to the session and to the time before the web editor closes itself (press again to add more, up to one hour ahead). At the 8-hour limit it cannot be extended, so there is no **+** and a banner offers **Sign in again** instead. Any use of the page renews the time. A tab that is hidden does not keep the listener alive; the clock catches up when you return.

When it has ended, the page shows the command to run with a **Copy** button and a box that takes the printed link (or just the token). Paste it and you are signed in again in the same tab, back where you were. Opening the link in a new tab starts at the Commands list instead.

## Nothing is lost on a reload

Weditor remembers where you were (list, open action, folds, collapsed files). Text you typed but did not save is kept in this tab and offered back with **Restore** / **Discard**; see [Commands and Triggers](editor). If the server is briefly unreachable the page retries by itself (2, 4, 8, 15, then 30 seconds, twelve attempts) and continues into the saved workspace. After the last attempt it asks for a new link. A draft lives in the server's memory: stopping and starting the listener keeps it, but it is lost after 10 minutes without activity, when the player disconnects, and when the proxy restarts — unless the administrator turned on the draft journal (`editor.drafts.journal: true`), which keeps open drafts in `.editor-drafts/` so they come back after a restart. A restored draft is an ordinary pending draft: Weditor says so, you review it, and it is refused if the file changed meanwhile. While you are using the page (it is visible and you have moved or typed in the last minute) your own draft is kept alive; a hidden or abandoned tab keeps nothing alive. After you sign in again the page tells you the draft is still open and how many minutes it has left.

If you applied a draft that needs the console (a privileged action or a built-in file) and reload the page before running the command, the page shows the same command again and notices when the console confirms it.

If Weditor is open in a second tab of the same browser, both tabs show a note: they share one draft, so a change saved in one can conflict with the other. Nothing is synchronised; use one tab for editing.

## Signing in with a short code

If the administrator set `editor.web.short-code: true`, `/velocityconduit weditor code` prints a code such as `K7M2-QX9R` instead of a link. Open the address it shows on any device and type the code in the sign-in box (the same box that takes a pasted link). The code works once and expires in at most 2 minutes. A code has far fewer possible values than a link, so after 5 wrong codes every outstanding code is revoked and you run the command again. Prefer the link unless you really cannot copy it.

## When it will not start or will not open

A failed start says why and which setting to change:

| Reason | Fix |
|---|---|
| feature off | set `editor.web.enabled: true` and reload |
| a remote bind without an https `public-base-url` | set that URL or bind to loopback |
| port already in use | stop the other program or change `editor.web.port` |
| not allowed to listen | use a port above 1024 or another address |
| address not on this machine | fix `editor.web.bind` |

There is no automatic port change: a moving port breaks bookmarks and firewall rules.

Run `/velocityconduit weditor check` (players also get a **Check** button on `status`). It lists the connection settings, explains known bad combinations and tests that the listener answers. It prints no token and is available only to someone allowed to open the listener. Typical hints:

- a LAN or wildcard bind with `allow-lan-http: false`: a browser on `http://<ip>` is refused; open the public URL or opt in on a trusted LAN;
- a loopback bind with a `public-base-url`: reachable only through a reverse proxy on this machine;
- an https `public-base-url` with empty `trusted-proxies`: every visitor shares one rate-limit bucket;
- https means a `Secure` cookie: open it over https.

## Related

- [Overview and getting started](overview)
- [Backups and recovery](backups)
