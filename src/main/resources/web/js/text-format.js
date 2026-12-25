"use strict";

// M40c: a message text as data. What the server reads as a tag, a colour code or a placeholder is read the same way here, for
// the preview and for the text tools; nothing in this file touches the page. A text is a list of tokens, and every tag
// knows where what it opened ends, so a change never leaves a tag without its partner or cuts one in two.

var TEXT_STYLES = {
  bold: "bold", b: "bold", italic: "italic", i: "italic", em: "italic", underlined: "underlined", u: "underlined",
  strikethrough: "strikethrough", st: "strikethrough", obfuscated: "obfuscated", obf: "obfuscated"
};
var TEXT_ALONE = /^(?:reset|newline|br|keybind|lang|translate|tr|selector|score|nbt)$/; // nothing of theirs has to be closed
var TEXT_PAIRED = /^(?:font|insertion|shadow)$/; // they change nothing the page can show
var TEXT_LEGACY = {
  0: "black", 1: "dark_blue", 2: "dark_green", 3: "dark_aqua", 4: "dark_red", 5: "dark_purple", 6: "gold", 7: "gray",
  8: "dark_gray", 9: "blue", a: "green", b: "aqua", c: "red", d: "light_purple", e: "yellow", f: "white",
  l: "bold", o: "italic", n: "underlined", m: "strikethrough", k: "obfuscated", r: "reset"
};

// What a tag does: "colour", one of the styles, "click", "hover", "alone", "other", or null when the server does not know it.
function textTagFamily(name, args, closing) {
  if (name === "color" || name === "colour" || name === "c") return closing || mcColourOf(args[0]) ? "colour" : null;
  if (mcColourOf(name) || name === "gradient" || name === "rainbow" || name === "transition") return "colour";
  if (name.charAt(0) === "!") return Object.prototype.hasOwnProperty.call(TEXT_STYLES, name.slice(1)) ? TEXT_STYLES[name.slice(1)] : null;
  if (Object.prototype.hasOwnProperty.call(TEXT_STYLES, name)) return TEXT_STYLES[name];
  if (name === "click" || name === "hover") return name;
  return TEXT_ALONE.test(name) ? "alone" : TEXT_PAIRED.test(name) ? "other" : null;
}

