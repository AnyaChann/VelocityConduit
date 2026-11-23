"use strict";

// Development-only reader for the plugin's shipped example files (src/main/resources/default-commands.yaml and
// default-triggers.yaml), used by the dev mock server to show the same examples a fresh install has. The plugin reads
// these files with its real YAML parser (BoostedYAML); this mirror only has to agree with it on the subset they use, in
// the editor's own format and in the older hand-written style:
//   - block mappings and block sequences, with "- " at the key's own indentation (the editor) or indented under it;
//   - "- key: value" items that open a mapping;
//   - plain, 'single' and "double" quoted scalars, keys included ('1':), and comments, whole-line or after a value;
//   - literal (|, |-, |+) and folded (>) block scalars;
//   - flow sequences of scalars ([a, b]) and the empty [] and {}.
// Scalars follow YAML 1.2's core schema, as SnakeYAML Engine does: true/false, null/~, whole and decimal numbers; anything
// else (03:55 included) is text. Anything outside the subset throws with its line number instead of guessing.

function isBlank(line) { return /^\s*$/.test(line); }
function isComment(line) { return /^\s*#/.test(line); }
function indentOf(line) { return line.length - line.replace(/^ +/, "").length; }

function plain(text) {
  var value = text.replace(/\s+#.*$/, "").trim();
  if (value === "" || value === "~" || value === "null" || value === "Null" || value === "NULL") return null;
  if (/^(true|True|TRUE)$/.test(value)) return true;
  if (/^(false|False|FALSE)$/.test(value)) return false;
  if (/^[-+]?[0-9]+$/.test(value)) return Number(value);
  if (/^[-+]?(\.[0-9]+|[0-9]+(\.[0-9]*)?)([eE][-+]?[0-9]+)?$/.test(value)) return Number(value);
  return value;
}

// A quoted scalar at the start of text: { value, rest } (rest is what follows the closing quote).
function quoted(text, where) {
  if (text.charAt(0) === "'") {
    var out = "";
    for (var i = 1; i < text.length; i++) {
      if (text.charAt(i) === "'") {
        if (text.charAt(i + 1) === "'") { out += "'"; i++; continue; }
        return { value: out, rest: text.slice(i + 1) };
      }
      out += text.charAt(i);
    }
  } else {
    for (var j = 1; j < text.length; j++) {
      if (text.charAt(j) === "\\") { j++; continue; }
      if (text.charAt(j) === '"') return { value: JSON.parse(text.slice(0, j + 1)), rest: text.slice(j + 1) };
    }
  }
  throw new Error(where + ": a quote is not closed");
}

function flowSequence(text, where) {
  var inner = text.trim().replace(/^\[/, "").replace(/\]$/, "").trim();
  if (!inner) return [];
  var items = [];
  var rest = inner;
  while (rest.length) {
    rest = rest.replace(/^\s+/, "");
    if (rest.charAt(0) === "'" || rest.charAt(0) === '"') {
      var q = quoted(rest, where);
      items.push(q.value);
      rest = q.rest.replace(/^\s*,?/, "");
    } else {
      var comma = rest.indexOf(",");
      if (/[\[{]/.test(comma < 0 ? rest : rest.slice(0, comma))) throw new Error(where + ": nested flow collections are not supported");
      items.push(plain(comma < 0 ? rest : rest.slice(0, comma)));
      rest = comma < 0 ? "" : rest.slice(comma + 1);
    }
  }
  return items;
}

function inlineValue(text, where) {
  var value = text.trim();
  if (value.charAt(0) === "'" || value.charAt(0) === '"') {
    var q = quoted(value, where);
    if (q.rest.replace(/\s+#.*$/, "").trim()) throw new Error(where + ": text after a quoted value");
    return q.value;
  }
  if (value.charAt(0) === "[") return flowSequence(value.replace(/\s+#.*$/, ""), where);
  if (/^\{\s*\}$/.test(value.replace(/\s+#.*$/, ""))) return {};
  if (value.charAt(0) === "{") throw new Error(where + ": flow mappings are not supported");
  return plain(value);
}

// "key: rest" or "key:" -> { key, rest } (rest null when nothing follows); null when the line is not a mapping entry.
function splitKey(text, where) {
  if (text.charAt(0) === "'" || text.charAt(0) === '"') {
    var q = quoted(text, where);
    var m = /^\s*:(?:\s+(.*)|\s*)$/.exec(q.rest);
    return m ? { key: String(q.value), rest: m[1] === undefined ? null : m[1] } : null;
  }
  var at = text.search(/:(\s|$)/);
  if (at <= 0 || text.charAt(0) === "#") return null;
  var after = text.slice(at + 1);
  return { key: text.slice(0, at).trim(), rest: after.trim() === "" || /^\s+#/.test(after) ? null : after.trim() };
}

function parseExampleYaml(source) {
  var lines = String(source).replace(/\r\n?/g, "\n").split("\n");
  var at = 0;
  function where(i) { return "line " + (i + 1); }
  function next() {
    while (at < lines.length && (isBlank(lines[at]) || isComment(lines[at]))) at++;
    return at < lines.length ? at : -1;
  }
  function isItem(text) { return text === "-" || text.indexOf("- ") === 0; }

  function blockScalar(header, parentIndent, i) {
    var style = header.charAt(0);
    var chomp = header.charAt(1) === "-" ? "strip" : header.charAt(1) === "+" ? "keep" : "clip";
    var body = [];
    var contentIndent = -1;
    at = i + 1;
    while (at < lines.length) {
      var line = lines[at];
      if (isBlank(line)) { body.push(""); at++; continue; }
      var ind = indentOf(line);
      if (ind <= parentIndent) break;
      if (contentIndent < 0) contentIndent = ind;
      if (ind < contentIndent) break;
      body.push(line.slice(contentIndent));
      at++;
    }
    var trailing = 0;
    while (body.length && body[body.length - 1] === "") { body.pop(); trailing++; }
    var text = style === "|" ? body.join("\n") : body.reduce(function (out, line, k) {
      if (k === 0) return line;
      return out + (line === "" || body[k - 1] === "" ? "\n" : " ") + line;
    }, "");
    if (chomp === "clip") return body.length ? text + "\n" : "";
    if (chomp === "keep") return text + "\n" + new Array(trailing + 1).join("\n");
    return text;
  }

  // The value of "key:" with nothing after it: a nested block (deeper, or a sequence at the key's own indentation).
  function nested(keyIndent) {
    var n = next();
    if (n < 0) return null;
    var ind = indentOf(lines[n]);
    var text = lines[n].slice(ind);
    if (ind > keyIndent) return node(ind);
    if (ind === keyIndent && isItem(text)) return sequence(ind);
    return null;
  }

  function value(rest, keyIndent, i) {
    if (rest === null) { at = i + 1; return nested(keyIndent); }
    if (/^[|>][-+]?\s*(#.*)?$/.test(rest)) return blockScalar(rest.trim(), keyIndent, i);
    at = i + 1;
    return inlineValue(rest, where(i));
  }

  function mapping(indent) {
    var out = {};
    for (var n = next(); n >= 0; n = next()) {
      var ind = indentOf(lines[n]);
      if (ind < indent) break;
      var text = lines[n].slice(ind);
      if (ind > indent) throw new Error(where(n) + ": unexpected indentation");
      if (isItem(text)) break;
      var entry = splitKey(text, where(n));
      if (!entry) throw new Error(where(n) + ": not a 'key: value' line");
      out[entry.key] = value(entry.rest, indent, n);
    }
    return out;
  }

  function sequence(indent) {
    var out = [];
    for (var n = next(); n >= 0; n = next()) {
      var ind = indentOf(lines[n]);
      var text = lines[n].slice(ind);
      if (ind !== indent || !isItem(text)) {
        if (ind > indent) throw new Error(where(n) + ": unexpected indentation");
        break;
      }
      var content = text === "-" ? "" : text.slice(2);
      var contentIndent = indent + 2 + (content.length - content.replace(/^ +/, "").length);
      content = content.trim();
      if (content === "" || /^#/.test(content)) { at = n + 1; out.push(nested(indent)); continue; }
      if (content.charAt(0) !== "[" && content.charAt(0) !== "{" && splitKey(content, where(n))) {
        // "- key: value" opens a mapping whose further keys line up with this first one
        lines[n] = new Array(contentIndent + 1).join(" ") + content;
        at = n;
        out.push(mapping(contentIndent));
        continue;
      }
      if (/^[|>]/.test(content)) { out.push(blockScalar(content, indent, n)); continue; }
      at = n + 1;
      out.push(inlineValue(content, where(n)));
    }
    return out;
  }

  function node(indent) {
    var n = next();
    if (n < 0) return null;
    return isItem(lines[n].slice(indentOf(lines[n]))) ? sequence(indent) : mapping(indent);
  }

  var n = next();
  if (n < 0) return null;
  var root = node(indentOf(lines[n]));
  var left = next();
  if (left >= 0) throw new Error(where(left) + ": unexpected indentation");
  return root;
}

module.exports = { parseExampleYaml: parseExampleYaml };
