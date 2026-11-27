// M26: the relay's framing, shared by the Cloudflare Worker (worker.js) and the local Node relay the checks use
// (test/local-relay.mjs), so both route frames the same way. See docs/M26_RELAY_MODE_SCOPE.md.
//
// The relay never sees a key: it only moves binary frames between one host (the plugin) and a few clients (browser
// tabs) of a channel.
//   to the host:   [type:1][client:16][payload]   type 1 = data, 2 = client joined, 3 = client left
//   from the host: [client:16][payload]
//   client <-> relay: the payload alone; the relay's own notices to a client are text frames {"relay": "..."}.

export const DATA = 1;
export const JOINED = 2;
export const LEFT = 3;
export const CLIENT_BYTES = 16;
export const MAX_CLIENTS = 4;
export const MAX_FRAME_BYTES = 1024 * 1024;
/** A channel lives at most this long after its host claimed it. */
export const CHANNEL_LIFETIME_MS = 24 * 60 * 60 * 1000;
/** Frames a client may send per window before it is closed. */
export const CLIENT_FRAMES_PER_WINDOW = 300;
export const CLIENT_WINDOW_MS = 10 * 1000;

const CHANNEL = /^[A-Za-z0-9_-]{16,64}$/;
const TOKEN = /^[A-Za-z0-9_-]{16,128}$/;

/** {role, channel, token} for /host/<channel>?token=… or /client/<channel>, else null. */
export function parseSocketPath(url) {
  const match = /^\/(host|client)\/([^/]+)$/.exec(url.pathname);
  if (!match || !CHANNEL.test(match[2])) return null;
  const token = url.searchParams.get("token");
  if (match[1] === "host" && !(token && TOKEN.test(token))) return null;
  return { role: match[1], channel: match[2], token: match[1] === "host" ? token : null };
}

export function newClientId() {
  const id = new Uint8Array(CLIENT_BYTES);
  crypto.getRandomValues(id);
  return toHex(id);
}

export function toHex(bytes) {
  let out = "";
  for (const b of bytes) out += b.toString(16).padStart(2, "0");
  return out;
}

export function fromHex(hex) {
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(hex.substr(i * 2, 2), 16);
  return out;
}

/** The frame the host gets for a client's payload, or a join/leave notice. */
export function toHost(type, clientHex, payload) {
  const body = payload ? new Uint8Array(payload) : new Uint8Array(0);
  const frame = new Uint8Array(1 + CLIENT_BYTES + body.length);
  frame[0] = type;
  frame.set(fromHex(clientHex), 1);
  frame.set(body, 1 + CLIENT_BYTES);
  return frame;
}

/** {client, payload} from a host frame, or null when it is too short. */
export function fromHost(data) {
  const bytes = new Uint8Array(data);
  if (bytes.length <= CLIENT_BYTES) return null;
  return { client: toHex(bytes.subarray(0, CLIENT_BYTES)), payload: bytes.subarray(CLIENT_BYTES) };
}

export async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return toHex(new Uint8Array(digest));
}

export function notice(kind) {
  return JSON.stringify({ relay: kind });
}

/** Counts a client's frames; false once it went over the budget of the current window. */
export function withinBudget(meter, now) {
  if (!meter.start || now - meter.start > CLIENT_WINDOW_MS) {
    meter.start = now;
    meter.count = 0;
  }
  meter.count++;
  return meter.count <= CLIENT_FRAMES_PER_WINDOW;
}

// M28: the relay leads to the public Wiki (docs/M28_PUBLIC_WIKI_SCOPE.md). The Wiki is its own site: nothing of it runs
// on this origin, whose page holds the end-to-end key. Ids follow the Wiki's own rules (WIKI_PAGE_ID and LOCALE_CODE in
// Weditor), so nothing from the request reaches the redirect but a-z, 0-9 and "-".
const WIKI_PAGE = /^[a-z0-9]+(?:-[a-z0-9]+){0,7}$/;
const WIKI_LANG = /^[a-z]{2,3}(?:-[a-z0-9]{2,8})?$/;

/** The configured Wiki address, or null: absolute https (http only on this machine), no fragment, no credentials. */
export function wikiBase(raw) {
  if (typeof raw !== "string" || !raw.trim()) return null;
  let url;
  try { url = new URL(raw.trim()); } catch (ignored) { return null; }
  const local = url.hostname === "localhost" || url.hostname === "127.0.0.1";
  if (!(url.protocol === "https:" || (url.protocol === "http:" && local))) return null;
  if (url.hash || url.username || url.password) return null;
  return url;
}

/**
 * The answer to a request under /wiki: {status: 302, location} or {status: 404, text}; null when the path is not the
 * Wiki's. /wiki goes to WIKI_URL, /wiki/<page> to its page, /wiki/<lang>/<page> to the page in that language.
 */
export function wikiRedirect(pathname, wikiUrl) {
  if (pathname !== "/wiki" && !pathname.startsWith("/wiki/")) return null;
  const base = wikiBase(wikiUrl);
  if (!base) return { status: 404, text: "This relay has no Wiki address: set WIKI_URL to the Wiki's https:// address." };
  const parts = pathname.slice("/wiki".length).split("/").filter(Boolean);
  let lang = null;
  let page = null;
  if (parts.length === 1 && WIKI_PAGE.test(parts[0])) page = parts[0];
  else if (parts.length === 2 && WIKI_LANG.test(parts[0]) && WIKI_PAGE.test(parts[1])) [lang, page] = parts;
  else if (parts.length) return { status: 404, text: "No such Wiki address. The Wiki is at /wiki." };
  const target = new URL(base.href);
  if (lang) target.searchParams.set("lang", lang);
  if (page) target.hash = page;
  return { status: 302, location: target.href };
}

export const WIKI_HEADERS = { "Referrer-Policy": "no-referrer", "X-Content-Type-Options": "nosniff", "Cache-Control": "no-store" };

/**
 * Security headers of the loader page. Weditor's own scripts and styles arrive as blob: URLs from the tunnel. Every proxy
 * that uses one relay shares its origin, so no page may register a service worker there (worker-src 'none').
 */
export const LOADER_HEADERS = {
  "Content-Security-Policy":
    "default-src 'none'; script-src 'self' blob:; style-src 'self' blob:; connect-src 'self'; img-src 'self' data: blob:; " +
    "font-src 'self' data:; worker-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
  "Referrer-Policy": "no-referrer",
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  "Permissions-Policy": "camera=(), microphone=(), geolocation=(), usb=(), payment=(), interest-cohort=()",
  "Cross-Origin-Opener-Policy": "same-origin",
  "Cross-Origin-Resource-Policy": "same-origin",
  "Cache-Control": "no-cache",
};
