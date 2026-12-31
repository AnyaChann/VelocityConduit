// make.cjs <minecraft-data package folder> <folder of reports.cjs>: writes src/main/resources/game/packets.txt and items.txt.
//
// The proxy's API has no menus, sidebars, books or dialogs, so VelocityConduit writes those packets itself, and their numbers change with nearly
// every version of the game. The items come from the game's own server (reports.cjs), and so do the packets since 1.21; before that they come from
// minecraft-data (MIT, https://github.com/PrismarineJS/minecraft-data). Where both know the packets they are compared, and a difference ends this script.
// A new version of the game: add it to VERSIONS, run reports.cjs for it, then this. A version that is not here is not guessed.
'use strict';
const fs = require('fs'), path = require('path'), [, , dataFolder, reportFolder] = process.argv, OUT = path.join(__dirname, '../../src/main/resources/game');
const pc = path.join(dataFolder, 'minecraft-data/data/pc'), read = (file) => JSON.parse(fs.readFileSync(file, 'utf8')), paths = read(path.join(pc, '../dataPaths.json')).pc;
// protocol number, name in minecraft-data (or null) for the packets, name of the game's own report (none before 1.13) for the items and, since 1.21, the packets.
// 1.9.1 and 1.14.2 are missing in minecraft-data; the versions around each of them have the same numbers.
const VERSIONS = [[47, '1.8'], [107, '1.9'], [108, '1.9.2'], [109, '1.9.2'], [110, '1.9.4'], [210, '1.10.2'], [315, '1.11'], [316, '1.11.2'], [335, '1.12'], [338, '1.12.1'], [340, '1.12.2'],
  [393, '1.13', '1.13'], [401, '1.13.1', '1.13.1'], [404, '1.13.2', '1.13.2'], [477, '1.14', '1.14'], [480, '1.14.1', '1.14'], [485, '1.14.3', '1.14'], [490, '1.14.3', '1.14'], [498, '1.14.4', '1.14.4'],
  [573, '1.15', '1.15.2'], [575, '1.15.1', '1.15.2'], [578, '1.15.2', '1.15.2'], [735, '1.16', '1.16.1'], [736, '1.16.1', '1.16.1'], [751, '1.16.2', '1.16.5'], [753, '1.16.3', '1.16.5'], [754, '1.16.5', '1.16.5'],
  [755, '1.17', '1.17.1'], [756, '1.17.1', '1.17.1'], [757, '1.18.1', '1.18.2'], [758, '1.18.2', '1.18.2'], [759, '1.19', '1.19.2'], [760, '1.19.2', '1.19.2'], [761, '1.19.3', '1.19.3'], [762, '1.19.4', '1.19.4'],
  [763, '1.20.1', '1.20.1'], [764, '1.20.2', '1.20.2'], [765, '1.20.4', '1.20.4'], [766, '1.20.6', '1.20.6'], [767, '1.21.1', '1.21.1'], [768, '1.21.3', '1.21.3'], [769, '1.21.4', '1.21.4'], [770, '1.21.5', '1.21.5'],
  [771, '1.21.6', '1.21.6'], [772, '1.21.8', '1.21.8'], [773, '1.21.9', '1.21.10'], [774, '1.21.11', '1.21.11'], [775, '26.1', '26.1.2'], [776, null, '26.2'], [777, null, '26.3'], [778, null, '26.4'], [779, null, '26.4.1']];
