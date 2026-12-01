// Real-proxy acceptance: the plugin as built on a real Velocity, with real backends (NanoLimbo) and a bot player
// (mineflayer). Two scenarios:
//
//   example   (default) the public API (M32): tools/example-addon's action, event, placeholder and condition, with its
//             integration on and then off; Velocity 3.5.1 by default
//   veloauth  M33a: VeloAuth as published on Modrinth, followed through its auth server: no login before /register,
//             veloauth_auth_success once per visit with %auth_method% offline, again on the next visit (a session),
//             not twice after /logout and /login; Velocity 4.3.1 by default (VeloAuth needs it)
//
// Not part of run.sh / run.ps1 or CI: it downloads Velocity, NanoLimbo and VeloAuth (checksums verified) and opens
// local ports.
//
//   mvn clean package                                        (the plugin: target/velocity-conduit-<version>.jar)
//   npm install --prefix <tmp>/node-tools mineflayer@4.39.0
//   NODE_PATH=<tmp>/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs [example|veloauth]
//
// The example plugin is built with Maven when tools/example-addon/target has no jar (its pom reads the API of a
// released tag from JitPack; a newer plugin runs it, which is what a server does too).
//
// Environment (all optional):
//   VC_REAL_PROXY_DIR       working folder, outside the repository (default: <os tmp>/vc-real-proxy); downloads are
//                           kept in its cache/, each run starts a fresh run/ with the logs
//   VC_VELOCITY_VERSION     Velocity to download from PaperMC (default: 3.5.1, or 4.3.1 for veloauth), its newest build
//   VC_VELOAUTH_VERSION     VeloAuth version on Modrinth (default: its newest release)
//   VC_BOT_VERSION          Minecraft version the bot speaks (default 1.21.4)
//   VC_PROXY_PORT / VC_BACKEND_PORT   local ports (default 25599 / 30066; the veloauth scenario also uses the next two)
// Exit code: 0 every check passed, 1 a check failed, 2 something to set up first.
'use strict';
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { spawn, spawnSync } = require('child_process');

const SCENARIOS = ['example', 'veloauth'];
const SCENARIO = process.argv[2] || 'example';
const PROJECT = path.resolve(__dirname, '..', '..');
const WORK = path.resolve(process.env.VC_REAL_PROXY_DIR || path.join(os.tmpdir(), 'vc-real-proxy'));
const CACHE = path.join(WORK, 'cache');
const RUN = path.join(WORK, 'run');
const PROXY = path.join(RUN, 'proxy');
const LIMBO = path.join(RUN, 'limbo');
const AUTH_LIMBO = path.join(RUN, 'limbo-auth');
const SURVIVAL_LIMBO = path.join(RUN, 'limbo-survival');
const DATA = path.join(PROXY, 'plugins', 'velocityconduit');
const VELOCITY_VERSION = process.env.VC_VELOCITY_VERSION || (SCENARIO === 'veloauth' ? '4.3.1' : '3.5.1');
const BOT_VERSION = process.env.VC_BOT_VERSION || '1.21.4';
const PROXY_PORT = Number(process.env.VC_PROXY_PORT || 25599);
const BACKEND_PORT = Number(process.env.VC_BACKEND_PORT || 30066);
const AUTH_PORT = BACKEND_PORT + 1;
const SURVIVAL_PORT = BACKEND_PORT + 2;
// NanoLimbo has no published checksum: this one was taken from the v1.14.0 release asset on 2026-12-01
const LIMBO_URL = 'https://github.com/Nan1t/NanoLimbo/releases/download/v1.14.0/NanoLimbo.jar';
const LIMBO_SHA256 = '5d821d704271022dff02db6480be35852b071454677c5002a6bc2f022c995113';
const EXAMPLE_JAR = path.join(PROJECT, 'tools', 'example-addon', 'target', 'conduit-example-1.0.0.jar');
const BOT = 'CB' + String(Date.now()).slice(-8);

