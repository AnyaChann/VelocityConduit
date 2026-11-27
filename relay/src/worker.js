// M26: VelocityConduit's relay on Cloudflare Workers (docs/M26_RELAY_MODE_SCOPE.md). It serves the loader page and,
// per channel, a Durable Object that passes frames between the plugin and the browser. It cannot read them: they are
// sealed end to end with a key that only the link's #fragment carries.
import {
  CHANNEL_LIFETIME_MS, DATA, JOINED, LEFT, LOADER_HEADERS, MAX_CLIENTS, MAX_FRAME_BYTES,
  WIKI_HEADERS, fromHost, newClientId, notice, parseSocketPath, sha256Hex, toHost, wikiRedirect, withinBudget,
} from "./channel-core.js";
import loaderHtml from "./loader.html";
import loaderScript from "./loader.client.js";

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const socket = parseSocketPath(url);
    if (socket) {
      if (request.headers.get("Upgrade") !== "websocket") return new Response("Expected a WebSocket", { status: 426 });
      const stub = env.CHANNELS.get(env.CHANNELS.idFromName(socket.channel));
      return stub.fetch(request);
    }
    if (request.method !== "GET" && request.method !== "HEAD") return new Response("Method not allowed", { status: 405 });
    if (url.pathname === "/" || url.pathname === "/index.html") {
      return new Response(loaderHtml, { headers: { ...LOADER_HEADERS, "Content-Type": "text/html; charset=utf-8" } });
    }
    if (url.pathname === "/loader.js") {
      return new Response(loaderScript, { headers: { ...LOADER_HEADERS, "Content-Type": "text/javascript; charset=utf-8" } });
    }
    if (url.pathname === "/health") return new Response("ok", { headers: { "Content-Type": "text/plain" } });
    // M28: the public Wiki is its own site; /wiki leads there (WIKI_URL in wrangler.toml).
    const wiki = wikiRedirect(url.pathname, env.WIKI_URL);
    if (wiki) {
      return wiki.location
        ? new Response(null, { status: wiki.status, headers: { ...WIKI_HEADERS, Location: wiki.location } })
        : new Response(wiki.text, { status: wiki.status, headers: { ...WIKI_HEADERS, "Content-Type": "text/plain; charset=utf-8" } });
    }
    // Any other path is a page of Weditor the browser reloaded (its navigation rewrites the address): start over.
    return new Response(loaderHtml, { headers: { ...LOADER_HEADERS, "Content-Type": "text/html; charset=utf-8" } });
  },
};

export class Channel {
  constructor(state) {
    this.state = state;
    this.meters = new Map();
  }

  async fetch(request) {
    const url = new URL(request.url);
    const socket = parseSocketPath(url);
    if (!socket) return new Response("Not found", { status: 404 });
    const pair = new WebSocketPair();
    const [outside, inside] = Object.values(pair);

    if (socket.role === "host") {
      const hash = await sha256Hex(socket.token);
      const claimed = await this.state.storage.get("host");
      if (claimed && claimed !== hash) return new Response("This channel belongs to another host", { status: 403 });
      if (!claimed) {
        await this.state.storage.put("host", hash);
        await this.state.storage.setAlarm(Date.now() + CHANNEL_LIFETIME_MS);
      }
      // A reconnecting host replaces its old socket.
      for (const old of this.state.getWebSockets("host")) old.close(1000, "replaced");
      this.state.acceptWebSocket(inside, ["host"]);
      inside.serializeAttachment({ role: "host" });
      for (const client of this.state.getWebSockets("client")) {
        const { id } = client.deserializeAttachment();
        inside.send(toHost(JOINED, id));
        client.send(notice("host-online"));
      }
    } else {
      if (!(await this.state.storage.get("host"))) return new Response("No such channel", { status: 404 });
      if (this.state.getWebSockets("client").length >= MAX_CLIENTS) return new Response("Too many tabs on this channel", { status: 429 });
      const id = newClientId();
      this.state.acceptWebSocket(inside, ["client", "client:" + id]);
      inside.serializeAttachment({ role: "client", id });
      const host = this.currentHost();
      if (host) {
        host.send(toHost(JOINED, id));
        inside.send(notice("host-online"));
      } else {
        inside.send(notice("host-offline"));
      }
    }
    return new Response(null, { status: 101, webSocket: outside });
  }

  async webSocketMessage(ws, message) {
    if (typeof message === "string") return; // only binary frames carry data
    if (message.byteLength > MAX_FRAME_BYTES) return;
    const meta = ws.deserializeAttachment() || {};
    if (meta.role === "host") {
      const routed = fromHost(message);
      if (!routed) return;
      const client = this.state.getWebSockets("client:" + routed.client)[0];
      if (client) client.send(routed.payload);
      return;
    }
    const meter = this.meters.get(meta.id) || {};
    this.meters.set(meta.id, meter);
    if (!withinBudget(meter, Date.now())) {
      ws.close(1008, "too many frames");
      return;
    }
    const host = this.currentHost();
    if (host) host.send(toHost(DATA, meta.id, message));
    else ws.send(notice("host-offline"));
  }

  async webSocketClose(ws) {
    this.gone(ws);
  }

  async webSocketError(ws) {
    this.gone(ws);
  }

  /** The newest open host socket: a reconnecting host replaces the old one, which may still be closing. */
  currentHost() {
    const hosts = this.state.getWebSockets("host").filter((ws) => ws.readyState === 1);
    return hosts[hosts.length - 1];
  }

  gone(ws) {
    const meta = ws.deserializeAttachment() || {};
    if (meta.role === "client") {
      this.meters.delete(meta.id);
      const host = this.currentHost();
      if (host) host.send(toHost(LEFT, meta.id));
    } else if (meta.role === "host") {
      for (const client of this.state.getWebSockets("client")) {
        if (client !== ws) client.send(notice("host-offline"));
      }
    }
  }

  async alarm() {
    for (const ws of this.state.getWebSockets()) ws.close(1000, "channel expired");
    await this.state.storage.deleteAll();
  }
}