// What people call each of them: the first version of the game that speaks it. Weditor says with it since when there is an item.
const NAMES = '47=1.8 107=1.9 108=1.9.1 109=1.9.2 110=1.9.4 210=1.10 315=1.11 316=1.11.1 335=1.12 338=1.12.1 340=1.12.2 393=1.13 401=1.13.1 404=1.13.2 477=1.14 480=1.14.1 485=1.14.2 490=1.14.3 498=1.14.4 573=1.15 575=1.15.1 578=1.15.2 735=1.16 736=1.16.1 751=1.16.2 753=1.16.3 754=1.16.4 755=1.17 756=1.17.1 757=1.18 758=1.18.2 759=1.19 760=1.19.1 761=1.19.3 762=1.19.4 763=1.20 764=1.20.2 765=1.20.3 766=1.20.5 767=1.21 768=1.21.2 769=1.21.4 770=1.21.5 771=1.21.6 772=1.21.7 773=1.21.9 774=1.21.11 775=26.1 776=26.2 777=26.3 778=26.4 779=26.4.1';
if (NAMES.split(' ').map((one) => one.split('=')[0]).join() !== VERSIONS.map((one) => one[0]).join()) throw new Error('NAMES has other versions than VERSIONS');
// our name: the side it goes to, its name in minecraft-data, its name in the game
const PACKETS = { open_window: ['c', 'open_window', 'open_screen'], set_slot: ['c', 'set_slot', 'container_set_slot'], close_window: ['c', 'close_window', 'container_close'], cursor: ['c', 'set_cursor_item', 'set_cursor_item'],
  objective: ['c', 'scoreboard_objective', 'set_objective'], score: ['c', 'scoreboard_score', 'set_score'], reset_score: ['c', 'reset_score', 'reset_score'], display: ['c', 'scoreboard_display_objective', 'set_display_objective'],
  team: ['c', 'teams', 'set_player_team'], open_book: ['c', 'open_book', 'open_book'], show_dialog: ['c', 'show_dialog', 'show_dialog'], clear_dialog: ['c', 'clear_dialog', 'clear_dialog'], health: ['c', 'update_health', 'set_health'],
  game_event: ['c', 'game_state_change', 'game_event'], held_shown: ['c', 'held_item_slot', 'set_held_slot', 'set_carried_item'],
  click: ['s', 'window_click', 'container_click'], closed: ['s', 'close_window', 'container_close'], move: ['s', 'position', 'move_player_pos'], move_look: ['s', 'position_look', 'move_player_pos_rot'], look: ['s', 'look', 'move_player_rot'],
  answer: ['s', 'custom_click_action', 'custom_click_action'], held: ['s', 'held_item_slot', 'set_carried_item'] };
// What an item can carry since 1.20.5, by its number
const COMPONENTS = ['custom_name', 'lore', 'enchantment_glint_override', 'profile', 'custom_model_data', 'item_model', 'attribute_modifiers', 'hide_tooltip', 'hide_additional_tooltip', 'tooltip_display', 'written_book_content', 'max_stack_size'];
const problems = [];

function fromData(name) {
  const at = paths[name], play = read(path.join(pc, '..', at.protocol, 'protocol.json')).play, out = {};
  for (const [side, key] of [['toClient', 'c'], ['toServer', 's']]) {
    const numbers = Object.fromEntries(Object.entries(play[side].types.packet[1][0].type[1].mappings).map(([number, one]) => [one, Number(number)]));
    for (const [our, [to, theirs]] of Object.entries(PACKETS)) if (to === key && numbers[theirs] !== undefined) out[our] = numbers[theirs];
  }
  if (out.team === undefined) { const play1 = play.toClient.types.packet[1][0].type[1].mappings, found = Object.entries(play1).find(([, one]) => one === 'scoreboard_team'); if (found) out.team = Number(found[0]); }
  return { packets: out };
}
function fromGame(name) {
  const at = path.join(reportFolder, name), packets = path.join(at, 'packets.json'), all = read(path.join(at, 'registries.json')), out = { items: Object.entries(all['minecraft:item']).sort((a, b) => a[1] - b[1]), components: all['minecraft:data_component_type'] };
  if (fs.existsSync(packets)) {
    const play = read(packets).play; out.packets = {};
    for (const [our, [to, , theirs, before]] of Object.entries(PACKETS)) { const side = play[to === 'c' ? 'clientbound' : 'serverbound'], one = side['minecraft:' + theirs] || side['minecraft:' + before]; if (one) out.packets[our] = one.protocol_id; }
  }
  return out;
}