const results = [];
function check(ok, name, detail) {
  results.push({ ok, name });
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' -> ' + detail : ''}`);
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
function setupFirst(message) {
  console.error(`SETUP ${message}`);
  process.exit(2);
}

if (!SCENARIOS.includes(SCENARIO)) setupFirst(`unknown scenario '${SCENARIO}': use one of ${SCENARIOS.join(', ')}`);

let mineflayer;
try {
  mineflayer = require('mineflayer');
} catch (e) {
  setupFirst('mineflayer is not installed: npm install --prefix <tmp>/node-tools mineflayer@4.39.0, then set NODE_PATH=<tmp>/node-tools/node_modules');
}

// ---- downloads, verified --------------------------------------------------------------------------------------------

const digest = (algorithm, bytes) => crypto.createHash(algorithm).update(bytes).digest('hex');

async function download(url, file, expected, algorithm = 'sha256') {
  if (fs.existsSync(file) && digest(algorithm, fs.readFileSync(file)) === expected) return file;
  const response = await fetch(url);
  if (!response.ok) throw new Error(`download ${url}: HTTP ${response.status}`);
  const bytes = Buffer.from(await response.arrayBuffer());
  const actual = digest(algorithm, bytes);
  if (actual !== expected) throw new Error(`download ${url}: ${algorithm} ${actual}, expected ${expected}`);
  fs.writeFileSync(file, bytes);
  return file;
}

async function velocityJar() {
  const response = await fetch(`https://fill.papermc.io/v3/projects/velocity/versions/${VELOCITY_VERSION}/builds/latest`);
  if (!response.ok) throw new Error(`Velocity ${VELOCITY_VERSION}: HTTP ${response.status} from PaperMC`);
  const build = await response.json();
  const jar = build.downloads['server:default'];
  console.log(`-- Velocity ${VELOCITY_VERSION} build ${build.id}`);
  return download(jar.url, path.join(CACHE, jar.name), jar.checksums.sha256);
}

/** VeloAuth from Modrinth: the newest release (or VC_VELOAUTH_VERSION), its primary file, sha512 as Modrinth lists it. */
async function veloAuthJar() {
  const response = await fetch('https://api.modrinth.com/v2/project/veloauth/version?loaders=%5B%22velocity%22%5D');
  if (!response.ok) throw new Error(`VeloAuth: HTTP ${response.status} from Modrinth`);
  const versions = await response.json();
  const wanted = process.env.VC_VELOAUTH_VERSION;
  const version = versions.find((v) => (wanted ? v.version_number === wanted : v.version_type === 'release'));
  if (!version) throw new Error(`VeloAuth ${wanted || 'release'} is not on Modrinth`);
  const file = version.files.find((f) => f.primary) || version.files[0];
  console.log(`-- VeloAuth ${version.version_number} (${file.filename})`);
  return { version: version.version_number, jar: await download(file.url, path.join(CACHE, `veloauth-${version.version_number}.jar`), file.hashes.sha512, 'sha512') };
}

// ---- what is tested ---------------------------------------------------------------------------------------------------

function pluginJar() {
  const pom = fs.readFileSync(path.join(PROJECT, 'pom.xml'), 'utf8');
  const version = pom.match(/<artifactId>velocity-conduit<\/artifactId>\s*<version>([^<]+)<\/version>/)[1];
  const jar = path.join(PROJECT, 'target', `velocity-conduit-${version}.jar`);
  if (!fs.existsSync(jar)) setupFirst(`${path.relative(PROJECT, jar)} is missing: run mvn clean package first`);
  return { jar, version };
}

function exampleJar() {
  if (!fs.existsSync(EXAMPLE_JAR)) {
    console.log('-- building tools/example-addon');
    const built = spawnSync('mvn', ['-q', '-B', 'package'], { cwd: path.dirname(path.dirname(EXAMPLE_JAR)), stdio: 'inherit', shell: true });
    if (built.status !== 0 || !fs.existsSync(EXAMPLE_JAR)) setupFirst('tools/example-addon did not build (see its README.md)');
  }
  return EXAMPLE_JAR;
}

