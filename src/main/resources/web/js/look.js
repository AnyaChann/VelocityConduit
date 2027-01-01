// How Weditor looks here (config.yaml, editor.look): the colours of the line in each state of the session, how long the page takes
// to grow after signing in, and whether anything moves at all. The server writes it on the body of the page, so it is known before
// anything is drawn.
//
// Of a colour that somebody chose only the hue is theirs to answer for: on each of the two themes it is made darker or lighter until
// it can be seen there, and what else it needs (the light that runs along the line, the figures of the clock) is made from it.
var LOOK_STATES = { normal: "ok", warning: "warn", critical: "out" }; // the names of their colours in css/tokens.css
var LOOK_OWN = { normal: ["#2ccaf2", "#1ee07e"], warning: ["#ffe04a", "#ff8f2a"], critical: ["#ff8a5c", "#f5307a"] }; // what auto stands for
var LOOK_GROUNDS = { dark: "#161c26", light: "#f7f8fa" }; // --panel
var LOOK = null, lookStill = null; // lookStill: the parts of the style that hold where motion is reduced

function lookOf(given) {
  var colours = given && given.colors || {};
  return {
    colors: { normal: colours.normal || "auto", warning: colours.warning || "auto", critical: colours.critical || "auto" },
    grow: given && given.grow >= 0 ? +given.grow : 2500,
    animations: !given || given.animations !== false,
    sliding: !given || given.sliding !== false,
    pictures: !!given && given.pictures === true
  };
}

// "auto", "#2fb5ea" or "#2fb5ea #3ddc84": the colours in it, none for auto, or null when it is something else
function lookColours(text) {
  var parts = String(text === null || text === undefined ? "" : text).trim().toLowerCase().split(/[\s,]+/);
  if (parts.length === 1 && parts[0] === "auto") return [];
  if (parts.length > 2 || !parts.every(function (part) { return /^#(?:[0-9a-f]{3}|[0-9a-f]{6})$/.test(part); })) return null;
  return parts.map(function (part) { return part.length === 4 ? "#" + part.slice(1).replace(/./g, "$&$&") : part; });
}
function lookRgb(hex) { return [1, 3, 5].map(function (at) { return parseInt(hex.slice(at, at + 2), 16); }); }
function lookHex(rgb) { return "#" + rgb.map(function (one) { return ("0" + Math.round(one).toString(16)).slice(-2); }).join(""); }
function lookMix(from, to, part) { var a = lookRgb(from), b = lookRgb(to); return lookHex(a.map(function (one, i) { return one + (b[i] - one) * part; })); }
function lookLight(hex) {
  var rgb = lookRgb(hex).map(function (one) { one /= 255; return one <= .04045 ? one / 12.92 : Math.pow((one + .055) / 1.055, 2.4); });
  return .2126 * rgb[0] + .7152 * rgb[1] + .0722 * rgb[2];
}
function lookContrast(a, b) { a = lookLight(a); b = lookLight(b); return (Math.max(a, b) + .05) / (Math.min(a, b) + .05); }
// the nearest tone of it that stands out enough from the page
function lookSeen(hex, theme, least) {
  for (var part = 0, tone = hex; part < 1; part += .04) {
    tone = lookMix(hex, theme === "dark" ? "#ffffff" : "#000000", part);
    if (lookContrast(tone, LOOK_GROUNDS[theme]) >= least) break;
  }
  return tone;
}
// All that one state needs on one theme: both ends of the line and its middle, what runs along it, and the clock's figures
function lookTones(colours, theme) {
  var a = lookSeen(colours[0], theme, 3), b = lookSeen(colours[colours.length - 1], theme, 3), on = lookSeen(lookMix(a, b, .5), theme, 3);
  var most = Math.max.apply(null, lookRgb(on).concat(1)), full = lookHex(lookRgb(on).map(function (one) { return one * 255 / most; }));
  return { a: a, on: on, b: b, spark: theme === "dark" ? lookMix(on, "#ffffff", .65) : lookMix(on, full, .75), ink: lookSeen(on, theme, 4.6), "ink-strong": lookSeen(on, theme, 7) };
}

function applyLook(given) {
  var root = document.documentElement, link = document.querySelector('link[rel="stylesheet"]'), sheet = null;
  LOOK = lookOf(given);
  if (typeof gamePicturesLook === "function") gamePicturesLook();
  root.toggleAttribute("data-still", !LOOK.animations);
  root.toggleAttribute("data-no-slide", !LOOK.sliding);
  try { sheet = link && link.sheet && link.sheet.cssRules && link.sheet; } catch (ignored) {}
  if (!sheet) return;
  if (!lookStill) lookStill = Array.prototype.filter.call(sheet.cssRules, function (rule) { return rule.media && /prefers-reduced-motion/.test(rule.media.mediaText); });
  lookStill.forEach(function (rule) { rule.media.mediaText = LOOK.animations ? "(prefers-reduced-motion: reduce)" : "all"; });
  for (var i = sheet.cssRules.length - 1; i >= 0 && sheet.cssRules[i].vcLook; i--) sheet.deleteRule(i);
  function words(theme) {
    return Object.keys(LOOK_STATES).map(function (state) {
      var colours = lookColours(LOOK.colors[state]), name = LOOK_STATES[state];
      if (!colours || !colours.length) return "";
      var tones = lookTones(colours, theme);
      return Object.keys(tones).filter(function (tone) { return state !== "normal" || !/^ink/.test(tone); }).map(function (tone) { return "--" + name + "-" + tone + ":" + tones[tone] + ";"; }).join("");
    }).join("");
  }
  var dark = words("dark"), light = words("light");
  if (!dark) return;
  [":root{" + dark + "}", '@media (prefers-color-scheme: light){:root:not([data-theme="dark"]){' + light + "}}", ':root[data-theme="light"]{' + light + "}"].forEach(function (rule) {
    var at = sheet.insertRule(rule, sheet.cssRules.length);
    sheet.cssRules[at].vcLook = true;
  });
}
(function () {
  var given = null;
  try { given = JSON.parse(document.body.getAttribute("data-look")); } catch (ignored) {}
  applyLook(given);
})();
