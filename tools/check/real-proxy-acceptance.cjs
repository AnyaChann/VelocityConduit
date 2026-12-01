// Real-proxy acceptance for the public API (M32): the plugin as built and tools/example-addon on a real Velocity, a
// real backend (NanoLimbo) and a bot player (mineflayer), with the example's integration on and then off.
//
// Not part of run.sh / run.ps1 or CI: it downloads Velocity and NanoLimbo (checksums verified) and opens local ports.
//
//   mvn clean package                                        (the plugin: target/velocity-conduit-<version>.jar)
//   npm install --prefix <tmp>/node-tools mineflayer@4.39.0
//   NODE_PATH=<tmp>/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs
//
// The example plugin is built with Maven when tools/example-addon/target has no jar (its pom reads the API of a
// released tag from JitPack; a newer plugin runs it, which is what a server does too).
//
// Environment (all optional):
//   VC_REAL_PROXY_DIR       working folder, outside the repository (default: <os tmp>/vc-real-proxy); downloads are
//                           kept in its cache/, each run starts a fresh run/ with the logs
//   VC_VELOCITY_VERSION     Velocity to download from PaperMC (default 3.5.1), its newest build
//   VC_BOT_VERSION          Minecraft version the bot speaks (default 1.21.4)
//   VC_PROXY_PORT / VC_BACKEND_PORT   local ports (default 25599 / 30066)
// Exit code: 0 every check passed, 1 a check failed, 2 something to set up first.
'use strict';
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { spawn, spawnSync } = require('child_process');

const PROJECT = path.resolve(__dirname, '..', '..');
const WORK = path.resolve(process.env.VC_REAL_PROXY_DIR || path.join(os.tmpdir(), 'vc-real-proxy'));
const CACHE = path.join(WORK, 'cache');
const RUN = path.join(WORK, 'run');
const PROXY = path.join(RUN, 'proxy');
const LIMBO = path.join(RUN, 'limbo');
const DATA = path.join(PROXY, 'plugins', 'velocityconduit');
const VELOCITY_VERSION = process.env.VC_VELOCITY_VERSION || '3.5.1';
const BOT_VERSION = process.env.VC_BOT_VERSION || '1.21.4';
const PROXY_PORT = Number(process.env.VC_PROXY_PORT || 25599);
const BACKEND_PORT = Number(process.env.VC_BACKEND_PORT || 30066);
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

let mineflayer;
try {
  mineflayer = require('mineflayer');
} catch (e) {
  setupFirst('mineflayer is not installed: npm install --prefix <tmp>/node-tools mineflayer@4.39.0, then set NODE_PATH=<tmp>/node-tools/node_modules');
}

// ---- downloads, verified --------------------------------------------------------------------------------------------

const sha256 = (file) => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');

