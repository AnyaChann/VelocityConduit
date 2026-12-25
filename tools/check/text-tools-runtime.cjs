"use strict";

// The text tools without a browser (optional tool, like web-validation-runtime.cjs): runs js/text-format.js in Node. Covers
// M40c: every case of fixtures/text-tools.json still gives the text that is written there, and what a change must keep: the
// same letters, the same words selected, nothing changed by doing it to a text with & codes in the wrong way. What those
// texts look like in the game is for M40TextCheck, which reads the same cases with the server's own parser.
//
// VC_UPDATE_FIXTURES=1 writes the cases anew. VC_TEXT_CASES=5000 VC_TEXT_OUT=<file> writes that many made-up ones to a file,
// for M40TextCheck with VC_TEXT_FIXTURE=<file>.

var fs = require("fs");
var path = require("path");
var vm = require("vm");

var root = path.resolve(__dirname, "..", "..");
var scripts = path.join(root, "src", "main", "resources", "web", "js");
var fixture = path.join(__dirname, "fixtures", "text-tools.json");
var page = vm.createContext({});
var preview = fs.readFileSync(path.join(scripts, "preview.js"), "utf8");
vm.runInContext(preview.slice(preview.indexOf("var MC_COLOURS"), preview.indexOf("function mcAppendSegments(")), page);
vm.runInContext(fs.readFileSync(path.join(scripts, "text-format.js"), "utf8"), page);

var passed = 0, failed = 0;
function check(ok, name, extra) {
  if (ok) passed++; else failed++;
  if (!ok || !extra) console.log((ok ? "  ok    " : "  FAIL  ") + name + (ok ? "" : "  " + extra));
}

var CODES = [
  "&aHi &lthere &cred", "&l&aHi", "\u00a76Shop&r done", "&#ff8800Hex", "&x&f&f&8&8&0&0Hex &7gray", "Fish \\& chips &e%player_name%", "&n&lUnder &rx", "&a&lA&a B", "&1&2&3x", "&k&m&nx&o y",
  "&7Your ping is &a%player_ping%&7ms", "&aone\n&btwo\nthree", "no codes & here", "&a", "&lb&r&r&lb", "&eUsage: /msg <player> text", "&fA&Bb", "&a \\<red> &l5 < 6 > 4", "Hi &c%random:1-6%&r!", "&a&a&aa",
  "&a<click:run_command:'/x'>go</click> on", "<bold>x &cy</bold> z", "<red>a&lb</red>c&rd", "&a<br>b", "<click:open_url:'https://x.y/?a=1&b=2'>&ago</click>", "&la<reset>b"
];
// [what is done, its value, the text with [ ] around what is selected; without them nothing is]
var CHANGES = [
  ["bold", null, "Hello [world] x"], ["bold", null, "Hello <bold>[world]</bold> x"], ["bold", null, "<bold>He[ll]o</bold>"], ["bold", null, "<bold><red>He[ll]o</red></bold>"],
  ["bold", null, "<bold>He[llo</bold> you]"], ["bold", null, "<red>He[llo</red> you] there"], ["italic", null, "a<reset>[b<reset>c] <red>d"], ["bold", null, "Hi [pla%player_na]me% x"],
  ["bold", null, "[<gray>Your ping] is <green>%player_ping%ms"], ["underlined", null, "one\ntwo"], ["strikethrough", null, "<!strikethrough>a</!strikethrough>b"], ["bold", null, "<bold>all of it"],
  ["bold", null, "<bold>a <italic>b [c] d</italic></bold> e"], ["italic", null, "<i>a</i><b>[b]</b>"], ["bold", null, "Use [\\<red>] here"], ["bold", null, "no <tag> [here]"],
  ["colour", "gold", "<red>Hi</red> there"], ["colour", "gold", "<red>[Hi]</red> there"], ["colour", "gold", "<red><bold>[Hi]</bold></red> there"], ["colour", "gold", "<gray>Your ping is <green>[%player_ping%]ms"],
  ["colour", "gold", "<gray>Your ping is <green>%player_ping%ms"], ["colour", "#ff8800", "<gold>a [b</gold> c]"], ["colour", "gradient:#ffd54a:#ff7a18", "Hello %player_name%"], ["colour", "red", "<red>a [b] c</red>"],
  ["colour", null, "<red>a [b] c</red>"], ["colour", null, "<red><bold>a [b] c</bold></red>"], ["colour", null, "<red>a b c</red>"], ["colour", null, "<color:red>a</color><#00ff00>b</#00ff00>"], ["colour", null, "[<red>a] b"],
  ["open_url", "https://x.y/?a=1&b=2", "Join our [Discord] now"], ["run_command", "/it's", "Join <click:open_url:'https://x'>our [Dis]cord</click> now"], ["open_url", "", "Join <click:open_url:'https://x'>our Discord</click> now"],
  ["show_text", "<red>it's</red> \\ %player_name%", "[<gold>Hover]</gold> me"], ["suggest_command", "/msg ", "<hover:show_text:'x'>[a]</hover> b"], ["show_text", "new", "<click:run_command:'/a'><hover:show_text:'old'>a [b] c</hover></click>"]
];