// ---- processes ----------------------------------------------------------------------------------------------------------

function start(name, cwd, args, logFile, stopCommand = 'end') {
  const out = fs.createWriteStream(path.join(RUN, logFile), { flags: 'a' });
  const child = spawn('java', args, { cwd, stdio: ['pipe', 'pipe', 'pipe'] });
  const proc = { child, text: '', exited: false };
  const take = (d) => { const s = d.toString(); proc.text += s; out.write(s); };
  child.stdout.on('data', take);
  child.stderr.on('data', take);
  child.on('exit', (code) => { proc.exited = true; proc.code = code; out.end(); });
  proc.send = (line) => child.stdin.write(line + '\n');
  proc.mark = () => proc.text.length;
  proc.waitFor = async (re, ms, from = 0) => {
    const end = Date.now() + ms;
    while (Date.now() < end) {
      const m = proc.text.slice(from).match(re);
      if (m) return m;
      if (proc.exited) break;
      await sleep(200);
    }
    return null;
  };
  // Asks the server to stop through its console. On Windows `java` is often a launcher that starts the real JVM as a
  // child, so a signal would leave that JVM running: anything still alive is ended with its whole process tree.
  proc.stop = async (cmd = stopCommand) => {
    if (proc.exited) return;
    proc.send(cmd);
    const end = Date.now() + 30000;
    while (!proc.exited && Date.now() < end) await sleep(200);
    if (proc.exited) return;
    if (process.platform === 'win32') spawnSync('taskkill', ['/pid', String(child.pid), '/T', '/F']);
    else child.kill('SIGKILL');
  };
  console.log(`-- started ${name}`);
  return proc;
}

