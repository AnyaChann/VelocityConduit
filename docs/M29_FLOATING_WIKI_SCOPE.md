# M29: the floating Wiki

## Why

The Wiki explains every command type, action, event, condition and placeholder, but reading it meant leaving the
definition being edited: the Wiki tab replaces the editor, and a "learn more" link in an editor jumped there. The owner
asked for a Wiki that floats over Weditor, so a page can be read beside the command or trigger it explains.

Decision taken with the owner: a **floating window that can be moved** (rather than a docked side panel or a hover card).

## Milestones

| | Milestone | Done when | Status |
|---|---|---|---|
| M29a | One Wiki, two places | the Wiki's renderer draws into the Wiki tab or into the floating window, one at a time, with the same element ids; the Wiki tab takes the floating Wiki over on the page it shows | done: `web-browser-acceptance.cjs` |
| M29b | The window | opened from the top bar (book button) or F1, and by every "learn more" link (at its entry, focused); moved by its title bar or its move button with the arrow keys; resized from its corner; minimized to its title bar; closed with its button or Esc; its title bar always stays on screen; on a phone a full-screen sheet | done: `web-browser-acceptance.cjs` |
| M29c | It stays where it was | position, size, page and minimized state are kept for the browser tab (sessionStorage) and come back after a reload or a new sign-in; it closes while signed out | done: `web-browser-acceptance.cjs` |
| M29d | Accessible | `role="dialog"` with `aria-modal="false"` (the editor stays usable), named buttons, keyboard move, Esc, focus returns to what opened it; no axe-core violation inside it; a long code line scrolls with the keyboard | done: `web-browser-acceptance.cjs` |

## How it fits

- `wiki.js` asks `wikiHost()` where to draw: `#wiki-float-body` while `wiki.floating`, else `#help-host` while the Wiki
  tab is open. `showHelp()` (the tab) closes the floating Wiki first, keeping its page.
- `wiki-float.js` builds the window once, on first use, and keeps it hidden while closed. It is wired by `main.js`'s
  `bind()`, restored by `loadSession()` after sign-in and closed (quietly, keeping what is stored) by `gate()`.
- `openWikiReference()` (the "learn more" links) opens the floating Wiki when Weditor has one and a session; the public
  Wiki site (M28), which has neither, keeps opening the page itself.
- Inside the window the Wiki takes its narrow layout: the page list folds behind its "Pages" button above the article.
- "/" focuses the floating Wiki's search only while the focus is in the window; elsewhere it stays the Explorer's.
- Layering: above the draft bar and the review panel, below toasts and dialogs.

## Not in M29

- Two Wikis at once (the tab and the window): one renderer, one place.
- A history (Back) inside the window: its page list and search cover moving around.