const names = Object.keys(PACKETS), lines = ['# Made by tools/game-table/make.cjs, not by hand: the numbers of the packets VelocityConduit writes and reads itself, by protocol version ("-": none there)', 'version ' + names.join(' ') + ' | ' + COMPONENTS.join(' '), 'names ' + NAMES];
let before = []; const itemLines = ['# Made by tools/game-table/make.cjs: the items of each protocol version since 1.13, in the order of their numbers, told as the difference to the version before: =n as before, -n left out, +names'];
for (const [protocol, data, game] of VERSIONS) {
  const known = data ? fromData(data) : null, own = game ? fromGame(game) : null, packets = own && own.packets || known && known.packets;
  if (!packets) throw new Error('nothing is known of ' + protocol);
  if (own && own.packets && known) for (const name of names) if (known.packets[name] !== own.packets[name]) problems.push(`${protocol} ${name}: minecraft-data ${known.packets[name]}, the game ${own.packets[name]}`);
  lines.push([protocol, ...names.map((name) => packets[name] === undefined ? '-' : packets[name])].join(' ') + (protocol >= 766 ? ' | ' + COMPONENTS.map((name) => own.components[name] === undefined ? '-' : own.components[name]).join(' ') : ''));
  if (protocol < 393) continue;
  const items = own.items; items.forEach(([name, number], index) => { if (number !== index) throw new Error(`${protocol}: ${name} is ${number}, not ${index}`); });
  const now = items.map((one) => one[0]); if (now.join() !== before.join()) itemLines.push(protocol + ' ' + difference(before, now).join(' ')); before = now;
}
function difference(was, now) { // both lists keep their order for the most part, so looking ahead for the next common name is enough
  const out = [], put = (sign, value) => { const last = out[out.length - 1]; if (last && last[0] === sign) last[1] = sign === '+' ? last[1] + ',' + value : last[1] + value; else out.push([sign, value]); }, later = new Map(now.map((name, index) => [name, index])), earlier = new Map(was.map((name, index) => [name, index]));
  let a = 0, b = 0;
  while (a < was.length || b < now.length) {
    if (a < was.length && b < now.length && was[a] === now[b]) { put('=', 1); a++; b++; continue; }
    const at = a < was.length && later.has(was[a]) && later.get(was[a]) >= b ? later.get(was[a]) - b : Infinity, back = b < now.length && earlier.has(now[b]) && earlier.get(now[b]) >= a ? earlier.get(now[b]) - a : Infinity;
    if (b < now.length && (at <= back || back === Infinity)) { put('+', now[b]); b++; } else { put('-', 1); a++; }
  }
  return out.map((one) => one[0] + one[1]);
}
// Before 1.13 an item was a number and a second number: the names of 1.13 for them
const old = read(path.join(pc, 'common/legacy.json')).items, first = new Map(); for (const [key, name] of Object.entries(old)) { const plain = name.replace('minecraft:', ''); if (!first.has(plain)) first.set(plain, key); }
const known8 = {}; for (const [protocol, data] of VERSIONS) if (protocol < 393) for (const one of read(path.join(pc, '..', paths[data].items, 'items.json')).concat(read(path.join(pc, '..', paths[data].blocks, 'blocks.json')))) known8[one.id] = known8[one.id] || protocol;
itemLines.push('old ' + [...first].filter(([, key]) => known8[key.split(':')[0]]).map(([name, key]) => { const since = known8[key.split(':')[0]]; return name + '=' + key.replace(/:0$/, '') + (since > 47 ? '@' + since : ''); }).join(' '));
if (problems.length && !process.env.ANYWAY) { console.log(problems.join('\n')); process.exit(1); } else if (problems.length) console.log(problems.join('\n'));
fs.mkdirSync(OUT, { recursive: true }); fs.writeFileSync(path.join(OUT, 'packets.txt'), lines.join('\n') + '\n'); fs.writeFileSync(path.join(OUT, 'items.txt'), itemLines.join('\n') + '\n');
console.log(VERSIONS.length + ' versions, ' + before.length + ' items in the newest, ' + first.size + ' before 1.13; ' + fs.statSync(path.join(OUT, 'packets.txt')).size + ' and ' + fs.statSync(path.join(OUT, 'items.txt')).size + ' bytes');