function change(op, value, text, a, b) {
  if (op === "colour") return page.textSetColour(text, a, b, value);
  if (/_/.test(op)) return page.textSetLink(text, a, b, op, value);
  return page.textToggleStyle(text, a, b, op);
}

// how many letters a player sees before a place in the text
function letters(text, at) {
  return page.readText(text).tokens.reduce(function (sum, token) {
    if (token.k === "nl" || token.name === "newline" || token.name === "br") return sum + (token.to <= at ? 1 : 0);
    if (token.k !== "text") return sum;
    return sum + (token.whole ? (token.to <= at ? token.v.length : 0) : Math.max(0, Math.min(at, token.to) - token.from));
  }, 0);
}

function run(op, value, text, a, b) {
  var read = page.readText(text), at = page.textSelection(read, a, b), was = op === "colour" || /_/.test(op) ? null : page.textHasStyle(read, at.a, at.b, op), out = change(op, value, text, a, b);
  return { op: op, value: value, text: text, a: a, b: b, on: was === null ? undefined : !was, from: letters(text, at.a), to: letters(text, at.b), out: out.text, outA: out.a, outB: out.b };
}

// made up texts: tags that cross, that are never closed, that stand alone, and every kind of sign in between
function made(count, seed) {
  var cases = [], state = seed;
  function next(max) { state = (state * 1103515245 + 12345) % 2147483648; return Math.floor(state / 65536) % max; }
  function one(list) { return list[next(list.length)]; }
  var PARTS = ["a", "bc ", "Hi", " ", "\n", "%player_name%", "%random:1-6%", "\\<", "\\&", "<b>", "</b>", "<bold>", "</bold>", "<!bold>", "</!bold>", "<i>", "</i>", "<red>", "</red>", "<#12ab34>", "</#12ab34>",
    "<color:blue>", "</color>", "<reset>", "<br>", "<click:run_command:'/x &a > y'>", "</click>", "<hover:show_text:'<red>it\\'s'>", "</hover>", "<underlined>", "</underlined>", "<foo>", "<", ">", "& ", "'", "<gradient:red:blue>", "</gradient>", "<font:uniform>", "</font>"];
  var OPS = [["bold", null], ["bold", null], ["italic", null], ["underlined", null], ["strikethrough", null], ["colour", "gold"], ["colour", "#ff8800"], ["colour", null], ["colour", null], ["open_url", "https://x.y/?a=1&b=2"], ["run_command", ""], ["show_text", "it's <b>here"]];
  while (cases.length < count) {
    var text = "", parts = 2 + next(9);
    while (parts--) text += one(PARTS);
    var a = next(text.length + 1), b = a + next(text.length + 1 - a), op = one(OPS);
    cases.push(run(op[0], op[1], text, a, b));
  }
  return cases;
}

