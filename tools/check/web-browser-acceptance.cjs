"use strict";

// M13F F9 browser acceptance (optional tool, like web-validation-runtime.cjs): drives the real Weditor page
// (src/main/resources/web) in a real Chromium against the dev mock server, which answers the same routes in the same
// shapes as the plugin's web adapter. It covers the interaction contract of F8 (action list tabs, steps and
// subcommand builders, unsaved-input preservation, revision conflicts, Draft switching) and runs an axe-core WCAG 2
// A/AA scan on the screens F4 to F8 added.
//
// M17a adds layout checks at 390 and 1440px: no page wider than the window, Configs controls below their description on
// a phone and beside it on a desktop, and the draft bar docked to the bottom edge and fully on screen.
// M17b adds: a static top bar and fully visible tabs on a phone, the folded Wiki page list, the styled Import picker,
// the search box within the Explorer, 1080px Configs rows, no pane shadows, translated Review change kinds, and axe-core
// on the folded Wiki and the Import dialog.
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy (see docs/M13F_ACCEPTANCE.md).
//
// Needs `playwright` (with a Chromium) and `axe-core`, found through NODE_PATH or node_modules. When either is
// missing it prints SKIP and exits 0, so the Java-only path never fails. Screenshots and results.json go to
// $VC_ACCEPTANCE_DIR (default: <tmp>/vc-browser-acceptance).

var path = require("path");
var fs = require("fs");
var os = require("os");
var cp = require("child_process");
var http = require("http");
var styleSheet = require("./web-style.cjs").styleSheet;

function skip(reason) { console.log("SKIP browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axePath;
try { axePath = require.resolve("axe-core/axe.min.js"); } catch (e) { skip("axe-core is not installed (set NODE_PATH to a folder that has it)"); }

var root = path.resolve(__dirname, "..", "..");
var out = process.env.VC_ACCEPTANCE_DIR || path.join(os.tmpdir(), "vc-browser-acceptance");
fs.mkdirSync(out, { recursive: true });
var axeSource = fs.readFileSync(axePath, "utf8");
var port = 18000 + Math.floor(Math.random() * 1500);
var base = "http://localhost:" + port;
// A server language folder like plugins/velocityconduit/lang/: one partial German file and one German Wiki page, added
// with no code change. The mock serves it the way WebServer serves the real folder.
var langDir = fs.mkdtempSync(path.join(os.tmpdir(), "vc-lang-"));
fs.writeFileSync(path.join(langDir, "de.yml"), 'meta:\n  name: "Deutsch"\nnav:\n  commands: "Befehle"\nwiki:\n  page:\n    overview:\n      title: "Überblick"\n');
fs.mkdirSync(path.join(langDir, "wiki", "de"), { recursive: true });
fs.writeFileSync(path.join(langDir, "wiki", "de", "overview.md"), "# Überblick\n\nDiese Seite kommt aus dem Sprachordner des Servers.\n");
var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, { VC_MOCK_LANG_DIR: langDir }) });
function stopServer() {
  try { server.kill(); } catch (e) { /* already gone */ }
  try { fs.rmSync(langDir, { recursive: true, force: true }); } catch (e) { /* best effort */ }
}
process.on("exit", stopServer);

function waitForServer(done, attempts) {
  http.get(base + "/", function (res) { res.resume(); done(); }).on("error", function () {
    if (attempts <= 0) { stopServer(); skip("the mock server did not start"); }
    setTimeout(function () { waitForServer(done, attempts - 1); }, 150);
  });
}

const results = [];
// A plain address opens the Overview (web-overview-acceptance.cjs); this one opens the commands.
const COMMANDS = '#vc-workspace=' + encodeURIComponent('{"kind":"commands"}');
// M36d: on a phone an open definition covers the list; its bar goes back to it before a row can be clicked
async function toList(pg) {
  if (await pg.locator('#detail-back').isVisible().catch(() => false)) { await pg.click('#detail-back'); await pg.waitForTimeout(500); }
}
// The plus on the line, then the kind of action in its search
async function openAdd(pg, type) {
  await pg.evaluate(id => {
    document.querySelector('#action-add > .act-plus').click();
    const find = document.querySelector('#action-add .pick-input');
    find.value = id;
    find.dispatchEvent(new Event('input', { bubbles: true }));
    document.querySelector('#action-add .pick-item[data-id="' + id + '"]').click();
  }, type || 'message');
  await pg.waitForSelector('#action-add .act-form');
}
// What starts a trigger, the type of a command and a condition are chosen with the same search: opened by what opens it, then by its id
async function pickIn(pg, host, id) {
  await pg.fill(host + ' .pick-input', id.replace(/:.*/, ''));
  await pg.locator(host + ' .pick-item[data-id="' + id + '"]').click();
}
async function openFoldIn(pg, id) {
  if (!(await pg.evaluate(i => !!(document.getElementById(i) || {}).open, id))) await pg.click('#' + id + ' > summary');
}
function check(ok, name, extra) { results.push({ ok: !!ok, name, extra }); console.log((ok ? 'PASS ' : 'FAIL ') + name + (extra && !ok ? '  -> ' + extra : '')); }

