// reports.cjs <folder> [version …]: lets the game's own server (downloaded from Mojang, checksum verified) write down the numbers of its
// packets, items and components, and keeps those as <folder>/<version>/packets.json and registries.json. Without versions: the list of releases.
// One version after another; the server and all it unpacked are deleted then (KEEP=1: the jar stays). It stops when the disk has become slow.
// JAVA names the java to use (a server of 26.x needs 25). The server is not started, and nothing of it goes into the repository.
'use strict';
const fs = require('fs'), path = require('path'), crypto = require('crypto'), { spawnSync } = require('child_process');
const [, , dir, ...wanted] = process.argv, KEPT = ['item', 'data_component_type', 'menu'].map((name) => 'minecraft:' + name), SLOW = 3000;
const isPacked = (id) => { const [first, second] = id.split('.').map(Number); return first > 1 || second >= 18; }; // since 1.18 the server is a jar of jars
function diskTakes() { // a small file written and read, in milliseconds
  const from = Date.now(), file = path.join(dir, 'speed.txt'); fs.writeFileSync(file, 'x'); fs.readFileSync(file); fs.rmSync(file); return Date.now() - from;
}
(async () => {
  const list = (await (await fetch('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json')).json()).versions;
  if (!wanted.length) { console.log(list.filter((one) => one.type === 'release').map((one) => one.id).join(' ')); return; }
  const shared = path.resolve(dir, 'libraries');
  for (const id of wanted) {
    const out = path.resolve(dir, id), run = path.join(out, 'run'), jar = path.join(out, 'server.jar'), reports = path.join(out, 'gen', 'reports');
    if (fs.existsSync(path.join(out, 'registries.json'))) continue;
    fs.mkdirSync(run, { recursive: true });
    const took = diskTakes(); if (took > SLOW) throw new Error(`the disk takes ${took} ms for a small file: stopped before ${id}`);
    const server = (await (await fetch(list.find((one) => one.id === id).url)).json()).downloads.server, sum = (data) => crypto.createHash('sha1').update(data).digest('hex');
    if (!fs.existsSync(jar) || sum(fs.readFileSync(jar)) !== server.sha1) {
      const data = Buffer.from(await (await fetch(server.url)).arrayBuffer()); if (sum(data) !== server.sha1) throw new Error('checksum of ' + id);
      fs.writeFileSync(jar, data);
    }
    const from = Date.now(), done = spawnSync(process.env.JAVA || 'java', ['-Xmx1500m', '-DbundlerMainClass=net.minecraft.data.Main', '-DbundlerRepoDir=' + shared, ...(isPacked(id) ? ['-jar', jar] : ['-cp', jar, 'net.minecraft.data.Main']), '--reports', '--output', path.join(out, 'gen')], { cwd: run, encoding: 'utf8', timeout: 300000 });
    const items = path.join(reports, 'items.json'), names = path.join(reports, 'registries.json'); // 1.13 has a file for the items alone
    if (!fs.existsSync(names) && fs.existsSync(items)) fs.writeFileSync(names, JSON.stringify({ 'minecraft:item': { entries: JSON.parse(fs.readFileSync(items)) } }));
    if (!fs.existsSync(names)) throw new Error(id + ': ' + (done.stderr + done.stdout).slice(-600));
    const all = JSON.parse(fs.readFileSync(path.join(reports, 'registries.json'))), kept = {};
    for (const name of KEPT) if (all[name]) kept[name] = Object.fromEntries(Object.entries(all[name].entries).map(([key, one]) => [key.replace('minecraft:', ''), one.protocol_id]));
    if (fs.existsSync(path.join(reports, 'packets.json'))) fs.copyFileSync(path.join(reports, 'packets.json'), path.join(out, 'packets.json'));
    fs.writeFileSync(path.join(out, 'registries.json'), JSON.stringify(kept));
    for (const one of [run, path.join(out, 'gen'), ...(process.env.KEEP ? [] : [jar])]) fs.rmSync(one, { recursive: true, force: true });
    console.log(id, Object.keys(kept['minecraft:item']).length + ' items', fs.existsSync(path.join(out, 'packets.json')) ? 'with packets' : 'without packets', Math.round((Date.now() - from) / 1000) + ' s');
  }
})().catch((problem) => { console.log('failed: ' + problem.message); process.exit(1); });