function build(count) {
  return {
    codes: CODES.map(function (text) { return { text: text, out: page.textCodesToTags(text) }; }),
    changes: CHANGES.map(function (one) {
      var a = Math.max(0, one[2].indexOf("[")), b = one[2].indexOf("[") < 0 ? 0 : one[2].indexOf("]") - 1;
      return run(one[0], one[1], one[2].replace(/[\[\]]/g, ""), a, b);
    }).concat(made(count, 20261225))
  };
}

if (process.env.VC_TEXT_OUT) { fs.writeFileSync(process.env.VC_TEXT_OUT, JSON.stringify(build(Number(process.env.VC_TEXT_CASES) || 5000))); process.exit(0); }

var now = build(120);
if (process.env.VC_UPDATE_FIXTURES) {
  fs.writeFileSync(fixture, "{\n\"codes\": [\n" + now.codes.map(function (one) { return JSON.stringify(one); }).join(",\n") + "\n],\n\"changes\": [\n" + now.changes.map(function (one) { return JSON.stringify(one); }).join(",\n") + "\n]\n}\n");
}
var stored = JSON.parse(fs.readFileSync(fixture, "utf8"));
["codes", "changes"].forEach(function (part) {
  var wrong = stored[part].map(function (one, at) { return JSON.stringify(one) === JSON.stringify(now[part][at]) ? null : JSON.stringify(one) + " but now " + JSON.stringify(now[part][at]); }).filter(Boolean);
  check(!wrong.length && stored[part].length === now[part].length, stored[part].length + " cases of " + part + " give what is written in the fixture", wrong[0]);
});

// the same words are selected afterwards, and doing it again takes a style away again
var many = made(4000, 7), lost = many.filter(function (one) { return one.a !== one.b && letters(one.out, one.outA) !== one.from || one.a !== one.b && letters(one.out, one.outB) !== one.to; });
check(!lost.length, "4000 changes keep the same words selected", JSON.stringify(lost[0]));
var stuck = many.filter(function (one) { return one.on === true && one.a !== one.b && page.textWords(page.readText(one.text), one.a, one.b).length; }).filter(function (one) {
  var back = run(one.op, one.value, one.out, one.outA, one.outB);
  return back.on !== false;
});
check(!stuck.length, "a style that was put on is seen as on, and the same press takes it away", JSON.stringify(stuck[0]));
var plain = many.filter(function (one) { return page.textCodesToTags(one.text) !== one.text; });
check(!plain.length, "a text without codes stays as it is", JSON.stringify(plain[0]));
var twice = CODES.filter(function (text) { return page.textUsesCodes(page.textCodesToTags(text)); });
check(!twice.length, "no code is left after the change to tags", JSON.stringify(twice[0]));

function insert(text, a, b, what) { var got = page.textInsert(text, a, b, what); return got.text.slice(0, got.a) + "[" + got.text.slice(got.a, got.b) + "]" + got.text.slice(got.b); }
check(insert("Hi  x", 3, 3, "%player_name%") === "Hi %player_name%[] x", "a placeholder goes in where the caret is", "" + insert("Hi  x", 3, 3, "%player_name%"));
check(insert("Roll", 0, 4, "%random:1-100%") === "Roll%random:[1-100]%", "its argument is selected, to be typed over", "" + insert("Roll", 0, 4, "%random:1-100%"));
check(insert("<red>x", 2, 2, "%time%") === "<red>%time%[]x", "it never goes into a tag", "" + insert("<red>x", 2, 2, "%time%"));

var long = ""; while (long.length < 20000) long += "<red>Hi <bold>%player_name%</bold> &a x</red> ";
var began = Date.now(); page.textSetColour(long, 0, 0, "gold"); page.textCodesToTags(long); page.mcParseLines(long);
check(Date.now() - began < 1500, "a text of 20,000 characters takes no time to speak of", (Date.now() - began) + " ms");
var hostile = "<a:".repeat(4000) + "<click:'".repeat(3000) + "<".repeat(5000);
began = Date.now(); page.readText(hostile);
check(Date.now() - began < 1500, "neither does one made to be slow", (Date.now() - began) + " ms");

console.log("\n" + passed + " passed, " + failed + " failed");
process.exit(failed ? 1 : 0);
