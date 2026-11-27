// M26: a local copy of the relay for the checks (docs/M26_RELAY_MODE_SCOPE.md). Same framing as the Worker
// (../src/channel-core.js), same loader page; channels live in memory. Needs the `ws` package (NODE_PATH).
//
//   node relay/test/local-relay.mjs [port]          -> prints "relay listening on http://127.0.0.1:<port>"
//   import { startLocalRelay } from "./local-relay.mjs"  -> { url, close(), tamper(on) }
//
// The Wiki address (M28, /wiki) is the option wikiUrl, else the WIKI_URL environment variable, as on the Worker.
//
// tamper(true) flips one bit in every frame from a client to the host, like a relay that alters what it carries.
import { createServer } from "node:http";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import {
  DATA, JOINED, LEFT, LOADER_HEADERS, MAX_CLIENTS, MAX_FRAME_BYTES,
  WIKI_HEADERS, fromHost, newClientId, notice, parseSocketPath, sha256Hex, toHost, wikiRedirect, withinBudget,
} from "../src/channel-core.js";

const here = dirname(fileURLToPath(import.meta.url));
// A require that also searches NODE_PATH, where the checks install their tools outside the repository.
const require = createRequire(import.meta.url);
const { WebSocketServer } = require("ws");

export function startLocalRelay(port = 0, options = {}) {
  const wikiUrl = options.wikiUrl !== undefined ? options.wikiUrl : process.env.WIKI_URL;
  const loaderHtml = readFileSync(join(here, "../src/loader.html"), "utf8");
  const loaderScript = readFileSync(join(here, "../src/loader.client.js"), "utf8");
  const channels = new Map(); // channel -> { hostHash, host, clients: Map<id, ws> }
  let tampering = false;

  const server = createServer((request, response) => {
    const url = new URL(request.url, "http://localhost");
    if (url.pathname === "/loader.js") {
      response.writeHead(200, { ...LOADER_HEADERS, "Content-Type": "text/javascript; charset=utf-8" });
      response.end(loaderScript);
      return;
    }
    if (url.pathname === "/health") {
      response.writeHead(200, { "Content-Type": "text/plain" });
      response.end("ok");
      return;
    }
    const wiki = wikiRedirect(url.pathname, wikiUrl);
    if (wiki) {
      response.writeHead(wiki.status, wiki.location
        ? { ...WIKI_HEADERS, Location: wiki.location }
        : { ...WIKI_HEADERS, "Content-Type": "text/plain; charset=utf-8" });
      response.end(wiki.location ? undefined : wiki.text);
      return;
    }
    response.writeHead(200, { ...LOADER_HEADERS, "Content-Type": "text/html; charset=utf-8" });
    response.end(loaderHtml);
  });

  const sockets = new WebSocketServer({ noServer: true, maxPayload: MAX_FRAME_BYTES });
  server.on("upgrade", async (request, socket, head) => {
    const url = new URL(request.url, "http://localhost");
    const target = parseSocketPath(url);
    const refuse = (status, text) => {
      socket.write(`HTTP/1.1 ${status} ${text}\r\nConnection: close\r\n\r\n`);
      socket.destroy();
    };
    if (!target) return refuse(404, "Not Found");
    let channel = channels.get(target.channel);
    if (target.role === "host") {
      const hash = await sha256Hex(target.token);
      if (channel && channel.hostHash !== hash) return refuse(403, "Forbidden");
      if (!channel) {
        channel = { hostHash: hash, host: null, clients: new Map() };
        channels.set(target.channel, channel);
      }
    } else {
      if (!channel) return refuse(404, "Not Found");
      if (channel.clients.size >= MAX_CLIENTS) return refuse(429, "Too Many Requests");
    }
    sockets.handleUpgrade(request, socket, head, (ws) => attach(channel, target.role, ws));
  });

  function attach(channel, role, ws) {
    if (role === "host") {
      if (channel.host) channel.host.close(1000, "replaced");
      channel.host = ws;
      for (const [id, client] of channel.clients) {
        ws.send(toHost(JOINED, id));
        client.send(notice("host-online"));
      }
      ws.on("message", (data, isBinary) => {
        if (!isBinary) return;
        const routed = fromHost(data);
        if (!routed) return;
        const client = channel.clients.get(routed.client);
        if (client) client.send(routed.payload);
      });
      ws.on("close", () => {
        if (channel.host !== ws) return;
        channel.host = null;
        for (const client of channel.clients.values()) client.send(notice("host-offline"));
      });
      return;
    }
    const id = newClientId();
    const meter = {};
    channel.clients.set(id, ws);
    if (channel.host) {
      channel.host.send(toHost(JOINED, id));
      ws.send(notice("host-online"));
    } else {
      ws.send(notice("host-offline"));
    }
    ws.on("message", (data, isBinary) => {
      if (!isBinary) return;
      if (!withinBudget(meter, Date.now())) {
        ws.close(1008, "too many frames");
        return;
      }
      let payload = new Uint8Array(data);
      if (tampering && payload.length > 20) {
        payload = payload.slice();
        payload[payload.length - 5] ^= 0x01;
      }
      if (channel.host) channel.host.send(toHost(DATA, id, payload));
      else ws.send(notice("host-offline"));
    });
    ws.on("close", () => {
      channel.clients.delete(id);
      if (channel.host) channel.host.send(toHost(LEFT, id));
    });
  }

  return new Promise((resolve) => {
    server.listen(port, "127.0.0.1", () => {
      const url = "http://127.0.0.1:" + server.address().port;
      resolve({
        url,
        tamper(on) { tampering = !!on; },
        channelCount() { return channels.size; },
        close() {
          for (const ws of sockets.clients) ws.terminate();
          return new Promise((done) => server.close(() => done()));
        },
      });
    });
  });
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  startLocalRelay(Number(process.argv[2] || 8787)).then((relay) => console.log("relay listening on " + relay.url));
}
