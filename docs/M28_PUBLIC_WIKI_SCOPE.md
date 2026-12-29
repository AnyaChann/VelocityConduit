# M28: a public Wiki, linked from the relay

## Why

The Wiki lives only inside Weditor: it can be read once someone has signed in to a proxy. People deciding whether to
install the plugin, or helping someone else, cannot read it. The relay (M26) is the one public address the project
has, so it should lead to the Wiki.

Decisions taken with the owner:

- **The Wiki is its own site; the relay points to it.** No Wiki code runs on the relay's origin, the origin whose page
  holds the end-to-end key and the session (M26). The relay has `/wiki`, which redirects to the address it is given,
  and its own page links there.
- **Nothing is tied to Cloudflare or to a domain.** The Cloudflare relay is temporary and a fallback; the owner will
  host both on their own hardware later, and `2c2tmc.io.vn` is a temporary domain. The Wiki is a folder of static
  files that any web server can serve; the relay reads the Wiki address from its configuration (`WIKI_URL`).

## Milestones

| | Milestone | Done when | Status |
|---|---|---|---|
| M28a | The relay leads to the Wiki | `/wiki` redirects to `WIKI_URL`; `/wiki/<page>` and `/wiki/<lang>/<page>` open that page; without a valid `WIKI_URL` it says so (404) instead of guessing; the relay's own page (no link, or a link that failed) offers the Wiki; the local relay behaves the same | done: `web-relay-acceptance.cjs`, `wiki-site-acceptance.cjs` |
| M28b | The Wiki as a static site | `wiki-site/build.mjs` writes `wiki-site/dist/`: Weditor's own Wiki renderer and style, every page in every bundled language, the reference pages from the real catalogue and the step-by-step page from the real help, a strict CSP; nothing needs a proxy, a session or a server-side program | done: `wiki-site-acceptance.cjs` |
| M28c | The site stays true to the plugin | the reference catalogue and the help are exported by the checks (`M17ReferenceCheck`) and refused when stale; the site is built and opened in a browser by the checks and in CI | done: `M17ReferenceCheck`, `wiki-site-acceptance.cjs` |

## M28a: the relay's `/wiki`

| Request | Answer |
|---|---|
| `/wiki`, `/wiki/` | `302` to `WIKI_URL` |
| `/wiki/<page>` | `302` to `WIKI_URL#<page>` |
| `/wiki/<lang>/<page>` | `302` to `WIKI_URL?lang=<lang>#<page>` |
| anything else under `/wiki/`, or `WIKI_URL` unset or invalid | `404`, plain text that names `WIKI_URL` |

- `WIKI_URL` must be an absolute `https://` address without a fragment (`http://` only for `localhost` and
  `127.0.0.1`, for the checks). Page and language ids follow the Wiki's own rules (`WIKI_PAGE_ID`, `LOCALE_CODE`), so
  nothing from the request reaches the redirect except ids made of `a-z`, `0-9` and `-`.
- One function, `wikiRedirect` in `relay/src/channel-core.js`, decides for the Worker and the local relay.
- The loader page shows a link to `/wiki` when it has no link to open or when loading failed; it never shows one while
  Weditor runs.
- Cloudflare: `WIKI_URL` is a `[vars]` entry in `relay/wrangler.toml`. Self-hosted: the same environment variable.

## M28b: the static site

- **Same renderer.** The build copies `core.js` and `wiki.js` unchanged and takes the few helpers the Wiki borrows from
  other Weditor files (`errorBox`, `toast`, `copyText`, `helpPanel`, …) by name, failing if one is missing. A small
  `public-wiki.js` replaces the editor shell: the language picker, the theme, and the address (`#<page>` or
  `#<page>/<anchor>`, `?lang=<code>`), so a page can be linked and Back works. Since M42 it also says where the line of the
  page goes: from the name to the open page ([M42](M42_SEAMLESS_UI_SCOPE.md)).
- **Data, not a server.** `/api/reference` and `/api/help` become `data/reference.json` and `data/help.json`;
  integration states are removed from the catalogue (a public page knows no proxy). Language files become
  `i18n/<code>.json` as Weditor's server sends them.
- **Headers.** `_headers` (read by Cloudflare's static assets) sets a CSP with no inline script or style,
  `frame-ancestors 'none'`, `nosniff` and `no-referrer`; `wiki-site/README.md` gives the same for nginx.
- **Served from the root of its host**, like Weditor (the renderer asks for `/wiki/…` and `/i18n/…`).
- **Version.** The footer names the plugin version the pages describe.

## Not in M28

- Serving the Wiki from the relay's own origin (rejected: see Why).
- A relay that runs without Cloudflare: `relay/test/local-relay.mjs` is still a test server. Self-hosting the relay is
  its own milestone; the `/wiki` rule is already shared so it carries over.
