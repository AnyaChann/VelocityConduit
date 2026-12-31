"use strict";

// Animations in words and in the list of actions: the line that says what one looks like, the way into its creator, and the
// way there from a text that does not move yet.
function animWayName(id, going) { return t("registry.option." + (going ? "out" : "in") + "." + id); }
function animLookName(id) { return t("registry.option.while." + id); }
function animPlaceName(id) { return t("registry.option.show." + id); }
function animSeenBy(v) { return v.to === "everyone" || v.to === "server" ? t("ui.animation.seenBy." + v.to) : ""; } // who sees it besides the player it runs for
function animAlone() { return !tree.local && state.kind !== "commands" && !!((state.detail || {}).trigger || {}).proxyWide; } // the trigger runs for no player in particular

// ---- in words ------------------------------------------------------------------------------------------------------------
function animLower(words) { return words.charAt(0).toLowerCase() + words.slice(1); }
function animWords(parts) { return parts.filter(Boolean).map(function (one, at) { return at ? animLower(one) : one; }).join(", "); } // "Typewriter, shine"
function animSeconds(ms) { return ms >= 60000 ? animClock(Math.round(ms / 1000), ms / 1000) : t("ui.animation.seconds", { n: formatNumber(Math.round(ms / 10) / 100) }); }
function animText(v) { return v.frames ? animSay(animFrameLines(v.frames)[0].text).trim() : String(v.text || "").split("\n").map(animSay).join(" / "); } // as one reads it
function animWhere(v) { return animWords([t("registry.actionType.animation.label"), animPlaceName(animSettings(v).show), animSeenBy(v)]); }
function animMoves(v) {
  var s = animSettings(v), out = [];
  if (v.frames) return tn("ui.animation.frames", animFrameLines(v.frames).length);
  if (s.comes !== "none") out.push(animWayName(s.comes));
  if (/<count>|<bar>/.test(v.text || "")) out.push(t("ui.animation.countdown"));
  if (s.does !== "none") out.push(animLookName(s.does));
  if (s.goes !== "none" && s.goes !== "fade") out.push(animWayName(s.goes, true));
  return animWords(out.length ? out : [animLookName("none")]);
}
function animSummary(v) { return animWords([animPlaceName(animSettings(v).show), animSeenBy(v)]) + ": " + (animText(v) || "\u2026") + " (" + animLower(animMoves(v)) + ")"; }

// Its step under the actions: the text as it stands in the game, and in words where it is and how it moves.
function animStep(v, text) {
  var s = animSettings(v), long = animClock(Math.max(1, Math.round(s.stay / 1000)), s.stay / 1000), box = el("div", { class: ANIM_PLACES[s.show] > 1 ? "sim-title" : "sim-chat" }), lines = el("div", { class: s.show === "subtitle" ? "sim-subtitle" : "" });
  (v.frames ? [animFrameLines(v.frames)[0].text] : String(v.text || "").split("\n")).filter(function (one) { return one.trim(); }).forEach(function (one) {
    lines.appendChild(el("div", null, [text(one.replace(/<count>/g, long).replace(/<bar>/g, "|".repeat(ANIM_BAR)), true)]));
  });
  box.appendChild(lines);
  return box;
}
function animStepWords(v, together) { // together: it begins with the one before it
  return animWords([animWhere(v), together ? t("ui.animation.together") : ""]) + ": " + animLower(animMoves(v)) + ", " + animSeconds(animLine(v).lasts);
}

// ---- in the list of actions ------------------------------------------------------------------------------------------------
// What the list says of each action: its own line, and of an animation where it stands and how it moves.
function animListed(items) {
  var groups = animGroups(items, animAlone());
  return items.map(function (item, at) {
    if (groups[at] < 0) return str(item.line);
    return groups[at] === at ? animSummary(item.fields) : t("ui.animation.sameTime", { line: animLower(animSummary(item.fields)) });
  });
}

// A text that does not move yet, as an animation: its words, its times and its colours come along.
var ANIM_FROM = {
  title: function (f) {
    function span(key, usual) { return animSpan((f[key] && Number(f[key]) >= 0 ? Number(f[key]) : usual) * ANIM_TICK); }
    var times = { stay: span("stay", 70), "out-time": span("fade-out", 20) }, big = Object.assign({ show: "title", text: f.title || "", "in": "unfold", "while": "shine" }, times);
    return (f.title || !f.subtitle ? [big] : []).concat(f.subtitle ? Object.assign({ show: "subtitle", text: f.subtitle, "in": "words" }, times) : []);
  },
  actionbar: function (f) { return [{ show: "actionbar", text: f.message, "in": "typewriter", cursor: "_" }]; },
  bossbar: function (f) { return [{ show: "bossbar", text: f.message, "in": "sweep", "while": "shine", stay: f.duration || "10s", out: "none", color: f.color || "", overlay: f.overlay || "", progress: f.progress || "" }]; }
};

// Opens the creator for the action at a place of the list, with the animations that play together with it, or for one more
// after the last (at: null). place: which list it is (ways.js). made: lines to begin with instead of what stands there.
function animOpen(items, at, made, place) {
  var from = at === null ? items.length : at, count = at === null ? 0 : 1, groups = at === null || made ? [] : animGroups(items, animAlone()), stored = null;
  if (groups[at] >= 0) {
    from = groups[at];
    count = groups.filter(function (first) { return first === from; }).length;
    stored = items.slice(from, from + count).map(function (item, place) { return { fields: item.fields, was: from + place }; });
  } else if (made) stored = made.map(function (fields, place) { return { fields: fields, was: at !== null && !place ? at : undefined }; }); // the first one keeps what else was written there
  tree.sendTo = place = place || mainPlace();
  openAnimation(stored, {
    editing: at !== null, made: !!made, was: at === null ? undefined : at, at: groups[at] >= 0 ? at - from : 0, tab: !made ? null : made[0].text ? "in" : "text",
    done: function (list, asker) { mutate({ op: "replace", part: place.part, slot: place.slot, index: from, count: count, list: list.map(function (one) { return { type: "animation", fields: one.fields, was: one.was }; }) }, asker); }
  });
}
