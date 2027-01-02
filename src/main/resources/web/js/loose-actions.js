"use strict";

// M43f: the actions of an item in a menu, or of a button in a dialog, while its creator is open. They are the same rows, forms and
// branches as those of a definition (js/ways.js, js/branches.js), drawn from a tree of their own: `tree` is this one as long as it is on the
// page. Every change is worked out by the server (POST /api/actions/loose) and comes back as it would be written; it is kept with the
// whole menu.

function treeRoot() { return tree.local ? tree.local.host : document.getElementById("stages"); }
function looseDepth() { var deep = 0; for (var at = tree; at.local; at = at.local.outer) deep++; return deep; }

// What a list posts its changes to, and where the answer goes
function treePost(body) {
  if (!tree.local) return api("/api/" + state.kind + "/" + encodeURIComponent(state.detail.name) + "/actions", { method: "POST", body: body });
  var mine = tree.local;
  return api("/api/actions/loose", { method: "POST", body: Object.assign({ kind: state.kind, list: mine.list }, body) });
}
function looseMutate(body, asker) {
  var mine = tree, local = mine.local, place = { part: "", slot: body.slot || "actions" };
  asker = asker || local.asker; local.asker = null;
  if (local.busy) { if (asker) asker.failed(null); return; }
  local.busy = true;
  body.slot = place.slot;
  mine.saving.then(function () { return treePost(body); }).then(function (resp) {
    local.busy = false;
    if (tree === mine) {
      looseTake(resp);
      settleOpen(body, place);
      var opens = !!tree.opening;
      drawTree();
      if (!opens) focusAfterMutation(body, place);
    } else { local.list = resp.list; local.changed(resp.list); }
    if (asker) asker.kept();
  }).catch(function (error) {
    local.busy = false;
    if (asker) asker.failed(error);
    if (tree !== mine || !error) return;
    if (error.status === 401) { fail(error); return; }
    var says = document.getElementById("action-form-validation");
    if (says && local.host.contains(says)) says.textContent = str(error.message, t("ui.error.unexpected")); else toast(str(error.message, t("ui.error.unexpected")), "error");
  });
}
function looseTake(resp) { tree.alist = resp.actions; tree.local.list = resp.list; tree.local.changed(resp.list); }

// Draws the list into the host. how: { values: [{ id }: what its texts can use besides those of the list outside], changed(list) }. Answers { leave(then), close() }
function looseTree(host, list, how) {
  var outer = tree, before = Object.assign({}, formState), mine = freshTree(tree.of), open = true;
  mine.local = { host: host, list: list || [], outer: outer, values: how.values || [], changed: how.changed, busy: false, asker: null };
  mine.alist = outer.alist && !(list || []).length ? Object.assign({}, outer.alist, { items: [] }) : null;
  Object.assign(formState, { editIndex: null, editType: null, select: null, currentSpecs: [], place: null, more: null });
  function typed(event) { syncUnsavedInputMarker(event.target); } // as in the page behind it (main.js)
  host.addEventListener("input", typed); host.addEventListener("change", typed);
  tree = mine;
  if (mine.alist) drawTree();
  treePost({}).then(function (resp) {
    if (!open || mine.at) return; // somebody was quicker
    mine.alist = resp.actions; mine.local.list = resp.list;
    if (tree === mine) drawTree();
  }).catch(function (error) { if (open) host.appendChild(el("p", { class: "validation", text: str(error && error.message, t("ui.error.unexpected")) })); });
  return {
    // An action that is being written goes in first. When it cannot, its form stays and says why
    leave: function (then) {
      if (!open || tree !== mine) { then(); return; }
      var form = captureActionFormForRedraw(), changed = form && (form.index === null || formState.more.changed() || Array.prototype.some.call(host.querySelectorAll(ACTION_FIELDS), function (input) { return input.getAttribute("data-unsaved-input") === "true"; }));
      if (!changed) { mine.saving.then(then); return; }
      if (form.index !== null) { if (keepAction(true)) mine.saving.then(function () { if (!formState.select || formState.sent) then(); }); return; }
      mine.local.asker = { kept: then, failed: function () { /* it says so itself */ } };
      formState.submit.click();
      if (!mine.local.busy) mine.local.asker = null;
    },
    close: function () {
      if (!open) return;
      open = false;
      if (tree === mine) { tree = outer; Object.assign(formState, before); }
      host.textContent = "";
    }
  };
}