const startProxy = (log) => start('Velocity', PROXY, ['-Xmx768M', '-Dterminal.jline=false', '-Dterminal.ansi=false', '-jar', 'velocity.jar'], log);
const DONE = /Done \(/;
const READY = /VelocityConduit (\S+) is ready with (\d+) triggers/;

/** Points the proxy at the given backends ({name: port}); players try `lobby` first. */
function patchVelocityToml(servers) {
  const file = path.join(PROXY, 'velocity.toml');
  let s = fs.readFileSync(file, 'utf8');
  s = s.replace(/^bind = .*$/m, `bind = "127.0.0.1:${PROXY_PORT}"`)
    .replace(/^online-mode = .*$/m, 'online-mode = false')
    .replace(/^player-info-forwarding-mode = .*$/m, 'player-info-forwarding-mode = "none"');
  const lines = Object.entries(servers).map(([name, port]) => `${name} = "127.0.0.1:${port}"`).join('\n');
  // only these backends, and no forced hosts pointing at servers that are not there
  s = s.replace(/\[servers\][\s\S]*?(?=\n\[forced-hosts\])/, `[servers]\n${lines}\ntry = ["lobby"]\n`);
  s = s.replace(/\[forced-hosts\][\s\S]*?(?=\n\[advanced\])/, '[forced-hosts]\n');
  fs.writeFileSync(file, s);
}

/** One file from a zip (a jar), stored or deflated: enough for NanoLimbo's settings.yml without the JDK's jar tool. */
function zipEntry(zipFile, name) {
  const zip = fs.readFileSync(zipFile);
  let end = zip.length - 22;
  while (end >= 0 && zip.readUInt32LE(end) !== 0x06054b50) end--;
  if (end < 0) throw new Error(`${zipFile} is not a zip`);
  let at = zip.readUInt32LE(end + 16);
  for (let i = 0, count = zip.readUInt16LE(end + 10); i < count; i++) {
    const method = zip.readUInt16LE(at + 10);
    const size = zip.readUInt32LE(at + 20);
    const nameLength = zip.readUInt16LE(at + 28);
    const skip = nameLength + zip.readUInt16LE(at + 30) + zip.readUInt16LE(at + 32);
    if (zip.toString('utf8', at + 46, at + 46 + nameLength) === name) {
      const local = zip.readUInt32LE(at + 42);
      const data = local + 30 + zip.readUInt16LE(local + 26) + zip.readUInt16LE(local + 28);
      const raw = zip.subarray(data, data + size);
      return method === 0 ? raw : require('zlib').inflateRawSync(raw);
    }
    at += 46 + skip;
  }
  throw new Error(`${name} is not in ${zipFile}`);
}

/** A NanoLimbo in `dir` on `port`, with its own defaults otherwise (and without epoll, for Windows). */
async function limbo(dir, port, label) {
  fs.mkdirSync(dir, { recursive: true });
  const jar = path.join(dir, 'NanoLimbo.jar');
  fs.copyFileSync(await download(LIMBO_URL, path.join(CACHE, 'NanoLimbo-1.14.0.jar'), LIMBO_SHA256), jar);
  const s = zipEntry(jar, 'settings.yml').toString('utf8')
    .replace(/^ {2}port: \d+/m, `  port: ${port}`)
    .replace(/^ {2}transportType: \w+/m, '  transportType: NIO');
  fs.writeFileSync(path.join(dir, 'settings.yml'), s);
  const proc = start(`NanoLimbo (${label})`, dir, ['-jar', 'NanoLimbo.jar'], `limbo-${label}.log`, 'stop');
  check(!!(await proc.waitFor(/started|listening|bind|Limbo/i, 60000)), `the ${label} backend (NanoLimbo) starts`);
  return proc;
}

/** A fresh run/ folder with Velocity and the given plugin jars; a first start writes velocity.toml and the data folders. */
async function prepareProxy(plugins) {
  fs.mkdirSync(CACHE, { recursive: true });
  fs.rmSync(RUN, { recursive: true, force: true });
  fs.mkdirSync(path.join(PROXY, 'plugins'), { recursive: true });
  fs.copyFileSync(await velocityJar(), path.join(PROXY, 'velocity.jar'));
  for (const jar of plugins) fs.copyFileSync(jar, path.join(PROXY, 'plugins', path.basename(jar)));
  const proxy = startProxy('proxy-first.log');
  check(!!(await proxy.waitFor(DONE, 180000)), 'first start: Velocity finishes starting');
  await proxy.stop('end');
  check(fs.existsSync(path.join(DATA, 'triggers')), 'VelocityConduit made its triggers/ folder');
}

// ---- the player and the console -----------------------------------------------------------------------------------------

/**
 * One visit by a bot: it joins, `script(bot, chat)` runs (by default it just stays a while), then it leaves. Resolves
 * with what it read in chat. `login`, not `spawn`: NanoLimbo never sends what mineflayer waits for before spawn.
 */
function visit(label, { username = BOT, script = () => sleep(7000) } = {}) {
  return new Promise((resolve) => {
    const chat = [];
    let problem = null;
    let joined = false;
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: PROXY_PORT, username, auth: 'offline', version: BOT_VERSION });
    bot.on('messagestr', (m) => { chat.push(m); });
    bot.on('kicked', (r) => { problem = typeof r === 'string' ? r : JSON.stringify(r); });
    bot.on('error', (e) => { problem = problem || String(e && e.message || e); });
    bot.once('login', async () => {
      joined = true;
      try {
        await script(bot, chat);
      } catch (e) {
        problem = problem || String(e && e.message || e);
      }
      bot.quit();
    });
    bot.on('end', () => {
      console.log(`   [${label}] joined=${joined} chat=${JSON.stringify(chat)}${problem ? ' problem=' + problem : ''}`);
      resolve({ joined, chat, problem });
    });
    setTimeout(() => {
      if (!joined) {
        problem = problem || 'timed out before joining';
        try { bot.end(); } catch (e) { /* already closed */ }
      }
    }, 30000);
  });
}

async function consoleCommand(proxy, line, waitMs = 2500) {
  const from = proxy.mark();
  proxy.send(line);
  await sleep(waitMs);
  const out = proxy.text.slice(from);
  console.log(`   [console] > ${line}\n${out.split('\n').filter((l) => l.trim()).map((l) => '     ' + l).join('\n')}`);
  return out;
}

