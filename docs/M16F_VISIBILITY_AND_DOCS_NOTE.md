# M16f — Visibility, documentation and hardening: note

**Status:** Implemented at code level. Scope: [M16](M16_INTEGRATION_OVERHAUL_SCOPE.md). Acceptance: [M16_ACCEPTANCE.md](M16_ACCEPTANCE.md).

## What was added

- **Weditor.** `GET /api/configs` carries a new read-only `integrations` array (`IntegrationView.describeAll`): id, name, kind, state, version, reason, error count, what it provides, number and names (at most 10) of dependent loaded triggers. The Configs tab renders it as a folded, read-only section after the `editor.web.*` one. It has no inputs or buttons, no new route and no new permission: whoever can open Configs can read it. A view that throws is dropped (empty list) rather than breaking the page.
- **Console.** After start, one line per integration from the reports (`Velocity 3.4.0: active`, a reason for not installed / incompatible / switched off, "Off in config.yaml"). `VeloAuthIntegration` no longer prints its own lines.
- **Docs.** Wiki page *Integrations* (en, vi) registered in `docs/wiki/index.json` and both language bundles; parity-matrix rows; configuration reference; "Add an integration" checklist in `EXTENDING.md`.
- **Chat and console** share one source of truth with Weditor (`IntegrationView.provides` / `dependents`), so the lists cannot disagree.

## Deviations from the scope, on purpose

- **A section, not a tab.** The main navigation modes (Wiki, Backups, Configs, Review) are mutually exclusive flags threaded through many places in a 10,000-line `app.js`. A fourth mode would touch route persistence, recovery and every `hide…` call for what is a read-only list. The Configs tab already hosts read-only settings (`editor.web.*`), has the loading, error and refresh behaviour, and is already covered by the recovery and accessibility tests. If a tab of its own is wanted later, `renderIntegrationsGroup` moves as it is.
- **State-aware badges (added afterwards).** `EditorBrowser` adds `needsName` / `needsState` to an event or condition only when the integration it needs (`requires`) is not active, and Weditor shows it: a badge on the event card (`Needs VeloAuth: Not installed`) and a suffix on the condition picker's options (both the "is" and "is not" forms). Active integrations and things that need none add nothing. The Chat editor has no event or condition picker with descriptions (it shows event ids), so it shows nothing new; the Integrations command and the load warnings cover it. Checks: five assertions in `M10hCheck`, five in `web-m16-acceptance.cjs`.

## Checks

`web-m16-acceptance.cjs` (12 checks in Chromium against the dev mock server, plus an axe-core scan when axe-core is installed): the section exists, is folded, read-only and editable-free, lists the proxy and VeloAuth with state, version, provides and dependents, and stays open across tab switches. `M13I18nWikiCheck` covers key and Wiki parity between English and Vietnamese. The mock server's `/api/configs` carries sample `integrations` for it.