// The tag that starts at a "<", or null when it is only that character. A ">" or ":" in quotes belongs to the value.
function textTagAt(text, at) {
  var head = /^<(\/?)([!#]?[a-z0-9_]+)/i.exec(text.slice(at, at + 40));
  if (!head) return null;
  var i = at + head[0].length, args = [], arg = null;
  for (; i < text.length; i++) {
    var c = text.charAt(i);
    if (c === ">") break;
    if (c === "<" || c === "\n") return null;
    if (c === "/" && text.charAt(i + 1) === ">") continue;
    if (c === ":" && text.substr(i + 1, 2) !== "//") { if (arg !== null) args.push(arg); arg = ""; continue; }
    if (arg === null) return null; // a name goes on with ":" or ends
    if ((c === "'" || c === "\"") && text.indexOf(c, i + 1) >= 0) {
      for (i++; i < text.length && text.charAt(i) !== c; i++) {
        if (text.charAt(i) === "\\" && (text.charAt(i + 1) === c || text.charAt(i + 1) === "\\")) i++;
        arg += text.charAt(i);
      }
      if (i >= text.length) return null;
      continue;
    }
    arg += c;
  }
  if (i >= text.length) return null;
  if (arg !== null) args.push(arg);
  var name = head[2].toLowerCase(), family = textTagFamily(name, args, !!head[1]);
  if (!family || (head[1] && family === "alone")) return null;
  return { k: "tag", from: at, to: i + 1, name: name, args: args, family: family, closing: !!head[1], not: name.charAt(0) === "!", single: text.charAt(i - 1) === "/" };
}

// Tokens: {k: "text"|"nl"|"legacy"|"tag", from, to, …}. A placeholder and an escaped sign are texts that stay in one piece
// (whole). Every text knows the tags it is in (inside: their places in the list), every opening tag where it ends (end: the
// place of the token that closes it; closer: the same when that is its own closing tag).
function readText(raw) {
  var text = String(raw === null || raw === undefined ? "" : raw), tokens = [], plain = 0, i = 0, found;
  function flush() { if (i > plain) tokens.push({ k: "text", from: plain, to: i, v: text.slice(plain, i) }); }
  function push(token) { flush(); tokens.push(token); i = plain = token.to; }
  while (i < text.length) {
    var c = text.charAt(i);
    if (c === "\n") push({ k: "nl", from: i, to: i + 1 });
    else if (c === "\\" && /[<&\u00a7]/.test(text.charAt(i + 1))) push({ k: "text", from: i, to: i + 2, v: text.charAt(i + 1), whole: true });
    else if (c === "%" && (found = /^%[a-z0-9_]+(?::[a-z0-9_.-]{1,64})?%/i.exec(text.slice(i, i + 140)))) push({ k: "text", from: i, to: i + found[0].length, v: found[0], whole: true });
    else if ((c === "&" || c === "\u00a7") && (found = /^[&\u00a7](?:#([0-9a-f]{6})|x((?:[&\u00a7][0-9a-f]){6})|([0-9a-fk-or]))/i.exec(text.slice(i, i + 14)))) {
      push({ k: "legacy", from: i, to: i + found[0].length, code: found[3] ? found[3].toLowerCase() : null, hex: found[1] || found[2] ? "#" + (found[1] || found[2].replace(/[&\u00a7]/g, "")).toLowerCase() : null });
    } else if (c === "<" && (found = textTagAt(text, i))) push(found);
    else i++;
  }
  flush();

  var open = [];
  function end(place, at) { tokens[place].end = at; }
  tokens.forEach(function (token, at) {
    if (token.k !== "tag") { token.inside = open.slice(); return; }
    if (token.name === "reset") { while (open.length) end(open.pop(), at); return; }
    if (token.family === "alone") return;
    if (!token.closing) { if (token.single) token.end = at; else open.push(at); return; }
    var match = open.length - 1;
    while (match >= 0 && tokens[open[match]].name !== token.name) match--;
    if (match < 0) { // the server shows it as it is written
      token.k = "text"; token.v = text.slice(token.from, token.to); token.whole = token.stray = true; token.inside = open.slice();
      return;
    }
    while (open.length > match) end(open.pop(), at); // what was opened after it ends with it
    for (var o = at - 1; o >= 0; o--) if (tokens[o].end === at && tokens[o].name === token.name) { tokens[o].closer = at; token.opener = o; }
  });
  while (open.length) end(open.pop(), tokens.length);
  return { text: text, tokens: tokens };
}

function textUsesCodes(text) { return readText(text).tokens.some(function (token) { return token.k === "legacy"; }); }

// ---- changes ----------------------------------------------------------------------------------------------------------
// Each takes a text and what is selected in it (a === b: nothing, so all of it) and gives back {text, a, b}, with the same
// words selected as before.

function textChange(read, a, b) {
  var edits = [], tokens = read.tokens, text = read.text;
  var me = {
    a: a, b: b,
    put: function (at, what) { edits.push({ from: at, to: at, what: what }); },
    cut: function (place) { if (place === undefined || tokens[place].gone) return; tokens[place].gone = true; edits.push({ from: tokens[place].from, to: tokens[place].to, what: "" }); },
    done: function (keepA, keepB) {
      var out = "", at = 0, newA = null, newB = null, order = edits.map(function (edit, i) { edit.i = i; return edit; });
      order.sort(function (x, y) { return x.from - y.from || x.i - y.i; });
      // the selection starts after what is put in front of it and ends before what is put behind it
      order.forEach(function (edit) {
        if (newB === null && (edit.from > keepB || (edit.from === keepB && keepB > keepA))) newB = out.length + Math.max(0, keepB - at);
        if (newA === null && edit.from > keepA) newA = out.length + Math.max(0, keepA - at);
        if (edit.from > at) out += text.slice(at, edit.from);
        out += edit.what;
        at = Math.max(at, edit.to);
      });
      if (newA === null) newA = out.length + Math.max(0, keepA - at);
      if (newB === null) newB = out.length + Math.max(0, keepB - at);
      out += text.slice(at);
      return { text: out, a: newA, b: Math.max(newA, newB) };
    }
  };
  return me;
}

// The selection without the spaces at its ends, and never in the middle of a tag or a placeholder.
function textSelection(read, a, b) {
  if (a === b) return { a: 0, b: read.text.length, all: true };
  var words = read.text.slice(a, b);
  if (words.trim()) { a += words.length - words.trimStart().length; b -= words.length - words.trimEnd().length; }
  read.tokens.forEach(function (token) {
    if (token.k === "text" && !token.whole) return;
    if (a > token.from && a < token.to) a = token.from;
    if (b > token.from && b < token.to) b = token.to;
  });
  return { a: a, b: b, all: false };
}

function textEndOf(read, token) { return token.end < read.tokens.length ? read.tokens[token.end].from : read.text.length; }
function textPairEnd(read, token) { return token.closer !== undefined ? read.tokens[token.closer].to : textEndOf(read, token); }
function textIsInside(read, token, a, b) { return token.from >= a && textPairEnd(read, token) <= b; }
function textWords(read, a, b) { return read.tokens.filter(function (token) { return token.k === "text" && token.to > a && token.from < b && read.text.slice(Math.max(a, token.from), Math.min(b, token.to)).trim(); }); }

// Someone who selects "Hi" in <red>Hi</red> means the red word: the tags of that family that stand right around it are taken in.
function textGrow(read, a, b, family) {
  var best = { a: a, b: b };
  for (;;) {
    var opener = read.tokens.filter(function (token) { return token.k === "tag" && token.to === a && !token.closing && token.family !== "alone" && textEndOf(read, token) === b; })[0];
    if (!opener) return best;
    a = opener.from;
    b = textPairEnd(read, opener);
    if (opener.family === family) best = { a: a, b: b };
  }
}

// The tags of a family that open and close within the selection; for "No colour" and the like also with what they colour.
function textCutInside(read, change, family) {
  read.tokens.forEach(function (token, at) {
    if (token.k !== "tag" || token.closing || token.family !== family || !textIsInside(read, token, change.a, change.b)) return;
    change.cut(at);
    change.cut(token.closer);
  });
}

// Puts a tag around the selection. A tag whose partner lies outside of it cuts it into parts, and each part gets its own;
// a part that has it already (has(from, to)) is left as it is.
function textWrap(read, change, open, close, has) {
  var from = null, to = null, name = /^<([^:>]+)/.exec(open)[1];
  function part() {
    if (from !== null && textWords(read, from, to).length && !(has && has(from, to))) {
      change.put(from, open);
      // a closing tag that closed nothing would close the new one: it stays the text it was
      read.tokens.forEach(function (token) { if (token.stray && token.name === name && token.from >= from && token.to <= to) change.put(token.from, "\\"); });
      change.put(to, close);
    }
    from = null;
  }
  read.tokens.forEach(function (token) {
    if (token.to <= change.a || token.from >= change.b) return;
    var breaks = token.k === "tag" && !token.gone && (token.name === "reset" || (token.closing ? read.tokens[token.opener].from < change.a
      : token.family !== "alone" && (textPairEnd(read, token) > change.b || (token.closer === undefined && token.end === read.tokens.length && change.b < read.text.length))));
    if (breaks) { part(); return; }
    if (from === null) from = Math.max(change.a, token.from);
    to = Math.min(change.b, token.to);
  });
  part();
}

function textOpenAt(read, at) { // the innermost tag that is open at a place in the text
  var top = null;
  read.tokens.forEach(function (token) { if (token.k === "tag" && !token.closing && token.family !== "alone" && token.to <= at && textEndOf(read, token) >= at && !(token.end < read.tokens.length && read.tokens[token.end].to <= at)) top = token; });
  return top;
}

// Takes a style or a colour from the selection only: a pair that reaches out of it is closed before it and opened again
// behind it, or, where other tags stand in between, it is switched off for the selection (instead).
function textTakeAway(read, change, family, instead) {
  var words = textWords(read, change.a, change.b), pairs = [];
  words.forEach(function (word) {
    word.inside.forEach(function (at) {
      var token = read.tokens[at];
      if (token.family === family && !token.not && pairs.indexOf(at) < 0 && !textIsInside(read, token, change.a, change.b)) pairs.push(at);
    });
  });
  var plan = pairs.map(function (at) {
    var token = read.tokens[at], ends = textEndOf(read, token);
    var left = textWords(read, token.to, change.a).length > 0, right = ends > change.b && textWords(read, change.b, ends).length > 0;
    return { at: at, left: left, right: right, clean: (!left || textOpenAt(read, change.a) === token) && (!right || textOpenAt(read, change.b) === token) };
  });
  textCutInside(read, change, family);
  if (plan.length > 1 || (plan[0] && !plan[0].clean)) { textWrap(read, change, instead, instead.replace("<", "</")); return; }
  plan.forEach(function (one) {
    var token = read.tokens[one.at];
    if (one.left) change.put(change.a, "</" + token.name + ">"); else change.cut(one.at);
    if (one.right) change.put(change.b, read.text.slice(token.from, token.to)); else change.cut(token.closer);
  });
}

function textHasStyle(read, a, b, style) {
  var words = textWords(read, a, b);
  return words.length > 0 && words.every(function (word) {
    for (var i = word.inside.length - 1; i >= 0; i--) {
      var token = read.tokens[word.inside[i]];
      if (token.family === style && !token.gone) return !token.not;
    }
    return false;
  });
}

// Which of the styles all of the selected words have.
function textStylesOf(text, a, b) {
  var read = readText(text), at = textSelection(read, a, b), out = {};
  ["bold", "italic", "underlined", "strikethrough"].forEach(function (style) { out[style] = textHasStyle(read, at.a, at.b, style); });
  return out;
}

// The colour all of the selected words have, as its tag is written ("red", "gradient:#ff0000:#00ff00"), or null.
function textColourOf(text, a, b) {
  var read = readText(text), at = textSelection(read, a, b);
  return textColourIn(read, at.a, at.b);
}

function textColourIn(read, a, b) {
  var found = textWords(read, a, b).map(function (word) {
    var tags = word.inside.map(function (place) { return read.tokens[place]; }).filter(function (token) { return token.family === "colour" && !token.gone; });
    var tag = tags[tags.length - 1];
    return !tag ? null : /^(?:c|colou?r)$/.test(tag.name) ? tag.args[0].toLowerCase() : [tag.name].concat(tag.args).join(":");
  });
  return found.length && found.every(function (one) { return one === found[0]; }) ? found[0] : null;
}

function textStart(text, a, b, family) {
  var read = readText(text), at = textSelection(read, a, b), grown = textGrow(read, at.a, at.b, family);
  var change = textChange(read, grown.a, grown.b);
  change.finish = function () { return at.all ? change.done(a, a) : change.done(at.a, at.b); };
  change.read = read;
  return change;
}

function textToggleStyle(text, a, b, style) {
  if (!text) return { text: "<" + style + "></" + style + ">", a: style.length + 2, b: style.length + 2 };
  var change = textStart(text, a, b, style);
  if (textHasStyle(change.read, change.a, change.b, style)) textTakeAway(change.read, change, style, "<!" + style + ">");
  else { textCutInside(change.read, change, style); textWrap(change.read, change, "<" + style + ">", "</" + style + ">", function (from, to) { return textHasStyle(change.read, from, to, style); }); }
  return change.finish();
}

// tag: "red", "#ff8800", "gradient:#ff0000:#00ff00", or null for no colour.
function textSetColour(text, a, b, tag) {
  var name = tag && tag.split(":")[0];
  if (!text) return tag ? { text: "<" + tag + "></" + name + ">", a: tag.length + 2, b: tag.length + 2 } : { text: "", a: 0, b: 0 };
  var change = textStart(text, a, b, "colour");
  if (tag) { textCutInside(change.read, change, "colour"); textWrap(change.read, change, "<" + tag + ">", "</" + name + ">", function (from, to) { return textColourIn(change.read, from, to) === tag; }); }
  else textTakeAway(change.read, change, "colour", "<white>");
  return change.finish();
}

// The link (family "click") or the hover text ("hover") that the selection, or the caret, is in or touches: a link is always
// changed as a whole.
function textLinkRange(read, a, b, family) {
  var at = a === b ? { a: a, b: b } : textSelection(read, a, b), first = null;
  read.tokens.forEach(function (token) {
    if (token.k !== "tag" || token.closing || token.family !== family) return;
    var from = token.from, to = textPairEnd(read, token);
    if (at.a === at.b ? at.a < from || at.a > to : to <= at.a || from >= at.b) return;
    first = first || token;
    at.a = Math.min(at.a, from);
    at.b = Math.max(at.b, to);
  });
  return { a: at.a === at.b ? 0 : at.a, b: at.a === at.b ? read.text.length : at.b, tag: first };
}

function textLinkAt(text, a, b, family) {
  var tag = textLinkRange(readText(text), a, b, family).tag;
  return tag ? { action: String(tag.args[0] || "").toLowerCase(), value: tag.args.slice(1).join(":") } : null;
}

// The words a change is for, as they are read; "" when that is the whole text. A link (family) is changed whole.
function textMeant(text, a, b, family) {
  var read = readText(text), at = family ? textLinkRange(read, a, b, family) : textSelection(read, a, b);
  function said(from, to) { return textWords(read, from, to).map(function (token) { return text.slice(Math.max(from, token.from), Math.min(to, token.to)); }).join("").replace(/\s+/g, " ").trim(); }
  var words = said(at.a, at.b);
  return words === said(0, text.length) ? "" : words;
}

function textQuote(value) { return "'" + String(value).replace(/\\/g, "\\\\").replace(/'/g, "\\'") + "'"; }

// action: "open_url", "run_command", "suggest_command" (a click) or "show_text" (hover); no value takes the link away.
function textSetLink(text, a, b, action, value) {
  var family = action === "show_text" ? "hover" : "click", read = readText(text), at = textLinkRange(read, a, b, family);
  var open = "<" + family + ":" + action + ":" + textQuote(value) + ">", close = "</" + family + ">";
  if (!text) return value ? { text: open + close, a: open.length, b: open.length } : { text: "", a: 0, b: 0 };
  var change = textChange(read, at.a, at.b), all = textSelection(read, a, b);
  textCutInside(read, change, family);
  if (value) textWrap(read, change, open, close);
  return a === b ? change.done(a, a) : change.done(all.a, all.b);
}

// Puts a placeholder behind what is selected; with an argument in it (%random:1-100%) the argument is selected, to be typed over.
function textInsert(text, a, b, what) {
  readText(text).tokens.forEach(function (token) { if ((token.k !== "text" || token.whole) && b > token.from && b < token.to) b = token.to; });
  var argument = /^%[a-z0-9_]+:([^%]*)%$/i.exec(what), end = b + what.length;
  return { text: text.slice(0, b) + what + text.slice(b), a: argument ? end - 1 - argument[1].length : end, b: argument ? end - 1 : end };
}

// ---- & codes ------------------------------------------------------------------------------------------------------------
// The same look written with tags. A colour code ends the styles before it, as in the game; a tag that is there already
// never ends up crossed with a new one.
function textCodesToTags(text) {
  var out = "", colour = null, styles = [], open = [];
  function close(keep) { while (open.length > keep) out += "</" + open.pop() + ">"; }
  function settle() {
    var want = (colour ? [colour] : []).concat(styles), same = 0;
    while (same < open.length && open[same] === want[same]) same++;
    close(same);
    want.slice(same).forEach(function (name) { out += "<" + name + ">"; open.push(name); });
  }
  readText(text).tokens.forEach(function (token) {
    if (token.k === "legacy") {
      var name = token.hex || TEXT_LEGACY[token.code];
      if (name === "reset") { colour = null; styles = []; }
      else if (TEXT_STYLES[name]) { if (styles.indexOf(name) < 0) styles.push(name); }
      else { colour = name; styles = []; }
      return;
    }
    if (token.k === "tag") {
      if (token.family !== "alone" || token.name === "reset") close(0);
      if (token.name === "reset") { colour = null; styles = []; }
    } else if (token.k === "text") settle();
    out += String(text).slice(token.from, token.to);
  });
  close(0);
  return out;
}