async function download(url, file, expected) {
  if (fs.existsSync(file) && sha256(file) === expected) return file;
  const response = await fetch(url);
  if (!response.ok) throw new Error(`download ${url}: HTTP ${response.status}`);
  const bytes = Buffer.from(await response.arrayBuffer());
  const actual = crypto.createHash('sha256').update(bytes).digest('hex');
  if (actual !== expected) throw new Error(`download ${url}: sha256 ${actual}, expected ${expected}`);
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

function start(name, cwd, args, logFile) {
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
  proc.stop = async (cmd) => {
    if (proc.exited) return;
    if (cmd) proc.send(cmd); else child.kill();
    const end = Date.now() + 30000;
    while (!proc.exited && Date.now() < end) await sleep(200);
    if (!proc.exited) child.kill('SIGKILL');
  };
  console.log(`-- started ${name}`);
  return proc;
}

const startProxy = (log) => start('Velocity', PROXY, ['-Xmx768M', '-Dterminal.jline=false', '-Dterminal.ansi=false', '-jar', 'velocity.jar'], log);
const DONE = /Done \(/;
const READY = /VelocityConduit (\S+) is ready with (\d+) triggers/;

function patchVelocityToml() {
  const file = path.join(PROXY, 'velocity.toml');
  let s = fs.readFileSync(file, 'utf8');
  s = s.replace(/^bind = .*$/m, `bind = "127.0.0.1:${PROXY_PORT}"`)
    .replace(/^online-mode = .*$/m, 'online-mode = false')
    .replace(/^player-info-forwarding-mode = .*$/m, 'player-info-forwarding-mode = "none"');
  // one backend, and no forced hosts pointing at servers that are not there
  s = s.replace(/\[servers\][\s\S]*?(?=\n\[forced-hosts\])/, `[servers]\nlobby = "127.0.0.1:${BACKEND_PORT}"\ntry = ["lobby"]\n`);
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

function writeLimboSettings(jar) {
  // NanoLimbo's own defaults, on a local port and without epoll (Windows)
  const s = zipEntry(jar, 'settings.yml').toString('utf8')
    .replace(/^ {2}port: \d+/m, `  port: ${BACKEND_PORT}`)
    .replace(/^ {2}transportType: \w+/m, '  transportType: NIO');
  fs.writeFileSync(path.join(LIMBO, 'settings.yml'), s);
}

// ---- the definitions --------------------------------------------------------------------------------------------------

// the triggers of ConduitHook's Javadoc, named so they do not clash with default.yaml
const TRIGGERS_ON = [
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
const TRIGGERS_OFF_EXTRA = [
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

// ---- the player and the console -----------------------------------------------------------------------------------------

function joinOnce(label, stayMs = 7000) {
  return new Promise((resolve) => {
    const chat = [];
    let problem = null;
    let joined = false;
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: PROXY_PORT, username: BOT, auth: 'offline', version: BOT_VERSION });
    bot.on('messagestr', (m) => { chat.push(m); });
    bot.on('kicked', (r) => { problem = typeof r === 'string' ? r : JSON.stringify(r); });
    bot.on('error', (e) => { problem = problem || String(e && e.message || e); });
    // login, not spawn: NanoLimbo never sends what mineflayer waits for before spawn
    bot.once('login', async () => {
      joined = true;
      await sleep(stayMs);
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

const aboutExample = (text) => text.split('\n').filter((l) => /ConduitExample|conduit[-_]example/i.test(l)).map((l) => '     ' + l).join('\n');

// ---- the run ------------------------------------------------------------------------------------------------------------

(async () => {
  let limbo = null;
  let proxy = null;
  try {
    const plugin = pluginJar();
    const example = exampleJar();
    fs.mkdirSync(CACHE, { recursive: true });
    fs.rmSync(RUN, { recursive: true, force: true });
    fs.mkdirSync(path.join(PROXY, 'plugins'), { recursive: true });
    fs.mkdirSync(LIMBO, { recursive: true });
    fs.copyFileSync(await velocityJar(), path.join(PROXY, 'velocity.jar'));
    const limboJar = await download(LIMBO_URL, path.join(CACHE, 'NanoLimbo-1.14.0.jar'), LIMBO_SHA256);
    fs.copyFileSync(limboJar, path.join(LIMBO, 'NanoLimbo.jar'));
    fs.copyFileSync(plugin.jar, path.join(PROXY, 'plugins', path.basename(plugin.jar)));
    fs.copyFileSync(example, path.join(PROXY, 'plugins', path.basename(example)));
    writeLimboSettings(path.join(LIMBO, 'NanoLimbo.jar'));
    console.log(`-- VelocityConduit ${plugin.version}, bot ${BOT} on ${BOT_VERSION}, working in ${RUN}`);

    // 0. a first start writes velocity.toml and VelocityConduit's data folder
    proxy = startProxy('proxy-first.log');
    check(!!(await proxy.waitFor(DONE, 120000)), 'first start: Velocity finishes starting');
    await proxy.stop('end');
    proxy = null;
    patchVelocityToml();
    const triggersFile = path.join(DATA, 'triggers', 'conduit-example.yaml');
    check(fs.existsSync(path.dirname(triggersFile)), 'VelocityConduit made its triggers/ folder');

    limbo = start('NanoLimbo', LIMBO, ['-jar', 'NanoLimbo.jar'], 'limbo.log');
    check(!!(await limbo.waitFor(/started|listening|bind|Limbo/i, 60000)), 'the backend (NanoLimbo) starts');

    // 1. the integration is on
    proxy = startProxy('proxy-on.log');
    check(!!(await proxy.waitFor(DONE, 120000)), 'Velocity starts with both plugins');
    const startup = proxy.text;
    console.log('   startup lines about ConduitExample:\n' + aboutExample(startup));
    check(/ConduitExample[^\n]*active/i.test(startup), 'start-up lists ConduitExample as an active integration');
    const ready = await proxy.waitFor(READY, 30000);
    check(!!ready && ready[1] === plugin.version, `ConduitReadyEvent reaches the example (VelocityConduit ${plugin.version} is ready)`, ready && ready[0]);
    check(!/Exception|ERROR/.test(startup.split('\n').filter((l) => /conduit/i.test(l)).join('\n')), 'no error or exception from either plugin at start-up');

    fs.writeFileSync(triggersFile, TRIGGERS_ON);
    const reload = await consoleCommand(proxy, 'velocityconduit reload', 5000);
    check(/Successfully reloaded \d+ command\(s\) and 2 trigger/.test(reload), 'a reload loads the triggers that use the example');

    const first = await joinOnce('first join');
    check(first.joined, 'the bot joins through the proxy', first.problem);
    check(first.chat.some((m) => m.includes(`Hello ${BOT}`) && !m.includes('greeted')), "the example's action greets the player");
    check(first.chat.some((m) => m.includes(`Hello ${BOT} (greeted 1 times)`)), "the example's event runs ce-thank-them with its value and the placeholder (1)");

    const second = await joinOnce('second join');
    check(second.joined && !second.chat.some((m) => m.includes(`Hello ${BOT}`)), "second join: the example's condition (greeted before) skips ce-welcome");

    const history = await consoleCommand(proxy, 'velocityconduit history', 3000);
    check(/ran ce-welcome/.test(history) && /ran ce-thank-them/.test(history) && /skipped ce-welcome/.test(history), '/velocityconduit history shows both runs and the skip');
    await consoleCommand(proxy, 'velocityconduit integrations', 3000);
    await proxy.stop('end');
    proxy = null;

    // 2. integrations.conduit_example: off, and a restart
    const configFile = path.join(DATA, 'config.yaml');
    fs.writeFileSync(configFile, fs.readFileSync(configFile, 'utf8').replace(/^integrations:\r?\n/m, (m) => m + '  conduit_example: off\n'));
    fs.writeFileSync(triggersFile, TRIGGERS_ON + TRIGGERS_OFF_EXTRA);

    proxy = startProxy('proxy-off.log');
    check(!!(await proxy.waitFor(DONE, 120000)), 'off: Velocity starts');
    const offStartup = proxy.text;
    console.log('   startup lines about ConduitExample:\n' + aboutExample(offStartup));
    check(/ConduitExample: Off in config\.yaml/.test(offStartup), 'off: start-up reports ConduitExample as off in config.yaml');
    const offReady = await proxy.waitFor(READY, 30000);
    check(!!offReady && Number(offReady[2]) >= 4, 'off: the triggers still load', offReady && offReady[0]);
    const off = await joinOnce('switched-off join');
    check(off.joined, 'off: the bot joins', off.problem);
    check(!off.chat.some((m) => new RegExp(`Hello (again )?${BOT}`).test(m)), 'off: nobody is greeted (ce-welcome skipped, the action refused)');
    check(off.chat.some((m) => m.includes('count=[]')), "off: the example's placeholder is empty");
    check(off.chat.some((m) => /greet failed: .*not active/.test(m)), 'off: on_failure shows "... is not active"');
    const offIntegrations = await consoleCommand(proxy, 'velocityconduit integrations', 3000);
    check(/ConduitExample \(conduit_example\) off in config\.yaml/.test(offIntegrations), 'off: /velocityconduit integrations says so');
    await consoleCommand(proxy, 'velocityconduit history', 3000);
  } catch (e) {
    check(false, 'the run finished', String(e && e.stack || e));
  } finally {
    if (proxy) await proxy.stop('end');
    if (limbo) await limbo.stop();
    const failed = results.filter((r) => !r.ok);
    console.log(`\nreal-proxy acceptance: ${results.length - failed.length} passed, ${failed.length} failed (logs in ${RUN})`);
    process.exit(failed.length ? 1 : 0);
  }
})();