const linesAbout = (text, re) => text.split('\n').filter((l) => re.test(l)).map((l) => '     ' + l).join('\n');

// ---- scenario: the example plugin (M32) ---------------------------------------------------------------------------------

// the triggers of ConduitHook's Javadoc, named so they do not clash with default.yaml
const EXAMPLE_TRIGGERS_ON = [
  'triggers:',
  '  ce-welcome:',
  '    on: join',
  '    conditions:',
  '      - conduit_example_greeted_before: false',
  '    actions:',
  '      - type: conduit_example_greet',
  '        text: "Hello %player_name%"',
  '  ce-thank-them:',
  '    on: conduit_example_greeted',
  '    actions:',
  '      - type: message',
  '        message: "%conduit_example_greeting% (greeted %conduit_example_greetings% times)"',
  '',
].join('\n');

// for the switched-off round: the greet action without the plugin's condition, and the placeholder on its own
const EXAMPLE_TRIGGERS_OFF_EXTRA = [
  '  ce-greet-anyway:',
  '    on: join',
  '    actions:',
  '      - type: conduit_example_greet',
  '        text: "Hello again %player_name%"',
  '    on_failure:',
  '      - type: message',
  '        message: "greet failed: %failure_reason%"',
  '  ce-show-count:',
  '    on: join',
  '    actions:',
  '      - type: message',
  '        message: "count=[%conduit_example_greetings%]"',
  '',
].join('\n');