const { chromium } = playwright;
waitForServer(function () { (async () => {
  let browser;
  try { browser = await chromium.launch(); } catch (e) { stopServer(); skip('no Chromium for playwright (' + String(e.message).split('\n')[0] + ')'); }
  // This check is about every part of a definition, so none waits under More options (web-simple-acceptance.cjs does those).
  const allParts = context => context.addInitScript(() => { try { localStorage.setItem('vc-weditor-all-parts', '1'); } catch (e) { /* no storage */ } }).then(() => context);
  const plainContext = browser.newContext.bind(browser);
  browser.newContext = options => plainContext(options).then(allParts);
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1 });
  const page = await context.newPage();
  const requests = [];
  page.on('request', r => { if (r.url().includes('/api/') && r.method() === 'POST') requests.push({ url: r.url(), body: r.postData() }); });
  const errors = [];
  page.on('pageerror', e => errors.push(String(e)));
  page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });

  await page.goto(base + '/dev-login' + COMMANDS);
  await page.waitForSelector('#list li, #list .item, #list button', { timeout: 8000 }).catch(() => {});

  // The mock's commands/default.yaml and triggers/default.yaml are the longer example files of the releases up to 1.9.1,
  // read with tools/check/example-yaml.cjs. That reader gets the same data from the editor's format and from the older
  // hand-written copy, so it reads both styles the way the plugin does.
  {
    const { parseExampleYaml } = require(path.join(root, 'tools', 'check', 'example-yaml.cjs'));
    const read = file => parseExampleYaml(fs.readFileSync(path.join(root, file), 'utf8'));
    const bothStyles = ['commands', 'triggers'].every(kind =>
      JSON.stringify(read('tools/check/fixtures/example-' + kind + '.yaml')) === JSON.stringify(read('tools/check/fixtures/handwritten-default-' + kind + '.yaml')));
    check(bothStyles, 'the example reader gets the same data from the editor\'s format and from the hand-written style');
    const shipped = { commands: Object.keys(read('tools/check/fixtures/example-commands.yaml').commands), triggers: Object.keys(read('tools/check/fixtures/example-triggers.yaml').triggers) };
    const listed = await page.evaluate(async () => ({
      commands: (await api('/api/commands?pageSize=200')).items.filter(i => i.file === 'commands/default.yaml').map(i => i.name),
      triggers: (await api('/api/triggers?pageSize=200')).items.filter(i => i.file === 'triggers/default.yaml').map(i => i.name) }));
    check(JSON.stringify(listed) === JSON.stringify(shipped) && shipped.commands.length >= 7 && shipped.triggers.length >= 16,
      'the mock\'s default.yaml files hold the examples of the fixture, in their order', JSON.stringify({ listed, shipped }));
  }

  async function open(name) {
    const row = page.locator('#list').getByText(name, { exact: true }).first();
    await row.click();
    await page.waitForSelector('#detail h2:has-text("' + name + '")', { timeout: 8000 });
  }
  // "Add …" forms are folded behind one button; open one before filling it.
  async function openFold(id) {
    if (!(await page.evaluate(i => !!(document.getElementById(i) || {}).open, id))) await page.click('#' + id + ' > summary');
  }
  async function violations(label) {
    // what is still fading in is paler than it will be, and axe would measure that
    await page.waitForFunction(() => document.getAnimations().every(one => one.playState !== 'running' || one.effect.getComputedTiming().iterations === Infinity), null, { timeout: 5000 }).catch(() => {});
    await page.evaluate(axeSource);
    const res = await page.evaluate(async () => await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    const rows = res.violations.map(v => v.id + ' (' + v.impact + ') x' + v.nodes.length + ' e.g. ' + v.nodes[0].target.join(' '));
    fs.writeFileSync(out + '/axe-' + label + '.json', JSON.stringify(res.violations.map(v => ({ id: v.id, impact: v.impact, help: v.help, nodes: v.nodes.map(n => n.target.join(' ') + ' :: ' + n.failureSummary.split('\n').slice(0, 3).join(' | ')) })), null, 1));
    return rows;
  }

  // VC_BROWSER_PART=2/3 runs the second third of what follows: the parts of this check need nothing of each other, and three of them at once
  // take a third of the time. Without it all of them run, one after the other.
  const third = (process.env.VC_BROWSER_PART || '').split('/').map(Number), ENDS = [13, 23];
  let axeTrigger = [], axeConsole = [], axeWiki = [], axeWikiVi = [], at = 0, since = Date.now();
  function mine() {
    if (process.env.VC_BROWSER_TIMES) console.log('part ' + at + ': ' + Math.round((Date.now() - since) / 1000) + ' s');
    at++; since = Date.now();
    return !third[1] || (at <= ENDS[0] ? 1 : at <= ENDS[1] ? 2 : 3) === third[0];
  }

  if (mine()) {
    // ---- 1. a sequence command: action list, no slot tabs ----
    await page.click('.tab[data-kind="commands"]');
    await open('welcome');
    await page.waitForSelector('#action-editor .block-editor');
    check(await page.locator('#action-editor #action-add').count() === 1, 'a sequence command shows its actions');
    check(await page.locator('#nested-steps').count() === 0, 'a sequence has no step list (decided by the form capabilities, not the type id)');
    check(await page.locator('#nested-subcommands').count() === 1, 'every command has the subcommand builder');

    // ---- 2. a trigger: its actions, and what follows a failure or an error under them ----
    await page.click('.tab[data-kind="triggers"]');
    await page.waitForTimeout(300);
    await open('on-join');
    await page.waitForSelector('#action-editor .ways-foot');
    const adds = await page.locator('#action-editor .ways-foot .way-add').allTextContents();
    check(adds.length === 2 && /On failure/.test(adds[0]) && /On error/.test(adds[1]), 'under the actions of a trigger stand what may follow a failure and an error', adds.join(' | '));
    const order = await page.evaluate(() => {
      const pos = id => { const n = document.getElementById(id); return n ? n.getBoundingClientRect().top : -1; };
      return { events: pos('trigger-events'), editor: pos('action-editor'), after: pos('trigger-field-then'), preview: pos('preview-fold') };
    });
    check(order.events >= 0 && order.events < order.editor && order.editor < order.preview && order.preview < order.after,
      'the trigger reads in order: when it runs, what it does with its preview, then what follows the actions', JSON.stringify(order));
    check(/^Preview · \d+ steps?$/.test(await page.locator('#preview-fold > summary').innerText()), 'the closed Preview says how many steps it holds');
    await page.locator('#preview-fold > summary').click();
    check(await page.locator('#preview-fold .sim-step').count() >= 1, 'the Preview lists what the player gets, one row per step');
    check(await page.locator('#preview-fold .sim-rendered').first().isVisible() && !(await page.locator('#preview-fold .sim-raw').first().isVisible()), 'the Preview shows rendered text by default');
    await page.locator('#preview-fold .preview-sim-toggle button:has-text("Raw")').click();
    check(await page.locator('#preview-fold .sim-raw').first().isVisible() && !(await page.locator('#preview-fold .sim-rendered').first().isVisible()), 'Raw shows the exact configured text');
    check(await page.locator('#preview-fold .preview-sim-toggle button:has-text("Raw")').getAttribute('aria-pressed') === 'true', 'the chosen display is exposed as a pressed state');
    await page.locator('#preview-fold .preview-sim-toggle button:has-text("Rendered")').click();
    await page.locator('#preview-fold > summary').click();
    check(await page.locator('#trigger-settings #trigger-field-then').count() === 0, 'the then-trigger setting is not mixed into the run conditions');
    check(await page.locator('#trigger-settings button:text-is("Save"), #trigger-settings button:has-text("Save events")').count() === 0, 'settings have no per-field Save buttons');
    check(/A player joins/.test(await page.locator('#trigger-events').innerText()), 'events are listed by what happens, not only by id');
    check(await page.locator('#trigger-event-schedule').isDisabled(), 'an event that runs once for the whole proxy is locked while another event is picked');
    check(await page.locator('#trigger-settings button:has-text("Save conditions")').count() === 0, 'the condition builder has no Save button');
    const onlyWhen = page.locator('#trigger-settings details.trigger-settings-advanced[data-flow-group="Only when"]');
    const onlyAdd = page.locator('#part-adds .way-add', { hasText: 'Only when' });
    check(await onlyWhen.count() === 1 && !await onlyWhen.isVisible() && await onlyAdd.count() === 1, 'Only when is one word to press while the trigger has no condition');
    await onlyAdd.click();
    await onlyWhen.waitFor({ state: 'visible', timeout: 5000 }).catch(() => {}); // it slides open: its heading has a height from the first frame on, the whole part only later
    check(await onlyWhen.evaluate(d => d.open) && await onlyWhen.isVisible() && /^Only when$/.test((await onlyWhen.locator('summary').innerText()).trim()) && await onlyAdd.count() === 0, 'Only when opens on demand, under its own name');
    const beforeCond = requests.length;
    await page.locator('#trigger-field-conditions .way-add:has-text("Condition")').first().click();
    await page.waitForTimeout(100);
    const asked = await page.evaluate(() => { const pick = document.querySelector('#trigger-field-conditions .pick'); return { focus: document.activeElement === pick.querySelector('input'), tabs: pick.querySelectorAll('.pick-group').length, shown: pick.querySelectorAll('.pick-item').length,
      line: pick.classList.contains('on-line'), none: document.querySelectorAll('#trigger-field-conditions .trigger-condition-node').length }; });
    check(asked.focus && asked.tabs >= 6 && asked.shown === 6 && asked.line && asked.none === 0, '"+ Condition" opens the search on the line of the page, with groups and what is often used, and adds nothing yet', JSON.stringify(asked));
    await pickIn(page, '#trigger-field-conditions', 'first_join:yes');
    await page.waitForTimeout(900);
    const condPost = requests.slice(beforeCond).find(r => r.url.endsWith('/trigger') && JSON.parse(r.body).field === 'conditions');
    check(condPost && Array.isArray(JSON.parse(condPost.body).value) && JSON.parse(condPost.body).value.length === 1, 'a complete condition saves itself to the draft', condPost && condPost.body);
    check(/^Runs only if the player /.test(await page.locator('#trigger-field-conditions .trigger-condition-summary').innerText()), 'the conditions are summed up as one sentence');
    // One path: every editable part is a stage on the same rail, its header saying what it is set to.
    const stageCount = await page.locator('#stages > .stage').count();
    check(stageCount >= 3, 'the editable parts sit on one rail as stages: when it runs, what it does, after it runs', String(stageCount));
    check(/A player joins/.test(await page.locator('#stage-when .stage-title').innerText()), 'the first stage names the picked event by its readable name');
    check(/\d+ actions?, in order/.test(await page.locator('#stage-run .stage-title').innerText()), 'the actions stage says how many actions run, in order');
    check(/only if/i.test(await page.locator('#stage-when .stage-detail').innerText()) && /its condition is met/.test(await page.locator('#stage-when .stage-detail').innerText()), 'a saved condition is summed up in the header of the stage it belongs to (M36: "only if its condition is met")');
    check(await page.evaluate(() => { const t = id => document.getElementById(id).getBoundingClientRect().top; return t('stage-when') < t('stage-run') && t('stage-run') < t('stage-after'); }), 'the stages follow the order of a run');
    check(await page.locator('#stage-run').evaluate(n => !n.classList.contains('is-collapsed')) && await page.locator('#stage-run .stage-head').getAttribute('aria-expanded') === 'true', 'a stage starts open and exposes that state');
    await page.locator('#stage-run .stage-head').click();
    check(await page.locator('#stage-body-run').evaluate(n => n.hidden) && await page.locator('#stage-run .stage-head').getAttribute('aria-expanded') === 'false', 'a stage folds down to its summary');
    await page.locator('#stage-run .stage-head').click();
    check(await page.locator('#stage-body-run').evaluate(n => !n.hidden), 'and opens again');
    // This click was lost once on a busy computer (2026-12-24), and could not be made to fail again: say where it went.
    await page.evaluate(() => { window.vcClicks = []; ['mousedown', 'mouseup', 'click'].forEach(type => addEventListener(type, e => window.vcClicks.push(type + ' ' + (e.target.className || e.target.id || e.target.tagName) + ' @' + Math.round(scrollY)), { capture: true })); });
    await page.locator('#stage-when .stage-head').click();
    check(await page.locator('#stage-body-when').evaluate(n => n.hidden), 'the first stage can be folded too', await page.evaluate(() => window.vcClicks.slice(0, 3).join(' | ')));
    await page.locator('#stage-when .stage-head').click();
    // M36: the detail pane has tabs; a trigger's are What it does, Try it, Recent runs and Links, and the first is shown
    check(JSON.stringify(await page.locator('#detail-tabs [role=tab]').allInnerTexts()) === '["What it does","Try it","Recent runs","Links"]'
      && await page.locator('#detail-tab-does').getAttribute('aria-selected') === 'true' && !(await page.locator('#detail-panel-does').evaluate(n => n.hidden))
      && await page.locator('#detail-panel-links').evaluate(n => n.hidden), 'a trigger opens on What it does, with Try it, Recent runs and Links beside it');
    await page.locator('#detail-tab-does').focus();
    await page.keyboard.press('End');
    check(await page.locator('#detail-tab-links').getAttribute('aria-selected') === 'true', 'the last tab is Links');
    await page.keyboard.press('ArrowLeft');
    await page.keyboard.press('ArrowRight');
    check(await page.locator('#detail-tab-links').getAttribute('aria-selected') === 'true' && await page.evaluate(() => document.activeElement.id) === 'detail-tab-links'
      && await page.locator('#detail-panel-does').evaluate(n => n.hidden), 'the tabs follow the keyboard (End and the arrows select one and move the focus to it)');
    // Links (M44d): what starts this trigger, itself, and what it starts, from the top down on the line of the page.
    await page.waitForSelector('#links-out .ln-link', { timeout: 8000 });
    const links = await page.evaluate(() => { const rows = part => Array.from(document.querySelectorAll(part + ' .ln-link > .ln-head')).map(h => h.querySelector('.ln-name').textContent + ': ' + Array.from(h.querySelectorAll('.ln-side, .ln-note')).map(n => n.textContent).join(', '));
      return { in: rows('#links-in'), self: document.querySelector('#links-out > .ln-head').innerText.replace(/\s+/g, ' '), out: rows('#links-out'), order: document.getElementById('links-in').getBoundingClientRect().bottom <= document.getElementById('links-out').getBoundingClientRect().top }; });
    check(links.in.length === 2 && /^A player joins \(join\): an event of the proxy$/.test(links.in[0]) && /^\/welcome: action 6, on-join is not set to start from something else$/.test(links.in[1]), 'Links says what starts the trigger: its event, and a command that calls it in vain', JSON.stringify(links.in));
    check(/^on-join this trigger$/.test(links.self) && links.order && links.out.join(' | ') === 'on-first-join: action 2 | after-welcome: then', 'then the trigger, and what it starts, each with where: at an action or after them (then)', JSON.stringify(links));
    check(await page.evaluate(() => { const sheet = document.getElementById('links-host').lanes; return sheet.stops.length >= document.querySelectorAll('#links-host .ln-knot').length; }), 'every one of them is a ring on the line');
    await page.locator('#detail-tab-does').click();

    const beforeNeg = requests.length;
    await page.locator('#trigger-field-conditions .trigger-condition-tools > .gate-turn').first().click();
    await page.waitForTimeout(900);
    const negPost = requests.slice(beforeNeg).find(r => r.url.endsWith('/trigger') && JSON.parse(r.body).field === 'conditions');
    check(negPost && JSON.stringify(JSON.parse(negPost.body).value) === '[{"first_join":false}]', 'turning a yes/no condition round stores its false value', negPost && negPost.body);
    check(/is not joining for the first time/.test(await page.locator('#trigger-field-conditions .trigger-condition-summary').innerText()), 'and the sentence reads the negation');
    await page.waitForSelector('#condition-test-player-conditions option', { state: 'attached' });
    await page.selectOption('#condition-test-player-conditions', 'Steve');
    const beforeTest = requests.length;
    await page.locator('#trigger-field-conditions .condition-test-run').click();
    await page.waitForFunction(() => /Would (not )?run for Steve/.test(document.querySelector('#trigger-field-conditions .trigger-condition-test-result')?.textContent || ''), null, { timeout: 5000 }).catch(() => {});
    check(/Would run for Steve/.test(await page.locator('#trigger-field-conditions .trigger-condition-test-result').innerText()), 'the conditions can be tested against an online player', await page.locator('#trigger-field-conditions .trigger-condition-test-result').innerText());
    check(!requests.slice(beforeTest).some(r => /\/trigger$/.test(r.url)), 'testing saves nothing');
    check(await page.locator('#trigger-field-conditions .test-mark').count() === 1, 'each row shows whether it held for that player');
    // Per-player limits is a word to press while the trigger has none of its own; press it to type a cooldown
    check(!await page.locator('details[data-flow-group="Per-player limits"]').isVisible() && await page.locator('#part-adds .way-add').count() >= 1, 'settings that hold nothing take no row each, they stand in one line');
    await page.locator('#part-adds .way-add', { hasText: 'Per-player limits' }).click();
    await page.waitForSelector('#trigger-field-cooldown', { state: 'visible' });
    const beforeAuto = requests.length;
    await page.fill('#trigger-field-cooldown', '45s');
    await page.press('#trigger-field-cooldown', 'Tab');
    await page.waitForTimeout(600);
    const auto = requests.slice(beforeAuto).find(r => r.url.endsWith('/trigger'));
    check(auto && JSON.parse(auto.body).op === 'field' && JSON.parse(auto.body).field === 'cooldown' && JSON.parse(auto.body).value === '45s', 'leaving a changed setting saves it to the draft', auto && auto.body);
    const primaryCount = await page.locator('#action-editor li.block, #action-editor .block[id^="action-block-"]').count();
    await page.screenshot({ path: out + '/01-trigger-tabs.png' });
    const mainRows = () => page.locator('#action-editor > .act-tree > .blocks > li.block').count();
    await page.focus('#action-editor .ways-foot .way-add');
    check(await page.evaluate(() => { const s = getComputedStyle(document.activeElement); return s.outlineStyle !== 'none' || s.boxShadow !== 'none'; }), 'what may follow a failure is reached by keyboard and shows the focus');
    await page.keyboard.press('Enter');
    await page.waitForSelector('#way-on-failure .pick-input');
    check(await page.locator('#way-on-failure .block').count() === 0 && await page.evaluate(() => document.activeElement.classList.contains('pick-input')), 'pressed, it is a branch under the actions, and asks what is done then');
    // add a message action to on_failure through the real form
    await page.locator('#way-on-failure .pick-input').fill('message');
    await page.locator('#way-on-failure .pick-item[data-id="message"]').click();
    await page.locator('#action-fields input, #action-fields textarea').first().fill('handler says hi');
    const before = requests.length;
    await page.locator('#action-editor .action-submit').click();
    await page.waitForSelector('#action-block-on-failure-1', { timeout: 8000 }).catch(() => {});
    const post = requests.slice(before).find(r => r.url.endsWith('/actions'));
    check(post && JSON.parse(post.body).slot === 'on_failure' && typeof JSON.parse(post.body).revision === 'number', 'the add request names the on_failure slot and carries the Draft revision', post && post.body);
    check(await page.locator('#way-on-failure .block').count() === 1, 'the branch now has one action');
    check(await mainRows() === primaryCount, 'the actions themselves are untouched by it', primaryCount + ' vs ' + await mainRows());
    check(/On failure: 1 action/.test(await page.locator('#stage-run .stage-detail').textContent()), 'the head of the actions says that something follows a failure', await page.locator('#stage-run .stage-detail').textContent());
    await page.screenshot({ path: out + '/02-trigger-handler-added.png' });
    // and away again as a whole
    await page.evaluate(() => document.querySelector('#way-on-failure > .way-head .act-danger, #way-on-failure > .way-head .block-controls button:last-child').click());
    await page.locator('#confirm-overlay-host .confirm-dialog .danger, #confirm-overlay-host .confirm-dialog .primary').first().click();
    await page.waitForFunction(() => !document.getElementById('way-on-failure'), null, { timeout: 5000 }).catch(() => {});
    const cleared = requests.filter(r => r.url.endsWith('/actions')).pop();
    check(JSON.parse(cleared.body).op === 'clear' && await page.locator('#way-on-failure').count() === 0 && await mainRows() === primaryCount && await page.locator('#action-editor .ways-foot .way-add').count() === 2, 'the whole branch can be taken away, and is offered again', cleared.body);
    axeTrigger = await violations('trigger');
    console.log('axe (trigger):', axeTrigger.length ? axeTrigger.join('\n  ') : 'no violations');

    // ---- 3. a console_command: steps and subcommands ----
    await page.click('.tab[data-kind="commands"]');
    await page.waitForTimeout(300);
    await open('reload_all');
    await page.waitForSelector('#nested-steps .block-editor');
    await page.waitForSelector('#nested-subcommands .block-editor');
    // M36: the trigger above keeps a draft of its own and asks nothing here; a command draft of another command is what
    // makes editing reload_all ask to save or discard it first. (The trigger draft is let go so later steps start clean.)
    await page.evaluate(() => fetch('/api/draft/discard', { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': state.csrf, 'X-VC-Kind': 'triggers' }, body: '{}' })
      .then(() => { state.draftsByKind.triggers = null; markDraftTabs(); }));
    await page.evaluate(() => rawApi('/api/commands/welcome_back/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }).catch(() => null).then(() => loadSession()));
    await page.waitForSelector('.draft-actions');
    await page.locator('#nested-steps li.block').nth(1).locator('button[aria-label^="Move step"]').first().click();
    await page.waitForSelector('.draft-switch-dialog', { timeout: 8000 }).catch(() => {});
    const switchText = await page.locator('.draft-switch-dialog').innerText().catch(() => '');
    check(/Save command 'welcome_back' first\?/.test(switchText) && /reload_all/.test(switchText)
        && /Save and continue/.test(switchText) && /Discard and continue/.test(switchText) && /Stay/.test(switchText),
      'editing another definition while a Draft holds edits asks: save, discard or stay, naming both', switchText.slice(0, 300));
    await page.locator('.draft-switch-dialog button', { hasText: 'Stay' }).click();
    await page.waitForFunction(() => /unsaved changes to command 'welcome_back'/.test(document.body.innerText), null, { timeout: 8000 }).catch(() => {});
    check(/unsaved changes to command 'welcome_back'/.test(await page.evaluate(() => document.body.innerText)), 'Stay keeps the refusal, with the held and requested targets named');
    check(await page.locator('#nested-steps li.block').count() === 2, 'and nothing was applied');
    await page.locator('.draft-actions button[aria-label="Discard"]').click();
    await page.locator('button:has-text("Discard draft")').click();
    await page.waitForFunction(() => !document.querySelector('.draft-actions'), null, { timeout: 8000 });
    check(true, 'Discard is the explicit decision that releases the held Draft');
    await page.waitForSelector('#nested-steps .block-editor');
    // The switch of a console_command is never written from the browser, on or off: it opens the console confirm at once.
    {
      await page.click('#enabled-toggle');
      await page.waitForSelector('#review-host:not(.hidden) pre', { timeout: 8000 }).catch(() => {});
      const confirmText = await page.locator('#review-host').innerText().catch(() => '');
      check(/Console confirmation required/i.test(confirmText) && /\/velocityconduit weditor apply MOCK\d+X confirm/.test(confirmText),
        'switching off a console_command shows the console confirm command straight away', confirmText.slice(0, 200));
      check(await page.getAttribute('#enabled-toggle', 'aria-checked') === 'true' && await page.locator('.draft-actions').count() === 1,
        'nothing is switched yet: the change waits in the draft for the console');
      // Some consoles (a hosting panel's) do not take the leading slash: a second button copies the command without it.
      await page.evaluate(() => { window.__copied = []; navigator.clipboard.writeText = text => { window.__copied.push(text); return Promise.resolve(); }; });
      await page.locator('#review-host button', { hasText: 'Copy command' }).click();
      await page.locator('#review-host button', { hasText: 'Copy without /' }).click();
      await page.waitForFunction(() => window.__copied.length === 2);
      const copiedPair = await page.evaluate(() => window.__copied);
      check(/^\/velocityconduit weditor apply MOCK\d+X confirm$/.test(copiedPair[0]) && copiedPair[1] === copiedPair[0].slice(1),
        'the console confirm copies the command with and without its slash', JSON.stringify(copiedPair));
      await page.evaluate(() => { const toasts = document.getElementById('toasts'); if (toasts) toasts.textContent = ''; });
      // A language switch redraws the open console code in the new language at once, the same code
      await page.selectOption('#locale-select', 'vi');
      await page.waitForFunction(() => /Cần xác nhận trên console/.test(document.getElementById('review-host').innerText), null, { timeout: 6000 }).catch(() => {});
      const viConfirm = await page.locator('#review-host').innerText();
      check(/Cần xác nhận trên console/.test(viConfirm) && /Sao chép không có \//.test(viConfirm) && /Sao chép lệnh/.test(viConfirm)
          && viConfirm.indexOf(copiedPair[0]) >= 0,
        'switching language redraws the console confirmation in the new language, with the same command', viConfirm.slice(0, 200));
      await page.selectOption('#locale-select', 'en');
      await page.waitForFunction(() => /Console confirmation required/.test(document.getElementById('review-host').innerText), null, { timeout: 6000 }).catch(() => {});
      await page.locator('.draft-actions button[aria-label="Discard"]').click();
      await page.locator('button:has-text("Discard draft")').click();
      await page.waitForFunction(() => !document.querySelector('.draft-actions'), null, { timeout: 8000 });
      await page.waitForSelector('#nested-steps .block-editor');
    }
    check(await page.locator('#nested-steps li.block').count() === 2, 'the step list shows the stored steps');
    const stepKeys = await page.locator('#nested-steps li.block .step-key').allTextContents();
    check(stepKeys.join(',') === '1,first', 'step keys are shown as stored', stepKeys.join(','));
    check(await page.locator('#form-fields #field-to-run').count() === 0, 'to-run is not a text field of the command form');
    await page.screenshot({ path: out + '/03-console-command.png' });

    // an invalid step is refused by the server and nothing changes
    await openFold('step-add-fold');
    await page.selectOption('#step-executes-on', 'console');
    await page.selectOption('#step-runs-on', 'velocity');
    await page.fill('#step-command', '');
    await page.locator('#nested-steps button:has-text("Add step")').click();
    await page.waitForTimeout(400);
    check(await page.locator('#nested-steps li.block').count() === 2, 'a step with a blank command is refused and the list is unchanged');

    // dirty input preservation: type, then re-render the same panel by moving a step
    await page.fill('#step-command', 'say typed but not saved');
    await page.locator('#nested-steps li.block').nth(1).locator('button[aria-label^="Move step"]').first().click();
    await page.waitForTimeout(500);
    const kept = await page.inputValue('#step-command');
    check(kept === 'say typed but not saved', 'text typed in the step form survives a redraw of the panel', kept);
    check(await page.locator('#step-command.unsaved-input').count() === 1, 'and is marked as unsaved');
    check(await page.locator('#nested-steps select.unsaved-input').count() === 0 && /^1 field keeps/.test(await page.locator('#toasts').innerText().catch(() => '')), 'only the field that was typed in is reported as unsaved, not the untouched selects');
    await page.screenshot({ path: out + '/04-dirty-preserved.png' });
    // submitting the form resets it instead of bringing the text back
    await page.selectOption('#step-executes-on', 'player');
    await page.locator('#nested-steps button:has-text("Add step")').click();
    await page.waitForFunction(() => document.querySelectorAll('#nested-steps li.block').length === 3);
    check(await page.inputValue('#step-command') === '' && await page.locator('#step-command.unsaved-input').count() === 0, 'a submitted step form is reset, its text does not come back as unsaved');

    // subcommand rename in place
    await page.locator('#nested-subcommands .way > .way-head > .way-open').first().click();
    await page.waitForSelector('#part-name');
    await page.fill('#part-name', 'fast');
    await page.locator('#part-name').blur();
    await page.waitForSelector('#sub-row-fast');
    check(await page.locator('#sub-row-quick').count() === 0, 'a subcommand is renamed in place');
    check(await page.locator('#sub-row-fast .act-chip[title^="Aliases"]').count() === 1, 'its aliases stand beside its name', await page.locator('#sub-row-fast').innerText());
    const guarded = requests.filter(r => /\/(steps|subcommands)$/.test(r.url)).every(r => typeof JSON.parse(r.body).revision === 'number');
    check(guarded, 'every step and subcommand write carries the Draft revision');

    // revision conflict: another client changes the Draft, then this page writes with its old revision
    const cookies = await context.cookies();
    const sid = cookies.find(c => c.name === 'vc_session').value;
    const session = await (await fetch(base + '/api/session', { headers: { cookie: 'vc_session=' + sid } })).json();
    const bump = await fetch(base + '/api/commands/reload_all/steps', { method: 'POST', headers: { cookie: 'vc_session=' + sid, 'content-type': 'application/json', 'x-csrf-token': session.csrfToken }, body: JSON.stringify({ op: 'copy', key: '1' }) });
    check(bump.status === 200, 'another client edits the same Draft');
    const rowsBefore = await page.locator('#nested-steps li.block').count();
    await page.locator('#nested-steps li.block').first().locator('button[aria-label^="Copy"]').click();
    await page.waitForFunction(() => /changed somewhere else/.test(document.body.innerText), null, { timeout: 8000 }).catch(() => {});
    check(/changed somewhere else/.test(await page.evaluate(() => document.body.innerText)), 'a stale write is refused with the "changed somewhere else" message and nothing is applied');
    await page.waitForTimeout(600);
    const rowsAfter = await page.locator('#nested-steps li.block').count();
    check(rowsAfter === rowsBefore + 1, 'the page reloads the other client\'s version (one extra step) instead of overwriting it', rowsBefore + ' -> ' + rowsAfter);
    await page.screenshot({ path: out + '/05-conflict.png' });
    axeConsole = await violations('console');
    console.log('axe (console command):', axeConsole.length ? axeConsole.join('\n  ') : 'no violations');

    // ---- M13a/M13b: offline Wiki and language switching ----
    await page.click('#help-tab');
    await page.waitForSelector('#wiki-article h2');
    check(await page.locator('#help-tab').innerText() === 'Wiki' && await page.evaluate(() => document.documentElement.lang) === 'en', 'the shell starts in English and names the Wiki tab');
    check(await page.locator('#wiki-article h2').first().innerText() === 'First steps', 'the Wiki opens on its first page');
    check(await page.locator('.wiki-nav-item').count() >= 15 && await page.locator('.wiki-nav .badge:has-text("Coming later")').count() === 0, 'the index lists every page, and none is still coming later (M17c)');
    await page.screenshot({ path: out + '/06-wiki.png' });
    axeWiki = await violations('wiki');
    console.log('axe (wiki):', axeWiki.length ? axeWiki.join('\n  ') : 'no violations');
    // The Wiki search is the same field as the Explorer's: a magnifier, a "/" hint, and / focuses it.
    check(await page.locator('.wiki-search .search-field #wiki-query').count() === 1 && await page.locator('.wiki-search .search-field kbd').innerText() === '/', 'the Wiki search uses the shared search field with its / hint');
    await page.locator('#wiki-article').click({ position: { x: 5, y: 5 } });
    await page.keyboard.press('/');
    check(await page.evaluate(() => document.activeElement && document.activeElement.id) === 'wiki-query', 'pressing / on the Wiki focuses the Wiki search');
    await page.keyboard.press('Escape');
    // A /velocityconduit command in the text has a button that copies it without the slash, for the console.
    {
      const labels = await page.locator('#wiki-article .wiki-cmd-copy').evaluateAll(b => b.map(x => x.getAttribute('aria-label')));
      check(labels.length >= 2 && labels.includes('Copy without the /: velocityconduit weditor') && labels.includes('Copy without the /: vc weditor'),
        'each /velocityconduit and /vc command in a Wiki page has a copy-without-slash button', JSON.stringify(labels));
      check(await page.locator('#wiki-article .wiki-heading .wiki-cmd-copy').count() === 0, 'a heading gets no copy button');
      await page.evaluate(() => { window.__copied = []; navigator.clipboard.writeText = text => { window.__copied.push(text); return Promise.resolve(); }; });
      const postsBeforeCopy = requests.length;
      await page.locator('#wiki-article .wiki-cmd-copy').first().click();
      await page.waitForFunction(() => window.__copied.length === 1);
      check(await page.evaluate(() => window.__copied[0]) === 'velocityconduit weditor' && requests.length === postsBeforeCopy,
        'the button copies the command without its slash and sends nothing to the server', await page.evaluate(() => JSON.stringify(window.__copied)));
    }
    await page.click('.wiki-nav-item[data-wiki-page="configs"]');
    await page.waitForFunction(() => /Configs tab/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(await page.locator('#wiki-article table.wiki-table').count() >= 1 && await page.locator('#wiki-article .wiki-outline a').count() >= 3, 'a page renders its tables and an on-this-page list');
    await page.locator('#wiki-article a.wiki-link:has-text("Message formats")').first().click();
    await page.waitForFunction(() => /Message formats/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(await page.locator('.wiki-nav-item.active').getAttribute('data-wiki-page') === 'text-formats', 'an in-page link opens the linked page and marks it in the index');
    await page.fill('#wiki-query', 'useLegacyColours');
    await page.waitForFunction(() => /result/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(await page.locator('#wiki-article .wiki-index-list li').count() >= 1, 'local search finds pages by their text');
    await page.fill('#wiki-query', 'zzqqxxnothing');
    await page.waitForFunction(() => /0 results/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(/No page matches/.test(await page.locator('#wiki-article').innerText()), 'a search without hits shows a no-results state');
    await page.fill('#wiki-query', '');
    // ---- M17c: reference pages generated from the registries ----
    await page.click('.wiki-nav-item[data-wiki-page="conditions"]');
    await page.waitForSelector('#wiki-article .wiki-reference');
    check(await page.locator('#wiki-article .wiki-ref-entry').count() >= 9 && await page.locator('#wiki-h-server').count() === 1 && await page.locator('#wiki-h-group-not').count() === 1,
      'the Conditions page lists every condition and group from the registries, each under its own anchor');
    check(/logged in with/.test(await page.locator('#wiki-article').innerText()) && /Provided by Velocity/.test(await page.locator('#wiki-article').innerText()),
      'a condition reads with the editor\'s words, and one an integration provides says which (M17i: auth_method is core now)');
    check(await page.locator('#wiki-article .wiki-ref-example .wiki-code').count() >= 6, 'every condition shows its example');
    const axeReference = await violations('wiki-reference');
    check(axeReference.length === 0, 'axe: no WCAG A/AA violation on a generated reference page', axeReference.join(' ; '));
    for (const [id, title, count] of [['command-types', 'Command types', 6], ['action-types', 'Action types', 9], ['trigger-events', 'Trigger events', 8], ['placeholders', 'Placeholders and limits', 12]]) {
      await page.click('.wiki-nav-item[data-wiki-page="' + id + '"]');
      await page.waitForFunction(t => (document.querySelector('#wiki-article .wiki-reference h2') || {}).textContent === t, title);
      check(await page.locator('#wiki-article .wiki-ref-entry').count() >= count, 'the ' + id + ' page is generated (' + count + ' entries or more)');
    }
    // M17h: the Placeholders page also lists every value a trigger run fills and the command parameters; events list theirs
    {
      const text = await page.locator('#wiki-article').innerText();
      const want = ['%proxy_max_players%', '%proxy_online_mode%', '%proxy_mods%', '%previous_server%', '%command_args%', '%failure_reason%',
        'Values of every trigger run', 'Values only some events fill', 'Values in on_failure and on_error', 'Command parameters'];
      const missing = want.filter(w => text.indexOf(w) < 0);
      check(missing.length === 0, 'M17h: the Placeholders page lists the proxy placeholders, the trigger, event and failure values and command parameters', missing.join(', '));
      check(/Filled by on: kicked/.test(await page.locator('#wiki-article .wiki-ref-entry', { has: page.locator('.wiki-heading', { hasText: '%kick_reason%' }) }).first().innerText()), 'M17h: an event value names the event that fills it');
      await page.click('.wiki-nav-item[data-wiki-page="trigger-events"]');
      await page.waitForSelector('#wiki-h-kicked');
      check(/Values for the actions: %kicked_from%, %kick_reason%/.test(await page.locator('#wiki-article .wiki-ref-entry', { has: page.locator('#wiki-h-kicked') }).first().innerText()), 'M17h: a trigger event lists the values it fills');
    }
    await page.fill('#wiki-query', 'bossbar');
    await page.waitForFunction(() => /result/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    await page.locator('#wiki-article .wiki-index-list a.wiki-link', { hasText: 'Action types' }).first().click();
    await page.waitForSelector('#wiki-h-bossbar');
    await page.waitForTimeout(300);
    check(await page.evaluate(() => document.activeElement && document.activeElement.id) === 'wiki-h-bossbar', 'a search hit on a generated page opens it at the matching entry');
    await page.fill('#wiki-query', '');
    await page.click('.wiki-nav-item[data-wiki-page="conditions"]');
    await page.waitForFunction(() => /Conditions/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));

    const postsBeforeLocale = requests.length;
    await page.selectOption('#locale-select', 'vi');
    await page.waitForFunction(() => document.documentElement.lang === 'vi' && /Điều kiện/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(await page.locator('.tab[data-kind="commands"]').innerText() === 'Lệnh' && await page.locator('.wiki-nav-group').first().innerText() !== 'GETTING STARTED', 'switching to Vietnamese relabels the shell and the open Wiki page');
    check(requests.length === postsBeforeLocale, 'switching language sends nothing to the server', JSON.stringify(requests.slice(postsBeforeLocale).map(r => r.url.replace(base, '') + ' ' + r.body)));
    check(await page.evaluate(() => JSON.stringify(Object.keys(localStorage).filter(key => key !== 'vc-weditor-all-parts' && !key.startsWith('vc-weditor-chosen-')))) === '["vc-weditor-locale"]' && await page.evaluate(() => localStorage.getItem('vc-weditor-locale')) === 'vi', 'only the language code is stored in the browser');
    await page.click('.wiki-nav-item[data-wiki-page="text-formats"]');
    await page.waitForFunction(() => /Định dạng tin nhắn/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(true, 'Vietnamese Wiki pages load from the bundle');
    axeWikiVi = await violations('wiki-vi');
    console.log('axe (wiki, vi):', axeWikiVi.length ? axeWikiVi.join('\n  ') : 'no violations');
    await page.reload();
    await page.waitForFunction(() => document.documentElement.lang === 'vi' && document.querySelector('#wiki-article h2'));
    check(await page.inputValue('#locale-select') === 'vi' && /Định dạng tin nhắn/.test(await page.locator('#wiki-article h2').first().innerText()), 'the language and the open Wiki page survive a reload');
    await page.click('.wiki-nav-item[data-wiki-page="trigger-events"]');
    await page.waitForSelector('#wiki-h-join');
    check(/Người chơi vào mạng/.test(await page.locator('#wiki-article').innerText()) && /Chạy cho người chơi/.test(await page.locator('#wiki-article').innerText()),
      'a generated page reads in Vietnamese: registry text by key, page text from the language file');
    // Step 3: registry text (event labels, settings groups, condition phrases) follows the language too.
    await page.click('.tab[data-kind="triggers"]');
    await open('on-join');
    await page.waitForSelector('#trigger-event-chips .event-chip');
    const eventLabels = await page.locator('#trigger-event-chips strong').allTextContents();
    check(eventLabels.indexOf('Người chơi vào mạng') >= 0, 'event labels from the registry are Vietnamese', eventLabels.join(' | '));
    check(await page.locator('#trigger-settings .event-card-id', { hasText: 'join' }).first().textContent() === 'join', 'event ids stay untranslated');
    const settingsText = await page.locator('#trigger-settings').innerText();
    check(/Giới hạn theo người chơi/.test(settingsText), 'settings group names from the registry are Vietnamese');
    // Step 5: the screen's own text (stage headings, buttons, flow summary) is Vietnamese too.
    const detailText = await page.locator('#detail').innerText();
    check(/Khi nào chạy/i.test(detailText) && /Làm gì/i.test(detailText), "the trigger screen's own headings are Vietnamese", detailText.slice(0, 200));
    check(!/When it runs|What it does|Nothing happens when this runs/i.test(detailText), 'no English heading is left on the trigger screen');
    await page.click('#help-tab');
    await page.selectOption('#locale-select', 'en');
    await page.waitForFunction(() => document.documentElement.lang === 'en');
    check(await page.locator('.tab[data-kind="commands"]').innerText() === 'Commands', 'switching back restores English');

    // A language added only as a file in the server's lang/ folder.
    check(await page.locator('#locale-select option[value="de"]').innerText() === 'Deutsch', 'a language file dropped into lang/ appears in the picker under its own name');
    await page.click('#help-tab');
    await page.click('.wiki-nav-item[data-wiki-page="overview"]');
    await page.selectOption('#locale-select', 'de');
    await page.waitForFunction(() => document.documentElement.lang === 'de' && /Überblick/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(await page.locator('.tab[data-kind="commands"]').innerText() === 'Befehle' && await page.locator('.tab[data-kind="triggers"]').innerText() === 'Triggers',
      'its translated messages are used and the untranslated ones fall back to English');
    check(/Sprachordner des Servers/.test(await page.locator('#wiki-article').innerText()), 'a Wiki page from lang/wiki/<code>/ is shown');
    await page.click('.wiki-nav-item[data-wiki-page="configs"]');
    await page.waitForFunction(() => /Configs tab/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
    check(/not translated yet/.test(await page.locator('#wiki-article').innerText()), 'a Wiki page it does not have falls back to English with a note');
    await page.selectOption('#locale-select', 'en');
    await page.waitForFunction(() => document.documentElement.lang === 'en');

    await fetch(base + '/__mock/mode/nowiki');
    await page.reload();
    await page.waitForSelector('#help-host .error, #help-host [role="alert"], #help-host button', { timeout: 8000 }).catch(() => {});
    check(/could not be loaded/.test(await page.locator('#help-host').innerText()), 'a missing Wiki shows a clear message');
    await page.click('.tab[data-kind="commands"]');
    await page.waitForSelector('#list li');
    check(await page.locator('#list li').count() > 0, 'the rest of Weditor keeps working without the Wiki');
    await fetch(base + '/__mock/mode/ok');
  }

  // ---- M17a: the seamless layout fits a phone and a desktop ----
  for (const width of (mine() ? [390, 1440] : [])) {
    const lctx = await browser.newContext({ viewport: { width, height: 844 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const lp = await lctx.newPage();
    lp.on('pageerror', e => errors.push(String(e)));
    await lp.goto(base + '/dev-login' + COMMANDS);
    await lp.waitForSelector('#workspace:not(.hidden)');
    const tabs = [['commands', '.tab[data-kind="commands"]'], ['triggers', '.tab[data-kind="triggers"]'], ['configs', '#configs-tab'], ['backups', '#backups-tab'], ['wiki', '#help-tab']];
    // Scrolled to the very end, where the open screen ends and where the bars fixed to the bottom of the window (the
    // tab bar on a phone, the draft bar) begin. The tab bar once covered the last 58px of every screen on a phone:
    // the room reserved for it was overridden by a later rule.
    const pageEnd = () => lp.evaluate(async () => {
      window.scrollTo(0, document.scrollingElement.scrollHeight);
      await new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r)));
      const bars = [document.querySelector('.nav-rail'), document.getElementById('draft-panel')]
        .filter(e => e && !e.classList.contains('hidden') && getComputedStyle(e).position === 'fixed' && e.getBoundingClientRect().height > 0)
        .map(e => e.getBoundingClientRect().top);
      const screens = Array.from(document.querySelector('.workspace-main').children)
        .filter(e => !e.matches('#draft-panel, #draft-diff-panel') && getComputedStyle(e).display !== 'none' && e.getBoundingClientRect().height > 0);
      return { end: Math.round(Math.max(...screens.map(e => e.getBoundingClientRect().bottom)) * 10) / 10,
        barsTop: Math.round(Math.min(window.innerHeight, ...bars) * 10) / 10, scrolls: document.scrollingElement.scrollHeight > window.innerHeight + 100 };
    });
    const wide = [];
    for (const [name, selector] of tabs) {
      await lp.click(selector);
      await lp.waitForTimeout(500);
      const overflow = await lp.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      if (overflow > 0) wide.push(name + ' +' + overflow + 'px');
    }
    check(wide.length === 0, 'at ' + width + 'px no tab makes the page wider than the window', wide.join(', '));
    // Long pages: a command and a trigger open, Configs and the Wiki (Backups lists files and is shorter).
    const openDefinition = async (tab, name) => {
      await lp.click(tab);
      await toList(lp);
      await lp.locator('#list').getByText(name, { exact: true }).first().click();
      await lp.waitForSelector('#detail h2:has-text("' + name + '")');
    };
    const longPages = [['the welcome command', () => openDefinition('.tab[data-kind="commands"]', 'welcome')],
      ['the on-join trigger', () => openDefinition('.tab[data-kind="triggers"]', 'on-join')],
      ['Configs', () => lp.click('#configs-tab')], ['the Wiki', () => lp.click('#help-tab')], ['Backups', () => lp.click('#backups-tab')]];
    // No draft here (an earlier check may have left one), so only the tab bar is at the bottom; the draft case is below.
    await lp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await lp.evaluate(() => loadSession());
    await lp.waitForSelector('#draft-panel.hidden', { state: 'attached' });
    const covered = [], short = [];
    for (const [name, open] of longPages) {
      await open();
      await lp.waitForTimeout(500);
      const end = await pageEnd();
      if (!end.scrolls && name !== 'Backups') short.push(name);
      if (end.end > end.barsTop + 0.5) covered.push(name + ' ' + JSON.stringify(end));
    }
    check(covered.length === 0 && (width > 820 || short.length === 0),
      'at ' + width + 'px the end of each page scrolls clear of the bars fixed to the bottom of the window', (short.length ? 'not taller than the window: ' + short.join(', ') + '; ' : '') + covered.join(', '));

    await lp.click('#configs-tab');
    await lp.waitForSelector('.config-field');
    const fields = await lp.evaluate(() => Array.from(document.querySelectorAll('.config-field')).map(field => {
      const copy = field.querySelector('.config-field-copy').getBoundingClientRect();
      const control = field.querySelector('.config-field-control').getBoundingClientRect();
      return { name: (field.querySelector('label') || {}).textContent, copyBottom: copy.bottom, copyRight: copy.right, controlTop: control.top, controlLeft: control.left };
    }));
    if (width === 390) {
      const squeezed = fields.filter(f => f.controlTop < f.copyBottom - 0.5);
      check(fields.length > 0 && squeezed.length === 0, 'on a phone each Configs control sits below its description, not over it', squeezed.map(f => f.name).join(', '));
    } else {
      const stacked = fields.filter(f => f.controlLeft < f.copyRight - 0.5);
      check(fields.length > 0 && stacked.length === 0, 'on a desktop each Configs control sits beside its description', stacked.map(f => f.name).join(', '));
    }

    await lp.click('.tab[data-kind="commands"]');
    await lp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await lp.evaluate(() => api('/api/commands/broadcast/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }));
    await lp.evaluate(() => loadSession());
    await lp.waitForSelector('#draft-panel:not(.hidden)');
    await lp.waitForTimeout(400);
    const bar = await lp.evaluate(() => {
      const r = document.getElementById('draft-panel').getBoundingClientRect();
      const info = document.querySelector('#draft-panel .draft-info').getBoundingClientRect();
      const rail = document.querySelector('.nav-rail').getBoundingClientRect();
      const railFixed = getComputedStyle(document.querySelector('.nav-rail')).position === 'fixed';
      return { left: r.left, right: r.right, bottom: r.bottom, top: r.top, infoLeft: info.left, w: document.body.clientWidth, h: window.innerHeight, railTop: rail.top, railFixed };
    });
    // M19a: below 820px the nav rail folds into a fixed bottom bar and the draft bar docks immediately above it
    // instead of the viewport edge, so the two never overlap (docs/M19_WEDITOR_GITHUB_UI_SCOPE.md, decision 1).
    const dockedToEdge = bar.bottom === bar.h;
    const dockedAboveRail = bar.railFixed && Math.abs(bar.bottom - bar.railTop) < 0.5 && bar.top < bar.railTop;
    check(bar.left === 0 && bar.right === bar.w && bar.infoLeft >= 0 && (bar.railFixed ? dockedAboveRail : dockedToEdge),
      'at ' + width + 'px the draft bar is docked to the bottom edge (or, with a fixed bottom nav bar, directly above it with no overlap) and fully on screen', JSON.stringify(bar));
    await toList(lp);
    await lp.locator('#list').getByText('welcome', { exact: true }).first().click();
    await lp.waitForSelector('#detail h2:has-text("welcome")');
    await lp.waitForTimeout(300);
    const draftEnd = await pageEnd();
    check(draftEnd.scrolls && draftEnd.end <= draftEnd.barsTop + 0.5 && draftEnd.barsTop < bar.h - 1,
      'at ' + width + 'px with a draft open, the end of the page scrolls clear of the draft bar' + (bar.railFixed ? ' and the tab bar under it' : ''), JSON.stringify(draftEnd));
    await lp.click('.tab[data-kind="commands"]');
    await lp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));

    // ---- M17b ----
    const lviolations = async (label) => {
      await lp.waitForTimeout(700);
      await lp.evaluate(axeSource);
      const res = await lp.evaluate(async () => await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
      return res.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ') + ' @' + label);
    };
    if (width === 390) {
      // The top bar scrolls away, and its ::after line stays on its lower edge. The line is absolutely positioned, so
      // its containing block must be the top bar: with a static top bar it was drawn across the page at the bottom
      // of the first screen. Found by scanning every absolutely positioned ::before / ::after on each screen.
      await lp.click('#configs-tab');
      await lp.waitForSelector('.config-field');
      const topbar = await lp.evaluate(async () => {
        const bar = document.querySelector('.topbar');
        const cs = getComputedStyle(bar), line = getComputedStyle(bar, '::after');
        window.scrollTo(0, 400);
        await new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r)));
        const scrolledBottom = bar.getBoundingClientRect().bottom;
        window.scrollTo(0, 0);
        const loose = [];
        document.querySelectorAll('*').forEach(e => ['::before', '::after'].forEach(p => {
          const s = getComputedStyle(e, p);
          if (s.content !== 'none' && s.content !== 'normal' && s.display !== 'none' && s.position === 'absolute' && getComputedStyle(e).position === 'static' && e.offsetParent !== e.parentNode) loose.push(e.className + p);
        }));
        return { position: cs.position, scrolledBottom, lineHeight: line.height, lineBottom: line.bottom, loose };
      });
      check(topbar.position !== 'sticky' && topbar.position !== 'fixed' && topbar.scrolledBottom < 0,
        'on a phone the top bar scrolls away with the page', JSON.stringify(topbar));
      check(topbar.loose.length === 0, 'on a phone every absolutely positioned ::before / ::after is anchored to its own element or to the control it is in (the top bar line stays on the top bar)', topbar.loose.join(', '));
      // M19a: below 820px the rail folds into a fixed bottom tab bar (docs/M19_WEDITOR_GITHUB_UI_SCOPE.md) — all
      // its six items sit in even columns with no overflow menu (About is in the account panel there), so every item must stay on
      // screen with none cut off or overlapping another, in both languages (Vietnamese labels are longer).
      // The last run has a font as wide as the widest a phone or CI's Linux has.
      for (const [locale, wide] of [['en', false], ['vi', false], ['en', true], ['vi', true]]) {
        await lp.selectOption('#locale-select', locale);
        await lp.waitForFunction(l => document.documentElement.lang === l, locale);
        await lp.evaluate(on => {
          const sheet = document.styleSheets[0], ours = sheet.cssRules[0].selectorText === '.nav-rail .tab-label';
          if (on && !ours) sheet.insertRule('.nav-rail .tab-label { font-family: Verdana, "DejaVu Sans" !important; }', 0);
        }, wide);
        const row = await lp.evaluate(() => {
          // In on-screen order, not DOM order: the bar reorders its items so Commands and Triggers sit in the middle.
          const items = Array.from(document.querySelectorAll('.nav-rail > button')).filter(b => b.offsetWidth)
            .map(b => ({ b, r: b.getBoundingClientRect() })).sort((x, y) => x.r.left - y.r.left);
          const rects = items.map(x => x.r);
          const cut = items.filter(x => x.r.left < -0.5 || x.r.right > window.innerWidth + 0.5).map(x => x.b.textContent.trim());
          let overlap = false;
          for (let i = 1; i < rects.length; i++) if (rects[i].left < rects[i - 1].right - 0.5) overlap = true;
          // The open page carries a pill behind its icon (its ::after), and no other item does; it must clear the label under it.
          const tiles = items.map(x => {
            const s = getComputedStyle(x.b, '::after');
            if (s.content === 'none' || s.opacity === '0') return null;
            const tileBottom = x.r.top + parseFloat(s.top) + parseFloat(s.height);
            return { open: x.b.classList.contains('active'), id: x.b.dataset.kind || x.b.id, clear: tileBottom <= x.b.querySelector('.tab-label').getBoundingClientRect().top + 0.5 };
          }).filter(Boolean);
          return { count: rects.length, // even columns; only one whose word needs more room (a wide font, the bold names) may be wider, and by no more
            even: (() => {
              const wide = i => items[i].b.querySelector('.tab-label').getBoundingClientRect().width + 4 + 1.5;
              const usual = rects.map(r => r.width).filter((w, i) => w > wide(i));
              return usual.length >= 3 && Math.max(...usual) - Math.min(...usual) < 1.5 && rects.every((r, i) => r.width <= wide(i) || r.width <= Math.min(...usual) + 1.5);
            })(),
            widths: rects.map(r => Math.round(r.width)), cut, overlap, order: items.map(x => x.b.dataset.kind || x.b.id), tiles };
        });
        check(row.tiles.length === 1 && row.tiles.every(r => r.open && r.clear),
          'on a phone only the open page is marked in the bottom bar, and the mark clears its label (' + locale + (wide ? ', a wide font' : '') + ')', JSON.stringify(row.tiles));
        check(row.count === 6 && row.even && row.cut.length === 0 && !row.overlap, 'on a phone every bottom nav item is fully visible and none overlaps (' + locale + (wide ? ', a wide font' : '') + ')', JSON.stringify(row));
        check(row.order.join() === 'overview-tab,commands,triggers,configs-tab,backups-tab,help-tab',
          'on a phone the bottom bar has the order of the rail of a laptop (' + locale + (wide ? ', a wide font' : '') + ')', JSON.stringify(row.order));
      }
      await lp.evaluate(() => document.styleSheets[0].deleteRule(0));
      // a window with room for it has the names beside the icons, in one line in the middle, and one mark around both
      await lp.setViewportSize({ width: 740, height: 844 });
      await lp.waitForFunction(() => innerWidth === 740 && getComputedStyle(document.querySelector('.nav-rail > .active')).flexDirection === 'row', null, { timeout: 5000 }).catch(() => {});
      await lp.waitForTimeout(300);
      const line = await lp.evaluate(() => {
        const items = Array.from(document.querySelectorAll('.nav-rail > button')).filter(b => b.offsetWidth).map(b => ({ r: b.getBoundingClientRect(), i: b.querySelector('.tab-icon').getBoundingClientRect(), l: b.querySelector('.tab-label').getBoundingClientRect() })).sort((x, y) => x.r.left - y.r.left);
        const mark = getComputedStyle(document.querySelector('.nav-rail > .active'), '::after'), open = document.querySelector('.nav-rail > .active').getBoundingClientRect(), last = items[items.length - 1].r;
        return { count: items.length, beside: items.every(x => x.l.left >= x.i.right + 4 && Math.abs((x.l.top + x.l.bottom) / 2 - (x.i.top + x.i.bottom) / 2) < 1), icons: items.every(x => x.i.width === 16), whole: items.every((x, i) => x.l.right <= x.r.right && (!i || x.r.left >= items[i - 1].r.right)),
          middle: Math.abs(items[0].r.left - (document.documentElement.clientWidth - last.right)) < 1.5, mark: Math.abs(parseFloat(mark.width) - open.width) < 0.6 && mark.opacity === '1' };
      });
      check(line.count === 6 && line.beside && line.icons && line.whole && line.middle && line.mark, 'in a narrow window the bottom bar has its names beside the icons, in the middle', JSON.stringify(line));
      await lp.setViewportSize({ width: 390, height: 844 });
      await lp.waitForFunction(() => innerWidth === 390 && getComputedStyle(document.querySelector('.nav-rail > .active')).flexDirection === 'column', null, { timeout: 5000 }).catch(() => {});
      await lp.selectOption('#locale-select', 'en');
      await lp.waitForFunction(() => document.documentElement.lang === 'en');

      // About, on a phone: in the account panel, which closes behind it
      await lp.click('#session-account');
      await lp.click('#session-about');
      await lp.waitForSelector('.about-page');
      check(await lp.locator('#session-panel').isHidden() && !(await lp.locator('#about-tab').isVisible()), 'on a phone About opens from the account panel');
      // A list shorter than the screen goes on in its own colour to the bottom bar; Backups, whose list is stacked, too
      for (const screen of ['.tab[data-kind="commands"]', '#backups-tab']) {
        await lp.click(screen);
        await lp.waitForTimeout(300);
        if (await lp.locator('#detail-back').isVisible()) { await lp.click('#detail-back'); await lp.waitForTimeout(300); }
        const ground = await lp.evaluate(() => {
          const panel = getComputedStyle(document.querySelector('.nav-rail')).backgroundColor, page = getComputedStyle(document.body, '::before');
          return { panel, page: page.backgroundColor, image: page.backgroundImage };
        });
        check(ground.page === ground.panel && ground.image === 'none', 'on a phone the list and the bottom bar are one surface (' + screen + ')', JSON.stringify(ground));
      }

      await lp.click('#help-tab');
      await lp.waitForSelector('#wiki-article h2');
      const folded = await lp.evaluate(() => ({
        toggle: getComputedStyle(document.getElementById('wiki-pages-toggle')).display !== 'none',
        expanded: document.getElementById('wiki-pages-toggle').getAttribute('aria-expanded'),
        listHidden: getComputedStyle(document.getElementById('wiki-pages')).display === 'none',
        current: document.getElementById('wiki-pages-current').textContent,
        titleBottom: document.querySelector('#wiki-article h2').getBoundingClientRect().bottom,
        h: window.innerHeight
      }));
      check(folded.toggle && folded.expanded === 'false' && folded.listHidden && folded.current.length > 0, 'on a phone the Wiki page list is folded behind a button that names the open page', JSON.stringify(folded));
      check(folded.titleBottom <= folded.h, 'on a phone the Wiki page title is on the first screen', JSON.stringify(folded));
      const axeWikiPhone = await lviolations('wiki-phone');
      await lp.click('#wiki-pages-toggle');
      check(await lp.evaluate(() => getComputedStyle(document.getElementById('wiki-pages')).display !== 'none' && document.getElementById('wiki-pages-toggle').getAttribute('aria-expanded') === 'true'), 'the button opens the page list');
      await lp.click('.wiki-nav-item[data-wiki-page="configs"]');
      await lp.waitForFunction(() => /Configs tab/.test((document.querySelector('#wiki-article h2') || {}).textContent || ''));
      check(await lp.evaluate(() => getComputedStyle(document.getElementById('wiki-pages')).display === 'none' && /Configs tab/.test(document.getElementById('wiki-pages-current').textContent)), 'choosing a page folds the list again and the button names the new page');

      await lp.click('.tab[data-kind="commands"]');
      await toList(lp);
      const phoneTools = await lp.locator('#list-tools > .list-tool').evaluateAll(all => all.map(b => b.title).join(' | '));
      check(phoneTools === 'Add command | Create YAML file | Import YAML | Export everything as a bundle | Press / to focus search' && await lp.locator('#list-ends > #list-fold').isVisible() && await lp.locator('#list-menu').isHidden() && await lp.locator('#list-hide').isHidden(),
        'on a phone the tools of the list are in the row over it, and nothing offers to hide the list, which is a screen of its own', phoneTools);
      await lp.click('#list-import');
      await lp.waitForSelector('#import-paste');
      const fileButton = await lp.evaluate(() => {
        const button = document.querySelector('.import-drop-button'), like = document.querySelector('.import-dialog .apply-actions .link'), native = document.getElementById('import-file'), box = native.getBoundingClientRect();
        const face = e => { const c = getComputedStyle(e); return [c.fontFamily, c.fontSize, c.borderTopLeftRadius, c.borderTopWidth, c.borderTopColor].join('|'); };
        return { face: face(button), like: face(like), back: getComputedStyle(button).backgroundColor, height: button.getBoundingClientRect().height, native: box.right > 0 && getComputedStyle(native).clip === 'auto' && getComputedStyle(native).clipPath === 'none' && box.width > 1 };
      });
      check(fileButton.face === fileButton.like && fileButton.back !== 'rgb(239, 239, 239)' && fileButton.height >= 36 && !fileButton.native, 'the Import file picker is a button like the others; the browser\'s own is not seen', JSON.stringify(fileButton));
      const axeImportPhone = await lviolations('import-phone');
      check(axeWikiPhone.length === 0 && axeImportPhone.length === 0, 'axe: no WCAG A/AA violation on the folded Wiki and the Import dialog on a phone', [...axeWikiPhone, ...axeImportPhone].join(' ; '));
      await lp.evaluate(() => api('/api/import/cancel', { method: 'POST', body: {} }).catch(() => {}));
    } else {
      await lp.click('.tab[data-kind="commands"]');
      const edges = await lp.evaluate(() => {
        const search = document.querySelector('#list-head .search-field').getBoundingClientRect();
        const list = document.getElementById('list').getBoundingClientRect();
        return { searchRight: search.right, listRight: list.right };
      });
      check(edges.searchRight <= edges.listRight, 'on a desktop the search stays within the list it filters', JSON.stringify(edges));
      // M17c: the editors link to the reference and show the same registry text.
      await toList(lp);
      await lp.locator('#list').getByText('welcome', { exact: true }).first().click();
      await lp.waitForSelector('#detail h2:has-text("welcome")');
      await openAdd(lp);
      const hint = await lp.locator('#action-add .act-about').first().innerText();
      const hintParts = await lp.evaluate(() => { const box = document.querySelector('#action-add .act-about'), code = box.querySelector('code'); return { id: code ? code.textContent : '', words: box.firstChild.textContent }; });
      check(hintParts.id === 'message' && /^[A-Z].{20,}\.$/.test(hintParts.words) && /In the Wiki/.test(hint), 'under the name of the new action: what it does, its name in the YAML, and a link to the Wiki', hint);
      await lp.click('.tab[data-kind="triggers"]');
      await toList(lp);
      await lp.locator('#list').getByText('on-join', { exact: true }).first().click();
      await lp.waitForSelector('.event-chip[data-event="join"] .wiki-ref-link');
      await lp.click('.event-chip[data-event="join"] .wiki-ref-link');
      await lp.waitForSelector('#wiki-float #wiki-h-join');
      await lp.waitForTimeout(300);
      // M29: it opens in the floating Wiki, beside the trigger, focused on the entry
      check(await lp.evaluate(() => document.activeElement && document.activeElement.id) === 'wiki-h-join' && await lp.locator('#help-tab.active').count() === 0,
        'a chosen event links to its entry in the Wiki');
      await lp.keyboard.press('Escape');
      check(!(await lp.evaluate(() => document.getElementById('trigger-event-join') && document.getElementById('trigger-event-join').checked === false)), 'following the link does not change the event choice');
      await lp.click('.tab[data-kind="commands"]');
      await lp.click('#configs-tab');
      await lp.waitForSelector('.config-field');
      if (width > 500) { await lp.setViewportSize({ width: 1920, height: 844 }); await lp.waitForTimeout(200); }
      const widest = await lp.evaluate(() => Math.max.apply(null, Array.from(document.querySelectorAll('.config-field')).map(f => f.getBoundingClientRect().width)));
      check(widest > 1080 && widest <= 1280, 'on a wide screen a Configs row uses the room, up to 1280px', String(widest));
      check(await lp.evaluate(() => { const shadow = el => getComputedStyle(el).boxShadow; return shadow(document.getElementById('list')) === 'none' && shadow(document.getElementById('detail')) === 'none'; }), 'the Explorer and detail panes are split by a hairline, without a card shadow');
    }
    await lp.selectOption('#locale-select', 'vi');
    await lp.waitForFunction(() => document.documentElement.lang === 'vi');
    check(await lp.evaluate(() => [reviewChangeKind('ADDED'), reviewChangeKind('CHANGED'), reviewChangeKind('REMOVED')].join(',')) === 'thêm,sửa,xoá', 'the Review change kind is shown in the page language, not as the server enum');
    await lp.selectOption('#locale-select', 'en');
    await lctx.close();
  }

  // ---- Tooltips follow a language switch; the Wiki page list is a flush full-height sidebar ----
  if (mine()) {
    const tctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const tp = await tctx.newPage();
    tp.on('pageerror', e => errors.push(String(e)));
    await tp.goto(base + '/dev-login' + COMMANDS);
    await tp.waitForSelector('#workspace:not(.hidden) #list-tools .list-tool');
    const tips = () => tp.evaluate(() => ({
      resizer: document.getElementById('explorer-resizer').title,
      clockAdd: (document.getElementById('session-clock-add') || {}).title || '',
      menu: document.getElementById('list-menu').title,
      tools: Array.from(document.querySelectorAll('#list-tools > .list-tool')).map(b => b.textContent + '/' + b.title).join(),
      fold: document.getElementById('list-fold').title,
      search: document.getElementById('list-find').title,
      hide: document.getElementById('list-hide').title,
      show: document.getElementById('list-show').title
    }));
    const english = await tips();
    await tp.selectOption('#locale-select', 'vi');
    await tp.waitForFunction(() => document.documentElement.lang === 'vi');
    await tp.waitForTimeout(300);
    const vietnamese = await tips();
    const expected = await tp.evaluate(() => ({ resizer: t('ui.renderList.resizeExplorer'), clockAdd: t('ui.expiry.clockAdd'), menu: t('ui.list.menu'),
      fold: t('ui.renderList.collapseAllFiles'),
      tools: [t('ui.list.preset') + '/' + t('ui.buildAddDialog.addCommand'), t('ui.list.newFile') + '/' + t('ui.openCreateFileDialog.createYamlFile'), t('ui.list.import') + '/' + t('ui.import.open'), t('ui.list.export') + '/' + t('ui.export.all'), '/' + t('search.shortcut')].join(),
      search: t('search.shortcut'), hide: t('ui.renderList.hideExplorer') + ' (Ctrl+B)', show: t('ui.renderList.showExplorer') + ' (Ctrl+B)' }));
    check(Object.keys(expected).every(k => vietnamese[k] === expected[k] && vietnamese[k] !== english[k]),
      "switching language re-labels everything around the list and the session clock's +", JSON.stringify({ english, vietnamese }));
    await tp.reload();
    await tp.waitForSelector('#workspace:not(.hidden)');
    await tp.waitForFunction(() => document.documentElement.lang === 'vi');
    await tp.waitForTimeout(300);
    check((await tips()).resizer === expected.resizer, 'a page loaded in Vietnamese labels the Explorer resize handle in Vietnamese');
    await tp.selectOption('#locale-select', 'en');
    await tp.waitForFunction(() => document.documentElement.lang === 'en');
    await tp.click('#help-tab');
    await tp.waitForSelector('.wiki-nav .wiki-search');
    // the top bar's height follows the language (on Linux the Vietnamese labels wrap): let --topbar-h catch up first
    await tp.waitForFunction(() => getComputedStyle(document.documentElement).getPropertyValue('--topbar-h').trim() === document.querySelector('.topbar').offsetHeight + 'px', null, { timeout: 3000 }).catch(() => {});
    // the Wiki rises into place (vc-rise, translateY(6px)); even shortened by reduced motion its first frame can still
    // be measured on a slow machine, so measure once it has finished
    await tp.evaluate(() => Promise.all(document.getElementById('help-host').getAnimations({ subtree: true }).map(a => a.finished.catch(() => {}))));
    const wiki = await tp.evaluate(() => {
      const top = document.querySelector('.topbar').getBoundingClientRect().bottom;
      const nav = document.querySelector('.wiki-nav').getBoundingClientRect();
      const search = document.querySelector('.wiki-search input').getBoundingClientRect();
      // context for a failure: the measured bar, the variable, the scroll and where the page content starts
      return { gap: Math.round(nav.top - top), searchGap: Math.round(search.top - nav.top), navBottom: Math.round(nav.bottom), vh: innerHeight,
        topbarH: getComputedStyle(document.documentElement).getPropertyValue('--topbar-h').trim(), topbarOffset: document.querySelector('.topbar').offsetHeight,
        scrollY: Math.round(window.scrollY), mainTop: Math.round(document.querySelector('main').getBoundingClientRect().top) };
    });
    check(Math.abs(wiki.gap) <= 1 && wiki.searchGap <= 14 && wiki.navBottom >= wiki.vh - 1,
      'the Wiki page list starts right under the top bar, search first, and runs the full height', JSON.stringify(wiki));
    await tctx.close();
  }

  // ---- Configs unlocks as soon as the Commands/Triggers draft is discarded, without a manual Refresh ----
  if (mine()) {
    const kctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const kp = await kctx.newPage();
    kp.on('pageerror', e => errors.push(String(e)));
    await kp.goto(base + '/dev-login' + COMMANDS);
    await kp.waitForSelector('#workspace:not(.hidden)');
    await kp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await kp.evaluate(() => api('/api/commands/broadcast/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }));
    await kp.evaluate(() => loadSession());
    await kp.waitForSelector('#draft-panel:not(.hidden)');
    await kp.click('#configs-tab');
    await kp.waitForSelector('#configs-bar-status', { state: 'attached' });
    const lockedText = await kp.locator('#configs-bar-status').textContent();
    check(/Locked/.test(lockedText), 'Configs is locked while a Commands/Triggers draft is open', lockedText);
    await kp.click('#draft-panel button[aria-label="Discard"]');
    await kp.getByRole('button', { name: 'Discard draft', exact: true }).click();
    await kp.waitForSelector('#draft-panel.hidden', { state: 'attached' });
    let unlocked = true;
    try { await kp.waitForFunction(() => !/Locked/.test((document.getElementById('configs-bar-status') || {}).textContent || ''), null, { timeout: 3000 }); } catch (e) { unlocked = false; }
    check(unlocked && await kp.locator('.config-banner').filter({ hasText: 'draft is open' }).count() === 0,
      'discarding the draft while Configs is open unlocks Configs without a Refresh', await kp.locator('#configs-bar-status').textContent());

    // M36: who is signed in, what they may do, the connection and the times are behind the name at the top right (they
    // are no settings, so they left Configs), with + and Sign out.
    check(await kp.locator('.config-session').count() === 0 && !(await kp.locator('#session-panel').isVisible()), 'the sign-in is no part of Configs, and its panel is closed at first');
    await kp.click('#session-account');
    const signIn = await kp.evaluate(() => {
      const panel = document.getElementById('session-panel'), box = panel.getBoundingClientRect(), rows = {};
      panel.querySelectorAll('dt').forEach(dt => { rows[dt.textContent.trim()] = dt.nextElementSibling ? dt.nextElementSibling.textContent.trim() : ''; });
      return { rows, who: panel.querySelector('.session-panel-who').textContent, buttons: Array.from(panel.querySelectorAll('button')).filter(b => !b.hidden && b.offsetWidth).map(b => b.textContent.trim()),
        editable: panel.querySelectorAll('input, select, textarea').length, inside: box.left >= 0 && box.right <= document.body.clientWidth && box.bottom <= innerHeight,
        expanded: document.getElementById('session-account').getAttribute('aria-expanded'), focused: document.activeElement === panel };
    });
    check(signIn.expanded === 'true' && signIn.focused && signIn.inside, 'the name at the top right opens the panel, inside the window, with the focus in it', JSON.stringify(signIn));
    check(/069f3c1a/.test(signIn.who) && /^view, edit/.test(signIn.rows['Permissions'] || ''), 'it names who is signed in and what they may do, in words', JSON.stringify(signIn));
    check(/localhost:\d+/.test(signIn.rows['Connection'] || '') && /\d/.test(signIn.rows['Signed in'] || ''),
      'it says how the page reaches the proxy and when the sign-in was', JSON.stringify(signIn.rows));
    check(/^in \d+ minutes without use/.test(signIn.rows['Ends'] || '') && /^8 hours after sign-in; [5-8] hours.* left$/.test(signIn.rows['Limit'] || ''),
      'it says when the session ends and how long the sign-in limit leaves', JSON.stringify(signIn.rows));
    check(signIn.editable === 0 && signIn.buttons.length === 2 && signIn.buttons[1] === 'Sign out', 'it is read only, with + and Sign out', JSON.stringify(signIn.buttons));
    const endsBefore = signIn.rows['Ends'];
    await kp.click('#session-extend');
    await kp.waitForFunction(before => { const panel = document.getElementById('session-panel'); return !!panel && !panel.hidden && !panel.textContent.includes(before); }, endsBefore, { timeout: 4000 }).catch(() => {});
    check(await kp.locator('#session-panel').isVisible() && await kp.evaluate(before => !document.getElementById('session-panel').textContent.includes(before), endsBefore), '+ adds time and the open panel shows the new end', endsBefore);
    await kp.keyboard.press('Escape');
    check(!(await kp.locator('#session-panel').isVisible()) && await kp.evaluate(() => document.activeElement.id) === 'session-account', 'Escape closes it, with the focus back on the name');
    await kctx.close();
  }

  // ---- Save: one step from the draft bar or Ctrl+S; Save / Discard and continue when another definition is edited ----
  if (mine()) {
    const sctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const sp = await sctx.newPage();
    sp.on('pageerror', e => errors.push(String(e)));
    await sp.goto(base + '/dev-login' + COMMANDS);
    await sp.waitForSelector('#workspace:not(.hidden)');
    await sp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await sp.evaluate(() => loadSession());
    await sp.click('.tab[data-kind="triggers"]');
    const openTrigger = async (name) => {
      await toList(sp);
      await sp.locator('#list').getByText(name, { exact: true }).first().click();
      await sp.waitForSelector('#detail h2:has-text("' + name + '")');
      await sp.evaluate(() => { const d = document.querySelector('details[data-flow-group="Per-player limits"]'); bringOutPartOf(d); d.open = true; });
      await sp.waitForSelector('#trigger-field-cooldown');
    };
    const setCooldown = async (value, commit) => {
      await sp.fill('#trigger-field-cooldown', value);
      if (commit) await sp.press('#trigger-field-cooldown', 'Tab');
    };
    const toastText = () => sp.locator('#toasts').innerText().catch(() => '');
    const clearToasts = () => sp.evaluate(() => { const t = document.getElementById('toasts'); if (t) t.textContent = ''; });

    await openTrigger('after-welcome');
    await setCooldown('41s', true);
    await sp.waitForSelector('#draft-panel:not(.hidden) .draft-save');
    check(/Save/.test(await sp.locator('#draft-panel .draft-save').innerText()) && await sp.locator('#draft-panel .draft-review-toggle').getAttribute('aria-label') === 'Review changes',
      'the draft bar has Save as its main action and Review changes beside it');

    // Ctrl+S straight from the field: the typed value is sent first, then saved, without opening the review
    await clearToasts();
    await setCooldown('52s', false);
    await sp.keyboard.press('Control+s');
    await sp.waitForSelector('#draft-panel.hidden', { state: 'attached', timeout: 8000 }).catch(() => {});
    check(await sp.evaluate(() => state.draft === null) && /Saved triggers\/after-welcome\.yml/.test(await toastText()) && await sp.locator('#review-host:not(.hidden)').count() === 0,
      'Ctrl+S in a field saves the draft in one step', await toastText());
    await openTrigger('after-welcome');
    check(await sp.inputValue('#trigger-field-cooldown') === '52s', 'and what was typed last is what was saved', await sp.inputValue('#trigger-field-cooldown'));

    // the Save button
    await setCooldown('53s', true);
    await sp.waitForSelector('#draft-panel:not(.hidden) .draft-save');
    await clearToasts();
    await sp.click('#draft-panel .draft-save');
    await sp.waitForSelector('#draft-panel.hidden', { state: 'attached', timeout: 8000 }).catch(() => {});
    check(await sp.evaluate(() => state.draft === null) && /Saved/.test(await toastText()), 'Save in the draft bar saves the draft', await toastText());

    // another definition while this one has unsaved edits: Save and continue keeps what was typed there
    await clearToasts();
    await setCooldown('61s', true);
    await sp.waitForSelector('#draft-panel:not(.hidden)');
    await openTrigger('on-command');
    await setCooldown('17s', true);
    await sp.waitForSelector('.draft-switch-dialog', { timeout: 8000 }).catch(() => {});
    check(await sp.locator('.draft-switch-dialog').count() === 1, 'editing another definition asks first');
    await sp.locator('.draft-switch-dialog button', { hasText: 'Save and continue' }).click();
    await sp.waitForFunction(() => state.draft && state.draft.name === 'on-command', null, { timeout: 8000 }).catch(() => {});
    check(await sp.evaluate(() => state.draft && state.draft.name) === 'on-command' && await sp.inputValue('#trigger-field-cooldown') === '17s',
      'Save and continue saves the first and makes the new edit, keeping the typed value', JSON.stringify(await sp.evaluate(() => state.draft)));
    check(/Saved triggers\/after-welcome\.yml/.test(await toastText()), 'the first definition was saved', await toastText());

    // Discard and continue
    await openTrigger('after-welcome');
    await setCooldown('71s', true);
    await sp.waitForSelector('.draft-switch-dialog', { timeout: 8000 }).catch(() => {});
    await sp.locator('.draft-switch-dialog button', { hasText: 'Discard and continue' }).click();
    await sp.waitForFunction(() => state.draft && state.draft.name === 'after-welcome', null, { timeout: 8000 }).catch(() => {});
    check(await sp.evaluate(() => state.draft && state.draft.name) === 'after-welcome', 'Discard and continue drops the held draft and makes the new edit');

    // nothing to save
    await sp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).then(() => { state.draft = null; renderDraftPanel(); }));
    await clearToasts();
    await sp.locator('#detail h2').click();
    await sp.keyboard.press('Control+s');
    await sp.waitForTimeout(300);
    check(/Nothing to save/.test(await toastText()), 'Ctrl+S without a draft says there is nothing to save', await toastText());
    // a language switch with an action being edited: the page is redrawn in the new language and the typed text stays
    await sp.click('.tab[data-kind="commands"]');
    await toList(sp);
    await sp.locator('#list').getByText('welcome', { exact: true }).first().click();
    await sp.waitForSelector('#detail h2:has-text("welcome")');
    await sp.locator('#action-editor button[aria-label^="Edit action 1"]').first().click();
    const actionField = sp.locator('#action-fields textarea, #action-fields input').first();
    await actionField.fill('typed before the switch');
    await sp.selectOption('#locale-select', 'vi');
    await sp.waitForFunction(() => document.documentElement.lang === 'vi' && /Lệnh/.test(document.querySelector('.tab[data-kind="commands"]').innerText), null, { timeout: 6000 });
    await sp.waitForTimeout(1200);
    const switchedForm = await sp.evaluate(() => ({
      value: (document.querySelector('#action-fields textarea, #action-fields input') || {}).value,
      editing: formState.editIndex,
      title: (document.querySelector('#detail .stage-head, #detail h3') || {}).textContent || ''
    }));
    check(switchedForm.value === 'typed before the switch' && switchedForm.editing === 0,
      'a language switch keeps the action being edited and the text typed into it', JSON.stringify(switchedForm));
    check(/Các bước|Làm gì|Hành động|hành động/.test(await sp.locator('#detail').innerText()), 'and the open definition is drawn in the new language');
    await sp.selectOption('#locale-select', 'en');
    await sp.waitForTimeout(800);
    if (await sp.locator('#confirm-overlay-host .primary').count()) await sp.locator('#confirm-overlay-host .primary').click();
    // the mock keeps edits in its store: leave both triggers without a cooldown for the checks further down
    await sp.evaluate(async () => {
      // rawApi, not api(): a switch answer would open a dialog and this evaluate would never return
      const shown = state.kind;
      const discardBoth = async () => {
        for (const kind of ['commands', 'triggers']) {
          state.kind = kind;
          await rawApi('/api/draft/discard', { method: 'POST', body: {} }).catch(() => null);
        }
        state.kind = shown;
      };
      for (const name of ['after-welcome', 'on-command']) {
        await discardBoth();
        await rawApi('/api/triggers/' + name + '/trigger', { method: 'POST', body: { op: 'field', field: 'cooldown', clear: true } }).catch(() => null);
      }
      await discardBoth();
      state.draftsByKind = { commands: null, triggers: null };
    });
    await sctx.close();
  }

  // ---- M19a: the nav rail's icon-only tier (821–1279px) and keyboard/aria behaviour ----
  if (mine()) {
    const nctx = await browser.newContext({ viewport: { width: 1000, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const np = await nctx.newPage();
    np.on('pageerror', e => errors.push(String(e)));
    await np.goto(base + '/dev-login' + COMMANDS);
    await np.waitForSelector('#workspace:not(.hidden)');
    const tier = await np.evaluate(() => {
      const rail = document.querySelector('.nav-rail');
      const railWidth = rail.getBoundingClientRect().width;
      const label = document.querySelector('.tab[data-kind="commands"] .tab-label');
      const labelRect = label.getBoundingClientRect();
      return {
        railWidth,
        labelVisible: labelRect.width > 2 && labelRect.height > 2,
        title: document.querySelector('.tab[data-kind="commands"]').getAttribute('title'),
        activeCurrent: document.querySelector('.tab[data-kind="commands"]').getAttribute('aria-current')
      };
    });
    check(tier.railWidth > 0 && tier.railWidth < 100, 'at 1000px the rail is in its icon-only tier, not the full 180px or the phone bottom bar', String(tier.railWidth));
    check(!tier.labelVisible, 'at 1000px the label is visually hidden (off-screen, not display:none)', JSON.stringify(tier));
    check(tier.title === 'Commands', 'the icon-only item still has a tooltip naming it', String(tier.title));
    check(tier.activeCurrent === 'true', 'the active item still reports aria-current in the icon-only tier', String(tier.activeCurrent));
    await np.click('.tab[data-kind="triggers"]');
    await np.waitForTimeout(150);
    check(await np.evaluate(() => document.querySelector('.tab[data-kind="triggers"]').getAttribute('aria-current')) === 'true', 'clicking an icon-only item still switches aria-current');
    // Tab order: focus starts before the rail and reaches all seven items (Overview first, About last) before the search field.
    await np.evaluate(() => document.querySelector('.locale-select').focus());
    const order = [];
    // (the top bar holds the theme button too, so a few more presses than there are rail items)
    for (let i = 0; i < 11; i++) {
      await np.keyboard.press('Tab');
      order.push(await np.evaluate(() => {
        const a = document.activeElement;
        return a && (a.closest('.nav-rail') ? a.dataset.kind || a.id : a.id || a.tagName);
      }));
    }
    const railOrder = order.filter(id => ['overview-tab', 'commands', 'triggers', 'configs-tab', 'backups-tab', 'help-tab', 'about-tab'].includes(id));
    check(railOrder.join() === 'overview-tab,commands,triggers,configs-tab,backups-tab,help-tab,about-tab', 'all seven rail items are reachable by keyboard in document order', JSON.stringify(order));
    await np.evaluate(axeSource);
    const axeRes = await np.evaluate(async () => await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeRes.violations.length === 0, 'axe: no WCAG A/AA violation on the icon-only rail', axeRes.violations.map(v => v.id + ' ' + v.nodes[0].target.join(' ')).join(' ; '));
    await nctx.close();
  }

  // ---- M19c: the persistent draft diff panel ----
  // Found while writing this: restoreValidationMarks() (app.js) already calls /api/draft/review on its own, to
  // reapply field marks whenever the detail form of the definition that owns the open draft redraws — independent
  // of Review or this panel, and already true before M19c. This test never selects a definition into the Detail
  // pane (the draft is created directly through the API, not through the UI's add-action flow), so that path never
  // fires here and the fetch counts below are only the panel's own.
  if (mine()) {
    const dctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const dp = await dctx.newPage();
    dp.on('pageerror', e => errors.push(String(e)));
    let reviewFetches = 0;
    dp.on('request', req => { if (req.url().indexOf('/api/draft/review') >= 0) reviewFetches++; });
    await dp.goto(base + '/dev-login' + COMMANDS);
    await dp.waitForSelector('#workspace:not(.hidden)');
    await dp.click('.tab[data-kind="commands"]');
    await dp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await dp.evaluate(() => api('/api/commands/broadcast/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }));
    await dp.evaluate(() => loadSession());
    await dp.waitForSelector('#draft-panel:not(.hidden)');

    await dp.fill('#query', 'in-progress search text');
    check(reviewFetches === 0, 'no /api/draft/review fetch happens before the panel is ever opened', String(reviewFetches));
    await dp.click('#draft-panel .draft-actions button[aria-controls="draft-diff-panel"]');
    await dp.waitForSelector('#draft-diff-panel.open');
    await dp.waitForFunction(() => { var b = document.getElementById('draft-diff-panel-body'); return b && b.querySelector('.changes'); }, null, { timeout: 6000 });
    check(await dp.inputValue('#query') === 'in-progress search text', 'opening the panel does not lose an in-progress edit elsewhere on the page');
    check(reviewFetches === 1, 'opening the panel fetches the diff exactly once (decision 2: on open)', String(reviewFetches));

    await dp.evaluate(axeSource);
    const axeDraftDiff = await dp.evaluate(async () => await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeDraftDiff.violations.length === 0, 'axe: no WCAG A/AA violation with the diff panel open',
      axeDraftDiff.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ')).join(' ; '));

    // The review is the panel: the diff and the validation render into #review-host inside it,
    // so there is no second, full-page review that could disagree with it.
    check(await dp.locator('#draft-diff-panel #review-host:not(.hidden) .changes').count() === 1
      && await dp.locator('#review-host button').count() === 0 && await dp.locator('#draft-panel .draft-save').isVisible(),
      'the review panel holds the changes list and no buttons of its own: Save is in the bar below it');
    check(await dp.locator('#draft-diff-panel #review-host .validation').count() === 1, 'the review panel shows the validation');
    // A multi-line value is diffed line by line, in the Backups diff style: unchanged lines as context, the new line "+ ".
    const lineDiff = await dp.evaluate(() => {
      const before = ['a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j'].join('\n');
      const result = renderLineDiff([{ kind: 'CHANGED', path: 'commands.x.message', before: before, after: before.replace('b\n', 'b\nNEW\n') }]);
      const rows = Array.from(result.box.querySelectorAll('.diff-line'));
      const plain = r => !['diff-add', 'diff-del', 'diff-hunk', 'diff-fold'].some(c => r.classList.contains(c));
      return {
        tag: result.box.tagName, stat: [result.added, result.removed].join(),
        added: rows.filter(r => r.classList.contains('diff-add')).map(r => r.textContent),
        hunk: rows.filter(r => r.classList.contains('diff-hunk')).map(r => r.textContent),
        context: rows.filter(plain).length,
        folded: rows.filter(r => r.classList.contains('diff-fold')).map(r => r.textContent)
      };
    });
    check(lineDiff.tag === 'PRE' && lineDiff.stat === '1,0' && lineDiff.added.join() === '+ NEW' && lineDiff.hunk.join() === '@@ commands.x.message @@'
      && lineDiff.context === 5 && /5 unchanged lines/.test(lineDiff.folded.join()),
      'the review diff marks an inserted line with + and folds unchanged lines past three of context', JSON.stringify(lineDiff));
    check(await dp.locator('#draft-diff-panel #review-host pre.diff .diff-line').count() > 0
      && await dp.locator('#draft-diff-panel #review-host .backup-changes-head .backup-diff-stat').count() === 1,
      'the review panel shows the line diff under a +added/−removed count, as a Backups snapshot does');
    const barBox = await dp.locator('#draft-panel').boundingBox();
    const panelBox = await dp.locator('#draft-diff-panel').boundingBox();
    check(!!barBox && !!panelBox && Math.abs(panelBox.y + panelBox.height - barBox.y) < 1,
      'the panel ends where the bar with Save begins', JSON.stringify([barBox, panelBox]));
    const top = await dp.evaluate(() => {
      const bar = document.querySelector('.topbar'), ring = bar.wire.stops[0], x = (ring.x + bar.wire.x) / devicePixelRatio, y = (ring.y + bar.wire.y) / devicePixelRatio;
      return { ends: bar.getBoundingClientRect().bottom, line: y + 1, over: +getComputedStyle(bar).zIndex > +getComputedStyle(document.getElementById('draft-diff-panel')).zIndex, ring: x };
    });
    check(!!panelBox && Math.abs(panelBox.y - top.ends) < .1 && Math.abs(top.line - top.ends) < .1 && top.over && top.ring > panelBox.x,
      'the panel begins right under the line of the top bar, whose last ring stands whole over its edge', JSON.stringify([top, panelBox]));
    // another tab of the same person changed the draft meanwhile: Save shows that first, and saves on the second press
    await dp.evaluate(() => { state.reviewed.revision -= 1; state.draft.revision -= 1; return quickSave(); });
    check(await dp.evaluate(() => !!state.draft && state.reviewOpen) && /press Save again/.test(await dp.locator('#toasts').innerText()), 'Save with the review open saves only what is shown there');
    await dp.evaluate(() => { document.getElementById('toasts').textContent = ''; return loadSession(); });
    await dp.click('#draft-panel .draft-review-toggle');
    await dp.waitForSelector('#review-host.hidden', { state: 'attached' });
    check(!(await dp.locator('#draft-diff-panel.open').count()), 'Review changes closes the panel as it opened it');

    // Decision 2: fetched on open and on each draft save while open; never while collapsed, never on a timer.
    reviewFetches = 0;
    await dp.evaluate(() => api('/api/commands/broadcast/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '4s' } } }));
    await dp.evaluate(() => loadSession());
    await dp.waitForTimeout(400);
    check(reviewFetches === 0, 'saving a field while the diff panel is collapsed does not fetch /api/draft/review', String(reviewFetches));
    await dp.click('#draft-panel .draft-actions button[aria-controls="draft-diff-panel"]');
    await dp.waitForSelector('#draft-diff-panel.open');
    await dp.waitForTimeout(300);
    check(reviewFetches === 1, 'reopening the panel fetches the diff again', String(reviewFetches));
    reviewFetches = 0;
    await dp.evaluate(() => api('/api/commands/broadcast/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '5s' } } }));
    await dp.evaluate(() => loadSession());
    await dp.waitForTimeout(400);
    check(reviewFetches === 1, 'saving a field while the diff panel stays open fetches the diff again, exactly once', String(reviewFetches));

    await dp.click('#draft-diff-panel-close');
    await dp.waitForTimeout(250);
    check(!(await dp.locator('#draft-diff-panel.open').count()), 'the close button collapses the panel');
    await dp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await dctx.close();
  }

  // ---- M20b: Recent runs beside a trigger ----
  // Fetched when the section is opened and by Refresh only; every outcome renders with its reason; an empty history
  // says whether the trigger is loaded and what it waits for; the reasons follow the language.
  if (mine()) {
    const hctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const hp = await hctx.newPage();
    hp.on('pageerror', e => errors.push(String(e)));
    let historyFetches = 0;
    hp.on('request', req => { if (req.url().indexOf('/api/history') >= 0) historyFetches++; });
    await hp.goto(base + '/dev-login' + COMMANDS);
    await hp.waitForSelector('#workspace:not(.hidden)');
    await hp.click('.tab[data-kind="triggers"]');
    const openTrigger = async name => {
      await toList(hp);
      await hp.locator('#list').getByText(name, { exact: true }).first().click();
      await hp.waitForSelector('#detail h2:has-text("' + name + '")');
    };
    await openTrigger('on-join');
    check(await hp.locator('#detail #history-fold').count() === 1 && !(await hp.evaluate(() => document.getElementById('history-fold').open)),
      'a trigger has a Recent runs section, folded at first');
    check(historyFetches === 0, 'nothing is fetched while Recent runs is folded', String(historyFetches));
    await hp.click('#detail-tab-runs');
    await hp.waitForSelector('#history-body .history-row');
    await hp.waitForTimeout(250);
    check(historyFetches === 1, 'opening Recent runs fetches the history exactly once', String(historyFetches));
    const rows = await hp.evaluate(() => Array.from(document.querySelectorAll('#history-body .history-row')).map(r => ({
      outcome: (r.querySelector('.history-outcome') || {}).textContent, badge: (r.querySelector('.history-outcome') || {}).className,
      player: (r.querySelector('.history-player') || {}).textContent, event: (r.querySelector('.history-event') || {}).textContent,
      count: (r.querySelector('.history-count') || {}).textContent || '', detail: (r.querySelector('.history-detail') || {}).textContent || '',
      title: (r.querySelector('time') || {}).title || '', fits: r.querySelector('time').scrollWidth <= r.querySelector('time').clientWidth + 1 && r.querySelector('time').offsetHeight < 30
    })));
    check(rows.every(r => r.fits), 'the time of a run stays on one line, also with AM and PM');
    check(rows.length === 6 && rows.map(r => r.outcome).join() === 'ran,skipped,failed,skipped,stopped,ran',
      'every outcome is listed, newest first', JSON.stringify(rows.map(r => r.outcome)));
    check(rows[1].detail === 'condition not met: server: [survival]' && rows[1].count === '×3' && /\b3 times\b/.test(rows[1].title) && /is-warn/.test(rows[1].badge),
      'a skip shows its reason, the merge count and, on hover, how often and when', JSON.stringify(rows[1]));
    check(rows[2].detail === "action connect failed: the server 'lobby' is offline" && /is-fail/.test(rows[2].badge)
      && rows[4].detail.indexOf('chain.max-runs (100) reached') === 0 && rows[4].event === 'Chained',
      'a failed action and a stopped chain show what and why', JSON.stringify([rows[2], rows[4]]));
    check(rows[0].detail === '' && rows[0].player === 'Alex' && rows[0].event === 'Joins' && /is-ok/.test(rows[0].badge), 'a run has no reason line, and its event is in words', JSON.stringify(rows[0]));

    await hp.evaluate(axeSource);
    const axeHistory = await hp.evaluate(async () => await axe.run(document.getElementById('history-fold'), { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeHistory.violations.length === 0, 'axe: no WCAG A/AA violation in Recent runs',
      axeHistory.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ')).join(' ; '));

    await hp.click('#history-refresh');
    await hp.waitForTimeout(300);
    check(historyFetches === 2, 'Refresh fetches it again', String(historyFetches));
    await hp.waitForTimeout(1500);
    check(historyFetches === 2, 'and nothing refreshes it on a timer', String(historyFetches));

    // M44d: how far back, and only one outcome; what is older comes when it is asked for
    await hp.click('#span-30d');
    await hp.waitForSelector('#history-older');
    const long = await hp.evaluate(() => ({ rows: document.querySelectorAll('#history-body .history-row').length, days: document.querySelectorAll('#history-body .history-day').length, ran: document.querySelector('#history-only-ran b').textContent, foot: document.querySelector('#history-older').closest('.ln-stop').innerText.replace(/\s+/g, ' ') }));
    check(long.rows === 50 && long.days >= 10 && Number(long.ran) > 50 && /^26 older runs The newest 50 of 76\.$/.test(long.foot), 'for 30 days it counts them all, shows the newest 50 by day, and offers the older ones', JSON.stringify(long));
    await hp.click('#history-older');
    await hp.waitForFunction(() => document.querySelectorAll('#history-body .history-row').length === 76);
    await hp.click('#history-only-failed');
    await hp.waitForFunction(() => document.querySelectorAll('#history-body .history-row').length === 1);
    check(await hp.locator('#history-body .history-row .history-outcome').innerText() === 'failed' && await hp.locator('#history-only-ran b').innerText() === long.ran && await hp.evaluate(() => document.activeElement.id) === 'history-only-failed',
      'a press on an outcome leaves only those, and the numbers stay');
    await hp.click('#history-only-failed');
    await hp.click('#span-24h');
    await hp.waitForFunction(() => document.querySelectorAll('#history-body .history-row').length === 6);

    // the open section stays open on the next trigger, and an empty history says why
    await openTrigger('after-welcome');
    await hp.waitForSelector('#history-body .history-empty');
    check(/It starts on: Chained\. Its runs show up here\./.test(await hp.locator('#history-body').innerText()),
      'a loaded trigger with nothing recorded names the events it waits for', await hp.locator('#history-body').innerText());
    await openTrigger('on-leave');
    await hp.waitForSelector('#history-body .history-empty');
    check(/not loaded/.test(await hp.locator('#history-body').innerText()), 'a switched-off trigger says it is not loaded, so it cannot run');

    await openTrigger('on-join');
    await hp.selectOption('#locale-select', 'vi');
    await hp.waitForFunction(() => document.documentElement.lang === 'vi');
    await hp.click('#history-refresh');
    await hp.waitForFunction(() => /bỏ qua/.test((document.querySelector('#history-body') || {}).textContent || ''));
    const viDetail = await hp.locator('#history-body .history-row').nth(1).locator('.history-detail').innerText();
    check(viDetail === 'điều kiện không đạt: server: [survival]' && /Lần chạy gần đây/.test(await hp.locator('#detail-tab-runs').innerText()),
      'in Vietnamese the section, the outcome and the reason are translated; the condition stays as written', viDetail);
    await hp.selectOption('#locale-select', 'en');
    await hctx.close();
  }

  // ---- M30: a dry run beside a trigger, one player's runs, and clearing their counters ----
  // The twins of /velocityconduit editor dryrun, history player and state reset. The dry run sends only the assumed
  // facts and shows the verdict and trace; a player's name in Recent runs opens their runs across every trigger; an
  // editor can clear that player's counters after a confirmation, a read-only session is not offered it.
  if (mine()) {
    const mctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const mp = await mctx.newPage();
    mp.on('pageerror', e => errors.push(String(e)));
    const dryRunBodies = [];
    const resetBodies = [];
    mp.on('request', req => {
      if (/\/api\/triggers\/[^/]+\/dryrun$/.test(req.url())) dryRunBodies.push(req.postDataJSON());
      if (/\/api\/triggers\/[^/]+\/reset$/.test(req.url())) resetBodies.push(req.postDataJSON());
    });
    await mp.goto(base + '/dev-login' + COMMANDS);
    await mp.waitForSelector('#workspace:not(.hidden)');
    await mp.click('.tab[data-kind="triggers"]');
    await toList(mp);
    await mp.locator('#list').getByText('on-join', { exact: true }).first().click();
    await mp.waitForSelector('#detail h2:has-text("on-join")');

    const order = await mp.evaluate(() => Array.from(document.querySelectorAll('#detail details')).map(d => d.id).filter(id => id === 'dryrun-fold' || id === 'history-fold'));
    check(order.join() === 'dryrun-fold,history-fold', 'a trigger has a Dry run section just above Recent runs', JSON.stringify(order));
    check(!(await mp.evaluate(() => document.getElementById('dryrun-fold').open)) && await mp.locator('#dryrun-event').count() === 0,
      'the Dry run section is folded at first and builds nothing until opened');
    await mp.click('#detail-tab-try');
    await mp.waitForSelector('#dryrun-event');
    const events = await mp.evaluate(() => Array.from(document.querySelectorAll('#dryrun-event option')).map(o => o.value));
    check(events[0] === 'join' && events[events.length - 1] === '', 'the event list starts with the trigger\'s own event and ends with "no event"', JSON.stringify(events));
    const labels = await mp.evaluate(() => ['dryrun-event', 'dryrun-player', 'dryrun-server', 'dryrun-permission-mode', 'dryrun-permissions', 'dryrun-auth', 'dryrun-online', 'dryrun-firstjoin']
      .every(id => !!document.querySelector('label[for="' + id + '"], label[for="' + id + '-control"]')));
    check(labels, 'every dry-run field has a label (the event\'s is on its styled select)');
    check(await mp.inputValue('#dryrun-permission-mode') === 'none' && !(await mp.locator('#dryrun-permissions').isVisible())
      && !(await mp.evaluate(() => document.getElementById('dryrun-more').open)),
      'a trigger assumes an ordinary player (no permissions) at first; the rarely read facts are folded away');

    await mp.fill('#dryrun-player', 'Alex');
    await mp.fill('#dryrun-server', 'lobby');
    await mp.selectOption('#dryrun-permission-mode', 'some');
    await mp.fill('#dryrun-permissions', 'network.vip, network.staff');
    await mp.click('#dryrun-run');
    await mp.waitForSelector('#dryrun-result .dryrun-verdict');
    const sent = dryRunBodies[dryRunBodies.length - 1] || {};
    check(sent.event === 'join' && sent.player === 'Alex' && sent.server === 'lobby' && JSON.stringify(sent.permissions) === '["network.vip","network.staff"]' && !('auth' in sent),
      'only the facts filled in are sent, permissions as a list', JSON.stringify(sent));
    // M36: one card: the verdict, the checks with a mark each, then what it would do in rows like the editor's own
    const readCard = pg => pg.evaluate(() => {
      const card = document.querySelector('#dryrun-result .dryrun-card'), text = n => n ? n.textContent.trim() : '';
      const step = li => ({ words: text(li.querySelector('.dryrun-step-words')), line: text(li.querySelector('.dryrun-step-line')), tags: Array.from(li.querySelector('.dryrun-step').querySelectorAll('.dryrun-step-tag')).map(text),
        called: Array.from(li.querySelectorAll(':scope > .dryrun-called > .dryrun-steps > li')).map(step) });
      return { verdict: text(card.querySelector('.dryrun-verdict-word')), source: text(card.querySelector('.dryrun-source')), look: card.className,
        checks: Array.from(card.querySelectorAll('.dryrun-verdict > .dryrun-checks > .dryrun-check')).map(li => ({ mark: li.querySelector('.dryrun-mark').getAttribute('aria-label'), text: text(li.querySelector('.dryrun-text')) })),
        steps: Array.from(card.querySelectorAll(':scope > .dryrun-steps > li')).map(step), all: card.textContent };
    });
    const card = await readCard(mp);
    check(card.verdict === 'Would run' && card.source === 'The trigger as saved' && / is-pass$/.test(card.look), 'the verdict says it would run, and from the trigger as saved', JSON.stringify(card));
    check(card.checks.length >= 1 && card.checks[0].mark === 'pass' && card.checks[0].text === 'Starts on: A player joins.', 'each check is a sentence with its mark', JSON.stringify(card.checks));
    check(card.steps.length >= 2 && card.steps[0].words === 'Chat message' && !!card.steps[0].line && card.steps.some(s => s.called.length > 0),
      'what it would do is a list of the actions in words, and a trigger it starts shows its own actions inside its row', JSON.stringify(card.steps));
    check(!/\b(PASS|WOULD_EXECUTE|run_trigger|preview\.)/.test(card.all) && /nothing ran/i.test(card.all), 'no id of the trace is on screen, and it says nothing ran', card.all.slice(0, 300));

    await mp.selectOption('#dryrun-event', '');
    await mp.click('#dryrun-run');
    await mp.waitForFunction(() => /Cannot tell/.test((document.querySelector('#dryrun-result .dryrun-verdict') || {}).textContent || ''));
    const noEvent = await readCard(mp);
    check(!('event' in (dryRunBodies[dryRunBodies.length - 1] || {})) && noEvent.checks[0].mark === 'unknown' && /^No event is assumed/.test(noEvent.checks[0].text) && noEvent.steps.length === 0,
      'without an event it cannot tell, says so, and promises no action', JSON.stringify(noEvent));

    await mp.evaluate(axeSource);
    const axeDry = await mp.evaluate(async () => await axe.run(document.getElementById('dryrun-fold'), { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeDry.violations.length === 0, 'axe: no WCAG A/AA violation in Dry run',
      axeDry.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ')).join(' ; '));

    // Recent runs: a player's name opens their runs across every trigger
    await mp.click('#detail-tab-runs');
    await mp.waitForSelector('#history-body .history-row');
    const link = mp.locator('#history-body .history-player-link', { hasText: 'Alex' }).first();
    check(await link.count() === 1 && /Runs of Alex across every trigger/.test(await link.getAttribute('title')), 'a player\'s name is a button to their runs');
    await link.click();
    await mp.waitForSelector('#history-body .history-player-title');
    check(/Runs of Alex, every trigger/.test(await mp.locator('#history-body .history-player-title').innerText()), 'the player view names the player');
    const playerRows = await mp.evaluate(() => Array.from(document.querySelectorAll('#history-body .history-row')).map(r => ({
      trigger: (r.querySelector('.history-trigger') || {}).textContent || '', player: !!r.querySelector('.history-player') })));
    check(playerRows.length === 4 && playerRows.map(r => r.trigger).join() === 'on-join,on-first-join,on-join,on-join' && playerRows.every(r => !r.player),
      'each row names its trigger instead of the player', JSON.stringify(playerRows));

    // clearing the counters asks first; Keep them sends nothing
    await mp.click('#history-body .history-reset');
    await mp.waitForSelector('.confirm-dialog');
    check(/Clear this player's counters\?/.test(await mp.locator('#confirm-dialog-title').innerText())
      && /^on-join can run for Alex again as if it never had/.test(await mp.locator('#confirm-dialog-message').innerText()), 'clearing the counters asks first and says what it does', await mp.locator('#confirm-dialog-message').innerText());
    await mp.click('.confirm-dialog button:has-text("Keep them")');
    await mp.waitForTimeout(200);
    check(resetBodies.length === 0 && await mp.locator('.confirm-dialog').count() === 0, 'Keep them closes the question and sends nothing');
    await mp.click('#history-body .history-reset');
    await mp.click('.confirm-dialog button:has-text("Clear the counters")');
    await mp.waitForFunction(() => /counters for on-join are cleared/.test((document.getElementById('toasts') || {}).textContent || ''));
    check(resetBodies.length === 1 && resetBodies[0].player === 'Alex', 'Clear the counters posts the player to the trigger\'s reset', JSON.stringify(resetBodies));

    const axePlayer = await mp.evaluate(async () => await axe.run(document.getElementById('history-fold'), { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axePlayer.violations.length === 0, 'axe: no WCAG A/AA violation in a player\'s runs',
      axePlayer.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ')).join(' ; '));

    await mp.click('#history-body .history-back');
    await mp.waitForSelector('#history-body .history-player-link');
    check(await mp.locator('#history-body .history-player-title').count() === 0, 'Back returns to the trigger\'s runs');

    // M31: a first_join event is a first visit, so the box follows it instead of asking twice
    // what was typed into the dry run is assumed facts, not draft input: leaving asks nothing
    await toList(mp);
    await mp.locator('#list').getByText('on-first-join', { exact: true }).first().click();
    await mp.waitForTimeout(300);
    check(await mp.locator('.confirm-dialog').count() === 0, 'leaving after typing into the dry run asks nothing (it is not unsaved draft input)');
    await mp.waitForSelector('#detail h2:has-text("on-first-join")');
    // M36: the tab chosen last (Recent runs) stays chosen for the next trigger; the dry run is on Try it
    check(await mp.locator('#detail-tab-runs').getAttribute('aria-selected') === 'true', 'the chosen tab stays chosen when another trigger is opened');
    await mp.click('#detail-tab-try');
    await mp.waitForSelector('#dryrun-event');
    await mp.selectOption('#dryrun-event', 'first_join');
    check(await mp.evaluate(() => { const box = document.getElementById('dryrun-firstjoin'); return box.checked && box.disabled; }),
      'choosing first_join ticks "first visit" and holds it');
    await mp.click('#dryrun-run');
    await mp.waitForSelector('#dryrun-result .dryrun-verdict');
    const firstSent = dryRunBodies[dryRunBodies.length - 1] || {};
    check(firstSent.event === 'first_join' && firstSent.firstJoin === 'true' && JSON.stringify(firstSent.permissions) === '[]',
      'it is sent as a first visit, by a player without permissions', JSON.stringify(firstSent));
    await mctx.close();

    // a read-only session can dry-run and open a player's runs, but is not offered the reset
    const rctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const rp = await rctx.newPage();
    rp.on('pageerror', e => errors.push(String(e)));
    await rp.goto(base + '/dev-login?role=viewer' + COMMANDS);
    await rp.waitForSelector('#workspace:not(.hidden)');
    await rp.click('.tab[data-kind="triggers"]');
    await toList(rp);
    await rp.locator('#list').getByText('on-join', { exact: true }).first().click();
    await rp.waitForSelector('#detail h2:has-text("on-join")');
    // M36: the dry run and the run history are tabs
    await rp.click('#detail-tab-try');
    await rp.waitForSelector('#dryrun-run');
    await rp.click('#dryrun-run');
    await rp.waitForSelector('#dryrun-result .dryrun-verdict');
    check(/Would run/.test(await rp.locator('#dryrun-result .dryrun-verdict').innerText()), 'a read-only session can dry-run');
    await rp.click('#detail-tab-runs');
    await rp.waitForSelector('#history-body .history-player-link');
    await rp.locator('#history-body .history-player-link', { hasText: 'Alex' }).first().click();
    await rp.waitForSelector('#history-body .history-player-title');
    check(await rp.locator('#history-body .history-reset').count() === 0, 'a read-only session is not offered the reset');
    await rctx.close();
  }

  // ---- M31: a dry run beside a command, from the line a player types ----
  if (mine()) {
    const cctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const cp = await cctx.newPage();
    cp.on('pageerror', e => errors.push(String(e)));
    const sent = [];
    cp.on('request', req => { if (/\/api\/commands\/[^/]+\/dryrun$/.test(req.url())) sent.push(req.postDataJSON()); });
    await cp.goto(base + '/dev-login' + COMMANDS);
    await cp.waitForSelector('#workspace:not(.hidden)');
    await toList(cp);
    await cp.locator('#list').getByText('welcome', { exact: true }).first().click();
    await cp.waitForSelector('#detail h2:has-text("welcome")');
    check(await cp.locator('#detail #dryrun-fold').count() === 1 && await cp.locator('#detail #history-fold').count() === 0,
      'a command has a Dry run section (and no Recent runs, which are a trigger\'s)');
    await cp.click('#detail-tab-try');
    await cp.waitForSelector('#dryrun-line');
    check(await cp.inputValue('#dryrun-line') === '/welcome ' && await cp.locator('#dryrun-event').count() === 0,
      'the form asks for the typed line, starting with the command, and for no event');
    check(await cp.evaluate(() => ['dryrun-line', 'dryrun-player', 'dryrun-server', 'dryrun-permission-mode', 'dryrun-permissions']
      .every(id => !!document.querySelector('label[for="' + id + '"], label[for="' + id + '-control"]'))), 'every field of the command form has a label');
    check(/Who types it/.test(await cp.locator('label[for="dryrun-player"]').innerText()) && !(await cp.locator('#dryrun-permissions').isVisible()),
      'the player field is who types the line; a permission list is asked only when chosen');
    await cp.fill('#dryrun-player', 'Steve');
    await cp.fill('#dryrun-line', '/welcome   ');
    await cp.press('#dryrun-line', 'Enter');
    await cp.waitForSelector('#dryrun-result .dryrun-verdict');
    check(sent.length === 1 && sent[0].line === '/welcome' && sent[0].player === 'Steve' && JSON.stringify(sent[0].permissions) === '["*"]',
      'Enter in the line runs it; the line is trimmed and every permission is assumed by default', JSON.stringify(sent));
    check(/Would run/.test(await cp.locator('#dryrun-result .dryrun-verdict').innerText())
      && /The command as saved/.test(await cp.locator('#dryrun-result .dryrun-verdict').innerText()), 'the command would run, as saved (not "the trigger")');
    const said = await cp.evaluate(() => { const text = n => n ? n.textContent.trim() : ''; return {
      checks: Array.from(document.querySelectorAll('#dryrun-result .dryrun-verdict > .dryrun-checks > .dryrun-check')).map(li => li.querySelector('.dryrun-mark').getAttribute('aria-label') + ': ' + text(li.querySelector('.dryrun-text'))),
      under: Array.from(document.querySelectorAll('#dryrun-result .dryrun-called .dryrun-text')).map(text),
      steps: Array.from(document.querySelectorAll('#dryrun-result .dryrun-step')).map(row => ({ words: text(row.querySelector('.dryrun-step-words')), line: text(row.querySelector('.dryrun-step-line')), tag: text(row.querySelector('.dryrun-step-tag')) })) }; });
    check(said.checks.join(' | ') === 'pass: The line fits /welcome. | pass: It needs no permission.', 'the card says that the line fits and what permission it takes', JSON.stringify(said.checks));
    check(said.steps.some(s => s.words === 'Chat message' && !!s.line && !s.tag) && said.steps.some(s => /command/i.test(s.words) && s.tag === 'not simulated'),
      'then the actions that would run, and the command that is not simulated carries that tag', JSON.stringify(said.steps));
    check(said.under.join() === '\u201con-join\u201d is not set to start from another trigger.', 'a trigger that cannot be started that way says so under its row', JSON.stringify(said.under));

    await cp.selectOption('#dryrun-permission-mode', 'some');
    check(await cp.locator('#dryrun-permissions').isVisible(), '"Only these" asks for the permissions');
    await cp.selectOption('#dryrun-permission-mode', 'none');
    await cp.fill('#dryrun-line', '/spawn');
    await cp.click('#dryrun-run');
    await cp.waitForFunction(() => /Would not run/.test((document.querySelector('#dryrun-result .dryrun-verdict') || {}).textContent || ''));
    check(JSON.stringify(sent[sent.length - 1].permissions) === '[]', '"no permissions" sends an empty list', JSON.stringify(sent[sent.length - 1]));
    check(/\/spawn is another command, not \/welcome\./.test(await cp.locator('#dryrun-result').innerText()) && await cp.locator('#dryrun-result .dryrun-mark.is-fail').count() >= 1, 'another command\'s line would not run, and the check says why', await cp.locator('#dryrun-result').innerText());

    await cp.evaluate(axeSource);
    const axeCommand = await cp.evaluate(async () => await axe.run(document.getElementById('dryrun-fold'), { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeCommand.violations.length === 0, 'axe: no WCAG A/AA violation in a command\'s Dry run',
      axeCommand.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ')).join(' ; '));
    await cctx.close();
  }

  // ---- M32: another plugin's vocabulary (QuestsPlus, switched off by the admin), in both themes ----
  // Its event under its own name in the event list, its condition beside the built-ins, both with a "Needs QuestsPlus"
  // badge; its row in Configs (kind addon, the integrations.<id> switch); its entries in the Wiki reference.
  for (const scheme of (mine() ? ['dark', 'light'] : [])) {
    const actx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce', colorScheme: scheme });
    const ap = await actx.newPage();
    ap.on('pageerror', e => errors.push(String(e)));
    const axeIn = async (selector) => {
      await ap.evaluate(axeSource);
      return ap.evaluate(async sel => await axe.run(document.querySelector(sel), { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }), selector);
    };
    const axeText = result => result.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ')).join(' ; ');
    await ap.goto(base + '/dev-login' + COMMANDS);
    await ap.waitForSelector('#workspace:not(.hidden)');
    await ap.click('.tab[data-kind="triggers"]');
    await toList(ap);
    await ap.locator('#list').getByText('on-interval', { exact: true }).first().click();
    await ap.waitForSelector('#detail h2:has-text("on-interval")');
    await ap.waitForSelector('#trigger-event-quests_plus_quest_done', { state: 'attached' });
    await ap.locator('#trigger-event-chips .event-chip-pick').first().click(); // this one runs for the whole proxy: nothing can be added beside it
    const heads = await ap.locator('#trigger-events .pick-group').allInnerTexts();
    await ap.locator('#trigger-events .pick-group').last().click();
    const event = await ap.evaluate(() => { const item = document.querySelector('#trigger-events .pick-item[data-id="quests_plus_quest_done"]');
      return item ? { name: item.querySelector('.pick-name').textContent, needs: (item.querySelector('.pick-needs') || {}).textContent || '', beside: Array.from(document.querySelectorAll('#trigger-events .pick-item')).map(i => i.dataset.id) } : { beside: [] }; });
    check(heads[heads.length - 1] === 'From other plugins' && event.name === 'A quest is finished' && event.beside.indexOf('veloauth_auth_success') >= 0,
      scheme + ': another plugin\'s event stands with those of the other plugins, beside VeloAuth\'s', JSON.stringify({ heads, event }));
    check(event.needs === 'Needs QuestsPlus: Off in config.yaml', scheme + ': and says that it is switched off', event.needs);
    const conditionOption = await ap.evaluate(() => Array.from(document.querySelectorAll('#detail select.trigger-condition-type option')).map(o => o.textContent)
      .find(text => /has the quest/.test(text)) || '');
    check(conditionOption === 'has the quest (Needs QuestsPlus: Off in config.yaml)', scheme + ': its condition is offered beside the built-ins, with the badge', conditionOption);
    const axeEvents = await axeIn('#trigger-events');
    check(axeEvents.violations.length === 0, scheme + ': axe: no WCAG A/AA violation in the event list with another plugin\'s event', axeText(axeEvents));

    await ap.click('#configs-tab');
    await ap.waitForSelector('.config-integrations');
    const row = await ap.evaluate(() => {
      const code = Array.from(document.querySelectorAll('.config-integrations dt code')).find(c => c.textContent === 'integrations.quests_plus');
      if (!code) return null;
      const dt = code.closest('dt');
      const dd = dt.nextElementSibling;
      return { name: dt.querySelector('span').textContent, state: (dd.querySelector('.integration-state > span') || {}).textContent || '', version: dd.textContent.indexOf('1.2.0') >= 0,
        provides: /quests_plus_quest_done/.test(dd.textContent) };
    });
    check(!!row && row.name === 'QuestsPlus' && row.state === 'Off in config.yaml' && row.version && row.provides,
      scheme + ': Configs lists the plugin with its switch, state, version and what it adds', JSON.stringify(row));
    const axeConfigs = await axeIn('#config-part-integrations');
    check(axeConfigs.violations.length === 0, scheme + ': axe: no WCAG A/AA violation in the integrations with a plugin', axeText(axeConfigs));

    await ap.click('#help-tab');
    await ap.waitForSelector('.wiki-nav .wiki-search');
    for (const [page, id, words] of [['trigger-events', 'quests_plus_quest_done', 'A quest is finished'], ['conditions', 'quests_plus_has_quest', 'has the quest'],
      ['placeholders', 'quests_plus_level', 'the player\'s quest level']]) {
      await ap.evaluate(p => openWikiPage(p, null), page);
      await ap.waitForFunction(w => (document.querySelector('.wiki-article') || {}).textContent.indexOf(w) >= 0, words, { timeout: 10000 }).catch(() => {});
      const text = await ap.evaluate(() => (document.querySelector('.wiki-article') || {}).textContent || '');
      check(text.indexOf(id) >= 0 && text.indexOf(words) >= 0 && text.indexOf('Needs QuestsPlus: Off in config.yaml') >= 0,
        scheme + ': the Wiki reference (' + page + ') shows the plugin\'s entry with the badge', page);
    }
    const axeWiki = await axeIn('.wiki-article');
    check(axeWiki.violations.length === 0, scheme + ': axe: no WCAG A/AA violation in a reference page with a plugin\'s entry', axeText(axeWiki));
    await actx.close();
  }

  // ---- M24: the Backups timeline's dots sit on its line (current, plain, selected and pinned), in both themes ----
  for (const scheme of (mine() ? ['dark', 'light'] : [])) {
    const bctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 2, reducedMotion: 'reduce', colorScheme: scheme });
    const bp = await bctx.newPage();
    bp.on('pageerror', e => errors.push(String(e)));
    await bp.goto(base + '/dev-login' + COMMANDS);
    await bp.waitForSelector('#workspace:not(.hidden)');
    await bp.click('#backups-tab');
    await bp.locator('.backup-file').first().click();
    await bp.waitForSelector('.backup-version');
    await bp.locator('.backup-item.is-pinned .backup-version').click();
    await bp.waitForSelector('#backup-restore-btn');
    await bp.waitForTimeout(500);
    const geometry = await bp.evaluate(() => {
      const host = document.getElementById('backups-body'), sheet = host.lanes, scale = wirePx.scale;
      const knots = [...host.querySelectorAll('.ln-knot')].map(k => { const b = k.getBoundingClientRect(); return [(b.left + b.right) / 2 * scale - sheet.x, (b.top + b.bottom) / 2 * scale - sheet.y]; });
      const open = host.querySelector('.backup-item.is-open').getBoundingClientRect(), mine = sheet.stops.filter(s => s.class === 'is-end').pop(), lit = Math.max(...sheet.lits.map(way => way[way.length - 1][1]));
      return { rings: sheet.stops.length, far: Math.max(...knots.map((k, i) => Math.max(Math.abs(k[0] - sheet.stops[i].x), Math.abs(k[1] - sheet.stops[i].y)))), line: new Set(sheet.stops.map(s => s.x)).size,
        knots: knots.length, lit: lit === mine.y && mine.y > open.top * scale - sheet.y && mine.y < open.bottom * scale - sheet.y, opened: document.querySelectorAll('.backup-opened').length };
    });
    check(geometry.rings === geometry.knots && geometry.rings >= 7 && geometry.far <= 1 && geometry.line === 1 && geometry.lit && geometry.opened === 1,
      'Backups (' + scheme + '): every version has its ring on the one line, which is lit as far as the version that is open', JSON.stringify(geometry));
    await bp.locator('.backup-version').last().click(); await bp.waitForTimeout(600);
    const moved = await bp.evaluate(() => [document.querySelectorAll('.backup-opened').length, document.querySelectorAll('.backup-version')[2].getAttribute('aria-expanded'), document.querySelectorAll('.backup-version[aria-expanded="true"]').length]);
    await bp.locator('#backup-restore-btn').focus(); await bp.keyboard.press('Escape'); await bp.waitForTimeout(500);
    const shut = await bp.evaluate(() => [document.querySelectorAll('.backup-opened').length, document.activeElement === document.querySelectorAll('.backup-version')[2], document.getElementById('backups-body').lanes.lits.length]);
    check(moved.join() === '1,true,1' && shut.join() === '0,true,1', 'Backups (' + scheme + '): one version is open at a time, and Escape closes it with the focus on its row', JSON.stringify([moved, shut]));
    await bctx.close();
  }

  // ---- Back and forward between screens (navigation.js) ----
  // Each screen the user opens is a browser history entry: Back / Forward (the browser's, a phone's back gesture, the
  // top bar's Back button) move between Weditor's screens instead of leaving it, put the scroll back, ask before losing
  // typed text, and survive a reload. Before, the page only replaced the URL, so Back left Weditor.
  for (const width of (mine() ? [1440, 390] : [])) {
    const nctx = await browser.newContext({ viewport: { width, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce', isMobile: width < 500, hasTouch: width < 500 });
    const np = await nctx.newPage();
    np.on('pageerror', e => errors.push(String(e)));
    await np.goto(base + '/dev-login' + COMMANDS);
    await np.waitForSelector('#workspace:not(.hidden)');
    await np.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await np.evaluate(() => loadSession());
    await np.waitForTimeout(400);
    const at = () => np.evaluate(() => {
      const back = document.getElementById('nav-back');
      // M36d: on a phone an open definition has its own bar back to the list instead of the top bar's button
      const bar = document.getElementById('detail-back');
      const barShown = bar.getClientRects().length > 0;
      return { route: JSON.stringify(navRoute()), depth: (history.state && history.state.vcNav || {}).depth,
        // folded, the button is hidden from Tab and screen readers too, not only drawn 0px wide
        back: barShown ? (getComputedStyle(back).display === 'none' ? bar.getAttribute('aria-label') : 'two ways back') : back.classList.contains('nav-back-off')
          ? (getComputedStyle(back).visibility === 'hidden' && back.getBoundingClientRect().width < 1 ? null : 'folded but still reachable')
          : (getComputedStyle(back).visibility === 'visible' && back.getBoundingClientRect().width >= 28 ? back.getAttribute('aria-label') : 'shown but not visible'),
        y: Math.round(scrollY),
        dialog: !!document.getElementById('confirm-overlay-host'), title: ((document.querySelector('#detail h2') || {}).textContent || '').trim() };
    });
    const settle = () => np.waitForTimeout(450);
    const openDef = async (tab, name) => {
      await np.click(tab);
      if (width <= 820 && await np.locator('#detail-back').isVisible()) {
        // on a phone the list is behind the open definition: the next one is opened the way a link to it does
        await np.evaluate(n => { navOpenedForUser(); navigateToDefinition('commands', n); }, name);
        await np.waitForSelector('#detail h2:has-text("' + name + '")');
        await settle();
        return;
      }
      await toList(np);
      await np.locator('#list').getByText(name, { exact: true }).first().click();
      await np.waitForSelector('#detail h2:has-text("' + name + '")');
      await settle();
    };
    await np.click('.tab[data-kind="commands"]'); await settle();
    const start = await at();
    // Open nine screens, one after another.
    const visited = [start];
    await openDef('.tab[data-kind="commands"]', 'welcome'); visited.push(await at());
    // M36: the page is shorter than it was, so it is scrolled as far as it goes up to 300px, and that place is expected back
    let leftAt = 0;
    if (width > 820) { leftAt = await np.evaluate(() => { window.scrollTo(0, 300); return Math.round(window.scrollY); }); await np.waitForTimeout(500); }
    await openDef('.tab[data-kind="commands"]', 'broadcast'); visited.push(await at());
    await np.click('.tab[data-kind="triggers"]'); await settle(); visited.push(await at());
    await toList(np);
    await np.locator('#list').getByText('on-join', { exact: true }).first().click(); await np.waitForSelector('#detail h2:has-text("on-join")'); await settle(); visited.push(await at());
    await np.click('#help-tab'); await np.waitForSelector('.wiki-nav-item', { state: 'attached' }); await settle(); visited.push(await at());
    // On a phone the page list is folded behind its toggle.
    if (!(await np.locator('.wiki-nav-item[data-wiki-page="configs"]').isVisible())) await np.click('.wiki-pages-toggle');
    await np.locator('.wiki-nav-item[data-wiki-page="configs"]').click(); await settle(); visited.push(await at());
    await np.click('#configs-tab'); await np.waitForSelector('.config-field'); await settle(); visited.push(await at());
    await np.click('#backups-tab'); await np.waitForSelector('.backup-file'); await settle(); visited.push(await at());
    await np.locator('.backup-file').first().click(); await np.waitForSelector('.backup-version'); await settle(); visited.push(await at());
    const routes = visited.map(v => v.route);
    check(start.back === null && start.depth === 0 && new Set(routes).size === routes.length && visited.every((v, i) => v.depth === i)
      && visited.slice(1).every(v => v.back !== null),
      'at ' + width + 'px each screen opened is a new history entry, and the Back button shows once there is a screen to go back to',
      JSON.stringify(visited.map(v => [v.route, v.depth, v.back])));
    check(visited[2].back === (width <= 820 ? 'Back to Commands' : 'Back to Commands / welcome') && visited[6].back === 'Back to Wiki / First steps' && visited[9].back === 'Back to Backups',
      'at ' + width + 'px the Back button says where it goes', JSON.stringify([visited[2].back, visited[6].back, visited[9].back]));
    // Back through all of them, then Forward again.
    const backs = [];
    for (let i = visited.length - 2; i >= 0; i--) { await np.goBack(); await settle(); backs.push(await at()); }
    const expectedBack = visited.slice(0, -1).reverse();
    check(backs.every((b, i) => b.route === expectedBack[i].route && b.depth === expectedBack[i].depth && b.back === expectedBack[i].back),
      'at ' + width + 'px the browser\'s Back returns through every screen in order, to the first one (no Back button there)',
      JSON.stringify(backs.map((b, i) => [b.route, b.depth, '!=', expectedBack[i].route])));
    await np.goForward(); await settle(); await np.goForward(); await settle();
    const forward = await at();
    check(forward.route === visited[2].route && forward.title === 'broadcast', 'at ' + width + 'px Forward opens the screens again', JSON.stringify(forward));
    await np.evaluate(() => window.scrollTo(0, 0));
    // on a phone the open definition shows the bar back to the list, not the top bar's button: Back is the browser's
    if (width <= 820) await np.goBack(); else await np.click('#nav-back');
    await settle();
    const viaButton = await at();
    check(viaButton.route === visited[1].route && viaButton.title === 'welcome' && (width < 820 || (leftAt > 0 && Math.abs(viaButton.y - leftAt) <= 2)),
      'at ' + width + 'px the top bar\'s Back button goes back one screen' + (width > 820 ? ', where the page was scrolled' : ''), JSON.stringify(viaButton));

    // Typed text that is not in the draft yet: Back asks first; Keep editing stays (history included), Discard goes.
    await np.goForward(); await np.waitForSelector('#detail h2:has-text("broadcast")'); await settle();
    // (a command's own fields save themselves when they are left; the text of a new action waits for its Add button)
    await openAdd(np);
    const field = np.locator('#action-add #action-field-message');
    await field.fill('typed but not saved'); await field.blur();
    await np.goBack(); await settle();
    const asked = await at();
    await np.click('#confirm-overlay-host button.link'); await settle();
    const kept = await at();
    const keptText = await field.inputValue();
    await np.goBack(); await settle();
    await np.click('#confirm-overlay-host button.primary'); await settle();
    const discarded = await at();
    check(asked.dialog && asked.route === visited[2].route && asked.depth === 2 && !kept.dialog && kept.route === visited[2].route
      && kept.depth === 2 && keptText === 'typed but not saved' && discarded.route === visited[1].route && discarded.depth === 1,
      'at ' + width + 'px Back with typed text asks first: Keep editing keeps the screen, its text and its place in history; Discard goes back',
      JSON.stringify({ asked, kept, keptText, discarded }));

    // A reload keeps the history: Back still works, and the scroll comes back.
    if (width > 820) { await np.evaluate(() => window.scrollTo(0, 700)); await np.waitForTimeout(500); }
    const beforeReload = await at();
    await np.reload(); await np.waitForSelector('#detail h2:has-text("welcome")'); await np.waitForTimeout(1500);
    const reloaded = await at();
    await np.goBack(); await settle();
    const afterReload = await at();
    check(reloaded.route === visited[1].route && reloaded.depth === 1 && reloaded.back === 'Back to Commands' && Math.abs(reloaded.y - beforeReload.y) <= 2
      && afterReload.route === start.route && afterReload.depth === 0,
      'at ' + width + 'px after a reload the screen, its scroll and the history are kept, and Back still goes back', JSON.stringify({ beforeReload, reloaded, afterReload }));
    await np.goForward(); await settle();
    // The room a long page ends with (for the back-to-top button) does not count as length: a page just under the limit
    // that was longer for a moment is as long again as it was, so a reload finds the same page.
    if (width > 820) {
      const length = () => np.evaluate(() => ({ long: document.body.classList.contains('long-page'), height: document.documentElement.scrollHeight }));
      const content = await np.evaluate(() => { const last = document.querySelector('#detail'); return document.documentElement.scrollHeight - (parseFloat(getComputedStyle(last, '::after').height) || 0); });
      await np.setViewportSize({ width, height: Math.round((content + 20) / 1.75) }); await np.waitForTimeout(300);
      const filler = on => np.evaluate(on => { if (on) { const d = document.createElement('div'); d.id = 'filler'; d.style.height = '300px'; document.getElementById('detail').appendChild(d); } else document.getElementById('filler').remove(); }, on);
      await filler(true); await np.waitForTimeout(300); const longer = await length();
      await filler(false); await np.waitForTimeout(300); const again = await length();
      check(longer.long && !again.long && Math.abs(again.height - content) <= 1, 'M40d: a page that was longer for a moment is as long again as it was before', JSON.stringify({ content, longer, again }));
      await np.setViewportSize({ width, height: 900 }); await settle();
    }
    // In Vietnamese the button reads in Vietnamese.
    await np.evaluate(() => setLocale('vi')); await np.waitForFunction(() => document.documentElement.lang === 'vi');
    await settle();
    const vi = await at();
    check(/^Quay lại /.test(vi.back || ''), 'at ' + width + 'px the Back button\'s label follows the language', String(vi.back));
    await np.evaluate(() => setLocale('en')); await np.waitForFunction(() => document.documentElement.lang === 'en');
    await nctx.close();
  }

  // ---- A narrow detail pane: the form's own width decides where the labels go ----
  // With the Explorer dragged wider (or a smaller window) the detail pane narrows. A fixed 150px label column then left
  // a field 262px wide in a 456px card; below 560px the labels go above the fields, as on a phone.
  if (mine()) {
    const fctx = await browser.newContext({ viewport: { width: 1280, height: 860 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const fp = await fctx.newPage();
    fp.on('pageerror', e => errors.push(String(e)));
    await fp.goto(base + '/dev-login' + COMMANDS);
    await fp.waitForSelector('#workspace:not(.hidden)');
    const formAt = async explorerWidth => {
      if (explorerWidth) await fp.evaluate(w => setExplorerWidth(w, false), explorerWidth);
      await fp.click('.tab[data-kind="commands"]');
      await toList(fp);
      await fp.locator('#list').getByText('showcase', { exact: true }).first().click();
      await fp.waitForSelector('#detail h2:has-text("showcase")');
      await fp.waitForTimeout(500);
      return fp.evaluate(() => {
        const grid = Array.from(document.querySelectorAll('#detail .field-inputs')).filter(g => g.offsetParent)[0];
        const body = grid && grid.closest('.stage-body');
        const input = grid && grid.querySelector('input');
        return { columns: grid ? getComputedStyle(grid).gridTemplateColumns.split(' ').length : 0,
          body: body ? Math.round(body.getBoundingClientRect().width) : 0, input: input ? Math.round(input.getBoundingClientRect().width) : 0 };
      });
    };
    const wide = await formAt(null);
    const narrow = await formAt(540);
    check(wide.columns === 2 && narrow.columns === 1 && narrow.body < 560 && narrow.input >= narrow.body - 40,
      'in a narrow detail pane the labels go above the fields, which keep the width; with room they stay beside them', JSON.stringify({ wide, narrow }));
    // The same for a trigger: an action row's summary was left 91px beside its five tools, and "Event details" put its
    // note beside the From field, cutting the field short. M36: the tools sit at the right of the row's first line, beside
    // the action's kind, and the summary has the full width of the line under them.
    await fp.click('.tab[data-kind="triggers"]');
    await toList(fp);
    await fp.locator('#list').getByText('lobby-greeting', { exact: true }).first().click();
    await fp.waitForSelector('#detail h2:has-text("lobby-greeting")');
    await fp.waitForTimeout(500);
    const trigger = await fp.evaluate(() => {
      const row = document.querySelector('#action-editor li.block');
      const preview = row && row.querySelector('.card-head .preview');
      const tools = row && row.querySelector('.block-controls');
      const from = document.getElementById('trigger-field-from');
      const group = from && from.closest('.trigger-settings-group');
      const box = e => e ? e.getBoundingClientRect() : { width: 0, top: 0, bottom: 0 };
      return { row: Math.round(box(row).width), preview: Math.round(box(preview).width), toolsAbove: box(tools).bottom <= box(preview).top + 1,
        from: Math.round(box(from).width), group: Math.round(box(group).width) };
    });
    check(trigger.preview >= trigger.row * .55 && trigger.toolsAbove && trigger.from >= trigger.group - 40,
      'a trigger in a narrow detail pane: an action\'s summary keeps the row\'s width on its own line under the tools (M36), and its settings take one column', JSON.stringify(trigger));
    await fctx.close();
  }

  // ---- Pickers and the Add dialog ----
  if (mine()) {
    const pctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const pp = await pctx.newPage();
    pp.on('pageerror', e => errors.push(String(e)));
    const posts = [];
    pp.on('request', r => { if (r.method() === 'POST' && r.url().includes('/api/')) posts.push({ url: r.url(), body: r.postData() || '' }); });
    await pp.goto(base + '/dev-login' + COMMANDS);
    await pp.waitForSelector('#workspace:not(.hidden)');
    await pp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));

    await pp.click('.tab[data-kind="triggers"]');
    await toList(pp);
    await pp.locator('#list').getByText('on-join', { exact: true }).first().click();
    await pp.waitForSelector('#detail h2:has-text("on-join")');

    // Add trigger is a floating dialog over the open trigger; a refused name keeps it open, a new one opens the trigger.
    await toList(pp);
    await pp.locator('#list button[aria-label^="Add trigger to"]').first().click({ force: true });
    await pp.waitForSelector('#confirm-overlay-host .add-dialog');
    const behind = await pp.locator('#detail h2').innerText();
    await pp.fill('#add-name', 'on-join');
    await pp.click('#confirm-overlay-host .add-dialog .apply-actions .primary');
    await pp.waitForTimeout(700);
    const refused = { open: await pp.locator('#confirm-overlay-host .add-dialog').count() === 1, marked: await pp.getAttribute('#add-name', 'aria-invalid') };
    // its event is chosen with the same search as on the page of a trigger
    await pp.click('#add-event-control');
    const inDialog = await pp.evaluate(() => { const pick = document.querySelector('.add-dialog .pick'); return { focus: document.activeElement === pick.querySelector('input'), on: (pick.querySelector('.pick-item.is-on') || {}).dataset?.id, underline: getComputedStyle(pick.querySelector('.pick-head'), '::after').height }; });
    await pickIn(pp, '.add-dialog', 'server_switch');
    check(inDialog.focus && inDialog.on === 'join' && inDialog.underline === '2px' && await pp.inputValue('#add-event') === 'server_switch' && await pp.locator('.add-dialog .pick').count() === 0,
      'the event of a new trigger is chosen with the search', JSON.stringify(inDialog));
    await pp.fill('#add-name', 'made-in-dialog');
    await pp.press('#add-name', 'Enter');
    await pp.waitForSelector('#detail h2:has-text("made-in-dialog")', { timeout: 6000 }).catch(() => {});
    const created = { open: await pp.locator('#confirm-overlay-host').count() === 1, detail: await pp.locator('#detail h2').innerText() };
    check(behind === 'on-join' && refused.open && refused.marked === 'true' && !created.open && created.detail === 'made-in-dialog',
      'Add trigger is a floating dialog: the open trigger stays behind it, a refused name keeps it open, a new one opens', JSON.stringify({ behind, refused, created }));
    await pp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));

    // A command's type is picked like a trigger's events: a chip with the type's name opens a list of every type.
    await pp.click('.tab[data-kind="commands"]');
    await toList(pp);
    await pp.locator('#list').getByText('messageother', { exact: true }).first().click();
    await pp.waitForSelector('#detail h2:has-text("messageother")');
    await pp.waitForFunction(() => /Message another player/.test((document.getElementById('form-type-toggle') || {}).textContent || ''), null, { timeout: 5000 }).catch(() => {});
    await pp.click('#form-type-toggle');
    await pp.waitForTimeout(100);
    const list = await pp.evaluate(() => { const pick = document.getElementById('form-type-picker'); return {
      cards: pick.querySelectorAll('.pick-item').length, described: pick.querySelectorAll('.pick-say').length, tabs: pick.querySelectorAll('.pick-group').length,
      icons: new Set(Array.from(pick.querySelectorAll('.pick-icon')).map(i => i.innerHTML)).size, current: (pick.querySelector('.pick-item.is-on') || { dataset: {} }).dataset.id,
      focus: document.activeElement === pick.querySelector('input'), line: pick.classList.contains('on-line') }; });
    await pp.keyboard.press('Escape');
    const closed = await pp.evaluate(() => !document.getElementById('form-type-picker') && document.activeElement.id === 'form-type-toggle');
    await pp.click('#form-type-toggle');
    const before = posts.length;
    await pickIn(pp, '#form-type-picker', 'message_self');
    await pp.waitForTimeout(800);
    const saved = posts.slice(before).find(p => /\/form$/.test(p.url));
    check(list.cards >= 12 && list.described === list.cards && list.icons >= 11 && list.tabs === 0 && list.current === 'message_other_player' && list.focus && list.line && closed
      && saved && JSON.parse(saved.body).type === 'message_self' && /Reply to the player/.test(await pp.locator('#form-type-toggle').innerText()),
      'a command\'s type is picked from a list like a trigger\'s events: names, sentences, the current one marked; a pick saves it', JSON.stringify({ list, closed, saved: saved && saved.body }));
    await pp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}));
    await pctx.close();
  }

  // ---- The About tab ----
  // Name, version (with its pre-release mark), the proxy and Java, a one-line copy for a bug report; a history entry
  // of its own and restored after a reload.
  if (mine()) {
    const actx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    await actx.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: base });
    const ap = await actx.newPage();
    ap.on('pageerror', e => errors.push(String(e)));
    await ap.goto(base + '/dev-login' + COMMANDS);
    await ap.waitForSelector('#workspace:not(.hidden)');
    const version = (/String VERSION = "([^"]+)"/.exec(fs.readFileSync(path.join(root, 'src/main/java/com/bachcter/velocityconduit/VelocityConduit.java'), 'utf8')) || [])[1];
    await ap.click('#about-tab');
    await ap.waitForSelector('.about-page');
    const shown = await ap.evaluate(() => ({
      version: document.querySelector('.about-version code').textContent, badge: document.querySelector('.about-version .badge').textContent,
      crumb: document.getElementById('topbar-section').textContent, current: document.getElementById('about-tab').getAttribute('aria-current'),
      facts: Array.from(document.querySelectorAll('.about-fact .ln-name')).map(d => d.textContent), columnsHidden: !document.querySelector('.columns') || getComputedStyle(document.querySelector('.columns')).display === 'none' }));
    check(shown.version === version && shown.badge === (version.indexOf('-') >= 0 ? 'Pre-release' : 'Release') && shown.crumb === '/ About'
      && shown.current === 'page' && shown.facts.join(',') === 'Plugin,Proxy,Java',
      'the About tab shows the plugin version (marked pre-release), the proxy and Java', JSON.stringify(shown));
    await ap.click('.about-copy');
    await ap.waitForTimeout(300);
    const copied = await ap.evaluate(() => navigator.clipboard.readText().catch(() => ''));
    check(copied.indexOf('VelocityConduit ' + version) === 0 && /Velocity /.test(copied) && /Java /.test(copied) && /Copied/.test(await ap.locator('.about-copy').innerText()),
      'Copy for a bug report copies the three versions in one line', copied);
    // Report a bug: a new issue on the project page from the bug template, the environment filled in; or the same, copied
    const bug = await ap.evaluate(() => {
      const open = document.querySelector('.about-bug-open');
      if (!open) return null;
      const href = open.getAttribute('href');
      const at = href.indexOf('&body=');
      return { href, target: open.getAttribute('target'), rel: open.getAttribute('rel'), body: at < 0 ? '' : decodeURIComponent(href.slice(at + 6)) };
    });
    check(bug && bug.href.indexOf('https://github.com/AnyaChann/VelocityConduit/issues/new?labels=bug&body=') === 0 && bug.target === '_blank' && /noopener/.test(bug.rel)
      && /## Describe the bug/.test(bug.body) && /## Steps to reproduce/.test(bug.body) && bug.body.indexOf('- VelocityConduit version: ' + version) >= 0
      && /- Velocity version: Velocity \S/.test(bug.body) && /- Java version: \d/.test(bug.body) && /- Weditor: this proxy's listener, interface language en/.test(bug.body) && /## Logs/.test(bug.body),
      'Report a bug opens a new issue from the bug template, with the versions and the connection filled in', JSON.stringify(bug));
    await ap.click('.about-bug-copy');
    await ap.waitForTimeout(300);
    // the clipboard on Windows turns \n into \r\n
    const report = (await ap.evaluate(() => navigator.clipboard.readText().catch(() => ''))).replace(/\r\n/g, '\n');
    check(bug && report === bug.body && /Copied/.test(await ap.locator('.about-bug-copy').innerText()), 'Copy the report copies the same report, for another channel', report.slice(0, 200));
    await ap.reload();
    await ap.waitForSelector('.about-page', { timeout: 6000 }).catch(() => {});
    const restored = await ap.locator('.about-page').count() === 1;
    await ap.goBack(); await ap.waitForTimeout(400);
    const back = await ap.evaluate(() => !state.aboutOpen && document.getElementById('about-host').classList.contains('hidden'));
    check(restored && back, 'About survives a reload, and Back leaves it', JSON.stringify({ restored, back }));
    await actx.close();
  }

  // ---- The logo (docs/images/logo.svg): every embedded copy is the same drawing, and so is the mark in the top bar ----
  if (mine()) {
    const canonical = fs.readFileSync(path.join(root, 'docs/images/logo.svg'), 'utf8').replace(/<!--[\s\S]*?-->/g, '').replace(/\r?\n/g, '').replace(/"/g, "'").trim();
    const decode = uri => decodeURIComponent(String(uri || '').replace(/^data:image\/svg\+xml,/, ''));
    const read = file => fs.readFileSync(path.join(root, file), 'utf8');
    const iconOf = html => decode((/<link rel="icon" type="image\/svg\+xml" href="([^"]+)">/.exec(html) || [])[1]);
    const copies = {
      weditor: iconOf(read('src/main/resources/web/index.html')),
      wiki: iconOf(read('wiki-site/src/index.html')),
      relayIcon: iconOf(read('relay/src/loader.html')),
      relayLogo: decode((/<img id="vc-relay-logo" src="([^"]+)"/.exec(read('relay/src/loader.html')) || [])[1])
    };
    const differ = Object.keys(copies).filter(k => copies[k] !== canonical);
    check(differ.length === 0, 'the favicon (Weditor, public Wiki, relay) and the relay page logo are docs/images/logo.svg', JSON.stringify(differ));
    const lp = await browser.newPage({ viewport: { width: 1280, height: 800 } });
    await lp.goto(base + '/dev-login' + COMMANDS);
    await lp.waitForSelector('#workspace:not(.hidden)');
    const shown = await lp.evaluate(() => {
      const icon = document.querySelector('link[rel="icon"]'), brand = document.querySelector('.topbar').wire.brand, box = document.querySelector('.topbar .brand-mark').getBoundingClientRect(), mark = brandMark(116, 256, 512);
      return { icon: !!icon && /^data:image\/svg\+xml/.test(icon.getAttribute('href')), high: Math.round(box.height), shapes: brand.markInk.childElementCount, letters: brand.word.letters.length, ground: getComputedStyle(document.querySelector('.topbar .brand-mark')).backgroundImage,
        mark: { ways: mark.ways, fine: mark.fine, nodes: mark.nodes, thick: mark.thick, fineThick: mark.fineThick, rim: mark.rim } };
    });
    // the same drawing as the file, without its ground: both laid over each other at the size of the file
    await lp.goto('about:blank');
    const over = await lp.evaluate(async ([svg, mark]) => {
      const sheet = () => { const one = document.createElement('canvas'); one.width = one.height = 1024; return one.getContext('2d'); }, file = sheet(), drawn = sheet(), image = new Image();
      image.src = 'data:image/svg+xml,' + encodeURIComponent(svg); await image.decode(); file.drawImage(image, 0, 0);
      const way = (points, thick) => { drawn.lineWidth = thick; drawn.beginPath(); points.forEach((at, i) => drawn[i ? 'lineTo' : 'moveTo'](at[0], at[1])); drawn.stroke(); };
      mark.ways.forEach(one => way(one, mark.thick)); way(mark.fine, mark.fineThick);
      mark.nodes.forEach(node => { drawn.lineWidth = mark.rim; drawn.beginPath(); drawn.arc(node.x, node.y, node.r, 0, 7); drawn.stroke(); });
      const a = file.getImageData(0, 0, 1024, 1024).data, b = drawn.getImageData(0, 0, 1024, 1024).data;
      let both = 0, any = 0;
      for (let i = 3; i < a.length; i += 4) { both += a[i] > 127 && b[i] > 127; any += a[i] > 127 || b[i] > 127; }
      return both / any;
    }, [canonical.replace('<svg ', "<svg width='1024' height='1024' ").replace(/<rect[^>]*>/, '').replace(/<use[^>]*filter[^>]*>/, '').replace("fill='#0c1421'", "fill='none'"), shown.mark]);
    delete shown.mark;
    check(shown.icon && shown.high === 26 && shown.shapes > 7 && shown.letters === 15 && shown.ground === 'none' && over > .88, 'Weditor draws the logo of that file in its top bar, without its ground, and has it as its favicon', JSON.stringify([shown, over]));
    await lp.close();
  }

  // ---- M29: the floating Wiki ----
  // A "learn more" link opens it at its entry beside the editor; it moves, minimizes, closes with Esc, opens with F1,
  // comes back after a reload where it was, and the Wiki tab takes it over on its page.
  if (mine()) {
    const fctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const fp = await fctx.newPage();
    fp.on('pageerror', e => errors.push(String(e)));
    await fp.goto(base + '/dev-login' + COMMANDS);
    await fp.waitForSelector('#workspace:not(.hidden)');
    check(await fp.locator('#wiki-float-toggle').isVisible() && await fp.locator('#wiki-float').count() === 0,
      'M29: the top bar offers the floating Wiki once signed in; the window is not built until it is opened');
    await fp.click('.tab[data-kind="triggers"]');
    await fp.waitForTimeout(300);
    await toList(fp);
    await fp.locator('#list').getByText('on-join', { exact: true }).first().click();
    await fp.waitForSelector('#trigger-event-chips .event-chip[data-event="join"] .wiki-ref-link');
    await fp.click('#trigger-event-chips .event-chip[data-event="join"] .wiki-ref-link');
    await fp.waitForSelector('#wiki-float:not(.hidden) #wiki-h-join', { timeout: 8000 });
    const opened = await fp.evaluate(() => ({ helpOpen: state.helpOpen, detail: !!document.querySelector('#detail h2'), tab: !!document.querySelector('.tab[data-kind="triggers"].active'),
      inFloat: !!document.querySelector('#wiki-float #wiki-article'), inTab: !!document.querySelector('#help-host #wiki-article'), pressed: document.getElementById('wiki-float-toggle').getAttribute('aria-pressed'),
      dialog: document.getElementById('wiki-float').getAttribute('role') + ' ' + document.getElementById('wiki-float').getAttribute('aria-modal') }));
    check(!opened.helpOpen && opened.detail && opened.tab && opened.inFloat && !opened.inTab && opened.pressed === 'true' && opened.dialog === 'dialog false',
      'M29: "learn more" opens the floating Wiki at its entry, beside the trigger, without leaving it', JSON.stringify(opened));
    const floatBox = () => fp.locator('#wiki-float').boundingBox();
    const before = await floatBox();
    const title = await fp.locator('.wiki-float-title').boundingBox();
    await fp.mouse.move(title.x + 10, title.y + title.height / 2);
    await fp.mouse.down();
    await fp.mouse.move(title.x - 400, title.y + 150, { steps: 6 });
    await fp.mouse.up();
    const dragged = await floatBox();
    check(Math.abs(dragged.x - (before.x - 410)) <= 12 && Math.abs(dragged.y - (before.y + 150)) <= 12, 'M29: the title bar drags the window', JSON.stringify({ before, dragged }));
    await fp.mouse.move(dragged.x + 60, dragged.y + 10);
    await fp.mouse.down();
    await fp.mouse.move(-2000, -2000, { steps: 4 });
    await fp.mouse.up();
    const clamped = await floatBox();
    check(clamped.x >= 0 && clamped.y >= 40 && await fp.locator('.wiki-float-dock').isVisible() && (await fp.locator('.wiki-float-close').boundingBox()).x + 28 <= 1440,
      'M29: dragged off the screen, the whole title bar and its buttons stay on screen', JSON.stringify(clamped));
    await fp.focus('.wiki-float-move');
    const atKeys = await floatBox();
    await fp.keyboard.press('ArrowRight');
    await fp.keyboard.press('ArrowDown');
    const moved = await floatBox();
    check(Math.round(moved.x - atKeys.x) === 16 && Math.round(moved.y - atKeys.y) === 16, 'M29: the move button moves the window with the arrow keys', JSON.stringify({ atKeys, moved }));
    await fp.click('.wiki-float-min');
    const small = await floatBox();
    check(small.height < 60 && await fp.locator('#wiki-float-body').isHidden() && await fp.locator('.wiki-float-min').getAttribute('aria-expanded') === 'false',
      'M29: minimize folds the window to its title bar', JSON.stringify(small));
    await fp.click('.wiki-float-min');
    check((await floatBox()).height > 200 && await fp.locator('#wiki-float-body').isVisible(), 'M29: restore unfolds it again');
    await fp.focus('#wiki-float .wiki-float-body');
    await fp.keyboard.press('Escape');
    check(await fp.evaluate(() => !wiki.floating && document.getElementById('wiki-float').classList.contains('hidden')), 'M29: Esc closes the floating Wiki');
    await fp.locator('#detail h2').first().click();
    await fp.keyboard.press('F1');
    await fp.waitForFunction(() => document.activeElement && document.activeElement.id === 'wiki-query' && document.getElementById('wiki-float').contains(document.activeElement), null, { timeout: 6000 });
    check(true, 'M29: F1 opens the floating Wiki with the cursor in its search box');
    await fp.locator('#detail h2').first().click();
    await fp.keyboard.press('/');
    check(await fp.evaluate(() => document.activeElement && document.activeElement.id) === 'query', 'M29: "/" outside the window still searches the Explorer');
    await fp.locator('#wiki-float .wiki-pages-toggle').click();
    check(await fp.locator('#wiki-float .wiki-nav.open').count() === 1, 'M29: "Pages" unfolds the page list in the window');
    await fp.keyboard.press('Escape');
    await fp.keyboard.press('F1');
    await fp.waitForSelector('#wiki-float:not(.hidden) #wiki-article h2', { timeout: 6000 });
    check(await fp.locator('#wiki-float .wiki-nav.open').count() === 0 && await fp.locator('#wiki-float .wiki-pages-toggle').getAttribute('aria-expanded') === 'false',
      'M29: reopened, the window starts with its page list folded');
    await fp.locator('#wiki-float .wiki-pages-toggle').click();
    await fp.locator('#wiki-float .wiki-nav-item[data-wiki-page="chains"]').click();
    await fp.waitForFunction(() => /Trigger chains/.test((document.querySelector('#wiki-float #wiki-article h2') || {}).textContent || ''), null, { timeout: 6000 });
    await fp.evaluate(axeSource);
    const axeFloat = await fp.evaluate(async () => (await axe.run(document.getElementById('wiki-float'), { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } })).violations.map(v => v.id + ' x' + v.nodes.length));
    check(axeFloat.length === 0, 'M29: no WCAG 2 A/AA violations (axe-core) in the floating Wiki', axeFloat.join(', '));
    const placed = await floatBox();
    await fp.locator('#wiki-float .wiki-pages-toggle').click(); // left open on purpose: the reload must fold it
    await fp.reload();
    await fp.waitForSelector('#wiki-float:not(.hidden) #wiki-article h2', { timeout: 8000 });
    const back = await floatBox();
    check(await fp.locator('#wiki-float .wiki-nav.open').count() === 0, 'M29: after a reload the page list is folded');
    check(/Trigger chains/.test(await fp.locator('#wiki-float #wiki-article h2').first().innerText()) && Math.abs(back.x - placed.x) <= 2 && Math.abs(back.y - placed.y) <= 2,
      'M29: after a reload the window comes back where it was, on the page it showed', JSON.stringify({ placed, back }));
    await fp.click('.wiki-float-dock');
    await fp.waitForSelector('#help-host #wiki-article h2');
    const docked = await fp.evaluate(() => ({ helpOpen: state.helpOpen, floating: wiki.floating, hidden: document.getElementById('wiki-float').classList.contains('hidden'),
      toggleHidden: document.getElementById('wiki-float-toggle').classList.contains('hidden'), page: document.querySelector('#help-host #wiki-article h2').textContent }));
    check(docked.helpOpen && !docked.floating && docked.hidden && docked.toggleHidden && /Trigger chains/.test(docked.page),
      'M29: "Open in the Wiki tab" moves it into the tab, on the same page; the top bar button hides there', JSON.stringify(docked));
    await fp.click('.tab[data-kind="commands"]');
    await fp.waitForTimeout(300);
    await fp.selectOption('#locale-select', 'vi').catch(() => {});
    await fp.click('#wiki-float-toggle');
    await fp.waitForFunction(() => /Chuỗi trigger/.test((document.querySelector('#wiki-float #wiki-article h2') || {}).textContent || ''), null, { timeout: 8000 }).catch(() => {});
    check(/Chuỗi trigger/.test(await fp.locator('#wiki-float #wiki-article h2').first().innerText().catch(() => '')) && await fp.locator('.wiki-float-close').getAttribute('aria-label') === 'Đóng Wiki (Esc)',
      'M29: the floating Wiki follows the interface language');
    await fp.selectOption('#locale-select', 'en').catch(() => {});
    await fp.waitForFunction(() => /Trigger chains/.test((document.querySelector('#wiki-float #wiki-article h2') || {}).textContent || ''), null, { timeout: 8000 }).catch(() => {});
    check(/Trigger chains/.test(await fp.locator('#wiki-float #wiki-article h2').first().innerText().catch(() => '')) && await fp.locator('.wiki-float-close').getAttribute('aria-label') === 'Close the Wiki (Esc)'
      && await fp.locator('#wiki-float-title').innerText() === 'Wiki',
      'M29: switching the language while it is open redraws the page and relabels its title bar');
    await fp.evaluate(() => document.getElementById('configs-tab').click()); // the window was moved over it
    await fp.waitForSelector('.config-field');
    if (!(await fp.locator('#wiki-float .wiki-nav.open').count())) await fp.locator('#wiki-float .wiki-pages-toggle').click();
    check(await fp.locator('#wiki-float #wiki-query').isVisible(), 'another tab behind the open window takes nothing from it: its search stays');
    await fctx.close();

    // a phone: a full-screen sheet with its own close button, nothing to drag
    const pctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 1, reducedMotion: 'reduce', isMobile: true, hasTouch: true });
    const pp = await pctx.newPage();
    pp.on('pageerror', e => errors.push(String(e)));
    await pp.goto(base + '/dev-login' + COMMANDS);
    await pp.waitForSelector('#workspace:not(.hidden)');
    await pp.click('#wiki-float-toggle');
    await pp.waitForSelector('#wiki-float:not(.hidden) #wiki-article h2', { timeout: 8000 });
    const sheet = await pp.locator('#wiki-float').boundingBox();
    check(sheet.x === 0 && sheet.width === 390 && sheet.height >= 800 && await pp.locator('.wiki-float-move').isHidden() && await pp.locator('.wiki-float-close').isVisible(),
      'M29: on a phone the floating Wiki is a full-screen sheet with a close button', JSON.stringify(sheet));
    await pp.click('.wiki-float-close');
    check(await pp.evaluate(() => !wiki.floating), 'M29: its close button closes it');
    await pctx.close();
  }

  // ---- Not encrypted ----
  // Plain http to another machine (the LAN path, a hosting panel) shows a note in the top bar; loopback, the end of an
  // SSH or Docker port forward, and https show nothing. On a phone the note keeps its icon and title, not its label.
  if (mine()) {
    const nctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const np = await nctx.newPage();
    np.on('pageerror', e => errors.push(String(e)));
    await np.goto(base + '/dev-login' + COMMANDS);
    await np.waitForSelector('#workspace:not(.hidden)');
    const decided = await np.evaluate(() => [
      ['http:', '203.0.113.5'], ['http:', '192.168.1.10'], ['http:', 'mypc.local'], ['https:', 'editor.example.test'],
      ['http:', 'localhost'], ['http:', '127.0.0.1'], ['http:', '127.0.0.2'], ['http:', '[::1]']
    ].map(([protocol, hostname]) => cleartextConnection({ protocol, hostname })));
    check(decided.join(',') === 'true,true,true,false,false,false,false,false',
      'plain http to another machine is "not encrypted"; https and loopback (a port forward) are not', JSON.stringify(decided));
    const onLoopback = await np.evaluate(() => document.getElementById('cleartext-note').classList.contains('hidden'));
    await np.evaluate(() => document.getElementById('cleartext-note').classList.remove('hidden'));
    const wide = await np.evaluate(() => { const n = document.getElementById('cleartext-note'); return { text: n.innerText.trim(), title: n.title, label: n.getAttribute('aria-label'), role: n.getAttribute('role') }; });
    await np.setViewportSize({ width: 390, height: 844 });
    const narrow = await np.evaluate(() => { const n = document.getElementById('cleartext-note'); const r = n.getBoundingClientRect(); return { label: getComputedStyle(n.querySelector('.cleartext-label')).display, width: Math.round(r.width), inView: r.right <= innerWidth && r.left >= 0 }; });
    check(onLoopback && wide.text === 'Not encrypted' && /plain http/.test(wide.title) && wide.label === wide.title && wide.role === 'note'
      && narrow.label === 'none' && narrow.width <= 34 && narrow.inView,
      'the note is hidden on loopback; shown, it says Not encrypted and explains in its title; on a phone it is an icon', JSON.stringify({ onLoopback, wide, narrow }));
    await nctx.close();
  }

  // ---- M21: light theme ----
  // Automatic follows the system; the button cycles Automatic → Light → Dark and remembers an explicit choice; Dark wins
  // over a light system; the Minecraft previews keep the game's dark background; the light screens pass axe-core.
  if (mine()) {
    const lctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce', colorScheme: 'light' });
    const lp = await lctx.newPage();
    lp.on('pageerror', e => errors.push(String(e)));
    // the --bg token, not the painted colour: a colour transition would read one step late
    const bg = () => lp.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue('--bg').trim());
    const themeState = () => lp.evaluate(() => ({ attr: document.documentElement.getAttribute('data-theme'), stored: localStorage.getItem('vc-weditor-theme'),
      choice: document.getElementById('theme-toggle').getAttribute('data-theme-choice'), label: document.getElementById('theme-toggle').getAttribute('aria-label') }));
    await lp.goto(base + '/dev-login' + COMMANDS);
    await lp.waitForSelector('#workspace:not(.hidden)');
    const autoLight = await bg();
    let s = await themeState();
    check(s.attr === null && s.stored === null && s.choice === 'auto' && autoLight === '#eceff3',
      'Automatic follows a light system: the light page background, nothing stored', JSON.stringify([s, autoLight]));
    check(/Automatic/.test(s.label) && /Light/.test(s.label), 'the theme button names the current theme and the next one', s.label);

    await lp.click('.tab[data-kind="triggers"]');
    await toList(lp);
    await lp.locator('#list').getByText('on-join', { exact: true }).first().click();
    await lp.waitForSelector('#detail h2:has-text("on-join")');
    await lp.click('#detail-tab-runs');
    await lp.waitForSelector('#history-body .history-row');
    await lp.evaluate(axeSource);
    const axeLightTrigger = await lp.evaluate(async () => await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeLightTrigger.violations.length === 0, 'axe: no WCAG A/AA violation on a trigger (with Recent runs) in the light theme',
      axeLightTrigger.violations.map(v => v.id + ' (' + v.impact + ') x' + v.nodes.length + ' ' + v.nodes[0].target.join(' ')).join(' ; '));
    await lp.evaluate(() => { const d = document.getElementById('preview-fold'); if (d) d.open = true; });
    await lp.waitForTimeout(300);
    const gameBg = await lp.evaluate(() => { const n = document.querySelector('.sim-chat, .sim-title'); return n ? getComputedStyle(n).backgroundColor : null; });
    check(gameBg === null || gameBg === 'rgb(10, 13, 18)', 'the Minecraft preview keeps the dark chat background in the light theme', String(gameBg));

    await lp.click('#theme-toggle');
    s = await themeState();
    check(s.attr === 'light' && s.stored === 'light' && s.choice === 'light', 'one click chooses Light and stores it', JSON.stringify(s));
    await lp.click('#theme-toggle');
    s = await themeState();
    const darkBg = await bg();
    check(s.attr === 'dark' && s.stored === 'dark' && darkBg === '#0d1320', 'the next chooses Dark, which wins over a light system', JSON.stringify([s, darkBg]));
    await lp.reload();
    await lp.waitForSelector('#workspace:not(.hidden)');
    s = await themeState();
    check(s.attr === 'dark' && s.choice === 'dark', 'a chosen theme survives a reload', JSON.stringify(s));
    // Playwright pages prefer light, so the rest of this suite now checks the light theme; this keeps Dark checked too.
    await lp.click('.tab[data-kind="triggers"]');
    await toList(lp);
    await lp.locator('#list').getByText('on-join', { exact: true }).first().click();
    await lp.waitForSelector('#detail h2:has-text("on-join")');
    await lp.evaluate(axeSource);
    const axeDark = await lp.evaluate(async () => await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeDark.violations.length === 0, 'axe: no WCAG A/AA violation on a trigger in the dark theme',
      axeDark.violations.map(v => v.id + ' (' + v.impact + ') x' + v.nodes.length + ' ' + v.nodes[0].target.join(' ')).join(' ; '));
    await lp.click('#theme-toggle');
    s = await themeState();
    check(s.attr === null && s.stored === null && s.choice === 'auto' && await bg() === '#eceff3', 'the third click goes back to Automatic and forgets the choice', JSON.stringify(s));

    await lp.click('#help-tab');
    await lp.click('.wiki-nav-item[data-wiki-page="configs"]');
    await lp.waitForSelector('#wiki-article .wiki-table-wrap');
    await lp.evaluate(axeSource);
    const axeLightWiki = await lp.evaluate(async () => await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeLightWiki.violations.length === 0, 'axe: no WCAG A/AA violation on a Wiki page in the light theme',
      axeLightWiki.violations.map(v => v.id + ' (' + v.impact + ') x' + v.nodes.length + ' ' + v.nodes[0].target.join(' ')).join(' ; '));
    await lp.selectOption('#locale-select', 'vi');
    await lp.waitForFunction(() => document.documentElement.lang === 'vi');
    check(/Tự động/.test(await lp.getAttribute('#theme-toggle', 'aria-label')), 'the theme button follows the language', await lp.getAttribute('#theme-toggle', 'aria-label'));
    await lp.selectOption('#locale-select', 'en');
    await lctx.close();
  }

  // ---- A Wiki table that scrolls sideways can be reached from the keyboard ----
  // Whether a table overflows depends on the fonts of the machine (CI's Linux fonts made one scroll where Windows did
  // not), so the table is narrowed here on purpose: the check no longer depends on the fonts it runs with.
  if (mine()) {
    const wctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const wp = await wctx.newPage();
    wp.on('pageerror', e => errors.push(String(e)));
    await wp.goto(base + '/dev-login' + COMMANDS);
    await wp.waitForSelector('#workspace:not(.hidden)');
    await wp.click('#help-tab');
    // The words in a cell wrap, so on a wide screen no column is pushed out of view; on a phone two columns always fit, and
    // of a table with more of them a part of the third one shows that it scrolls.
    const tables = async id => {
      await wp.evaluate(one => openWikiPage(one), id); // it empties the article at once, so the tables found are the new page's
      await wp.waitForSelector('#wiki-article .wiki-table-wrap');
      return wp.evaluate(() => Array.from(document.querySelectorAll('#wiki-article .wiki-table-wrap')).map(box => {
        const heads = Array.from(box.querySelectorAll('th')), edge = box.getBoundingClientRect().right;
        return { columns: heads.length, over: box.scrollWidth - box.clientWidth, third: heads.length > 2 ? Math.round(edge - heads[2].getBoundingClientRect().left) : null };
      }));
    };
    const wide = [].concat(await tables('configs'), await tables('connecting'), await tables('integrations'));
    check(wide.length >= 5 && wide.every(one => one.over <= 1), 'a Wiki table shows all its columns on a wide screen', JSON.stringify(wide));
    await wp.setViewportSize({ width: 390, height: 844 });
    const small = [].concat(await tables('connecting'), await tables('configs'));
    check(small.filter(one => one.columns === 2).length >= 2 && small.every(one => one.columns === 2 ? one.over <= 1 : one.over <= 1 || one.third >= 16),
      'on a phone a table of two columns fits, and a wider one shows a part of its third column', JSON.stringify(small));
    await wp.setViewportSize({ width: 1280, height: 900 });
    await wp.click('.wiki-nav-item[data-wiki-page="configs"]');
    await wp.waitForSelector('#wiki-article .wiki-table-wrap');
    const wrap = await wp.evaluate(() => {
      const box = document.querySelector('#wiki-article .wiki-table-wrap');
      box.style.maxWidth = '240px';
      box.querySelector('table').style.minWidth = '900px';
      return { tabindex: box.getAttribute('tabindex'), role: box.getAttribute('role'), label: box.getAttribute('aria-label') };
    });
    check(wrap.tabindex === '0' && wrap.role === 'region' && !!wrap.label,
      'the scrolling box of a Wiki table is a focusable, named region', JSON.stringify(wrap));
    await wp.evaluate(axeSource);
    const axeTable = await wp.evaluate(async () => await axe.run(document.querySelector('#wiki-article .wiki-table-wrap'), { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } }));
    check(axeTable.violations.length === 0, 'axe: a sideways-scrolling Wiki table has no WCAG A/AA violation',
      axeTable.violations.map(v => v.id + ' (' + v.impact + ') ' + v.nodes[0].target.join(' ')).join(' ; '));
    await wctx.close();
  }

  // ---- the Explorer: smart fold-all, drag/keyboard width, the slim rail and Ctrl+B ----
  if (mine()) {
    const ectx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const ep = await ectx.newPage();
    ep.on('pageerror', e => errors.push(String(e)));
    await ep.goto(base + '/dev-login' + COMMANDS);
    await ep.waitForSelector('#workspace:not(.hidden)');
    await ep.waitForSelector('#list .explorer-file-toggle');
    const openFiles = () => ep.locator('#list .explorer-file-toggle[aria-expanded="true"]').count();
    // the tools over the list by the names a mouse and a screen reader get
    const tools = (pg = ep) => pg.locator('#list-tools > .list-tool, #list-fold').evaluateAll(all => all.filter(b => b.offsetWidth).map(b => b.title).join(' | '));
    const whole = await tools();
    check(whole === 'Add command | Create YAML file | Import YAML | Export everything as a bundle | Press / to focus search | Collapse all files' && (await openFiles()) > 0, 'the row over the list has what is done with all of it', whole);
    await ep.click('#list-fold');
    const foldedAll = await tools();
    check(foldedAll.endsWith(' | Expand all files') && (await openFiles()) === 0, 'Explorer: after folding, the same button offers to unfold all', foldedAll);
    await ep.focus('#list-fold');
    await ep.keyboard.press('Enter');
    check(await tools() === whole && (await openFiles()) > 0 && await ep.evaluate(() => document.activeElement.id) === 'list-fold', 'Explorer: unfolding opens the files again and leaves the keyboard on the button');
    // what hides the list is on its edge: seen while the pointer is in the list, and when the keyboard gets there
    const tab = () => ep.evaluate(() => { const b = document.getElementById('list-hide'), r = b.getBoundingClientRect(), c = getComputedStyle(b); return { seen: c.opacity === '1' && c.pointerEvents === 'auto', edge: Math.round(r.left - document.querySelector('.explorer-pane').getBoundingClientRect().right), wide: r.width }; });
    await ep.mouse.move(1000, 500);
    await ep.waitForTimeout(100);
    const away = await tab();
    await ep.hover('#list .explorer-file-toggle');
    await ep.waitForTimeout(100);
    const near = await tab();
    check(!away.seen && near.seen && Math.abs(near.edge) <= 2 && near.wide >= 14, 'the tab that hides the list stands on its edge while the pointer is in the list', JSON.stringify([away, near]));
    await ep.click('#list-hide');
    const hidden = () => ep.evaluate(() => [document.activeElement.id, document.querySelector('.columns').classList.contains('explorer-collapsed')].join());
    const onStrip = await hidden();
    await ep.keyboard.press('Enter');
    const onTab = await hidden();
    check(onStrip === 'list-show,true' && onTab === 'list-hide,false' && (await tab()).seen, 'hidden, the list leaves the keyboard on its strip; Enter there brings it back, and the keyboard to the tab', onStrip + ' ' + onTab);
    {
      const vctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
      const reader = await vctx.newPage();
      reader.on('pageerror', e => errors.push(String(e)));
      await reader.goto(base + '/dev-login?role=viewer' + COMMANDS);
      await reader.waitForSelector('#list .explorer-file-toggle');
      const words = await tools(reader);
      check(words === 'Export everything as a bundle | Press / to focus search | Collapse all files' && await reader.locator('#preset-add').isHidden(), 'a read-only session is offered neither Add nor what writes files', words);
      await vctx.close();
    }
    // a file with one definition is a file row like any other: its name and origin, its definition under it
    const fileRows = await ep.locator('#list .explorer-file').count();
    const originBadges = await ep.locator('#list .explorer-file > .explorer-file-row > .explorer-file-origin').count();
    const oneDefinition = await ep.evaluate(() => Array.from(document.querySelectorAll('#list .explorer-file')).filter((li) => li.querySelectorAll(':scope > .explorer-definitions > .explorer-definition').length === 1).length);
    check(fileRows > 0 && oneDefinition > 0 && originBadges === fileRows, 'Explorer: every file, whatever it holds, has its own row with its origin', fileRows + ' files, ' + originBadges + ' origins');
    check(await ep.evaluate(() => document.querySelectorAll('#list > .explorer-definition').length === 0), 'Explorer: no definition sits at the top level beside the files', String(oneDefinition));
    // M34d: one definition of a file can be renamed or deleted; each stages a draft and says what is pending
    await toList(ep);
    await ep.locator('#list').getByText('welcome', { exact: true }).first().click();
    await ep.waitForSelector('#detail h2:has-text("welcome")');
    check(await ep.locator('#definition-rename').count() === 1 && await ep.locator('#definition-delete').count() === 1, 'M34d: the open definition offers Rename and Delete');
    const dots = await ep.evaluate(() => ['#definition-menu', '#list .explorer-file-row .action-menu-button'].map(where => { const all = Array.from(document.querySelector(where).querySelectorAll('path')).map(p => p.getBoundingClientRect()); return Math.abs(all[0].left - all[2].left) < 1 && all[2].top > all[0].bottom ? 'upright' : 'level'; }));
    check(dots.join() === 'upright,upright', 'the three dots stand upright, beside the switch of a definition as in the row of a file', dots.join());
    await ep.click('#definition-menu'); await ep.click('#definition-rename');
    await ep.waitForSelector('#rename-definition-name');
    await ep.fill('#rename-definition-name', 'welcome');
    await ep.click('#confirm-overlay-host .confirm-dialog .primary');
    check(!(await ep.locator('#rename-definition-error').getAttribute('class')).includes('hidden'), 'M34d: the same name is refused in the dialog, which stays open');
    await ep.fill('#rename-definition-name', 'welcome two');
    await ep.click('#confirm-overlay-host .confirm-dialog .primary');
    await ep.waitForTimeout(300);
    check(await ep.locator('#rename-definition-name').count() === 1, 'M34d: a name the server refuses leaves the dialog open with its reason', await ep.locator('#rename-definition-error').innerText());
    await ep.fill('#rename-definition-name', 'welcome-renamed');
    await ep.click('#confirm-overlay-host .confirm-dialog .primary');
    await ep.waitForSelector('#draft-panel:not(.hidden)');
    check(/Pending rename: welcome to welcome-renamed/.test(await ep.locator('#detail').innerText()), 'M34d: the detail pane says what rename is pending', await ep.locator('#detail').innerText());
    check(await ep.locator('#draft-panel .draft-save').count() === 1, 'M34d: the draft bar offers Save for the rename');
    await ep.click('#draft-panel .draft-discard');
    await ep.click('#confirm-overlay-host .confirm-dialog .primary');
    await ep.waitForSelector('#draft-panel.hidden', { state: 'attached' });
    await toList(ep);
    await ep.locator('#list').getByText('welcome', { exact: true }).first().click();
    await ep.waitForSelector('#detail h2:has-text("welcome")');
    await ep.click('#definition-menu'); await ep.click('#definition-delete');
    await ep.click('#confirm-overlay-host .confirm-dialog .primary');
    await ep.waitForSelector('#draft-panel:not(.hidden)');
    check(/Pending deletion of welcome/.test(await ep.locator('#detail').innerText()), 'M34d: the detail pane says what deletion is pending', await ep.locator('#detail').innerText());
    await ep.click('#draft-panel .draft-discard');
    await ep.click('#confirm-overlay-host .confirm-dialog .primary');
    await ep.waitForSelector('#draft-panel.hidden', { state: 'attached' });
    await toList(ep);
    await ep.locator('#list').getByText('welcome', { exact: true }).first().click();
    await ep.waitForSelector('#detail h2:has-text("welcome")');
    // the file holding the open definition stays open when everything else folds
    await toList(ep);
    await ep.locator('#list').getByText('welcome', { exact: true }).first().click();
    await ep.waitForSelector('#detail h2:has-text("welcome")');
    await ep.waitForTimeout(300);
    await ep.click('#list-fold');
    check((await openFiles()) === 1, 'Explorer: folding keeps the file of the open definition unfolded', String(await openFiles()));

    // The Explorer pane (search + tree) carries the column's width and its border; #list sits inside it. Mouse targets
    // are offset by where .columns starts, which is right of the left nav rail since M19a, not the window's edge.
    const listWidth = () => ep.evaluate(() => Math.round(document.querySelector('.explorer-pane').getBoundingClientRect().width));
    const colLeft = await ep.evaluate(() => Math.round(document.querySelector('.columns').getBoundingClientRect().left));
    const before = await listWidth();
    await ep.focus('#explorer-resizer');
    await ep.keyboard.press('ArrowRight');
    await ep.waitForTimeout(250);
    const grown = await listWidth();
    check(grown === before + 16 && await ep.getAttribute('#explorer-resizer', 'aria-valuenow') === String(grown), 'Explorer: the arrow keys widen it by 16px and the separator reports the width', before + ' -> ' + grown);
    const box = await ep.locator('#explorer-resizer').boundingBox();
    await ep.mouse.move(box.x + box.width / 2, box.y + 200);
    await ep.mouse.down();
    await ep.mouse.move(colLeft + 430, box.y + 200, { steps: 5 });
    await ep.mouse.up();
    await ep.waitForTimeout(250);
    const dragged = await listWidth();
    check(Math.abs(dragged - 430) <= 24, 'Explorer: dragging the edge sets the width', String(dragged));
    await ep.reload();
    await ep.waitForSelector('#list .explorer-file-toggle');
    check(Math.abs((await listWidth()) - dragged) <= 2, 'Explorer: the dragged width is remembered after a reload');
    await ep.focus('#explorer-resizer');
    await ep.keyboard.press('Enter');
    await ep.waitForTimeout(250);
    check((await listWidth()) <= 310 && (await listWidth()) >= 260, 'Explorer: Enter on the separator restores the default width', String(await listWidth()));

    // dragging it shut folds it into the rail: only the strip that brings it back, since Commands / Triggers stay in the navigation rail
    const box2 = await ep.locator('#explorer-resizer').boundingBox();
    await ep.mouse.move(box2.x + box2.width / 2, box2.y + 200);
    await ep.mouse.down();
    await ep.mouse.move(colLeft + 40, box2.y + 200, { steps: 6 });
    await ep.mouse.up();
    await ep.waitForTimeout(300);
    check(await ep.locator('.columns.explorer-collapsed').count() === 1 && (await listWidth()) <= 16, 'Explorer: dragging it narrow folds it into the 14px strip (M36)', String(await listWidth()));
    check(await ep.locator('.explorer-pane > *:not(.wire):visible').count() === 1 && await ep.locator('#list-show').isVisible() && await ep.locator('.nav-rail .tab[data-kind="triggers"]').isVisible(),
      'Explorer: folded, only the strip that brings it back is left; Commands / Triggers stay in the navigation rail');
    const railBox = await ep.locator('#explorer-resizer').boundingBox();
    check(!!railBox && Math.abs(railBox.x + railBox.width / 2 - colLeft - 14) <= 4, 'Explorer: the drag handle stays on the edge of the rail', JSON.stringify(railBox));
    await ep.mouse.move(railBox.x + railBox.width / 2, railBox.y + 200);
    await ep.mouse.down();
    await ep.mouse.move(colLeft + 380, railBox.y + 200, { steps: 8 });
    await ep.mouse.up();
    await ep.waitForTimeout(300);
    check(await ep.locator('.columns.explorer-collapsed').count() === 0 && Math.abs((await listWidth()) - 380) <= 24, 'Explorer: dragging the rail edge out opens it to that width', String(await listWidth()));
    await ep.keyboard.press('Control+b');
    await ep.waitForTimeout(300);
    await ep.click('.nav-rail .tab[data-kind="triggers"]');
    await ep.waitForTimeout(400);
    check(await ep.locator('.tab[data-kind="triggers"].active').count() === 1 && await ep.locator('.columns.explorer-collapsed').count() === 1,
      'Explorer: with the Explorer folded, the navigation rail switches to Triggers and the Explorer stays folded');
    await ep.keyboard.press('Control+b');
    await ep.waitForTimeout(300);
    check(await ep.locator('.columns.explorer-collapsed').count() === 0 && (await listWidth()) >= 220, 'Explorer: Ctrl+B shows it again');
    await ep.keyboard.press('Control+b');
    await ep.waitForTimeout(300);
    check(await ep.locator('.columns.explorer-collapsed').count() === 1, 'Explorer: Ctrl+B hides it');
    await toList(ep);
    await ep.locator('#list-show').click({ position: { x: 7, y: 400 } });
    await ep.waitForTimeout(300);
    check(await ep.locator('.columns.explorer-collapsed').count() === 0, 'Explorer: a click anywhere on the strip brings it back');
    await ectx.close();
  }

  // ---- the row over the list: the search slides out of its glass, a menu only where nothing else fits, icons that move ----
  if (mine()) {
    const open = async (options) => {
      const pg = await (await browser.newContext({ deviceScaleFactor: 1, reducedMotion: 'reduce', ...options })).newPage();
      pg.on('pageerror', e => errors.push(String(e)));
      await pg.goto(base + '/dev-login' + COMMANDS);
      await pg.waitForSelector('#list .row-name');
      return pg;
    };
    // where the search is: closed, or open beside the tools that stay, or over them
    const search = pg => pg.evaluate(async () => {
      await new Promise(done => setTimeout(done, 60));
      const input = document.getElementById('query'), glass = document.getElementById('list-find'), cross = document.getElementById('list-end'), head = document.getElementById('list-head'), way = head.dataset.search;
      const lens = new DOMMatrix(getComputedStyle(input.parentElement, '::before').transform).e, seen = q => getComputedStyle(document.querySelector(q)).visibility !== 'hidden', stands = name => Math.abs(lens - parseFloat(head.style.getPropertyValue(name))) < 1;
      const words = getComputedStyle(input).opacity, free = input.getBoundingClientRect().right <= cross.getBoundingClientRect().left + 0.5 && cross.getBoundingClientRect().right <= document.getElementById('list-ends').getBoundingClientRect().left + 0.5;
      const is = words === '1' && seen('#list-end') && seen('#list-tools') === (way === 'beside') && stands('--to') && free ? way : words === '0' && !seen('#list-end') && seen('#list-tools') && stands('--from') ? 'closed' : 'between';
      return [is, glass.getAttribute('aria-label'), glass.getAttribute('aria-expanded'), document.activeElement.id || '-', input.value || '-', document.querySelectorAll('#list .row-name').length].join('|');
    });
    // beside them in a window whose list has all of it, so that the widest font leaves room; over them in a list beside the page
    for (const [way, width, elsewhere] of [['over', 1280, '#detail'], ['beside', 815, '.brand']]) {
      const rp = await open({ viewport: { width, height: 720 } });
      await rp.waitForTimeout(300);
      const all = await rp.locator('#list .row-name').count(), closed = 'closed|Search|false|-|-|' + all, empty = way + '|End the search|true|query|-|' + all;
      const steps = [await search(rp)];
      const then = async act => { await act(); steps.push(await search(rp)); };
      await then(() => rp.click('#list-find'));
      await then(() => rp.keyboard.press('Escape'));
      await then(() => rp.keyboard.press('/'));
      await then(() => rp.click('#list-end'));
      check(steps.join(' ') === [closed, empty, closed, empty, closed].join(' '), 'the search opens to the right of its glass by a press or /, ' + way + ' the tools, and goes back by Esc or its cross', steps.join(' '));
      steps.length = 0;
      await rp.keyboard.press('/');
      if (way === 'over') {
        const gone = await rp.evaluate(() => Array.from(document.getElementById('list-tools').children).filter(one => one.id !== 'list-find' && one.offsetWidth).map(one => [one.id || one.className, getComputedStyle(one).opacity, parseFloat(getComputedStyle(one).getPropertyValue('--late'))]));
        check(gone.length >= 4 && gone.every(one => one[1] === '0') && gone.every((one, i) => !i || one[2] < gone[i - 1][2]), 'every tool in its way gives way as the glass comes past, the nearest first', JSON.stringify(gone));
      }
      await rp.keyboard.type('welcome');
      await rp.waitForFunction(() => / results?$/.test(document.getElementById('count').textContent));
      await then(async () => {});
      await then(() => rp.click(elsewhere, { position: { x: 5, y: 5 } }));
      const found = Number(steps[0].split('|')[5]);
      check(found > 0 && found < all && steps[0] === way + '|End the search|true|query|welcome|' + found && steps[1] === way + '|End the search|true|-|welcome|' + found, 'a search with something in it stays open when the keyboard goes elsewhere (' + way + ' the tools)', steps.join(' '));
      if (way === 'beside') {
        await rp.click('#preset-add');
        await rp.waitForSelector('#preset-search');
        await rp.keyboard.press('Escape');
        await rp.waitForSelector('#preset-search', { state: 'detached' });
      }
      steps.length = 0;
      await then(async () => { await rp.click('#list-end'); await rp.waitForFunction(n => document.querySelectorAll('#list .row-name').length === n, all); });
      check(/^closed\|Search\|false\|[^|]*\|-\|/.test(steps[0]) && steps[0].endsWith('|' + all), 'the cross clears and ends the search' + (way === 'beside' ? '; Preset beside an open one still adds' : ''), steps[0]);
      await rp.context().close();
    }

    // touch: names, with or without their signs, as long as they fit; one menu on the smallest screens only
    const narrow = {};
    for (const width of [390, 360, 320, 280]) {
      const tp = await open({ viewport: { width, height: 720 }, isMobile: true, hasTouch: true });
      narrow[width] = await tp.evaluate(() => {
        const head = document.getElementById('list-head'), all = Array.from(document.querySelectorAll('#list-tools > .list-tool, .list-ends button')).filter(b => b.offsetWidth), boxes = all.map(b => b.getBoundingClientRect());
        const faults = [document.documentElement.scrollWidth > innerWidth && 'wider than the screen', boxes.some((b, i) => i && b.left < boxes[i - 1].right - 0.5) && 'overlap', boxes.some(b => b.right > innerWidth || b.left < 0) && 'cut', boxes.some(b => b.width < 36 || b.height < 36) && 'small target',
          all.some(b => b.querySelector('.tool-word') && b.querySelector('.tool-word').getBoundingClientRect().width < 20) && 'no name',
          all.some(b => !b.querySelector('.tool-word') && b.id !== 'list-find' && !(b.querySelector('svg') && b.querySelector('svg').getBoundingClientRect().width)) && 'neither name nor sign'].filter(Boolean);
        return faults.join() || (head.dataset.fit === 'menu' ? 'menu' : 'names');
      });
      if (width === 280) {
        await tp.click('#list-menu');
        const menu = await tp.evaluate(() => { const list = document.getElementById('list-menu-list'), r = list.getBoundingClientRect(); return { words: Array.from(list.querySelectorAll('span')).map(s => s.textContent).join(' | '), fits: r.left >= 0 && r.right <= innerWidth && list.scrollWidth <= list.clientWidth, dots: getComputedStyle(document.querySelector('#list-menu svg')).transform }; });
        check(menu.words === 'Collapse all files | Create YAML file | Import YAML | Export everything as a bundle' && menu.fits && menu.dots === 'none', 'on the smallest screens the tools are in one menu, behind three upright dots', JSON.stringify(menu));
        await tp.click('#list-menu-list [role="menuitem"]:first-child');
        check(await tp.locator('#list .explorer-file-toggle[aria-expanded="true"]').count() === 0, 'and do there what they do in the row');
      }
      await tp.context().close();
    }
    check(/^\{"280":"menu","320":"(names|menu)","360":"(names|menu)","390":"names"\}$/.test(JSON.stringify(narrow)), // up to 360 a wide font leaves no room
      'on a phone the tools have their names; only the smallest screens have a menu instead', JSON.stringify(narrow));

    // what moves: the glass on its way, and the icon of the tab that is pointed at. Nothing for who asks for less motion.
    const moving = async reducedMotion => {
      const mp = await open({ viewport: { width: 1280, height: 720 }, reducedMotion });
      const seen = {};
      for (const id of ['overview-tab', 'configs-tab', 'commands', 'triggers', 'backups-tab', 'help-tab', 'about-tab']) {
        await mp.hover(/-tab$/.test(id) ? '#' + id : '.tab[data-kind="' + id + '"]');
        await mp.waitForTimeout(40);
        seen[id] = await mp.evaluate(() => document.getAnimations().filter(a => a.playState === 'running' && /^ic-/.test(a.animationName || '') && a.effect.target.closest('button:hover')).map(a => a.animationName).sort().join('+'));
      }
      await mp.hover('.tab[data-kind="commands"]');
      await mp.waitForTimeout(40);
      seen.blinks = await mp.evaluate(() => document.getAnimations().some(a => a.animationName === 'ic-caret' && a.playState === 'running' && a.effect.getTiming().iterations === Infinity));
      // the icons of buttons: still while they are pointed at; those that do something to the list answer the press, once
      const runs = q => mp.evaluate(s => document.getAnimations().some(a => a.playState === 'running' && a.effect.getComputedTiming().endTime > 50 && /^ic-/.test(a.animationName || '') && a.effect.target.closest(s)), q);
      seen.pointed = [];
      for (const q of ['#list-fold', '#list-new-file', '#list-import', '#list-export', '#preset-add', '#list-find', '#session-clock-add', '#theme-toggle', '#wiki-float-toggle', '.locale-picker', '#list .explorer-file-toggle']) {
        await mp.hover(q);
        await mp.waitForTimeout(40);
        if (await runs(q)) seen.pointed.push(q);
      }
      seen.pressed = [];
      for (const q of ['#list-fold', '#list-fold', '#list-new-file', '#list-import', '#list-export', '#preset-add', '#theme-toggle']) {
        await mp.evaluate(s => document.querySelector(s).click(), q);
        if (await runs(q)) seen.pressed.push(q);
        await mp.waitForTimeout(250);
        await mp.keyboard.press('Escape');
        await mp.waitForTimeout(150);
      }
      seen.after = await mp.waitForFunction(() => !document.querySelector('[data-pressed]'), null, { timeout: 3000 }).then(() => true, () => false);
      await mp.click('#list-find');
      seen.glass = await mp.evaluate(() => document.getAnimations().some(a => a.transitionProperty === 'transform' && a.playState === 'running' && a.effect.pseudoElement === '::before' && a.effect.target.matches('#list-head .search-field')));
      await mp.context().close();
      return seen;
    };
    const lively = await moving('no-preference'), still = await moving('reduce');
    const answers = [lively, still].map(seen => { const said = [seen.pointed.join(), seen.pressed.join(), seen.after].join('|'); delete seen.pointed; delete seen.pressed; delete seen.after; return said; });
    check(answers[0] === '|#list-fold,#list-fold,#list-new-file,#list-import,#list-export,#preset-add|true' && answers[1] === '||true', 'the icons of buttons are still while they are pointed at; what adds, moves files or folds answers the press, once', JSON.stringify(answers));
    const styled = styleSheet(path.join(root, 'src/main/resources/web'));
    // "a:has(b) > *" makes the browser look at the whole page again after every change of it; so do a bare :nth-child and a bare ::part
    const wide = [];
    for (const one of styled.replace(/\/\*[^]*?\*\//g, '').matchAll(/([^{}]*:has\([^{}]*)\{/g)) {
      let depth = 0, part = '', parts = [];
      for (const c of one[1]) { if (c === '(') depth++; if (c === ')') depth--; if (c === ',' && !depth) { parts.push(part); part = ''; } else part += c; }
      for (const selector of parts.concat(part)) { let last = '', level = 0; for (const c of selector.trim()) { if (c === '(') level++; if (c === ')') level--; if (!level && /[\s>+~]/.test(c)) last = ''; else last += c; } if (/:has\(/.test(selector) && !/^(?:[a-z][\w-]*|:is\()?[.#[]|^:is\(|^html|^body/.test(last) && !/^(?:h4|label|svg|summary|button)/.test(last)) wide.push(selector.trim()); }
    }
    check(!wide.length, 'no rule asks :has and then for any element: on a large network that costs every change 8 times the work', wide.join(' ; '));
    const drawnBy = Array.from(new Set(Array.from(styled.matchAll(/var\((--ic-[\w-]+)\)/g)).map(m => m[1])));
    const missing = drawnBy.filter(name => !styled.includes(name + ':'));
    check(drawnBy.length > 20 && !missing.length, 'every icon the styles name is there: one that is missing is drawn as a filled square', missing.join());
    // the Wiki's search is always open: when it is entered the glass turns and the line of the page comes out to it
    for (const reducedMotion of ['no-preference', 'reduce']) {
      const wp = await open({ viewport: { width: 1280, height: 720 }, reducedMotion });
      await wp.click('#help-tab');
      await wp.waitForSelector('#wiki-query');
      await wp.waitForTimeout(400);
      const look = () => wp.evaluate(() => { const wire = document.querySelector('.wiki-search.searchbar').wire; return { rings: wire.stops.length, runs: !!wire.run, moves: document.getAnimations().filter(a => a.transitionProperty === 'transform' && a.playState === 'running' && a.effect.getComputedTiming().endTime > 50 && a.effect.target.closest('.searchbar')).length }; });
      await wp.evaluate(() => document.activeElement.blur());
      await wp.waitForTimeout(700);
      const rest = await look();
      await wp.keyboard.press('/');
      const entering = await look();
      await wp.waitForTimeout(800);
      const entered = await look();
      const calm = reducedMotion === 'reduce';
      check(!rest.rings && !rest.runs && entered.rings === 1 && !entered.runs && !entered.moves && entering.runs === !calm && entering.moves === (calm ? 0 : 1), 'the search of the Wiki turns its glass, and the line runs out under it when it is entered (' + reducedMotion + ')', JSON.stringify([rest, entering, entered]));
      await wp.context().close();
    }
    // what opens and closes does so in one movement (js/slide.js): the page says the new state at once, and what is seen gets there
    // by way of heights between, ends where it does without the movement, and leaves nothing behind
    const slid = {};
    for (const how of ['moves', 'still', 'noslide']) {
      const op = await open({ viewport: { width: 1280, height: 860 }, reducedMotion: how === 'still' ? 'reduce' : 'no-preference' });
      if (how === 'noslide') await op.evaluate(() => document.documentElement.setAttribute('data-no-slide', ''));
      await op.evaluate(() => navigateToDefinition('triggers', 'lobby-greeting'));
      await op.waitForSelector('#action-block-1 .block-open');
      await op.waitForTimeout(900);
      slid[how] = await op.evaluate(async () => {
        const wait = ms => new Promise(done => setTimeout(done, ms)), out = {};
        for (const [name, press, part] of [['stage', '.stage-run .stage-head', '.stage-run .stage-card'], ['action', '#action-block-1 .block-open', '#action-block-1'], ['add', '#action-editor .act-plus', '#action-editor .act-add'],
          ['fold', '.trigger-settings-advanced:not(.in-more) > summary', '.trigger-settings-advanced:not(.in-more)'], ['event', '.event-chip-pick', '.stage-when .stage-card'], ['file', '#list .explorer-file-toggle', '#list li.explorer-file']]) {
          const find = query => document.querySelector(query), high = () => Math.round(find(part).getBoundingClientRect().height), says = () => press.endsWith('summary') ? find(part).open : find(press).getAttribute('aria-expanded') === 'true';
          const once = async () => { // the two heights it stands at, whether it says at once what it is, and how many heights lie between
            const was = high(), open = says(), seen = new Set(), from = performance.now();
            find(press).click();
            const told = says() !== open;
            await new Promise(done => requestAnimationFrame(function look() { seen.add(high()); if (performance.now() - from < 700) requestAnimationFrame(look); else done(); }));
            const end = high();
            return { was, end, told, between: Array.from(seen).filter(h => Math.min(was, end) + 1 < h && h < Math.max(was, end) - 1).length, over: Array.from(seen).some(h => h > Math.max(was, end) + 2 || h < Math.min(was, end) - 2) };
          };
          find(press).scrollIntoView({ block: 'center', behavior: 'instant' });
          const there = await once(), back = await once(), rest = high();
          find(press).click(); await wait(50); find(press).click(); await wait(700); // pressed again on its way
          out[name] = { ends: [there.was, there.end], between: [there.between, back.between], right: there.told && back.told && !there.over && !back.over && back.end === there.was && high() === rest };
        }
        out.left = document.querySelectorAll('.is-sliding, .is-leaving, .is-shutting').length;
        return out;
      });
      await op.context().close();
    }
    const parts = Object.keys(slid.moves).filter(name => name !== 'left');
    check(parts.length === 6 && parts.every(name => slid.moves[name].right && slid.moves[name].between.every(Boolean)) && !slid.moves.left, 'what opens and closes does so in one movement, says at once what it is, and leaves nothing behind', JSON.stringify(slid.moves));
    check(['still', 'noslide'].every(how => parts.every(name => slid[how][name].right && !slid[how][name].between.some(Boolean) && slid[how][name].ends.every((h, i) => Math.abs(h - slid.moves[name].ends[i]) <= 1))),
      'without the movement it is there at once, and as high', JSON.stringify([slid.still, slid.noslide]));
    const moves = Array.from(styled.matchAll(/^\.i-(\w+) \{ --i/gm)).map(m => m[1]).sort().join();
    const names = {}, twice = [];
    for (const file of fs.readdirSync(path.join(root, 'src/main/resources/web/js'))) for (const m of fs.readFileSync(path.join(root, 'src/main/resources/web/js', file), 'utf8').matchAll(/^(?:var|let|const|function) (\w+)/gm)) { if (names[m[1]] && names[m[1]] !== file) twice.push(m[1] + ' in ' + names[m[1]] + ' and ' + file); names[m[1]] = file; }
    check(Object.keys(names).length > 500 && !twice.length, 'no two scripts of the page use one global name for two things', twice.join('; '));
    check(moves === 'collapse,copy,download,expand,fileAdd,plus,refresh,upload', 'only the icons of actions move when they are pressed; bins, pencils, menus and the tools of the top bar are still', moves);
    check(['overview-tab', 'configs-tab', 'commands', 'triggers', 'backups-tab', 'help-tab', 'about-tab'].every(id => lively[id]) && new Set(Object.values(lively).filter(v => typeof v === 'string')).size === 7 && lively.blinks && lively.glass, 'each icon of the navigation moves in its own way when it is pointed at, the cursor blinks, and the glass rolls out', JSON.stringify(lively));
    check(Object.values(still).every(v => !v), 'nothing of that moves for who asks for less motion', JSON.stringify(still));
  }

  // ---- M17g: "When it runs" — chips, a searchable list, hidden locked events, values, the event's own settings ----
  if (mine()) {
    const gctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const gp = await gctx.newPage();
    gp.on('pageerror', e => errors.push(String(e)));
    await gp.goto(base + '/dev-login' + COMMANDS);
    await gp.waitForSelector('#workspace:not(.hidden)');
    await gp.click('.tab[data-kind="triggers"]');
    await toList(gp);
    await gp.locator('#list').getByText('on-join', { exact: true }).first().click();
    await gp.waitForSelector('#trigger-event-chips .event-chip[data-event="join"]');
    const swap = async (from, to) => { await gp.locator('#trigger-event-chips .event-chip[data-event="' + from + '"] .event-chip-pick').click(); await pickIn(gp, '#trigger-event-picker', to); };
    const inSearch = () => gp.evaluate(() => !!document.querySelector('#trigger-event-picker') && document.activeElement === document.querySelector('#trigger-event-picker .pick-input'));
    check(!(await gp.locator('#trigger-event-picker').isVisible()) && /Add event/.test(await gp.locator('#trigger-events-toggle').innerText()),
      'M17g A: a trigger with an event shows it as a chip, with the list closed and "Add event" beside it');
    const folded = await gp.evaluate(() => document.querySelector('.trigger-when').getBoundingClientRect().height);
    check(folded < 400, 'M17g A: the folded "When it runs" step is short', String(Math.round(folded)) + 'px');
    check(await gp.locator('#trigger-event-chips .event-chip-remove').first().isHidden(), 'M17g A: the only chosen event cannot be removed from its chip');

    // the chip is the control: it opens the search to swap its event; "Add event" sits right beside the chips
    const joinPick = gp.locator('#trigger-event-chips .event-chip[data-event="join"] .event-chip-pick');
    const beside = await gp.evaluate(() => {
      const chip = document.querySelector('#trigger-event-chips .event-chip:last-child').getBoundingClientRect();
      const add = document.getElementById('trigger-events-toggle').getBoundingClientRect();
      return { gap: Math.round(add.left - chip.right), sameRow: Math.abs((add.top + add.bottom) / 2 - (chip.top + chip.bottom) / 2) < 6 };
    });
    check(beside.sameRow && beside.gap >= 0 && beside.gap <= 24, 'picker: "Add event" sits right beside the last chip', JSON.stringify(beside));
    check(await gp.locator('#stage-when .stage-title').isHidden() && await gp.locator('#stage-when .stage-detail').isVisible(),
      'picker: the open step does not repeat the event name above its chip');
    // let the redraw that follows the last tick settle first
    await gp.waitForTimeout(800);
    // the chips are drawn again when the list opens: the caret must still turn (a transition, measured at once since it
    // is short), like the command type chip's. This context asks for reduced motion, which turns transitions off (as it
    // should), so motion is allowed for this one click.
    await gp.emulateMedia({ reducedMotion: 'no-preference' });
    await joinPick.click();
    const caretTurns = await gp.evaluate(() => { const caret = document.querySelector('#trigger-event-chips .event-chip.is-picking .event-chip-caret');
      return !!caret && caret.getAnimations().some(a => a.transitionProperty === 'transform'); });
    await gp.emulateMedia({ reducedMotion: 'reduce' });
    check(await inSearch() && await gp.getAttribute('#trigger-event-picker .pick-input', 'placeholder') === 'Replace "A player joins" with …' && await joinPick.getAttribute('aria-expanded') === 'true',
      'picker: a chip opens the search to replace its event, with the cursor in it');
    check(caretTurns, 'picker: the chip\'s caret turns as the list opens');
    // the line under a search that is opened runs to its cross; for one who wants nothing to move it is there at once
    const slide = () => gp.evaluate(() => new Promise(done => {
      const far = () => Math.max(...Array.from(document.querySelectorAll('#stages .wire-rings > *')).map(r => r.getBoundingClientRect().right)), seen = [];
      setTimeout(() => { document.getElementById('trigger-events-toggle').click();
        const cross = document.querySelector('#trigger-event-picker .pick-close').getBoundingClientRect(), left = document.getElementById('trigger-event-picker').getBoundingClientRect().left, began = performance.now();
        (function look() { seen.push(Math.round(far())); if (performance.now() - began < 1500) requestAnimationFrame(look);
          else done({ first: seen[0], left: Math.round(left), last: seen[seen.length - 1], cross: Math.round((cross.left + cross.right) / 2), steps: new Set(seen).size, back: seen.some((x, i) => i && x < seen[i - 1] - 1) }); })(); }, 50);
    }));
    await gp.keyboard.press('Escape');
    await gp.emulateMedia({ reducedMotion: 'no-preference' });
    const runs = await slide();
    await gp.keyboard.press('Escape');
    await gp.emulateMedia({ reducedMotion: 'reduce' });
    const still = await slide();
    await gp.keyboard.press('Escape');
    await joinPick.click();
    check(runs.first < (runs.left + runs.cross) / 2 && runs.steps >= 5 && !runs.back && Math.abs(runs.last - runs.cross) <= 8, 'the line under a search that is opened runs to its cross', JSON.stringify(runs));
    check(still.steps <= 2 && Math.abs(still.last - still.cross) <= 8, 'and is there at once for one who wants less motion', JSON.stringify(still));
    await gp.waitForTimeout(100);
    const looks = await gp.evaluate(() => { const pick = document.getElementById('trigger-event-picker'), items = pick.querySelector('.pick-items'), style = getComputedStyle(pick), box = pick.getBoundingClientRect(), chips = document.getElementById('trigger-event-chips').getBoundingClientRect();
      return { line: pick.classList.contains('on-line'), flat: style.borderTopWidth === '0px' && style.boxShadow === 'none' && style.position !== 'absolute', columns: getComputedStyle(items).gridTemplateColumns.split(' ').length, under: box.top >= chips.bottom - 4, high: Math.round(box.height), on: (pick.querySelector('.pick-item.is-on') || { dataset: {} }).dataset.id }; });
    check(looks.line && looks.flat && looks.columns === 2 && looks.under && looks.high <= 460 && looks.on === 'join', 'picker: it stands on the line of the page as the search for an action does: flat, two columns, the chosen one marked', JSON.stringify(looks));
    check(await gp.locator('#trigger-event-schedule').isEnabled(), 'picker: while the only event is being replaced, no event is locked out');
    await gp.keyboard.press('Escape');
    check(await gp.locator('#trigger-event-picker').count() === 0 && await gp.evaluate(() => document.activeElement && document.activeElement.classList.contains('event-chip-pick')),
      'picker: Esc closes the list and returns to the chip');
    await swap('join', 'first_join');
    check(await gp.locator('#trigger-event-picker').isHidden() && (await gp.locator('#trigger-event-chips .event-chip').evaluateAll(c => c.map(x => x.dataset.event))).join() === 'first_join',
      'picker: picking another event swaps the chip and closes the list');
    await gp.waitForTimeout(1500);
    check(await gp.locator('#trigger-event-picker').isHidden() && await gp.locator('#trigger-event-chips .event-chip[data-event="first_join"]').count() === 1, 'picker: the swap is saved and the list stays closed');
    await swap('first_join', 'join');
    await gp.waitForTimeout(1500);
    await gp.waitForSelector('#trigger-event-chips .event-chip[data-event="join"]');

    // M37: the blank event stands alone and needs a condition; swapped in and out again through its chip. It gets one here:
    // what the condition editor's checks above added went with the draft they threw away.
    const itsConditions = gp.locator('#trigger-settings details.trigger-settings-advanced[data-flow-group="Only when"]');
    await itsConditions.evaluate(d => { bringOutPartOf(d); d.open = true; });
    await gp.locator('#trigger-field-conditions .way-add:has-text("Condition")').first().click();
    await pickIn(gp, '#trigger-field-conditions', 'server:yes');
    const nextUp = await gp.evaluate(() => document.activeElement.id);
    check(/^condition-conditions-\d+-value$/.test(nextUp), 'a condition that was picked is there, and its value is next', nextUp);
    // the second time the search shows what it says turned round to who looks for that, and picking it changes only that
    await gp.locator('#trigger-field-conditions [id$="-kind-control"]').last().click();
    await gp.fill('#trigger-field-conditions .pick-input', 'not on server');
    const turned = await gp.locator('#trigger-field-conditions .pick-item').first().getAttribute('data-id');
    await gp.keyboard.press('Enter');
    check(turned === 'server:no' && await gp.locator('#trigger-field-conditions select.trigger-condition-type').last().inputValue() === 'server:no', 'the search finds a condition turned round too', String(turned));
    await gp.locator('#trigger-field-conditions .trigger-condition-tools > .gate-turn.is-on').last().click();
    check(await gp.locator('#trigger-field-conditions select.trigger-condition-type').last().inputValue() === 'server:yes', 'and "− not" beside it turns it back');
    await gp.waitForTimeout(900);
    await gp.locator('#trigger-event-chips .event-chip[data-event="join"] .event-chip-pick').click();
    await gp.fill('#trigger-event-picker .pick-input', 'blank');
    const blankRows = await gp.locator('#trigger-event-picker .pick-item').evaluateAll(rows => rows.map(r => r.dataset.id));
    check(blankRows.join() === 'conditions_met', 'M37: searching "blank" finds the blank event', blankRows.join(','));
    await gp.keyboard.press('Enter');
    await gp.waitForTimeout(1500);
    await gp.waitForSelector('#trigger-event-chips .event-chip[data-event="conditions_met"]');
    const blank = await gp.evaluate(() => {
      const only = Array.from(document.querySelectorAll('#detail details.trigger-settings-advanced')).find(d => d.getAttribute('data-flow-group') === 'Only when');
      const boxes = Array.from(document.querySelectorAll('#trigger-events input[type=checkbox]'));
      return { note: document.getElementById('trigger-events-any').innerText, open: only.open, title: only.querySelector('summary').innerText, says: only.querySelector('.trigger-condition-summary').innerText,
        offered: Array.from(document.querySelectorAll('#part-adds > button')).map(b => b.innerText.trim()), // what holds nothing yet is a word to press
        free: boxes.filter(b => !b.disabled).map(b => b.value), groups: Array.from(document.querySelectorAll('#detail [data-flow-group]')).filter(g => g.offsetParent).map(g => g.getAttribute('data-flow-group')) };
    });
    check(/become true/.test(blank.note) && blank.open && !/optional/i.test(blank.title), 'M37: with the blank event a note says when it runs, and Only when is open and not optional', JSON.stringify(blank));
    check(/^Runs only if /.test(blank.says), 'M37: the condition it already had stays and is summed up as before', blank.says);
    check(blank.free.join() === 'conditions_met' && await gp.locator('#trigger-events-toggle').isHidden(), 'M37: every other event is locked beside it, and "Add event" is not offered', blank.free.join(','));
    const has = blank.groups.concat(blank.offered);
    check(has.indexOf('Timing') < 0 && has.indexOf('Event details') < 0 && has.indexOf('Per-player limits') >= 0, 'M37: it has the per-player limits, no event details and no timing', has.join(','));
    await swap('conditions_met', 'join');
    await gp.waitForTimeout(1500);
    await gp.waitForSelector('#trigger-event-chips .event-chip[data-event="join"]');

    await gp.click('#trigger-events-toggle');
    check(await inSearch(), 'M17g B: "Add event" opens the search and puts the cursor in it');
    const families = await gp.locator('#trigger-event-picker .pick-group').allInnerTexts();
    check(families.join() === 'Often used,Joining and leaving,While playing,The network,Other ways,From other plugins', 'M17g B: the events stand in groups by what happens, those that stand alone in one together', families.join(' | '));
    await gp.fill('#trigger-event-picker .pick-input', 'kick');
    const visibleRows = await gp.locator('#trigger-event-picker .pick-item').evaluateAll(rows => rows.map(r => r.dataset.id));
    check(visibleRows[0] === 'kicked' && visibleRows.length < 8, 'M17g B: searching "kick" finds the kicked event first', visibleRows.join(','));
    const kickedDesc = await gp.locator('#trigger-event-picker .pick-item[data-id="kicked"] .pick-say').innerText();
    check(kickedDesc && !/%kicked_from%/.test(kickedDesc), 'M17g F: a row shows one short sentence', kickedDesc);
    await gp.fill('#trigger-event-picker .pick-input', 'zzzz');
    check(await gp.locator('#trigger-event-picker .pick-none').isVisible(), 'M17g B: a search with no match says so');
    // one that cannot be combined with the choice stands there with the reason, and is not to be picked
    await gp.fill('#trigger-event-picker .pick-input', 'schedule');
    const lockedRow = gp.locator('#trigger-event-picker .pick-item[data-id="schedule"]'), why = await lockedRow.locator('.pick-say').innerText();
    await lockedRow.click({ force: true }); await gp.keyboard.press('Enter');
    check(await lockedRow.getAttribute('aria-disabled') === 'true' && /once for the whole proxy/i.test(why) && await gp.locator('#trigger-event-schedule').isDisabled() && !(await gp.locator('#trigger-event-schedule').isChecked()) && await inSearch(),
      'M17g C: an event that cannot be combined with the choice says why, and picking it does nothing', why);
    await gp.fill('#trigger-event-picker .pick-input', '');
    await gp.locator('#trigger-event-picker .pick-group').nth(1).click();
    const axeOpen = async () => { if (!axeSource) return []; await gp.evaluate(axeSource); return gp.evaluate(async () => (await axe.run(document, { runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa'] } })).violations.map(v => v.id + ': ' + v.nodes.slice(0, 4).map(n => n.target.join(' ') + ' ' + (n.any[0] && n.any[0].message || '')).join(' ;; '))); };
    const found = await axeOpen();
    check(found.length === 0, 'M17g: no accessibility violations with the search for an event open' + (axeSource ? '' : ' (axe-core not installed, skipped)'), found.join(' | '));

    await pickIn(gp, '#trigger-event-picker', 'first_join');
    await gp.waitForTimeout(150);
    check(await gp.locator('#trigger-events-any').isVisible() && /any of these/.test(await gp.locator('#trigger-events-any').innerText()), 'M17g H: two events say the trigger runs on any of them');
    check(await gp.locator('#trigger-events-moment').isVisible() && /same moment/.test(await gp.locator('#trigger-events-moment').innerText()), 'M17g H: join with first_join warns right there');
    check(await gp.locator('#trigger-event-chips .event-chip-remove').first().isVisible(), 'M17g A: with two events each chip can remove its event');
    await gp.locator('#trigger-event-chips .event-chip[data-event="first_join"] .event-chip-remove').click();
    await gp.waitForTimeout(150);
    check(!(await gp.locator('#trigger-event-first_join').isChecked()) && await gp.locator('#trigger-events-moment').isHidden(), 'M17g A: the chip\'s × removes the event');
    await gp.waitForTimeout(900);

    // follow-up: the search is never unsaved text; a recovered event tick is applied
    await gp.click('#trigger-events-toggle');
    await gp.fill('#trigger-event-picker .pick-input', 'kick');
    check(await gp.locator('#trigger-event-picker .pick-input').getAttribute('data-unsaved-input') === null
          && await gp.evaluate(() => !collectDirtyInputs().hosts['trigger-settings']), 'M17g: text in the search for an event is not unsaved input and is never offered for recovery');
    await gp.keyboard.press('Escape'); await gp.keyboard.press('Escape');
    const restored = await gp.evaluate(() => {
      const box = document.getElementById('trigger-event-first_join');
      return applyRecoveredItem({ host: 'trigger-settings', id: box.id, v: true, b: baselineToken(box) }, null);
    });
    await gp.waitForTimeout(200);
    check(restored === 'ok' && await gp.locator('#trigger-event-chips .event-chip[data-event="first_join"]').count() === 1,
      'M17g: Restore of an event tick shows it as a chip at once, with the list folded');
    await gp.waitForTimeout(1500);
    await gp.locator('#trigger-event-chips .event-chip[data-event="first_join"] .event-chip-remove').click();
    await gp.waitForTimeout(1500);
    await gp.click('#trigger-events-toggle');

    // follow-up: a setting only one of the chosen events reads says so; many chips stay compact
    await pickIn(gp, '#trigger-event-picker', 'server_switch');
    await gp.waitForTimeout(1500);
    await gp.waitForSelector('#trigger-field-from');
    // the tick was recorded for recovery before the save made it the baseline; that stale copy must not come back as a banner
    check(await gp.locator('#recovery-banner').count() === 0 && !/Unsaved text from before the reload/.test(await gp.evaluate(() => document.body.innerText))
      && await gp.evaluate(() => document.querySelectorAll('[data-unsaved-input=true]').length === 0),
      'adding an event does not offer a recovery banner for a tick that was saved');
    const scopeNote = gp.locator('.trigger-settings-group:has(#trigger-field-from) .event-scope-note:not(.hidden)');
    check(await scopeNote.isVisible() && /^Applies to: A player changes server\. Not used by: A player joins\.$/.test((await scopeNote.innerText()).trim()),
      'M17g: From/To say they only apply to the server switch, and that the join ignores them', await scopeNote.count() ? await scopeNote.innerText() : 'none');
    check(await gp.locator('#trigger-event-chips.event-chips-many').count() === 1 && await gp.locator('#trigger-event-chips .event-chip .event-card-id').first().isHidden(),
      'M17g: with several events the chips drop the id and the Wiki link (shown on hover)');
    const chipRows = await gp.evaluate(() => { const tops = new Set(Array.from(document.querySelectorAll('#trigger-event-chips .event-chip')).map(c => Math.round(c.getBoundingClientRect().top))); return tops.size; });
    check(chipRows === 1, 'M17g: two chosen events fit on one row', String(chipRows));

    // follow-up: Review changes opened while the Wiki is shown replaces the Wiki instead of sharing the screen with it
    await gp.click('#help-tab');
    await gp.waitForSelector('#help-host:not(.hidden)');
    await gp.locator('#draft-panel .draft-review-toggle').click();
    await gp.waitForSelector('#review-host:not(.hidden) h2');
    check(await gp.locator('#help-host').isHidden() && await gp.locator('#help-tab.active').count() === 0, 'M17g: Review changes from the Wiki closes the Wiki first');
    await gp.locator('#draft-panel button[aria-label="Discard"]').click();
    const confirmDiscard = gp.locator('.confirm-dialog button:has-text("Discard"), dialog button:has-text("Discard")');
    if (await confirmDiscard.count()) await confirmDiscard.first().click();
    await gp.waitForTimeout(500);

    await toList(gp);
    await gp.locator('#list').getByText('on-command', { exact: true }).first().click();
    await gp.waitForSelector('#trigger-event-chips .event-chip[data-event="command"]');
    const values = await gp.locator('#trigger-event-values code').allInnerTexts();
    check(values.join(' ') === '%command% %command_args%', 'M17g E: the values the chosen event fills are listed', values.join(' '));
    const spots = await gp.evaluate(() => {
      const top = sel => { const n = document.querySelector(sel); return n ? n.getBoundingClientRect().top : -1; };
      return { chips: top('#trigger-event-chips'), commands: top('#trigger-field-commands'), limits: top('#part-adds') };
    });
    check(spots.chips >= 0 && spots.commands > spots.chips && spots.commands < spots.limits && spots.commands - spots.chips < 260,
      "M17g D: the event's own settings sit right under its chip, before the limits", JSON.stringify(spots));
    const limits = gp.locator('details[data-flow-group="Per-player limits"]');
    check(await limits.count() === 1 && !await limits.isVisible() && await gp.locator('#part-adds .way-add', { hasText: 'Per-player limits' }).count() === 1,
      'M17g: Per-player limits is optional, and a word to press while the trigger has no limit');
    await gp.locator('#part-adds .way-add', { hasText: 'Per-player limits' }).click();
    await gp.waitForSelector('#trigger-field-max_times', { state: 'visible', timeout: 5000 }).catch(() => {});
    check(await gp.locator('#trigger-field-max_times').isVisible(), 'M17g: Per-player limits opens on demand');
    // a set limit is listed on the limits' own summary, and only there
    await gp.fill('#trigger-field-cooldown', '10s');
    await gp.locator('#trigger-field-cooldown').press('Tab');
    await gp.waitForTimeout(1500);
    const limitsSummary = await gp.locator('details[data-flow-group="Per-player limits"] > summary').innerText();
    const onlyWhenSummary = await gp.locator('details[data-flow-group="Only when"] > summary').innerText();
    check(/Cooldown: 10s/.test(limitsSummary) && !/Cooldown/.test(onlyWhenSummary),
      'M17g: a group\'s summary lists only its own settings (the cooldown is not shown on Only when)', limitsSummary + ' | ' + onlyWhenSummary);
    await gp.fill('#trigger-field-cooldown', '');
    await gp.locator('#trigger-field-cooldown').press('Tab');
    await gp.waitForTimeout(1500);
    const example = await gp.locator('#trigger-field-max_times').getAttribute('placeholder');
    check(example === 'e.g. 3', 'M17g G: an empty limit reads "e.g. 3", not as a value', String(example));

    await gp.setViewportSize({ width: 390, height: 844 });
    await gp.click('#trigger-events-toggle');
    await gp.waitForTimeout(200);
    const overflow = await gp.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    const searchBox = await gp.locator('#trigger-event-picker').boundingBox(), columns = await gp.evaluate(() => getComputedStyle(document.querySelector('#trigger-event-picker .pick-items')).gridTemplateColumns.split(' ').length);
    check(overflow <= 0 && searchBox && searchBox.x >= 0 && searchBox.x + searchBox.width <= 390 && columns === 1, 'M17g: on a phone the open search fits the screen, in one column', 'overflow ' + overflow);
    // M37: a trigger without any condition, whose Only when was folded away by hand before the blank event was picked
    await gp.setViewportSize({ width: 1280, height: 900 });
    await toList(gp);
    await gp.locator('#list').getByText('after-welcome', { exact: true }).first().click();
    await gp.waitForSelector('#trigger-event-chips .event-chip[data-event="chain"]');
    const onlyWhen = gp.locator('details[data-flow-group="Only when"]');
    await gp.locator('#part-adds .way-add', { hasText: 'Only when' }).click();
    await onlyWhen.locator('> summary').click();
    await swap('chain', 'conditions_met');
    // the changes to on-join are still a draft: this definition asks for it first
    await gp.locator('.draft-switch-dialog button', { hasText: 'Discard and continue' }).click({ timeout: 8000 });
    await gp.waitForSelector('#trigger-event-chips .event-chip[data-event="conditions_met"]');
    await gp.waitForTimeout(1500);
    const needed = await gp.locator('#trigger-field-conditions .trigger-condition-summary').textContent();
    check(await onlyWhen.evaluate(d => d.open) && /needs at least one/.test(needed), 'M37: without a condition, Only when opens even if it was folded, and says one is needed', needed);
    await swap('conditions_met', 'chain');
    await gp.waitForTimeout(1500);
    await gctx.close();
  }

  // ---- M36c: the draft bar's one button says what it will do; M36: an empty Links tab says why it is empty ----
  if (mine()) {
    const mctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const mp = await mctx.newPage();
    mp.on('pageerror', e => errors.push(String(e)));
    await mp.goto(base + '/dev-login' + COMMANDS);
    await mp.waitForSelector('#workspace:not(.hidden)');
    await mp.click('.tab[data-kind="commands"]');
    const stage = async (def, path, body) => {
      await mp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}).then(() => { state.draft = null; return loadSession(); }));
      await mp.evaluate(([d, pth, b]) => rawApi('/api/commands/' + d + '/' + pth, { method: 'POST', body: b }).catch(() => null), [def, path, body]);
      await mp.evaluate(() => loadSession());
      await toList(mp);
      await mp.locator('#list .row-name', { hasText: new RegExp('^' + def + '$') }).first().click();
      await mp.waitForFunction(() => currentDraftStatus() !== null, null, { timeout: 6000 }).catch(() => {});
      return mp.evaluate(() => {
        const save = document.querySelector('#draft-panel .draft-save');
        const note = document.querySelector('#draft-panel .draft-note');
        return { title: document.querySelector('#draft-panel .draft-title').textContent, save: save.textContent, disabled: save.disabled, note: note ? note.textContent : '' };
      });
    };
    const plain = await stage('welcome_back', 'actions', { op: 'add', type: 'delay', fields: { delay: '3s' } });
    check(plain.title === '1 unsaved change' && plain.save === 'Save' && !plain.disabled && plain.note === '',
      'M36c: the draft bar counts the changes and offers Save when the change can be written from the page', JSON.stringify(plain));
    const viaConsole = await stage('welcome', 'actions', { op: 'add', type: 'delay', fields: { delay: '3s' } });
    check(viaConsole.save === 'Get the console code' && !viaConsole.disabled && /code in the console/.test(viaConsole.note),
      'M36c: when the plugin will ask for a console code, the bar says so and its button is Get the console code', JSON.stringify(viaConsole));
    const broken = await stage('spawn', 'field', { field: 'server', value: '' });
    check(broken.disabled && broken.note === 'Fix 1 problem first',
      'M36c: a draft with errors disables the button and says how many problems to fix first', JSON.stringify(broken));
    await mp.click('#draft-panel .draft-note.warn');
    await mp.waitForSelector('#draft-diff-panel.open #review-host:not(.hidden) .validation', { timeout: 6000 }).catch(() => {});
    check(await mp.locator('#draft-diff-panel.open #review-host .validation').count() === 1, 'M36c: the problem count opens the review with the list of problems');
    await mp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}).then(() => { state.draft = null; return loadSession(); }));

    await toList(mp);
    await mp.locator('#list .row-name', { hasText: /^messageself$/ }).first().click();
    await mp.waitForSelector('#detail h2:has-text("messageself")');
    await mp.click('#detail-tab-links');
    await mp.waitForSelector('#links-out', { timeout: 6000 }).catch(() => {});
    check(/^\/messageself this command \u00B7 off What it starts Nothing follows\. Start a trigger/.test((await mp.locator('#links-host').innerText().catch(() => '')).replace(/\s+/g, ' ')), 'M36: a command that links to nothing says so on the Links tab instead of showing an empty tab');
    await mp.click('#links-add');
    check(await mp.locator('#detail-tab-does').getAttribute('aria-selected') === 'true', 'M36: its button opens What it does');

    // M36: each kind remembers its own selection; a definition named like its file still shows "file / name"
    await mp.click('.tab[data-kind="triggers"]');
    await mp.waitForSelector('.tab.active[data-kind="triggers"]');
    await mp.click('.tab[data-kind="commands"]');
    await mp.waitForSelector('#detail h2:has-text("messageself")', { timeout: 6000 }).catch(() => {});
    check(await mp.locator('#detail h2:has-text("messageself")').count() === 1 && await mp.locator('#list .row.selected .row-name', { hasText: /^messageself$/ }).count() === 1,
      'M36: the command chosen before going to Triggers is still chosen on coming back');
    // under the list: how many there are, or how many a search finds
    await toList(mp);
    const total = await mp.locator('#count').innerText(), rows = await mp.locator('#list .row-name').count();
    await mp.fill('#query', 'broadcast');
    await mp.waitForFunction(() => / results?$/.test(document.getElementById('count').textContent));
    const hits = await mp.locator('#count').innerText(), found = await mp.locator('#list .row-name').count();
    await mp.fill('#query', '');
    await mp.waitForFunction(words => document.getElementById('count').textContent === words, total);
    check(total === rows + ' commands' && hits === found + (found === 1 ? ' result' : ' results') && found > 0 && found < rows, 'the list says how many commands there are, and how many a search finds', total + ', ' + hits);

    // M36: Only when is one builder of sentences: "If", then the list's "and" / "or", which switches with a click; a group
    // is a block titled in words, and the sentence under the rows follows every change
    // (an earlier section leaves a trigger draft in the mock's store: drop both kinds first, so no switch question opens)
    await mp.evaluate(async () => {
      const shown = state.kind;
      for (const kind of ['commands', 'triggers']) { state.kind = kind; await rawApi('/api/draft/discard', { method: 'POST', body: {} }).catch(() => null); }
      state.kind = shown;
      return loadSession();
    });
    await mp.click('.tab[data-kind="triggers"]');
    await toList(mp);
    await mp.locator('#list .row-name', { hasText: /^lobby-greeting$/ }).first().click();
    await mp.waitForSelector('#detail h2:has-text("lobby-greeting")');
    await mp.evaluate(() => document.querySelectorAll('#trigger-settings details.trigger-settings-advanced').forEach(d => { d.open = true; }));
    const cond = '#trigger-field-conditions';
    const builder = await mp.evaluate(c => {
      const root = document.querySelector(c);
      const rows = Array.from(root.querySelectorAll('.trigger-condition-list.is-root > .trigger-condition-node'));
      return {
        joins: rows.map(r => r.querySelector(':scope > .trigger-condition-join').textContent),
        group: (root.querySelector('.trigger-condition-group .logic-gate') || { dataset: {} }).dataset.kind,
        said: root.querySelectorAll('button.trigger-condition-join').length,
        inner: Array.from(root.querySelectorAll('.trigger-condition-list.nested > .trigger-condition-node > .trigger-condition-join')).map(j => j.textContent),
        modeSwitch: root.querySelectorAll('.trigger-condition-match, .add-link.subtle').length,
        summaryLast: root.querySelector('.gate-level ~ .gate-out > .trigger-condition-summary') !== null
      };
    }, cond);
    check(JSON.stringify(builder.joins) === '["If the player","and"]' && builder.group === 'any' && JSON.stringify(builder.inner) === '["","or"]' && builder.modeSwitch === 0 && builder.said === 0 && builder.summaryLast,
      'M43: conditions are inputs of a circuit: a gate for the list, one for the group, and the words between them for who listens', JSON.stringify(builder));
    // the line of the page goes through every condition, the gates and the lamp, on to what is done
    const drawn = await mp.evaluate(c => {
      const root = document.querySelector(c), box = root.getBoundingClientRect(), circuit = root._circuit, middle = (node) => { const r = node.getBoundingClientRect(); return r.top + r.height / 2; };
      const rows = Array.from(root.querySelectorAll('.trigger-condition-type')).map(s => middle(s.closest('.select-control'))), stops = Array.from(root.querySelectorAll('.gate-sheet .gate-ring, .gate-sheet path.gate-not')).map(middle);
      // what is turned round has the sign of a NOT in its block, before words that say no themselves, and the line goes on up to it
      const turned = Array.from(root.querySelectorAll('.not-sign + .select-control')).map(s => { const block = s.parentNode.getBoundingClientRect(), y = middle(s), sign = Array.from(root.querySelectorAll('.gate-sheet path.gate-not')).map(n => n.getBoundingClientRect()).find(r => Math.abs(r.top + r.height / 2 - y) <= 1) || { left: 0, right: 0 };
        const tap = circuit.taps.map(p => [Math.abs(p[0] / devicePixelRatio + box.top - y), p[1] / devicePixelRatio + box.left]).sort((a, b) => a[0] - b[0])[0][1];
        return sign.left > block.left + 2 && sign.right < s.getBoundingClientRect().left && Math.abs(sign.left - tap) <= 2 && / not /.test(' ' + s.querySelector('select').selectedOptions[0].textContent + ' '); });
      const lane = (document.querySelector('#stages > .wire').getBoundingClientRect(), circuit.x / devicePixelRatio + box.left), lamp = root.querySelector('.gate-lamp').getBoundingClientRect();
      return { turned: turned.join(), joined: root.classList.contains('is-joined'), wires: circuit && circuit.wires.length, rows: rows.length, off: rows.map(y => Math.round(Math.min(...stops.map(s => Math.abs(s - y))))), lamp: Math.round(lamp.left + lamp.width / 2 - lane), taps: circuit && circuit.taps.length, shapes: root.querySelectorAll('.gate-sheet .gate-shape').length,
        names: Array.from(root.querySelectorAll('.logic-gate')).map(g => { const w = g.querySelector('.gate-name').getBoundingClientRect(), r = g.getBoundingClientRect(); return w.left >= r.left && w.right <= r.right && w.top >= r.top && w.bottom <= r.bottom; }) };
    }, cond);
    // and every other one a ring there: inside its block, before its words, with the line going on up to it; the words of all stand in one line
    const rings = await mp.evaluate(c => {
      const root = document.querySelector(c), box = root.getBoundingClientRect(), stops = Array.from(root.querySelectorAll('.gate-sheet .gate-ring')).map(n => n.getBoundingClientRect());
      return { says: Array.from(root.querySelectorAll('.line-stop:not(.not-sign) + .select-control')).map(s => { const block = s.parentNode.getBoundingClientRect(), words = s.getBoundingClientRect(), y = words.top + words.height / 2, ring = stops.find(r => Math.abs(r.top + r.height / 2 - y) <= 1) || { left: 0, right: 0 };
        const tap = root._circuit.taps.map(p => [Math.abs(p[0] / devicePixelRatio + box.top - y), p[1] / devicePixelRatio + box.left]).sort((a, b) => a[0] - b[0])[0][1];
        return ring.left > block.left + 2 && ring.right < words.left && Math.abs(ring.left - tap) <= 2; }), lefts: new Set(Array.from(root.querySelectorAll('.line-stop + .select-control')).map(s => Math.round(s.getBoundingClientRect().left))).size };
    }, cond);
    check(rings.says.length === 2 && rings.says.every(Boolean) && rings.lefts === 1, 'M43: the ring of a condition is inside its block, as the sign of a NOT is, and the words stay in one line', JSON.stringify(rings));
    check(drawn.turned === 'true', 'M43: a condition that is turned round has the sign of a NOT inside its block, where the line comes in, and its words say no', JSON.stringify(drawn));
    check(drawn.joined && drawn.wires >= 4 && drawn.taps === 3 && drawn.rows === 3 && drawn.off.every(d => d <= 1) && Math.abs(drawn.lamp) <= 1 && drawn.shapes === 2 && drawn.names.every(Boolean),
      'M43: the line of the page runs through the circuit, with a stop at every condition and the lamp on it, and each gate holds its name', JSON.stringify(drawn));
    // folded away, nothing of the circuit is left on the page, and it is there again when it is opened
    const wayOf = () => mp.evaluate(() => Array.from(document.querySelectorAll('#stages > .wire path')).map(p => p.getAttribute('d')).join(' '));
    const fold = (open) => mp.evaluate(async ([c, open]) => {
      const part = document.querySelector(c).closest('details'); part.querySelector('summary').click();
      await new Promise(done => setTimeout(done, 500)); return part.open === open;
    }, [cond, open]);
    const farRight = () => mp.evaluate(() => { // how far to the right the line of the page goes beside what follows the conditions
      const part = document.querySelector('#stages > .wire'), box = part.getBoundingClientRect(), scale = box.width / (part.viewBox.baseVal.width || box.width);
      return Math.max(...Array.from(part.querySelectorAll('path')).filter(p => p.getAttribute('d')).map(p => p.getBBox()).map(b => (b.x + b.width) * scale));
    });
    const wayBefore = await wayOf(), farBefore = await farRight(), folded = await fold(false), farFolded = await farRight(), unfolded = await fold(true);
    check(folded && unfolded && farBefore > 300 && farFolded < 200 && await wayOf() === wayBefore, 'M43: folded away the conditions leave nothing of their circuit on the page, and it comes back as it was', JSON.stringify([folded, unfolded, farBefore, farFolded]));
    const value = () => mp.evaluate(c => JSON.stringify(document.querySelector(c)._conditionValue), cond);
    const gate = (at) => mp.locator('#condition-conditions-' + at + 'gate'), kind = (at) => gate(at).evaluate(b => b.parentNode.dataset.kind);
    const turn = async (at, to) => { await gate(at).click(); await mp.click('#condition-conditions-' + at + 'gate-' + to); };
    // that it can be another gate is seen: an arrow, and a menu that says what each of them does
    await gate('').click();
    const choice = await mp.evaluate(() => Array.from(document.querySelectorAll('#condition-conditions-gate-list [role^="menuitem"]')).map(i => [i.id.split('-').pop(), i.getAttribute('aria-checked'), i.querySelector('small').textContent.length > 8].join()).join(' '));
    check(choice === 'all,true,true any,false,true xor,false,true' && await gate('').locator('.gate-caret').isVisible(), 'M43: a gate shows that it can be chosen, and its menu says what each kind does', choice);
    await mp.keyboard.press('Escape');
    check(await mp.evaluate(() => document.activeElement.id) === 'condition-conditions-gate' && await mp.locator('#condition-conditions-gate-list').count() === 0, 'M43: Esc closes the menu of the gate and goes back to it');
    await turn('', 'any');
    await mp.waitForFunction(c => document.querySelectorAll(c + ' .is-root > .trigger-condition-node > .trigger-condition-join')[1].textContent === 'or', cond, { timeout: 4000 }).catch(() => {});
    const ored = await mp.locator(cond + ' .trigger-condition-summary').innerText();
    check(/\) or has a name not matching/.test(ored), 'M43: the last gate as OR makes the whole list alternatives, and the sentence says so', ored);
    await turn('', 'xor');
    check(/^Runs only if exactly one of \(/.test(await mp.locator(cond + ' .trigger-condition-summary').innerText()) && /^\[\{"xor":\[/.test(await value()) && await kind('') === 'xor', 'M43: and as XOR exactly one of them', await value());
    check(await gate('').innerText() === 'XOR', 'M43: the gate has the name that logic gives it', await gate('').innerText());
    await mp.click('#condition-conditions-turn');
    check(/^\[\{"not":\[\{"xor":\[/.test(await value()) && await mp.innerText('#condition-conditions-turn') === '− not' && await mp.locator(cond + ' > .gate-level > .not-sign').count() === 1 && await mp.locator(cond + ' > .gate-level > .logic-gate').count() === 1, 'M43: the last gate can be turned round too', await value());
    await mp.click('#condition-conditions-turn');
    await turn('', 'all');
    await turn('0-', 'all');
    check(await kind('0-') === 'all' && await kind('') === 'all', 'M43: the gate of a group is its own');
    await turn('0-', 'any');
    // what comes out of a group can be turned round, and back
    const before = await value();
    await mp.click('#condition-conditions-0-turn');
    check(/^\[\{"not":\[\{"any":/.test(await value()) && await mp.locator('#condition-conditions-0-turn.is-on').count() === 1, 'M43: "+ not" beside the gate of a group turns it round', await value());
    await mp.click('#condition-conditions-0-turn');
    check(await value() === before, 'M43: and pressed again it is as before', await value());
    // an alternative is added at the condition it can stand in for
    await mp.click('#condition-conditions-1-other');
    await pickIn(mp, cond, 'first_join:yes');
    const both = JSON.parse(await value());
    check(both.length === 2 && both[1].any && both[1].any.length === 2 && both[1].any[1].first_join === true && await mp.evaluate(() => document.activeElement.id) === 'condition-conditions-1-1-kind-control',
      'M43: "+ or" beside a condition puts the two together, and goes on there', await value());
    await mp.click('#condition-conditions-1-1-remove');
    const one = JSON.parse(await value());
    check(one.length === 2 && !one[1].any && await mp.evaluate(() => document.activeElement.id) === 'condition-conditions-1-remove', 'M43: what is left alone in a group needs no group', await value());
    await mp.click('#condition-conditions-0-remove');
    check(await mp.locator(cond + ' .logic-gate').count() === 0 && await mp.locator(cond + ' .gate-lamp').count() === 1, 'M43: one condition needs no gate, the line goes on to the lamp');
    await mp.click('#condition-conditions-0-other');
    await pickIn(mp, cond, 'first_join:yes');
    const pair = JSON.parse(await value());
    check(pair.length === 1 && pair[0].any.length === 2 && await mp.locator(cond + ' .trigger-condition-group').count() === 0 && await kind('') === 'any',
      'M43: "+ or" beside the only condition makes the list one of alternatives, without a group in it', await value());
    const dropDraft = async () => {
      await mp.waitForTimeout(900); // the builder saves 400ms after a change; let that land before discarding
      await mp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}).then(() => { state.draft = null; return loadSession(); }));
    };
    await dropDraft();
    // 1.16.0 had another word for XOR in the file: it is the same gate, and the word stays while something else is changed
    await mp.evaluate(() => api('/api/triggers/lobby-greeting/trigger', { method: 'POST', body: { op: 'field', field: 'conditions', value: [{ one: [{ server: 'lobby' }, { permission: 'vip.join' }, { not: [{ one: [{ server: 'hub' }, { first_join: true }] }] }] }] } }).then(() => loadSession()).then(() => refreshDetail()));
    await mp.waitForFunction(c => /^\[\{"one":/.test(JSON.stringify((document.querySelector(c) || {})._conditionValue)), cond, { timeout: 4000 }).catch(() => {});
    const sameGate = [await kind(''), await kind('2-'), await gate('2-').innerText()].join();
    for (const at of ['0-', '2-', '']) await mp.click('#condition-conditions-' + at + 'turn');
    const sameWord = await value();
    check(sameGate === 'xor,xor,XOR' && sameWord === '[{"not":[{"one":[{"not":[{"server":"lobby"}]},{"permission":"vip.join"},{"one":[{"server":"hub"},{"first_join":true}]}]}]}]',
      'M43: a gate that the file calls "one" is XOR, and keeps that word when something else is changed', sameGate + ' ' + sameWord);
    await turn('', 'any');
    await turn('', 'xor');
    check(/^\[\{"not":\[\{"xor":\[/.test(await value()), 'M43: chosen anew it is written xor', await value());
    await dropDraft();

    // M36: a draft of each kind. A trigger draft and a command draft live side by side; the bar shows the one of the tab
    // on screen and the other tab carries a dot; discarding one leaves the other
    const bar = () => mp.evaluate(() => {
      const panel = document.querySelector('#draft-panel');
      return { shown: !panel.classList.contains('hidden'), draft: state.draft && state.draft.name,
        dots: Array.from(document.querySelectorAll('.tab[data-kind] .tab-draft-dot')).map(d => d.closest('.tab').dataset.kind) };
    });
    await mp.evaluate(() => rawApi('/api/triggers/on-join/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }).catch(() => null).then(() => loadSession()));
    await mp.click('.tab[data-kind="commands"]');
    await mp.waitForSelector('.tab.active[data-kind="commands"]');
    await mp.evaluate(() => rawApi('/api/commands/welcome_back/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }).catch(() => null).then(() => loadSession()));
    await mp.waitForFunction(() => state.draftsByKind.commands && state.draftsByKind.triggers, null, { timeout: 4000 }).catch(() => {});
    const onCommands = await bar();
    check(onCommands.shown && onCommands.draft === 'welcome_back' && JSON.stringify(onCommands.dots) === '["triggers"]',
      'M36: a command draft opens beside a trigger draft without a question; the bar shows the command one and Triggers has a dot', JSON.stringify(onCommands));
    await mp.click('.tab[data-kind="triggers"]');
    await mp.waitForSelector('.tab.active[data-kind="triggers"]');
    const onTriggers = await bar();
    check(onTriggers.shown && onTriggers.draft === 'on-join' && JSON.stringify(onTriggers.dots) === '["commands"]',
      'M36: on Triggers the bar shows the trigger draft and Commands has the dot', JSON.stringify(onTriggers));
    await mp.click('#draft-panel .draft-discard');
    await mp.waitForSelector('#confirm-overlay-host .confirm-dialog .primary', { timeout: 3000 }).catch(() => {});
    const confirmDiscard = mp.locator('#confirm-overlay-host .confirm-dialog .primary').first();
    if (await confirmDiscard.isVisible().catch(() => false)) await confirmDiscard.click();
    await mp.waitForFunction(() => !state.draftsByKind.triggers, null, { timeout: 4000 }).catch(() => {});
    const afterDiscard = await mp.evaluate(() => ({ triggers: !!state.draftsByKind.triggers, commands: state.draftsByKind.commands && state.draftsByKind.commands.name }));
    await mp.evaluate(() => loadSession());
    const fromServer = await mp.evaluate(() => api('/api/session').then(b => ({ commands: b.drafts.commands && b.drafts.commands.name, triggers: b.drafts.triggers })));
    check(!afterDiscard.triggers && afterDiscard.commands === 'welcome_back' && fromServer.commands === 'welcome_back' && !fromServer.triggers,
      'M36: discarding the trigger draft leaves the command draft', JSON.stringify([afterDiscard, fromServer]));
    await mp.click('.tab[data-kind="commands"]');
    await mp.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }).catch(() => {}).then(() => { state.draft = null; return loadSession(); }));
    await mctx.close();
  }

  // ---- M36d: on a phone the list and the open definition are two screens ----
  // Up to 820px a definition opens over the list; the bar at its top ("< Commands") goes back to the list where it was
  // scrolled, the browser's Back does the same, and an action row folds move, copy and remove into one menu.
  if (mine()) {
    const pctx = await browser.newContext({ viewport: { width: 390, height: 760 }, deviceScaleFactor: 1, reducedMotion: 'reduce', hasTouch: true, isMobile: true });
    const pp = await pctx.newPage();
    pp.on('pageerror', e => errors.push(String(e)));
    await pp.goto(base + '/dev-login' + COMMANDS);
    await pp.waitForSelector('#workspace:not(.hidden)');
    await pp.evaluate(async () => {
      const shown = state.kind;
      for (const kind of ['commands', 'triggers']) { state.kind = kind; await rawApi('/api/draft/discard', { method: 'POST', body: {} }).catch(() => null); }
      state.kind = shown;
      return loadSession();
    });
    const screen = () => pp.evaluate(() => ({
      list: getComputedStyle(document.querySelector('.explorer-pane')).display !== 'none',
      detail: getComputedStyle(document.getElementById('detail')).display !== 'none',
      back: getComputedStyle(document.getElementById('detail-back')).display !== 'none',
      label: document.getElementById('detail-back').getAttribute('aria-label'),
      topBack: getComputedStyle(document.getElementById('nav-back')).display !== 'none',
      y: Math.round(scrollY), wide: document.documentElement.scrollWidth > innerWidth
    }));
    const first = await screen();
    check(first.list && !first.detail && !first.back, 'M36d: on a phone the list is a screen of its own, with no empty detail under it', JSON.stringify(first));
    await pp.evaluate(() => scrollTo(0, 300));
    await pp.waitForTimeout(400);
    const listY = await pp.evaluate(() => Math.round(scrollY));
    await pp.locator('#list .row-name', { hasText: /^welcomedemo$/ }).first().tap();
    await pp.waitForSelector('#detail h2:has-text("welcomedemo")');
    await pp.waitForTimeout(400);
    const opened = await screen();
    check(!opened.list && opened.detail && opened.back && opened.label === 'Back to Commands' && !opened.topBack && opened.y === 0 && !opened.wide,
      'M36d: a definition opens over the list, at its top, with one way back that says where it goes', JSON.stringify(opened));
    const rows = await pp.evaluate(() => Array.from(document.querySelectorAll('#detail .blocks > li.block.card')).slice(0, 3).map(li => ({
      tools: getComputedStyle(li.querySelector('.block-controls')).display !== 'none',
      menu: !!li.querySelector('.block-menu .action-menu-button') && getComputedStyle(li.querySelector('.block-menu')).display !== 'none',
      height: Math.round(li.getBoundingClientRect().height) })));
    check(rows.length === 3 && rows.every(r => !r.tools && r.menu && r.height <= 72), 'M36d: an action row keeps one menu instead of four buttons, and stays short', JSON.stringify(rows));
    await pp.tap('#action-menu-1');
    const items = await pp.locator('#action-menu-1-list [role=menuitem]').allInnerTexts();
    check(JSON.stringify(items) === '["Move down","Copy","Remove"]', 'M36d: the first action\'s menu offers what applies to it (no Move up)', JSON.stringify(items));
    await pp.keyboard.press('Escape');
    await pp.tap('#detail-back');
    await pp.waitForTimeout(800);
    const backed = await screen();
    check(backed.list && !backed.detail && Math.abs(backed.y - listY) <= 2, 'M36d: the bar goes back to the list where it was scrolled', JSON.stringify([backed, listY]));
    await pp.locator('#list .row-name', { hasText: /^alert$/ }).first().tap();
    await pp.waitForSelector('#detail h2:has-text("alert")');
    await pp.goBack();
    await pp.waitForTimeout(800);
    const browserBack = await screen();
    check(browserBack.list && !browserBack.detail, "M36d: the browser's Back from a definition returns to the list too", JSON.stringify(browserBack));
    await pp.evaluate(() => setLocale('vi'));
    await pp.waitForTimeout(400);
    await pp.locator('#list .row-name', { hasText: /^alert$/ }).first().tap();
    await pp.waitForSelector('#detail h2:has-text("alert")');
    check((await screen()).label === 'Quay lại Lệnh', 'M36d: in Vietnamese the bar names the list in Vietnamese', (await screen()).label);
    await pp.evaluate(() => setLocale('en'));
    await pctx.close();
  }

  // ---- M36e: dialogs hold the page, words instead of ids, links between kinds, the same tools on a phone ----
  if (mine()) {
    const ectx = await browser.newContext({ viewport: { width: 1280, height: 860 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    await ectx.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: base }).catch(() => {});
    const ep = await ectx.newPage();
    ep.setDefaultTimeout(8000);
    ep.on('pageerror', e => errors.push(String(e)));
    await ep.goto(base + '/dev-login' + COMMANDS);
    await ep.waitForSelector('#workspace:not(.hidden)');
    await ep.waitForSelector('#list .row-name');
    const clean = pg => pg.evaluate(async () => {
      const shown = state.kind;
      for (const kind of ['commands', 'triggers']) { state.kind = kind; await rawApi('/api/draft/discard', { method: 'POST', body: {} }).catch(() => null); }
      state.kind = shown;
      return loadSession();
    });
    const openIt = async (pg, kind, name) => {
      if (await pg.evaluate(k => state.kind !== k || state.backupsOpen || state.configsOpen || state.helpOpen || state.aboutOpen, kind)) { await pg.click('.tab[data-kind="' + kind + '"]'); await pg.waitForSelector('.tab.active[data-kind="' + kind + '"]'); }
      await toList(pg);
      await pg.locator('#list .row-name', { hasText: new RegExp('^' + name + '$') }).first().click();
      await pg.waitForSelector('#detail h2:has-text("' + name + '")');
      await pg.click('#detail-tab-does');
      await pg.waitForTimeout(250);
    };
    await clean(ep);
    await openIt(ep, 'commands', 'broadcast');
    await openIt(ep, 'commands', 'welcome'); // a screen lies behind, so the browser's Back has somewhere to go

    // Every dialog: the page behind it is inert, the page's own keys (/, Ctrl+S, F1, Ctrl+B) rest, and Back closes it as Escape does
    const opener = '#theme-toggle';
    const scenes = [
      ['a question', () => ep.evaluate(() => { showConfirmDialog({ title: 'One', message: 'Two', onConfirm() {} }); }), '.confirm-dialog'],
      ['Add', () => ep.evaluate(() => openAddDialog()), '.add-dialog'],
      ['Export', () => ep.evaluate(() => openExportDialog({ scope: 'all', kind: 'both' })), '.export-dialog'],
      ['Import', () => ep.evaluate(() => openImportDialog()), '#import-paste']
    ];
    const state1 = () => ep.evaluate(o => {
      const active = document.activeElement, dialog = active.closest('[aria-modal="true"]'), wiki = document.getElementById('wiki-float');
      return { inside: !!dialog, held: !!document.querySelector('main').closest('[inert]') && !!document.querySelector('.topbar').closest('[inert]'), live: !document.getElementById('toasts').closest('[inert]'),
        wiki: !!wiki && !wiki.classList.contains('hidden'), toasts: document.getElementById('toasts').textContent, folded: !!state.explorerCollapsed, dialogs: document.querySelectorAll('[aria-modal="true"]').length,
        back: active.matches(o), any: !!document.querySelector('body > [inert]'), hash: location.hash, depth: nav.depth };
    }, opener);
    for (const [name, show, ready] of scenes) {
      const before = await state1();
      const seen = [];
      for (const way of ['Back', 'Escape']) {
        await ep.focus(opener);
        await show();
        await ep.waitForSelector(ready);
        await ep.waitForTimeout(150);
        await ep.locator('[aria-modal="true"] button').last().focus();
        for (const key of ['/', 'Control+s', 'F1', 'Control+b']) await ep.keyboard.press(key);
        await ep.waitForTimeout(150);
        const open = await state1();
        if (way === 'Back') await ep.evaluate(() => history.back()); else await ep.keyboard.press('Escape');
        await ep.waitForTimeout(350);
        const shut = await state1();
        if (!(open.inside && open.held && open.live && !open.wiki && open.toasts === '' && open.folded === before.folded && open.dialogs === 1)) seen.push('open: ' + JSON.stringify(open));
        if (!(shut.dialogs === 0 && !shut.any && shut.back && shut.hash === before.hash && shut.depth === before.depth)) seen.push(way + ': ' + JSON.stringify(shut));
      }
      check(!seen.length, 'M36e: ' + name + ' holds the page behind it and its keys; Back and Escape both close it, with the screen and the focus where they were', seen.join(' || '));
    }
    await ep.evaluate(() => openExportDialog({ scope: 'all', kind: 'both' }));
    await ep.waitForSelector('.export-dialog');
    await ep.evaluate(() => { document.querySelector('.export-dialog').closest('.confirm-overlay').id = 'under-it'; });
    await ep.evaluate(() => { showConfirmDialog({ title: 'One', message: 'Two', onConfirm() {} }); });
    const layers = [await ep.evaluate(() => [!!document.getElementById('under-it').inert, !!document.querySelector('main').inert])];
    await ep.keyboard.press('Escape');
    layers.push(await ep.evaluate(() => [!!(document.getElementById('under-it') || { inert: true }).inert, !!document.querySelector('main').inert]));
    await ep.keyboard.press('Escape');
    layers.push(await ep.evaluate(() => [!!document.getElementById('under-it'), !!document.querySelector('main').inert]));
    check(JSON.stringify(layers) === '[[true,true],[false,true],[false,false]]', 'M36e: a question over a dialog holds that dialog too, and closing it gives the dialog back', JSON.stringify(layers));

    // A dialog's own answer ("Copied.") is above its backdrop, not dimmed under it
    await openIt(ep, 'commands', 'welcome');
    await ep.click('#definition-menu');
    await ep.locator('#definition-menu-list [role="menuitem"]', { hasText: 'Export' }).first().click();
    await ep.waitForSelector('#export-copy');
    await ep.click('#export-copy');
    await ep.waitForSelector('#toasts .toast');
    await ep.waitForTimeout(100);
    check(await ep.evaluate(() => { const r = document.querySelector('#toasts .toast').getBoundingClientRect(); const top = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2); return !!top && !!top.closest('#toasts'); }),
      'M36e: the message after Copy in the export dialog shows above the dialog');
    await ep.keyboard.press('Escape');
    await ep.evaluate(() => { document.getElementById('toasts').textContent = ''; });

    // A link to the other kind changes the draft bar with it, and Back brings the first one again
    await ep.evaluate(() => rawApi('/api/commands/welcome_back/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }).catch(() => null).then(() => loadSession()));
    await ep.waitForSelector('#draft-panel:not(.hidden)');
    const kindBar = () => ep.evaluate(() => ({ kind: state.kind, title: document.querySelector('#detail h2').textContent, bar: !document.getElementById('draft-panel').classList.contains('hidden'),
      dots: Array.from(document.querySelectorAll('.tab .tab-draft-dot')).map(d => d.closest('.tab').dataset.kind).join() }));
    await ep.click('#detail-tab-links');
    await ep.locator('#links-out .ln-name.is-way', { hasText: /^on-join$/ }).first().click();
    await ep.waitForSelector('#detail h2:has-text("on-join")');
    await ep.waitForTimeout(300);
    const overLink = await kindBar();
    await ep.evaluate(() => history.back());
    await ep.waitForSelector('#detail h2:has-text("welcome")');
    await ep.waitForTimeout(300);
    const backAgain = await kindBar();
    check(overLink.kind === 'triggers' && !overLink.bar && overLink.dots === 'commands' && backAgain.kind === 'commands' && backAgain.bar && backAgain.dots === '',
      'M36e: a link from a command to a trigger takes the command\'s draft bar off the screen, and Back puts it there again', JSON.stringify([overLink, backAgain]));
    await clean(ep);

    // One action form is open at a time, and none of its fields shares an id with the command's own form (a Sound or a
    // Console command action has the same field names as a command)
    await openIt(ep, 'commands', 'welcome');
    const doubled = [];
    const blocks = await ep.locator('#detail .blocks > li.block.card').count();
    for (let i = 0; i < blocks; i++) {
      const type = await ep.locator('#detail .blocks > li.block.card').nth(i).locator('.block-icon').first().evaluate(n => n.closest('[data-action-type]').dataset.actionType);
      await ep.locator('#detail .blocks > li.block.card').nth(i).locator('.block-open').click();
      await ep.waitForTimeout(120);
      const same = await ep.evaluate(() => { const seen = {}, twice = []; document.querySelectorAll('[id]').forEach(n => { if (seen[n.id]) twice.push(n.id); seen[n.id] = 1; }); return twice; });
      if (same.length) doubled.push(type + ': ' + same.join());
      await ep.locator('#detail .blocks > li.block.card').nth(i).locator('.block-open').click();
      await ep.waitForTimeout(80);
    }
    check(blocks >= 4 && !doubled.length, 'M36e: with any action of a command open, no two fields on the page share an id', blocks + ' actions; ' + doubled.join(' | '));

    // A text of several lines keeps them when another field of the same action is saved
    await ep.evaluate(() => rawApi('/api/commands/welcome/actions', { method: 'POST', body: { op: 'add', type: 'tablist', fields: { header: 'one\ntwo', footer: 'three' } } }).catch(() => null).then(r => { if (r && r.draft) state.draft = r.draft; return loadSession(); }).then(() => refreshDetail()));
    await ep.waitForSelector('#detail [data-action-type="tablist"]');
    await ep.waitForTimeout(300);
    await ep.locator('#detail .blocks > li.block.card:last-child .block-open').first().click();
    await ep.waitForSelector('#action-field-footer');
    const twoLines = await ep.evaluate(() => ({ tag: document.getElementById('action-field-header').tagName, value: document.getElementById('action-field-header').value }));
    await ep.fill('#action-field-footer', 'four');
    await ep.locator('#detail .action-submit').click();
    await ep.waitForTimeout(500);
    const stored = await ep.evaluate(() => rawApi('/api/commands/welcome').then(d => d.actions.filter(a => a.type === 'tablist').pop().fields));
    check(twoLines.tag === 'TEXTAREA' && twoLines.value === 'one\ntwo' && stored.header === 'one\ntwo' && stored.footer === 'four', 'M36e: a header of two lines is a two-line field, and stays two lines when only the footer is changed', JSON.stringify([twoLines, stored]));
    await clean(ep);

    // Yes / No fields are lists with words, and "Not set" where the file says nothing
    await openIt(ep, 'commands', 'reload_all');
    await ep.locator('#nested-subcommands .way > .way-head > .way-open').first().click();
    await ep.waitForSelector('#part-name');
    await ep.locator('[data-part-link="more"]').click();
    await ep.locator('[data-part-link="enabled"]').click();
    await ep.waitForSelector('#part-field-enabled', { state: 'attached' });
    const yesNo = await ep.evaluate(() => { const field = document.getElementById('part-field-enabled'); return { tag: field.tagName, options: Array.from(field.options || []).map(o => o.textContent), message: document.getElementById('part-field-message') ? document.getElementById('part-field-message').tagName : '' }; });
    check(yesNo.tag === 'SELECT' && yesNo.options.join() === 'Not set,Yes,No', 'M36e: a true/false field is a list of words, with "Not set" where the file says nothing', JSON.stringify(yesNo));

    // The texts of one row stand on one line, the code font beside the page's own font included
    const uneven = () => ep.evaluate(() => {
      const pen = document.createElement('canvas').getContext('2d'), bad = []; let rows = 0;
      const base = node => {
        const walk = document.createTreeWalker(node, NodeFilter.SHOW_TEXT); let text;
        while ((text = walk.nextNode())) {
          if (!text.data.trim()) continue;
          const style = getComputedStyle(text.parentElement), range = document.createRange(); range.selectNodeContents(text); const box = range.getClientRects()[0]; if (!box || !box.width) continue;
          pen.font = [style.fontStyle, style.fontWeight, style.fontSize, style.fontFamily].join(' ');
          return { y: box.top + Math.round(pen.measureText('x').fontBoundingBoxAscent), top: box.top, bottom: box.bottom };
        }
        return null;
      };
      document.querySelectorAll('.block-open, .dryrun-step, .ln-link > .ln-head, .inactive-row, .explorer-file-row, .draft-info').forEach(row => {
        const texts = Array.from(row.children).filter(c => c.getClientRects().length && !c.matches('.badge, .step, .ln-knot')).map(base).filter(Boolean); if (texts.length < 2) return; rows++;
        texts.slice(1).forEach((b, i) => { const a = texts[i]; if (Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top) > 4 && Math.abs(a.y - b.y) > 0.6) bad.push(row.className + ' ' + row.textContent.trim().slice(0, 40) + ' ' + (b.y - a.y).toFixed(1)); });
      });
      return { rows, bad };
    });
    const level = [];
    for (const [kind, name, tab] of [['commands', 'reload_all'], ['commands', 'maintenance'], ['commands', 'welcome', 'links'], ['commands', 'welcome', 'try'], ['triggers', 'on-join']]) {
      await openIt(ep, kind, name);
      if (tab) { await ep.click('#detail-tab-' + tab); await ep.waitForTimeout(300); }
      if (tab === 'try') { await ep.click('#dryrun-run'); await ep.waitForSelector('.dryrun-step'); }
      level.push(await uneven());
    }
    check(level.reduce((n, l) => n + l.rows, 0) > 40 && level.every(l => !l.bad.length), 'M36e: the texts of a row stand on one line, whatever their font', JSON.stringify(level.filter(l => l.bad.length || !l.rows)));

    // A trigger that only another one starts says who starts it, above its dry run
    await openIt(ep, 'triggers', 'after-welcome');
    await ep.click('#detail-tab-try');
    await ep.waitForSelector('#dryrun-callers:not([hidden])', { timeout: 5000 }).catch(() => {});
    const callers = await ep.locator('#dryrun-callers').innerText().catch(() => '');
    check(/^It only runs when something else starts it\./.test(callers) && /on-join/.test(callers), 'M36e: the dry run of a trigger that another one starts names it, with a way there', callers);

    // Links: opening another trigger while one is loading ends with the links of the one that is open
    await openIt(ep, 'triggers', 'on-join');
    await ep.click('#detail-tab-links');
    for (const name of ['after-welcome', 'on-first-join', 'on-join']) await ep.evaluate(n => navigateToDefinition('triggers', n), name);
    await ep.waitForSelector('#detail h2:has-text("on-join")');
    await ep.waitForSelector('#links-out', { timeout: 6000 }).catch(() => {});
    await ep.waitForTimeout(400);
    const settled = await ep.evaluate(() => ({ here: document.querySelector('#links-out > .ln-head > strong').textContent, out: document.querySelectorAll('#links-out .ln-link').length, text: document.getElementById('links-host').textContent }));
    check(settled.here === 'on-join' && settled.out === 2 && !/Looking for/.test(settled.text), 'M36e: after quick changes the links of the open trigger are shown', JSON.stringify(settled));

    // Links also come from "one at random" and from the lists that run on a failure or an error, and problems name places in words
    const linked = await ep.evaluate(() => linkedDefinitionRefs({ name: 'x', trigger: { events: ['join'], thenTargets: [], fields: [] }, actions: [{ type: 'run_random', fields: { triggers: ['a', 'b'] } }], actionSlots: { on_failure: [{ type: 'run_trigger', fields: { trigger: 'c' } }] },
      slots: { on_failure: [{ type: 'run_trigger', fields: { trigger: 'c' } }] } }, 'triggers').map(r => r.name + ': ' + chainEdgeSentence(r, 'x')));
    check(linked.length >= 2 && linked[0] === 'a: May start when x reaches action 1, which picks one trigger at random; x does not wait for it.' && /^b: May start/.test(linked[1]), 'M36e: the triggers "one at random" can start are links too', JSON.stringify(linked));
    const places = await ep.evaluate(() => [placeWords('subcommand stop > action 3 > header'), placeWords('step 2 > command')]);
    check(places.every(p => / › /.test(p) && !/>|\bheader\b/.test(p)), 'M36e: a problem names its place in words, not as the file spells it', JSON.stringify(places));
    await ectx.close();

    // The read-only page says the same in words, without a single field to type in
    const vctx = await browser.newContext({ viewport: { width: 1280, height: 860 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const vp = await vctx.newPage();
    vp.setDefaultTimeout(8000);
    vp.on('pageerror', e => errors.push(String(e)));
    await vp.goto(base + '/dev-login?role=viewer' + COMMANDS);
    await vp.waitForSelector('#workspace:not(.hidden)');
    await vp.waitForSelector('#list .row-name');
    const plain = [];
    for (const [kind, name] of [['commands', 'welcome'], ['commands', 'reload_all'], ['triggers', 'on-join'], ['triggers', 'lobby-greeting']]) {
      await openIt(vp, kind, name);
      plain.push(await vp.evaluate(n => {
        const panel = document.getElementById('detail-panel-does'); const fields = Array.from(panel.querySelectorAll('input, select, textarea')).filter(f => f.checkVisibility()).length;
        return { name: n, fields, raw: (panel.innerText.match(/\b(run_trigger|console_command|set_var|each_player|max_times|proxy_conditions|run-as|executes-on|runs-on|to-run)\b/g) || []).join(), long: panel.innerText.length };
      }, name));
    }
    check(plain.every(p => p.fields === 0 && !p.raw && p.long > 60), 'M36e: a read-only session reads the definition in words and finds nothing to type in', JSON.stringify(plain));
    await vctx.close();

    // On a phone a step and a subcommand can be moved, copied and removed too, from one menu as an action's
    const tctx = await browser.newContext({ viewport: { width: 390, height: 760 }, deviceScaleFactor: 1, reducedMotion: 'reduce', hasTouch: true, isMobile: true });
    const tp = await tctx.newPage();
    tp.setDefaultTimeout(8000);
    tp.on('pageerror', e => errors.push(String(e)));
    await tp.goto(base + '/dev-login' + COMMANDS);
    await tp.waitForSelector('#workspace:not(.hidden)');
    await clean(tp);
    await openIt(tp, 'commands', 'reload_all');
    await tp.waitForSelector('#nested-steps li.block');
    const keysOf = () => tp.locator('#nested-steps li.block .step-key').allTextContents();
    const stepsBefore = await keysOf();
    await tp.tap('#step-menu-1');
    const stepItems = await tp.locator('#step-menu-1-list [role=menuitem]').allInnerTexts();
    await tp.locator('#step-menu-1-list [role=menuitem]', { hasText: 'Move down' }).tap();
    await tp.waitForFunction(first => (document.querySelector('#nested-steps li.block .step-key') || {}).textContent !== first, stepsBefore[0], { timeout: 4000 }).catch(() => {});
    const stepsAfter = await keysOf();
    const subMenu = await tp.evaluate(() => document.querySelector('#nested-subcommands .way > .way-head .block-menu button').id);
    await tp.locator('#' + subMenu).tap();
    const subItems = await tp.locator('#' + subMenu + '-list [role=menuitem]').count();
    const subTools = await tp.locator('#nested-subcommands .way').first().locator('.block-controls button:not(:disabled)').count(); // the buttons a wide window shows
    await tp.keyboard.press('Escape');
    check(JSON.stringify(stepItems) === '["Move down","Copy","Remove"]' && stepsAfter.join() === [stepsBefore[1], stepsBefore[0]].concat(stepsBefore.slice(2)).join() && subItems > 0 && subItems === subTools,
      'M36e: on a phone a step and a subcommand have the menu an action has, and it works', JSON.stringify([stepItems, stepsBefore, stepsAfter, subItems, subTools]));

    // The end of a page is the end at once, and the round "back to top" button lies on nothing there
    await openIt(tp, 'triggers', 'lobby-greeting');
    const atEnd = await tp.evaluate(async () => {
      const root = document.scrollingElement, wait = ms => new Promise(r => setTimeout(r, ms));
      await wait(200); scrollTo(0, root.scrollHeight); await wait(400);
      const button = document.getElementById('back-to-top'), box = button.getBoundingClientRect();
      const under = Array.from(document.querySelectorAll('#detail button, #detail input, #detail textarea, #detail summary')).filter(e => !e.closest('.select-native-source') && e.checkVisibility({ contentVisibilityAuto: true, visibilityProperty: true }))
        .filter(e => { const r = e.getBoundingClientRect(); return r.width > 1 && r.left < box.right && r.right > box.left && r.top < box.bottom && r.bottom > box.top; }).map(e => e.id || e.className);
      return { shown: button.classList.contains('is-visible'), left: Math.round(root.scrollHeight - innerHeight - scrollY), under };
    });
    check(atEnd.shown && atEnd.left <= 1 && !atEnd.under.length, 'M36e: at the end of a long page the back-to-top button covers no field, and the end is reached at once', JSON.stringify(atEnd));
    await clean(tp);

    // The page's tabs and the tabs of the action lists keep one whole row, in the longer language too, and with a font
    // as wide as the one Linux falls back to (there the longest name takes a second line)
    await tp.evaluate(() => setLocale('vi'));
    const tabRows = [];
    for (const [width, font] of [[390, ''], [360, ''], [320, ''], [390, 'Verdana, "DejaVu Sans"'], [360, 'Verdana, "DejaVu Sans"'], [320, 'Verdana, "DejaVu Sans"']]) {
      await tp.setViewportSize({ width, height: 760 });
      await openIt(tp, 'triggers', 'on-join');
      tabRows.push(await tp.evaluate(([w, font]) => {
        const cut = node => Array.from(node.children).filter(n => n.scrollWidth > n.clientWidth + 1 || n.getBoundingClientRect().right > innerWidth + 0.5).length;
        const lines = node => new Set(Array.from(node.children).map(n => Math.round(n.getBoundingClientRect().top))).size;
        const top = document.getElementById('detail-tabs');
        top.style.fontFamily = font;
        return { width: w, wide: !!font, tabs: top.children.length, lines: lines(top), cut: cut(top), scroll: top.scrollWidth - top.clientWidth };
      }, [width, font]));
    }
    check(tabRows.every(r => r.tabs === 4 && r.lines === 1 && r.cut === 0 && r.scroll <= 0),
      'M36e: on a phone the page tabs keep one whole line, in Vietnamese too', JSON.stringify(tabRows));
    await tctx.close();

    // The Wiki's step-by-step page: in the reader's language, names in bold, commands to copy, and it fits the floating Wiki
    const gctx = await browser.newContext({ viewport: { width: 1280, height: 860 }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
    const gp = await gctx.newPage();
    gp.setDefaultTimeout(8000);
    gp.on('pageerror', e => errors.push(String(e)));
    await gp.goto(base + '/dev-login' + COMMANDS);
    await gp.waitForSelector('#workspace:not(.hidden)');
    const clock = await gp.evaluate(() => {
      const time = document.getElementById('session-clock-time'), picker = document.querySelector('.locale-picker'), shown = time.textContent;
      const lefts = ['59:59', '10:00', '9:59', '0:07'].map(text => { time.textContent = text; return picker.getBoundingClientRect().left; });
      time.textContent = shown;
      return lefts;
    });
    check(new Set(clock).size === 1, 'M36e: the top bar stays where it is when the clock loses a digit', JSON.stringify(clock));
    await gp.evaluate(() => setLocale('vi'));
    await gp.evaluate(() => openWikiFloat('workflows', null, true));
    await gp.waitForSelector('#wiki-float-body .help-issues');
    const guide = await gp.evaluate(async () => {
      const help = await rawApi('/api/help'), body = document.getElementById('wiki-float-body');
      const english = new Set(help.quickStart.concat(help.safety, ...help.workflows.map(w => [w.title, w.description, ...w.steps]), ...help.troubleshooting.map(r => [r.label, r.text])).map(s => s.replace(/[*`]/g, '')));
      const lines = Array.from(body.querySelectorAll('.help-panel li, .help-panel p, .help-panel h4, .help-panel dt, .help-panel dd')).map(n => n.textContent.trim());
      return { lines: lines.length, english: lines.filter(l => english.has(l)), marks: lines.filter(l => /\*\*|`/.test(l)), bold: body.querySelectorAll('.help-panel strong').length, copy: body.querySelectorAll('.help-panel .wiki-cmd-copy').length,
        over: body.scrollWidth - body.clientWidth, columns: getComputedStyle(body.querySelector('.help-workflows')).gridTemplateColumns.split(' ').length };
    });
    check(guide.lines > 60 && !guide.english.length && !guide.marks.length && guide.bold > 30 && guide.copy >= 1 && guide.over <= 0 && guide.columns === 1,
      'M36e: the step-by-step page is in the reader\'s language, with names in bold and commands to copy, and fits the floating Wiki', JSON.stringify(guide));
    await gctx.close();
  }

  // ---- M36: a scaled screen (150% in Windows) ----
  // A 1px border is not a whole pixel there, and icons are drawn on whole ones, so a bar measured as 53px instead of 52.67
  // moved the rail and redrew its icons at another size on every change of tab. A context's deviceScaleFactor does not
  // round borders; this needs a browser of its own, started at that scale and with real scrollbars.
  if (mine()) {
    const scaled = await chromium.launch({ ignoreDefaultArgs: ['--hide-scrollbars'], args: ['--force-device-scale-factor=1.5', '--window-size=1280,680'] });
    const sctx = await scaled.newContext({ viewport: null, colorScheme: 'dark', reducedMotion: 'reduce' }).then(allParts);
    const sp = await sctx.newPage();
    sp.on('pageerror', e => errors.push(String(e)));
    await sp.goto(base + '/');
    await sp.waitForSelector('#gate:not(.hidden), #workspace:not(.hidden)');
    const signIn = await sp.evaluate(() => ({ gutter: getComputedStyle(document.documentElement).scrollbarGutter, bar: Math.round(document.querySelector('.topbar').getBoundingClientRect().right), wide: innerWidth }));
    check(signIn.gutter === 'auto' && signIn.bar === signIn.wide, 'M36: the sign-in page keeps no empty lane for a scrollbar', JSON.stringify(signIn));
    await sp.goto(base + '/dev-login' + COMMANDS);
    await sp.waitForSelector('#workspace:not(.hidden)');
    await sp.waitForSelector('#list .row-name');
    await sp.evaluate(async () => {
      const shown = state.kind;
      for (const kind of ['commands', 'triggers']) { state.kind = kind; await rawApi('/api/draft/discard', { method: 'POST', body: {} }).catch(() => null); }
      state.kind = shown;
      return loadSession();
    });
    const openRow = async name => {
      await sp.locator('#list .row-name', { hasText: new RegExp('^' + name + '$') }).first().click();
      await sp.waitForSelector('#detail h2:has-text("' + name + '")');
      await sp.waitForTimeout(350);
    };
    // where everything beside the content stands, in real pixels; a page that needs a scrollbar and one that does not
    const frame = () => sp.evaluate(() => {
      const px = v => Math.round(v * devicePixelRatio * 100) / 100, box = q => document.querySelector(q).getBoundingClientRect();
      return { scale: devicePixelRatio, bar: px(box('.topbar').bottom), rail: px(box('.nav-rail').top), tab: px(box('.tab[data-kind="commands"]').top), wiki: px(box('#help-tab').top),
        tools: px(box('#session-account').right), edge: innerWidth - box('.topbar').right, scrolls: document.documentElement.scrollHeight > innerHeight + 1 };
    });
    await openRow('reload_all');
    await sp.click('#detail-tab-links');
    await sp.waitForTimeout(300);
    const short = await frame();
    await openRow('welcomedemo');
    await sp.click('#detail-tab-does');
    await sp.waitForTimeout(300);
    const long = await frame();
    check(short.scale === 1.5 && !short.scrolls && long.scrolls, 'M36: the scaled run shows a page with and one without a scrollbar', JSON.stringify([short, long]));
    check([short, long].every(f => Math.abs(f.rail - f.bar) < 0.1), 'M36: at 150% the rail starts exactly where the top bar ends', JSON.stringify([short, long]));
    check(['rail', 'tab', 'wiki', 'tools'].every(k => Math.abs(short[k] - long[k]) < 0.1), 'M36: at 150% nothing in the rail or the top bar moves when the scrollbar comes and goes', JSON.stringify([short, long]));
    check(Math.abs(short.edge) < 0.1 && long.edge > 1, 'without a scrollbar the top bar reaches the edge of the window: no bare strip beside the page', JSON.stringify([short, long]));
    // The row over the list stands on the line of "Overview" in the rail, the number under it on the line of "About", in the
    // middle of the list. The tools have their names where there is room and are signs without; none is cut, none is in a menu.
    const head = await sp.evaluate(async () => {
      const seen = {}, box = q => document.querySelector(q).getBoundingClientRect(), mid = q => { const b = box(q); return (b.top + b.bottom) / 2; }, across = q => { const b = box(q); return (b.left + b.right) / 2; };
      for (const width of [220, 253, 278, 310, 400, 560]) {
        setExplorerWidth(width, false);
        await new Promise(done => setTimeout(done, 350));
        const pane = box('.explorer-pane'), all = Array.from(document.querySelectorAll('#list-tools > .list-tool')), glass = box('#list-find'), fold = box('#list-fold'), count = document.getElementById('count'), words = document.createRange();
        words.selectNodeContents(count);
        const number = words.getBoundingClientRect(), fit = document.getElementById('list-head').dataset.fit, named = all.filter(b => b.querySelector('.tool-word') && b.querySelector('.tool-word').getBoundingClientRect().width > 20).length, order = all.map(b => b.id).join();
        const faults = [fit === 'menu' && 'a menu', order !== 'preset-add,list-new-file,list-import,list-export,list-find' && order, all.some((b, i) => i && b.getBoundingClientRect().left < all[i - 1].getBoundingClientRect().right - 0.1) && 'overlap', all[0].getBoundingClientRect().left < pane.left && 'left', fold.right > pane.right && 'right',
          fold.left < glass.right - 0.1 && 'fold over the glass', named !== { full: 4, lead: 1, short: 0 }[fit] && 'names', count.scrollWidth > count.clientWidth && 'number cut',
          Math.abs((number.left + number.right) / 2 - (pane.left + pane.right) / 2) > 0.7 && 'number off the middle', Math.abs((number.top + number.bottom) / 2 - mid('#about-tab')) > 0.7 && 'number off the row',
          Math.abs(across('#preset-add svg') - across('#list .explorer-caret')) > 0.7 && 'Preset off the arrows', all[0].getBoundingClientRect().left < box('#list .explorer-file-row').left - 0.1 && 'Preset over the line', ...['#list-fold', '#list-import', '#list-find', '#preset-add'].map(q => Math.abs(mid(q) - mid('.tab-overview')) > 0.5 && q + ' off the row'),
          Math.abs(box('#list-head').bottom - box('#list').top) > 0.1 && 'row off the list'].filter(Boolean);
        seen[width] = faults.join() || fit;
      }
      setExplorerWidth(null, false);
      const field = getComputedStyle(document.getElementById('query'));
      return { seen, flat: field.borderTopWidth === '0px' && field.borderTopLeftRadius === '0px' && field.backgroundColor === 'rgba(0, 0, 0, 0)' };
    });
    check(Object.values(head.seen).every(one => /^(full|lead|short)$/.test(one)) && head.seen[220] !== 'full' && head.seen[310] === 'lead' && head.seen[560] === 'full' && head.flat,
      'however narrow the list is dragged, its tools are all in one row, by name or as signs, and the number stands in its middle', JSON.stringify(head));
    const lane = await sp.evaluate(() => [getComputedStyle(document.documentElement).backgroundColor, getComputedStyle(document.querySelector('.topbar')).backgroundColor]);
    check(lane[0] === lane[1], "M36: the scrollbar's lane has the colour of the top bar", JSON.stringify(lane));
    // 1.9.1: a screenshot showed a black strip above the page; the drawing tool had added it, and the page must never have one
    const upper = await sp.evaluate(() => {
      scrollTo(0, 0);
      const bar = document.querySelector('.topbar').getBoundingClientRect(), wide = document.documentElement.clientWidth;
      return { top: bar.top, left: bar.left, right: bar.right, wide, painted: [1, wide / 2, wide - 1].map(x => !!document.elementFromPoint(x, 0)?.closest('.topbar')) };
    });
    check(upper.top === 0 && upper.left === 0 && Math.abs(upper.right - upper.wide) < 1 && upper.painted.every(Boolean), 'the top bar starts at the upper edge of the window, over its whole width', JSON.stringify(upper));

    // the switch, which is drawn on the line of the page: the same gap on every side of what slides in it, off and on
    const thumb = () => sp.evaluate(() => {
      const stop = document.querySelector('.columns').wire.stops[1], [left, top, right, bottom] = stop.knob, frame = stop.box, half = wirePx.half;
      const g = [top - frame[1], frame[3] - bottom, Math.min(left - frame[0], frame[2] - right)].map(v => Math.round((v + half) * 100) / 100);
      return { on: document.querySelector('#detail .switch').getAttribute('aria-checked'), gaps: g };
    });
    const off = await thumb();
    await openRow('reload_all');
    const on = await thumb();
    check(off.on === 'false' && on.on === 'true' && [off, on].every(s => s.gaps.every(g => g === 6)), "M36: what slides in the switch keeps the same whole gap on every side, off and on", JSON.stringify([off, on]));

    // Only a multiple of 4px is a whole number of pixels at 125, 150 and 175%; any other icon is drawn a pixel larger or
    // smaller depending on where it lands. Covers inline SVGs, icons painted through a mask, and round marks. The marks of
    // the line are the exception: wire-sheet.js counts their sizes out in the screen's own pixels.
    const uneven = () => sp.evaluate(() => {
      const bad = new Set(), seen = e => e.getClientRects().length > 0 && getComputedStyle(e).visibility !== 'hidden';
      const root = getComputedStyle(document.documentElement), own = ['--track', '--ring', '--stop', '--plus', '--dot'].map(name => parseFloat(root.getPropertyValue(name)));
      const whole = size => size % 4 === 0 || own.some(mark => Math.abs(mark - size) < 0.02 && Math.abs(size * devicePixelRatio - Math.round(size * devicePixelRatio)) < 0.03);
      const say = (e, w, h, kind) => { if (!whole(w) || !whole(h)) bad.add(w + 'x' + h + ' ' + kind + ' in ' + (e.parentElement ? e.parentElement.tagName + '.' + (e.parentElement.getAttribute('class') || '') + ' > ' : '') + e.tagName + '.' + (e.getAttribute('class') || '')); };
      let count = 0;
      for (const e of document.querySelectorAll('body *')) {
        if (!seen(e)) continue;
        if (e.tagName === 'svg') { if (e.matches('.wire')) continue; /* drawn as large as what they join */ const c = getComputedStyle(e); count++; say(e, parseFloat(c.width), parseFloat(c.height), 'svg'); continue; }
        if (e.closest('svg')) continue;
        for (const part of [null, '::before', '::after']) {
          const c = getComputedStyle(e, part);
          if (part && (c.content === 'none' || c.content === 'normal' || c.display === 'none')) continue;
          const mask = c.maskImage || c.webkitMaskImage || 'none', w = parseFloat(c.width), h = parseFloat(c.height);
          if (mask !== 'none' && !/gradient/.test(mask)) { const own = /^([\d.]+)px/.exec(c.maskSize || c.webkitMaskSize || ''); count++; say(e, own ? parseFloat(own[1]) : w, own ? parseFloat(own[1]) : h, 'mask'); continue; }
          if (!(w > 1) || w !== h || w > 40) continue; // 1px: the browser's own control under a drawn one, not seen
          const r = parseFloat(c.borderTopLeftRadius), round = /%/.test(c.borderTopLeftRadius) ? r >= 50 : r >= w / 2;
          if (round && (c.backgroundColor !== 'rgba(0, 0, 0, 0)' || parseFloat(c.borderTopWidth) > 0)) { count++; say(e, w, h, 'circle'); }
        }
      }
      return { count, bad: Array.from(bad) };
    });
    const sizes = [];
    const audit = async name => { const r = await uneven(); sizes.push({ name, count: r.count, bad: r.bad }); };
    await openRow('welcomedemo');
    await audit('command');
    await sp.click('.tab[data-kind="triggers"]');
    await sp.waitForTimeout(400);
    await openRow('on-join');
    await sp.click('#trigger-events-toggle');
    await sp.waitForSelector('#trigger-event-picker', { state: 'visible' });
    await audit('trigger with the event list');
    await sp.click('#detail-tab-links');
    await sp.waitForTimeout(250);
    await audit('links');
    await sp.click('#configs-tab');
    await sp.waitForSelector('.config-field');
    await audit('configs');
    await sp.click('#backups-tab');
    await sp.waitForSelector('.backup-file');
    const twin = await sp.evaluate(() => {
      const box = q => document.querySelector(q).getBoundingClientRect(), mid = q => { const b = box(q); return (b.top + b.bottom) / 2; }, pane = box('.backups-pane'), words = document.createRange();
      words.selectNodeContents(document.getElementById('backups-count'));
      const number = words.getBoundingClientRect();
      return { list: Math.abs(box('.backups-pane > .list-head').bottom - box('#backups-groups').top) < 0.1, row: Math.abs(mid('.backups-kind svg') - mid('.tab-overview')) < 0.7, glass: Math.abs(mid('#backups-find') - mid('.tab-overview')) < 0.5 && box('#backups-find').left >= box('.backups-kind:last-of-type').right - 0.1,
        number: Math.abs((number.top + number.bottom) / 2 - mid('#about-tab')) < 0.7, middle: Math.abs((number.left + number.right) / 2 - (pane.left + pane.right) / 2) < 0.7 };
    });
    check(Object.values(twin).every(Boolean), 'Backups has the same row, its two kinds and the search, and its number at the same place', JSON.stringify(twin));
    await sp.locator('.backup-file').first().click();
    await sp.waitForSelector('.backup-version');
    await audit('backups');
    await sp.click('#help-tab');
    await sp.waitForSelector('#wiki-article h2');
    await audit('wiki');
    check(sizes.every(s => s.count > 5 && !s.bad.length), 'M36: every icon and round mark is a multiple of 4px, or counted out in the pixels of the screen, so a scaled screen always draws it at one size', JSON.stringify(sizes.filter(s => s.bad.length || s.count <= 5)).slice(0, 700));

    // the tree marks one row: the open definition. A file is marked only when it was picked by its name.
    await sp.click('.tab[data-kind="commands"]');
    await sp.waitForSelector('#list .row-name');
    await sp.waitForTimeout(300);
    const marks = () => sp.evaluate(() => Array.from(document.querySelectorAll('#list .target-selected, #list .row.selected')).map(n => n.dataset.file || n.dataset.name));
    await openRow('alert');
    await sp.locator('#list .explorer-file-toggle[data-file="broadcast.yml"] .explorer-label').click();
    await sp.waitForTimeout(150);
    const picked = await marks();
    await openRow('reload_all');
    const followed = await marks();
    await sp.locator('#list .explorer-file-toggle[data-file="reload_all.yml"] .explorer-caret').click();
    await sp.waitForTimeout(150);
    const folded = await marks();
    await sp.locator('#list .explorer-file-toggle[data-file="reload_all.yml"] .explorer-caret').click();
    check(JSON.stringify([picked, followed, folded]) === '[["broadcast.yml","alert"],["reload_all"],["reload_all.yml"]]',
      'M36: the tree marks the open definition, or its file while that is folded, and a file picked for new definitions', JSON.stringify([picked, followed, folded]));

    // the folded Explorer's grip: three whole dots, in the exact middle of the strip
    await sp.hover('#list .explorer-file-toggle'); await sp.click('#list-hide');
    await sp.waitForTimeout(350);
    const grip = await sp.evaluate(() => {
      const b = document.getElementById('list-show'), r = b.getBoundingClientRect(), c = getComputedStyle(b, '::before');
      return { size: c.width + ' ' + c.height, dots: (decodeURIComponent(c.maskImage || c.webkitMaskImage || '').match(/<circle/g) || []).length, repeat: c.maskRepeat || c.webkitMaskRepeat,
        display: getComputedStyle(b).display, centred: getComputedStyle(b).placeItems, width: Math.round(r.width) };
    });
    check(grip.size === '4px 16px' && grip.dots === 3 && grip.repeat === 'no-repeat' && grip.display === 'grid' && grip.centred === 'center' && grip.width <= 14,
      'M36: the folded Explorer shows three whole dots in the middle of its strip', JSON.stringify(grip));
    await sp.click('#list-show');
    await scaled.close();
  }

  // Chromium logs every 4xx answer as a console error; the run makes some on purpose (refused writes), so only
  // script errors and other console errors count.
  const unexpected = errors.filter(e => !/Failed to load resource: the server responded with a status of 4\d\d/.test(e));
  check(unexpected.length === 0, 'no script errors or unexpected console errors during the run', unexpected.slice(0, 3).join(' || '));
  mine();
  check(results.length > 0 && axeTrigger.length === 0 && axeConsole.length === 0 && axeWiki.length === 0 && axeWikiVi.length === 0, 'no WCAG 2 A/AA violations (axe-core) on the trigger, console command and Wiki screens', [...axeTrigger, ...axeConsole, ...axeWiki, ...axeWikiVi].join('; '));
  await browser.close();
  const failed = results.filter(r => !r.ok).length;
  fs.writeFileSync(out + '/results.json', JSON.stringify({ results, axe: { trigger: axeTrigger, console: axeConsole, wiki: axeWiki, wikiVi: axeWikiVi } }, null, 1));
  console.log('\nbrowser acceptance: ' + (results.length - failed) + ' passed, ' + failed + ' failed');
  process.exit(failed ? 1 : 0);
})().catch(e => { console.error('HARNESS ERROR', e); stopServer(); process.exit(2); }); }, 40);
