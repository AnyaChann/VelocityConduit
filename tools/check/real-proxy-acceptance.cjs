// Real-proxy acceptance: the plugin as built on a real Velocity, with real backends (NanoLimbo) and a bot player
// (mineflayer). The scenarios:
//
//   example   (default) the public API (M32): tools/example-addon's action, event, placeholder and condition, with its
//             integration on and then off; Velocity 3.5.1 by default
//   veloauth  M33a: VeloAuth as published on Modrinth, followed through its auth server: no login before /register,
//             veloauth_auth_success once per visit with %auth_method% offline, again on the next visit, not twice when
//             the player moves on in the same visit; Velocity 4.3.1 by default (VeloAuth needs it)
//   luckperms M33b: LuckPerms from Modrinth: its placeholders, the luckperms_group condition and the group events, with
//             groups changed by LuckPerms' own console command
//   bedrock   M33c: Floodgate (or, with VC_BEDROCK_WITH=geyser, Geyser alone) from GeyserMC: the integration binds to
//             it and a Java player reads as one (a bot cannot play Bedrock)
//   miniplaceholders  M33d: MiniPlaceholders from Modrinth: a message tag resolved through it, answered by the expansion
//             this plugin registers with it (both ways at once)
//   maintenance  M33e: kennytv's Maintenance from Modrinth: maintenance on and off, for the network and one server,
//             through its own console command
//   limboauth M33f: LimboAuth (with LimboAPI) from Modrinth: no login without one; /register, a remembered visit and,
//             after a restart, /login each run limboauth_auth_success once, with register, session and login
//   authmevelocity  M33f: AuthMeVelocity from Modrinth binds (a login needs AuthMe on a Paper backend: for a person)
//   libertybans  M33g: LibertyBans from Modrinth: warn, a timed ban and unban from its console commands run
//             libertybans_punished and libertybans_pardoned with their values
//   librelogin  M38c: LibreLogin from Modrinth: nothing without a login, /register and /login each run
//             librelogin_auth_success once, with register and login, and so does a remembered session
//   nuvotifier  M38c: NuVotifier from its GitHub release: its own test vote runs nuvotifier_vote for a voter who is offline
//   ajqueue   M38c: ajQueue from Modrinth: a player waits for a paused server (place, server, condition), then is sent
//   vanish    M38c: SayanVanish from Modrinth: hidden and shown by its proxy command, one event per change, and a
//             "left the network" message that keeps quiet about a hidden player
//   tab       M38c: TAB from Modrinth: this plugin's placeholders in TAB's header, also after /tab reload
//   state     M40f: the players' state through an upgrade and back: 1.10.1 as released, this build, killed in between,
//             1.10.1 again, this build again; nobody gets a once-only trigger twice or is new a second time. The hidden
//             files 1.10.1 kept are taken over too: an edited language file and an emptied folder stay as they are
//   presets   M38: a new proxy; a first-join welcome added from a preset in Weditor (laptop and phone) and in chat, and
//             the next new player is greeted; also needs playwright, with its Chromium
//   defaults  the examples of a new server: a player types each command and nobody else sees it; then the triggers are
//             switched on, for one who is new, changes server, is told no and whose server stops
//   overview  M40a: Weditor's first page on a proxy in use: a player comes, one trigger runs and one fails, and the open
//             page follows by itself; the failed one is named with its reason, here and by /vc check, until the file is
//             changed; also needs playwright
//   codes     a console action is saved with a one-time code: Weditor calls it confirmed only when the console really did it,
//             also from the other tab, and not when the draft was discarded or the code ran out. Then nobody does anything, and
//             the session runs to its end; also needs playwright
//   show      M40b: Show me with two players online: one looks at a trigger in chat and the console shows it to the other in
//             Weditor; only that one sees it, nobody is moved, no command runs and a once-only trigger is not used up;
//             also needs playwright
//   animation  M41: animations as five versions of the game get them (1.8.8 to 1.21.4): typed in its time, never dark in
//             between, counted, together; for a server, for who comes and goes and moves; and one that is played for a
//             player while it is made in Weditor, saved, and then run by its command; also needs playwright
//   audience  M41: an animation that 300 players see at once: that each of them gets every moment of it, and what the
//             proxy needs for one that is mostly still and for the dearest there is, a title whose letters all change their
//             colour 20 times a second. With more players (VC_CROWD_PLAYERS): that all of them get as many moments, and
//             that the proxy does not need more for them. A measurement as well: run it with nothing else busy
//   stop      M40e: a backend that is killed, one that is stopped, and one that only drops a player: the first two send its
//             players to a lobby that answers, with a message, the third is left to Velocity; and a command with several
//             servers, one of them down
//   commands  M43c: what players type: one command in several ways, subcommands of subcommands, a question before it runs, a
//             wait, once for each player, lists, private messages and their answers, a switch, a blocked command, and what the
//             game is told of all that; with a new game and with one from 1.12
//   actions   M43d: actions for others, only if, choose, random, repeat, for_each, wait_for, stop, log, variables of the network,
//             links, words, cookies, and a server_command to a server that has no VelocityConduit
//   events    M43e: turned away at login, the first server, a cookie, the line in the server list (also for 200 who ask at
//             once), words in the chat, a command that is over, every new condition, a server that goes down and comes back
//   overload  M43b: everything at once. A hundred players come together, each with a loop that never ends and one with a loop
//             that never pauses; all of them type a slow command again and again while the server they are on is killed; then
//             half of them leave. Nothing is lost, nothing comes twice, and /vc load says who costs what
//   pictures  M39: the pictures of the README and the Modrinth page, taken from a small network that really ran: two
//             servers, LuckPerms, players who joined. Also needs playwright. VC_PICTURES_DIR says where they go
//             (default: run/pictures); look at them before they replace the ones in docs/images
//   cost      M39c: what the plugin costs the proxy, measured from inside by a small plugin of its own (fixtures/
//             cost-probe): start-up time and memory with and without it, CPU while nobody is on, and the time a join
//             takes with 0, 10 and 100 triggers. A measurement: run it with nothing else busy. VC_COST_STARTS says how
//             many starts of each kind (default 5)
//   crowd     M40f: 300 players at once, 100 triggers, 100,000 players known from before and 512 MB: memory and CPU with and
//             without the plugin, reminders for everyone, Weditor open with the list of players, and everybody leaving.
//             A measurement too, and it needs playwright. VC_CROWD_PLAYERS (default 300), VC_CROWD_ROUNDS of each kind
//             (default 3)
//
// Not part of run.sh / run.ps1 or CI: it downloads Velocity, NanoLimbo and the plugins (checksums verified; LuckPerms
// downloads its own libraries on its first start) and opens local ports.
//
//   mvn clean package                                        (the plugin: target/velocity-conduit-<version>.jar)
//   npm install --prefix <tmp>/node-tools mineflayer@4.39.0
//   NODE_PATH=<tmp>/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs [example|veloauth|luckperms|bedrock|miniplaceholders|maintenance|limboauth|authmevelocity|libertybans|librelogin|nuvotifier|ajqueue|vanish|tab|state|presets|defaults|overview|codes|show|animation|audience|stop|commands|overload|pictures|cost|crowd]
//
// The example plugin is built with Maven when tools/example-addon/target has no jar (its pom reads the API of a
// released tag from JitPack; a newer plugin runs it, which is what a server does too).
//
// Environment (all optional):
//   VC_REAL_PROXY_DIR       working folder, outside the repository (default: <os tmp>/vc-real-proxy); downloads are
//                           kept in its cache/, each run starts a fresh run/ with the logs
//   VC_VELOCITY_VERSION     Velocity to download from PaperMC (default: 3.5.1; 4.3.1 for veloauth and maintenance; 4.4.1 for limboauth,
//                           whose current LimboAPI refuses 4.3.1)
//   VC_VELOAUTH_VERSION     VeloAuth version on Modrinth (default: its newest release)
//   VC_LUCKPERMS_VERSION    LuckPerms version on Modrinth, as Modrinth names it (default: its newest release)
//   VC_BOT_VERSION          Minecraft version the bot speaks (default 1.21.4)
//   VC_PROXY_PORT / VC_BACKEND_PORT   local ports (default 25599 / 30066; the veloauth scenario also uses the next two)
// Exit code: 0 every check passed, 1 a check failed, 2 something to set up first.
'use strict';
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { fork, spawn, spawnSync } = require('child_process');
const times = require('./timed.cjs');

const SCENARIOS = ['example', 'veloauth', 'luckperms', 'bedrock', 'miniplaceholders', 'maintenance', 'limboauth', 'authmevelocity', 'libertybans',
  'librelogin', 'nuvotifier', 'ajqueue', 'vanish', 'tab', 'state', 'presets', 'defaults', 'overview', 'codes', 'show', 'animation', 'audience', 'stop', 'commands', 'actions', 'events', 'overload', 'pictures', 'cost', 'crowd'];
const SCENARIO = process.argv[2] || 'example';
const GROUP = 'crowd-group'; // not a scenario: some players of a large crowd, in a program of their own (crowdGroup)
const PROJECT = path.resolve(__dirname, '..', '..');
const WORK = path.resolve(process.env.VC_REAL_PROXY_DIR || path.join(os.tmpdir(), 'vc-real-proxy'));
const CACHE = path.join(WORK, 'cache');
const RUN = path.join(WORK, 'run');
const PROXY = path.join(RUN, 'proxy');
const LIMBO = path.join(RUN, 'limbo');
const AUTH_LIMBO = path.join(RUN, 'limbo-auth');
const SURVIVAL_LIMBO = path.join(RUN, 'limbo-survival');
const DATA = path.join(PROXY, 'plugins', 'velocityconduit');
// VeloAuth, Maintenance 5.1, LimboAPI 1.2 and what TAB needs for its scoreboard ask for Velocity 4 (on 3.5.1 Maintenance 5.1
// does not load, it is built for Adventure 5, and the other two say so)
const VELOCITY_VERSION = process.env.VC_VELOCITY_VERSION
  || (['limboauth', 'tab'].includes(SCENARIO) ? '4.4.1' : ['veloauth', 'maintenance'].includes(SCENARIO) ? '4.3.1' : '3.5.1');
const BOT_VERSION = process.env.VC_BOT_VERSION || '1.21.4';
const PROXY_PORT = Number(process.env.VC_PROXY_PORT || 25599);
const BACKEND_PORT = Number(process.env.VC_BACKEND_PORT || 30066);
const AUTH_PORT = BACKEND_PORT + 1;
const SURVIVAL_PORT = BACKEND_PORT + 2;
// NanoLimbo has no published checksum: this one was taken from the v1.14.0 release asset on 2026-12-01
const LIMBO_URL = 'https://github.com/Nan1t/NanoLimbo/releases/download/v1.14.0/NanoLimbo.jar';
const LIMBO_SHA256 = '5d821d704271022dff02db6480be35852b071454677c5002a6bc2f022c995113';
// NuVotifier is not on Modrinth: the 2.7.3 release asset, its checksum taken on 2026-12-24 (none is published)
const NUVOTIFIER_URL = 'https://github.com/NuVotifier/NuVotifier/releases/download/v2.7.3/nuvotifier.jar';
const NUVOTIFIER_SHA256 = '5fe5457e9ba7989dc9446f522a690e4e877236ba2fc5e90ed66fad33d3c69f39';
// the last release that keeps its players in state.json alone; the checksum is the one GitHub lists for the asset
const JSON_RELEASE_URL = 'https://github.com/AnyaChann/VelocityConduit/releases/download/v1.10.1/velocity-conduit-1.10.1.jar';
const JSON_RELEASE_SHA256 = 'f6c2063472b5dde4f5e778ea2de0b9ddfa22782a3e294188a710405e3d60e045';
const EXAMPLE_JAR = path.join(PROJECT, 'tools', 'example-addon', 'target', 'conduit-example-1.0.0.jar');
const BOT = 'CB' + String(Date.now()).slice(-8);

const results = [];
function check(ok, name, detail) {
  results.push({ ok, name });
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' -> ' + detail : ''}`);
}
const soon = times.soons((line, detail) => console.log(line + (detail ? ' -> ' + detail : ''))); // the same for how long something takes
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
function setupFirst(message) {
  console.error(`SETUP ${message}`);
  process.exit(2);
}

if (SCENARIO !== GROUP && !SCENARIOS.includes(SCENARIO)) setupFirst(`unknown scenario '${SCENARIO}': use one of ${SCENARIOS.join(', ')}`);

let mineflayer;
try {
  if (SCENARIO !== GROUP) mineflayer = require('mineflayer');
} catch (e) {
  setupFirst('mineflayer is not installed: npm install --prefix <tmp>/node-tools mineflayer@4.39.0, then set NODE_PATH=<tmp>/node-tools/node_modules');
}

// ---- downloads, verified --------------------------------------------------------------------------------------------

const digest = (algorithm, bytes) => crypto.createHash(algorithm).update(bytes).digest('hex');

/** A site that does not answer at once is asked twice more: one lost connection is no fault of the plugin. */
async function fetch(url) {
  for (let tries = 1; ; tries++) {
    try {
      return await globalThis.fetch(url);
    } catch (e) {
      if (tries === 3) throw new Error(`${new URL(url).host} does not answer: ${e.cause && e.cause.code || e.message}`);
      await sleep(3000 * tries);
    }
  }
}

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
/**
 * A Velocity plugin from Modrinth: its newest release (or the version `wanted`; `*` takes the newest of any kind, for a
 * plugin that only publishes betas), its primary file, sha512 as Modrinth lists it.
 */
async function modrinthJar(project, label, wanted) {
  const response = await fetch(`https://api.modrinth.com/v2/project/${project}/version?loaders=%5B%22velocity%22%5D`);
  if (!response.ok) throw new Error(`${label}: HTTP ${response.status} from Modrinth`);
  const versions = await response.json();
  const version = versions.find((v) => (wanted === '*' ? true : wanted ? v.version_number === wanted : v.version_type === 'release'));
  if (!version) throw new Error(`${label} ${wanted || 'release'} is not on Modrinth`);
  const file = version.files.find((f) => f.primary) || version.files[0];
  console.log(`-- ${label} ${version.version_number} (${file.filename})`);
  return { version: version.version_number, jar: await download(file.url, path.join(CACHE, `${project}-${version.version_number}.jar`), file.hashes.sha512, 'sha512') };
}

const veloAuthJar = () => modrinthJar('veloauth', 'VeloAuth', process.env.VC_VELOAUTH_VERSION);
const luckPermsJar = () => modrinthJar('luckperms', 'LuckPerms', process.env.VC_LUCKPERMS_VERSION);
const miniPlaceholdersJar = () => modrinthJar('miniplaceholders', 'MiniPlaceholders', process.env.VC_MINIPLACEHOLDERS_VERSION);
const maintenanceJar = () => modrinthJar('maintenance', 'Maintenance', process.env.VC_MAINTENANCE_VERSION);
// Elytrium publishes LimboAPI and LimboAuth as betas on Modrinth; the last "release" of LimboAPI does not run on Velocity 4
const limboApiJar = () => modrinthJar('limboapi', 'LimboAPI', process.env.VC_LIMBOAPI_VERSION || '*');
const limboAuthJar = () => modrinthJar('limboauth', 'LimboAuth', process.env.VC_LIMBOAUTH_VERSION || '*');
const authMeVelocityJar = () => modrinthJar('authmevelocity', 'AuthMeVelocity', process.env.VC_AUTHMEVELOCITY_VERSION);
const libertyBansJar = () => modrinthJar('libertybans', 'LibertyBans', process.env.VC_LIBERTYBANS_VERSION);
const libreLoginJar = () => modrinthJar('libre-login', 'LibreLogin', process.env.VC_LIBRELOGIN_VERSION);
// ajQueue publishes its builds for Velocity as betas
const ajQueueJar = () => modrinthJar('ajqueue', 'ajQueue', process.env.VC_AJQUEUE_VERSION || '*');
const sayanVanishJar = () => modrinthJar('sayanvanish', 'SayanVanish', process.env.VC_SAYANVANISH_VERSION);
const tabJar = () => modrinthJar('tab-was-taken', 'TAB', process.env.VC_TAB_VERSION);
const scoreboardApiJar = () => modrinthJar('velocityscoreboardapi', 'VelocityScoreboardAPI', process.env.VC_SCOREBOARD_API_VERSION);

/** Floodgate or Geyser for Velocity from GeyserMC's download API (not on Modrinth for Velocity): the newest build, sha256 as listed. */
async function geyserMcJar(project) {
  const response = await fetch(`https://download.geysermc.org/v2/projects/${project}/versions/latest/builds/latest`);
  if (!response.ok) throw new Error(`${project}: HTTP ${response.status} from GeyserMC`);
  const build = await response.json();
  const file = build.downloads.velocity;
  console.log(`-- ${project} ${build.version} build ${build.build}`);
  const url = `https://download.geysermc.org/v2/projects/${project}/versions/${build.version}/builds/${build.build}/downloads/velocity`;
  return { version: build.version, jar: await download(url, path.join(CACHE, `${project}-velocity-${build.version}-${build.build}.jar`), file.sha256) };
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
    if (!proc.exited) await proc.kill();
  };
  /** Ends it without a word, as a crash or a power cut does. */
  proc.kill = async () => {
    if (process.platform === 'win32') spawnSync('taskkill', ['/pid', String(child.pid), '/T', '/F']);
    else child.kill('SIGKILL');
    for (const end = Date.now() + 10000; !proc.exited && Date.now() < end;) await sleep(100);
  };
  console.log(`-- started ${name}`);
  return proc;
}

