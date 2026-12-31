// Test host for a copied World package. The plugin, pairing, MCP calls and Lua VM are real.
import {existsSync, mkdirSync, readFileSync, statSync, watch, writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
import {isDeepStrictEqual} from 'node:util';

// Only locally authored assertions and recognized result codes may enter the bridge log.
class TrialFailure extends Error {}
function check(ok, reason) {
  if (!ok) throw new TrialFailure(reason);
}
function reason(value) {
  return ['busy','studio_changed','studio_closed','studio_unsupported','unpaired','companion_offline',
    'invalid_request','desktop_request_required','request_changed','native_pairing_required','tool_failed',
    'interrupted','invalid_receipt','connection_failed','out_of_reach'].includes(value) ? value : 'unknown';
}
function receipt(output) {
  const code = output.trim().match(/^returned: (ok|stale|invalid_art|invalid_note|check_json|field\.shore)$/);
  return code?.[1] ?? 'unexpected_receipt';
}
const local = 'config/numen/mcp_server.json';
const scenario = readFileSync('scenario.txt', 'utf8').trim();
check(process.argv[2] && ['starsworldshore','starslensworld'].includes(scenario) &&
  existsSync('mods/ourscraft-trial.jar') && !existsSync(local) && !existsSync('saves'), 'fresh isolated trial required');
const pkg = pathToFileURL(resolve(process.argv[2]) + '/');
const {default: world} = await import(new URL('src/index.js', pkg));
const {readMineAiFile} = await import(new URL('webui/client.js', pkg));
const mark = name => writeFileSync('starsworld.' + name, '', {flag:'wx'});
let phase = 'setup';
function waitFor(name) {
  phase = name;
  return new Promise((resolve, reject) => {
    const watcher = watch('.', inspect);
    const timeout = setTimeout(() => finish(false), 180000);
    function finish(ok) {
      clearTimeout(timeout);
      watcher.close();
      if (ok) resolve(); else reject(new TrialFailure('trial ended or timed out'));
    }
    function inspect() {
      if (existsSync('starsworld.end')) finish(false);
      else if (existsSync('starsworld.' + name)) finish(true);
    }
    inspect();
  });
}

const botDir = resolve('starsworld-host');
mkdirSync(botDir);
const events = [];
const store = {
  latestCursor: () => events.length,
  get: cursor => events[cursor - 1],
  range: ({fromCursor=1,toCursor=Infinity,source,origin,limit=Infinity}={}) =>
    events.filter(e => e.cursor >= fromCursor && e.cursor <= toCursor && (!source || source === e.source)
      && (!origin || origin === e.origin)).slice(0, limit)
};
const instance = world.create({cfg:{enabled:true}, botDir});
const ui = instance.webUi('zh');
const invoke = (method, ...args) => ui.invoke('game-connection', method, args);
const panel = () => ui.invoke('time-shore', 'scroll', []);

async function pair(select) {
  const connection = await readMineAiFile({name:'mcp_server.json', size:statSync(local).size,
    text:async () => readFileSync(local, 'utf8')});
  const roster = await invoke('discover', ...connection);
  const matches = roster.companions.filter(select);
  check(matches.length === 1, 'unexpected trial roster');
  check((await invoke('pair', matches[0].id)).access === 'read_only', 'pairing');
  check((await panel()).reason === 'studio_closed', 'pairing alone enabled scroll');
  return matches[0].id;
}

function begin(text='把我们的初遇画在海边吧。') {
  // Scripted chat input to the same run-phase hooks as check-star-studio.mjs. No model or live host.
  events.push({source:'desktop-pet', type:'desktop-pet.message', origin:'external', contextDelivery:'deliver',
    ts:new Date().toISOString(), cursor:events.length + 1, meta:{via:'chat', text}});
  instance.onRunPhase({state:'delivering'});
  instance.onRunPhase({state:'thinking', round:1});
}
async function run(name, args) {
  const tool = instance.tools().find(t => t.name === name);
  const reply = await tool.handler(args);
  const result = JSON.parse(reply.text);
  check(!reply.failed && result.status === 'ran', name + ' ' + reason(result.reason));
  return result;
}
const lua = async code => (await run('craftai_lua', {code})).output;
async function paint(label, args, expected) {
  phase = label + ':craftai_paint';
  const code = receipt((await run('craftai_paint', args)).output);
  check(code === expected, 'expected ' + expected + ', received ' + code);
}

async function snapshot(label, expected) {
  phase = label + ':scroll';
  const {scene} = await run('craftai_scroll', {});
  phase = label + ':panel';
  const shown = await panel();
  check(shown.scene, 'World panel ' + reason(shown.reason));
  check(isDeepStrictEqual(scene, shown.scene), 'panel and scroll disagree');
  check(scene.theme === (['blank-b', 'boat'].includes(label) ? 'reef' : 'shore'), 'theme leaked across companions');
  for (const kind of ['village', 'log']) {
    check(scene.memories.some(m => m.id === 'first:' + kind && m.kind === kind), 'missing personal footprint ' + kind);
  }
  const memory = scene.memories.find(m => m.kind === 'meet');
  check(memory && isDeepStrictEqual(memory.art ?? null, expected), 'wrong painting in scroll');
  writeFileSync('starsworld.' + label + '.json', JSON.stringify(scene), {flag:'wx'});
  mark(label);
  await waitFor(label + '-seen');
  console.log('PASS ' + label + ': craftai_scroll, World panel and game screen agree');
  return {identity:scene.identity, id:memory.id};
}

function moduleSource(key, art) {
  // MineAI requires both a leading module description and documentation on exported methods.
  const payload = JSON.stringify({...key, ...art});
  return [
    '-- Illustrate our first meeting on the shore.',
    'local M = {}',
    '---Paint this revision.',
    'function M.draw()',
    '  return workshop.studio.paint(' + JSON.stringify(payload) + ')',
    'end',
    'return M'
  ].join('\n');
}

async function revise(key, label, art) {
  phase = label + ':numen.module.save';
  const body = moduleSource(key, art);
  const saved = receipt(await lua('return numen.module.save([[' + body + ']], {name="field.shore"}).name'));
  check(saved === 'field.shore', 'save returned ' + saved);
  console.log('PASS ' + phase + ' field.shore');
  phase = label + ':field.shore.draw';
  const painted = receipt(await lua('return field.shore.draw()'));
  check(painted === 'ok', 'paint returned ' + painted);
  console.log('PASS ' + phase + ' ok');
  check(isDeepStrictEqual(await snapshot(label, art), key), 'Lua changed cover or id');
}

async function blocked(label) {
  phase = label + ':scope';
  const denied = await panel();
  check(!denied.scene && ['studio_closed','studio_changed','unpaired','companion_offline'].includes(denied.reason),
    'unexpected scope after ' + label + ': ' + reason(denied.reason));
  console.log('PASS ' + label + ': old World read denied (' + denied.reason + ')');
  instance.onTurnEnded();
  await invoke('forget');
}

const first = {title:'初遇', story:'桅杆上，第一面旗迎着风。', rows:['0....','0000.','01110','0000.','0....'], colors:['#FE7242','#FFF8AD']};
const star = {title:'潮汐星', story:'天还没黑，我先画一颗星。', rows:['..0..','.010.','01110','.010.','..0..'], colors:['#FEAE0E','#FFFF84']};
const fish = {title:'逆潮的小鱼', story:'风从右岸来，我往你那边游。', rows:['.0...0','00100.','00000.','.0...0'], colors:['#32F8C2','#17409E']};
const second = {title:'芦苇舟', story:'这一叶小舟，留在另一本手账。', rows:['..0..','..00.','..000','11111','.111.'], colors:['#FC5B8D','#9E29BF']};

async function cameraTrial() {
  await waitFor('open');
  const ask = async (mode, framing, state) => {
    phase = mode + '/' + framing + ': ' + state;
    const result = await run('craftai_camera',{mode,framing});
    check(result.output.trim() === 'returned: ' + state, 'unexpected camera receipt');
  };
  const next = () => { instance.onTurnEnded(); begin('相机联测：只表达拍摄意图'); };
  begin('邀请我合影');
  await ask('invite','auto','offered');
  mark('decline');
  await waitFor('declined');
  await ask('invite','auto','cancelled');
  next();
  for (let i=0;i<10;i++) await ask('invite','front','offered');
  mark('accepted-offer');
  await waitFor('saved');
  await ask('invite','front','saved');
  const photos=async()=> (await panel()).scene.memories.filter(m=>m.kind==='photo');
  check((await photos()).length===1,'duplicate invitations');
  console.log('PASS refused, ten requests, one approved portrait');
  next();
  const original = (await panel()).scene;
  const first = original.memories.find(m=>m.kind==='photo');
  const note = '第一次合影，记得留着这一张。';
  const wrote = await run('craftai_inscribe',{identity:original.identity,id:first.id,note});
  check(receipt(wrote.output)==='ok','inscription receipt');
  check((await photos()).find(m=>m.id===first.id)?.note===note,'missing note before retake');
  console.log('PASS original portrait signed before retake');
  next();
  await ask('candid','auto','off');
  mark('auto-off');
  for (const framing of ['side','wide']) {
    await waitFor(framing);
    next();
    await ask('candid',framing,'accepted');
    const target=framing==='side'?2:3;
    for(let i=0;i<50 && (await photos()).length<target;i++) await new Promise(resolve=>setTimeout(resolve,150));
    await ask('candid',framing,'saved');
    check((await photos()).length===target,'missing candid');
    mark(framing+'-saved');
  }
  await waitFor('another');
  next();
  await ask('invite','auto','offered');
  mark('revoke-offer');
  await waitFor('moved');
  await ask('invite','auto','cancelled');
  next();
  await ask('invite','auto','offered');
  mark('pending');
  await waitFor('closed');
  await blocked('journal revocation');
  console.log('PASS camera consent, auto off, side/wide, movement, revoke');
  mark('done');
}

try {
  await waitFor('ready');
  await instance.start({store});
  const companion = await pair(() => true);
  mark('paired');
  if (scenario === 'starslensworld') await cameraTrial();
  else {
  await waitFor('open-a');
  begin();
  const a = await snapshot('blank', null);
  phase = 'independent inscription';
  const before = (await panel()).scene.memories.find(m => m.id === a.id);
  check(!before.note && !before.art, 'new pages must not invent companion notes');
  const text = '联测手记：相遇这一页，先留给我们。';
  const inscribe = async args => receipt((await run('craftai_inscribe',args)).output);
  check(await inscribe({...a, note:text}) === 'ok', 'missing inscription receipt');
  const after = (await run('craftai_scroll',{})).scene.memories.find(m => m.id === a.id);
  check(isDeepStrictEqual(after, {...before, note:text}), 'note changed an original receipt');
  const invalid = JSON.stringify({...a,note:' '});
  check(receipt(await lua('return workshop.studio.inscribe([=[' + invalid + ']=])')) === 'invalid_note',
    'blank inscription should fail');
  console.log('PASS craftai_inscribe: read back standalone note; receipt unchanged, blank denied');
  phase = 'pixelbolt:write';
  const recipe = {version:1, name:'Tide', width:3, height:3, palette:{Y:'#FFD780',R:'#F44827'},
    symbols:{spark:['.Y.','YYY','.Y.']}, frames:[
      {name:'gold',duration:300,layers:[{name:'light',ops:[{op:'stamp',symbol:'spark',x:0,y:0}]}]},
      {name:'red',duration:300,layers:[{name:'light',ops:[{op:'pixel',x:1,y:1,color:'R'}]}]}
    ]};
  const invokeRecipe = obj => lua('return workshop.studio.pixelbolt([=[' + JSON.stringify(obj) + ']=])');
  check(receipt(await invokeRecipe({...a,title:'潮星',story:'这一点金光留给你。',recipe})) === 'ok', 'recipe write');
  phase = 'pixelbolt:read';
  check(isDeepStrictEqual(JSON.parse((await invokeRecipe(a)).trim().slice(10)),recipe), 'recipe roundtrip');
  const project = (await panel()).scene;
  writeFileSync('starsworld.pixelbolt.json', JSON.stringify(project), {flag:'wx'});
  const poster = project.memories.find(m=>m.id===a.id).art;
  check(poster.title === '潮星' && poster.animation?.frames.length === 2 && !poster.recipe && poster.rows.length === 3, 'World animation and v1 still');
  console.log('PASS Pixelbolt Lua round-trip, World animation and v1 poster');
  const blink = {version:1,name:'Blink',width:1,height:1,frames:[
    {name:'a'},{name:'b'},{name:'c',ops:[{op:'pixel',color:'#FF0000'}]}
  ]};
  check(receipt(await invokeRecipe({...a,title:'晚灯',story:'只亮一瞬。',recipe:blink})) === 'ok','100 ms recipe');
  const scene = (await panel()).scene;
  const art = scene.memories.find(m=>m.id===a.id).art;
  check(art.rows[0]==='0' && art.colors[0]==='#FF0000','nonempty poster');
  check(isDeepStrictEqual(art.animation.frames.map(f=>[f.duration,f.rows[0]]),
    [[100,'.'],[100,'.'],[100,'0']]),'transparent timing');
  writeFileSync('starsworld.blink.json', JSON.stringify(scene), {flag:'wx'});
  await paint('flag', {...a, ...first}, 'ok');
  await snapshot('flag', first);
  await revise(a, 'star', star);
  await revise(a, 'fish', fish);
  await waitFor('switch');
  await blocked('companion switch');
  await pair(c => c.id !== companion);
  mark('paired-b');
  await waitFor('open-b');
  begin();
  const b = await snapshot('blank-b', null);
  check(receipt(await invokeRecipe(a)) === 'stale', 'old companion recipe read');
  check(a.identity !== b.identity && a.id === b.id, 'same meet id must use separate covers');
  check(await inscribe({...a,note:text}) === 'stale', 'old companion inscription accepted');
  await paint('previous-cover', {...a, ...first}, 'stale');
  await paint('boat', {...b, ...second}, 'ok');
  await snapshot('boat', second);
  await waitFor('nether');
  await blocked('dimension switch');
  mark('away');
  await waitFor('back');
  await pair(c => c.id === companion);
  mark('paired-again');
  await waitFor('open-again');
  begin();
  check(isDeepStrictEqual(await snapshot('return', fish), a), 'first cover changed');
  const restored = JSON.parse(readFileSync('starsworld.return.json','utf8')).memories.find(m => m.id === a.id);
  check(restored.note === text && restored.story === before.story && restored.art?.title === fish.title,
    'note lost after repaint, switch or dimension transfer');
  console.log('PASS note survives art updates, companion switch and dimension transfer');
  await waitFor('closed');
  await blocked('journal revocation');
  mark('done');
  }
} catch (error) {
  // Avoid recording raw Lua, paths to pairing files, or arbitrary transport payloads.
  const frame = error.stack?.split('\n').find(line => line.includes('check-shore.mjs:') && !line.includes('at check ('));
  const detail = error instanceof TrialFailure ? error.message : 'unexpected exception';
  console.error('FAIL shore bridge', phase, detail, frame?.match(/mjs:\d+:\d+/)?.[0]);
  mark('failed');
  process.exitCode = 1;
} finally {
  await instance.stop();
}
