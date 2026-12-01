# M33 — Acceptance record

What scripts proved, what a person tested, and what is still open, kept apart ([M33 scope](M33_PLUGIN_INTEGRATIONS_SCOPE.md)
section 9). Nothing is listed as tested by a person unless one did.

## M33a — VeloAuth as published

**Automated, no proxy:** `M33aCheck` (22 checks) with fake VeloAuth builds; `M16aCheck` (the fork's event path);
`M5Runtime` (once per visit per source).

**Real proxy, by script** (`tools/check/real-proxy-acceptance.cjs veloauth`), 2026-12-01: 20 checks passed.

- **Setup:** VeloAuth 1.6.3 from Modrinth (sha512 verified), Velocity 4.3.1 build 45, VelocityConduit 1.7.1 with M33a.
  VeloAuth's default `external` auth server `limbo` and the backends `lobby` and `survival` are NanoLimbo instances.
  VeloAuth's premium lookups are switched off for the test.
- **Start-up:** `[OK] VeloAuth 1.6.3: active, through its auth server: …`; `integrations info veloauth` says the same.
- **Never logs in:** a bot that never logs in stays on the auth server, and `veloauth_auth_success` does not run.
- **`/register`:** VeloAuth moves the bot to `lobby`, and the trigger runs once with `%auth_method%` `offline`.
- **Next visit:** VeloAuth asks for `/login` again (it keeps no session across a disconnect), and the trigger runs once
  with `offline`.
- **Same visit, second server:** the console moves the bot to `survival`, and the trigger does not run again.
- **History and errors:** `/velocityconduit history` shows one run per visit, and nothing is logged about asking
  VeloAuth.

Learned on the way:
- VeloAuth denies a logged-in player who tries to go back to the auth server, so there is no second arrival from it.
- VeloAuth's `/logout` disconnects the player.

**By a person: not yet.**

**Still open:**
- **`embedded` auth server.** It is registered with the proxy like any server and recognised by the same
  `isAuthServer`, but has not been run: it downloads its runtime on first start.
- **`premium`.** Needs an online-mode proxy and a real Mojang account, with and without `premium.bypass-auth-server`.
- **`bedrock`.** Needs Floodgate, Geyser and a Bedrock client.
- **A Velocity older than 4.3.1.** VeloAuth itself now asks for 4.3.1.
