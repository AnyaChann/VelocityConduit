# M15d.6 — Short Sign-in Code: Design Note and Security Review

**Status:** Design, implemented (verified by `M15d6Check`, jsdom and Chromium against the mock server; not on a real proxy).
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), M15d item 6, deferred by decision 7 "pending a security review". This note is that review; the owner then asked for the item to be built.
**Audience:** Developer, QA, Tech Lead, whoever signs off on security.

## 1. The problem

The link printed by `weditor` carries a 256-bit token. It cannot be typed. When the console is on the server and the browser is on another device, the admin has to copy a 43-character token across. A short code that can be read off a screen and typed fixes that, at the price of far less randomness.

## 2. Design

- **Opt-in.** `editor.web.short-code: false` by default. With it off, `weditor code` says which setting to change, no code can be minted and a `shortCode` sent to the sign-in route is refused with the same generic 401 as a bad link.
- **Command.** `/velocityconduit weditor code` (same permission as `start`: edit rights or the console). It starts the listener if needed and prints `Sign-in code: K7M2-QX9R`, the address to open (no token in it), how long it lasts and the guess limit. Players get `[Copy code]`. The code is not logged and appears in no response body.
- **Code.** 8 symbols from a 30-symbol alphabet (`23456789ABCDEFGHJKMNPQRSTVWXYZ`: no 0/O, 1/I/L or U), drawn with `SecureRandom.nextInt(30)` (uniform, no modulo bias): 8 × log2 30 ≈ **39.3 bits**. Typed case-insensitively, spaces and hyphens ignored.
- **Redeem.** `POST /api/session/redeem` accepts `{"shortCode": "..."}` besides `{"pairingToken": "..."}`. Single use; the answer for any failure is the same generic 401 a bad link gets.
- **Page.** The sign-in form (first visit and the reconnect form) recognises a code and sends it as `shortCode`; anything else is treated as a link or token as before.

## 3. Security review

| Risk | Control | Residual |
|---|---|---|
| **Online guessing.** 39 bits is guessable by brute force if unlimited. | A wrong attempt counts whoever sends it. The **5th wrong attempt while codes are outstanding revokes every outstanding code** (logged as a warning, without any code). The counter restarts on each minted code. So one minted code faces at most 5 guesses out of 30⁸ ≈ 6.6 × 10¹¹: chance **< 1 in 10¹⁰** (tested). Per client, 5 short-code attempts a minute on top of the 10 a minute for all redeems. | The count is global, not per source: anyone who can reach the listener can burn a code (denial of service, repaired by running `weditor code` again). A burn also stops a legitimate admin's code. Accepted: the listener is already reachable only where the operator allows it. |
| **Offline guessing / brute force from a leaked value.** | Nothing derived from a code is stored; codes live in memory only; there is nothing to attack offline. | None. |
| **Window of exposure.** | Lifetime = min(`pairing-ttl`, **2 minutes**). One outstanding code per actor (a new one replaces the old); at most 3 outstanding at once, oldest dropped. Revoked with everything else when the listener stops. | A code read over a shoulder in 2 minutes. Shown only to whoever asked. |
| **Enumeration / oracle.** | Wrong, used, expired, burned, disabled-feature: one identical 401 body. The comparison visits every outstanding code with `MessageDigest.isEqual`. No count of outstanding codes is exposed. | The rate-limit status (429) tells a guesser they are throttled; that is already true for links. |
| **Rate-limit key.** | Same `rateLimitKey` as the link route (`trusted-proxies` aware). | Behind a reverse proxy with an empty `trusted-proxies`, every visitor shares one bucket (the existing `weditor check` hint says so). The global burn does not depend on the key. |
| **Reuse as a link or token, and the reverse.** | Separate stores; a code is not a pairing token and a token is not a code (tested). | None. |
| **Chat exposure.** | The command prints the code only to its caller. The console prints plain text. | Players' chat is visible to the player only; proxy logs of chat are outside the plugin's control. |
| **Weaker than a link by design.** | Off by default, documented, the wiki and config comment state 39 bits vs 256. | The operator accepts it by turning it on. |

Recommendation recorded: keep it off unless the "console here, browser elsewhere" case really occurs; prefer an https `public-base-url`.

## 4. Tests

`M15d6Check`: alphabet, format and spread of 2,000 codes; single use, case and separators; expiry (2 min cap, shorter `pairing-ttl` wins), replacement, the outstanding cap; the burn after 5 wrong guesses and a guesser who is cut off; nothing counted without an outstanding code; revocation; config default and parsing; HTTP (switch off, success, replay equals bad-link answer, no code in bodies or logs, burn logged, own rate limit); the command (switch off, permission, player button, console plain, address without token, real sign-in with the printed code). jsdom and Chromium cover the page side.
