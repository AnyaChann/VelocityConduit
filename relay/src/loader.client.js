// M26: the relay's loader page (docs/M26_RELAY_MODE_SCOPE.md). It opens the channel named in the link, loads Weditor's
// real page from the plugin through it, and from then on carries every fetch of that page to the plugin and back.
// Frames are sealed end to end with AES-256-GCM; the key comes only from the link's #fragment, which the browser never
// sends to the relay.
(function () {
  "use strict";

  var STORE = "vc-relay";
  var REQUEST_TIMEOUT_MS = 60000;
  var VI = /^vi\b/i.test(navigator.language || "");
  var TEXT = {
    connecting: ["Connecting to your proxy through the relay…", "Đang kết nối tới proxy của bạn qua relay…"],
    loading: ["Loading Weditor from your proxy…", "Đang tải Weditor từ proxy của bạn…"],
    noLink: ["This link is incomplete. Run /velocityconduit weditor again and open the new link.",
      "Liên kết này không đầy đủ. Hãy chạy lại /velocityconduit weditor và mở liên kết mới."],
    offline: ["Your proxy is not connected to the relay right now. If Weditor was stopped, run /velocityconduit weditor again.",
      "Proxy của bạn hiện không kết nối với relay. Nếu Weditor đã dừng, hãy chạy lại /velocityconduit weditor."],
    unknown: ["The relay does not know this link: it expired or Weditor was stopped. Run /velocityconduit weditor again.",
      "Relay không nhận ra liên kết này: nó đã hết hạn hoặc Weditor đã dừng. Hãy chạy lại /velocityconduit weditor."],
    failed: ["Weditor could not be loaded from your proxy: ", "Không tải được Weditor từ proxy của bạn: "],
    reconnecting: ["Reconnecting to your proxy…", "Đang kết nối lại tới proxy…"],
    wiki: ["Read the VelocityConduit Wiki", "Đọc Wiki của VelocityConduit"],
  };

  function text(key) {
    return TEXT[key][VI ? 1 : 0];
  }

  // ---- status, before Weditor takes over the page ----

  var booted = false;
  var banner = null;

  function status(message) {
    if (booted) {
      showBanner(message);
      return;
    }
    var holder = document.getElementById("vc-relay-message");
    if (holder) holder.textContent = message;
  }

  function showBanner(message) {
    if (!banner) {
      banner = document.createElement("div");
      banner.setAttribute("role", "status");
      var style = banner.style;
      style.position = "fixed";
      style.left = "0";
      style.right = "0";
      style.top = "0";
      style.zIndex = "2147483647";
      style.padding = "8px 16px";
      style.font = "14px system-ui, sans-serif";
      style.background = "#8a5a00";
      style.color = "#fff";
      style.textAlign = "center";
      document.body.appendChild(banner);
    }
    banner.textContent = message;
    banner.hidden = false;
  }

  // M28: the relay's own page leads to the public Wiki (the relay's /wiki), never once Weditor runs.
  function offerWiki() {
    if (booted) return;
    var holder = document.getElementById("vc-relay-wiki");
    var link = document.getElementById("vc-relay-wiki-link");
    if (!holder || !link) return;
    link.textContent = text("wiki");
    holder.hidden = false;
  }

  function hideBanner() {
    if (banner) banner.hidden = true;
  }

  function styleStatusPage() {
    var main = document.getElementById("vc-relay-status");
    if (!main) return;
    document.body.style.margin = "0";
    document.body.style.font = "16px system-ui, sans-serif";
    main.style.maxWidth = "36em";
    main.style.margin = "18vh auto";
    main.style.padding = "0 16px";
    main.style.lineHeight = "1.5";
    var logo = document.getElementById("vc-relay-logo");
    if (logo) { logo.style.display = "block"; logo.style.marginBottom = "16px"; }
  }

  // ---- the link ----

  function readLink() {
    var match = /(?:^|[#&])r=([A-Za-z0-9_-]{16,64})\.([A-Za-z0-9_-]{43})(?=&|$)/.exec(location.hash || "");
    if (match) {
      var link = { channel: match[1], key: match[2] };
      try { sessionStorage.setItem(STORE, JSON.stringify(link)); } catch (ignored) {}
      // Keep the rest of the fragment (#pair=…) for Weditor; take the key out of the address bar and the history.
      var rest = location.hash.replace(/^#/, "").split("&").filter(function (part) { return part && !/^r=/.test(part); }).join("&");
      history.replaceState(null, "", location.pathname + location.search + (rest ? "#" + rest : ""));
      return link;
    }
    try {
      var saved = JSON.parse(sessionStorage.getItem(STORE) || "null");
      if (saved && saved.channel && saved.key) return saved;
    } catch (ignored) {}
    return null;
  }

  function fromBase64Url(value) {
    var base64 = value.replace(/-/g, "+").replace(/_/g, "/");
    while (base64.length % 4) base64 += "=";
    var raw = atob(base64);
    var out = new Uint8Array(raw.length);
    for (var i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
    return out;
  }

  function toBase64(bytes) {
    var raw = "";
    for (var i = 0; i < bytes.length; i += 0x8000) raw += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(raw);
  }

  function fromBase64(value) {
    var raw = atob(value || "");
    var out = new Uint8Array(raw.length);
    for (var i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
    return out;
  }

  // ---- crypto ----

  var encoder = new TextEncoder();
  var decoder = new TextDecoder();
  var link = null;
  var key = null;

  function aad(direction) {
    return encoder.encode("vc-relay/1|" + link.channel + "|" + direction);
  }

  function seal(bytes) {
    var iv = crypto.getRandomValues(new Uint8Array(12));
    return crypto.subtle.encrypt({ name: "AES-GCM", iv: iv, additionalData: aad("c2h"), tagLength: 128 }, key, bytes).then(function (sealed) {
      var frame = new Uint8Array(12 + sealed.byteLength);
      frame.set(iv, 0);
      frame.set(new Uint8Array(sealed), 12);
      return frame;
    });
  }

  function open(buffer) {
    var bytes = new Uint8Array(buffer);
    if (bytes.length < 28) return Promise.reject(new Error("short frame"));
    return crypto.subtle.decrypt({ name: "AES-GCM", iv: bytes.subarray(0, 12), additionalData: aad("h2c"), tagLength: 128 }, key, bytes.subarray(12))
      .then(function (plain) { return new Uint8Array(plain); });
  }

  // ---- the channel ----

  var socket = null;
  var ready = null;
  var hostOnline = false;
  var everOpened = false;
  var failures = 0;
  var pending = Object.create(null);
  var conn = toBase64(crypto.getRandomValues(new Uint8Array(12))).replace(/[+/=]/g, "");
  var seq = 0;
  var nextId = 1;

  function connect() {
    var resolveReady;
    ready = new Promise(function (resolve) { resolveReady = resolve; });
    var scheme = location.protocol === "https:" ? "wss:" : "ws:";
    var ws = new WebSocket(scheme + "//" + location.host + "/client/" + link.channel);
    ws.binaryType = "arraybuffer";
    socket = ws;
    ws.onopen = function () {
      everOpened = true;
      failures = 0;
    };
    ws.onmessage = function (event) {
      if (typeof event.data === "string") {
        var note = {};
        try { note = JSON.parse(event.data); } catch (ignored) {}
        if (note.relay === "host-online") {
          hostOnline = true;
          hideBanner();
          resolveReady();
        } else if (note.relay === "host-offline") {
          hostOnline = false;
          status(text("offline"));
          failPending("the proxy is not connected");
        }
        return;
      }
      open(event.data).then(function (plain) {
        var message = JSON.parse(decoder.decode(plain));
        if (message.t === "res") receive(message);
      }, function () { /* not sealed for this channel: ignore */ });
    };
    ws.onclose = function () {
      if (socket !== ws) return;
      socket = null;
      hostOnline = false;
      failPending("the relay connection closed");
      failures++;
      if (!everOpened && failures >= 3) {
        status(text("unknown"));
        return;
      }
      status(text("reconnecting"));
      setTimeout(connect, Math.min(1000 * failures, 10000));
    };
  }

  function failPending(reason) {
    Object.keys(pending).forEach(function (id) {
      var request = pending[id];
      delete pending[id];
      clearTimeout(request.timer);
      request.reject(new TypeError("Failed to fetch (" + reason + ")"));
    });
  }

  function receive(message) {
    var request = pending[message.id];
    if (!request) return;
    if (message.part === 0 || request.status === undefined) {
      if (message.status !== undefined) request.status = message.status;
      if (message.headers) request.headers = message.headers;
    }
    request.chunks.push(fromBase64(message.body));
    if (!message.last) return;
    delete pending[message.id];
    clearTimeout(request.timer);
    var size = request.chunks.reduce(function (sum, chunk) { return sum + chunk.length; }, 0);
    var body = new Uint8Array(size);
    var offset = 0;
    request.chunks.forEach(function (chunk) { body.set(chunk, offset); offset += chunk.length; });
    request.resolve({ status: request.status || 500, headers: request.headers || {}, body: body });
  }

  // ---- cookies: the browser keeps none for the tunnel, so the loader does (this tab only) ----

  function cookieStore() {
    try { return JSON.parse(sessionStorage.getItem(STORE + ":cookies:" + link.channel) || "{}"); } catch (ignored) { return {}; }
  }

  function saveCookies(jar) {
    try { sessionStorage.setItem(STORE + ":cookies:" + link.channel, JSON.stringify(jar)); } catch (ignored) {}
  }

  function takeCookies(setCookie) {
    if (!setCookie) return;
    var jar = cookieStore();
    [].concat(setCookie).forEach(function (line) {
      var parts = String(line).split(";");
      var pair = parts[0];
      var equals = pair.indexOf("=");
      if (equals <= 0) return;
      var name = pair.slice(0, equals).trim();
      var value = pair.slice(equals + 1).trim();
      var expired = parts.some(function (attribute) {
        var match = /^\s*max-age\s*=\s*(-?\d+)/i.exec(attribute);
        return match && Number(match[1]) <= 0;
      });
      if (expired || value === "") delete jar[name];
      else jar[name] = value;
    });
    saveCookies(jar);
  }

  function cookieHeader() {
    var jar = cookieStore();
    return Object.keys(jar).map(function (name) { return name + "=" + jar[name]; }).join("; ");
  }

  // ---- tunnel fetch ----

  function headerObject(headers) {
    var out = {};
    if (!headers) return out;
    if (typeof Headers !== "undefined" && headers instanceof Headers) {
      headers.forEach(function (value, name) { out[name] = value; });
    } else if (Array.isArray(headers)) {
      headers.forEach(function (pair) { out[pair[0]] = pair[1]; });
    } else {
      Object.keys(headers).forEach(function (name) { out[name] = String(headers[name]); });
    }
    return out;
  }

  function bodyBytes(body) {
    if (body === undefined || body === null) return Promise.resolve(new Uint8Array(0));
    if (typeof body === "string") return Promise.resolve(encoder.encode(body));
    if (body instanceof URLSearchParams) return Promise.resolve(encoder.encode(body.toString()));
    if (body instanceof ArrayBuffer) return Promise.resolve(new Uint8Array(body));
    if (ArrayBuffer.isView(body)) return Promise.resolve(new Uint8Array(body.buffer, body.byteOffset, body.byteLength));
    if (typeof Blob !== "undefined" && body instanceof Blob) return body.arrayBuffer().then(function (buffer) { return new Uint8Array(buffer); });
    return Promise.reject(new TypeError("This request body cannot go through the relay"));
  }

  function tunnel(method, path, headers, body) {
    return bodyBytes(body).then(function (bytes) {
      return ready.then(function () {
        var id = nextId++;
        var cookies = cookieHeader();
        var sent = headerObject(headers);
        delete sent.cookie;
        delete sent.Cookie;
        if (cookies) sent.Cookie = cookies;
        var message = {
          t: "req", id: id, conn: conn, seq: ++seq, method: (method || "GET").toUpperCase(), path: path,
          headers: sent, body: toBase64(bytes),
        };
        return new Promise(function (resolve, reject) {
          var timer = setTimeout(function () {
            delete pending[id];
            reject(new TypeError("Failed to fetch (no answer from the proxy)"));
          }, REQUEST_TIMEOUT_MS);
          pending[id] = { resolve: resolve, reject: reject, timer: timer, chunks: [] };
          seal(encoder.encode(JSON.stringify(message))).then(function (frame) {
            if (!socket || socket.readyState !== 1) throw new TypeError("Failed to fetch (the relay connection closed)");
            socket.send(frame);
          }).catch(function (error) {
            delete pending[id];
            clearTimeout(timer);
            reject(error);
          });
        });
      });
    }).then(function (answer) {
      var headers = new Headers();
      Object.keys(answer.headers).forEach(function (name) {
        if (/^set-cookie$/i.test(name)) {
          takeCookies(answer.headers[name]);
          return;
        }
        [].concat(answer.headers[name]).forEach(function (value) { headers.append(name, value); });
      });
      var status = answer.status >= 200 && answer.status <= 599 ? answer.status : 502;
      var nullBody = status === 204 || status === 205 || status === 304 || method === "HEAD";
      return new Response(nullBody ? null : answer.body, { status: status, headers: headers });
    });
  }

  var nativeFetch = window.fetch.bind(window);

  window.fetch = function (input, init) {
    var options = init || {};
    var request = typeof Request !== "undefined" && input instanceof Request ? input : null;
    var target;
    try {
      target = new URL(request ? request.url : String(input), location.href);
    } catch (error) {
      return Promise.reject(error);
    }
    if (target.origin !== location.origin) return nativeFetch(input, init);
    var method = options.method || (request ? request.method : "GET");
    var headers = options.headers || (request ? request.headers : null);
    var body = options.body !== undefined ? options.body : (request && method !== "GET" && method !== "HEAD" ? request.blob() : null);
    return Promise.resolve(body).then(function (resolved) {
      return tunnel(method, target.pathname + target.search, headers, resolved);
    });
  };

  // ---- boot: Weditor's page, from the plugin ----

  function text_(response) {
    if (!response.ok) throw new Error("HTTP " + response.status + " for " + response.url);
    return response.text();
  }

  function blobUrl(code, type) {
    return URL.createObjectURL(new Blob([code], { type: type }));
  }

  function loadScript(url) {
    return new Promise(function (resolve, reject) {
      var script = document.createElement("script");
      script.src = url;
      script.onload = resolve;
      script.onerror = function () { reject(new Error("a page script did not run")); };
      document.body.appendChild(script);
    });
  }

  function loadStyle(url) {
    return new Promise(function (resolve) {
      var link = document.createElement("link");
      link.rel = "stylesheet";
      link.href = url;
      link.onload = resolve;
      link.onerror = resolve;
      document.head.appendChild(link);
    });
  }

  function boot() {
    status(text("loading"));
    return window.fetch("/").then(text_).then(function (html) {
      var page = new DOMParser().parseFromString(html, "text/html");
      var styles = Array.prototype.map.call(page.querySelectorAll('link[rel="stylesheet"][href]'), function (node) { return node.getAttribute("href"); });
      var scripts = Array.prototype.map.call(page.querySelectorAll("script[src]"), function (node) { return node.getAttribute("src"); });
      Array.prototype.forEach.call(page.querySelectorAll("script"), function (node) { node.remove(); });
      // Fetch everything at once, run the scripts in their order.
      var styleTexts = Promise.all(styles.map(function (href) { return window.fetch(href).then(text_); }));
      var scriptTexts = Promise.all(scripts.map(function (src) { return window.fetch(src).then(text_); }));
      return Promise.all([styleTexts, scriptTexts]).then(function (loaded) {
        return Promise.all(loaded[0].map(function (css) { return loadStyle(blobUrl(css, "text/css")); })).then(function () {
          document.documentElement.lang = page.documentElement.lang || "en";
          document.title = page.title || document.title;
          document.body.replaceChildren.apply(document.body, Array.prototype.map.call(page.body.childNodes, function (node) {
            return document.importNode(node, true);
          }));
          Array.prototype.forEach.call(page.body.attributes, function (attribute) { document.body.setAttribute(attribute.name, attribute.value); });
          document.body.removeAttribute("style");
          banner = null;
          booted = true;
          return loaded[1].reduce(function (chain, code) {
            return chain.then(function () { return loadScript(blobUrl(code, "text/javascript")); });
          }, Promise.resolve());
        });
      });
    }).then(function () {
      // Weditor starts on DOMContentLoaded, which fired before its scripts arrived.
      document.dispatchEvent(new Event("DOMContentLoaded", { bubbles: true }));
    });
  }

  function start() {
    styleStatusPage();
    link = readLink();
    if (!link) {
      status(text("noLink"));
      offerWiki();
      return;
    }
    crypto.subtle.importKey("raw", fromBase64Url(link.key), { name: "AES-GCM" }, false, ["encrypt", "decrypt"]).then(function (imported) {
      key = imported;
      status(text("connecting"));
      connect();
      return boot();
    }).catch(function (error) {
      if (!booted) {
        status(text("failed") + (error && error.message ? error.message : String(error)));
        offerWiki();
      }
    });
  }

  start();
})();