async function exampleScenario(plugin, procs) {
  await prepareProxy([plugin.jar, exampleJar()]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  const triggersFile = path.join(DATA, 'triggers', 'conduit-example.yaml');
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));

  // 1. the integration is on
  let proxy = startProxy('proxy-on.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 120000)), 'Velocity starts with both plugins');
  const startup = proxy.text;
  console.log('   start-up lines about ConduitExample:\n' + linesAbout(startup, /ConduitExample|conduit[-_]example/i));
  check(/ConduitExample[^\n]*active/i.test(startup), 'start-up lists ConduitExample as an active integration');
  const ready = await proxy.waitFor(READY, 30000);
  check(!!ready && ready[1] === plugin.version, `ConduitReadyEvent reaches the example (VelocityConduit ${plugin.version} is ready)`, ready && ready[0]);
  check(!/Exception|ERROR/.test(startup.split('\n').filter((l) => /conduit/i.test(l)).join('\n')), 'no error or exception from either plugin at start-up');

  fs.writeFileSync(triggersFile, EXAMPLE_TRIGGERS_ON);
  const reload = await consoleCommand(proxy, 'velocityconduit reload', 5000);
  check(/Successfully reloaded \d+ command\(s\) and 2 trigger/.test(reload), 'a reload loads the triggers that use the example');

  const first = await visit('first join');
  check(first.joined, 'the bot joins through the proxy', first.problem);
  check(first.chat.some((m) => m.includes(`Hello ${BOT}`) && !m.includes('greeted')), "the example's action greets the player");
  check(first.chat.some((m) => m.includes(`Hello ${BOT} (greeted 1 times)`)), "the example's event runs ce-thank-them with its value and the placeholder (1)");

  const second = await visit('second join');
  check(second.joined && !second.chat.some((m) => m.includes(`Hello ${BOT}`)), "second join: the example's condition (greeted before) skips ce-welcome");

  const history = await consoleCommand(proxy, 'velocityconduit history', 3000);
  check(/ran ce-welcome/.test(history) && /ran ce-thank-them/.test(history) && /skipped ce-welcome/.test(history), '/velocityconduit history shows both runs and the skip');
  await consoleCommand(proxy, 'velocityconduit integrations', 3000);
  await proxy.stop('end');

  // 2. integrations.conduit_example: off, and a restart
  const configFile = path.join(DATA, 'config.yaml');
  fs.writeFileSync(configFile, fs.readFileSync(configFile, 'utf8').replace(/^integrations:\r?\n/m, (m) => m + '  conduit_example: off\n'));
  fs.writeFileSync(triggersFile, EXAMPLE_TRIGGERS_ON + EXAMPLE_TRIGGERS_OFF_EXTRA);

  proxy = startProxy('proxy-off.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 120000)), 'off: Velocity starts');
  const offStartup = proxy.text;
  console.log('   start-up lines about ConduitExample:\n' + linesAbout(offStartup, /ConduitExample|conduit[-_]example/i));
  check(/ConduitExample: Off in config\.yaml/.test(offStartup), 'off: start-up reports ConduitExample as off in config.yaml');
  const offReady = await proxy.waitFor(READY, 30000);
  check(!!offReady && Number(offReady[2]) >= 4, 'off: the triggers still load', offReady && offReady[0]);
  const off = await visit('switched-off join');
  check(off.joined, 'off: the bot joins', off.problem);
  check(!off.chat.some((m) => new RegExp(`Hello (again )?${BOT}`).test(m)), 'off: nobody is greeted (ce-welcome skipped, the action refused)');
  check(off.chat.some((m) => m.includes('count=[]')), "off: the example's placeholder is empty");
  check(off.chat.some((m) => /greet failed: .*not active/.test(m)), 'off: on_failure shows "... is not active"');
  const offIntegrations = await consoleCommand(proxy, 'velocityconduit integrations', 3000);
  check(/ConduitExample \(conduit_example\) off in config\.yaml/.test(offIntegrations), 'off: /velocityconduit integrations says so');
  await consoleCommand(proxy, 'velocityconduit history', 3000);
}

// ---- scenario: VeloAuth as published (M33a) -----------------------------------------------------------------------------

const VELOAUTH_TRIGGERS = [
  'triggers:',
  '  va-login:',
  '    on: veloauth_auth_success',
  '    actions:',
  '      - type: message',
  '        message: "va-login method=%auth_method%"',
  '',
].join('\n');
const PASSWORD = 'Conduit-Test-2026';
const loginsIn = (chat) => chat.filter((m) => m.startsWith('va-login method='));

async function veloAuthScenario(plugin, procs) {
  const veloAuth = await veloAuthJar();
  await prepareProxy([plugin.jar, veloAuth.jar]);
  // VeloAuth's default auth server is an external one named "limbo"; survival is a second backend to move to
  patchVelocityToml({ lobby: BACKEND_PORT, survival: SURVIVAL_PORT, limbo: AUTH_PORT });
  const veloAuthConfig = path.join(PROXY, 'plugins', 'veloauth', 'config.yml');
  check(fs.existsSync(veloAuthConfig), "VeloAuth wrote its config.yml on the first start");
  // no premium lookups: they would send the bot's name to Mojang and Ashcon
  const premiumOff = (text) => {
    const section = text.search(/^premium:/m);
    const key = section < 0 ? -1 : text.slice(section).search(/^ {2}check-enabled: true/m);
    return key < 0 ? text : text.slice(0, section + key) + '  check-enabled: false' + text.slice(section + key + '  check-enabled: true'.length);
  };
  fs.writeFileSync(veloAuthConfig, premiumOff(fs.readFileSync(veloAuthConfig, 'utf8')));
  const patched = fs.readFileSync(veloAuthConfig, 'utf8');
  check(/^ {2}check-enabled: false/m.test(patched.slice(patched.search(/^premium:/m))), "VeloAuth's premium lookups are off for the test");
  fs.writeFileSync(path.join(DATA, 'triggers', 'veloauth.yaml'), VELOAUTH_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(AUTH_LIMBO, AUTH_PORT, 'auth'));
  procs.push(await limbo(SURVIVAL_LIMBO, SURVIVAL_PORT, 'survival'));

  const proxy = startProxy('proxy-veloauth.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and VeloAuth');
  const startup = proxy.text;
  console.log('   start-up lines about VeloAuth:\n' + linesAbout(startup, /veloauth/i).split('\n').slice(0, 12).join('\n'));
  check(new RegExp(`VeloAuth ${veloAuth.version.replace(/\./g, '\\.')}: active, through its auth server`).test(startup),
    `start-up: VeloAuth ${veloAuth.version} is active and followed through its auth server`);
  const info = await consoleCommand(proxy, 'velocityconduit integrations info veloauth', 3000);
  check(/through its auth server/.test(info), '/velocityconduit integrations info veloauth says how');

  // 1. a player who never logs in stays on the auth server: no login
  const stranger = await visit('never logs in', { username: BOT + 'x', script: () => sleep(8000) });
  check(stranger.joined, 'a second bot joins (and is held on the auth server)', stranger.problem);
  check(loginsIn(stranger.chat).length === 0, 'no veloauth_auth_success without a login');

  // 2. register: VeloAuth moves the player on, the trigger runs once, offline
  const register = await visit('register', {
    script: async (bot, chat) => {
      await sleep(3000);
      bot.chat(`/register ${PASSWORD} ${PASSWORD}`);
      const end = Date.now() + 15000;
      while (Date.now() < end && loginsIn(chat).length === 0) await sleep(250);
      await sleep(3000);
    },
  });
  check(register.joined, 'the bot joins through VeloAuth', register.problem);
  check(loginsIn(register.chat).length === 1 && loginsIn(register.chat)[0] === 'va-login method=offline',
    'after /register: veloauth_auth_success runs once, %auth_method% offline', JSON.stringify(loginsIn(register.chat)));

  // 3. the next visit: VeloAuth asks for /login again (it keeps no session across a disconnect); then the console sends
  // the player to another server in the same visit, and the trigger must not run twice
  let moved = -1;
  const again = await visit('next visit', {
    script: async (bot, chat) => {
      await sleep(3000);
      bot.chat(`/login ${PASSWORD}`);
      const end = Date.now() + 15000;
      while (Date.now() < end && loginsIn(chat).length === 0) await sleep(250);
      await sleep(2000);
      moved = proxy.mark();
      await consoleCommand(proxy, `send ${BOT} survival`, 6000);
    },
  });
  check(again.joined, 'the bot comes back', again.problem);
  check(loginsIn(again.chat).length >= 1 && loginsIn(again.chat)[0] === 'va-login method=offline', 'the next visit: /login runs it, offline', JSON.stringify(loginsIn(again.chat)));
  check(moved >= 0 && new RegExp(`${BOT} -> survival has connected`).test(proxy.text.slice(moved)), 'in the same visit the player reaches a second server (survival)');
  check(loginsIn(again.chat).length === 1, 'and veloauth_auth_success does not run a second time in that visit', JSON.stringify(loginsIn(again.chat)));

  const history = await consoleCommand(proxy, 'velocityconduit history', 3000);
  // the history folds repeated lines into one with a count (x2); either form means two runs
  const runs = history.split('\n').filter((l) => /ran va-login/.test(l)).reduce((sum, l) => sum + (Number((l.match(/\D(\d+)\s*$/) || [])[1]) || 1), 0);
  check(runs === 2, '/velocityconduit history shows two runs of va-login, one per visit', `${runs}`);
  check(!/observe|Could not ask VeloAuth/i.test(proxy.text), 'no error while asking VeloAuth about its auth server');
}

// ---- the run ------------------------------------------------------------------------------------------------------------

(async () => {
  const procs = [];
  try {
    const plugin = pluginJar();
    console.log(`-- scenario ${SCENARIO}: VelocityConduit ${plugin.version}, bot ${BOT} on ${BOT_VERSION}, working in ${RUN}`);
    if (SCENARIO === 'veloauth') {
      await veloAuthScenario(plugin, procs);
    } else {
      await exampleScenario(plugin, procs);
    }
  } catch (e) {
    check(false, 'the run finished', String(e && e.stack || e));
  } finally {
    for (const proc of procs.reverse()) await proc.stop();
    const failed = results.filter((r) => !r.ok);
    console.log(`\nreal-proxy acceptance (${SCENARIO}): ${results.length - failed.length} passed, ${failed.length} failed (logs in ${RUN})`);
    process.exit(failed.length ? 1 : 0);
  }
})();