const startProxy = (log, heap = '768M') => start('Velocity', PROXY, [`-Xmx${heap}`, '-Dterminal.jline=false', '-Dterminal.ansi=false', '-jar', 'velocity.jar'], log);
const DONE = /Done \(/;
const READY = /VelocityConduit (\S+) is ready with (\d+) triggers/;

/** Points the proxy at the given backends ({name: port}); players try `lobby` first. */
function patchVelocityToml(servers) {
  const file = path.join(PROXY, 'velocity.toml');
  let s = fs.readFileSync(file, 'utf8');
  s = s.replace(/^bind = .*$/m, `bind = "127.0.0.1:${PROXY_PORT}"`)
    .replace(/^online-mode = .*$/m, 'online-mode = false')
    // the bots all come from one address
    .replace(/^login-ratelimit = .*$/m, 'login-ratelimit = 0')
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
async function limbo(dir, port, label, players = 100) {
  fs.mkdirSync(dir, { recursive: true });
  const jar = path.join(dir, 'NanoLimbo.jar');
  fs.copyFileSync(await download(LIMBO_URL, path.join(CACHE, 'NanoLimbo-1.14.0.jar'), LIMBO_SHA256), jar);
  const s = zipEntry(jar, 'settings.yml').toString('utf8')
    .replace(/^ {2}port: \d+/m, `  port: ${port}`)
    .replace(/^maxPlayers: \d+/m, `maxPlayers: ${players}`)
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
  // M34a: the start-up log lists what is installed in one line ("Installed: ConduitExample 1.0.0")
  check(/Installed: [^\n]*ConduitExample|ConduitExample[^\n]*active/i.test(startup), 'start-up lists ConduitExample as an active integration');
  const ready = await proxy.waitFor(READY, 30000);
  check(!!ready && ready[1] === plugin.version, `ConduitReadyEvent reaches the example (VelocityConduit ${plugin.version} is ready)`, ready && ready[0]);
  check(!/Exception|ERROR/.test(startup.split('\n').filter((l) => /conduit/i.test(l)).join('\n')), 'no error or exception from either plugin at start-up');

  fs.writeFileSync(triggersFile, EXAMPLE_TRIGGERS_ON);
  const reload = await consoleCommand(proxy, 'velocityconduit reload', 5000);
  // M34b: a reload says what it loaded and what changed ("Reloaded 1 command and 2 triggers: 2 triggers added.")
  check(/(?:Successfully reloaded|Reloaded) \d+ commands? and 2 trigger/.test(reload), 'a reload loads the triggers that use the example');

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
  check(/Switched off in config\.yaml: [^\n]*ConduitExample|ConduitExample: Off in config\.yaml/.test(offStartup), 'off: start-up reports ConduitExample as off in config.yaml');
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
  check(new RegExp(`VeloAuth ${veloAuth.version.replace(/\./g, '\\.')}(: active, | \\()through its auth server`).test(startup),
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

// ---- scenario: LuckPerms (M33b) -----------------------------------------------------------------------------------------

const LUCKPERMS_TRIGGERS = [
  'triggers:',
  '  lp-show:',
  '    on: join',
  '    actions:',
  '      - type: message',
  '        message: "lp group=%luckperms_group% prefix=[%luckperms_prefix%] meta=[%luckperms_meta:rank-color%]"',
  '  lp-vip:',
  '    on: join',
  '    conditions:',
  '      - luckperms_group: vip',
  '    actions:',
  '      - type: message',
  '        message: "lp is-vip"',
  '  lp-added:',
  '    on: luckperms_group_added',
  '    actions:',
  '      - type: message',
  '        message: "lp added=%luckperms_changed_group%"',
  '  lp-removed:',
  '    on: luckperms_group_removed',
  '    actions:',
  '      - type: message',
  '        message: "lp removed=%luckperms_changed_group%"',
  // the blank event (M37): only its condition starts it
  '  lp-met:',
  '    on: conditions_met',
  '    conditions:',
  '      - luckperms_group: vip',
  '    actions:',
  '      - type: message',
  '        message: "lp met by=%trigger%"',
  '',
].join('\n');
const lpLines = (chat) => chat.filter((m) => m.startsWith('lp '));
const lpMet = (chat) => lpLines(chat).filter((m) => m === 'lp met by=conditions_met').length;

async function luckPermsScenario(plugin, procs) {
  const luckPerms = await luckPermsJar();
  await prepareProxy([plugin.jar, luckPerms.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'luckperms.yaml'), LUCKPERMS_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));

  const proxy = startProxy('proxy-luckperms.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and LuckPerms');
  const version = luckPerms.version.replace(/^v/, '').replace(/-velocity$/, '');
  console.log('   start-up lines about LuckPerms:\n' + linesAbout(proxy.text, /(\[OK\]|Installed:) LuckPerms|LuckPerms[^\n]*(active|incompatible|not installed)/i));
  check(new RegExp(`(\\[OK\\]|Installed:) LuckPerms ${version.replace(/\./g, '\\.')}(: active|\\s|$)`, 'm').test(proxy.text), `start-up: LuckPerms ${version} is active`);
  check(!/Integration LuckPerms|LuckPerms: a call failed/.test(proxy.text), 'no integration error at start-up');

  // a group with a prefix and a meta value, made with LuckPerms' own console command
  await consoleCommand(proxy, 'lpv creategroup vip', 4000);
  await consoleCommand(proxy, 'lpv group vip meta setprefix 100 "&6[VIP]"', 3000);
  await consoleCommand(proxy, 'lpv group vip meta set rank-color gold', 3000);

  // 1. a new player: the default group; then a group added and removed while they are online
  const met = [];
  const first = await visit('first visit', {
    script: async (bot, chat) => {
      await sleep(3000);
      met.push(lpMet(chat));
      await consoleCommand(proxy, `lpv user ${BOT} parent add vip`, 4000);
      met.push(lpMet(chat));
      await consoleCommand(proxy, `lpv user ${BOT} parent remove vip`, 4000);
      met.push(lpMet(chat));
      await consoleCommand(proxy, `lpv user ${BOT} parent add vip`, 4000);
      met.push(lpMet(chat));
      await consoleCommand(proxy, `lpv user ${BOT} parent remove vip`, 4000);
    },
  });
  check(first.joined, 'the bot joins', first.problem);
  check(lpLines(first.chat).includes('lp group=default prefix=[] meta=[]'), 'placeholders for a new player: group default, no prefix, no meta', JSON.stringify(lpLines(first.chat)));
  check(!lpLines(first.chat).includes('lp is-vip'), 'luckperms_group: vip is not met for them');
  check(lpLines(first.chat).includes('lp added=vip'), 'lpv user … parent add vip runs luckperms_group_added with the group');
  check(lpLines(first.chat).includes('lp removed=vip'), 'lpv user … parent remove vip runs luckperms_group_removed');
  check(met.join() === '0,1,1,2', 'on: conditions_met runs once when the group makes its condition true, and again only after it was false', met.join());

  // 2. set while they are away: no event; on the next visit everything reads vip
  const offlineMark = proxy.mark();
  await consoleCommand(proxy, `lpv user ${BOT} parent set vip`, 5000);
  const second = await visit('second visit');
  check(second.joined, 'the bot comes back', second.problem);
  check(!lpLines(second.chat).some((m) => m.startsWith('lp added=') || m.startsWith('lp removed=')), 'a change while the player is offline runs no event');
  check(lpLines(second.chat).includes('lp group=vip prefix=[[VIP]] meta=[gold]'),
    'the next visit: %luckperms_group% vip, %luckperms_prefix% as plain text, %luckperms_meta:rank-color% gold', JSON.stringify(lpLines(second.chat)));
  check(lpLines(second.chat).includes('lp is-vip'), 'luckperms_group: vip is met (vip through the condition)');
  check(lpMet(second.chat) === 1, 'on: conditions_met runs once for a player who joins with its condition already true', String(lpMet(second.chat)));
  check(!/LuckPerms: a call failed|Integration LuckPerms/.test(proxy.text.slice(offlineMark)), 'no integration error during the run');
  await consoleCommand(proxy, 'velocityconduit integrations info luckperms', 3000);
}

// ---- scenario: Bedrock players, Floodgate (M33c) -------------------------------------------------------------------------

const BEDROCK_TRIGGERS = [
  'triggers:',
  '  bd-java:',
  '    on: join',
  '    conditions:',
  '      - bedrock: false',
  '    actions:',
  '      - type: message',
  '        message: "bd java"',
  '  bd-bedrock:',
  '    on: join',
  '    conditions:',
  '      - bedrock: true',
  '    actions:',
  '      - type: message',
  '        message: "bd bedrock"',
  '  bd-show:',
  '    on: join',
  '    actions:',
  '      - type: message',
  '        message: "bd device=[%bedrock_device%] input=[%bedrock_input%] name=[%bedrock_username%]"',
  '',
].join('\n');

// A bot speaks Java Edition only: this proves the binding to the real Floodgate and the Java side of every answer; a
// Bedrock client is for a person (docs/M33_ACCEPTANCE.md).
async function bedrockScenario(plugin, procs) {
  // VC_BEDROCK_WITH=geyser runs Geyser alone instead of Floodgate (Geyser also listens for Bedrock clients on UDP 19132)
  const source = process.env.VC_BEDROCK_WITH === 'geyser' ? 'Geyser' : 'Floodgate';
  const bedrockPlugin = await geyserMcJar(source === 'Geyser' ? 'geyser' : 'floodgate');
  await prepareProxy([plugin.jar, bedrockPlugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'bedrock.yaml'), BEDROCK_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));

  const proxy = startProxy('proxy-bedrock.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), `Velocity starts with VelocityConduit and ${source}`);
  console.log('   start-up lines about Bedrock:\n' + linesAbout(proxy.text, /Bedrock \(Floodgate or Geyser\)/));
  check(new RegExp(`(\\[OK\\]|Installed:) Bedrock \\(Floodgate or Geyser\\) [^\\n]*(: active, |\\()through ${source}`).test(proxy.text), `start-up: the Bedrock integration is active, through ${source}`);
  const visitResult = await visit('a Java player');
  check(visitResult.joined, 'the (Java) bot joins', visitResult.problem);
  const lines = visitResult.chat.filter((m) => m.startsWith('bd '));
  check(lines.includes('bd java') && !lines.includes('bd bedrock'), `${source} says the bot is not a Bedrock player: bedrock: false is met, bedrock: true is not`, JSON.stringify(lines));
  check(lines.includes('bd device=[] input=[] name=[]'), 'its Bedrock placeholders are empty for a Java player');
  check(!/Bedrock \(Floodgate or Geyser\): a call failed|Integration Bedrock/.test(proxy.text), `no error while asking ${source}`);
  await consoleCommand(proxy, 'velocityconduit integrations info bedrock', 3000);
}

// ---- scenario: MiniPlaceholders (M33d) ----------------------------------------------------------------------------------

const MINIPLACEHOLDERS_TRIGGERS = [
  'triggers:',
  '  mp-show:',
  '    on: join',
  '    actions:',
  '      - type: message',
  '        message: "mp name=<velocityconduit_player_name> literal=%player_name%"',
  '  mp-legacy:',
  '    on: join',
  '    actions:',
  '      - type: message',
  '        message: "&7mp legacy <velocityconduit_player_name>"',
  '',
].join('\n');

// Both ways at once: this plugin's message asks MiniPlaceholders for <velocityconduit_player_name>, which MiniPlaceholders
// answers through the expansion this plugin registered with it.
async function miniPlaceholdersScenario(plugin, procs) {
  const mini = await miniPlaceholdersJar();
  await prepareProxy([plugin.jar, mini.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'miniplaceholders.yaml'), MINIPLACEHOLDERS_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));

  const proxy = startProxy('proxy-miniplaceholders.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and MiniPlaceholders');
  console.log('   start-up lines about MiniPlaceholders:\n' + linesAbout(proxy.text, /(\[OK\]|Installed:) MiniPlaceholders|MiniPlaceholders[^\n]*(incompatible|not installed)/i));
  check(/(\[OK\]|Installed:) MiniPlaceholders [^\n]*(: active, |\()both ways/.test(proxy.text), `start-up: MiniPlaceholders ${mini.version} is active, both ways`);
  const result = await visit('a player');
  check(result.joined, 'the bot joins', result.problem);
  const lines = result.chat.filter((m) => m.startsWith('mp '));
  check(lines.includes(`mp name=${BOT} literal=${BOT}`),
    'a message tag <velocityconduit_player_name> is resolved by MiniPlaceholders, through the expansion VelocityConduit registered', JSON.stringify(lines));
  check(lines.includes(`mp legacy <velocityconduit_player_name>`), 'a legacy (&) text keeps such a tag as text');
  check(!/MiniPlaceholders: a call failed|Integration MiniPlaceholders/.test(proxy.text), 'no error while working with MiniPlaceholders');
  await consoleCommand(proxy, 'velocityconduit integrations info miniplaceholders', 3000);
}

// ---- scenario: Maintenance (M33e) ---------------------------------------------------------------------------------------

const MAINTENANCE_TRIGGERS = [
  'triggers:',
  '  mt-changed:',
  '    on: maintenance_changed',
  '    actions:',
  '      - type: broadcast',
  '        message: "mt network=%maintenance_state%"',
  '  mt-server:',
  '    on: maintenance_server_changed',
  '    actions:',
  '      - type: broadcast',
  '        message: "mt server=%maintenance_server% state=%maintenance_state%"',
  '  mt-join:',
  '    on: join',
  '    actions:',
  '      - type: message',
  '        message: "mt join enabled=%maintenance_enabled% servers=[%maintenance_servers%]"',
  '  mt-closed:',
  '    on: join',
  '    conditions:',
  '      - maintenance_server: survival',
  '    actions:',
  '      - type: message',
  '        message: "mt survival-closed"',
  '',
].join('\n');
const mtLines = (chat) => chat.filter((m) => m.startsWith('mt '));

async function maintenanceScenario(plugin, procs) {
  const maintenance = await maintenanceJar();
  await prepareProxy([plugin.jar, maintenance.jar]);
  // survival is a second name for the backend, for Maintenance's per-server mode
  patchVelocityToml({ lobby: BACKEND_PORT, survival: BACKEND_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'maintenance.yaml'), MAINTENANCE_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));

  const proxy = startProxy('proxy-maintenance.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and Maintenance');
  console.log('   start-up lines about Maintenance:\n' + linesAbout(proxy.text, /(\[OK\]|Installed:) Maintenance|Maintenance[^\n]*(incompatible|not installed)/i));
  check(new RegExp(`(\\[OK\\]|Installed:) Maintenance ${maintenance.version.replace(/\./g, '\\.')}(: active|\\s|$)`, 'm').test(proxy.text), `start-up: Maintenance ${maintenance.version} is active`);
  const first = await visit('first visit', {
    script: async () => {
      await sleep(3000);
      // whitelisted while online (an offline-mode name is only known to Maintenance then), so maintenance does not kick it
      await consoleCommand(proxy, `maintenance add ${BOT}`, 3000);
      await consoleCommand(proxy, 'maintenance on', 4000);
      await consoleCommand(proxy, 'maintenance off', 4000);
      await consoleCommand(proxy, 'maintenance on survival', 4000);
    },
  });
  check(first.joined && !first.problem, 'the bot joins and stays (whitelisted)', first.problem);
  const lines = mtLines(first.chat);
  // Maintenance's default config already lists a sample server in maintenance
  const before = (lines.find((m) => m.startsWith('mt join enabled=false servers=[')) || '').replace(/^mt join enabled=false servers=\[|\]$/g, '');
  check(lines.some((m) => m.startsWith('mt join enabled=false servers=[')) && !before.split(', ').includes('survival'),
    `on join: %maintenance_enabled% false, %maintenance_servers% as Maintenance lists them (${before || 'none'})`, JSON.stringify(lines));
  check(lines.includes('mt network=on') && lines.includes('mt network=off'), 'maintenance on / off runs maintenance_changed with on, then off');
  check(lines.includes('mt server=survival state=on'), 'maintenance on survival runs maintenance_server_changed with the server');

  const second = await visit('second visit');
  const again = mtLines(second.chat);
  const listed = (again.find((m) => m.startsWith('mt join enabled=false servers=[')) || '').replace(/^mt join enabled=false servers=\[|\]$/g, '').split(', ');
  check(listed.includes('survival'), 'the next visit: %maintenance_servers% now lists survival', JSON.stringify(again));
  check(again.includes('mt survival-closed'), 'and maintenance_server: survival is met');
  check(!/Maintenance: a call failed|Integration Maintenance/.test(proxy.text), 'no error while working with Maintenance');
  await consoleCommand(proxy, 'maintenance off survival', 3000);
}

// ---- scenario: LimboAuth (M33f) -----------------------------------------------------------------------------------------

const LIMBOAUTH_TRIGGERS = [
  'triggers:',
  '  la-login:',
  '    on: limboauth_auth_success',
  '    actions:',
  '      - type: message',
  '        message: "la method=%auth_method%"',
  '',
].join('\n');
const laLines = (chat) => chat.filter((m) => m.startsWith('la method='));

async function limboAuthScenario(plugin, procs) {
  const limboApi = await limboApiJar();
  const limboAuth = await limboAuthJar();
  await prepareProxy([plugin.jar, limboApi.jar, limboAuth.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  const config = path.join(PROXY, 'plugins', 'limboauth', 'config.yml');
  check(fs.existsSync(config), 'LimboAuth wrote its config.yml on the first start');
  // every player counts as offline: no premium lookup sends the bot's name to Mojang
  fs.writeFileSync(config, fs.readFileSync(config, 'utf8').replace(/^(\s*force-offline-mode:) false/m, '$1 true'));
  check(/^\s*force-offline-mode: true/m.test(fs.readFileSync(config, 'utf8')), "LimboAuth's premium lookups are off for the test (force-offline-mode)");
  fs.writeFileSync(path.join(DATA, 'triggers', 'limboauth.yaml'), LIMBOAUTH_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));

  let proxy = startProxy('proxy-limboauth.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit, LimboAPI and LimboAuth');
  check(new RegExp(`\\[OK\\] LimboAuth ${limboAuth.version.replace(/\./g, '\\.')}: active`).test(proxy.text)
    || /\[OK\] LimboAuth [^\n]*: active/.test(proxy.text) || /Installed: [^\n]*LimboAuth/.test(proxy.text), 'start-up: LimboAuth is active');

  const stranger = await visit('never logs in', { username: BOT + 'x', script: () => sleep(8000) });
  check(stranger.joined && laLines(stranger.chat).length === 0, 'a player who never logs in: no limboauth_auth_success', JSON.stringify(stranger.chat.slice(0, 4)));

  const register = await visit('register', {
    script: async (bot, chat) => {
      await sleep(3000);
      bot.chat(`/register ${PASSWORD} ${PASSWORD}`);
      const end = Date.now() + 15000;
      while (Date.now() < end && laLines(chat).length === 0) await sleep(250);
      await sleep(3000);
    },
  });
  check(register.joined, 'the bot joins through LimboAuth', register.problem);
  check(laLines(register.chat).length === 1 && laLines(register.chat)[0] === 'la method=register',
    '/register: limboauth_auth_success runs once, %auth_method% register', JSON.stringify(laLines(register.chat)));

  // LimboAuth remembers the login (same name and address) until it restarts: it lets the bot straight through
  const remembered = await visit('remembered visit', { script: () => sleep(7000) });
  check(remembered.joined, 'the bot comes back', remembered.problem);
  check(laLines(remembered.chat).length === 1 && laLines(remembered.chat)[0] === 'la method=session',
    'LimboAuth remembers it and lets it through without a password: limboauth_auth_success once, %auth_method% session', JSON.stringify(laLines(remembered.chat)));
  check(!/LimboAuth: a call failed|Integration LimboAuth/.test(proxy.text), 'no error while reading LimboAuth');
  await consoleCommand(proxy, 'velocityconduit history', 3000);

  // a restart makes LimboAuth forget it: /login
  await proxy.stop('end');
  proxy = startProxy('proxy-limboauth-2.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts again (LimboAuth forgets remembered logins)');
  const login = await visit('login after a restart', {
    script: async (bot, chat) => {
      await sleep(3000);
      bot.chat(`/login ${PASSWORD}`);
      const end = Date.now() + 15000;
      while (Date.now() < end && laLines(chat).length === 0) await sleep(250);
      await sleep(3000);
    },
  });
  check(login.joined, 'the bot joins again', login.problem);
  check(laLines(login.chat).length === 1 && laLines(login.chat)[0] === 'la method=login',
    '/login: limboauth_auth_success runs once, %auth_method% login (not also session as it reaches the server)', JSON.stringify(laLines(login.chat)));
  check(!/LimboAuth: a call failed|Integration LimboAuth/.test(proxy.text), 'no error while reading LimboAuth after the restart');
}

// ---- scenario: AuthMeVelocity (M33f), binding only ----------------------------------------------------------------------

// AuthMe itself runs on a Paper backend, which this script does not start: this proves that the integration binds to
// the real AuthMeVelocity (its event classes and their player accessor). A login through AuthMe is for a person.
async function authMeVelocityScenario(plugin, procs) {
  const authMe = await authMeVelocityJar();
  await prepareProxy([plugin.jar, authMe.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const proxy = startProxy('proxy-authmevelocity.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and AuthMeVelocity');
  console.log('   start-up lines about AuthMeVelocity:\n' + linesAbout(proxy.text, /(\[OK\]|Installed:) AuthMeVelocity|AuthMeVelocity[^\n]*(incompatible|not installed|no longer)/i));
  check(new RegExp(`(\\[OK\\]|Installed:) AuthMeVelocity ${authMe.version.replace(/\./g, '\\.')}(: active|\\s|$)`, 'm').test(proxy.text), `start-up: AuthMeVelocity ${authMe.version} is active (its events found)`);
  check(!/AuthMeVelocity: a call failed|Integration AuthMeVelocity/.test(proxy.text), 'no integration error');
}

// ---- scenario: LibertyBans (M33g) --------------------------------------------------------------------------------------

const LIBERTYBANS_TRIGGERS = [
  'triggers:',
  '  lb-punished:',
  '    on: libertybans_punished',
  '    actions:',
  '      - type: broadcast',
  '        message: "lb punished type=%punish_type% who=%punished_name% by=%punish_operator% for=%punish_duration% why=%punish_reason%"',
  '  lb-pardoned:',
  '    on: libertybans_pardoned',
  '    actions:',
  '      - type: broadcast',
  '        message: "lb pardoned type=%punish_type% who=%punished_name% by=%punish_operator%"',
  '',
].join('\n');
const lbLines = (chat) => chat.filter((m) => m.startsWith('lb '));

// A watcher bot stays online to read the broadcasts; the target joins once (so LibertyBans knows the name) and leaves.
async function libertyBansScenario(plugin, procs) {
  const libertyBans = await libertyBansJar();
  await prepareProxy([plugin.jar, libertyBans.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'libertybans.yaml'), LIBERTYBANS_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));

  const proxy = startProxy('proxy-libertybans.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 240000)), 'Velocity starts with VelocityConduit and LibertyBans');
  console.log('   start-up lines about LibertyBans:\n' + linesAbout(proxy.text, /(\[OK\]|Installed:) LibertyBans|LibertyBans[^\n]*(incompatible|not installed)/i));
  check(new RegExp(`(\\[OK\\]|Installed:) LibertyBans ${libertyBans.version.replace(/\./g, '\\.')}(: active|\\s|$)`, 'm').test(proxy.text), `start-up: LibertyBans ${libertyBans.version} is active`);

  const target = BOT + 't';
  const seen = await visit('the target, once', { username: target, script: () => sleep(4000) });
  check(seen.joined, 'the target joins once (so LibertyBans knows the name)', seen.problem);

  const watcher = await visit('a watcher', {
    script: async (bot, chat) => {
      await sleep(3000);
      await consoleCommand(proxy, `warn ${target} spamming`, 5000);
      await consoleCommand(proxy, `ban ${target} 1h cheating`, 5000);
      await consoleCommand(proxy, `unban ${target}`, 5000);
    },
  });
  check(watcher.joined, 'the watcher joins', watcher.problem);
  const lines = lbLines(watcher.chat);
  check(lines.includes(`lb punished type=warn who=${target} by=console for=permanent why=spamming`),
    'warn from the console: libertybans_punished, warn, by console, the reason', JSON.stringify(lines));
  check(lines.includes(`lb punished type=ban who=${target} by=console for=1h why=cheating`), 'a 1h ban of an offline player: ban, for 1h');
  check(lines.includes(`lb pardoned type=ban who=${target} by=console`), 'unban: libertybans_pardoned, ban, lifted by console');
  check(!/LibertyBans: a call failed|Integration LibertyBans/.test(proxy.text), 'no error while reading LibertyBans');
}

// ---- scenarios of M38c ---------------------------------------------------------------------------------------------------

/** One changed line in a plugin's own config; the run says so when the plugin no longer writes it that way. */
function patchConfig(file, from, to, what) {
  const text = fs.readFileSync(file, 'utf8');
  const next = text.replace(from, to);
  check(next !== text, what);
  fs.writeFileSync(file, next);
}

const quoted = (text) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const active = (proxy, name) => new RegExp(`\\[OK\\] ${quoted(name)} [^\\n]*: active|Installed: [^\\n]*${quoted(name)} \\d`).test(proxy.text);
const starting = (chat, prefix) => chat.filter((m) => m.startsWith(prefix));

async function waitUntil(test, ms) {
  const end = Date.now() + ms;
  while (Date.now() < end && !test()) await sleep(200);
  return test();
}

const LIBRELOGIN_TRIGGERS = [
  'triggers:',
  '  ll-login:',
  '    on: librelogin_auth_success',
  '    actions:',
  '      - type: message',
  '        message: "ll method=%auth_method%"',
  '',
].join('\n');

// LibreLogin stops the proxy after writing its first config, so it joins the plugins only then.
async function libreLoginScenario(plugin, procs) {
  const libreLogin = await libreLoginJar();
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, limbo: AUTH_PORT });
  fs.copyFileSync(libreLogin.jar, path.join(PROXY, 'plugins', 'librelogin.jar'));
  const first = startProxy('proxy-librelogin-config.log');
  const end = Date.now() + 180000;
  while (!first.exited && Date.now() < end) await sleep(300);
  const config = path.join(PROXY, 'plugins', 'librelogin', 'config.conf');
  check(first.exited && fs.existsSync(config), 'LibreLogin writes its config.conf and stops the proxy');
  await first.stop();
  patchConfig(config, /^limbo=\[[^\]]*\]/m, 'limbo=[\n    limbo\n]', 'its auth server is limbo');
  patchConfig(config, /(lobby \{[^}]*root=\[)[^\]]*\]/, '$1\n        lobby\n    ]', 'its lobby is lobby');
  patchConfig(config, /^session-timeout=0/m, 'session-timeout=600', 'it remembers a session for ten minutes');
  fs.writeFileSync(path.join(DATA, 'triggers', 'librelogin.yaml'), LIBRELOGIN_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(AUTH_LIMBO, AUTH_PORT, 'auth'));

  const proxy = startProxy('proxy-librelogin.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and LibreLogin');
  check(active(proxy, 'LibreLogin'), `start-up: LibreLogin ${libreLogin.version} is active`);
  const signIn = (line) => async (bot, chat) => {
    await sleep(3000);
    bot.chat(line);
    await waitUntil(() => starting(chat, 'll ').length > 0, 12000);
    await sleep(2500);
  };
  const stranger = await visit('never logs in', { username: BOT + 'x', script: () => sleep(5000) });
  check(stranger.joined && starting(stranger.chat, 'll ').length === 0, 'a player who never logs in: no librelogin_auth_success');
  const register = await visit('register', { script: signIn(`/register ${PASSWORD} ${PASSWORD}`) });
  check(starting(register.chat, 'll ').join() === 'll method=register', '/register: librelogin_auth_success once, %auth_method% register', JSON.stringify(starting(register.chat, 'll ')));
  const again = await visit('comes back', { script: () => sleep(6000) });
  check(starting(again.chat, 'll ').join() === 'll method=session', 'a remembered visit: once, session', JSON.stringify(starting(again.chat, 'll ')));
  // another player registers and comes back after the session is over: only a restart with sessions off shows /login
  await proxy.stop('end');
  patchConfig(config, /^session-timeout=600/m, 'session-timeout=0', 'sessions are off for the last visit');
  const later = startProxy('proxy-librelogin-2.log');
  procs.push(later);
  check(!!(await later.waitFor(DONE, 180000)), 'Velocity starts again');
  const login = await visit('login', { script: signIn(`/login ${PASSWORD}`) });
  check(starting(login.chat, 'll ').join() === 'll method=login', '/login: once, login', JSON.stringify(starting(login.chat, 'll ')));
  check(!/LibreLogin: a call failed|Integration LibreLogin/.test(proxy.text + later.text), 'no error while reading LibreLogin');
}

const NUVOTIFIER_TRIGGERS = [
  'triggers:',
  '  nv-vote:',
  '    on: nuvotifier_vote',
  '    actions:',
  '      - type: broadcast',
  '        message: "nv who=%vote_player% site=%vote_site%"',
  '',
].join('\n');

async function nuVotifierScenario(plugin, procs) {
  await prepareProxy([plugin.jar, await download(NUVOTIFIER_URL, path.join(CACHE, 'nuvotifier-2.7.3.jar'), NUVOTIFIER_SHA256)]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  const config = path.join(PROXY, 'plugins', 'nuvotifier', 'config.toml');
  patchConfig(config, /^host = "0\.0\.0\.0"/m, 'host = "127.0.0.1"', 'NuVotifier listens on this computer only');
  fs.writeFileSync(path.join(DATA, 'triggers', 'nuvotifier.yaml'), NUVOTIFIER_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const proxy = startProxy('proxy-nuvotifier.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and NuVotifier');
  check(active(proxy, 'NuVotifier'), 'start-up: NuVotifier 2.7.3 is active');
  const watcher = await visit('a watcher', {
    script: async (bot, chat) => {
      await sleep(2500);
      await consoleCommand(proxy, 'ptestvote Steve serviceName=example-votes.org', 1000);
      await waitUntil(() => starting(chat, 'nv ').length > 0, 6000);
    },
  });
  check(starting(watcher.chat, 'nv ').join() === 'nv who=Steve site=example-votes.org', 'a vote by someone who is offline: nuvotifier_vote once, with the name and the site', JSON.stringify(watcher.chat));
  check(!/NuVotifier: a call failed|Integration NuVotifier/.test(proxy.text), 'no error while reading NuVotifier');
}

const AJQUEUE_TRIGGERS = [
  'triggers:',
  '  aq-waiting:',
  '    on: interval',
  '    every: 5s',
  '    start: join',
  '    conditions:',
  '      - ajqueue_queued: true',
  '    actions:',
  '      - type: message',
  '        message: "aq place=%ajqueue_position% for=%ajqueue_server%"',
  '  aq-free:',
  '    on: server_switch',
  '    conditions:',
  '      - ajqueue_queued: false',
  '    actions:',
  '      - type: message',
  '        message: "aq free place=[%ajqueue_position%]"',
  '  aq-sent:',
  '    on: ajqueue_sent',
  '    actions:',
  '      - type: message',
  '        message: "aq sent now=%server_name%"',
  '',
].join('\n');

async function ajQueueScenario(plugin, procs) {
  const ajQueue = await ajQueueJar();
  await prepareProxy([plugin.jar, ajQueue.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, survival: SURVIVAL_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'ajqueue.yaml'), AJQUEUE_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(SURVIVAL_LIMBO, SURVIVAL_PORT, 'survival'));
  const proxy = startProxy('proxy-ajqueue.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and ajQueue');
  check(active(proxy, 'ajQueue'), `start-up: ajQueue ${ajQueue.version} is active`);
  await consoleCommand(proxy, 'ajqueue pause survival on', 1500);
  const visitor = await visit('waits in line', {
    script: async (bot, chat) => {
      await sleep(1000);
      bot.chat('/queue survival');
      await waitUntil(() => starting(chat, 'aq place').length > 0, 12000);
      await consoleCommand(proxy, 'ajqueue pause survival off', 1000);
      await waitUntil(() => starting(chat, 'aq sent').length > 0, 15000);
      bot.chat('/server lobby');
      await sleep(2500);
    },
  });
  const lines = starting(visitor.chat, 'aq ');
  check(lines.includes('aq place=1 for=survival'), 'waiting for a paused server: ajqueue_queued: true, place 1, for survival');
  check(starting(lines, 'aq sent').join() === 'aq sent now=survival', 'sent there: ajqueue_sent once, already on survival', JSON.stringify(starting(lines, 'aq sent')));
  check(lines[lines.length - 1] === 'aq free place=[]', 'back on lobby, in no queue: ajqueue_queued: false, no place', JSON.stringify(lines));
  check(!/ajQueue: a call failed|Integration ajQueue/.test(proxy.text), 'no error while reading ajQueue');
}

const VANISH_TRIGGERS = [
  'triggers:',
  '  vn-on:',
  '    on: vanish_started',
  '    actions:',
  '      - type: message',
  '        message: "vn hidden"',
  '  vn-off:',
  '    on: vanish_ended',
  '    actions:',
  '      - type: message',
  '        message: "vn shown"',
  '  vn-join-hidden:',
  '    on: join',
  '    conditions:',
  '      - vanished: true',
  '    actions:',
  '      - type: message',
  '        message: "vn came-in hidden"',
  '  vn-left:',
  '    on: disconnect',
  '    conditions:',
  '      - vanished: false',
  '    actions:',
  '      - type: broadcast',
  '        message: "vn left %player_name%"',
  '  vn-left-hidden:',
  '    on: disconnect',
  '    conditions:',
  '      - vanished: true',
  '    actions:',
  '      - type: broadcast',
  '        message: "vn hidden-left %player_name%"',
  '',
].join('\n');

// Storage is SayanVanish's own default, one SQLite file. A vanish made on a backend server needs a database both share,
// and a Paper server: that part is for a person.
async function vanishScenario(plugin, procs) {
  const sayanVanish = await sayanVanishJar();
  const luckPerms = await luckPermsJar();
  await prepareProxy([plugin.jar, sayanVanish.jar, luckPerms.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, survival: SURVIVAL_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'vanish.yaml'), VANISH_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(SURVIVAL_LIMBO, SURVIVAL_PORT, 'survival'));
  const proxy = startProxy('proxy-vanish.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and SayanVanish');
  check(active(proxy, 'Vanish (SayanVanish)'), `start-up: SayanVanish ${sayanVanish.version} is active`);
  const staff = BOT + 's';
  // only someone who may vanish can be hidden
  await consoleCommand(proxy, 'lpv group default permission set sayanvanish.vanish.use true', 3000);
  const watcher = await visit('a watcher', {
    script: async (bot, chat) => {
      await sleep(2000);
      const plain = await visit('a visible player leaves', { username: staff, script: async (b) => { await sleep(2000); b.chat('/server survival'); await sleep(3000); } });
      check(starting(plain.chat, 'vn hidden').length + starting(plain.chat, 'vn shown').length === 0, 'joining and changing servers while visible: no vanish event', JSON.stringify(starting(plain.chat, 'vn ')));
      await waitUntil(() => chat.includes(`vn left ${staff}`), 4000);
      check(chat.includes(`vn left ${staff}`), 'a visible player leaves: vanished: false holds');
      const seen = chat.length;
      const hides = await visit('a player hides, shows, hides', {
        username: staff,
        script: async (b) => {
          await sleep(2500);
          for (let i = 0; i < 3; i++) await consoleCommand(proxy, `sayanvanishproxy ${staff}`, 2000);
          b.chat('/server survival');
          await sleep(3000);
        },
      });
      check(starting(hides.chat, 'vn hidden').concat(starting(hides.chat, 'vn shown')).length === 3
        && starting(hides.chat, 'vn ').filter((m) => !m.includes('left')).join() === 'vn hidden,vn shown,vn hidden',
      'hidden, shown, hidden, then another server: one event per change', JSON.stringify(starting(hides.chat, 'vn ')));
      await waitUntil(() => chat.includes(`vn hidden-left ${staff}`), 4000);
      check(!chat.slice(seen).includes(`vn left ${staff}`) && chat.includes(`vn hidden-left ${staff}`), 'they leave hidden: vanished: true holds, and nothing says they left', JSON.stringify(chat.slice(seen)));
      const back = await visit('comes back hidden', { username: staff, script: () => sleep(3500) });
      check(back.chat.includes('vn came-in hidden'), 'on: join already knows a player who comes back hidden');
      check(!back.chat.includes('vn hidden'), 'who comes back hidden has not just vanished', JSON.stringify(starting(back.chat, 'vn ')));
    },
  });
  check(watcher.joined && !watcher.problem, 'the watcher stays throughout', watcher.problem);
  check(!/Vanish \(SayanVanish\): a call failed|Integration Vanish/.test(proxy.text), 'no error while reading SayanVanish');
}

async function tabScenario(plugin, procs) {
  const tab = await tabJar(), boards = await scoreboardApiJar(); // TAB asks it for its scoreboard; it needs Velocity 4.4.1
  await prepareProxy([plugin.jar, tab.jar, boards.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  const config = path.join(PROXY, 'plugins', 'tab', 'config.yml');
  patchConfig(config, /(\n {4}default:\r?\n {6}header:\r?\n)/, '$1        - "vc name=%velocityconduit_player_name% here=%velocityconduit_proxy_server_online:lobby% none=[%velocityconduit_no_such%]"\n', "a line of ours in TAB's header");
  patchConfig(config, /^(scoreboard:\r?\n {2}enabled:) false/m, '$1 true', "TAB's scoreboard");
  fs.writeFileSync(path.join(DATA, 'commands', 'bar.yml'), `commands:
  tb-on:
    command: /tb-on
    actions:
      - type: sidebar
        title: "Ours"
        lines: ["one line"]
  tb-off:
    command: /tb-off
    actions:
      - type: clear_sidebar
`);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const proxy = startProxy('proxy-tab.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'Velocity starts with VelocityConduit and TAB');
  check(active(proxy, 'TAB'), `start-up: TAB ${tab.version} is active`);
  const want = `vc name=${BOT} here=1 none=[]`;
  await visit('reads the tab list', {
    script: async (bot) => {
      const header = () => String(bot.tablist.header).split('\n').find((line) => line.startsWith('vc ')) || '';
      await waitUntil(() => header() === want, 8000);
      check(header() === want, "TAB's header shows the player's name and the players on lobby", header());
      await consoleCommand(proxy, 'btab reload', 2500);
      await waitUntil(() => header() === want, 8000);
      check(header() === want && /reload/i.test(proxy.text), 'and still does after TAB reloads', header());

      const bar = () => (bot.scoreboard[1] || {}).name || '';
      await waitUntil(() => /^TAB/.test(bar()), 8000);
      const theirs = bar();
      check(/^TAB/.test(theirs), "TAB's scoreboard is shown", theirs);
      for (const time of ['', ', and once more']) {
        bot.chat('/tb-on');
        await waitUntil(() => /^vc/.test(bar()), 4000);
        await sleep(2500);
        check(/^vc/.test(bar()), `a sidebar of ours takes its place and stays${time}`, bar());
        bot.chat('/tb-off');
        await waitUntil(() => bar() === theirs, 4000);
        check(bar() === theirs, `TAB's comes back when ours goes${time}`, bar());
      }
    },
  });
  check(!/TAB: a call failed|Integration TAB/.test(proxy.text), 'no error while working with TAB');
}

// ---- scenario: the players' state through an upgrade and back (M40f) ------------------------------------------------------

const STATE_TRIGGERS = 'triggers:\n' + [['first', 'on: first_join'], ['once', 'on: join\n    once: true'], ['cooldown', 'on: join\n    cooldown: 1h'], ['every', 'on: join']]
  .map(([name, when]) => `  st-${name}:\n    ${when}\n    actions:\n      - type: message\n        message: "st ${name}"\n`).join('');

async function stateScenario(plugin, procs) {
  fs.mkdirSync(CACHE, { recursive: true });
  const released = await download(JSON_RELEASE_URL, path.join(CACHE, 'velocity-conduit-1.10.1-released.jar'), JSON_RELEASE_SHA256);
  await prepareProxy([released]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  fs.writeFileSync(path.join(DATA, 'triggers', 'state.yml'), STATE_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const internal = path.join(DATA, '.internal');
  const files = () => fs.readdirSync(internal).filter((name) => name.startsWith('state') || name === 'native').sort().join(' ');
  const copy = () => JSON.parse(fs.readFileSync(path.join(internal, 'state.json'), 'utf8'));
  const names = () => Object.values(copy().players).map((player) => player.name).sort().join(' ');
  const hidden = () => fs.readdirSync(DATA, { recursive: true }).map((name) => name.replace(/\\/g, '/')).filter((name) => /(^|\/)\.[^/]+$/.test(name)).sort().join(' ');
  const language = (name) => fs.readFileSync(path.join(DATA, 'lang', name), 'utf8').replace(/\r\n/g, '\n');
  const settings = path.join(DATA, 'config.yaml'), kept = path.join(DATA, '.editor-backups');
  const [anna, ben, cleo] = ['A', 'B', 'C'].map((letter) => letter + BOT);

  const run = async (label, jar, log) => {
    for (const name of fs.readdirSync(path.join(PROXY, 'plugins'))) if (name.endsWith('.jar')) fs.rmSync(path.join(PROXY, 'plugins', name));
    fs.copyFileSync(jar, path.join(PROXY, 'plugins', path.basename(jar)));
    const proxy = startProxy(log);
    procs.push(proxy);
    check(!!(await proxy.waitFor(DONE, 120000)), `${label}: Velocity starts`);
    console.log('   about the state:\n' + linesAbout(proxy.text, /state\.(?:json|db)|restricted|native access/i));
    return proxy;
  };
  const joins = async (label, username, expected) => {
    const seen = await visit(label, { username, script: () => sleep(3000) });
    const told = starting(seen.chat, 'st ').map((m) => m.slice(3)).sort().join(' ');
    check(seen.joined && told === expected, `${label}: ${expected === 'every' ? 'nothing a second time' : 'everything a new player gets'}`, seen.problem || told);
  };
  const isNew = 'cooldown every first once';
  const quiet = (proxy, label) => check(!/Exception|ERROR|\bat com\.bachcter/.test(proxy.text), `${label}: no error in the log`);

  let proxy = await run('1.10.1', released, 'state-1-released.log');
  await joins('1.10.1, first visit', anna, isNew);
  await joins('1.10.1, second visit', anna, 'every');
  await proxy.stop();
  check(files() === 'state.json' && names() === anna, '1.10.1 leaves the player in state.json', files());
  // what its owner did meanwhile: a language file edited, and the last file of commands/ deleted in Weditor, which leaves a mark
  const translated = language('vi.yml').replace('language: "Ngôn ngữ"', 'language: "Tiếng của tôi"');
  fs.writeFileSync(path.join(DATA, 'lang', 'vi.yml'), translated);
  fs.rmSync(path.join(DATA, 'commands', 'default.yaml'));
  fs.writeFileSync(path.join(DATA, 'commands', '.editor-no-default-seed'), 'intentional-empty\n');
  check(hidden() === '.internal .internal/.editor-owned-sources commands/.editor-no-default-seed lang/.bundled-hashes' && translated.includes('Tiếng của tôi'), '1.10.1 keeps its notes in hidden files', hidden());
  const oldSettings = fs.readFileSync(settings, 'utf8');

  proxy = await run('this build', plugin.jar, 'state-2-taken-over.log');
  check(/1 player moved from state\.json into state\.db/.test(proxy.text), 'this build moves the player into the database and says so');
  const warned = /WARNING: .*SqliteLibrary/.test(proxy.text);
  console.log(`   Java ${warned ? 'warns' : 'does not warn'} about the native library on Velocity ${VELOCITY_VERSION}`);
  check(!warned || VELOCITY_VERSION.startsWith('3.'), 'Velocity 4 lets the native library run without a warning from Java');
  check(hidden() === '.editor-backups .internal' && !fs.readdirSync(path.join(DATA, 'commands')).length, 'the hidden files are gone, and the folder that was emptied stays empty', `${hidden()} | ${fs.readdirSync(path.join(DATA, 'commands')).join(' ')}`);
  const copies = fs.readdirSync(kept);
  check(copies.length === 1 && copies[0].startsWith('config.yaml.') && fs.readFileSync(path.join(kept, copies[0]), 'utf8') === oldSettings && fs.readFileSync(settings, 'utf8') !== oldSettings,
    'config.yaml has the settings that are new since then, and the file as it was is kept', copies.join(' '));
  const shippedEnglish = fs.readFileSync(path.join(PROJECT, 'src', 'main', 'resources', 'lang', 'en.yml'), 'utf8').replace(/\r\n/g, '\n');
  check(language('vi.yml') === translated && language('en.yml') === shippedEnglish, 'the edited language file is left alone, the other one is brought up to date');
  await joins('after the upgrade', anna, 'every');
  await joins('after the upgrade, a new player', ben, isNew);
  await sleep(3000); // changes are saved two seconds later
  quiet(proxy, 'this build');
  await proxy.kill();
  check(/state\.db-wal/.test(files()), 'the proxy is killed, with saved changes still in the log beside the database', files());

  proxy = await run('after the kill', plugin.jar, 'state-3-after-kill.log');
  await joins('after the kill, the old player', anna, 'every');
  await joins('after the kill, the new player', ben, 'every');
  const forgot = await consoleCommand(proxy, `velocityconduit state forget ${ben}`);
  check(forgot.includes(`Forgot ${ben}`), 'state forget finds an offline player by name');
  await joins('forgotten', ben, isNew);
  quiet(proxy, 'after the kill');
  await proxy.stop();
  check(files() === 'native state.db state.json' && copy().copy_of === 'state.db' && names() === `${anna} ${ben}`, 'a normal stop leaves the database and a full copy in state.json', files());

  proxy = await run('back to 1.10.1', released, 'state-4-released-again.log');
  await joins('back to 1.10.1, the first player', anna, 'every');
  await joins('back to 1.10.1, the second', ben, 'every');
  await joins('back to 1.10.1, a new one', cleo, isNew);
  quiet(proxy, 'back to 1.10.1');
  await proxy.stop();

  proxy = await run('this build again', plugin.jar, 'state-5-taken-over-again.log');
  check(/state\.json was changed while state\.db was not in use: 3 players taken over/.test(proxy.text), 'what 1.10.1 wrote meanwhile is taken over');
  for (const player of [anna, ben, cleo]) await joins(`this build again, ${player[0]}`, player, 'every');
  quiet(proxy, 'this build again');
  await proxy.stop();
  check(files() === 'native state.db state.json' && names() === `${anna} ${ben} ${cleo}` && hidden() === '.editor-backups .internal' && fs.readdirSync(kept).length === 3, 'one database, one copy of it, one of config.yaml for each change of version, nothing left over', `${files()} | ${hidden()} | ${fs.readdirSync(kept).join(' ')}`);
  check(language('vi.yml') === translated && language('en.yml') === shippedEnglish, 'and the language files are as they were', fs.readdirSync(path.join(DATA, 'lang')).join(' '));
  check(fs.readdirSync(path.join(internal, 'native')).length === 1, 'the native library was unpacked once', fs.readdirSync(path.join(internal, 'native')).join(' '));
}

// ---- scenario: from an empty proxy to a greeting in game, with a preset (M38) -------------------------------------------

/**
 * One preset added in Weditor by a person who only fills in its three answers: on a new server from the start page, later
 * with Add. Resolves with what went wrong ('' for nothing), how often they pressed, and what Weditor said in the end.
 */
async function welcomeInWeditor(browser, link, how, name, message) {
  const context = await browser.newContext({ viewport: { width: how.width, height: how.height }, hasTouch: !!how.touch, isMobile: !!how.touch, locale: 'en' });
  const page = await context.newPage();
  const faults = [];
  let presses = 0, said = '';
  page.on('pageerror', (e) => faults.push(String(e)));
  const press = (selector) => { presses++; return how.touch ? page.tap(selector) : page.click(selector); };
  try {
    await page.goto(link);
    await page.waitForSelector('#overview-add', { timeout: 15000 });
    if (how.start) await press('.overview > .start [data-start="first-join"]');
    else {
      if (await page.locator('.overview > .start').count()) faults.push('the server is asked where to begin although it has begun');
      await press('#overview-add');
      await press('#preset-first-join');
    }
    await page.waitForSelector('.ps-result .import-files');
    await page.fill('#preset-in-name', name);
    await page.fill('#preset-in-network', name);
    await page.fill('#preset-in-message', message);
    await page.waitForTimeout(800);
    await press('#preset-save');
    await page.waitForSelector('#saved-overlay', { timeout: 10000 });
    said = (await page.locator('#saved-overlay h2').innerText()) + ': ' + (await page.locator('#saved-overlay .saved-body p:not(.saved-see)').first().innerText());
    const warned = await page.locator('.toast.warn, .toast.error').allInnerTexts();
    if (warned.length) faults.push('warned although all is well: ' + warned.join(' / '));
    if (how.start) await press('#saved-done');
    else {
      await press('#saved-more');
      await page.waitForFunction((wanted) => document.getElementById('detail').textContent.includes(wanted), name, { timeout: 10000 });
    }
  } catch (e) {
    faults.push(String(e && e.message || e).split('\n')[0]);
  }
  await page.waitForTimeout(1500); // the page has faded in
  await page.screenshot({ path: path.join(RUN, `weditor-${name}.png`) }).catch(() => {});
  await context.close();
  return { fault: faults.join('; '), presses, said };
}

async function presetsScenario(plugin, procs) {
  let chromium;
  try {
    chromium = require('playwright').chromium;
  } catch (e) {
    setupFirst('playwright is not installed: npm install --prefix <tmp>/node-tools playwright, and its Chromium');
  }
  const luckPerms = await luckPermsJar();
  await prepareProxy([plugin.jar, luckPerms.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  const config = path.join(DATA, 'config.yaml');
  patchConfig(config, /^( {4}mode:) relay$/m, '$1 local', 'Weditor opens on this machine');
  patchConfig(config, /^( {4}port:) 38123$/m, `$1 ${PROXY_PORT + 5}`, 'on a port of this run');
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const began = Date.now();
  const proxy = startProxy('proxy-presets.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'a fresh Velocity starts with VelocityConduit');
  check(/New here\? Type \/vc weditor, open the link it prints/.test(proxy.text), 'the console says how to begin', linesAbout(proxy.text, /\/vc weditor/));
  const slash = await consoleCommand(proxy, '/vc check', 1500), other = await consoleCommand(proxy, '/nosuchcommand', 1000);
  check(/Nothing|check/i.test(slash) && !/does not exist/.test(slash) && /does not exist/.test(other), 'and takes the command as players type it, with a slash');
  const triggers = path.join(DATA, 'triggers');
  const before = fs.readdirSync(triggers).join();
  const shipped = fs.readFileSync(path.join(triggers, 'default.yaml'), 'utf8');
  const owner = BOT + 'o';
  const greetings = (chat) => chat.filter((m) => m.startsWith('hello from '));
  // someone who has never been here: what they are greeted with. The network's name unfolds as the title, and their own
  // is typed below it: of both, every text that stood there
  const newcomer = async (label, username) => {
    let screen;
    const seen = await visit(label, { username, script: async (bot) => { screen = gameScreen(bot, BOT_VERSION); await sleep(6000); } });
    return { chat: greetings(seen.chat).sort().join(), titles: screen ? screen.said('title') : [], hello: !!screen && screen.said('subtitle').includes(`Welcome, ${username}!`), problem: seen.problem };
  };

  const nobody = await newcomer('the owner, before any preset', owner);
  check(!nobody.problem && !nobody.chat, 'a new proxy greets nobody', nobody.problem);
  await consoleCommand(proxy, `lpv user ${owner} permission set velocityconduit.* true`, 3000);

  const browser = await chromium.launch();
  try {
    let opened = 0;
    const seen = await visit('the owner, in Weditor and in chat', {
      username: owner,
      script: async (bot) => {
        const raw = [];
        bot.on('message', (m) => raw.push(JSON.stringify(m.json)));
        await sleep(3000);
        const ask = async (line, answer) => {
          const from = raw.length;
          bot.chat(line);
          await waitUntil(() => answer.test(raw.slice(from).join('\n')), 10000);
          return (raw.slice(from).join('\n').match(answer) || [])[1] || '';
        };
        for (const [name, how] of [['laptop', { width: 1280, height: 720, start: true }], ['phone', { width: 390, height: 844, touch: true }]]) {
          opened = opened || Date.now();
          const link = await ask('/velocityconduit weditor', /(https?:\/\/[^"\s]+#pair=[A-Za-z0-9_-]+)/);
          check(!!link, `${name}: /velocityconduit weditor in chat gives a link`);
          const made = await welcomeInWeditor(browser, link, how, name, `hello from ${name}`);
          check(!made.fault, `${name}, ${how.width} px: ${how.start ? 'the start page' : 'Add, the preset'}, three answers, Save`, made.fault);
          check(made.said === `${name} is on: The next player who joins for the first time gets it. Someone who has been here before does not.`, `${name}: Weditor says who gets it`, made.said);
          console.log(`   ${made.presses} presses and three answers; a script needs ${((Date.now() - opened) / 1000).toFixed(1)} s from the command to the saved welcome${how.start ? ` (and the proxy started ${((opened - began) / 1000).toFixed(1)} s before)` : ''}`);
          opened = 0;
          const greeted = await newcomer(`a new player after ${name}`, BOT + name[0]);
          const want = name === 'laptop' ? 'hello from laptop' : 'hello from laptop,hello from phone';
          check(greeted.chat === want && greeted.titles.includes(name) && greeted.hello, `${name}: the next new player is greeted, with the title and the message`, JSON.stringify(greeted));
        }
        const plan = await ask('/velocityconduit editor presets use first-join name=chat network=chat message="hello from chat"', /(import review)/);
        const token = await ask('/velocityconduit editor import review', /import confirm ([^"\s]+)/);
        check(!!plan && !!token, 'chat: the preset makes a plan, and the review offers to save it');
        bot.chat(`/velocityconduit editor import confirm ${token}`);
        await waitUntil(() => fs.existsSync(path.join(triggers, 'chat.yml')), 8000);
        await sleep(1000);
      },
    });
    check(seen.joined && !seen.problem, 'the owner stays throughout', seen.problem);
  } finally {
    await browser.close();
  }
  const last = await newcomer('a new player after chat', BOT + 'c');
  // three titles at one moment: the one that begins last has the place, and it is shown whole
  const whole = ['chat', 'laptop', 'phone'].filter((name) => last.titles.includes(name));
  check(last.chat === 'hello from chat,hello from laptop,hello from phone' && whole.length === 1 && last.hello, 'chat: the next new player is greeted by all three, with one title', JSON.stringify(last));
  const again = await newcomer('the same player again', BOT + 'c');
  check(!again.problem && !again.chat, 'and not a second time', JSON.stringify(again));
  check(fs.readFileSync(path.join(triggers, 'default.yaml'), 'utf8') === shipped && fs.readdirSync(triggers).sort().join() === [...before.split(','), 'laptop.yml', 'phone.yml', 'chat.yml'].sort().join(),
    'each made one file of its own, and the shipped file is as it was', fs.readdirSync(triggers).join());
}

// ---- scenario: the Overview of a proxy in use (M40a) --------------------------------------------------------------------

const OVERVIEW_TRIGGERS = `triggers:
  ov-hello:
    on: join
    actions:
      - type: message
        message: "ov hello"
  ov-send:
    on: join
    actions:
      - delay: 1s
      - type: connect
        server: arena
  ov-nobody:
    on: join
    conditions:
      - permission: nobody.has.this
    actions:
      - type: message
        message: "ov never"
  ov-quiz:
    on: schedule
    at: "20:00"
    timezone: America/New_York
    actions:
      - type: broadcast
        message: "ov quiz"
  ov-news:
    on: interval
    every: 30m
    actions:
      - type: message
        message: "ov news"
`;

async function overviewScenario(plugin, procs) {
  let chromium;
  try {
    chromium = require('playwright').chromium;
  } catch (e) {
    setupFirst('playwright is not installed: npm install --prefix <tmp>/node-tools playwright, and its Chromium');
  }
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, arena: BACKEND_PORT + 7 }); // nothing runs as the arena
  const config = path.join(DATA, 'config.yaml'), file = path.join(DATA, 'triggers', 'overview.yml');
  patchConfig(config, /^( {4}mode:) relay$/m, '$1 local', 'Weditor opens on this machine');
  patchConfig(config, /^( {4}port:) 38123$/m, `$1 ${PROXY_PORT + 5}`, 'on a port of this run');
  fs.writeFileSync(file, OVERVIEW_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const proxy = startProxy('proxy-overview.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  check(!/New here\?/.test(proxy.text), 'a server in use is not told how to begin');

  const from = proxy.mark();
  proxy.send('velocityconduit weditor');
  const link = await proxy.waitFor(/(https?:\/\/\S+#pair=[A-Za-z0-9_-]+)/, 15000, from);
  if (!link) throw new Error('the console gave no link to Weditor');
  const browser = await chromium.launch();
  try {
    const page = await (await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en', timezoneId: 'Asia/Ho_Chi_Minh' })).newPage();
    const faults = [];
    page.on('pageerror', (e) => faults.push(String(e)));
    page.setDefaultTimeout(15000);
    const seen = () => page.evaluate(() => {
      const text = (node) => (node ? node.textContent.replace(/\s+/g, ' ').trim() : '');
      const all = (selector, take) => Array.from(document.querySelectorAll('#overview-host ' + selector), take || text);
      return {
        title: text(document.querySelector('#overview-host h2')), facts: text(document.querySelector('#overview-host .ln-title p')), needs: all('.ov-need'), numbers: all('.ln-number').join(),
        servers: all('#ov-players .ln-row').join(), next: all('#ov-triggers .ln-row'), zone: all('#ov-triggers .ln-value', (node) => node.title), ran: all('#ov-runs .ln-row', (row) => [row.querySelector('.ln-name'), row.querySelector('.ln-bad')].map(text).concat(row.querySelector('.ln-times').title).join(' ')).sort().join(),
        load: all('#ov-load .ov-who', (who) => text(who.querySelector('.ln-name') || who)).sort().join(),
      };
    });
    const until = (selector, text) => page.waitForFunction(([where, wanted]) => { const node = document.querySelector(where); return node && node.textContent.trim() === wanted; }, [selector, text]);
    const at = Date.now();
    await page.goto(link[1]);
    await page.waitForSelector('#ov-players');
    console.log(`   from the link to the whole page: ${Date.now() - at} ms`);
    const quiet = await seen();
    check(quiet.title === 'Nothing needs attention' && /^0,\d+,5,0$/.test(quiet.numbers) && quiet.servers === 'arena0,lobby0' && !quiet.ran, 'before anyone comes: nothing to do, nobody on, five triggers, no runs', JSON.stringify(quiet));
    check(quiet.facts.startsWith(`VelocityConduit ${plugin.version} on Velocity 3.`), 'the version and the proxy', quiet.facts);
    // eight in the evening in New York is the next morning in Vietnam: 7 AM in summer, 8 AM in winter
    // (just after that hour the next one is a day away)
    check(/^ov-quiz ?(\w{3} )?[78]:00 AM$/.test(quiet.next[0]) && /^ov-news ?every 30 minutes$/.test(quiet.next[1]) && /^(\w{3} )?[78]:00 AM, in (1 day|\d+ (hours?|minutes?)) · 8:00 PM America\/New_York$/.test(quiet.zone[0]) && quiet.zone[1] === 'every 30 minutes', 'what comes next, by the clock of whoever reads it', JSON.stringify([quiet.next, quiet.zone]));

    let during;
    const guest = await visit('a player, while the page is open', { script: async () => {
      await until('#ov-players .ln-number', '1');
      await until('#overview-host h2', '1 thing needs attention');
      during = await seen();
      await page.click('#overview-again');
      await page.waitForSelector('.ov-need');
    } });
    check(guest.joined && !guest.problem && during && /^1,\d+,5,2$/.test(during.numbers) && during.servers === 'arena0,lobby1' && during.ran === 'ov-hello  ×1,ov-send 1 failed ×1', 'the open page follows: one player in the lobby, two runs, one of them failed', JSON.stringify([during, guest.problem]));
    check(during && during.load === 'Look at all players,ov-hello,ov-send', 'and the load of the last hour names what ran', during && during.load);
    const named = await seen();
    await page.screenshot({ path: path.join(RUN, 'weditor-overview.png'), fullPage: true });
    check(named.needs.length === 1 && /^ov-sendProblem: 1 of 1 run failed\. The last one \(\d+:\d\d [AP]M\): .*'arena'.*\.$/.test(named.needs[0]), 'the trigger that failed is named, with the reason', named.needs.join(' | '));
    await until('#ov-players .ln-number', '0');
    check(true, 'the player leaves, and the page says so');
    const said = await consoleCommand(proxy, 'velocityconduit check');
    check(/1 problem/.test(said) && /ov-send/.test(said) && /'arena'/.test(said), '/velocityconduit check says the same');

    // the way out of the page, and back
    await page.click('.ov-need .ln-name');
    await page.waitForSelector('.history-row');
    check(await page.locator('#detail h2').first().innerText() === 'ov-send', 'its name leads to the recent runs of that trigger');
    await page.goBack();
    await page.waitForSelector('.ov-need');

    // somebody repairs the file, and the open page hears of it
    fs.writeFileSync(file, OVERVIEW_TRIGGERS.replace('server: arena', 'server: lobby'));
    await consoleCommand(proxy, 'velocityconduit reload');
    await until('#overview-host h2', 'Nothing needs attention');
    const after = await seen();
    check(!after.needs.length && /^0,\d+,5,2$/.test(after.numbers), 'once the file is changed nothing needs attention, and the counts go on', JSON.stringify(after));

    // M42: how Weditor looks here is changed in it, written in config.yaml, and on the page at once and when it is loaded again
    const tone = () => page.evaluate(() => [getComputedStyle(document.documentElement).getPropertyValue('--ok-a').trim(), JSON.parse(document.body.dataset.look).colors.normal, LOOK.grow].join(' | '));
    await page.click('#configs-tab');
    await page.fill('#config-editor-look-colors-normal', '#8b5cf6 #ec4899');
    await page.fill('#config-editor-look-grow-time', '1.5s');
    await page.click('#configs-review-btn');
    await page.click('#configs-review .primary');
    await page.waitForFunction(() => LOOK.grow === 1500);
    const atOnce = await tone(), written = fs.readFileSync(config, 'utf8');
    await page.reload();
    await page.waitForSelector('#session-clock-time');
    const again = await tone();
    check(/^#8b5cf6 \| auto \| 1500$/.test(atOnce) && again === '#8b5cf6 | #8b5cf6 #ec4899 | 1500' && /^ {6}normal: ["']#8b5cf6 #ec4899["']/m.test(written) && /^ {4}grow-time: 1\.5s/m.test(written), 'its colours and its time are changed in the Configs tab, and there at once and later', [atOnce, again].join(' then '));
    // by hand and without quotes YAML has nothing there: it says so, and everything goes on
    fs.writeFileSync(config, written.replace(/^( {6}normal:).*$/m, '$1 #8b5cf6'));
    const told = await consoleCommand(proxy, 'velocityconduit reload');
    await page.reload();
    await page.waitForSelector('#session-clock-time');
    check(/Write a colour in quotes/.test(proxy.text) && /auto \| 1500$/.test(await tone()), 'a colour without quotes is reported, and Weditor has its own', told);
    check(!faults.length, 'no script errors', faults.join('; '));
  } finally {
    await browser.close();
  }
  const warned = linesAbout(proxy.text, /^\[[\d:]+ (WARN|ERROR)\] \[velocityconduit\](?!.*(?:ov-send|Write a colour in quotes))/);
  check(!warned, 'the log is quiet otherwise', warned);
}

// ---- scenario: what became of a console code ----------------------------------------------------------------------------

async function codesScenario(plugin, procs) {
  let chromium;
  try {
    chromium = require('playwright').chromium;
  } catch (e) {
    setupFirst('playwright is not installed: npm install --prefix <tmp>/node-tools playwright, and its Chromium');
  }
  await prepareProxy([plugin.jar]);
  const config = path.join(DATA, 'config.yaml'), file = path.join(DATA, 'triggers', 'codes.yml');
  patchConfig(config, /^( {4}mode:) relay$/m, '$1 local', 'Weditor opens on this machine');
  patchConfig(config, /^( {4}port:) 38123$/m, `$1 ${PROXY_PORT + 5}`, 'on a port of this run');
  patchConfig(config, /^( {4}apply-ttl:) 5m$/m, '$1 15s', 'a code runs out after 15 seconds');
  patchConfig(config, /^( {4}session-ttl:) 30m$/m, '$1 40s', 'and a session nobody uses after 40');
  fs.writeFileSync(file, 'triggers:\n  cd-bell:\n    enabled: true\n    on: interval\n    every: 30m\n    actions:\n      - type: console_command\n        command: velocity plugins\n');
  const proxy = startProxy('proxy-codes.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  const from = proxy.mark();
  proxy.send('velocityconduit weditor');
  const link = await proxy.waitFor(/(https?:\/\/\S+#pair=[A-Za-z0-9_-]+)/, 15000, from);
  if (!link) throw new Error('the console gave no link to Weditor');
  const browser = await chromium.launch();
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en' });
    const page = await context.newPage();
    const faults = [];
    page.on('pageerror', (e) => faults.push(String(e)));
    page.setDefaultTimeout(15000);
    await page.goto(link[1]);
    await page.waitForSelector('#ov-players');
    const tab = async (kind) => {
      await page.click(`.tab[data-kind="${kind}"]`);
      await page.waitForFunction((wanted) => state.kind === wanted, kind);
    };
    const onDisk = () => (/enabled: (\w+)/.exec(fs.readFileSync(file, 'utf8')) || [])[1];
    // the switch of a trigger with a console action: the console has to confirm it
    const code = async () => {
      await tab('triggers');
      await page.evaluate(() => navShowDefinitions('triggers', 'cd-bell'));
      await page.waitForSelector("#detail h2:has-text('cd-bell')");
      await page.evaluate(() => { document.getElementById('toasts').textContent = ''; });
      await page.click('#enabled-toggle');
      return /weditor apply \S+ confirm/.exec(await page.locator('#review-host pre.mono').innerText())[0];
    };
    // the page asks every three seconds by itself while a code waits
    const ask = async () => {
      await page.waitForFunction(() => !state.consoleWaits.triggers, null, { timeout: 5000 }).catch(() => {});
      await sleep(400);
      return page.evaluate(() => ({ said: document.getElementById('toasts').innerText, waits: !!state.consoleWaits.triggers, draft: !!state.draftsByKind.triggers, code: !!document.querySelector('#review-host pre.mono') }));
    };

    const first = await code();
    await tab('commands');
    const waiting = await ask();
    check(!waiting.said && waiting.waits && waiting.draft, 'on the Commands tab the trigger goes on waiting', JSON.stringify(waiting));
    await consoleCommand(proxy, 'velocityconduit ' + first, 1500);
    const done = await ask();
    check(/^Console confirmation succeeded/.test(done.said) && !done.waits && !done.draft && onDisk() === 'false', 'the console confirms: the page says so, and the file has changed', JSON.stringify([done, onDisk()]));

    const second = await code();
    const other = await context.newPage();
    await other.goto(page.url().split('#')[0]);
    await other.waitForFunction(() => typeof state === 'object' && !!state.draftsByKind.triggers);
    await other.evaluate(() => { state.kind = 'triggers'; return api('/api/draft/discard', { method: 'POST', body: {} }); });
    await other.close();
    const dropped = await ask();
    check(/^The console did not confirm this change: its draft ran out/.test(dropped.said) && !dropped.waits && !dropped.draft && !dropped.code, 'a draft discarded in another tab is not called confirmed', JSON.stringify(dropped));
    await consoleCommand(proxy, 'velocityconduit ' + second, 1500);
    check(onDisk() === 'false', 'and its code does nothing any more', onDisk());

    await code();
    await sleep(15500);
    const late = await ask();
    check(/^The one-time code ran out before it was used/.test(late.said) && !late.waits && late.draft && !late.code && onDisk() === 'false', 'a code that ran out says so, and the draft stays', JSON.stringify(late));

    // from here on nobody does anything
    const left = () => page.evaluate(() => { const at = /^(\d+):(\d\d)$/.exec((document.getElementById('session-clock-time') || {}).textContent || ''); return at ? at[1] * 60 + Number(at[2]) : null; });
    const since = Date.now(), up = [];
    let last = await left();
    while (last !== null && Date.now() - since < 60000) {
      await sleep(400);
      const now = await left();
      if (now !== null && now > last) up.push(`${last} -> ${now}`);
      last = now;
    }
    const over = await page.locator('#gate:not(.hidden) #reconnect-input').count();
    check(!up.length && over === 1 && Date.now() - since < 48000, 'nobody does anything: the clock runs to its end and never goes back up, and there the page says by itself that the session is over', JSON.stringify([up, over, Date.now() - since]));
    check(!faults.length, 'no script errors', faults.join('; '));
  } finally {
    await browser.close();
  }
}

// ---- scenario: Show me on a real proxy (M40b) --------------------------------------------------------------------------

// Everything a preview must not do stands between the things it shows.
const SHOW_TRIGGERS = `triggers:
  sm-hello:
    on: join
    once: true
    conditions:
      - permission: nobody.has.this
    actions:
      - type: console_command
        command: velocity plugins
      - type: title
        title: "sm title"
        subtitle: "for %player_name%"
      - type: message
        message: "sm hello %player_name%"
      - delay: 1s
      - type: broadcast
        message: "sm everyone, %player_name%"
      - type: set_var
        name: sm_seen
        value: "yes"
      - type: connect
        server: arena
      - type: run_trigger
        trigger: sm-next
  sm-next:
    on: chain
    actions:
      - type: message
        message: "sm next"
`;

const TYPED_TRIGGERS = SHOW_TRIGGERS.replace('"sm next"', '"sm next, typed" # by hand');

async function showScenario(plugin, procs) {
  let chromium;
  try {
    chromium = require('playwright').chromium;
  } catch (e) {
    setupFirst('playwright is not installed: npm install --prefix <tmp>/node-tools playwright, and its Chromium');
  }
  const luckPerms = await luckPermsJar();
  await prepareProxy([plugin.jar, luckPerms.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, arena: BACKEND_PORT + 7 });
  const config = path.join(DATA, 'config.yaml'), file = path.join(DATA, 'triggers', 'show.yml');
  patchConfig(config, /^( {4}mode:) relay$/m, '$1 local', 'Weditor opens on this machine');
  patchConfig(config, /^( {4}port:) 38123$/m, `$1 ${PROXY_PORT + 5}`, 'on a port of this run');
  fs.writeFileSync(file, SHOW_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(path.join(RUN, 'limbo-arena'), BACKEND_PORT + 7, 'arena'));
  const proxy = startProxy('proxy-show.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  const owner = BOT + 'o', guest = BOT + 'g';
  await visit('the owner, once, so that LuckPerms knows them', { username: owner, script: () => sleep(2000) });
  await consoleCommand(proxy, `lpv user ${owner} permission set velocityconduit.* true`, 3000);

  // what one of them saw since the last question: the chat lines of this file and the titles
  const watch = (bot) => {
    const seen = [];
    bot.on('messagestr', (text) => { if (/sm (hello|everyone|next)/.test(text)) seen.push(text.trim()); });
    bot.on('title', (text, type) => { const said = JSON.stringify(text); if (/sm title|for /.test(said)) seen.push(`${type}: ${said.includes(bot.username) ? 'for ' + bot.username : (said.match(/sm title|for /) || [])[0]}`); });
    return () => seen.splice(0).sort().join(' | ');
  };
  const whole = (name) => [`sm everyone, ${name}`, `sm hello ${name}`, `subtitle: for ${name}`, 'title: sm title'].sort().join(' | ');
  const began = proxy.mark();
  const browser = await chromium.launch();
  let there;
  try {
    const seen = await visit('the owner', { username: owner, script: async (bot, chat) => {
      const own = watch(bot);
      there = await visit('a player beside them', { username: guest, script: async (other) => {
        const others = watch(other);
        await sleep(2500);
        check(!own() && !others(), 'joining runs nothing: the condition is one that nobody meets');

        // in chat, for oneself
        bot.chat('/velocityconduit editor play trigger sm-hello');
        await sleep(3500);
        const mine = own(), not = others();
        check(mine === whole(owner), '/velocityconduit editor play shows the whole of it, whatever its condition says', mine);
        check(!not, 'the player beside them sees nothing, not even the broadcast', not);
        const told = chat.join('\n');
        check(/Console command/.test(told) && /Send to a server|server/i.test(told) && !/console_command|run_trigger/.test(told), 'the chat names what was left out, in words', told.slice(-600));

        // in Weditor, opened from the console, for the other one, with a change that is not saved
        const from = proxy.mark();
        proxy.send('velocityconduit weditor');
        const link = await proxy.waitFor(/(https?:\/\/\S+#pair=[A-Za-z0-9_-]+)/, 15000, from);
        if (!link) throw new Error('the console gave no link to Weditor');
        const page = await (await browser.newContext({ viewport: { width: 1280, height: 720 }, locale: 'en' })).newPage();
        const faults = [];
        page.on('pageerror', (e) => faults.push(String(e)));
        page.setDefaultTimeout(15000);
        await page.goto(link[1]);
        await page.waitForSelector('#ov-players');
        await page.evaluate(() => { navShowDefinitions('triggers', 'sm-hello'); loadList(); });
        await page.waitForSelector('#definition-show');
        await page.click('#definition-show');
        await page.click('#show-choose');
        await page.waitForSelector('.show-person');
        const people = await page.locator('.show-person').allInnerTexts();
        check(people.length === 2 && people.every((one) => /lobby/.test(one)), 'the console is asked who sees it: both players, with their server', JSON.stringify(people));
        await page.click(`.show-person[title="${guest}"]`);
        await page.waitForFunction((name) => { const said = document.querySelector('#show-overlay .anim-hint[role=status]'); return said && said.textContent.includes(name); }, guest);
        await sleep(2500); // it says so as soon as it begins, and the last message comes a second later
        const chosen = others(), quiet = own();
        await page.screenshot({ path: path.join(RUN, 'weditor-show.png') });
        check(chosen === whole(guest) && !quiet, 'the chosen one sees it, with their own name in it, and the owner does not', JSON.stringify([chosen, quiet]));
        const left = await page.locator('.show-left-list li').allInnerTexts();
        check(left.length === 4 && /velocity plugins/.test(left[0]) && /arena/.test(left.join()) && /sm-next/.test(left.join()), 'the page names the four things left out', JSON.stringify(left));

        // M40c: the message written with the text tools: a blend over all of it, the name in it too, and a link on one word
        await page.click('#show-overlay .ps-close');
        await page.locator('#action-editor li.block', { hasText: 'sm hello' }).locator('.block-open').click();
        const text = page.locator('#action-field-message');
        await text.waitFor();
        const press = async (tool, words) => {
          await text.evaluate((node, part) => { node.focus(); const at = node.value.indexOf(part); node.setSelectionRange(at, at + part.length); }, words);
          await page.locator('#action-editor .text-tool[data-tool="' + tool + '"]').click();
          await page.waitForSelector('.popover');
        };
        await press('colour', '');
        await page.click('.text-blends button');
        await press('link', 'hello');
        await page.fill('#text-link-value', 'example.com/?a=1&b=2');
        await page.click('#text-link-add');
        const written = await text.inputValue();
        await page.click('#action-editor .action-submit');
        await page.waitForSelector('.draft-actions');
        await sleep(1200);
        others();
        const raw = [];
        other.on('message', (message) => raw.push(JSON.stringify(message)));
        await page.click('#definition-show');
        await page.click('#show-choose');
        await page.click(`.show-person[title="${guest}"]`);
        await sleep(3000);
        const hello = raw.filter((one) => /example\.com/.test(one)).join();
        check(others() === whole(guest), 'a message with a blend is read in the game with the name filled in', written);
        check(/example\.com\/\?a=1&b=2/.test(hello) && new Set(hello.match(/#[0-9a-f]{6}/gi)).size > 8, 'in its colours, and the address of its link is whole', hello.slice(0, 1200));
        await page.evaluate(() => api('/api/draft/discard', { method: 'POST', body: {} }));

        // the same page, typing: one definition as YAML, saved, and the proxy runs what was typed
        await page.reload();
        await page.waitForSelector('#definition-show'); // it opens again where it was
        await page.evaluate(() => { navShowDefinitions('triggers', 'sm-next'); loadList(); });
        await page.waitForFunction(() => state.detail && state.detail.name === 'sm-next');
        await page.click('#does-view-yaml');
        await page.click('#yaml-edit');
        const lines = await page.inputValue('#yaml-text');
        await page.fill('#yaml-text', lines.replace('"sm next"', '"sm next, typed" # by hand'));
        await page.click('#yaml-put');
        await page.click('.draft-save:not([disabled])');
        await waitUntil(() => fs.readFileSync(file, 'utf8') !== SHOW_TRIGGERS, 15000);
        check(fs.readFileSync(file, 'utf8') === TYPED_TRIGGERS, 'what was typed as YAML is in the file, comment and all, and nothing else moved', fs.readFileSync(file, 'utf8').slice(-300));
        await sleep(1500);
        others();
        const typed = chat.length;
        bot.chat('/velocityconduit editor play trigger sm-next');
        await sleep(2000);
        check(chat.slice(typed).includes('sm next, typed'), 'and the proxy runs it', JSON.stringify(chat.slice(typed)));
        check(!faults.length, 'no script errors', faults.join('; '));
      } });
    } });
    check(seen.joined && !seen.problem && there.joined && !there.problem, 'nobody was moved or lost the connection', seen.problem || (there && there.problem));
  } finally {
    await browser.close();
  }
  const log = proxy.text.slice(began);
  check(!/-> arena|connected.*arena/i.test(log), 'nobody was sent to the other server', linesAbout(log, /arena/));
  const history = await consoleCommand(proxy, 'velocityconduit history');
  check(!/ran sm-/.test(history) && !/Loaded plugins|Plugins \(/i.test(log), 'no run is in the history, and the console command did not run', history);
  check(fs.readFileSync(file, 'utf8') === TYPED_TRIGGERS, 'showing changed nothing in the file');

  // "once" is not used up: with the condition away, the next join is the first
  fs.writeFileSync(file, SHOW_TRIGGERS.replace(/ {4}conditions:\n.*\n/, '').replace(/ {6}- type: connect\n.*\n/, ''));
  await consoleCommand(proxy, 'velocityconduit reload');
  const real = await visit('the player comes back', { username: guest, script: () => sleep(4000) });
  check(real.chat.includes(`sm hello ${guest}`) && real.chat.includes('sm next'), 'a once-only trigger still runs for them afterwards: nothing was counted', JSON.stringify(real.chat));
  const again = await visit('and once more', { username: guest, script: () => sleep(3000) });
  check(!again.chat.some((line) => /^sm /.test(line)), 'and then no more', JSON.stringify(again.chat));
  const warned = linesAbout(proxy.text, /^\[[\d:]+ (WARN|ERROR)\] \[velocityconduit\]/);
  check(!warned, 'the log is quiet', warned);
}

// ---- scenario: animations on a real proxy (M41) -------------------------------------------------------------------------

const ANIMATION_COMMANDS = `commands:
  amhello:
    type: sequence
    command: /amhello
    actions:
      - type: animation
        show: title
        text: "<gold>Welcome"
        in: typewriter
        in-time: 700ms
        while: shine
        stay: 2s
        out: none
        wait: false
      - type: animation
        show: subtitle
        text: "%player_name%"
        in: fade
        after: 500ms
        stay: 1500ms
        wait: false
      - type: animation
        show: actionbar
        text: "am <count>"
        in: none
        stay: 3s
        out: none
        wait: false
      - type: animation
        show: bossbar
        text: "<red>am bar"
        in: none
        progress: drain
        stay: 3s
        out: none
      - type: message
        message: "am done"
  amserver:
    type: sequence
    command: /amserver
    actions:
      - type: animation
        show: title
        text: "for this server"
        in: none
        while: colors
        stay: 6s
        out: none
        to: server
`;

/**
 * What the game of a bot shows, worked out from the packets as they come: the words at each place now, and every change with
 * its time. A title is gone when its times have run out, which only its own packet and the one with the times start again.
 */
function gameScreen(bot, version) {
  const ChatMessage = require('prismarine-chat')(version);
  const words = (text) => ChatMessage.fromNotch(text).toString();
  const screen = { title: '', subtitle: '', actionbar: '', bars: new Map(), changes: [], ends: 0, gaps: 0, chat: [] };
  let times = 100 * 50;
  const put = (place, text) => { screen[place] = text; screen.changes.push([Date.now(), place, text]); };
  const again = () => { if (screen.ends && Date.now() > screen.ends) screen.gaps++; screen.ends = Date.now() + times; };
  const does = {
    title: (text) => { again(); put('title', words(text)); },
    subtitle: (text) => put('subtitle', words(text)),
    actionbar: (text) => put('actionbar', words(text)),
    times: (d) => { times = (d.fadeIn + d.stay + d.fadeOut) * 50; if (screen.ends) again(); },
    clear: () => { screen.ends = 0; put('title', ''); put('subtitle', ''); },
  };
  const old = Number(version.split('.')[1]) < 11 ? ['title', 'subtitle', 'times', 'clear', 'clear'] : ['title', 'subtitle', 'actionbar', 'times', 'clear', 'clear'];
  const game = bot._client;
  game.on('title', (d) => { const what = old[d.action]; does[what](what === 'times' ? d : d.text); });
  game.on('set_title_text', (d) => does.title(d.text));
  game.on('set_title_subtitle', (d) => does.subtitle(d.text));
  game.on('set_title_time', does.times);
  game.on('clear_titles', does.clear);
  game.on('action_bar', (d) => does.actionbar(d.text));
  game.on('chat', (d) => { if (d.position === 2) does.actionbar(d.message); });
  game.on('boss_bar', (d) => {
    const id = String(d.entityUUID);
    if (d.action === 1) { screen.bars.delete(id); screen.changes.push([Date.now(), 'bar', '']); return; }
    const bar = screen.bars.get(id) || {};
    if (d.title !== undefined) bar.name = words(d.title);
    if (d.health !== undefined) bar.health = d.health;
    screen.bars.set(id, bar);
    screen.changes.push([Date.now(), 'bar', `${bar.name} ${Number(bar.health).toFixed(2)}`]);
  });
  bot.on('messagestr', (text) => screen.chat.push([Date.now(), text]));
  /** The different texts of a place in their order, without the spaces that keep the letters where they are. */
  screen.said = (place) => screen.changes.filter((one) => one[1] === place).map((one) => one[2].trim()).filter((text, at, all) => text !== all[at - 1]);
  screen.first = (place, test = () => true) => (screen.changes.find((one) => one[1] === place && test(one[2].trim())) || [0])[0];
  /** The bars of this file: a NanoLimbo has one of its own. */
  screen.bar = () => [...screen.bars.values()].filter((bar) => /^am bar/.test(bar.name)).length;
  screen.forget = () => { screen.changes.length = 0; screen.chat.length = 0; screen.gaps = 0; };
  return screen;
}

/**
 * A bot that stays until it is told to go; its game's screen is kept from the first packet on. It stands still: a NanoLimbo has no
 * ground, so by the rules of the game a bot would fall there for ever, and nobody who moves is away.
 */
function player(username, version = BOT_VERSION, prepared = null) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: PROXY_PORT, username, auth: 'offline', version, physicsEnabled: false });
    if (prepared) prepared(bot);
    const one = { bot, version, name: username, screen: gameScreen(bot, version), problem: null, gone: false };
    bot.on('kicked', (r) => { one.problem = typeof r === 'string' ? r : JSON.stringify(r); });
    bot.on('error', (e) => { one.problem = one.problem || String(e && e.message || e); });
    bot.on('end', () => { one.gone = true; });
    bot.once('login', () => resolve(one));
    setTimeout(() => reject(new Error(`${username} (${version}) did not join: ${one.problem}`)), 30000).unref();
  });
}

async function animationScenario(plugin, procs) {
  let chromium;
  try {
    chromium = require('playwright').chromium;
  } catch (e) {
    setupFirst('playwright is not installed: npm install --prefix <tmp>/node-tools playwright, and its Chromium');
  }
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, arena: BACKEND_PORT + 7 });
  const config = path.join(DATA, 'config.yaml'), file = path.join(DATA, 'commands', 'animation.yml');
  patchConfig(config, /^( {4}mode:) relay$/m, '$1 local', 'Weditor opens on this machine');
  patchConfig(config, /^( {4}port:) 38123$/m, `$1 ${PROXY_PORT + 5}`, 'on a port of this run');
  fs.writeFileSync(file, ANIMATION_COMMANDS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(path.join(RUN, 'limbo-arena'), BACKEND_PORT + 7, 'arena'));
  const proxy = startProxy('proxy-animation.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');

  // ---- one game of every kind, all of them at the same time
  const versions = ['1.8.8', '1.12.2', '1.16.5', '1.20.1', '1.21.4'];
  const [newcomer, goer, ...all] = await Promise.all([player(`${BOT}n`), player(`${BOT}g`, '1.21.4'), ...versions.map((version, at) => player(`${BOT}${at}`, version))]);
  await sleep(1500);
  all.forEach((one) => { one.screen.forget(); one.asked = Date.now(); one.bot.chat('/amhello'); });
  newcomer.screen.forget();
  newcomer.bot.chat('/showcase'); // what a new server has; it is looked at when it is over
  await sleep(5000);
  const alone = all.every((one) => !one.screen.said('title').includes('WELCOME') && !one.screen.said('bar').some((text) => text.startsWith('The show')));
  for (const { screen, version, name, problem } of all) {
    const began = screen.first('title'), typed = screen.said('title'), full = screen.first('title', (text) => text === 'Welcome'), done = (screen.chat.find((one) => one[1] === 'am done') || [0])[0];
    check(typed.slice(0, 7).join() === 'W,We,Wel,Welc,Welco,Welcom,Welcome', `${version}: the title is typed letter by letter`, JSON.stringify([typed, problem]));
    soon(full - began >= 400 && full - began <= 1200, `${version}: and in its time`, `${full - began} ms`);
    soon(Math.abs(screen.first('subtitle', (text) => text === name) - began - 500) <= 300 && screen.gaps === 0, `${version}: the subtitle comes half a second later, and the title never goes out meanwhile`, JSON.stringify([screen.first('subtitle', (text) => text === name) - began, screen.gaps]));
    const counts = screen.said('actionbar');
    const each = ['am 2', 'am 1'].map((text) => screen.first('actionbar', (now) => now === text) - began);
    check(counts.join().startsWith('am 3,am 2,am 1'), `${version}: the action bar counts`, JSON.stringify(counts));
    soon(Math.abs(each[0] - 1000) <= 300 && Math.abs(each[1] - 2000) <= 300, `${version}: a second at a time`, JSON.stringify(each));
    const bars = screen.said('bar');
    check(version === '1.8.8' ? !bars.length : bars[0].startsWith('am bar 1.0') && bars.length > 10 && bars[bars.length - 1] === '' && !screen.bar(), `${version}: ${version === '1.8.8' ? 'there is no boss bar in this game, and nothing is wrong' : 'the boss bar empties and goes'}`, JSON.stringify(bars.slice(0, 3).concat(bars.slice(-2))));
    check(done >= began + 3300 && !screen.title.trim() && !screen.subtitle.trim() && !screen.actionbar.trim(), `${version}: the next action comes when the last of them is over, and nothing is left`, JSON.stringify([done - began, screen.title, screen.subtitle, screen.actionbar]));
    soon(done <= began + 4000, `${version}: and at once then`, `${done - began} ms`);
  }

  // ---- who sees it, who comes, who goes
  const [first, second, away, late, leaver] = all;
  away.bot.chat('/server arena');
  await sleep(2500);
  leaver.bot.quit();
  await sleep(500);
  all.forEach((one) => one.screen.forget());
  first.bot.chat('/amserver');
  await sleep(1000);
  const there = [first, second, late].map((one) => one.screen.title), other = away.screen.changes.length;
  check(there.every((text) => text === 'for this server') && !other, 'to: server is for those on that server alone', JSON.stringify([there, other]));
  away.bot.chat('/server lobby');
  goer.screen.forget();
  [second, goer].forEach((one) => one.bot.chat('/server arena'));
  await sleep(2500);
  check(away.screen.title === 'for this server', 'who comes there sees it from then on', away.screen.title);
  // each backend greets those who come with "Welcome!" as a title of its own, at once
  const left = [second, goer].map((one) => one.screen.said('title').filter(Boolean));
  check(left[0].join() === 'for this server,Welcome!' && left[1].join().replace('for this server,', '') === 'Welcome!', 'for who goes away it is over, and the greeting of the server they come to stays (1.12.2 and 1.21.4)', JSON.stringify(left));
  await sleep(3500);
  check([first, away, late].every((one) => !one.screen.title.trim()), 'and it is over for all of them');

  // ---- the show of a new server, which began 15 seconds ago
  const show = newcomer.screen, bar = show.said('bar').filter((text) => /^The show ends in|^Thank you/.test(text)), counted = [...new Set(bar.map((text) => (text.match(/ends in (\d+)/) || [])[1]).filter(Boolean))];
  const train = show.said('actionbar'), whole = train.indexOf('\u2584\u2588\u2584\u2584\u2588\u2584\u2588=[NEXT]=[STATION]=\u2588\u2584\u2588');
  check(show.said('title').includes('WELCOME') && show.said('subtitle').includes(`Only you can see this, ${newcomer.name}`), '/showcase of a new server: big letters, and a line below them that types itself', JSON.stringify([show.said('title'), show.said('subtitle').slice(-3)]));
  check(counted.join() === '10,9,8,7,6,5,4,3,2,1' && bar.some((text) => text.startsWith('Thank you for watching!')) && ![...show.bars.values()].some((one) => /^The show|^Thank you/.test(one.name)), 'a bar counts down from ten, says thank you and goes', JSON.stringify([counted, bar.slice(-2)]));
  check(whole > 3 && train.length > whole + 3 && !show.actionbar.trim(), 'and the train comes, stops and leaves', JSON.stringify([whole, train.length, train.slice(0, 4), show.actionbar]));
  const lines = show.chat.filter((one) => one[1].includes(`Hello ${newcomer.name}!`)).map((one) => one[0] - show.first('title'));
  const over = Math.max(...show.changes.filter((one) => one[1] === 'actionbar' || one[1] === 'bar').map((one) => one[0])) - show.first('title'); // a title of another command is there by then
  check(lines.length === 1 && lines[0] >= over - 100 && lines[0] <= over + 1000 && over > 9000, 'then its lines in chat, which would cover the train before', JSON.stringify([lines, over, show.chat]));
  check(alone, 'nobody else sees any of it');
  const online = [newcomer, first, second, away, late];
  online.forEach((one) => one.screen.forget());
  const answer = await consoleCommand(proxy, 'showcase', 1500);
  check(/can only be used by players/.test(answer) && online.every((one) => !one.screen.said('title').length && !one.screen.said('bar').some((text) => text.startsWith('The show'))), 'the console is told that it is for players, and nobody sees a thing', answer);
  all.forEach((one) => one.screen.forget());
  first.bot.chat('/amhello');
  late.bot.chat('/amhello');
  await sleep(900);
  first.bot.chat('/server arena');
  late.bot.quit();
  await sleep(1300);
  check(first.screen.title.trim() === 'Welcome' && first.screen.subtitle.trim() === first.name, 'it goes on for somebody who changes the server meanwhile', JSON.stringify([first.screen.title, first.screen.subtitle]));
  await consoleCommand(proxy, 'velocityconduit reload', 2500);
  check(!first.screen.title.trim() && away.screen.chat.every((one) => one[1] !== 'am done'), 'and ends, whatever is reloaded meanwhile', first.screen.title);

  // ---- made in Weditor: played while it is made, saved, and then it is what the command plays
  const browser = await chromium.launch();
  try {
    const from = proxy.mark();
    proxy.send('velocityconduit weditor');
    const link = await proxy.waitFor(/(https?:\/\/\S+#pair=[A-Za-z0-9_-]+)/, 15000, from);
    if (!link) throw new Error('the console gave no link to Weditor');
    const page = await (await browser.newContext({ viewport: { width: 1280, height: 720 }, locale: 'en' })).newPage();
    const faults = [];
    page.on('pageerror', (e) => faults.push(String(e)));
    page.setDefaultTimeout(15000);
    await page.goto(link[1]);
    await page.waitForSelector('#ov-players');
    await page.evaluate(() => { navShowDefinitions('commands', 'amhello'); loadList(); });
    await page.click('#action-block-1 .block-open');
    await page.waitForSelector('#anim-overlay');
    check(await page.locator('#anim-overlay .anim-line-name:not(.is-add)').count() === 4, 'Weditor opens the four that play together as one');
    away.screen.forget();
    await page.click('#anim-live');
    await page.click(`.show-person[title="${away.name}"]`);
    await waitUntil(() => away.screen.title.trim() === 'Welcome', 5000);
    check(away.screen.title.trim() === 'Welcome' && away.screen.subtitle.trim() === away.name && !first.screen.title.trim(), 'the chosen player sees it while it is made, and nobody else does', JSON.stringify([away.screen.title, away.screen.subtitle, first.screen.title]));
    await page.click('#anim-tab-text');
    await page.fill('#anim-text', '<aqua>Made here');
    await waitUntil(() => away.screen.title.trim() === 'Made here', 8000);
    check(away.screen.title.trim() === 'Made here', 'a change is seen in the game a moment later', away.screen.title);
    await page.screenshot({ path: path.join(RUN, 'weditor-animation.png') });
    await page.click('#anim-live');
    await waitUntil(() => !away.screen.title.trim() && !away.screen.bar(), 5000);
    check(!away.screen.title.trim() && !away.screen.actionbar.trim() && !away.screen.bar(), 'a second press takes it all away');
    await page.click('#anim-done');
    await page.waitForSelector('#anim-overlay', { state: 'detached' });
    await page.click('.draft-save:not([disabled])');
    await waitUntil(() => /Made here/.test(fs.readFileSync(file, 'utf8')), 15000);
    const saved = fs.readFileSync(file, 'utf8');
    const read = (text) => JSON.stringify(require('./example-yaml.cjs').parseExampleYaml(text)); // the way a list is set in and quoted is the library's
    check(read(saved) === read(ANIMATION_COMMANDS.replace('<gold>Welcome', '<aqua>Made here')), 'only the changed words are changed in the file', saved.slice(0, 900));
    await sleep(1500);
    away.screen.forget();
    away.bot.chat('/amhello');
    await waitUntil(() => away.screen.title.trim() === 'Made here', 5000);
    check(away.screen.title.trim() === 'Made here', 'and the command plays what was made', JSON.stringify(away.screen.said('title')));
    check(!faults.length, 'no script errors', faults.join('; '));
  } finally {
    await browser.close();
  }
  await proxy.stop('end');
  const wrong = linesAbout(proxy.text, /(WARN|ERROR|Exception)/).split('\n').filter((line) => line.trim() && !/velocity\.toml|offline|online-mode|unsafe|WARNING: |native/i.test(line)).join('\n');
  check(!wrong, 'the log is quiet, also about those who left in the middle and a proxy that stops while one plays', wrong);
}

// ---- scenario: the examples of a new server --------------------------------------------------------------------------

async function defaultsScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, arena: BACKEND_PORT + 7 });
  const file = path.join(DATA, 'triggers', 'default.yaml');
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const arena = await limbo(path.join(RUN, 'limbo-arena'), BACKEND_PORT + 7, 'arena');
  procs.push(arena);
  const proxy = startProxy('proxy-defaults.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  check(/New here\?/.test(proxy.text), 'with the examples alone, the console still says where to begin');

  const [one, other] = await Promise.all([player(`${BOT}a`), player(`${BOT}b`)]);
  await sleep(2500);
  const quiet = [];
  // what a command shows, from when it is typed until `ms` later
  const typed = async (command, ms) => {
    [one, other].forEach((each) => each.screen.forget());
    one.bot.chat(command);
    await sleep(ms);
    if (other.screen.changes.length || other.screen.chat.length) quiet.push([command, other.screen.changes.slice(0, 3), other.screen.chat]);
    return one.screen;
  };
  const train = await typed('/train', 12500), whole = `\u2584\u2588\u2584\u2584\u2588\u2584\u2588=[${one.name}]=[lobby]=\u2588\u2584\u2588`;
  check(['3', '2', '1'].every((left) => train.said('bar').some((text) => text.startsWith(`Your train arrives in ${left}`))) && train.said('actionbar').includes(whole) && !train.actionbar.trim() && train.chat.some((line) => /That was yours.*Next train/.test(line[1])), '/train: it is counted in, goes by with the name of the player and of the server, and leaves', JSON.stringify([train.said('bar').slice(0, 3), train.said('actionbar').filter((text) => text.length > 30).slice(0, 2), train.chat]));
  const liftoff = await typed('/liftoff', 8500);
  check(liftoff.said('title').slice(0, 6).join() === '5,4,3,2,1,LIFTOFF!' && new Set(liftoff.said('subtitle').filter((text) => /^Engines/.test(text))).size === 1 && !liftoff.title.trim(), '/liftoff: five numbers and the word, the engines below them', JSON.stringify([liftoff.said('title'), liftoff.said('subtitle')]));
  const fortune = await typed('/fortune', 2500), number = fortune.said('title').pop();
  check(/^([1-9]\d?|100)$/.test(number) && fortune.said('subtitle').includes('Your luck today, out of 100'), '/fortune: a number from 1 to 100', JSON.stringify(fortune.said('title')));
  const again = await typed('/fortune', 1000);
  check(!again.said('title').some((text) => /^\d+$/.test(text) && text !== number) && again.chat.length === 1, 'and a second try has to wait', JSON.stringify(again.chat));
  await sleep(3500);
  const chest = await typed('/chest', 5500), prizes = ['An old boot', 'A diamond!', 'THE CROWN'];
  check([4, 3, 2, 1, 0].every((left) => chest.said('subtitle').some((text) => text.endsWith(`opens in ${left}`))) && prizes.filter((prize) => chest.said('title').includes(prize)).length === 1, '/chest: five turns, then exactly one of the three prizes', JSON.stringify([chest.said('subtitle'), chest.said('title').slice(-4)]));
  await sleep(1500);
  const menu = (await typed('/network', 700)).chat.map((line) => line[1]).join(' ');
  check(/You are on lobby/.test(menu) && /\[Players\] \[My ping\]/.test(menu), '/network: a menu', menu);
  const players = (await typed('/network players', 700)).chat.map((line) => line[1]).join(' ');
  check(/2 online, 2 of them on your server/.test(players), 'its first entry counts the players', players);
  const ping = await typed('/network ping', 11500);
  check(ping.said('bar').some((text) => /^Your ping is \d+ ms, live/.test(text)) && ![...ping.bars.values()].some((bar) => /ping/.test(bar.name)), 'the second one shows the ping for ten seconds', JSON.stringify(ping.said('bar').slice(0, 3)));
  const note = [];
  for (const line of ['/note', '/note buy bread', '/note']) note.push((await typed(line, 700)).chat.map((said) => said[1]).join(' '));
  check(/Write one with/.test(note[0]) && /Noted: buy bread/.test(note[1]) && /Your note: buy bread/.test(note[2]), '/note: what was written is there again', JSON.stringify(note));
  const online = (await typed('/online', 700)).chat.map((line) => line[1]).join(' ');
  check(/Online now: 2 \(page 1 of 1\)/.test(online) && online.includes(`${other.name} on lobby`), '/online: who is there', online);

  // what stands on the screen of the game: a chest to click, a book, a window, lines at the side (M43f)
  const packets = [], got = (name) => packets.filter(([each]) => each === name).map(([, data]) => data);
  one.bot._client.on('packet', (data, meta) => packets.push([meta.name, data]));
  const click = (slot) => {
    const nothing = require('prismarine-item')(one.bot.registry).toNotch(null), hashed = JSON.stringify(require('minecraft-data')(BOT_VERSION).protocol).includes('HashedSlot');
    one.bot._client.write('window_click', { windowId: one.bot.currentWindow.id, stateId: 0, slot, mouseButton: 0, action: 7, mode: 0, changedSlots: [], item: nothing, cursorItem: hashed ? undefined : nothing });
  };
  await typed('/menu', 900);
  const rows = one.bot.currentWindow, seen = (slot) => (rows && rows.slots[slot] ? `${rows.slots[slot].name} ${rows.slots[slot].count}` : '');
  check([4, 10, 12, 31].map(seen).join() === 'player_head 1,firework_rocket 1,clock 2,barrier 1' && /glass_pane/.test(seen(0)), '/menu: a chest, and the clock in it counts who is online', JSON.stringify([4, 10, 12, 31, 0].map(seen)));
  if (rows) {
    packets.length = 0;
    click(16);
    const sounds = () => packets.filter(([name]) => /sound_effect$/.test(name)).length;
    await waitUntil(sounds, 3000);
    check(sounds() === 1 && !!one.bot.currentWindow, 'a click on the bell rings it, and the menu stays', packets.map(([name]) => name).join());
    click(31);
    await waitUntil(() => !one.bot.currentWindow, 3000);
    check(!one.bot.currentWindow, 'a click on Close closes it');
  }
  packets.length = 0;
  await typed('/handbook', 700);
  check(got('open_book').length === 1, '/handbook: a book opens', packets.map(([name]) => name).join());
  const windowed = require('minecraft-data')(BOT_VERSION).version.version >= 771; // 1.21.6 is the first game that has them
  packets.length = 0;
  const asked = (await typed('/feedback', 700)).chat.map((line) => line[1]).join(' ');
  check(windowed ? got('show_dialog').length === 1 : /What do you think of us\?/.test(asked) && /Send/.test(asked), `/feedback: ${windowed ? 'a window' : 'its texts and buttons in chat for an older game'}`, asked);
  packets.length = 0;
  await typed('/panel', 900);
  const ChatMessage = require('prismarine-chat')(BOT_VERSION), words = (text) => (text ? ChatMessage.fromNotch(text).toString() : '');
  const lines = got('scoreboard_objective').map((one) => words(one.displayText)).concat(got('scoreboard_score').sort((a, b) => b.value - a.value).map((one) => words(one.display_name)));
  check(got('scoreboard_display_objective').length === 1 && lines[0] === 'MY NETWORK' && lines.includes('Server: lobby') && lines.some((line) => /^Everywhere: 2/.test(line)), '/panel: lines at the right side', JSON.stringify(lines));
  const off = (await typed('/panel off', 700)).chat.map((line) => line[1]).join(' ');
  check(/The panel is gone/.test(off), 'and /panel off takes them away', off);
  check(!quiet.length, 'nobody else sees any of it', JSON.stringify(quiet));

  // somebody switches the triggers on, but for the two that wait for an evening; who does nothing falls asleep sooner here
  const text = fs.readFileSync(file, 'utf8');
  fs.writeFileSync(file, text.replace(/after: 10m/g, 'after: 20s').split(/(?=^ {2}[a-z-]+:$)/m).map((part) => (/^ {2}(friday-event|lucky-evening):/.test(part) ? part : part.replace('enabled: false', 'enabled: true'))).join(''));
  const loaded = await consoleCommand(proxy, 'velocityconduit reload', 1500);
  check(/13 triggers from .* 0 skipped/.test(loaded) && !/WARN|ERROR/.test(loaded), 'the triggers are switched on, and nothing is wrong with them', loaded);
  const fresh = await player(`${BOT}c`), screen = fresh.screen;
  await sleep(6500);
  check(screen.said('title').includes('MY NETWORK') && screen.said('subtitle').includes(`Welcome, ${fresh.name}!`) && screen.chat.some((line) => /New here\? \[Look around\] \[See a show\]/.test(line[1])), 'welcome-show, then welcome-tips: a new player is greeted', JSON.stringify([screen.said('title').slice(-3), screen.said('subtitle').slice(-3), screen.chat]));
  check(screen.said('actionbar').includes('Visit number 1'), 'visit-counter: their first visit', JSON.stringify(screen.said('actionbar').slice(-3)));
  screen.forget();
  fresh.bot.chat('/server arena');
  await sleep(4500);
  check(screen.said('actionbar').some((shown) => shown.includes('=[NEXT STOP]=[arena]=')), 'next-stop: the train to the other server', JSON.stringify(screen.said('actionbar').slice(-3)));
  screen.forget();
  fresh.bot.chat('/plugins');
  await sleep(1000);
  check(screen.chat.some((line) => /Only our staff can use \/plugins/.test(line[1])), 'hide-plugins: a player is told no', JSON.stringify(screen.chat));
  screen.forget();
  fresh.bot.chat('how do i join from home?');
  await waitUntil(() => screen.chat.some((line) => /The address is play\.example\.com/.test(line[1])), 3000);
  check(screen.chat.some((line) => /The address is play\.example\.com/.test(line[1])), 'how-to-join: who asks for the address gets it', JSON.stringify(screen.chat));
  check(!screen.chat.some((line) => /Your team is gathering/.test(line[1])), 'team-call: not for somebody without a team');
  const list = await new Promise((done) => require('minecraft-protocol').ping({ host: '127.0.0.1', port: PROXY_PORT, version: BOT_VERSION }, (error, answer) => done(JSON.stringify(error ? String(error) : answer.description))));
  check(/are playing right now|are unwrapping presents/.test(list), 'our-line: what a game shows for this network', list);
  // the other two have done nothing for a while; one of them writes something
  await waitUntil(() => one.screen.chat.some((line) => /has fallen asleep/.test(line[1])), 25000);
  check(one.screen.chat.some((line) => /has fallen asleep/.test(line[1])), 'fell-asleep: the others hear of it', JSON.stringify(one.screen.chat.slice(-4)));
  one.screen.forget();
  one.bot.chat('here again');
  await waitUntil(() => one.screen.chat.some((line) => /You were away for/.test(line[1])), 4000);
  check(one.screen.chat.some((line) => /You were away for/.test(line[1])), 'woke-up: and they are told how long it was', JSON.stringify(one.screen.chat.slice(-4)));
  screen.forget();
  await arena.kill();
  await waitUntil(() => screen.chat.some((line) => /arena has stopped/.test(line[1])), 15000);
  check(screen.chat.some((line) => /arena has stopped\. You are safe in the lobby/.test(line[1])) && !fresh.gone, 'server-rescue: their server stops, and they are in the lobby', JSON.stringify([screen.chat, fresh.problem]));
  [one, other, fresh].forEach((each) => each.bot.quit());
}

// ---- scenario: a backend that stops (M40e) -----------------------------------------------------------------------------

const STOP_TRIGGERS = `triggers:
  st-back:
    on: server_stopped
    conditions:
      - server: game
    actions:
      - type: connect
        server: [hub-a, hub-b]
      - type: message
        message: "st %stopped_server% stopped, %player_name% is on %server_name%"
`;
const STOP_COMMANDS = `commands:
  st-game:
    type: server
    command: /st-game
    server: game
  st-any:
    type: server
    command: /st-any
    server: [hub-a, hub-b]
    pick: first
  st-where:
    type: message_self
    command: /st-where
    message: "st here %server_name%"
`;

async function stopScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  // hub-a is in the list and never there; velocity's own way back is the lobby, so that hub-b can only be the plugin's doing
  const game = BACKEND_PORT + 6;
  patchVelocityToml({ lobby: BACKEND_PORT, game: BACKEND_PORT + 5, 'hub-a': BACKEND_PORT + 8, 'hub-b': BACKEND_PORT + 7 });
  fs.writeFileSync(path.join(DATA, 'triggers', 'stop.yml'), STOP_TRIGGERS);
  fs.writeFileSync(path.join(DATA, 'commands', 'stop.yml'), STOP_COMMANDS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(path.join(RUN, 'limbo-hub'), BACKEND_PORT + 7, 'hub'));
  let backend = await limbo(path.join(RUN, 'limbo-game'), game, 'game');
  procs.push(backend);

  // the game server is reached through a door, so that single players can be dropped while the server goes on
  const net = require('net'), open = new Set();
  const door = net.createServer((from) => {
    const to = net.connect(game, '127.0.0.1');
    const pair = { from, bytes: 0, drop: () => { from.destroy(); to.destroy(); } };
    open.add(pair);
    from.on('data', (d) => { pair.bytes += d.length; to.write(d); });
    to.on('data', (d) => from.write(d));
    for (const end of [from, to]) { end.on('error', pair.drop); end.on('close', () => { pair.drop(); open.delete(pair); }); }
  });
  await new Promise((r) => door.listen(BACKEND_PORT + 5, '127.0.0.1', r));

  const proxy = startProxy('proxy-stop.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  const names = [BOT + 'a', BOT + 'b'];
  let ready = 0;
  const said = {};
  const steps = [
    ['drop', async () => open.forEach((pair) => pair.drop()), 'lobby', 0],
    ['kill', async () => { await backend.kill(); }, 'hub-b', 1],
    ['stop', async () => { await backend.stop(); }, 'hub-b', 1]
  ];
  const everyone = async (count) => { ready++; const end = Date.now() + 90000; while (ready < count * names.length && Date.now() < end) await sleep(100); };
  try {
    await Promise.all(names.map((username) => visit(username, { username, script: async (bot, chat) => {
      const ask = async (line, wait = 2500) => { const from = chat.length; bot.chat(line); await sleep(wait); return chat.slice(from).join(' | '); };
      const where = async () => ((await ask('/st-where', 1500)).match(/st here (\S+)/) || [])[1];
      said[username] = [];
      await sleep(1500);
      const first = await ask('/st-any');
      said[username].push([await where(), first]);
      for (let i = 0; i < steps.length; i++) {
        await ask('/st-game', 3000);
        const before = await where();
        await everyone(i * 3 + 1);
        const from = chat.length;
        if (username === names[0]) await steps[i][1]();
        await sleep(6000);
        const lines = chat.slice(from).filter((line) => /^st game stopped/.test(line));
        said[username].push([before, await where(), lines]);
        await everyone(i * 3 + 2);
        // the game server again, for the next step
        if (username === names[0] && i === 1) { backend = await limbo(path.join(RUN, 'limbo-game'), game, 'game'); procs.push(backend); await backend.waitFor(/Server started on/, 30000); await sleep(500); }
        await everyone(i * 3 + 3);
      }
    } })));
  } finally {
    door.close();
    open.forEach((pair) => pair.drop());
  }
  check(names.every((name) => said[name] && said[name].length === 4), 'both players were there for all of it', JSON.stringify(said));
  check(names.every((name) => said[name][0][0] === 'hub-b'), 'a command with several servers passes over the one that is down', JSON.stringify(names.map((name) => said[name][0])));
  steps.forEach(([what, , target, messages], i) => {
    const words = { drop: 'a player who is dropped while the server goes on is left to Velocity, without a message', kill: 'the server is killed: its players are on the lobby that answers, each told once', stop: 'the server is stopped from its console: the same' };
    const seen = names.map((name) => said[name][i + 1]);
    check(seen.every((one, n) => one && one[0] === 'game' && one[1] === target && one[2].length === messages && one[2].every((line) => line === `st game stopped, ${names[n]} is on ${target}`)), words[what], JSON.stringify(seen));
  });
  const problems = linesAbout(proxy.text, /velocityconduit.*(ERROR|Exception)|\[velocityconduit\].*WARN/i);
  check(!problems, 'and the plugin has nothing to complain about', problems);
}

// ---- scenario: actions for others, with conditions, and inside one another (M43d) ----------------------------------------
const FLOW_COMMANDS = `commands:
  ca-to:
    command: "/ca-to [who:player]"
    actions:
      - {type: message, to: everyone, message: "ca all %player_name%"}
      - {type: message, to: "server:arena", message: "ca arena"}
      - {type: actionbar, to: "%who%", message: "ca you"}
      - {type: message, if: [{server: arena}], message: "ca hidden"}
      - {type: message, if: [{server: lobby}], message: "ca shown"}
  ca-choose:
    command: /ca-choose
    actions:
      - type: choose
        branches:
          - if: [{server: arena}]
            actions:
              - {type: message, message: "ca in arena"}
          - if: [{server: lobby}]
            actions:
              - {type: message, message: "ca in lobby"}
        else:
          - {type: message, message: "ca nowhere"}
      - {type: message, message: "ca after"}
  ca-count:
    command: "/ca-count [n:number(1-9)]"
    actions:
      - type: repeat
        times: "%n%"
        every: 200ms
        actions:
          - {type: stop, what: turn, if: [{var: ca_skip}]}
          - {type: message, message: "ca %turn% of %turns_left%"}
      - {type: message, message: "ca done"}
  ca-ever:
    command: /ca-ever
    while-running: restart
    actions:
      - type: repeat
        actions:
          - {type: set_global, name: ca_ticks, op: add, value: 1}
  ca-ticks:
    command: /ca-ticks
    actions:
      - {type: message, message: "ca ticks %global:ca_ticks%"}
  ca-each:
    command: /ca-each
    actions:
      - type: for_each
        players: everyone
        matching: [{not: [{server: arena}]}]
        actions:
          - {type: message, message: "ca %player_name% by %started_by% on %server_name%"}
  ca-go:
    command: /ca-go
    actions:
      - {type: connect, server: arena}
      - type: wait_for
        until: [{server: arena}]
        within: 10s
        otherwise:
          - {type: message, message: "ca late"}
      - {type: message, message: "ca there"}
  ca-late:
    command: /ca-late
    actions:
      - type: wait_for
        until: [{server: nowhere}]
        within: 1s
        otherwise:
          - {type: message, message: "ca late"}
      - {type: message, message: "ca never"}
  ca-draw:
    command: /ca-draw
    actions:
      - type: repeat
        times: 200
        actions:
          - type: random
            branches:
              - weight: 3
                actions:
                  - {type: set_global, name: ca_often, op: add, value: 1}
              - actions:
                  - {type: set_global, name: ca_seldom, op: add, value: 1}
      - {type: message, message: "ca drew %global:ca_often% %global:ca_seldom%"}
  ca-log:
    command: /ca-log
    actions:
      - {type: log, file: ca, message: "ca wrote %player_name%"}
      - {type: server_command, server: lobby, wait: true, command: "say hi"}
      - {type: message, message: "ca came after"}
    on_failure:
      - {type: message, message: "ca reason %failure_reason%"}
  ca-links:
    command: /ca-links
    actions:
      - {type: server_links, links: ["website | https://example.com"]}
      - {type: suggestions, words: [":ca:"], op: add}
      - {type: clear_chat, lines: 3}
      - {type: stop_sound}
      - {type: set_cookie, key: "ca:from", value: "%server_name%"}
`;

async function actionsScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, arena: BACKEND_PORT + 7 });
  fs.writeFileSync(path.join(DATA, 'commands', 'flow.yml'), FLOW_COMMANDS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(path.join(RUN, 'limbo-arena'), BACKEND_PORT + 7, 'arena'));
  const proxy = startProxy('proxy-actions.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  const loading = linesAbout(proxy.text, /flow\.yml/);
  check(!loading, 'nothing is wrong with the file', loading);

  const [one, other] = await Promise.all([player(`${BOT}a`), player(`${BOT}b`)]);
  await sleep(2500);
  const heard = (who) => who.screen.chat.map((said) => said[1]).filter((text) => /^ca /.test(text));
  const typed = async (who, line, ms = 900) => {
    one.screen.forget();
    other.screen.forget();
    who.bot.chat(line);
    await sleep(ms);
    return heard(who).join(' | ');
  };
  const says = async (what, who, line, expected, ms) => { const got = await typed(who, line, ms); check(got === expected, what, `${line}: ${got}`); };

  await says('choose: the branch that holds, and what comes after it', one, '/ca-choose', 'ca in lobby | ca after');
  await says('connect, then wait until they are there', other, '/ca-go', 'ca there', 4000);
  await says('the other branch on the other server', other, '/ca-choose', 'ca in arena | ca after');
  const got = await typed(one, `/ca-to ${other.name}`);
  check(got === `ca all ${one.name} | ca shown`, 'to everyone, and only what its conditions allow', got);
  check(heard(other).join(' | ') === `ca all ${one.name} | ca arena` && other.screen.said('actionbar').includes('ca you') && !one.screen.said('actionbar').includes('ca you'), 'to a server and to one player by name', JSON.stringify([heard(other), other.screen.said('actionbar')]));
  await says('repeat: so many turns, each with its number', one, '/ca-count 3', 'ca 1 of 2 | ca 2 of 1 | ca 3 of 0 | ca done', 1500);
  await says('for_each: only those who match, with their own values', one, '/ca-each', `ca ${one.name} by ${one.name} on lobby`);
  check(!heard(other).length, 'and nobody else');
  await says('wait_for: too late', one, '/ca-late', 'ca late', 2000);
  const drew = (await typed(one, '/ca-draw', 2500)).match(/^ca drew (\d+) (\d+)$/) || [];
  check(Number(drew[1]) + Number(drew[2]) === 200 && drew[1] > 110 && drew[2] > 15, 'random: 200 draws, the heavy branch more often', JSON.stringify(drew));

  await typed(one, '/ca-ever', 3000);
  const count = async () => Number(((await typed(other, '/ca-ticks')).match(/ticks (\d+)/) || [])[1]);
  const first = await count();
  await sleep(2000);
  const second = await count();
  check(first >= 20 && second > first + 15 && second < first + 90, 'repeat for good: about twenty turns a second, no more', `${first}, ${second}`);
  one.screen.forget();
  const answered = await typed(other, '/ca-choose');
  check(answered === 'ca in arena | ca after', 'and nobody else notices', answered);
  one.bot.quit();
  await sleep(1500);
  const third = await count();
  await sleep(1500);
  const last = await count();
  check(third === last, 'it ends when its player leaves', `${third}, ${last}`);

  const wrote = await typed(other, '/ca-log', 7000), log = path.join(DATA, 'logs', 'ca.log');
  check(/ca reason .*lobby/.test(wrote) && /ca came after/.test(wrote), 'a server without VelocityConduit: said, and the list goes on', wrote);
  check(fs.existsSync(log) && new RegExp(`^\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d ca wrote ${other.name}$`, 'm').test(fs.readFileSync(log, 'utf8')), 'log: a line with its time in a file of its own', fs.existsSync(log) ? fs.readFileSync(log, 'utf8') : 'no file');
  const packets = [];
  for (const name of ['server_links', 'chat_suggestions', 'stop_sound', 'store_cookie']) other.bot._client.on(name, () => packets.push(name));
  await typed(other, '/ca-links', 1500);
  check(['server_links', 'chat_suggestions', 'stop_sound', 'store_cookie'].every((name) => packets.includes(name)), 'links, words for the chat, a sound that stops and a cookie arrive in the game', JSON.stringify(packets));
  const pair = await consoleCommand(proxy, 'velocityconduit pair', 7000);
  check(/lobby/.test(pair) && /arena/.test(pair), 'pair: how it stands with each server', pair);
  const bad = linesAbout(proxy.text, /Exception|\bERROR\b/);
  check(!bad, 'no error in the console', bad);

  await proxy.stop();
  const again = startProxy('proxy-actions-again.log');
  procs.push(again);
  check(!!(await again.waitFor(DONE, 180000)), 'the proxy starts again');
  const back = await player(`${BOT}c`);
  await sleep(2000);
  back.screen.forget();
  back.bot.chat('/ca-ticks');
  await sleep(1000);
  check(heard(back).join() === `ca ticks ${last}`, 'a variable of the network is still there', JSON.stringify([heard(back), last]));
}

// ---- scenario: events (M43e) --------------------------------------------------------------------------------------------

const EVENT_TRIGGERS = `triggers:
  ev-door:
    on: login
    conditions:
      - username: ".*x"
    actions:
      - type: kick
        message: "<red>ev closed for %player_name%"
  ev-first:
    on: first_server
    conditions:
      - username: ".*f"
    actions:
      - type: connect
        server: [down, arena]
      - type: message
        message: "ev began on %server_name%"
  ev-list-other:
    on: server_list
    proxy_conditions:
      - hostname: localhost
    actions:
      - type: motd
        text: "ev by the other name"
        players: hidden
  ev-list:
    on: server_list
    actions:
      - type: choose
        branches:
          - if:
              - compare: "%proxy_total_players% > 0"
            actions:
              - type: motd
                text: ["ev <red>%proxy_total_players% here", "ev second"]
                players: "+7"
                max: "+1"
                hover: "ev over"
        else:
          - type: motd
            text: "ev nobody"
  ev-chat:
    on: chat
    words: [ip, "how do i join"]
    actions:
      - type: message
        message: "ev chat %chat_message%"
  ev-done:
    on: command_done
    commands: [ev-ask, server]
    actions:
      - type: message
        message: "ev done %command% %command_result%"
  ev-cookie:
    on: cookie
    cookie: "ev:note"
    actions:
      - type: message
        message: "ev cookie [%cookie_value%]"
  ev-down:
    on: server_down
    actions:
      - type: broadcast
        message: "ev %server% down"
  ev-up:
    on: server_started
    actions:
      - type: broadcast
        message: "ev %server% up"
  ev-crowd:
    on: conditions_met
    scope: proxy
    proxy_conditions:
      - online_players: {min: 2}
    actions:
      - type: broadcast
        message: "ev two at once"
`;
const EVENT_CHECKS = {
  'compare: "%player_name% != Nobody"': true, 'compare: "%proxy_total_players% > 50"': false, 'online_for: "> 1s"': true, 'online_for: "> 1h"': false,
  'playtime: "> 1s"': true, 'ping: "< 5000"': true, 'hostname: "127.0.0.1"': true, 'hostname: "*.example.com"': false, 'online_mode: false': true,
  'date: "01-01 - 12-31"': true, 'date: "2020-01-01"': false, 'global: ev_unset': false, 'online: Nobody': false, 'online_with: ev.nobody': false
};
const EVENT_COMMANDS = `commands:
  ev-ask:
    command: /ev-ask
    actions:
${Object.keys(EVENT_CHECKS).map((one, at) => `      - type: message
        if:
          - ${one}
        message: "ev ${at}"`).join('\n')}
`;

async function eventsScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  const arena = path.join(RUN, 'limbo-arena');
  patchVelocityToml({ lobby: BACKEND_PORT, arena: BACKEND_PORT + 7, down: BACKEND_PORT + 8 });
  fs.writeFileSync(path.join(DATA, 'commands', 'events.yml'), EVENT_COMMANDS);
  fs.writeFileSync(path.join(DATA, 'triggers', 'events.yml'), EVENT_TRIGGERS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  let backend = await limbo(arena, BACKEND_PORT + 7, 'arena');
  procs.push(backend);
  const proxy = startProxy('proxy-events.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  const loading = linesAbout(proxy.text, /events\.yml/);
  check(!loading, 'nothing is wrong with the files', loading);

  const { ping } = require('minecraft-protocol');
  const asks = (host = '127.0.0.1') => new Promise((done) => ping({ host, port: PROXY_PORT, version: BOT_VERSION }, (error, answer) => done(error ? { error: String(error) } : answer)));
  const plain = (text) => typeof text === 'string' ? text : (text.text || '') + (text.extra || []).map(plain).join('');
  const line = (answer) => plain(answer.description || '');
  check(line(await asks()) === 'ev nobody', 'the server list: the line for nobody', JSON.stringify(await asks()));

  // ---- coming in
  let refused = null;
  try { (await player(`${BOT}x`)).bot.quit(); } catch (e) { refused = String(e.message); }
  if (!refused) { const bot = mineflayer.createBot({ host: '127.0.0.1', port: PROXY_PORT, username: `${BOT}x`, auth: 'offline', version: BOT_VERSION }); refused = await new Promise((done) => { bot.on('kicked', (r) => done(typeof r === 'string' ? r : JSON.stringify(r))); setTimeout(() => done('not refused'), 8000); }); }
  refused = refused.replace(/[{}"\[\],:]|text|extra|color|red/g, '');
  check(refused.includes('ev closed for') && refused.includes(`${BOT}x`), 'login: turned away, and told why', refused);
  const asked = [];
  const one = await player(`${BOT}f`, BOT_VERSION, (bot) => bot._client.on('cookie_request', (packet) => { asked.push(packet.cookie); bot._client.write('cookie_response', { key: packet.cookie, value: Buffer.from('kept for you') }); }));
  const heard = (who) => who.screen.chat.map((said) => said[1]).filter((text) => /^ev /.test(text));
  await waitUntil(() => heard(one).some((text) => /^ev cookie/.test(text)), 6000);
  check(heard(one).includes('ev began on arena'), 'first_server: past the one that is down, to the one that answers', JSON.stringify(heard(one)));
  check(heard(one).includes('ev cookie [kept for you]'), 'cookie: what the game kept', JSON.stringify([asked, heard(one)]));
  check(!heard(one).includes('ev two at once'), 'one player is no crowd');
  const other = await player(`${BOT}b`);
  await sleep(3000);
  check(heard(other).filter((text) => text === 'ev two at once').length === 1 && !heard(other).some((text) => /^ev began/.test(text)), 'conditions_met for the whole proxy: once, as the second comes', JSON.stringify(heard(other)));

  // ---- the server list with players, and by many who ask
  const full = await asks();
  check(line(full) === 'ev 2 here\nev second' && full.players.online === 9 && full.players.max === 10 && JSON.stringify(full.players.sample || []).includes('ev over'), 'the line with players: text, numbers, what is over them', JSON.stringify(full));
  const named = await asks('localhost');
  check(line(named) === 'ev by the other name' && !named.players, 'another line for another address', JSON.stringify(named));
  const at = Date.now(), many = await Promise.all(Array.from({ length: 200 }, () => asks()));
  const missed = many.filter((answer) => line(answer) !== 'ev 2 here\nev second');
  check(missed.length <= 10, `200 at once all read it (${Date.now() - at} ms)`, `${missed.length} did not: ${JSON.stringify(missed[0])}`);

  // ---- chat and commands
  const typed = async (who, text, ms = 1200) => { one.screen.forget(); other.screen.forget(); who.bot.chat(text); await sleep(ms); return heard(who).join(' | '); };
  let got = await typed(other, 'what is the IP?');
  check(got === 'ev chat what is the IP?', 'chat: a word whatever its case', got);
  got = await typed(other, 'a ship');
  check(got === '', 'chat: not inside another word', got);
  got = await typed(other, 'so, How do I join this?');
  check(got === 'ev chat so, How do I join this?', 'chat: a phrase', got);
  got = await typed(other, '/ev-ask', 2000);
  const wanted = Object.keys(EVENT_CHECKS).map((name, place) => EVENT_CHECKS[name] ? `ev ${place}` : '').filter(Boolean);
  check(got.split(' | ').filter((text) => /^ev \d+$/.test(text)).join() === wanted.join(), 'the conditions tell what is so', `${got}, wanted ${wanted.join()}`);
  check(got.split(' | ').includes('ev done ev-ask done'), 'command_done: a command of ours', got);
  got = await typed(other, '/server');
  check(got === 'ev done server done', "command_done: one of Velocity's", got);

  // ---- a server goes down and comes back
  one.screen.forget();
  other.screen.forget();
  await backend.kill();
  await waitUntil(() => heard(other).includes('ev arena down'), 40000);
  check(heard(other).join() === 'ev arena down', 'server_down: once, and nothing about the one that never answered', JSON.stringify(heard(other)));
  backend = await limbo(arena, BACKEND_PORT + 7, 'arena');
  procs.push(backend);
  await waitUntil(() => heard(other).includes('ev arena up'), 40000);
  check(heard(other).join() === 'ev arena down,ev arena up', 'server_started: when it answers again', JSON.stringify(heard(other)));
  const bad = linesAbout(proxy.text, /velocityconduit.*(ERROR|Exception)|\[velocityconduit\].*WARN/i); // Velocity itself reports the server that was killed
  check(!bad, 'and the plugin has nothing to complain about', bad);
}

// ---- scenario: commands (M43c) ------------------------------------------------------------------------------------------

const PARTS_COMMANDS = `commands:
  cw-warp:
    command: /cw-warp
    missing: "cw say %usage%"
    actions:
      - type: message
        message: "cw places"
    usages:
      - arguments: "[place:choice(lobby,arena)]"
        actions:
          - type: connect
            server: "%place%"
          - type: message
            message: "cw to %place%"
      - arguments: "[page:number(1-5)] [size:number=10]"
        actions:
          - type: message
            message: "cw page %page% of %size%"
      - arguments: "[place:choice(lobby,arena)] [who:player]"
        permission: cw.staff
        actions:
          - type: message
            message: "cw staff %who%"
  cw-kit:
    command: /cw-kit
    once: true
    confirm: 4s
    actions:
      - type: message
        message: "cw kit"
  cw-wait:
    command: /cw-wait
    warmup: 3s
    actions:
      - type: message
        message: "cw waited"
  cw-deep:
    command: /cw-deep
    subcommands:
      one:
        aliases: [uno]
        subcommands:
          two:
            command: /two [what:word]
            actions:
              - type: message
                message: "cw deep %what%"
  cw-online:
    type: list
    command: /cw-online
    header: "cw online %list_count% page %list_page% of %list_pages%"
    line: "cw - %player_name%"
    per_page: 1
  cw-find:
    type: find
    command: /cw-find [who:known_player]
    message: "cw found %found_player% on %found_server%"
    offline: "cw gone"
  cw-msg:
    type: message_other_player
    command: /cw-msg [otherPlayer:player] [text:greedy_string]
    message: "cw from %player_name%: %text%"
    sent: "cw sent"
  cw-r:
    type: reply
    command: /cw-r [text:greedy_string]
    message: "cw answer %player_name%: %text%"
    nobody: "cw nobody"
  cw-alerts:
    type: toggle
    command: /cw-alerts
    variable: cw_alerts
    message_on: "cw alerts on"
    message_off: "cw alerts off"
  cw-ask:
    command: /cw-ask
    conditions:
      - var: "cw_alerts = on"
    refused: "cw refused"
    actions:
      - type: message
        message: "cw asked"
  cw-fail:
    command: /cw-fail
    actions:
      - type: connect
        server: down
    on_failure:
      - type: message
        message: "cw failed: %failure_reason%"
  cw-hide:
    type: block
    command: /server
    permission: cw.staff
    message: "cw no"
`;

async function commandsScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, arena: BACKEND_PORT + 7, down: BACKEND_PORT + 9 });
  const file = path.join(DATA, 'commands', 'parts.yml');
  fs.writeFileSync(file, PARTS_COMMANDS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(path.join(RUN, 'limbo-arena'), BACKEND_PORT + 7, 'arena'));
  const proxy = startProxy('proxy-commands.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  const loading = linesAbout(proxy.text, /parts\.yml/);
  check(!loading, 'nothing is wrong with the file', loading);

  // what the game knows of the commands: the names it offers, and what it can tell is wrong before anything is sent
  const trees = new Map();
  const come = async (username, version) => {
    const one = await player(username, version);
    one.bot._client.on('declare_commands', (packet) => trees.set(one, packet));
    return one;
  };
  const below = (one, ...names) => {
    const packet = trees.get(one);
    if (!packet) return ['no tree'];
    let node = packet.nodes[packet.rootIndex];
    const named = (index) => { const it = packet.nodes[index]; return (it.extraNodeData && it.extraNodeData.name) || ''; };
    for (const name of names) {
      const next = node.children.find((index) => named(index) === name);
      if (next === undefined) return [`no ${name}`];
      node = packet.nodes[next];
    }
    return node.children.map(named);
  };
  const [one, other] = await Promise.all([come(`${BOT}a`), come(`${BOT}b`)]);
  await sleep(3000);
  const typed = async (who, line, ms = 700) => {
    who.screen.forget();
    who.bot.chat(line);
    await sleep(ms);
    return who.screen.chat.map((said) => said[1]).filter((text) => !/^\s*$/.test(text)).join(' | ');
  };
  const offers = async (who, line) => ((await who.bot.tabComplete(line, true, false, 4000).catch(() => [])) || []).map((it) => it.match || it).sort();

  const says = [], say = async (what, who, line, expected, ms) => {
    const got = await typed(who, line, ms);
    if (!(expected instanceof RegExp ? expected.test(got) : got === expected)) says.push([what, line, got]);
  };
  const told = (name) => { check(!says.length, name, says.length ? JSON.stringify(says) : ''); says.length = 0; };

  await say('alone', one, '/cw-warp', 'cw places');
  await say('a range and a default', one, '/cw-warp 3', 'cw page 3 of 10');
  await say('both', one, '/cw-warp 3 7', 'cw page 3 of 7');
  await say('not one of its own', one, `/cw-warp lobby ${other.name}`, /ermission/);
  await say('no such place', one, '/cw-warp nowhere', /position 8/); // the game's own words
  await say('outside the range', one, '/cw-warp 9', /9/);
  await say('a choice', one, '/cw-warp arena', /cw to arena/, 3000);
  told('one command, typed in several ways');

  check(!below(one).includes('server') && !below(other).includes('server') && below(one).includes('cw-warp') && below(one).includes('cw-deep'), 'the game is told the commands, but not the blocked one', JSON.stringify(below(one)));
  check(below(one, 'cw-deep').sort().join() === 'one,uno' && below(one, 'cw-deep', 'one').join() === 'two' && below(one, 'cw-deep', 'one', 'two').join() === 'what', 'and what is below them', JSON.stringify([below(one, 'cw-deep'), below(one, 'cw-deep', 'one')]));
  const places = await offers(one, '/cw-warp ');
  check(places.includes('arena') && places.includes('lobby') && !places.includes(other.name), 'what fits is offered', JSON.stringify(places));

  await say('what is below', one, '/cw-deep one two x', 'cw deep x');
  await say('by an alias', one, '/cw-deep uno two y', 'cw deep y');
  told('a subcommand of a subcommand, by its names and aliases');

  await say('blocked', one, '/server lobby', 'cw no');
  told('a blocked command says what it was told to');

  await say('asks', one, '/cw-kit', /cw-kit/);
  one.screen.forget();
  one.bot.chat('/cw-kit');
  await sleep(700);
  const kit = one.screen.chat.map((said) => said[1]).join(' | ');
  check(/cw kit/.test(kit), 'it asks first, and the same line again means yes', kit);
  await say('used up', one, '/cw-kit', /^(?!.*\| ?cw kit$).*cw-kit/);
  await say('another player', other, '/cw-kit', /cw-kit/);
  await sleep(4500);
  await say('asked too long ago', other, '/cw-kit', /^(?!cw kit$).*cw-kit/);
  told('once for each player, and a yes that comes too late asks again');
  const reset = await consoleCommand(proxy, `velocityconduit state reset ${one.name} /cw-kit`, 800);
  await typed(one, '/cw-kit');
  check(/Reset the command \/cw-kit/.test(reset) && /cw kit/.test(await typed(one, '/cw-kit')), 'the console gives it back', reset);

  const early = await typed(one, '/cw-wait', 1500);
  await sleep(2300);
  check(!/cw waited/.test(early) && one.screen.chat.some((said) => said[1] === 'cw waited'), 'a wait before it runs', JSON.stringify(one.screen.chat));
  await typed(one, '/cw-wait', 500);
  one.bot.chat('/cw-warp lobby');
  await sleep(4500);
  check(!one.screen.chat.some((said) => said[1] === 'cw waited'), 'that ends when they go to another server', JSON.stringify(one.screen.chat));

  await say('nobody yet', other, '/cw-r hello', 'cw nobody');
  const sent = await typed(one, `/cw-msg ${other.name} hi there`);
  check(sent === 'cw sent' && other.screen.chat.some((said) => said[1] === `cw from ${one.name}: hi there`), 'a private message', JSON.stringify([sent, other.screen.chat]));
  one.screen.forget();
  await typed(other, '/cw-r good day');
  check(one.screen.chat.some((said) => said[1] === `cw answer ${other.name}: good day`), 'and its answer', JSON.stringify(one.screen.chat));
  await say('the list', one, '/cw-online', new RegExp(`cw online 2 page 1 of 2.*cw - ${one.name}`));
  await say('its second page', one, '/cw-online 2', new RegExp(`page 2 of 2.*cw - ${other.name}`));
  await say('where they are', one, `/cw-find ${other.name}`, `cw found ${other.name} on lobby`);
  told('who is online, and where');

  await say('before', one, '/cw-ask', 'cw refused');
  await say('on', one, '/cw-alerts', 'cw alerts on');
  await say('then', one, '/cw-ask', 'cw asked');
  await say('off', one, '/cw-alerts', 'cw alerts off');
  await say('again', one, '/cw-ask', 'cw refused');
  told('something is switched on and off, and another command asks for it');
  await say('it fails', one, '/cw-fail', /cw failed: \S+/, 3000);
  told('what cannot be done has its own actions');

  other.bot.quit();
  await sleep(1500);
  await say('gone', one, `/cw-find ${other.name}`, 'cw gone');
  told('a player who has left is known, and not online');

  // the file is changed while they play
  fs.writeFileSync(file, PARTS_COMMANDS.replace('type: block\n', 'enabled: false\n    type: block\n').replace('"cw places"', '"cw changed"'));
  await consoleCommand(proxy, 'velocityconduit reload', 1500);
  await say('changed', one, '/cw-warp', 'cw changed');
  await typed(one, '/server arena', 3000);
  check(below(one).includes('server'), 'a reload changes it, and what is no longer blocked is back', JSON.stringify(below(one)));

  const old = await come(`${BOT}c`, '1.12.2'); // before the game knew of commands at all
  await sleep(2500);
  await say('an old game', old, '/cw-warp 2', 'cw page 2 of 10');
  await say('deep', old, '/cw-deep one two z', 'cw deep z');
  told('a player with a game from 1.12 has all of it as well');
  [one, old].forEach((each) => each.bot.quit());
  const problems = linesAbout(proxy.text, /ERROR\].*velocityconduit|Exception|\bat com\.bachcter/);
  check(!problems, 'and the plugin has nothing to complain about', problems);
}

// ---- scenario: everything at once (M43b) --------------------------------------------------------------------------------

const OVERLOAD = 100;
const overloadSays = (what) => `"<gray>crowd ${what} for %player_name%, one of %proxy_total_players%"`;
const OVERLOAD_TRIGGERS = `triggers:
  ov-hello:
    on: join
    actions:
      - type: message
        message: ${overloadSays('hello 0')}
  ov-loop:
    on: [join, chain]
    while-running: skip
    actions:
      - type: message
        message: ${overloadSays('loop 0')}
      - delay: 2s
    then: [ov-loop]
  ov-ring:
    on: [command, chain]
    commands: [ov-ring]
    actions:
      - type: actionbar
        message: "round"
    then: [ov-ring]
  ov-back:
    on: server_stopped
    conditions:
      - server: game
    actions:
      - type: connect
        server: lobby
      - type: message
        message: ${overloadSays('back 0')}
`;
const overloadCommand = (name, how) => `  ${name}:
    type: sequence
    command: /${name}
    while-running: ${how}
    actions:
      - type: message
        message: ${overloadSays(how + ' 0')}
      - delay: 3s
      - type: message
        message: ${overloadSays(how + ' 1')}
`;
const OVERLOAD_COMMANDS = `commands:
  ov-game:
    type: server
    command: /ov-game
    server: game
${overloadCommand('ov-skip', 'skip')}${overloadCommand('ov-queue', 'queue')}${overloadCommand('ov-restart', 'restart')}`;

async function overloadScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, game: SURVIVAL_PORT });
  patchConfig(path.join(DATA, 'config.yaml'), /^( +max-runs:) \d+/m, '$1 0', 'a chain has no limit on its runs');
  fs.rmSync(path.join(DATA, 'triggers', 'default.yaml'));
  fs.writeFileSync(path.join(DATA, 'triggers', 'overload.yml'), OVERLOAD_TRIGGERS);
  fs.writeFileSync(path.join(DATA, 'commands', 'overload.yml'), OVERLOAD_COMMANDS);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby', -1));
  const game = await limbo(SURVIVAL_LIMBO, SURVIVAL_PORT, 'game', -1);
  procs.push(game);
  const proxy = startProxy('proxy-overload.log', '512M');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');

  const here = (one) => one.joined && !one.gone;
  const times = (one, what) => (one.heard[what] || []).length;
  const wrong = (list, right) => { const bad = list.filter((one) => !right(one)); return bad.length ? `${bad.length}: ` + bad.slice(0, 3).map((one) => `${one.username} ${one.gone || JSON.stringify(Object.fromEntries(Object.entries(one.heard).map(([what, at]) => [what, at.length])))}`).join('; ') : ''; };
  const all = (list, right, name) => check(list.every(right), name, wrong(list, right));
  // nobody can type while the game loads the next server: what is typed then waits, and Velocity itself stops the second of two within 50 ms
  const type = (one, line) => {
    one.typing = (one.typing || Promise.resolve()).then(async () => {
      while (one.client.state !== 'play' && !one.gone) await sleep(20);
      if (!one.gone) one.client.write('chat_command', { command: line });
      await sleep(70);
    });
  };

  // everybody at once, as after a restart of the network
  const players = [];
  for (let i = 0; i < OVERLOAD; i++) {
    players.push(crowdPlayer(`${BOT.slice(0, 8)}_${i}`));
    if (players.length % 50 === 0) await sleep(50); // Windows refuses more than 200 that knock in the same moment
  }
  await waitUntil(() => players.every((one) => times(one, 'hello 0') || one.gone), 60000);
  await sleep(1500);
  all(players, (one) => here(one) && times(one, 'hello 0') === 1 && times(one, 'loop 0') >= 1 && !one.mistaken, `${OVERLOAD} players at once: each is greeted once, by their own name, and their loop begins`);
  players.forEach((one) => type(one, 'ov-game'));
  await sleep(4000);

  // one loop without a pause, everybody types without a pause, and their server dies in the middle of it
  type(players[0], 'ov-ring');
  const typed = 5;
  for (let i = 0; i < typed; i++) {
    for (const what of i <= 2 ? ['skip', 'queue', 'restart'] : ['queue', 'restart']) { // the first of 'skip' may be over when they type again
      players.forEach((one) => type(one, `ov-${what}`));
      await sleep(120);
    }
    if (i === 2) {
      // what is typed in the very moment a server dies is thrown away by Velocity itself, so nobody types until they are back
      await Promise.all(players.map((one) => one.typing));
      game.kill();
      await waitUntil(() => players.every((one) => times(one, 'back 0') || one.gone), 20000);
    }
  }
  const began = Date.now();
  await waitUntil(() => players.every((one) => times(one, 'queue 1') >= typed), 3000 * typed + 15000);
  await sleep(1500);
  all(players, here, 'the server they are on is killed meanwhile: nobody loses the connection');
  all(players, (one) => times(one, 'back 0') === 1, 'each is brought to the lobby and told once');
  all(players, (one) => times(one, 'skip 0') === 1 && times(one, 'skip 1') === 1, 'a command typed three times, skip: it runs once, to its end');
  all(players, (one) => times(one, 'restart 0') === typed && times(one, 'restart 1') === 1, `restart: it begins ${typed} times and ends once`);
  all(players, (one) => times(one, 'queue 0') === typed && times(one, 'queue 1') === typed && one.heard['queue 0'].slice(1).every((at, i) => at >= one.heard['queue 1'][i] - 50), `queue: it runs ${typed} times, one after the other`);
  console.log(`   the last one in the queue was over ${((Date.now() - began) / 1000).toFixed(1)} s after the last line was typed`);

  // the loops went on all the time: a turn every two seconds, one loop for each player
  const turns = (one) => one.heard['loop 0'].slice(1).map((at, i) => at - one.heard['loop 0'][i]);
  // one that falls between two servers is heard late, and the next one soon after it: together they have to be right
  const pace = (one) => turns(one).reduce((sum, ms) => sum + ms, 0) / turns(one).length;
  all(players, (one) => turns(one).length >= 8 && turns(one).every((ms) => ms < 5000) && pace(one) > 1900 && pace(one) < 2500, 'each loop makes a turn every two seconds, through all of this');
  const late = players.flatMap(turns).sort((a, b) => a - b);
  console.log(`   from one turn to the next: middle ${late[late.length >> 1]} ms, 99 % under ${late[Math.floor(late.length * 0.99)]} ms, longest ${late[late.length - 1]} ms`);

  const load = await consoleCommand(proxy, 'velocityconduit load');
  const waits = (text, name) => Number((new RegExp(`- ${name}: [^\\n]*?(\\d+) waiting`).exec(text) || [])[1] || 0);
  check(waits(load, 'ov-loop') === OVERLOAD, `/vc load: ${OVERLOAD} loops wait for their next turn`, linesAbout(load, /ov-/));
  check(/- ov-ring: [^\n]*without a pause/.test(load) && /- \/ov-queue: /.test(load), 'and it names the loop without a pause, and the commands');
  check((proxy.text.match(/ov-ring[^\n]*overload\.yml/g) || []).length === 1, 'the console said so once', linesAbout(proxy.text, /ov-ring[^\n]*overload\.yml/));

  // half of them leave: what waited for them goes with them
  const left = players.splice(0, OVERLOAD / 2);
  left.forEach((one) => one.leave());
  await sleep(3000);
  const after = await consoleCommand(proxy, 'velocityconduit load');
  check(waits(after, 'ov-loop') === OVERLOAD / 2 && !waits(after, 'ov-ring'), 'the loops of those who leave end with them', linesAbout(after, /ov-/));
  const heard = players.map((one) => times(one, 'loop 0'));
  await sleep(4500);
  check(players.every((one, i) => here(one) && times(one, 'loop 0') >= heard[i] + 2), 'the others go on');
  players.forEach((one) => one.leave());
  await sleep(1000);
  const errors = proxy.text.slice(proxy.text.search(DONE)).split('\n').filter((line) => /Exception|\bERROR\b|\bat com\.bachcter/.test(line) && !/unable to connect|Connection refused|Connection reset|exception encountered in .*game|game: exception encountered/i.test(line)); // Velocity's own words about the server that was killed
  check(!errors.length, 'nothing to complain about in the log', errors.slice(0, 3).join(' | '));
}

// ---- scenario: the pictures of the README and the Modrinth page (M39) ----------------------------------------------------

const PICTURE_COMMANDS = `commands:
  lobby:
    type: server
    command: /lobby
    aliases: [hub]
    server: lobby
  survival:
    type: server
    command: /survival
    server: survival
  discord:
    type: message_self
    command: /discord
    message: "<aqua>Join our Discord: <white>discord.gg/example"
  rules:
    type: message_self
    command: /rules
    message: "<gold>1. <white>Be kind.<newline><gold>2. <white>No cheating.<newline><gold>3. <white>Have fun."
  servers:
    command: /servers
    actions:
      - type: menu
        title: "<dark_aqua><b>Where to?"
        rows: 3
        items:
          - slot: border
            item: cyan_stained_glass_pane
            name: " "
          - slot: 12
            item: book
            name: "<gold><b>Rules"
            lines: "<gray>Read them once, please"
            actions:
              - type: message
                message: "<gold>Be kind, <white>and have fun."
          - slot: 14
            item: grass_block
            name: "<green><b>Lobby"
            lines:
              - "<gray>Playing now: <white>%proxy_server_online:lobby%"
              - ""
              - "<yellow>Click to go there"
            actions:
              - type: connect
                server: lobby
          - slot: 16
            item: diamond_pickaxe
            name: "<aqua><b>Survival"
            lines:
              - "<gray>Playing now: <white>%proxy_server_online:survival%"
              - ""
              - "<yellow>Click to go there"
            actions:
              - type: connect
                server: survival
`;
const PICTURE_WELCOME = `triggers:
  first-welcome:
    on: first_join
    actions:
      - type: animation
        show: title
        text: "<gold><b>OAKVALE</b></gold>"
        in: unfold
        in-time: 600ms
        while: shine
        stay: 3900ms
        wait: false
      - type: animation
        show: subtitle
        text: "<gray>Good to have you, <white>%player_name%</white>!"
        in: typewriter
        in-time: 900ms
        after: 600ms
        stay: 3s
        wait: false
      - type: sound
        sound: ui.toast.in
      - delay: 3s
      - type: message
        message: "<white>Type <aqua>/rules</aqua> to get started."
    then: [tell-staff]
  tell-staff:
    on: chain
    actions:
      - type: broadcast
        message: "<gray>%player_name% is new here. Say hello!"
        view_permission: oakvale.staff
  vip-greeting:
    on: join
    conditions:
      - permission: oakvale.vip
    cooldown: 1h
    actions:
      - type: broadcast
        message: "<gold>%player_name% <yellow>is back. Welcome, VIP!"
  daily-gift:
    on: join
    conditions:
      - any:
          - permission: oakvale.vip
          - playtime: "> 10h"
      - not:
          - first_join: true
    cooldown: 1d
    actions:
      - type: message
        message: "<yellow>Your gift for today is waiting at the spawn."
      - type: sound
        sound: entity.player.levelup
`;
const PICTURE_NETWORK = `triggers:
  restart-warning:
    on: schedule
    at: "03:55"
    days: [mon, thu]
    actions:
      - type: broadcast
        message: "<red>The network restarts in 5 minutes."
      - delay: 5m
      - type: broadcast
        message: "<red>Restarting now."
  now-on:
    on: server_switch
    cooldown: 10s
    actions:
      - type: actionbar
        message: "<aqua>Now on <white>%server_name%"
  rank-up:
    on: luckperms_group_added
    actions:
      - type: title
        title: "<gold>You are now %luckperms_changed_group%"
      - type: sound
        sound: entity.player.levelup
`;

async function picturesScenario(plugin, procs) {
  let chromium;
  try {
    chromium = require('playwright').chromium;
  } catch (e) {
    setupFirst('playwright is not installed: npm install --prefix <tmp>/node-tools playwright, and its Chromium');
  }
  const out = path.resolve(process.env.VC_PICTURES_DIR || path.join(RUN, 'pictures'));
  const luckPerms = await luckPermsJar();
  await prepareProxy([plugin.jar, luckPerms.jar]);
  fs.mkdirSync(out, { recursive: true });
  patchVelocityToml({ lobby: BACKEND_PORT, survival: SURVIVAL_PORT });
  const config = path.join(DATA, 'config.yaml');
  patchConfig(config, /^( {4}mode:) relay$/m, '$1 local', 'Weditor opens on this machine');
  patchConfig(config, /^( {4}port:) 38123$/m, `$1 ${PROXY_PORT + 5}`, 'on a port of this run');
  for (const kind of ['commands', 'triggers']) fs.rmSync(path.join(DATA, kind, 'default.yaml'));
  fs.writeFileSync(path.join(DATA, 'commands', 'network.yml'), PICTURE_COMMANDS);
  fs.writeFileSync(path.join(DATA, 'triggers', 'network.yml'), PICTURE_NETWORK);
  fs.writeFileSync(path.join(DATA, 'triggers', 'welcome.yml'), PICTURE_WELCOME);
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  procs.push(await limbo(SURVIVAL_LIMBO, SURVIVAL_PORT, 'survival'));
  const proxy = startProxy('proxy-pictures.log');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the network starts');

  // what Recent runs will show: a VIP greeted, one who is not, and the same VIP again too soon
  const brief = async () => { await sleep(1500); };
  await visit('Alex joins', { username: 'Alex', script: brief });
  await consoleCommand(proxy, 'lpv user Alex permission set oakvale.vip true', 3000);
  for (const username of ['Alex', 'Steve', 'Alex']) await visit(`${username} joins`, { username, script: brief });

  let browser = null; // one for each picture, as large as its display
  try {
    const shoot = async (name, size, steps) => {
      const from = proxy.mark();
      proxy.send('velocityconduit weditor');
      const link = await proxy.waitFor(/(https?:\/\/\S+#pair=[A-Za-z0-9_-]+)/, 15000, from);
      // As on a display at 150 %: the browser itself runs at that scale. A page that is only told to be at one keeps its layout in
      // whole pixels at 100 %, and thin lines come out soft.
      const phone = !!size.touch;
      browser = await chromium.launch(phone ? {} : { args: ['--force-device-scale-factor=1.5', `--window-size=${size.width},${size.height}`, '--hide-scrollbars'] });
      const context = await browser.newContext({
        colorScheme: 'dark', locale: 'en',
        ...(phone ? { viewport: { width: size.width, height: size.height }, deviceScaleFactor: 2, hasTouch: true, isMobile: true } : { viewport: null }),
      });
      const page = await context.newPage();
      const faults = [];
      page.on('pageerror', (e) => faults.push(String(e)));
      try {
        await page.goto(link[1]);
        await page.waitForSelector('#ov-players', { timeout: 15000 });
        if (await steps(page) !== 'pointed') await page.mouse.move(0, 0); // nothing looks hovered
        for (const theme of ['dark', 'light']) {
          await page.emulateMedia({ colorScheme: theme, reducedMotion: 'reduce' });
          await page.waitForTimeout(900);
          await page.screenshot({ path: path.join(out, `${name}${theme === 'light' ? '-light' : ''}.png`), scale: 'device' });
        }
      } catch (e) {
        faults.push(String(e && e.message || e).split('\n').slice(0, 3).join(' '));
        await page.screenshot({ path: path.join(out, `${name}-failed.png`) }).catch(() => {});
      }
      await browser.close();
      check(!faults.length, `picture: ${name}`, faults.join('; '));
    };
    const laptop = { width: 1280, height: 800 };
    const open = async (page, name) => {
      await page.click('.tab[data-kind="triggers"]');
      await page.locator('#list .row-name', { hasText: name }).first().click();
      await page.waitForSelector('#detail-tab-does');
    };
    await shoot('weditor-trigger', laptop, (page) => open(page, 'first-welcome'));
    await shoot('weditor-runs', { width: 1280, height: 560 }, async (page) => {
      await open(page, 'vip-greeting');
      await page.click('#detail-tab-runs');
      await page.waitForSelector('.history-row');
    });
    await shoot('weditor-animation', { width: 1280, height: 720 }, async (page) => {
      await open(page, 'first-welcome');
      // the same moments as a GIF, which the page makes itself out of what it draws: what a new player sees
      await page.click('#definition-show');
      await page.waitForSelector('#show-overlay .game-canvas');
      const [saved] = await Promise.all([page.waitForEvent('download', { timeout: 60000 }), page.click('#show-overlay button[aria-label="Save it as a GIF"]')]);
      await saved.saveAs(path.join(out, 'first-welcome.gif'));
      await page.click('#show-overlay .ps-close');
      await page.emulateMedia({ reducedMotion: 'reduce' }); // so that the screen stands at the moment when all is there
      await page.locator('#action-editor li.block .block-open').first().click();
      await page.waitForSelector('#anim-overlay .game-canvas');
    });
    await shoot('weditor-review', { width: 1280, height: 720 }, async (page) => {
      await open(page, 'vip-greeting');
      const cooldown = page.locator('#trigger-field-cooldown');
      await cooldown.fill('12h');
      await cooldown.press('Tab');
      await page.click('.draft-review-toggle');
      await page.waitForSelector('#review-host:not(.hidden) .validation');
    });
    await shoot('weditor-phone', { width: 390, height: 844, touch: true }, async (page) => {
      await page.click('.tab[data-kind="triggers"]');
      await page.click('#preset-add');
      await page.waitForSelector('#preset-first-join');
    });
    await shoot('weditor-menu', { width: 1280, height: 720 }, async (page) => {
      await page.click('.tab[data-kind="commands"]');
      await page.locator('#list .row-name', { hasText: 'servers' }).first().click();
      await page.waitForSelector('#detail-tab-does');
      await page.emulateMedia({ reducedMotion: 'reduce' });
      await page.locator('#action-editor li.block .block-open').first().click();
      await page.waitForSelector('.mm-maker .game-canvas');
      await page.locator('.mm-maker [data-slot="15"]').first().click(); // slot 16: its name and its lines stand beside the screen
      return 'pointed'; // and the text on it is seen as in the game
    });
    // Last, because it is one more join: with Alex there the circuit shows which way it would go for them
    let taken = null;
    const seen = new Promise((resolve) => { taken = resolve; }), there = visit('Alex stays', { username: 'Alex', script: () => seen });
    await sleep(2500);
    await shoot('weditor-conditions', laptop, async (page) => {
      await open(page, 'daily-gift');
      await page.evaluate(() => window.scrollBy(0, Math.round(document.querySelector('.trigger-condition-editor').getBoundingClientRect().top) - 150)); // the whole circuit, and the actions it leads to
      await page.locator('.condition-test-run').click();
      await page.waitForSelector('.trigger-condition-test-result:not(:empty)', { timeout: 10000 });
      await page.waitForTimeout(1200);
    });
    taken();
    await there;
  } finally {
    if (browser) await browser.close();
  }
}

// ---- scenario: what the plugin costs (M39c) ------------------------------------------------------------------------------

/** The measuring plugin, compiled against the Velocity it will run on. */
function costProbeJar(velocity) {
  const dir = path.join(RUN, 'probe');
  fs.mkdirSync(dir, { recursive: true });
  const tool = (args) => {
    const done = spawnSync('java', args, { encoding: 'utf8' });
    if (done.status !== 0) throw new Error(`the probe does not build: ${done.stdout}${done.stderr}`);
  };
  tool(['-m', 'jdk.compiler/com.sun.tools.javac.Main', '--release', '21', '-proc:none', '-nowarn', '-cp', velocity, '-d', dir,
    path.join(__dirname, 'fixtures', 'cost-probe', 'CostProbe.java')]);
  fs.writeFileSync(path.join(dir, 'velocity-plugin.json'), JSON.stringify({ id: 'costprobe', name: 'CostProbe', version: '1', main: 'costprobe.CostProbe', authors: [], dependencies: [] }));
  const jar = path.join(RUN, 'cost-probe.jar');
  tool(['-m', 'jdk.jartool/sun.tools.jar.Main', '--create', '--file', jar, '-C', dir, '.']);
  return jar;
}

/** What the measuring plugin answers, as numbers by name. */
async function askProbe(proxy, what) {
  const from = proxy.mark();
  proxy.send(`costprobe ${what}`);
  const line = await proxy.waitFor(new RegExp(`PROBE ${what} ([^\\r\\n]+)`), 20000, from);
  if (!line) throw new Error(`the probe did not answer '${what}'`);
  return Object.fromEntries(line[1].split(' ').map((pair) => pair.split('=')).map(([k, v]) => [k, Number(v)]));
}

/** The CPU time the proxy needs in so many seconds, in ms. */
async function cpuDuring(proxy, seconds) {
  const before = await askProbe(proxy, 'cpu');
  await sleep(seconds * 1000);
  return (await askProbe(proxy, 'cpu')).ms - before.ms;
}

const middle = (numbers) => [...numbers].sort((a, b) => a - b)[Math.floor(numbers.length / 2)];
const spread = (numbers) => `${middle(numbers)} (${Math.min(...numbers)} to ${Math.max(...numbers)})`;

async function costScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  const probe = costProbeJar(path.join(PROXY, 'velocity.jar'));
  fs.copyFileSync(probe, path.join(PROXY, 'plugins', path.basename(probe)));
  const own = path.join(PROXY, 'plugins', path.basename(plugin.jar));
  const aside = path.join(RUN, path.basename(plugin.jar));
  fs.copyFileSync(own, aside);

  // start-up, memory and idle CPU: with and without in turn, so that a busy moment does not favour one of them
  const IDLE_SECONDS = 10;
  const seen = { without: [], with: [] };
  const starts = Number(process.env.VC_COST_STARTS || 5);
  for (let round = 0; round < starts; round++) {
    for (const kind of round % 2 ? ['with', 'without'] : ['without', 'with']) {
      fs.rmSync(own, { force: true });
      if (kind === 'with') fs.copyFileSync(aside, own);
      const proxy = startProxy(`proxy-cost-${kind}.log`);
      procs.push(proxy);
      const start = await proxy.waitFor(/PROBE start ms=(\d+)/, 60000);
      if (!start || !(await proxy.waitFor(DONE, 60000))) throw new Error(`the proxy ${kind} the plugin did not start`);
      await sleep(3000);
      const memory = await askProbe(proxy, 'memory');
      seen[kind].push({ start: Number(start[1]), heap: memory.heapKb, code: memory.codeKb, idle: await cpuDuring(proxy, IDLE_SECONDS) });
      await proxy.stop();
    }
  }
  const column = (kind, what) => seen[kind].map((one) => one[what]);
  for (const [what, label] of [['start', 'start-up, ms'], ['heap', 'heap after a collection, KB'], ['code', 'classes and compiled code, KB'], ['idle', `CPU in ${IDLE_SECONDS} idle seconds, ms`]]) {
    console.log(`COST ${label}: without ${spread(column('without', what))}, with ${spread(column('with', what))}, difference of the middles ${middle(column('with', what)) - middle(column('without', what))}`);
  }
  check(seen.with.length === starts && seen.without.length === starts, `start-up measured ${starts} times with and without the plugin`);

  // a join, with more and more triggers that all run
  fs.copyFileSync(aside, own);
  for (const kind of ['commands', 'triggers']) fs.rmSync(path.join(DATA, kind, 'default.yaml'));
  const file = path.join(DATA, 'triggers', 'cost.yml');
  const triggers = (count) => 'triggers:' + (count ? '\n' : ' {}\n') + Array.from({ length: count }, (_, i) =>
    `  cost-${i}:\n    on: join\n    conditions:\n      - server: lobby\n    actions:\n      - type: message\n        message: "<gray>cost ${i} <white>%player_name%"\n`).join('');
  fs.writeFileSync(file, triggers(10));
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby'));
  const proxy = startProxy('proxy-cost-joins.log');
  procs.push(proxy);
  if (!(await proxy.waitFor(DONE, 120000))) throw new Error('the proxy did not start for the joins');
  let number = 0;
  const join = async (count) => {
    let told = 0;
    for (let left = count; left > 0; left -= 5) {
      const seenNow = await Promise.all(Array.from({ length: Math.min(5, left) }, () => quietVisit(`${BOT.slice(0, 8)}${number++}`)));
      told += seenNow.reduce((a, b) => a + b, 0);
    }
    return told;
  };
  await join(20);
  const cold = await askProbe(proxy, 'joins');
  console.log(`COST the first joins after a start, 10 triggers: first ${cold.firstUs} us, middle of ${cold.n} ${cold.medianUs} us`);
  const use = async (count) => {
    fs.writeFileSync(file, triggers(count));
    proxy.send('velocityconduit reload');
    await sleep(2500);
  };
  await use(100);
  await join(100); // from here on the JVM has compiled what a trigger uses
  await askProbe(proxy, 'joins');
  for (const count of [0, 10, 100]) {
    await use(count);
    const told = await join(100);
    const joins = await askProbe(proxy, 'joins');
    console.log(`COST a join with ${count} triggers that all run: middle ${joins.medianUs} us, 95 % under ${joins.p95Us} us, longest ${joins.maxUs} us (${joins.n} joins)`);
    check(joins.n === 100 && told === 100 * count, `${count} triggers: 100 joins measured, and every trigger ran for each`, `${joins.n} joins, ${told} messages`);
  }
}

/** A join that waits only until the messages have come. Resolves with how many of the cost triggers spoke. */
function quietVisit(username) {
  return new Promise((resolve) => {
    let told = 0;
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: PROXY_PORT, username, auth: 'offline', version: BOT_VERSION });
    bot.on('messagestr', (m) => { if (m.startsWith('cost ')) told++; });
    bot.on('error', () => {});
    bot.once('login', () => setTimeout(() => bot.quit(), 700));
    bot.on('end', () => resolve(told));
  });
}

// ---- scenario: a crowd (M40f) --------------------------------------------------------------------------------------------

const CROWD = Number(process.env.VC_CROWD_PLAYERS || 300);
const CROWD_KNOWN = 100000;

/**
 * 100 triggers: ten that speak at a join, ten that wait until their conditions are true (one of them speaks), ten timers,
 * and seventy that nothing here sets off.
 */
function crowdTriggers(every) {
  const lines = ['triggers:'];
  const add = (name, count, when) => {
    for (let i = 0; i < count; i++) {
      lines.push(`  crowd-${name}-${i}:`, ...when(i).map((line) => '    ' + line), '    actions:', '      - type: message', `        message: "<gray>crowd ${name} ${i} for %player_name%, one of %proxy_total_players%"`);
    }
  };
  add('join', 10, () => ['on: join', 'conditions:', '  - server: lobby']);
  add('true', 10, (i) => ['on: conditions_met', 'conditions:', `  - server: ${i ? 'arena' : 'lobby'}`]);
  add('timer', 10, () => ['on: interval', `every: ${every}`]);
  add('other', 70, () => ['on: server_switch', 'to: arena']);
  return lines.join('\n') + '\n';
}

/** state.json as 1.10.1 leaves it, with players who were here before. */
function crowdKnown() {
  const players = {};
  for (let i = 0; i < CROWD_KNOWN; i++) {
    const id = digest('md5', `known ${i}`);
    players[id.replace(/^(.{8})(.{4}).(.{3}).(.{3})(.{12})$/, '$1-$2-3$3-8$4-$5')] = { first: 1700000000000 + i, last: 1790000000000 + i, name: `Known${i}`, triggers: { 'crowd-join-0': { count: 1 + i % 9, last: 1790000000000 + i } } };
  }
  return JSON.stringify({ version: 2, players });
}

/**
 * A player without a game: joins, answers keep-alives and reads the chat. 300 mineflayer bots would not fit. `heard` has
 * for each of the triggers' lines when it came; `mistaken` counts the lines that were meant for somebody else.
 */
function crowdPlayer(username) {
  const { createClient } = require('minecraft-protocol');
  const { simplify } = require('prismarine-nbt');
  const words = (part) => (typeof part === 'string' ? part : Array.isArray(part) ? part.map(words).join('') : (part.text || part[''] || '') + words(part.extra || ''));
  const player = { username, joined: false, gone: '', heard: {}, mistaken: 0, titles: 0 };
  const client = createClient({ host: '127.0.0.1', port: PROXY_PORT, username, auth: 'offline', version: BOT_VERSION, hideErrors: true });
  client.on('login', () => { player.joined = true; });
  client.on('system_chat', (packet) => {
    const line = /^crowd (\w+ \d+) for (\w+), one of \d+$/.exec(words(simplify(packet.content)));
    if (!line) return;
    if (line[2] !== username) player.mistaken++;
    (player.heard[line[1]] = player.heard[line[1]] || []).push(Date.now());
  });
  client.on('set_title_text', () => { player.titles++; });
  const gone = (why) => { player.gone = player.gone || why; };
  for (const packet of ['disconnect', 'kick_disconnect']) client.on(packet, (p) => gone(JSON.stringify(p.reason)));
  client.on('error', (e) => gone(String(e && e.message || e)));
  client.on('end', (why) => gone(String(why || 'closed')));
  player.client = client;
  player.leave = () => client.end('leaving');
  return player;
}

/** Players in a program of their own, because one alone cannot read all that many hundreds are sent. Both answer with how each of them is. */
function crowdGroup(procs) {
  const child = fork(__filename, [GROUP], { stdio: ['ignore', 'inherit', 'inherit', 'ipc'] });
  const ask = (message) => new Promise((resolve) => { child.once('message', resolve); child.send(message); });
  procs.push({ stop: async () => child.kill() });
  return { join: (names) => ask({ names }), players: () => ask({ names: [] }) };
}

function crowdGroupRuns() {
  const players = [];
  process.on('disconnect', () => process.exit());
  process.on('message', async ({ names }) => {
    for (const name of names) {
      players.push(crowdPlayer(name));
      if (players.length % 50 === 0) await sleep(50); // Windows refuses more than 200 that knock in the same moment
    }
    if (names.length) await waitUntil(() => players.every((one) => one.joined || one.gone), 60000);
    process.send(players.map(({ joined, gone, titles }) => ({ joined, gone, titles })));
  });
}

async function crowdScenario(plugin, procs) {
  let chromium;
  try {
    chromium = require('playwright').chromium;
  } catch (e) {
    setupFirst('playwright is not installed: npm install --prefix <tmp>/node-tools playwright, and its Chromium');
  }
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT, arena: SURVIVAL_PORT });
  const config = path.join(DATA, 'config.yaml');
  patchConfig(config, /^( {4}mode:) relay$/m, '$1 local', 'Weditor opens on this machine');
  patchConfig(config, /^( {4}port:) 38123$/m, `$1 ${PROXY_PORT + 5}`, 'on a port of this run');
  const probe = costProbeJar(path.join(PROXY, 'velocity.jar'));
  fs.copyFileSync(probe, path.join(PROXY, 'plugins', path.basename(probe)));
  const own = path.join(PROXY, 'plugins', path.basename(plugin.jar));
  const aside = path.join(RUN, path.basename(plugin.jar));
  fs.copyFileSync(own, aside);
  fs.rmSync(path.join(DATA, 'triggers', 'default.yaml'));
  const file = path.join(DATA, 'triggers', 'crowd.yml');
  fs.writeFileSync(file, crowdTriggers('30m'));
  // the players of years: as 1.10.1 left them, so the first start moves them into the database
  for (const name of fs.readdirSync(path.join(DATA, '.internal'))) if (name.startsWith('state')) fs.rmSync(path.join(DATA, '.internal', name));
  fs.writeFileSync(path.join(DATA, '.internal', 'state.json'), crowdKnown());
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby', -1));

  const QUIET_SECONDS = 10;
  const rounds = Number(process.env.VC_CROWD_ROUNDS || 3);
  const names = Array.from({ length: CROWD }, (_, i) => `${BOT.slice(0, 8)}_${i}`);
  const seen = { without: [], with: [] };
  const wrong = (players, right) => players.filter((one) => !right(one)).slice(0, 3).map((one) => `${one.username}: ${one.gone || JSON.stringify(one.heard).slice(0, 300)}`).join('; ');
  for (let round = 0; round < rounds; round++) {
    for (const kind of round % 2 ? ['with', 'without'] : ['without', 'with']) {
      const label = `round ${round + 1}, ${kind} the plugin`;
      fs.rmSync(own, { force: true });
      if (kind === 'with') fs.copyFileSync(aside, own);
      const proxy = startProxy(`proxy-crowd-${round + 1}-${kind}.log`, '512M');
      procs.push(proxy);
      if (!(await proxy.waitFor(DONE, 120000))) throw new Error(`the proxy ${kind} the plugin did not start`);
      if (kind === 'with' && !round) check(new RegExp(`${CROWD_KNOWN} players moved from state\\.json into state\\.db`).test(proxy.text.replace(/(\d)[,.](\d)/g, '$1$2')), `the first start moves ${CROWD_KNOWN} players into the database, with 512 MB`);
      await sleep(2000);
      const empty = await askProbe(proxy, 'memory');

      const here = (one) => one.joined && !one.gone;
      const told = (one) => Object.keys(one.heard).sort().join() === [...Array.from({ length: 10 }, (_, i) => `join ${i}`), 'true 0'].join() && Object.values(one.heard).every((at) => at.length === 1) && !one.mistaken;
      const everybody = async (when) => {
        const before = await askProbe(proxy, 'cpu');
        const began = Date.now();
        const players = [];
        for (const name of names) {
          players.push(crowdPlayer(name));
          if (players.length % 50 === 0) await sleep(50); // Windows refuses more than 200 that knock in the same moment
        }
        await waitUntil(() => players.every((one) => one.joined || one.gone), 60000);
        const took = Date.now() - began;
        await sleep(4000);
        const cpu = (await askProbe(proxy, 'cpu')).ms - before.ms;
        check(players.every(here), `${label}, ${when}: all ${CROWD} are on, ${(took / 1000).toFixed(1)} s after the first one knocked`, wrong(players, here));
        if (kind === 'with') check(players.every(told), `${label}, ${when}: each of them got the ten lines of a join and the one of a condition, once and with their own name`, wrong(players, told));
        return { players, took, cpu, joins: await askProbe(proxy, 'joins') };
      };
      const leave = async (players) => {
        check(players.every(here), `${label}: and all of them stayed`, wrong(players, here));
        players.forEach((player) => player.leave());
        await sleep(3000);
        return (await askProbe(proxy, 'memory')).heapKb;
      };

      // everybody at once, as after a restart of the proxy; later the same again, when Java has compiled what it needs
      const first = await everybody('just after the start');
      const memory = await askProbe(proxy, 'memory');
      await sleep(3000);
      const quiet = await cpuDuring(proxy, QUIET_SECONDS);
      if (kind === 'with' && round === rounds - 1) await crowdExtras(proxy, first.players, file, chromium, QUIET_SECONDS);
      const left = await leave(first.players);
      const second = await everybody('once more');
      seen[kind].push({ empty: empty.heapKb, heap: memory.heapKb, code: memory.codeKb, quiet, left, again: await leave(second.players), took: first.took, cold: first.cpu, warm: second.cpu,
        join: first.joins.medianUs, slow: first.joins.p95Us, join2: second.joins.medianUs, slow2: second.joins.p95Us });
      const errors = proxy.text.slice(proxy.text.search(DONE)).split('\n').filter((line) => /Exception|\bERROR\b|\bat com\.bachcter|^\[\S+ WARN\]/.test(line));
      check(!errors.length, `${label}: nothing to complain about in the log`, errors.slice(0, 3).join(' | '));
      await proxy.stop();
    }
  }
  const column = (kind, what) => seen[kind].map((one) => one[what]);
  for (const [what, name] of [['empty', 'heap with nobody on, KB'], ['heap', `heap with ${CROWD} on, KB`], ['left', 'heap after they left, KB'], ['again', 'heap after they came and left again, KB'], ['code', 'classes and compiled code, KB'], ['took', `until all ${CROWD} are on, ms`],
    ['cold', `CPU for ${CROWD} joins just after the start, ms`], ['join', 'a join at that moment, middle, us'], ['slow', 'a join at that moment, 95 % under, us'],
    ['warm', `CPU when the ${CROWD} come back, ms`], ['join2', 'a join at that moment, middle, us'], ['slow2', 'a join at that moment, 95 % under, us'], ['quiet', `CPU in ${QUIET_SECONDS} seconds with ${CROWD} on, ms`]]) {
    console.log(`COST ${name}: without ${spread(column('without', what))}, with ${spread(column('with', what))}, difference of the middles ${middle(column('with', what)) - middle(column('without', what))}`);
  }
  check(seen.with.length === rounds && seen.without.length === rounds, `measured ${rounds} times with and without the plugin`);
  const kept = seen.with.map((one) => one.again - one.left);
  check(kept.every((kb) => kb < 1024), `players who left are forgotten: a second visit of all ${CROWD} leaves no more behind than the first`, `${kept.join(', ')} KB more`);
}

/** With everybody on: reminders for all of them, and Weditor open. */
async function crowdExtras(proxy, players, file, chromium, seconds) {
  const use = async (every) => {
    fs.writeFileSync(file, crowdTriggers(every));
    proxy.send('velocityconduit reload');
    await sleep(2000);
  };
  // ten timers, all due for everyone in the same second, every five seconds: the first ten seconds warm up
  await use('5s');
  await sleep(10000);
  const reminders = await cpuDuring(proxy, 20);
  await use('30m');
  // the same lines, sent by the smallest plugin there is
  const tell = setInterval(() => proxy.send('costprobe tell 10'), 5000);
  const bare = await cpuDuring(proxy, 20);
  clearInterval(tell);
  const memory = await askProbe(proxy, 'memory');
  const timers = Array.from({ length: 10 }, (_, i) => `timer ${i}`);
  const regular = (one) => timers.every((timer) => {
    const at = one.heard[timer] || [];
    return at.length >= 5 && at.length <= 7 && at.slice(1).every((time, i) => time - at[i] > 3000);
  }) && !one.mistaken;
  const lines = players.reduce((sum, one) => sum + timers.reduce((all, timer) => all + (one.heard[timer] || []).length, 0), 0);
  check(players.every(regular), `ten reminders every five seconds reach everybody, none twice (${lines} lines)`, players.filter((one) => !regular(one)).slice(0, 2).map((one) => JSON.stringify(one.heard).slice(0, 300)).join('; '));
  const took = (timer) => { const at = players.map((one) => (one.heard[timer] || [])[3] || 0); return Math.max(...at) - Math.min(...at); };
  const probed = players.reduce((sum, one) => sum + Object.entries(one.heard).reduce((all, [name, at]) => all + (name.startsWith('probe') ? at.length : 0), 0), 0);
  console.log(`COST ten reminders for ${CROWD} players, four times in 20 seconds: ${reminders} ms of CPU; the ten for everyone arrive within ${Math.max(...timers.map(took))} ms; ${probed} such lines from the smallest plugin: ${bare} ms; ${memory.heapKb} KB in use afterwards`);

  const from = proxy.mark();
  proxy.send('velocityconduit weditor');
  const link = await proxy.waitFor(/(https?:\/\/\S+#pair=[A-Za-z0-9_-]+)/, 15000, from);
  if (!link) throw new Error('the console gave no link to Weditor');
  const browser = await chromium.launch();
  try {
    const page = await (await browser.newContext({ viewport: { width: 1280, height: 720 }, locale: 'en' })).newPage();
    const faults = [];
    page.on('pageerror', (e) => faults.push(String(e)));
    page.setDefaultTimeout(15000);
    await page.goto(link[1]);
    await page.waitForSelector('#ov-players');
    check(await page.locator('#ov-players .ln-number').textContent() === String(CROWD), `the Overview counts all ${CROWD} players`);
    await page.evaluate(() => navShowDefinitions('triggers', 'crowd-true-0'));
    await page.waitForSelector('#trigger-field-conditions', { state: 'attached' });
    await page.evaluate(() => { for (let fold = document.getElementById('trigger-field-conditions').closest('details'); fold; fold = fold.parentNode.closest('details')) fold.open = true; });
    const who = 'select[id^="condition-test-player-"]';
    await page.waitForFunction(([selector, many]) => { const select = document.querySelector(selector); return select && select.options.length === many; }, [who, CROWD]);
    await page.click('[id^="condition-test-player-"][id$="-control"]');
    const drawn = await page.locator('.select-options .select-option').count();
    const chosen = players[CROWD - 1].username;
    await page.keyboard.type(chosen);
    await page.keyboard.press('Enter');
    await page.locator('.condition-test-run').first().click();
    await page.waitForFunction((name) => { const said = document.querySelector('.trigger-condition-test-result'); return said && said.textContent.includes(name); }, chosen);
    check(drawn === Math.min(50, CROWD) && !faults.length, `Weditor offers all ${CROWD} players, draws ${drawn}, and tests a condition for the last one, found by typing`, faults.join('; '));
    await page.screenshot({ path: path.join(RUN, 'weditor-crowd.png') });
    await sleep(3000);
    const open = await askProbe(proxy, 'memory');
    await sleep(2000);
    console.log(`COST Weditor open with ${CROWD} on: ${open.heapKb - memory.heapKb} KB more in use, ${open.codeKb - memory.codeKb} KB of classes; CPU in ${seconds} seconds ${await cpuDuring(proxy, seconds)} ms`);
  } finally {
    await browser.close();
  }
}

// ---- scenario: an animation for everyone (M41) ---------------------------------------------------------------------------

/** Each reload of the proxy plays it for all: 23 seconds of a title that is typed and then stands still, or that never does. */
const AUDIENCE_TRIGGERS = (look) => `triggers:
  audience:
    on: proxy_reload
    actions:
      - type: animation
        show: title
        text: "GOOD EVENING, EVERYONE"
        in: ${look === 'still' ? 'typewriter' : 'none'}
        while: ${look === 'still' ? 'none' : 'colors'}
        stay: 23s
        out: none
`;

async function audienceScenario(plugin, procs) {
  await prepareProxy([plugin.jar]);
  patchVelocityToml({ lobby: BACKEND_PORT });
  const probe = costProbeJar(path.join(PROXY, 'velocity.jar'));
  fs.copyFileSync(probe, path.join(PROXY, 'plugins', path.basename(probe)));
  const file = path.join(DATA, 'triggers', 'audience.yml');
  fs.writeFileSync(file, AUDIENCE_TRIGGERS('still'));
  procs.push(await limbo(LIMBO, BACKEND_PORT, 'lobby', -1));
  const proxy = startProxy('proxy-audience.log', '512M');
  procs.push(proxy);
  check(!!(await proxy.waitFor(DONE, 180000)), 'the proxy starts');
  const groups = [];
  for (let from = 0; from < CROWD; from += 250) {
    groups.push(crowdGroup(procs));
    await groups[groups.length - 1].join(Array.from({ length: Math.min(250, CROWD - from) }, (_, at) => `${BOT.slice(0, 8)}_${from + at}`));
  }
  const everybody = async () => (await Promise.all(groups.map((group) => group.players()))).flat();
  const allOn = async (name) => {
    const players = await everybody();
    check(players.filter((one) => one.joined && !one.gone).length === CROWD, name, (players.find((one) => one.gone) || {}).gone);
  };
  await allOn(`all ${CROWD} are on`);
  await sleep(5000);
  const SECONDS = 15;
  const quiet = await cpuDuring(proxy, SECONDS);
  for (const look of ['still', 'colours', 'colours']) { // twice: Java has compiled what it needs by then
    fs.writeFileSync(file, AUDIENCE_TRIGGERS(look));
    await consoleCommand(proxy, 'velocityconduit reload');
    proxy.send('velocity reload');
    await sleep(4000);
    const before = await everybody(), at = Date.now();
    const cpu = await cpuDuring(proxy, SECONDS);
    const after = await everybody(), took = (Date.now() - at) / 1000;
    const during = after.map((one, i) => (one.titles - before[i].titles) / took);
    const least = Math.min(...during), most = Math.max(...during), many = during.reduce((sum, one) => sum + one, 0);
    const all = CROWD <= 300;
    const right = look === 'still' ? least >= 0.1 && most <= 1 : most <= 21.5 && (all ? least >= 18 : most - least <= 1);
    check(right, `${look}: each of the ${CROWD} gets ${look === 'still' ? 'the text again only so that it stays' : all ? 'all 20 moments of a second' : 'as many moments as the others'}`,
      `${least.toFixed(1)} to ${most.toFixed(1)} a second`);
    const cores = (cpu - quiet) / SECONDS / 1000;
    console.log(`COST ${look}, for ${CROWD} players: ${(cores * 100).toFixed(1)} % of one core, ${(cores * 100 / os.cpus().length).toFixed(1)} % of all ${os.cpus().length}`
      + ` (${cpu} ms of CPU in ${SECONDS} seconds, ${quiet} ms with nothing playing), ${many.toFixed(0)} titles a second, ${(cores * 1e6 / many).toFixed(0)} µs for each`);
    await sleep(6000);
  }
  await allOn('and all of them stayed');
  const memory = await askProbe(proxy, 'memory');
  console.log(`COST ${memory.heapKb} KB of memory in use afterwards`);
  const errors = proxy.text.slice(proxy.text.search(DONE)).split('\n')
    .filter((line) => /Exception|\bERROR\b|\bat com\.bachcter|^\[\S+ WARN\]/.test(line) && !/in offline mode|forwarding is disabled/.test(line)); // Velocity's own, at every reload
  check(!errors.length, 'nothing to complain about in the log', errors.slice(0, 3).join(' | '));
}

// ---- the run ------------------------------------------------------------------------------------------------------------

(async () => {
  if (SCENARIO === GROUP) return crowdGroupRuns();
  const procs = [];
  try {
    const plugin = pluginJar();
    fs.mkdirSync(CACHE, { recursive: true });
    console.log(`-- scenario ${SCENARIO}: VelocityConduit ${plugin.version}, bot ${BOT} on ${BOT_VERSION}, working in ${RUN}`);
    if (SCENARIO === 'veloauth') {
      await veloAuthScenario(plugin, procs);
    } else if (SCENARIO === 'luckperms') {
      await luckPermsScenario(plugin, procs);
    } else if (SCENARIO === 'bedrock') {
      await bedrockScenario(plugin, procs);
    } else if (SCENARIO === 'miniplaceholders') {
      await miniPlaceholdersScenario(plugin, procs);
    } else if (SCENARIO === 'maintenance') {
      await maintenanceScenario(plugin, procs);
    } else if (SCENARIO === 'limboauth') {
      await limboAuthScenario(plugin, procs);
    } else if (SCENARIO === 'authmevelocity') {
      await authMeVelocityScenario(plugin, procs);
    } else if (SCENARIO === 'libertybans') {
      await libertyBansScenario(plugin, procs);
    } else if (SCENARIO === 'librelogin') {
      await libreLoginScenario(plugin, procs);
    } else if (SCENARIO === 'nuvotifier') {
      await nuVotifierScenario(plugin, procs);
    } else if (SCENARIO === 'ajqueue') {
      await ajQueueScenario(plugin, procs);
    } else if (SCENARIO === 'vanish') {
      await vanishScenario(plugin, procs);
    } else if (SCENARIO === 'tab') {
      await tabScenario(plugin, procs);
    } else if (SCENARIO === 'state') {
      await stateScenario(plugin, procs);
    } else if (SCENARIO === 'presets') {
      await presetsScenario(plugin, procs);
    } else if (SCENARIO === 'codes') {
      await codesScenario(plugin, procs);
    } else if (SCENARIO === 'defaults') {
      await defaultsScenario(plugin, procs);
    } else if (SCENARIO === 'overview') {
      await overviewScenario(plugin, procs);
    } else if (SCENARIO === 'show') {
      await showScenario(plugin, procs);
    } else if (SCENARIO === 'animation') {
      await animationScenario(plugin, procs);
    } else if (SCENARIO === 'stop') {
      await stopScenario(plugin, procs);
    } else if (SCENARIO === 'commands') {
      await commandsScenario(plugin, procs);
    } else if (SCENARIO === 'actions') {
      await actionsScenario(plugin, procs);
    } else if (SCENARIO === 'events') {
      await eventsScenario(plugin, procs);
    } else if (SCENARIO === 'overload') {
      await overloadScenario(plugin, procs);
    } else if (SCENARIO === 'pictures') {
      await picturesScenario(plugin, procs);
    } else if (SCENARIO === 'cost') {
      await costScenario(plugin, procs);
    } else if (SCENARIO === 'crowd') {
      await crowdScenario(plugin, procs);
    } else if (SCENARIO === 'audience') {
      await audienceScenario(plugin, procs);
    } else {
      await exampleScenario(plugin, procs);
    }
  } catch (e) {
    check(false, 'the run finished', String(e && e.stack || e));
  } finally {
    for (const proc of procs.reverse()) await proc.stop();
    soon.end(check);
    const failed = results.filter((r) => !r.ok);
    console.log(`\nreal-proxy acceptance (${SCENARIO}): ${results.length - failed.length} passed, ${failed.length} failed (logs in ${RUN})`);
    process.exit(failed.length ? 1 : 0);
  }
})();
