# M16 acceptance record

Automated results and real-proxy / real-browser results are kept apart, as in [M15_ACCEPTANCE.md](M15_ACCEPTANCE.md). Nothing is called validated on a real proxy unless it was.

## Automated (development container)

| Part | Check | Result |
|---|---|---|
| M16a manager, VeloAuth migration | `M16aCheck` (36), `M5Check` (37), `M5Runtime` (48) | pass |
| M16b settings, isolation, command, dependency warnings | `M16bCheck` (32), `M5Runtime` | pass |
| M16c placeholder registry, contributions | `M16cGoldenCheck` (9, written before the refactor and unchanged), `M16cCheck` (27) | pass |
| M16d.1 proxy facts | `M16dCheck` (22) | pass |
| Load warnings for conditions and placeholders of an inactive integration | `M16DependencyCheck` (18, load and draft validation) | pass |
| VeloAuth's vocabulary declared by its integration; production set equals the full set | `M16VocabularyCheck` (13) | pass |
| M16f Weditor section, badges, start-up lines, Wiki | `web-m16-acceptance.cjs` (17, Chromium against the dev mock server), `M13I18nWikiCheck` (language and Wiki parity) | pass |
| Whole regression set | every check in `tools/check/run.sh` plus the M13F set, runtime M1-M7 on Adventure 4.26.1, `web-m15-acceptance.cjs` | pass |

Not run here: Adventure 5.2.0 runtime (the helper download was refused), jsdom suite and axe-core scans (not installed), a real Velocity proxy.

## To do on a real proxy (owner)

VeloAuth has been installed in every real-proxy test since M7 with no reported problems (owner report, no scenario matrix). Compare the same setup before and after M16 and record the result here.

- [ ] Start with VeloAuth installed: the start-up log shows `Velocity <version>: active` and `VeloAuth <version>: active`; `/velocityconduit integrations` agrees.
- [ ] Log in: `auth_success` triggers run as before, with the right `%auth_method%` (login, register, totp, premium, session as applicable).
- [ ] Start without VeloAuth: its line says not installed, `auth_success` triggers load with one warning and never run; everything else is unchanged.
- [ ] `integrations.veloauth: off`, restart: line says off in config.yaml; `integrations info veloauth` lists the dependent triggers. A trigger that uses `auth_method` gets one extra warning about the condition (not only the `auth_success` one).
- [ ] `/velocityconduit integrations check` after installing or removing VeloAuth without restarting: reports the difference and asks for a restart.
- [ ] Placeholders: `%proxy_server_count%`, `%proxy_server_online:<a real server>%` (and a wrong name: `Unknown`), `%proxy_client_brand%`, `%proxy_protocol%`, `%proxy_client_version%`, `%proxy_virtual_host%` in a message, and the two server ones in a proxy-wide (`schedule` / `scope: proxy`) trigger.
- [ ] A proxy-wide trigger that uses `%proxy_client_brand%` is refused with the existing "needs a player" error.
- [ ] Weditor: Configs tab → **Integrations** shows the same states, the provides list and the dependent triggers, offers nothing to edit, and reads correctly in Vietnamese.
- [ ] Weditor, with VeloAuth missing: add an `auth_success` trigger with an `auth_method` condition as a draft, then **Review**: both show as warnings (they do not block Apply); a trigger of the same kind that was already in another file is not listed again.
- [ ] Weditor, a trigger's settings: with VeloAuth missing, the `auth_success` event card shows `Needs VeloAuth: Not installed` and the condition picker marks `logged in with`; with VeloAuth active neither does.
- [ ] Wiki: the *Integrations* page opens in both languages.
- [ ] Optional: reload with `failure-threshold` lowered and a faulty provider (none ships today), then `integrations check`. Not testable with the shipped integrations.
