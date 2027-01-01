"use strict";

// Things of the game as they lie in a slot, 16 x 16 dots each (blocks: see game-blocks.js). None of it is the game's own picture: all of
// them are drawn here by hand, from rows of letters or from an outline that is shaded by the light from the upper left. What a name is not
// known for gets a drawing by its words: a shape by how it ends, a colour by what it is made of. So the items of a game to come have one too.
var GameShapes = (function () {
  var B = GameBlocks, hash = B.hash;
  function hex(h) { return [parseInt(h.substr(0, 2), 16), parseInt(h.substr(2, 2), 16), parseInt(h.substr(4, 2), 16)]; }
  function rgb(c, k) { k = k || 1; return "rgb(" + c.slice(0, 3).map(function (v) { return Math.max(0, Math.min(255, Math.round(v * k))); }).join(",") + ")"; }
  function mix(a, b, k) { return a.map(function (v, i) { return v + (b[i] - v) * k; }); }
  // five tones of a colour: o edge, d dark, t middle, c light, p shine
  function tones(c) { if (typeof c === "string") c = hex(c); var far = Math.max.apply(null, c); return { o: mix(c, [0, 0, 0], far < 70 ? .5 : .66), d: mix(c, [0, 0, 0], .36), t: mix(c, [0, 0, 0], .16), c: c, p: mix(c, [255, 255, 255], far < 70 ? .2 : .42) }; }
  // "o3a3a3d p..." : a letter and its colour, apart by spaces
  function ink(text) { if (typeof text !== "string") return text; var out = {}; text.split(" ").forEach(function (one) { out[one[0]] = hex(one.slice(1)); }); return out; }
  function plus(a, b) { return Object.assign({}, ink(a), ink(b)); }

  // ---- three ways to draw
  // "down,across|row/row": a letter is a colour, a dot is nothing
  function rows(text, colours) {
    var at = text.indexOf("|"), from = text.slice(0, at).split(","), some = text.slice(at + 1).split("/"), c = ink(colours), tint = {};
    Object.keys(c).forEach(function (k) { tint[k] = rgb(c[k]); });
    return function (box, px, py) { some.forEach(function (row, y) { for (var x = 0; x < row.length; x++) if (tint[row[x]]) box(tint[row[x]], px + x + +from[1], py + y + +from[0], 1, 1); }); };
  }
  // "down|from:long from:long": an outline row by row; inside it is shaded, with grains (rough: how much)
  function lump(text, colours, rough, seed) {
    var c = ink(colours), list = [c.d, c.t, c.c, c.p], at = text.split("|"), top = +at[0], spans = at[1].split(" ").map(function (row) { return row.split("+").map(function (one) { var p = one.split(":"); return [+p[0], +p[1]]; }); });
    function inside(x, y) { return !!spans[y] && spans[y].some(function (s) { return x >= s[0] && x < s[0] + s[1]; }); }
    rough = rough === undefined ? .3 : rough; seed = seed || 1;
    return function (box, px, py) {
      var left = 99, right = 0; spans.forEach(function (row) { row.forEach(function (s) { left = Math.min(left, s[0]); right = Math.max(right, s[0] + s[1]); }); });
      spans.forEach(function (row, y) { row.forEach(function (s) { for (var x = s[0]; x < s[0] + s[1]; x++) {
        var edge = !inside(x - 1, y) || !inside(x + 1, y) || !inside(x, y - 1) || !inside(x, y + 1), k = ((x - left) / (right - left) + y / spans.length) / 2, tone = .92 - k * 1.05 + (hash(x, y, seed) - .5) * rough * 2;
        box(edge ? rgb(k < .42 && c.e ? c.e : c.o) : rgb(list[Math.max(0, Math.min(3, Math.floor(tone * 4)))]), px + x, py + y + top, 1, 1);
      } }); });
    };
  }
  function all() { var list = Array.prototype.slice.call(arguments); return function (box, x, y) { list.forEach(function (one) { one(box, x, y); }); }; }
  function round(text, colours) { return lump(text || ROUND, colours, .12); }
  var ROUND = "2|6:4 4:8 3:10 3:10 2:12 2:12 2:12 2:12 3:10 3:10 4:8 6:4", PILE = "2|7:2 6:4 5:6 4:8 3:10 2:12 2:12 2:12 3:10 5:6";

  // ---- what things are made of
  var STICK = "n896727 m684e1e u493615 k281e0b", STUFF = {
    wooden: "o3b2c12 d5a431d t79592a c977239 pa9814a", stone: "o2b2b2b d555555 t757575 c929292 pa9a9a9", copper: "o54220f d8f3f25 tc0603f ce07b57 pf9b28c", iron: "o303030 d6c6c6c ta8a8a8 cd8d8d8 pffffff", golden: "o5b3406 db26411 te9b115 cfdf55f pffffc8", diamond: "o0b3b36 d1a8376 t27b29a c33ebcb pa1fbe8", netherite: "o161214 d31292c t453b3f c5a4c52 p776a70",
    chainmail: "o242424 d5a5a5a t8a8a8a cbcbcbc pe6e6e6", leather: "o33180c d55301a t744628 c905636 pac7048", turtle: "o123a16 d1f6a28 t2c8f36 c41b84a p6fdd6c", emerald: "o0a3d1c d0b7a33 t17b04c c41e37a pd2ffe0"
  };
  var S = { // rows of letters
    sword: "0,0|.............ooo/............opco/...........opcto/..........opcto/.........opcto/........opcto/..oo...opcto/..oto.opcto/...otocpto/...odtcto/....odto/...nmodto/..nmu.oodo/oomu....oo/odo/ooo",
    pickaxe: "1,2|...oooooo/...opcccco.nm/....oooootcmu/........nmctco/.......nmuotco/......nmu..opo/.....nmu...opo/....nmu....oco/...nmu.....oco/..nmu......oto/.nmu........o/nmu/uk",
    axe: "2,0|........ooo/.......oppco/......oppcccoom/......occcccmnu/......octcccoo/.......ootcccto/........nmoctto/.......nmu.ooo/......nmu/.....nmu/....nmu/...nmu/..nmu/..uk",
    shovel: "1,2|........oooo/.......opccco/......opcccto/......occccto/......ocpctto/......nmcttoo/......muooo/.....nmu/....nmu/...nmu/..nmu/.nmu/nmu/uk",
    hoe: "1,2|....ooooo/...opcccconm/....ooootccmu/........nmcto/.......nmuoo/......nmu/.....nmu/....nmu/...nmu/..nmu/.nmu/nmu/uk",
    spear: "0,0|.............ooo/............opco/...........opcto/..........opccto/..........occcto/.........octcto/..........mtoo/.........nm/........nm/.......nm/......nm/.....nm/....nm/...xm/..xy/.xy",
    mace: "0,0|.........oooo/.......oodttdoo/.......ottcctdd/......odtcpcttdo/......ottcccctdo/......oottcttddo/.......odtttddo/.......hoddddoo/......hgiooooo/.....hgi/....hgi/...hgi/..hgi/.hgi/ogi/oo",
    trident: "1,0|..........w..w/........w..wl.wl/........lw.wlwl/.........lwwwll/.........elwwwlw/........ectlllll/.......ectdo/......ectd/.....ectd/....ectd/...ectd/..ectd/.ectd/.ctd/.dd",
    bow: "1,2|.........kkkkk/......kknnnmmk/....kknmmkkkk/....kmmk.....s/...kmk......s/...kmk.....s/..kmk.....s/.kmk.....s/.kmk....s/.kmk...s/knk...s/kmk..s/kmk.s/kmks/kkk",
    crossbow: "0,0|...........kk/...kkkkk..kmmk/..kmnnmmkkkmnk/.kksskkmnmkmk/...s..sskmnmk/..ks....kmkmk/.kmk.s.kmsskmk/.kmmk.kmk.s.kmk/.knk.kmms..ssknk/.kmkkmmkuk.s.kmk/..kkmmkkmuk.skm/..kmmk..kmmk.k/.kmmk....kmmk/.kmk......kmmk/..k........kmmk/............kk",
    rod: "0,1|............km/...........kmn/..........kmns/.........kmn.s/........kmn..s/.......kmn...s/......kmn....s/.....kmn....s/....kmn.....s/...kmn......s/..kmn.......s/.kmnl.......s/kmn.gg......s/mn..g..w.w/k......www/........w",
    arrow: "1,2|..........oo/.........oggo/.........gwgo/........nmggo/.......nmu/......nmu/.....nmu/....nmu/...nmu/.ownmu/owwwu/.wwwo/.owo",
    helmet: "3,3|..oooooo/.opccccto/opccccccto/ocpcccctto/occkkkktto/octkkkkoto/octkkkkoto/otokkkkoto/.oo....oo",
    chestplate: "1,2|oooo....oooo/opcco..occto/opcccoocccto/opccccccccto/ocpcccccccto/oo.occccc.oo/...occccto/...ocpccto/...ocpccto/...occccto/...ottttdo/....oooo",
    chest: "1,2|oooo....oooo/opcco..occto/opcccoocccto/opccccccccto/ocpcccccctto/ooopccccctoo/..opccccto/..ocpcccto/..ocpcctto/..ocpcctto/..occcttto/...oddddo/....oooo",
    leggings: "1,3|oooooooooo/opccccccto/opccccccto/ocpcccctto/ocpcootcto/ocpo..octo/ocpo..octo/ocpo..octo/ocpo..octo/occo..otto/octo..otto/odto..oddo/ooo....ooo",
    legs: "1,3|oooooooooo/opccccccto/opccccccto/ocpcccctto/ocpcootcto/ocpo..octo/ocpo..octo/ocpo..octo/occo..octo/occo..octo/octo..otto/odto..oddo/ooo....ooo",
    boots: "3,1|..oooo..oooo/..opco..opto/..ocpo..ocpo/..occo..occo/..occo..ocpo/.oocto..ottoo/opccto..octcto/occtto..ottcdo/odttdo..oddtto/oooooo..oooooo",
    horse: "3,0|...........o.o/..........opcco/..........opccto/.........opctooo/..ooo.kkkoccto/.opppokkrkocto/opcccokkrkocto/occctokkrkocto/octttokkrkotto/ocddddlllldddo/ottooooooootto/ooo.......ooo",
    nautilus: "1,1|......ooo/....oopccoo/..oopccpcccoo/oopcpcccpcctto/octpccccpcttdo/occttcpctttddo/oooocttcttdddo/o..ooctcttdddo/ooo.octcttdddo/.oo.octcttdddo/..o.octcttddoo/....ooctddoo/......oooo",
    wolfarmor: "2,1|.pcpcpcpcpc/pcccccccccctc/tctctctctccto/ttdtdtdtdtttt/.dddddddddddd/..oodoodoooo/../....cc....cc/...ttc...ttc/...o.o...o.o",
    elytra: "1,0|..oooo..oooo/.oaaboooobaao/.oabbbookbbbao/oabbcbooobcbbao/oabcbbo..obbcbao/oabcbbo..obbcbo/oabbcbo..obcbbo/oabbcbo..obcbbo/.oabbco..ocbbo/.oabbo....obbo/..oabo....obo/...ooo....oo",
    saddle: "2,1|..........oo/..oo....oopco/.opcooooocccto/.ocpccccccccto/otcccpcccctcto/octtccccccttto/octttttttttdo/.ooddttttddoo/..oododdoo.y/....o..o...y/.......... .y/...........yy",
    shears: "1,1|........ooo/.......olwlo/......olwllgo/.....orlwlggo/....orrlllgo/...or.rlggo/...or..rro.r/..oro...o..r/..or......rr/.oglo...orr/.glo.oorrr/.oo..rrr",
    flintsteel: "0,2|...ooo/..olggo/.olo..o/.olo/.ogo/..ogo..oo/...oggoo.ok/....ooo.okekk/......okeaekk/.....okeeakkk/.....kkeekkkk/.....kkkkkkk/......kkkkk/.......kk",
    brush: "0,1|.........ss/.......ssbbs/......sbbwbbs/......sbwbwbbs/.....sbwbbbbs/.....sbbbwbs/.....rsbbbss/....crrsss/....ccrr/...kncr/..knmk/.knmk/knmk/kmk/kk",
    spyglass: "0,1|.........ooo/........oyeeo/.......oywebbo/......oycyebbo/.....rrycyyeo/....rmrryctoo/....rmmrrto/...rmdmrro/..rrmdmro/..rcrmro/.rcyrro/.rttro/rmtr/rrr",
    stick: "1,2|..........km/.........kmn/........kmn/.......kmn/......kmn/.....kmn/....kmn/...kmn/..kmn/.kmn/kmn/mn",
    rodthick: "1,2|..........oo/.........opco/........opcto/.......opcto/......opcto/.....opcto/....opcto/...opcto/..opcto/.opcto/opcto/octo/.oo",
    bone: "1,1|..........oo/.........opco/.........occoo/.........opccpo/........opccoo/.......opcto/......opcto/.....opcto/....opcto/.oopccto/opccpto/ooccto/..octo/...oo",
    ingot: "3,0|........ooooooo/.....ooopccccco/..ooopcccccctto/.opcccccccpptddo/.octtccpppttdddo/.ocddttttcdddoo/.octddctcddoo/.octcctcddo/..ooottddo/.....ooo",
    nugget: "5,4|..oooo/.opccoo/opccctdo/octctddo/.ooddoo/...oo",
    diamond: "1,2|....oooo/..oopcpcoo/.opcwctcpdo/.ocwctcctdo/opwccctcctdo/owccccpcctto/opcccptccdto/ocwcctcctddo/otcccctcdddo/.ottcctcddo/.ootccdddoo/...ottddo/....oooo",
    emerald: "1,3|...oooo/..opwcco/.opwcccto/opwcttcddo/owctcctddo/opctcctddo/opctcctddo/opctcctddo/occtcctddo/octtttcddo/.odtcttdo/..oddddo/...oooo",
    lapis: "1,2|.......oooo/.....ooctcto/....octpcttdo/...octcttctdo/..octcpttcdo/..ottcttctdo/.otcpttcttdo/.ottttcttddo/otcttctttdo/otttcttddo/.odtttddo/..oooooo",
    quartz: "0,0|.........co/..o....opco/.owco..opwco/opwwco.owwco/owwcto.owwto.oo/.occto.owcto.owo/..octoowwctoowco/...ocoowwctoccto/..o.oowwccto.cto/.oco.owwcttocto/.owcoowcctoccto/.occtowcctocco/..octocccoctoo/...oo.cctoo",
    shard: "1,1|..........oooo/........oocwwo/.......ocwcpto/......ocwccpto/.....ocwcctto/....ocpccttdo/....ocwctcdo/...ocwcttdo/..ocpcttdo/..occtcdo/.oddttdo/.oodddo/...ooo",
    raw: "1,1|...ooooo...oo/..opccccooopco/.opwcccccccccto/.opcccctttcctto/oopcctttddttto/.opctttddoottto/.occtdootopcoo/.otcdo.opccctto/.ottoo.occtttto/.oddo..otttdddo/..oo....oooooo",
    scrap: "0,1|.......ooo/....ooocccoo/..ooccpccctto/.occctcctttdo/..oodttttddo/....oooooooo/.ooo...oocoo/oopcooocccpto/.occcpcccttto/..oottttttddo/.opccoodddoo/.ocpccccto/..ottttdoo/...oooo",
    pearl: "2,2|....oooo/..ooctttoo/.octtdddtto/.ocpddoodto/ocpdoooodtto/octdooooddto/ottdooooddto/ottddooddtpo/.otdddddpco/.odttdtpcdo/..oodddtoo/....oooo",
    eye: "2,2|....oooo/..oottttoo/.otcccccdto/.otcpggccdo/otcpgkkgccdo/otccgkkgctdo/otcggkkggtdo/otccgkkgttdo/.otccggcddo/.odtccctddo/..oodtddoo/....oooo",
    star: "1,1|......d/.....dyd/.....dyd/....dlyld/...dlwywld/.ddlwwywwldd/dyyyyyyyyyyyd/.ddlwwywwldd/...dlwywld/....dlyld/.....dyd/.....dyd/......d",
    heart: "1,1|.....oooo/...oocctcoo/..occccctcco/.occpccctccto/.opppccctccto/occpcccctcttto/occcccccttttto/okkkkkkkkkkkko/odddkkkkkkdddo/.oddddddddddo/.oddddddddddo/..odddddddo/...ooddddoo/.....oooo",
    nautilusshell: "1,1|.....oooo/...oowcrcoo/..orwccccwro/.owrcttttcwco/.rccttccttcro/owctcwrwctcto/occtcrtcctrto/orwtcwttwctco/.occtcccctcto/.owrctttctrto/..kkccrcctoo/.kkkkotttoo/..kko.ooo",
    shulkershell: "1,1|....ooooo/..oopccccoo/.opccccctttoo/.occccctttdddo/occccttttddddo/otttttttdddddo/odddddtddddddo/odtddddtddtddo/oddo.oddddooddo/odto.ooddo.odo/.oo...oddo.odo/.......oo...o",
    apple: "0,2|......k/.....kk/.....k/..oookooo/.octckctcco/octpccccctto/ocpppcccctto/ocppcccctcto/occpccctctdo/occccctcttdo/octctcttttdo/.ottctttddo/.odttttddo/..oododdoo/....oo.o",
    bread: "1,1|........ooooo/......ooccpcco/.....occtccpto/....occpccttco/...occtccpcto/..ocpcctcctto/..occpccttcto/.occtcccttto/.ocpccttctoo/occcpctttdo/occtctttdo/octtcttddo/.odtttddo/..ooddoo/....oo",
    cookie: "2,1|....oooooo/..oocccccdoo/.occkccccckco/.occcccdcccto/ocdcckccccccko/occccccckcccto/ockccdcccccdto/occcccckcctcto/.octkccccccto/.occccdcktcto/..ootcctctoo/....oooooo",
    cake: "1,0|....bbbbbbbb/..bbwwwwwwwwbb/.bwwwrrwwrwwwwb/bwwrwwrrrwwrwwwb/bwwwwwrrwwwwwwwb/bwwwrwwwwwrwwwwb/bbwwwwwwrwwwwwbb/okbwwwwwwwwwwbko/okkbwbwwwbwbbkko/okkkbkbwbkbkkkko/otkkkkkbkkkkkkto/.ottkkkkkkkkkto/..oottttttttoo/....oooooooo",
    pie: "3,1|....oooooo/..ooccpppcoo/.ocpppcccpppo/ocppcchhccppto/occpccchhhcppto/oocccchhhhccpto/obhooccchhcccto/obhhhooccccctto/.obhhho.occctto/..oobbo..occto/....ooo..ootoo/..........oo",
    slice: "1,1|......o/.....oro/.....rrro/....rrkrrg/....rrrrrwg/...rkrrkrwgg/...rrrrrrwgy/..rrrkrrrwgy/.rrkrrrrwwgy/.rrrrrkrwggy/rrrrrrwwggy/wwwwwwwggy/.ggggggyy/..yyyyyy",
    carrot: "0,2|......g..g/.....gg.gGg/....gGgggG/.....gGGgggG/...oogGggGg/..opccgGGGgg/..opcctGg.g/..occctto/.ocpctto/.occtto/occcto/octto/otto/.oo",
    potato: "3,2|......ooo/...oooccco/..occpcccto/.ocpcccctto/.occcctccto/occcccccto/occtccttdo/.occcttdo/..oottto/....ooo",
    bakedpotato: "3,1|......oooo/...ooocpccoo/..occpcctccto/.ocpcctccpcto/.occtccpcctto/occtccpccttdo/occccpcctttdo/.octcccttdoo/..oottttdo/....oooo",
    beet: "1,2|..........r/.........rr/........rrdr/........rd/.......rd/..oooord/.occctro/occpccttdo/ocpcccttdo/occcctttdo/.occttddo/..ottddo/..oooo/.oo/oo",
    steak: "3,1|.......ooooo/.....oocpccco/....ocpccttco/...ocpctcccto/..ocpccctccto/.ocpctcccttdo/.occccctcttdo/occtcccttddo/occccttcddo/.ottttddoo/..oooooo",
    chicken: "1,1|.....oooo/...oopcppoo/..opcpppccto/.ocppcppcctto/.opcppccctcto/opccpccccctto/occcccpccttto/.ottccctcttdo/.oottctttddo/opcooddddoo/ocoo.oooo/.o",
    drumstick: "1,1|..........oo/.........opco/.........opcto/........opcto/........octto/.......opcto/.....oopccto/...oopcccto/..opcctctto/.opccccttdo/opccttcttdo/occcctttdo/.ottttddo/..oooooo",
    rabbit: "1,1|..oooo..oooo/.opppcoooppco/.opcppcccpcpto/opcpccccccpcto/occccctccccco/.ottcctotccto/..oottto.otto/....ooo.ooto/..........otto/...........otto/............oo",
    rotten: "1,1|.......oo..oo/.....oocpoocto/....occrcccrto/...ocrccgccto/..occcrccccrto/..ocgccrccgto/.occrccccrcto/.occccrcccto/ocrcgcccrto/.occcrccgto/.ogccccrto/..ooccctoo/....oooo",
    fish: "1,1|.........oo.o/........opccco/........oppco/.......oocco/.....oocctto/....occpctto/...occcctcto/..occpcttcto/..occcctctto/.occcttctto/.okcctttoo/.oketto.o/.occoo/..oo",
    puffer: "1,1|....o..o..o/...oyyyoyyo./..oyywyyyyyoo/b.oyyyyywyyyob/bbwkyyyyywkyobb/.bwkyyyyywkyob/.oyyykkkyyyyo/..oyyykyyyyto/..owwwwwwwwto/..owwwwwwwwo/...owwwwwwto/....owwwwto/.....oooo",
    berries: "1,1|.....orro/..k..rprr..k/.gk..rrro.kg/gGgk.ork.kgG/.gGgkkkkkgGg/..ggkkkkkgg/..kkk.k.kork/.orrk..k.rro/orprr.ok.rp/orrrr.orro/.orro.rprr/..oo..rrrr/......orro",
    glowberries: "1,2|........kk/......kgggy/.....mkGggy/....m.kGggyy/...m..kGGggy/.oomooo.Gggy/ocpccpco.ggy/ocppccpto.g/occccyyto/otccyyyto/.ottyyto/..ottto/...ooo",
    chorus: "0,1|....ww/...wwww/....wwl/....dwl../..oo.wloo/.octctcctoo/.ocptccpccto/octcpctcctto/ocpccctccctdo/occtcpccttdo/octccctcttdo/.octtccttdo/..oottttdoo/....ooooo",
    kelpdry: "1,0|.........ooooo/.......oodccdoo/....ooocddkcdcoo/..oodcdkddcdkdco/.ocdkddcdkdcddo/odcddcdkddcddko/ocdkddcddkddco/.odcdkddcdkdoo/..ocdddcddoo/.odckdcdoo/..oddcoo/...ooo",
    honeycomb: "0,2|....oo/..oopcoo/.opccccpooo/.octcpccccco/ocpccctcpcto/occctcpcccco/.ocpcccctcpo/opcccpccccco/occtcccpctco/.occpctccccpo/.opcccccpcto/..octcpcccoo/...oopccto/.....otto/......oo",
    bottle: "1,3|...rr/...rR/...ab/...a.b/..aa.b/..a..bb/.aw..fbb/awfffffb/awffffffb/aaffffffb/aafffFffb/.affFFfb/..bbbbb",
    round_bottle: "1,2|....rrr/....rRr/....awb/....awb/...aa.ab/..aw...ab/.awfffffab/.awffffffb/.affffffFb/.affffffFb/.abffffFbb/..abfFFbb/...bbbbb",
    bowl: "5,2|..oooooooo/.okkkkkkkko/onkkkkkkkkno/onnkkkkkknno/ommnnnnnnmmo/.ommmmmmmuo/..oummmmuo/...oouuoo",
    egg: "2,3|...ooo/..opcco/.opcccco/.opccccto/opcccccto/opccccctto/occcccctto/occcccttto/occccttdo/.occtttdo/.ottttddo/..ooddoo/....oo",
    string: "1,1|...s..sss/..s..s..ws/.s...s.s..s/s...sw..s.ws/s..s...sw..s/.s.swwwwws.s/..swsssssws/.ss....w..ss/.s..sww...ss/..ws....wws/...sswwwss/.....sss",
    feather: "1,1|...........ww/..........wlw/.........wlww/........wlww/......w.wlwl/.....wwlwww/....wwlwwl/....wlwww/...wlwwl/..wlwwl/..lwww/.llwl/ll/l",
    hide: "1,2|.o......o/oto.oo.oco/octoccoocto/.octccccto/..occpccto/..ocpccto/..occccto/..ocpccto/..occccto/..octccto/.octccttto/octtttttto/otoo.oooto/oo......o",
    foot: "2,2|........ooo/.......opcco/.......occcto/......opccto/......occtto/..oooccctto/.opcccctto/opccctctto/occcctttdo/.ottttddo/..oooooo",
    membrane: "1,1|....ooo.ooo/..oopwcopwcoo/.opwccopwcopco/opwccopwcopwco/occcopwccpwcto/oocopwccpccto/.opwccpwctcto/opwccpwcotcto/occcowcctocto/.occowcco.oto/..oooccto.oo/....oooo",
    spidereye: "2,4|..oooo/.otrrto/otwprrto/orpprtto/orrrttto/otrtttoo/.ottooto/..oo.orto/......oto/.....oto/......o",
    fermented: "1,2|....oooo/..ootrrtoo/.otrwprrrto/.orwppprtto/otrprrrttto/orrrrttttto/ottrtotttto/.ooooo.otto/.......otto/......otoo/......oo",
    tear: "3,5|..oo/..oo/.opco/opwco/opwcto/opwcto/opccto/occtto/.otto/..oo",
    wart: "3,4|..r..rr/rr.r.rd/.rr.rrr/..rrrd/rrdrrdrr/.rrrd.rd/...rrr/.rr.rrd/rrd..rrr/.r....d",
    cane: "1,1|..........gg/.....gg.gGgg/.....gGggGgg.G/....gggGgggGg/.gGgGggGggGgg/..gggGggGggg/...gGggGggG/.gggggGgggg/gGggGgGggg/.ggGggggd/..gGggGd/.gggGgd/..ggGd/...dd",
    bamboo: "1,1|............oo/...........pco/..........pcco/.........pcto/........pcto/.......pcto.oo/......ppto.oco/.....pctoooco/....pcto.occo/...pcto...oo/..pppto/.pcto/pcto/cto",
    wheat: "0,1|.........y/......y.yy.y/.....yycyyyy/....ycyypyyyy/...yyypyycyyp/..yypycyyypy/...yycyypyyc/..ycyypycyy/...tyycyyy/..ttptyy/.otttpt/otot.t/.ot.o/oo.o",
    seeds: "3,2|..a....a/.ab...ab/......b../...a....aa/a.ab..ab.b/ab.b..b/b...a...a/..ab.a.ab/..b..ab..b/.a...b/ab....a",
    beans: "2,2|...ooo..oo/...ocpoopco/.oo.ootootto/opco...oo.oo/octo.oo.../.oo.ocpo.ooo/.ooocto.opco/opco.oo.otto/octo.ooo.oo/.oo.opco/....otto/.....oo",
    pod: "0,1|......ooo/....ooctoo/...octpcto/..octcyptco/..otcypcctto/.otccytctto/.octcctcttto/.ottctcttdo/..otttttddo/...odttddo/....ooddo/......otoo/.......ottooo/........oootto/............oo",
    paper: "2,0|........lll/......llwwwl/....llwwwwwwl/..llwwwwwwwwl/lwwwwwwwwwwwwl/.lwwwwwwwwwwwl/.lwwwwwwwwwwl/..lwwwwwwwwll/..lwwwwwwll/...lwwwll/...lll",
    book: "1,0|........ooo/......oocccoo/....ooccpcccoo/..ooccccccccccoo/ooccpcccccccccco/ocpccccccccccto/otocccccccctoow/owtocccccctowwo/olwtoccctowwo/.olwtototwwlo/..olwtowwlo/...olwwwlo/....oloo/.....oo",
    bucket: "1,2|...ooooooo/..ohhhhhhho/.ohiiiiiiiho/.ohiiiiiiiho/.oohhhhhhhoo/.ogoooooooto/.owllggggtdo/.owwlggggtdo/..owlggggdo/..owlgggtdo/..owlgggtdo/...olgggdo/...olggtdo/....ooooo",
    door: "1,3|aaaaaaaaaa/accccccccb/ac....c..cb/ac....c..cb",
    sign: "1,1|pppppppppppppp/cccccccccccccc/cckkckckkcckcc/cccccccccccccc/cckckkckckkkcc/cccccccccccccc/cckkkckckckkcc/cccccccccccccc/dddddddddddddd/......eff/......eff/......eff/......eff/......eff",
    hanging: "1,1|eeeeeeeeeeeeee/ffffffffffffff/...i......i/..i.i....i.i/...i......i/.pppppppppppp/.cccccccccccc/.ckkckckkcckc/.cccccccccccc/.ckckkckkckkc/.cccccccccccc/.ckkckckckkcc/.cccccccccccc/.dddddddddddd",
    boat: "2,0|....oooooo/..oopcccccoo/.opcoooooocco/opcokkkkkkocco/ocokkkkokkkoco/ocokkkocokkoco/otcooocokkocto/otccccookoccto/.otccccoocctoo/..ottcccctoocco/...oottttoo.octo/.....oooo...octo/............otto/............ooto",
    chestboat: "1,0|.....kkkkkk/...kkyyyyyykk/..kyyyyyyyyyyk/.okyyyyyyyyyyko/opckyyyyyyyykco/ocokkyykkyykkco/ocokkkwkkkkkoco/otcookkkkkkocto/otccccooookcto/.otccccoocctoo/..ottcccctoocco/...oottttoo.octo/.....oooo...octo/............ooto",
    raft: "2,0|......oo..oo/....oopcoopcoo/..oopctopcctcco/oopcctopctoopco/opctgopcctgpcto/.oggpcctopgcto/.opcctopcctcto/opcctopgctopco/occtopcggtoocco/.ottopctoo.opco/..ootto....octo/....oo......oto/.............oo",
    minecart: "1,1|.....ooooo/...oohhhhhooo/.oohhhhhhhhhlo/olhhhhhhhhhhllo/oelhhhhhhhhlggo/oegllhhhhlggeko/oegelllllggekgo/okeggelkggkegko/oegkegekgegkego/okegekekekgegko/.ookegekegekoo/...ookekekoo/.....oooo",
    painting: "0,1|......oo/.....o..o/....o....o/oooooooooooooo/occcccccccccco/ocwwwwwwwwwwco/ocwlwwwwwllwco/ocwllwwwlllwco/ocwwwwwwwwwwco/ocwwwwwwwwwwco/ocwwwlwwwlwwco/occcccccccccco/oddddddddddddo/oooooooooooooo",
    frame: "1,1|......oo/.....o..o/pppppppppppppp/pccccccccccccd/pcaaaaaaaaaacd/pcabbbbbbbwacd/pcabbbbbbwwacd/pcabbkbbwwbacd/pcabbkkwwbbacd/pcabbbkkbbbacd/pcabbkbkbbbacd/pcaaaaaaaaaacd/pccccccccccccd/dddddddddddddd",
    stand: "1,3|....mn/....mn/....mn/.ooomnooo/.mnnmnnnm/.ooomnooo/.m..mn..m/.m..mn..m/.m..mn..m/.mmmmnmmm/...m..n/...m..n/...m..n/.gggggggg/gggggggggg",
    nametag: "0,1|.........wwww/........wlbbbw/.......ooblLbb/......opcobbLb/.....opcctobb/....opkcktco/...opckccto/..opkcktco/.opckccto/opccctco/occtcto/.otcto/..oto/...o",
    lead: "1,2|.....oooo/...oocccto/..occoooto/..oco..oco/..oto...oo/..octo/...ooctoo/.....ooctoo/........otco/........octo/.ooo..ooco/.octoocto/..ootctoo/....ooo",
    bundle: "0,2|....ooo..oo/...opccoocto/...octcctto/....otttto/....yyyyo/..ooyccyoo/.oppccyccto/opwpccyccto/opppccccctto/opppccccttto/opcpccctttto/opccccctttdo/.occcctttdo/..oottttdoo/....oooooo",
    map: "0,0|pppppppp/peeeeeepppppppp/pewweweeeeeeeep/peewwwweeweewep/.pewwweewwwwwep/pewewwwwwwewwpp/peewwwewwwwwep/pewwwwwwwwwwep/pewewwwwewwwep/.pewwwwwwwweppp/.pewwewwwwwweep/pewwwwwwweewwep/peweeewwwwwweep/peeeeeeeeweeeep/ppppppppeeeeeep/.......pppppppp",
    compass: "3,1|....oooooo/..oogglggloo/.oggkkkkkkggo/.ogkkkkkkkkgo/ogkkkkkkkkkkgo/olkkkkkkkkkkgo/olwkkkkkkkklgo/owwwkkkkkklggo/.olwwlllllggo/.oggllgglggoo/..oogggggoo/....oooooo",
    clock: "1,1|....oooooo/..oopcccctoo/.opcbbyybbcto/.ocbbyyyybbco/opcbbyyyybbcto/ocbbbbyybbbbto/ocbbbyyyybbbto/ocoookyykoocto/opcccokkocccto/occcccccccccto/occpcccccctcto/.occcccccctto/.otcccccttto/..oottttttoo/....oooooo",
    rocket: "1,4|....o/...oro/..orrro/..orrro/.oooooo/..wrrwo/..rrwwr/..rwwrr/..wwrro/..wrrwo/..rrwwo/..oooo..ss/...s..ss/...ss.s",
    totem: "0,1|...oooooo/...opccco/...ocpccto/...oeecee/...oeecee/...occcto/....otto/ooooccccoooo/ocpcctccccto/.ooccccccoo/...octcto/...occcto/...opccto/....octo/....otto/.....oo",
    disc: "4,1|....oooooo/..oohghhghoo/.ohggggggggo/oghggaaaagghgo/oggggabbaggggo/oghggaaaagghgo/.oggggggggggo/kooghhgghhgook/..kkookkookk/....kkkkkk",
    horn: "1,1|.ooo/oppco/opkcoo/opccto/.opcto/.opcco/.oppcto..ooo/..opcto.octko/..opccoocckoo/...opcccttko/....opcttto/.....ottoo/......oo",
    harness: "1,0|......kkkk/....kkccccckkk/..kkccccccccccck/kkccccccccccckmk/kmmkccccckkkmmmo/gkmmkkkkkmmmkpco/gwbkkmmkkmkk.co/.wbgkkmkwbk.kto/kg.gkwbkgk.kko/.kk..gwgk.kto/kk..kkgk..co/.g.....kkcco/.......kcto/.......oto",
    cushion: "4,1|....oooooo/..oopcccccoo/.opccccccccto/opcccctcccccto/occcctttccccto/ottccccccccttdo/.odtttttttttdo/..ooddddddoo/....oooooo",
    lantern: "1,5|..ss/..sS/..s/..sS/..ss/.oooo/.ommo/ommmmo/osssso/oafbao/oafwao/oafwbo/oabbao/ommmmo/.oooo",
    candle: "0,5|..k/..k/.ooko/opckto/opccto/opccto/opccto/opccto/occcto/occcto/occcto/occcto/occtto/octtto/.otto",
    campfire: "1,1|......o/.....oy/.....oyo/....oyyo/...oyayyo/...oyaaayo/..oyaawayo/.kkoyawwayokk/kmnnoawwaonnmk/kmnmnoaaonmnmk/kmmnnmoonnmnmk/kkkkkkkkkkkkkk/kmnnmnnmnnmnnk/kmmmnmmnmmmnmk/kkkkkkkkkkkkkk",
    bell: "1,2|uuuuuuuuuuuu/uuuuuuuuuuuu/..opcccctto/..opccccto/..opccccto/..opccccto/..opccccto/..opccccto/..occcccto/.oopccccttoo/.opcccccctto/.occccccttto/.oooooooooo",
    flowerpot: "3,3|.oooooooo/oppcccccto/oodddddddo/.ocpcccto/.occcctto/.ottcctto/..occtto/..occtto/..ottddo/...oooo",
    brewing: "1,1|......yy/.s....yy....s/sws...yy...sws/ssskkkyykkksss/.s...kyyk...s/......yr/.....kyrk/......yr/......yr/....ggyrgg/..gghhyrhhgg/.ghhhhhhhhhhg/gggggghhgggggg/..gg.gggg.gg",
    cauldron: "2,2|..oooooooo/oohkkkkkkhoo/okkkkkkkkkko/ogkkkkkkkkgo/oghhkkkkhhgo/ogghhhhhhggo/ogghggghgggo/ogghgghggdgo/oggggggggdgo/oogggggddgo/..ooogddoo/.oo..oo..oo/..o......o",
    hopper: "2,1|..oooooooooo/ooghhhhhhhhgoo/oghkkkkkkkkhgo/oggkkkkkkkkggo/.oggkkkkkkgdo/.ooogggggdooo/...oghggddo/...ogggddo/....oggdo/....oggdo/.....ogo/.....ogo/......oo",
    repeater: "0,0|............../.............rR/.............rR/.............mn/.............mn/..../.rR..........mn/.rR.......gsgmn/.mn.....gsskg/.mn...gsrrsg/.mngssrrksg/gssssrksgg/.gsskssg/...ggg",
    comparator: "0,0|............../............rR/............rR/............mn/..rR......gmn/..rR......gmn/..mn..gsrRg/..mngssrrRsg/.gmnssrksmng/.gsskrrrsmng/..gsssksgmn/...ggsssg/.....ggg",
    crystal: "1,1|wwwwwwwwwwwwww/wl....aa....lw/wl...abba...lw/wl..abccba..lw/w.aabcppcbaa.w/w.abcprrpcba.w/waabcprrrpcbaw/wabccrrrrpcbaw/waabcprrrrcbaw/w.abccrrpcba.w/w.aabcppcbaa.w/wl..abccba..lw/wl...abba...lw/wwwwwwwwwwwwww",
    chain: "1,6|.oco/.o.o/.oco/..c/.oco/oo.t/.oco/..c/.oco/oo.t/.oco/..c/.oco/o..o/.oco",
    echo: "1,1|ooo/obcoo/obccboo/.obccbbo/.okbccbko/..okbcbbko/...okkbccbo/....okbcckko/....okkbcbbko/......okbccbo/.......okbcbo/........okkko/..........ooo",
    scute: "4,2|....oooo/..ooccccoo/.opccccccto/opccccccccto/occcccccctto/ottcccccttdo/.oottttttoo/....oooo",
    armadillo: "4,4|..oooo/.ocpcco/.otcpccco/octccpcto/ocptcctto/.ocpttdo/.oottdo/...ooo",
    resin: "2,1|.......ooo/.....oopcco/...oopccccto/..opccpccttto/.opccccctttdo/opccpcctttddo/occcccttdddoo/otctttdddopco/.ooddddoopccto/....ooo.occtto/.........oooo",
    key: "0,4|.ssss/skkkks/skhhks/koyyok/skhhks/.skks/..oo/.opco/.opco/.opco/.opctoo/.occcto/.occto/.opctoo/.occcto/.ooooo",
    banner: "0,3|kmmmmmmmmk/.pccccccct/.pccccccct/.pccccccct/.pccccccct/.pccccccct/.pccccccct/.pccccccct/.pccccccct/.pccccccct/.pccccccct/.pcccccctt/.ttttttttt/....mk/....mk/....mk",
    shield: "1,3|oooooooooo/osllllllgo/osnnmnnmgo/osnnmnnmgo/osnnmnnmgo/osnnsgnmgo/osnnsgnmgo/osnnmnnmgo/osnnmnnmgo/osnnmnnmgo/.osnmnmgo/..osnmgo/...osgo/....oo",
    torch: "5,6|.yh/.hh/.mn/.mu/.mn/.mu/.mu/.mn/.mu/.mu/.mu", redtorch: "5,5|rrrr/rhhr/rhhr/.mn/.mu/.mu/.mn/.mu/.mu/.mu/.mu",
    lever: "5,6|.ss/.sS/.mn/.mu/.mn/.mu/.mu/.mn/.mu/.mu/.mu", hook: "4,5|ssssss/sllgSs/sllgSs/sggsSs/ssssss/..mn/..mu/..mn/..mn/..mu/..mu/..uu",
    ladder: "0,0|.on..........on/.om..........om/nnnnnnnnnnnnnnnn/mmmmmmmmmmmmmmmm/.ou..........ou/.on..........on/nnnnnnnnnnnnnnnn/mmmmmmmmmmmmmmmm/.ou..........ou/.on..........on/nnnnnnnnnnnnnnnn/mmmmmmmmmmmmmmmm/.ou..........ou/.on..........on/nnnnnnnnnnnnnnnn/mmmmmmmmmmmmmmmm",
    rail: "0,0|.ab..........ab/.ab..........ab/nabnnnnnnnnnnabn/mabmmmmmmmmmmabm/.abxxxxxxxxxxab/.abxxxxxxxxxxab/nabnnnnnnnnnnabn/mabmmmmmmmmmmabm/.abxxxxxxxxxxab/.abxxxxxxxxxxab/nabnnnnnnnnnnabn/mabmmmmmmmmmmabm/.abxxxxxxxxxxab/.abxxxxxxxxxxab/nabnnnnnnnnnnabn/mabmmmmmmmmmmabm",
    bars: "0,0|..ab...ab..../..abbbbab...ab/..ab...ab...ab/..ab...ab...ab/..ab...ab...ab/..ab...ab...ab/bbab...ab...abbb/aaab...ab...abaa/..ab...ab...ab/..ab...ab...ab/..ab...ab...ab/..ab...ab...ab/..ab...abbbbab/..ab...abaaaab/..ab...ab...ab/..ab...ab...ab",
    lily: "1,2|..ooo..ooo/.ocpco.opco/ocpcco.occco/occcccooccto/occpccccccto/ocpcccpcccto/occcccccccto/ocpccccpccto/occcccccccto/occpcccpctto/.occcccctto/..otttttto/...oooooo",
    barrier: "1,1|..rrrrrrrrrr/.rRRRRRRRRRRr/rRr.......rRRr/rR.......rRRRr/rR......rRRrRr/rR.....rRRr.Rr/rR....rRRr..Rr/rR...rRRr...Rr/rR..rRRr....Rr/rR.rRRr.....Rr/rRrRRr......Rr/rRRRr.......Rr/.rRRRRRRRRRRr/..rrrrrrrrrr", structurevoid: "1,1|..rrrrrrrrrr/.rRRRRRRRRRRr/rRrR......RrRr/rR.rR....Rr.Rr/rR..rR..Rr..Rr/rR...rRRr...Rr/rR....rr....Rr/rR....rr....Rr/rR...RrrR...Rr/rR..Rr..rR..Rr/rR.Rr....rR.Rr/rRRr......rRRr/.rRRRRRRRRRRr/..rrrrrrrrrr",
    light: "0,0|yy.yyy..wwww/.y.y...wwwwww/.y.yy.wwwwwwww/.y...ywwwwwwww/yyyyy.wwwwwwww/......wwwwwwww/......ywwwwwwy/.......ywwwwy/........ywwy/........ywwy/.........gg/.........lg/.........gg/.........lg",
    fan: "9,0|......aa.a/...a.abcab.a./..abcabcabcab/.acbabcbacbaca/.babcacbabcabab/aacb.bab.babcab/b.a...a...a..b", cactusflower: "6,1|......p/...p..pc..p/p..pc.ccp.pc..p/pc.occpccocc.pc/.pccoccccocccc/..pccocccoccc/...ctcoctcct/....gttttg"
  };
  return { S: S, rows: rows, lump: lump, tones: tones, ink: ink, plus: plus, all: all, round: round, PILE: PILE, ROUND: ROUND, STICK: STICK, STUFF: STUFF, hex: hex, rgb: rgb, mix: mix };
})();
