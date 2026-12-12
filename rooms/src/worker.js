// Glim 대화방 서버 (Cloudflare Workers + D1).
//
//   POST /agent/sse      안경의 기본 어시스턴트가 부르는 곳(사용자 지정 에이전트 규격)
//   POST /mcp/<열쇠>     다른 대화 서비스가 이 방들을 읽고 쓰는 곳(MCP)
//   /api/*               휴대폰 화면이 쓰는 곳
//   GET  /               휴대폰 화면
//
// 방과 맥락의 규칙은 core.js 에, 모델과 주고받는 일은 model.js 에, 저장은 store.js 에 있습니다.

import ui from './ui.html';
import * as C from './core.js';
import * as M from './model.js';
import * as L from './look.js';
import * as B from './inbox.js';
import { Store, TRASH_DAYS } from './store.js';

const enc = new TextEncoder();
const DAY = 86400000;
const PREFS = { length: 'normal', route: 'off', keepDays: 0, tz: 'Asia/Seoul', voice: 'nova', pairLock: false };
const INBOX = '받은 글';

const json = (data, status = 200, headers = {}) =>
  new Response(JSON.stringify(data), { status, headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', ...headers } });
const bad = (status, error) => json({ error }, status);

async function sha(text) {
  const d = await crypto.subtle.digest('SHA-256', enc.encode(text));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, '0')).join('');
}
function mint(prefix) {
  const a = new Uint8Array(32);
  crypto.getRandomValues(a);
  return prefix + '_' + btoa(String.fromCharCode(...a)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function cookie(req, name) {
  for (const part of (req.headers.get('cookie') || '').split(';')) {
    const i = part.indexOf('=');
    if (i > 0 && part.slice(0, i).trim() === name) return part.slice(i + 1).trim();
  }
  return '';
}
const setCookie = (token, age = 400 * 86400) => `glim=${token}; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=${age}`;
const bearer = (req) => (req.headers.get('authorization') || '').replace(/^Bearer\s+/i, '').trim();

async function prefsOf(store) {
  const saved = await store.getJson('prefs', {});
  // 예전 기본값(쉬었다 말하면 방을 저절로 고르기)은 방이 너무 늘어서, 직접 고른 적이 없으면 '한 방에서 계속'으로 둡니다.
  if (saved.route && !saved.routeChosen) delete saved.route;
  return { ...PREFS, ...saved };
}

/** 기본 대화 방. 없으면 만듭니다(맨 위에 고정). */
async function mainRoom(store, now = Date.now()) {
  const rooms = await store.rooms();
  const m = rooms.find((r) => r.title === C.MAIN);
  if (m) return m;
  const r = await store.roomCreate(C.MAIN, 0, now);
  await store.roomPatch(r.id, { pinned: 1 });
  return await store.room(r.id);
}

/** 모델 설정. 배포할 때 넣은 비밀값이 있으면 그것이 먼저입니다. */
async function modelOf(store, env) {
  const saved = await store.getJson('model', {});
  const conf = {
    url: env.MODEL_URL || saved.url || '', model: env.MODEL_NAME || saved.model || '', key: env.MODEL_KEY || saved.key || '',
    fast: saved.fast || '', kind: saved.kind || '', cfId: saved.cfId || '', cfSecret: saved.cfSecret || '',
  };
  return conf.url && conf.model ? conf : null;
}
const fastOf = (conf) => ({ ...conf, model: conf.fast || conf.model });

function tokensFor(style, length) {
  if (style !== 'lens') return 1400;
  return length === 'short' ? 180 : length === 'long' ? 1000 : 440;
}

/** 안경이 준 사진 주소를 모델이 받을 수 있는 꼴로. 주소를 못 읽는 서버에는 내려받아 넣어 줍니다. */
async function pictures(conf, urls) {
  const out = [];
  let direct = M.kindOf(conf) === 'anthropic';
  try { direct = direct || /(^|\.)openai\.com$/.test(new URL(conf.url).host); } catch { /* 주소가 이상하면 내려받는 쪽으로 */ }
  // 영상으로 묻기는 1초마다 찍은 여러 장을 한 번에 보냅니다(최대 8장).
  for (const url of urls.slice(0, 8)) {
    if (url.startsWith('data:') || direct) { out.push({ url }); continue; }
    try {
      const res = await fetch(url);
      if (!res.ok) continue;
      const buf = new Uint8Array(await res.arrayBuffer());
      if (buf.length > 3 * 1024 * 1024) continue;
      let bin = '';
      for (let i = 0; i < buf.length; i += 0x8000) bin += String.fromCharCode(...buf.subarray(i, i + 0x8000));
      out.push({ url: `data:${(res.headers.get('content-type') || 'image/jpeg').split(';')[0]};base64,${btoa(bin)}` });
    } catch { /* 사진 없이 답합니다 */ }
  }
  return out;
}

// ───────────────────────── 말 명령

async function curOf(store, user) { return await store.getJson('cur:' + user, { room: '', at: 0, prev: '' }); }
async function enter(store, user, cur, room, now) {
  const next = { room: room.id, at: now, prev: cur.room && cur.room !== room.id ? cur.room : (cur.prev || '') };
  await store.setJson('cur:' + user, next);
  return next;
}

function recap(room) {
  const s = C.squash(room.summary || '');
  if (!s) return '';
  const first = s.split(/(?<=[.!?。])\s+/)[0];
  return ' 지난번까지: ' + C.clip(first, 90);
}

/** @returns 말로 돌려줄 글. 명령이 아닌 것으로 밝혀지면 null. */
async function obey(cmd, store, user, cur, now) {
  if (cmd.kind === 'memo') {
    await store.set('memo', C.memoAdd(await store.get('memo'), cmd.text, now));
    return '기억해 두었습니다. ' + C.clip(cmd.text, 60);
  }
  if (cmd.kind === 'list') {
    const rooms = await store.rooms();
    if (!rooms.length) return '아직 방이 없습니다. 말을 걸면 첫 방이 생깁니다.';
    const names = rooms.slice(0, 6).map((r) => r.title).join(', ');
    return `방이 ${rooms.length}개 있습니다. ${names}${rooms.length > 6 ? ' 그리고 더 있습니다.' : '.'}`;
  }
  if (cmd.kind === 'where') {
    const r = await store.room(cur.room);
    return r ? `지금은 ${r.title} 방입니다.` : '아직 들어와 있는 방이 없습니다.';
  }
  if (cmd.kind === 'new') {
    const room = await store.roomCreate(cmd.title ? C.clip(cmd.title, 30) : '새 방', cmd.title ? 0 : 1, now);
    await enter(store, user, cur, room, now);
    return cmd.title ? `${room.title} 방을 열었습니다. 말씀하세요.` : '새 방을 열었습니다. 말씀하세요.';
  }
  if (cmd.kind === 'main') {
    const r = await mainRoom(store, now);
    await enter(store, user, cur, r, now);
    return `${r.title} 방입니다.${recap(r)}`;
  }
  if (cmd.kind === 'back') {
    const r = await store.room(cur.prev);
    if (!r) return '돌아갈 방이 없습니다.';
    await enter(store, user, cur, r, now);
    return `${r.title} 방입니다.${recap(r)}`;
  }
  if (cmd.kind === 'rename') {
    const r = await store.room(cur.room);
    if (!r) return '이름을 바꿀 방이 없습니다. 먼저 말을 걸어 방을 여세요.';
    await store.roomPatch(r.id, { title: C.clip(cmd.title, 30), auto_title: 0 });
    return `방 이름을 ${C.clip(cmd.title, 30)}로 바꿨습니다.`;
  }
  if (cmd.kind === 'switch') {
    const rooms = await store.rooms();
    let r = C.matchRoom(cmd.name, rooms);
    if (r) { await enter(store, user, cur, r, now); return `${r.title} 방입니다.${recap(r)}`; }
    if (!cmd.strong) return null;
    r = await store.roomCreate(C.clip(cmd.name, 30), 0, now);
    await enter(store, user, cur, r, now);
    return `${r.title} 방이 없어서 새로 열었습니다. 말씀하세요.`;
  }
  if (cmd.kind === 'move') {
    const from = await store.room(cur.room);
    if (!from) return '옮길 대화가 없습니다.';
    const last = (await store.turnsPage(from.id, 0, 2));
    if (!last.length) return '옮길 대화가 없습니다.';
    const rooms = await store.rooms();
    let to = C.matchRoom(cmd.name, rooms.filter((x) => x.id !== from.id));
    if (!to) to = await store.roomCreate(C.clip(cmd.name, 30), 0, now);
    // 마지막 물음과 답 한 쌍만 옮깁니다.
    const pair = last.length === 2 && last[0].role === 'user' ? last : last.slice(-1);
    await store.turnsMove(pair.map((t) => t.id), to.id, now);
    await enter(store, user, cur, to, now);
    return `방금 대화를 ${to.title} 방으로 옮겼습니다. 여기서 이어 가세요.`;
  }
  return null;
}

// ───────────────────────── 묻고 답하기

/**
 * 안경과 휴대폰이 함께 쓰는 길.
 * @param o.send (글, 끝인가) — 조각을 내보냅니다.
 * @param o.photo 안경에게 사진을 부탁하는 길. 없으면 부탁하지 않습니다.
 * @param o.room 휴대폰에서는 방을 정해서 옵니다. 안경에서는 지금 방이나 고른 방으로 갑니다.
 */
async function talk(o) {
  const { store, env, ask, user } = o;
  const now = Date.now();
  // 안경 쪽이 같은 말을 다시 보내올 때가 있습니다(끊겼다 이어질 때). 그때는 아까의 답을 그대로 돌려주고 새로 적지 않습니다.
  const mid = !o.room && ask.messageId ? 'mid:' + user : '';
  const done = async (said) => { if (mid) await store.setJson(mid, { id: ask.messageId, said, at: Date.now() }); };
  const say = async (text) => { await done(text); await o.send(text, false); await o.send('', true); };
  if (mid) {
    const was = await store.getJson(mid, null);
    if (was && was.id === ask.messageId && now - was.at < 120000 && was.said) { await o.send(was.said, false); await o.send('', true); return; }
  }
  let text = C.clip(ask.text, 4000);
  const urls = ask.images || [];
  const cur = o.room ? { room: o.room.id, at: now, prev: '' } : await curOf(store, user);

  if (!o.room) {
    if (urls.length && !text) {
      const p = await store.getJson('pend:' + user, null);
      if (p && now - p.at < C.LIMITS.pendingMs) text = p.text;
      await store.del('pend:' + user);
    }
    if (!urls.length) {
      const cmd = C.command(text);
      if (cmd) { const said = await obey(cmd, store, user, cur, now); if (said !== null) return say(said); }
      if (o.photo && C.wantsPhoto(text)) { await store.setJson('pend:' + user, { text, at: now }); return o.photo(); }
    }
  }

  const conf = await modelOf(store, env);
  if (!conf) return say('아직 모델이 연결되지 않았습니다. 휴대폰에서 대화방 화면을 열어 설정에 모델을 넣어 주세요.');
  const prefs = await prefsOf(store);

  // 어느 방 이야기인가
  let room = o.room || await store.room(cur.room);
  let lead = '';
  if (!o.room && C.needsRoute({ current: room, lastAt: cur.at, now, mode: prefs.route })) {
    const rooms = (await store.rooms()).filter((r) => r.title !== INBOX);
    let pick = null;
    if (rooms.length && prefs.route !== 'off') {
      try {
        const p = C.routePrompt(rooms, text || '사진을 보고 묻는 말');
        const reply = await M.ask(fastOf(conf), { system: p.system, messages: [{ role: 'user', content: p.user }], maxTokens: 40, timeoutMs: 15000 });
        pick = C.routeParse(reply, rooms, text);
      } catch { pick = room ? { room } : null; }
    }
    const before = room ? room.id : '';
    if (pick && pick.room) room = pick.room;
    else if (pick && pick.fresh) room = await store.roomCreate(pick.fresh, 0, now);
    else if (!room) room = prefs.route === 'off' ? await mainRoom(store, now) : await store.roomCreate(C.titleFrom(text), 1, now);
    if (before && room.id !== before) lead = (pick && pick.fresh) ? `새 방 ${room.title}에서 시작합니다. ` : `${room.title} 방에서 이어 갑니다. `;
  }

  const turns = await store.turnsAfter(room.id, room.summed || 0, 80);
  // 방을 넘어 기억합니다: 다른 방들의 이름과, 물음의 낱말로 찾은 말.
  const all = (await store.rooms()).filter((r) => r.title !== INBOX || r.id === room.id);
  const kws = C.keywords(text);
  let recall = '';
  if (kws.length) {
    const rows = [];
    for (const k of kws.slice(0, 4)) rows.push(...(await store.search(k, 30)).turns);
    recall = C.recallPick(rows, kws, { room: room.id, summed: room.summed || 0 });
  }
  const c = C.context({
    others: C.roomIndex(all, room.id), recall,
    memo: await store.get('memo'), room, turns, ask: text, images: await pictures(conf, urls),
    style: o.style, length: prefs.length, now, tz: prefs.tz, meta: ask.meta,
  });

  // 물음은 답을 기다리기 전에 먼저 적어 둡니다. 모델이 답하지 못해도, 도중에 끊겨도 한 말은 남습니다.
  // 같은 말을 다시 보내온 것이면(답이 오다 끊겨서) 물음을 또 적지 않고 아까 적은 것을 씁니다.
  let qid = 0;
  if (mid) {
    const was = await store.getJson(mid, null);
    if (was && was.id === ask.messageId && was.q && !was.said && now - was.at < 120000) {
      const r0 = await store.room(was.room);
      if (r0) { room = r0; qid = was.q; }
    }
  }
  if (!qid) qid = await store.turnAdd(room.id, 'user', text || '(사진을 보고)', o.via, now, urls.length ? 1 : 0);
  if (mid) await store.setJson(mid, { id: ask.messageId, q: qid, room: room.id, at: now });
  const here = o.room ? null : await enter(store, user, cur, room, now);

  const plainer = new C.Plain();
  let queue = Promise.resolve(), started = false;
  const out = (s) => { if (!s) return; const t = started ? s : lead + s; started = true; queue = queue.then(() => o.send(t, false)); };
  let got = '';
  let answer;
  try {
    answer = await M.ask(conf, { ...c, maxTokens: tokensFor(o.style, prefs.length) }, (d) => { got += d; out(o.style === 'lens' ? plainer.push(d) : d); });
  } catch (e) {
    // 답이 흘러오다 끊겼으면 받은 데까지는 적어 둡니다.
    if (got.trim().length >= 20) await store.turnAdd(room.id, 'agent', (o.style === 'lens' ? C.plain(got) : got.trim()) + ' …(끊김)', o.via, Date.now(), 0);
    o.ctx.waitUntil(store.mirror().catch(() => {}));
    throw e;
  }
  if (o.style === 'lens') out(plainer.end());
  await queue;
  const said = (o.style === 'lens' ? C.plain(answer) : answer.trim()) || '답을 받지 못했습니다.';
  if (!started) await o.send(lead + said, false);

  const aid = await store.turnAdd(room.id, 'agent', said, o.via, Date.now(), 0);
  if (here) await store.setJson('cur:' + user, { ...here, at: Date.now() });
  await done(lead + said);
  await o.send('', true, { room: room.id, ask: qid, answer: aid });

  o.ctx.waitUntil(after(store, conf, prefs, room.id, text, said).catch(() => {}));
}

/** 답을 보낸 뒤에 하는 일: 방 제목 짓기, 요약에 접어 넣기, 오래된 것 치우기. */
async function after(store, conf, prefs, roomId, ask, answer) {
  let room = await store.room(roomId);
  if (!room) return;
  if (room.auto_title) {
    try {
      const p = C.titlePrompt(ask, answer);
      const t = C.cleanTitle(await M.ask(fastOf(conf), { system: p.system, messages: [{ role: 'user', content: p.user }], maxTokens: 30, timeoutMs: 15000 }));
      if (t) await store.roomPatch(roomId, { title: t, auto_title: 0 });
    } catch { await store.roomPatch(roomId, { auto_title: 0 }); }
  }
  const plan = C.sumPlan(await store.turnsAfter(roomId, room.summed || 0, 200));
  if (plan) {
    const p = C.sumPrompt(room.summary, plan.text, room.title);
    // 요약은 보내는 글을 줄일 뿐입니다. 접힌 말도 저장소에는 그대로 남습니다.
    try {
      const s = C.plain(await M.ask(fastOf(conf), { system: p.system, messages: [{ role: 'user', content: p.user }], maxTokens: 500, timeoutMs: 30000 }));
      if (s) await store.roomPatch(roomId, { summary: C.clip(s, C.LIMITS.summaryChars), summed: plan.upto });
    } catch { /* 다음 물음 뒤에 다시 해 봅니다 */ }
  }
  await store.mirror().catch(() => {});
  await tidy(store, prefs);
}

/** 하루에 한 번: 보관 기간이 지난 말은 휴지통으로, 휴지통에서 오래된 것은 정말 지웁니다. */
async function tidy(store, prefs) {
  const today = new Date().toISOString().slice(0, 10);
  if (await store.get('purged') === today) return;
  if (prefs.keepDays > 0) await store.purge(Date.now() - prefs.keepDays * DAY);
  await store.reap(Date.now() - TRASH_DAYS * DAY);
  await store.set('purged', today);
}

const SSE = { 'content-type': 'text/event-stream; charset=utf-8', 'cache-control': 'no-cache, no-transform', connection: 'keep-alive', 'x-accel-buffering': 'no' };

/** 글을 흘려보내는 응답을 만들고, 일은 뒤에서 합니다. 조용한 동안에는 살아 있다는 표시를 보냅니다. */
function streaming(ctx, work, onError) {
  const { readable, writable } = new TransformStream();
  const w = writable.getWriter();
  let closed = false;
  const write = (s) => (closed ? Promise.resolve() : w.write(enc.encode(s)).catch(() => { closed = true; }));
  const beat = setInterval(() => { write(': keepalive\n\n'); }, 9000);
  ctx.waitUntil((async () => {
    try { await write(': ok\n\n'); await work(write); }
    catch (e) { try { await onError(write, e); } catch { /* 받는 쪽이 이미 떠났습니다 */ } }
    finally { clearInterval(beat); closed = true; try { await w.close(); } catch { /* 이미 닫혔습니다 */ } }
  })());
  return new Response(readable, { headers: SSE });
}

const sorry = (e) => (e instanceof M.ModelError ? e.message : '지금은 답하지 못했습니다. 잠시 뒤에 다시 말해 주세요.');

// ───────────────────────── 안경이 부르는 곳

async function agent(req, env, ctx, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  let body = null;
  try { body = await req.json(); } catch { return bad(400, '읽을 수 없는 글입니다'); }
  const ask = C.readAsk(body);
  if (!ask.text && !ask.images.length) return bad(400, '빈 말입니다');
  ctx.waitUntil(store.keyTouch(key));
  // Glim 의 안경 앱이 부를 때는 끝 조각에 지금 방 이름을 덧붙여 줍니다. 렌즈 위에 보여 주려고.
  const rich = req.headers.get('x-glim-client') === 'aiui';
  return streaming(ctx, (write) => talk({
    store, env, ctx, ask, user: ask.user, via: '안경', style: 'lens',
    send: async (text, fin) => {
      let extra;
      if (fin && rich) { const cur = await curOf(store, ask.user); const r = await store.room(cur.room); extra = { glim: { room: r ? r.title : '' } }; }
      return write(C.answerFrame(ask, text, fin, extra));
    },
    photo: () => write(C.photoFrames(ask)),
  }), (write, e) => write(C.answerFrame(ask, sorry(e), false) + C.answerFrame(ask, '', true)));
}

// ───────────────────────── 안경 앱이 보는 것: 방 목록과 지금 방의 최근 대화
//
// 안경 앱은 휴대폰 화면처럼 들어올 수 없으므로, 안경 열쇠로 읽기만 하는 두 곳을 둡니다.
// 방 바꾸기는 따로 두지 않고 "○○ 방으로"라는 말을 보내 같은 길로 합니다.

async function lensView(req, store, url) {
  if (req.method !== 'GET') return bad(405, 'GET 으로만 받습니다');
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  const user = String(url.searchParams.get('user') || 'me').slice(0, 80) || 'me';
  const cur = await curOf(store, user);
  if (url.pathname === '/agent/rooms') {
    const rooms = (await store.rooms()).slice(0, 30).map((r) => ({ id: r.id, title: r.title, n: r.n, updated: r.updated, pinned: r.pinned }));
    return json({ rooms, current: cur.room || '' });
  }
  const room = await store.room(cur.room);
  if (!room) return json({ room: null, turns: [] });
  const turns = (await store.turnsPage(room.id, 0, 8)).map((t) => ({ role: t.role, text: C.clip(t.text, 400), at: t.at }));
  return json({ room: { id: room.id, title: room.title, summary: C.clip(room.summary || '', 300) }, turns });
}

// ───────────────────────── 새 판 알림
//
// 안경 앱의 최신 판 번호를 내려받기 자리(GitHub 릴리스)의 파일 이름(glim-room-0.5.0.apk)에서 읽습니다.
// 한 시간에 한 번만 묻고, 닿지 못하면 조용히 넘어갑니다.

const RELEASE_API = 'https://api.github.com/repos/pengveloper/glim/releases/tags/ask-latest';
const ROOM_APK = 'https://github.com/pengveloper/glim/releases/download/ask-latest/glim-room.apk';

async function latest(store, env, now = Date.now()) {
  const c = await store.getJson('latest', { at: 0, room: '' });
  if (now - c.at < 3600000) return c.room;
  let room = c.room;
  try {
    const res = await fetch(env.RELEASE_API || RELEASE_API, { headers: { 'user-agent': 'glim-rooms', accept: 'application/vnd.github+json' } });
    if (res.ok) room = C.verOf(((await res.json()).assets || []).map((a) => a.name)) || room;
  } catch { /* 다음에 다시 묻습니다 */ }
  await store.setJson('latest', { at: now, room });
  return room;
}

// ───────────────────────── 안경이 겪은 문제
//
// 실제 안경에서만 생기는 문제를 알 수 있게, 안경 앱이 멈춤·실패를 짧게 적어 보냅니다.
// 기록(방과 말)과 따로 두고, 마지막 40개만 남깁니다. 휴대폰 설정에서 보고 지울 수 있습니다.

const LOG_MAX = 40;

async function logAdd(store, entry) {
  const list = await store.getJson('glasslog', []);
  list.push(entry);
  while (list.length > LOG_MAX) list.shift();
  await store.setJson('glasslog', list);
}

async function glassLog(req, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  if (Number(req.headers.get('content-length') || 0) > 20000) return bad(413, '기록이 너무 깁니다');
  let b; try { b = await req.json(); } catch { return bad(400, '꼴이 맞지 않습니다'); }
  const items = (Array.isArray(b.items) ? b.items : [b]).slice(0, 10);
  for (const it of items) {
    const kind = ['crash', 'error', 'info'].includes(it.kind) ? it.kind : 'error';
    const text = C.clip(String(it.text || ''), 1500);
    if (!text) continue;
    await logAdd(store, { kind, text, app: C.clip(String(it.app || ''), 40), at: Number(it.at) > 0 ? Math.min(Number(it.at), Date.now()) : Date.now(), dev: key.label || '' });
  }
  await store.keyTouch(key);
  return json({ ok: true });
}

/** 안경의 '연결 점검': 열쇠, 모델, 받아 적기를 한 번에 봅니다. deep=1 이면 모델에 짧게 물어 봅니다. */
async function glassCheck(req, env, store, url) {
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  const conf = await modelOf(store, env);
  const out = {
    ok: true, label: key.label || '',
    model: conf ? { set: true, name: conf.model, kind: M.kindOf(conf) } : { set: false },
    hear: !!conf && M.kindOf(conf) === 'openai',
    say: !!conf && M.kindOf(conf) === 'openai',
    rooms: (await store.rooms()).length,
    latest: await latest(store, env),
  };
  if (conf && url.searchParams.get('deep') === '1') {
    const t0 = Date.now();
    try {
      await M.ask(fastOf(conf), { system: '한 단어로만 답한다.', messages: [{ role: 'user', content: '"네"라고만 답해 줘.' }], maxTokens: 16, timeoutMs: 20000 });
      out.model.ok = true; out.model.ms = Date.now() - t0;
    } catch (e) { out.model.ok = false; out.model.error = sorry(e); }
  }
  return json(out);
}

/**
 * 보면서 번역: 안경 카메라 한 장(data URL)에서 글자를 읽어 옮깁니다. 안경 열쇠로만 받습니다.
 * 사진은 남기지 않습니다.
 */
async function readIt(req, env, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  if (Number(req.headers.get('content-length') || 0) > L.READ_IMG_MAX + 2000) return bad(413, '사진이 너무 큽니다');
  let b = {};
  try { b = await req.json(); } catch { return bad(400, '본문은 {"image": "data:image/jpeg;base64,…"} 꼴이어야 합니다'); }
  const img = String(b.image || '');
  const d = img.match(/^data:(image\/(?:jpeg|png|webp));base64,([A-Za-z0-9+/=]+)$/);
  if (!d) return bad(400, '사진 꼴이 맞지 않습니다');
  if (img.length > L.READ_IMG_MAX) return bad(413, '사진이 너무 큽니다');
  const conf = await modelOf(store, env);
  if (!conf) return bad(400, '휴대폰 대화방 설정에서 모델을 먼저 넣어 주세요');
  const to = ['ko', 'en', 'ja', 'zh'].includes(b.to) ? b.to : 'ko';
  const t0 = Date.now();
  try {
    const text = await M.ask(conf, { system: L.readSystem(to), messages: [{ role: 'user', content: [{ type: 'image', data: d[2], mime: d[1] }, { type: 'text', text: '보이는 글자를 읽어 옮겨 줘.' }] }], maxTokens: 500, timeoutMs: 25000 });
    return json({ lines: L.readLines(text), ms: Date.now() - t0 });
  } catch (e) {
    return bad(e.status === 401 ? 401 : 502, String(e.message || e));
  }
}

/** 소리 번역 열쇠(휴대폰 앱이 씀)로 들어온 요청인지. */
async function liveKey(req, store) {
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  return key && key.kind === 'live' ? key : null;
}

/**
 * 휴대폰 소리 번역: 휴대폰 앱이 몇 초씩 잘라 보낸 소리(wav)를 받아 적고 옮겨, 안경이 볼 수 있게 남깁니다.
 * x-lang: 들리는 말(비우면 알아서), x-to: 옮길 말.
 */
async function liveChunk(req, env, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  if (!(await liveKey(req, store))) return bad(401, '열쇠가 맞지 않거나 시간이 지났습니다. 휴대폰 화면에서 다시 켜 주세요');
  const len = Number(req.headers.get('content-length') || 0);
  if (len > M.HEAR_MAX) return bad(413, '소리 토막이 너무 깁니다');
  const audio = await req.arrayBuffer();
  if (audio.byteLength > M.HEAR_MAX) return bad(413, '소리 토막이 너무 깁니다');
  const state = await store.getJson('live', {});
  const to = ['ko', 'en', 'ja', 'zh'].includes(req.headers.get('x-to')) ? req.headers.get('x-to') : (state.to || 'ko');
  if (audio.byteLength < 100) { await store.setJson('live', { ...state, on: true, at: Date.now(), to }); return json({ text: '', to: '' }); }
  const conf = await modelOf(store, env);
  if (!conf) return bad(400, '휴대폰 대화방 설정에서 모델을 먼저 넣어 주세요');
  try {
    const src = await M.hear(conf, audio, req.headers.get('x-lang') || '');
    if (!L.worth(src)) { await store.setJson('live', { ...state, on: true, at: Date.now(), to }); return json({ text: src, to: '' }); }
    const out = C.clip(String(await M.ask(fastOf(conf), { system: L.liveSystem(to), messages: [{ role: 'user', content: src }], maxTokens: 300, timeoutMs: 15000 })).trim(), 300);
    await store.setJson('live', L.liveAdd({ ...state, to }, { src, to: out }));
    return json({ text: src, to: out });
  } catch (e) {
    return bad(e.status || 502, String(e.message || e));
  }
}

async function liveStop(req, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  if (!(await liveKey(req, store))) return bad(401, '열쇠가 맞지 않습니다');
  const state = await store.getJson('live', {});
  await store.setJson('live', { ...state, on: false, at: Date.now() });
  return json({ ok: true });
}

/** 안경이 소리 번역을 받아 갑니다. ?since= 뒤의 줄만. */
async function liveLens(req, store, url) {
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  return json(L.liveView(await store.getJson('live', {}), Number(url.searchParams.get('since') || 0)));
}

/** 안경 받은 편지함: 부탁 목록 보기, 사진 올리기, 넘기기·확인. */
async function inbox(req, env, store, url) {
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  if (url.pathname === '/agent/inbox') {
    if (req.method !== 'GET') return bad(405, 'GET 으로만 받습니다');
    // 안경 앱이 열려 있는지 휴대폰에서 볼 수 있게, 1분에 한 번만 적어 둡니다.
    const seen = await store.getJson('seen:' + key.id, { at: 0 });
    if (Date.now() - seen.at > 60000) await store.setJson('seen:' + key.id, { at: Date.now(), app: C.clip(String(req.headers.get('x-app') || ''), 40) });
    const jc = await store.getJson('jascode', null);
    const lv = L.liveView(await store.getJson('live', {}));
    return json({ items: await B.waiting(store), latest: await latest(store, env), apk: ROOM_APK, jasynq: !!(jc && Date.now() - jc.at < 5 * 60000), live: lv.on && lv.fresh });
  }
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  const id = url.pathname.slice('/agent/inbox/'.length);
  const act = url.searchParams.get('do');
  let r;
  if (act === 'photo') {
    if (Number(req.headers.get('content-length') || 0) > B.IMG_MAX) return bad(413, '사진이 너무 큽니다');
    r = await B.photo(store, id, await req.arrayBuffer());
  } else if (act === 'video') {
    if (Number(req.headers.get('content-length') || 0) > B.VIDEO_BODY_MAX) return bad(413, '영상이 너무 큽니다');
    let body; try { body = await req.json(); } catch { return bad(400, '영상 꼴이 맞지 않습니다'); }
    r = await B.video(store, id, body);
  } else if (act === 'skip' || act === 'seen') r = await B.close(store, id, act);
  else return bad(400, 'do 는 photo, skip, seen 가운데 하나입니다');
  return r.status === 200 ? json({ ok: true }) : bad(r.status, r.error);
}

/** 안경이 JASYNQ 연결 코드를 받아 갑니다. 5분 안에 한 번만 주고 바로 지웁니다. */
async function jasClaim(req, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  const jc = await store.getJson('jascode', null);
  await store.del('jascode');
  if (!jc || Date.now() - jc.at > 5 * 60000) return bad(404, '기다리는 코드가 없습니다');
  return json({ code: jc.code });
}

/** 안경 앱이 녹음한 말을 받아 적어 돌려줍니다. 안경 열쇠로만 받습니다. */
async function hearIt(req, env, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  const len = Number(req.headers.get('content-length') || 0);
  if (len > M.HEAR_MAX) return bad(413, '녹음이 너무 깁니다. 짧게 나눠 말해 주세요');
  const audio = await req.arrayBuffer();
  if (audio.byteLength > M.HEAR_MAX) return bad(413, '녹음이 너무 깁니다. 짧게 나눠 말해 주세요');
  if (audio.byteLength < 100) return json({ text: '' });
  const conf = await modelOf(store, env);
  if (!conf) return bad(400, '휴대폰 대화방 설정에서 모델을 먼저 넣어 주세요');
  try {
    // x-lang: auto 면 말을 정하지 않고 받아 적습니다(들은 것 묻기: 외국어 영상·노래).
    const lang = req.headers.get('x-lang') || 'ko';
    return json({ text: await M.hear(conf, audio, lang === 'auto' ? '' : lang) });
  } catch (e) {
    return bad(e.status || 502, String(e.message || e));
  }
}

/**
 * 안경에 한국어 목소리가 없을 때: 글을 받아 mp3 로 돌려줍니다. 안경 열쇠로만 받습니다.
 * 같은 글·같은 목소리는 하루 동안 캐시에서 꺼내 줍니다("사진을 부탁했어요" 같은 말이 되풀이됩니다).
 */
async function sayIt(req, env, ctx, store) {
  if (req.method !== 'POST') return bad(405, 'POST 로만 받습니다');
  const token = bearer(req);
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'agent') return bad(401, '열쇠가 맞지 않습니다');
  let b = {};
  try { b = await req.json(); } catch { return bad(400, '본문은 {"text": "…"} 꼴이어야 합니다'); }
  const text = M.sayText(b.text);
  if (!text) return bad(400, '읽을 글이 없습니다');
  const conf = await modelOf(store, env);
  if (!conf) return bad(400, '휴대폰 대화방 설정에서 모델을 먼저 넣어 주세요');
  const voice = M.VOICES.includes(b.voice) ? b.voice : (await prefsOf(store)).voice;
  const cache = typeof caches !== 'undefined' ? caches.default : null;
  const ck = new Request('https://say.cache/' + (await sha(voice + '|' + (conf.say || M.SAY_MODEL) + '|' + text)));
  if (cache) { try { const hit = await cache.match(ck); if (hit) return hit; } catch { /* 캐시가 없어도 됩니다 */ } }
  try {
    const mp3 = await M.say(conf, text, voice);
    const res = new Response(mp3, { headers: { 'content-type': 'audio/mpeg', 'cache-control': 'private, max-age=86400' } });
    if (cache) ctx.waitUntil(cache.put(ck, res.clone()).catch(() => {}));
    return res;
  } catch (e) {
    return bad(e.status || 502, String(e.message || e));
  }
}

// ───────────────────────── 안경 앱 짝짓기
//
// 안경에는 자판이 없습니다. 안경 앱이 여섯 자리 숫자를 띄우고, 주인이 휴대폰 화면에 그 숫자를 넣으면
// 안경 앱이 제 열쇠를 한 번 받아 갑니다. 숫자만 알아서는 열쇠를 받을 수 없습니다(받는 쪽 비밀이 따로 있습니다).

const PAIR_MS = 10 * 60000;

async function pairStart(req, store) {
  const now = Date.now();
  let dev = '';
  try { const b = await req.json(); dev = /^[0-9a-f]{16,64}$/.test(String(b.dev || '')) ? String(b.dev) : ''; } catch { /* 본문 없이 와도 됩니다 */ }
  // 잠금: 이미 이은 적 있는 안경만 다시 잇게 합니다(내 안경만 쓰는 서버).
  if ((await prefsOf(store)).pairLock && !(dev && await store.getJson('dev:' + dev, null))) {
    return bad(403, '이 서버는 잠겨 있어 이미 이은 안경만 받습니다. 휴대폰 이음 › 안경에서 잠금을 풀 수 있습니다.');
  }
  const live = [];
  for (const row of await store.like('pair:')) {
    let p = null;
    try { p = JSON.parse(row.v); } catch { /* 깨진 것은 치웁니다 */ }
    if (!p || p.expires < now) await store.del(row.k); else live.push(p);
  }
  if (live.length >= 20) return bad(429, '짝짓기를 기다리는 안경이 너무 많습니다. 잠시 뒤에 다시 해 주세요.');
  let code = '';
  for (let i = 0; i < 20 && (!code || live.some((p) => p.code === code)); i++) {
    const a = new Uint32Array(1); crypto.getRandomValues(a);
    code = String(100000 + (a[0] % 900000));
  }
  const id = mint('glp').slice(4, 20), poll = mint('glq');
  await store.setJson('pair:' + id, { code, poll: await sha(poll), expires: now + PAIR_MS, key: '', dev });
  return json({ id, code, poll, minutes: PAIR_MS / 60000 });
}

async function pairPoll(req, store, url) {
  const id = url.searchParams.get('id') || '';
  const p = /^[\w-]{8,24}$/.test(id) ? await store.getJson('pair:' + id, null) : null;
  if (!p || p.done || p.expires < Date.now() || p.poll !== await sha(req.headers.get('x-pair') || '')) return json({ state: 'gone' });
  if (!p.key) return json({ state: 'wait' });
  // 열쇠는 안경이 받았다고 알릴 때(/pair/done)까지 몇 번이고 다시 줍니다.
  // 응답이 오는 길에 끊겨도 안경이 열쇠를 잃고 처음부터 다시 잇지 않게 합니다.
  if (!p.got) await store.setJson('pair:' + id, { ...p, got: Date.now() });
  return json({ state: 'ready', key: p.key });
}

/** 안경이 열쇠를 잘 받았다고 알립니다. 그때 열쇠를 지우고, 휴대폰은 '이어졌습니다'를 봅니다. */
async function pairDone(req, store, url) {
  const id = url.searchParams.get('id') || '';
  const p = /^[\w-]{8,24}$/.test(id) ? await store.getJson('pair:' + id, null) : null;
  if (!p || p.poll !== await sha(req.headers.get('x-pair') || '')) return json({ ok: false });
  if (!p.done) await store.setJson('pair:' + id, { ...p, key: '', done: Date.now(), expires: Date.now() + 3 * 60000 });
  return json({ ok: true });
}

/** 휴대폰이 '잇기'를 누른 뒤 지켜보는 진행: 기다림 → 수락 → 안경이 받음 → 끝. */
async function pairState(store, pid) {
  const p = /^[\w-]{8,24}$/.test(String(pid || '')) ? await store.getJson('pair:' + pid, null) : null;
  if (!p) return json({ state: 'gone' });
  if (p.done) return json({ state: 'done' });
  if (p.expires < Date.now()) return json({ state: 'gone' });
  return json({ state: p.got ? 'delivered' : p.key ? 'accepted' : 'waiting' });
}

async function pairAccept(store, code) {
  const want = String(code || '').replace(/\D/g, '');
  if (want.length !== 6) return bad(400, '여섯 자리 숫자를 넣어 주세요.');
  for (const row of await store.like('pair:')) {
    let p = null;
    try { p = JSON.parse(row.v); } catch { continue; }
    if (p.code !== want || p.expires < Date.now() || p.key || p.done) continue;
    const secret = mint('gla');
    const kid = await store.keyAdd('agent', await sha(secret), '안경 앱');
    if (p.dev) {
      // 같은 안경이 다시 이으면 예전 열쇠는 거둡니다(앱을 지우면서 이미 잃어버린 열쇠입니다).
      const was = await store.getJson('dev:' + p.dev, null);
      if (was && was.key && was.key !== kid) await store.keyDelete(was.key);
      await store.setJson('dev:' + p.dev, { key: kid, label: '안경 앱', at: Date.now() });
    }
    await store.setJson(row.k, { ...p, key: secret, expires: Date.now() + 3 * 60000 });
    return json({ ok: true, pid: row.k.slice('pair:'.length) });
  }
  return bad(404, '그 숫자로 기다리는 안경이 없습니다. 안경에 뜬 숫자를 다시 확인해 주세요.');
}

// ───────────────────────── 다른 대화 서비스가 읽고 쓰는 곳 (MCP)

async function findRoom(store, ref) {
  const byId = await store.room(String(ref || ''));
  return byId || C.matchRoom(String(ref || ''), await store.rooms());
}
const stamp = (at, tz) => { try { return new Intl.DateTimeFormat('ko-KR', { timeZone: tz, dateStyle: 'medium', timeStyle: 'short' }).format(new Date(at)); } catch { return new Date(at).toISOString(); } };

/** 그림을 못 받는 곳(ChatGPT 커넥터 등)을 위해, 넣어 둔 모델로 사진을 글로 풀어 둡니다. 실패하면 빈 글. */
async function describeShots(store, env, item, imgs) {
  const conf = await modelOf(store, env);
  if (!conf || !imgs.length) return '';
  const pick = imgs.length <= 6 ? imgs : imgs.filter((_, i) => i % Math.ceil(imgs.length / 6) === 0).slice(0, 6);
  const ask = item.kind === 'video'
    ? `안경으로 ${pick.length}장을 순서대로 찍은 짧은 영상입니다. 부탁: "${item.why}". ${item.said ? `찍는 동안 사용자가 한 말: "${item.said}". ` : ''}무엇이 보이고 어떻게 바뀌는지, 부탁에 답하는 데 필요한 것을 자세히 적어 주세요.`
    : `안경으로 찍은 사진입니다. 부탁: "${item.why}". 보이는 것을 부탁에 답하는 데 필요한 만큼 자세히 적어 주세요. 글자가 있으면 그대로 옮겨 주세요.`;
  try {
    return C.clip(await M.ask(conf, { system: '사진을 본 그대로 정확히 적는다. 추측은 추측이라고 밝힌다.', messages: [{ role: 'user', content: [...pick.map((d) => ({ type: 'image', data: d, mime: 'image/jpeg' })), { type: 'text', text: ask }] }], maxTokens: 900, timeoutMs: 40000 }), 4000);
  } catch { return ''; }
}

const textOnly = (label) => /gpt|openai|chat\s*gpt|챗지피티/i.test(String(label || ''));

async function tool(store, name, a, from = '', env = {}) {
  if (name === 'glasses_photo' || name === 'glasses_video' || name === 'glasses_get') {
    let id = a.id;
    if (name !== 'glasses_get') {
      const why = C.squash(a.why);
      if (!why) throw new Error('무엇을 찍어 달라는지 why 에 적어 주세요');
      id = (await B.add(store, { kind: name === 'glasses_video' ? 'video' : 'photo', why, from, seconds: a.seconds })).id;
    }
    const wait = a.wait_seconds == null ? 20 : Number(a.wait_seconds) || 0;
    const r = await B.await_(store, id, wait * 1000);
    if (!r) throw new Error('그런 부탁이 없습니다: ' + id);
    const it = r.item;
    const imgs = r.img ? [r.img] : r.frames;
    if (imgs.length) {
      const words = a.describe === true || (a.describe !== false && textOnly(from)) ? await describeShots(store, env, it, imgs) : '';
      const head = it.kind === 'video'
        ? `안경에서 찍은 영상입니다 (부탁: ${it.why}). ${imgs.length}장, ${it.every || 1}초마다 한 장, 차례대로.${it.said ? `\n찍는 동안 사용자가 한 말: "${it.said}"` : '\n찍는 동안 한 말은 없었습니다.'}`
        : `안경에서 찍은 사진입니다 (부탁: ${it.why}).`;
      return { content: [{ type: 'text', text: head + (words ? `\n\n사진 풀이:\n${words}` : '') }, ...imgs.map((d) => ({ type: 'image', data: d, mimeType: 'image/jpeg' }))] };
    }
    if (it.state === 'skip') return `사용자가 안경에서 이 부탁을 넘겼습니다 (id ${id}).`;
    if (it.state !== 'wait' || Date.now() - it.at > B.PHOTO_WAIT_MS) return `부탁이 지났습니다 (id ${id}). 필요하면 다시 부탁하세요.`;
    return `안경에 부탁을 띄웠습니다. 아직 찍지 않았습니다 (id ${id}). 사용자에게 안경에서 대화방 앱을 열고 톡 해 달라고 말한 뒤, glasses_get 으로 다시 받으세요.`;
  }
  if (name === 'glasses_message') {
    const text = String(a.text || '').trim();
    if (!text) throw new Error('띄울 글이 비었습니다');
    await B.add(store, { kind: 'note', text: C.clip(text, 600), from });
    return '안경에 띄웠습니다. 대화방 앱이 열려 있으면 곧 보이고, 아니면 다음에 열 때 보입니다.';
  }
  const tz = (await prefsOf(store)).tz;
  if (name === 'rooms_list') {
    const rooms = await store.rooms();
    return rooms.length ? rooms.map((r) => `${r.id} · ${r.title} · ${stamp(r.updated, tz)} · 말 ${r.n}개${r.summary ? '\n   ' + C.clip(C.squash(r.summary), 200) : ''}`).join('\n') : '아직 방이 없습니다.';
  }
  if (name === 'room_read') {
    const r = await findRoom(store, a.room);
    if (!r) throw new Error('그런 방이 없습니다: ' + a.room);
    const turns = await store.turnsPage(r.id, 0, Math.min(100, Math.max(1, Number(a.limit) || 30)));
    return [`방: ${r.title} (${r.id})`, r.summary ? '지금까지: ' + r.summary : '', '', ...turns.map((t) => `[${stamp(t.at, tz)}] ${t.role === 'user' ? '사용자' : '답'}: ${t.text}`)].filter((l) => l !== '').join('\n');
  }
  if (name === 'rooms_search') {
    const q = C.squash(a.query);
    if (q.length < 2) throw new Error('찾을 말을 두 글자 넘게 주세요');
    const hit = await store.search(q, 30);
    const lines = [...hit.rooms.map((r) => `방 ${r.title} (${r.id})`), ...hit.turns.map((t) => `${t.title} (${t.room}) · [${stamp(t.at, tz)}] ${t.role === 'user' ? '사용자' : '답'}: ${C.clip(C.squash(t.text), 240)}`)];
    return lines.length ? lines.join('\n') : '찾지 못했습니다.';
  }
  if (name === 'room_note') {
    const text = String(a.text || '').trim();
    if (!text) throw new Error('남길 글이 비었습니다');
    let r = a.room ? await findRoom(store, a.room) : null;
    if (a.room && !r) r = await store.roomCreate(C.clip(C.squash(a.room), 30), 0);
    if (!r) r = C.matchRoom(INBOX, (await store.rooms()).filter((x) => x.title === INBOX)) || await store.roomCreate(INBOX, 0);
    await store.turnAdd(r.id, 'agent', C.clip(text, 8000), '밖에서');
    return `${r.title} 방에 남겼습니다.`;
  }
  if (name === 'memo_read') return (await store.get('memo')) || '메모가 비어 있습니다.';
  if (name === 'memo_add') {
    const text = C.squash(a.text);
    if (!text) throw new Error('보탤 말이 비었습니다');
    await store.set('memo', C.memoAdd(await store.get('memo'), C.clip(text, 300)));
    return '메모에 보탰습니다.';
  }
  throw new Error('모르는 도구입니다: ' + name);
}

const MCP_VERSIONS = ['2025-06-18', '2025-03-26', '2024-11-05'];

async function rpc(store, m, from = '', env = {}) {
  const reply = (result) => ({ jsonrpc: '2.0', id: m.id, result });
  const fail = (code, message) => ({ jsonrpc: '2.0', id: m.id ?? null, error: { code, message } });
  if (!m || m.jsonrpc !== '2.0' || typeof m.method !== 'string') return fail(-32600, 'Invalid Request');
  if (m.id === undefined) return null; // 알림에는 답하지 않습니다
  const p = m.params || {};
  if (m.method === 'initialize') {
    return reply({
      protocolVersion: MCP_VERSIONS.includes(p.protocolVersion) ? p.protocolVersion : MCP_VERSIONS[0],
      capabilities: { tools: {} }, serverInfo: { name: 'glim-rooms', version: '1.0.0' },
      instructions: '사용자가 안경에서 나눈 주제별 대화방입니다. 방을 읽어 이어서 이야기하거나, 방에 글을 남겨 안경에서 이어 보게 할 수 있습니다. 실물을 봐야 하는 작업이면 glasses_photo(사진)나 glasses_video(움직임·순서, 1초마다 한 장 + 그동안 한 말)로 안경에 부탁하고, 끝나면 glasses_message 로 렌즈에 알릴 수 있습니다.',
    });
  }
  if (m.method === 'ping') return reply({});
  if (m.method === 'tools/list') return reply({ tools: C.TOOLS });
  if (m.method === 'tools/call') {
    if (!C.TOOLS.some((t) => t.name === p.name)) return fail(-32602, 'Unknown tool: ' + p.name);
    try {
      const out = await tool(store, p.name, p.arguments || {}, from, env);
      return reply(typeof out === 'string' ? { content: [{ type: 'text', text: out }], isError: false } : { ...out, isError: false });
    }
    catch (e) { return reply({ content: [{ type: 'text', text: String(e.message || e) }], isError: true }); }
  }
  return fail(-32601, 'Method not found');
}

async function mcp(req, env, store, token) {
  const key = token ? await store.keyFind(await sha(token)) : null;
  if (!key || key.kind !== 'mcp') return bad(401, '열쇠가 맞지 않습니다');
  if (req.method !== 'POST') return new Response(null, { status: 405, headers: { allow: 'POST' } });
  let body;
  try { body = await req.json(); } catch { return json({ jsonrpc: '2.0', id: null, error: { code: -32700, message: 'Parse error' } }, 400); }
  await store.keyTouch(key);
  if (Array.isArray(body)) {
    const out = (await Promise.all(body.map((m) => rpc(store, m, key.label, env)))).filter(Boolean);
    return out.length ? json(out) : new Response(null, { status: 202 });
  }
  const out = await rpc(store, body, key.label, env);
  return out ? json(out) : new Response(null, { status: 202 });
}

// ───────────────────────── 휴대폰 화면이 쓰는 곳

async function who(req, store) {
  const token = cookie(req, 'glim') || bearer(req);
  if (!token) return null;
  const key = await store.keyFind(await sha(token));
  return key && key.kind === 'web' ? key : null;
}

function device(req) {
  const ua = req.headers.get('user-agent') || '';
  const os = /iPhone|iPad/.test(ua) ? 'iPhone' : /Android/.test(ua) ? 'Android' : /Macintosh/.test(ua) ? 'Mac' : /Windows/.test(ua) ? 'Windows' : '기기';
  const br = /Edg\//.test(ua) ? 'Edge' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : /Firefox\//.test(ua) ? 'Firefox' : '';
  return (os + ' ' + br).trim();
}

function modelView(conf, env) {
  if (!conf) return { set: false, url: '', model: '', fast: '', kind: '', key: false, tail: '', gate: false, fixed: false };
  return {
    set: true, url: conf.url, model: conf.model, fast: conf.fast, kind: M.kindOf(conf), key: !!conf.key,
    tail: conf.key ? conf.key.slice(-4) : '', gate: !!(conf.cfId && conf.cfSecret), fixed: !!(env.MODEL_URL || env.MODEL_KEY),
  };
}

async function api(req, env, ctx, store, url) {
  const path = url.pathname.slice(4), method = req.method;
  const origin = url.origin;
  // 다른 곳에 심어 둔 양식이 대신 누르지 못하게, 바꾸는 요청은 이 머리글이 있어야 받습니다.
  if (method !== 'GET' && req.headers.get('x-glim') !== '1') return bad(403, '이 화면에서 보낸 요청이 아닙니다');
  const me = await who(req, store);
  let body = {};
  if (method !== 'GET' && method !== 'DELETE') { try { body = await req.json(); } catch { body = {}; } }
  let m;

  if (path === '/state' && method === 'GET') {
    const claimed = (await store.keyCount('web')) > 0;
    if (!me) return json({ claimed, authed: false, reenter: !!env.SETUP_CODE });
    const conf = await modelOf(store, env);
    return json({ claimed, authed: true, origin, model: modelView(conf, env), prefs: await prefsOf(store), counts: await store.counts(), agents: await store.keyCount('agent'), links: await store.keyCount('mcp'), jasynq: !!(await store.get('feature:jasynq')) });
  }

  // 처음 주인 정하기. 한 번 쓰면 사라지는 코드가 있어야 합니다.
  if (path === '/claim' && method === 'POST') {
    const lock = await store.getJson('claim_lock', { n: 0, until: 0 });
    if (lock.until > Date.now()) return bad(429, '여러 번 틀려서 잠깐 막았습니다. 15분 뒤에 다시 해 주세요.');
    const code = String(body.code || '');
    const saved = await store.getJson('setup', null);
    let good = false;
    if (code && saved && saved.hash === await sha(code) && (!saved.expires || saved.expires > Date.now())) good = true;
    // 배포할 때 넣은 SETUP_CODE 는 남겨 두는 동안 언제든 다시 들어오는 열쇠가 됩니다. 기기를 다 잃어도 기록에 닿을 수 있게.
    if (code && !good && env.SETUP_CODE && code === env.SETUP_CODE) good = true;
    if (!good) {
      const n = lock.n + 1;
      await store.setJson('claim_lock', { n: n >= 8 ? 0 : n, until: n >= 8 ? Date.now() + 15 * 60000 : 0 });
      return bad(403, '코드가 맞지 않습니다.');
    }
    const token = mint('glw');
    await store.keyAdd('web', await sha(token), device(req));
    await store.del('setup'); await store.del('claim_lock');
    return json({ ok: true }, 200, { 'set-cookie': setCookie(token) });
  }
  // 다른 기기를 들이는 한 번짜리 주소
  if (path === '/enter' && method === 'POST') {
    const k = body.link ? await store.keyFind(await sha(String(body.link))) : null;
    if (!k || k.kind !== 'link') return bad(403, '주소가 맞지 않거나 시간이 지났습니다.');
    await store.keyDelete(k.id);
    const token = mint('glw');
    await store.keyAdd('web', await sha(token), device(req));
    return json({ ok: true }, 200, { 'set-cookie': setCookie(token) });
  }

  if (!me) return bad(401, '먼저 들어와야 합니다');
  ctx.waitUntil(store.keyTouch(me));

  if (path === '/pair' && method === 'POST') return await pairAccept(store, body.code);
  if (path === '/pair/state' && method === 'GET') return await pairState(store, url.searchParams.get('pid'));
  if (path === '/link' && method === 'POST') {
    const token = mint('gll');
    await store.keyAdd('link', await sha(token), '', Date.now() + 10 * 60000);
    return json({ url: `${origin}/#enter=${token}`, minutes: 10 });
  }
  if (path === '/logout' && method === 'POST') {
    await store.keyDelete(me.id);
    return json({ ok: true }, 200, { 'set-cookie': setCookie('', 0) });
  }

  if (path === '/rooms' && method === 'GET') return json({ rooms: await store.rooms() });
  if (path === '/rooms' && method === 'POST') return json({ room: await store.roomCreate(C.clip(C.squash(body.title), 30) || '새 방', C.squash(body.title) ? 0 : 1) });
  // 방 합치기: 앞 방의 말을 모두 뒤 방으로 옮기고 앞 방은 휴지통으로(30일 동안 되살릴 수 있음).
  if (path === '/rooms/merge' && method === 'POST') {
    const into = await store.room(String(body.into || ''));
    const from = (Array.isArray(body.from) ? body.from : []).map(String).filter((x) => x && x !== (into && into.id)).slice(0, 50);
    if (!into || !from.length) return bad(400, '합칠 방을 골라 주세요.');
    let moved = 0;
    const notes = [];
    for (const id of from) {
      const r = await store.room(id);
      if (!r) continue;
      const ids = (await store.turnsAll(id)).map((t) => t.id);
      for (let i = 0; i < ids.length; i += 50) await store.turnsMove(ids.slice(i, i + 50), into.id);
      moved += ids.length;
      if (r.summary) notes.push(`(${r.title}에서 합침) ${r.summary}`);
      await store.roomDelete(id);
    }
    if (notes.length) await store.roomPatch(into.id, { summary: C.clip([into.summary || '', ...notes].filter(Boolean).join('\n'), C.LIMITS.summaryChars) });
    await store.mirror().catch(() => {});
    return json({ ok: true, moved, room: await store.room(into.id) });
  }
  if (path === '/rooms/delete' && method === 'POST') {
    const ids = (Array.isArray(body.ids) ? body.ids : []).map(String).slice(0, 100);
    for (const id of ids) await store.roomDelete(id);
    return json({ ok: true, n: ids.length });
  }
  if ((m = path.match(/^\/rooms\/([a-z0-9]+)$/))) {
    const room = await store.room(m[1]);
    if (!room) return bad(404, '그런 방이 없습니다');
    if (method === 'GET') return json({ room });
    if (method === 'DELETE') { await store.roomDelete(room.id); return json({ ok: true }); }
    if (method === 'PATCH') {
      const f = {};
      if (typeof body.title === 'string' && C.squash(body.title)) { f.title = C.clip(C.squash(body.title), 30); f.auto_title = 0; }
      if (typeof body.pinned === 'boolean') f.pinned = body.pinned ? 1 : 0;
      if (typeof body.summary === 'string') f.summary = C.clip(body.summary.trim(), C.LIMITS.summaryChars);
      await store.roomPatch(room.id, f);
      return json({ room: await store.room(room.id) });
    }
  }
  if ((m = path.match(/^\/rooms\/([a-z0-9]+)\/turns$/)) && method === 'GET') {
    const room = await store.room(m[1]);
    if (!room) return bad(404, '그런 방이 없습니다');
    const turns = await store.turnsPage(room.id, Number(url.searchParams.get('before')) || 0, 60);
    return json({ room, turns, more: turns.length === 60 });
  }
  if ((m = path.match(/^\/rooms\/([a-z0-9]+)\/export$/)) && method === 'GET') {
    const room = await store.room(m[1]);
    if (!room) return bad(404, '그런 방이 없습니다');
    const text = C.exportText(room, await store.turnsAll(room.id), (await prefsOf(store)).tz);
    return new Response(text, { headers: { 'content-type': 'text/markdown; charset=utf-8', 'content-disposition': `attachment; filename*=UTF-8''${encodeURIComponent(room.title)}.md`, 'cache-control': 'no-store' } });
  }
  if ((m = path.match(/^\/rooms\/([a-z0-9]+)\/ask$/)) && method === 'POST') {
    const room = await store.room(m[1]);
    if (!room) return bad(404, '그런 방이 없습니다');
    const text = C.squash(body.text);
    const image = typeof body.image === 'string' && /^data:image\/(jpeg|png|webp);base64,/.test(body.image) && body.image.length < 4_500_000 ? body.image : '';
    if (!text && !image) return bad(400, '빈 말입니다');
    const line = (o) => 'data: ' + JSON.stringify(o) + '\n\n';
    return streaming(ctx, (write) => talk({
      store, env, ctx, room, user: 'web', via: '휴대폰', style: 'page', ask: { text, images: image ? [image] : [], meta: {} },
      send: (t, fin, ids) => write(fin ? line({ done: true, ...ids }) : (t ? line({ delta: t }) : '')),
    }), (write, e) => write(line({ error: sorry(e) })));
  }
  if ((m = path.match(/^\/turns\/(\d+)$/)) && method === 'DELETE') { await store.turnDelete(Number(m[1])); return json({ ok: true }); }
  if ((m = path.match(/^\/turns\/(\d+)\/move$/)) && method === 'POST') {
    const t = await store.turn(Number(m[1])), to = await store.room(String(body.room || ''));
    if (!t || !to) return bad(404, '옮길 말이나 방이 없습니다');
    await store.turnsMove([t.id], to.id);
    return json({ ok: true });
  }

  if (path === '/search' && method === 'GET') {
    const q = C.squash(url.searchParams.get('q'));
    return json(q.length < 2 ? { turns: [], rooms: [] } : await store.search(q, 40));
  }
  if (path === '/memo' && method === 'GET') return json({ memo: (await store.get('memo')) || '' });
  if (path === '/memo' && method === 'PUT') { await store.set('memo', C.clip(String(body.memo || '').trim(), C.LIMITS.memoChars)); return json({ ok: true }); }

  if (path === '/settings' && method === 'PUT') {
    if (body.model && typeof body.model === 'object') {
      const b = body.model, old = await store.getJson('model', {});
      const u = String(b.url ?? old.url ?? '').trim();
      if (u && !/^https?:\/\//i.test(u)) return bad(400, '모델 주소는 http:// 나 https:// 로 시작해야 합니다.');
      const next = {
        url: u, model: String(b.model ?? old.model ?? '').trim(), fast: String(b.fast ?? old.fast ?? '').trim(),
        kind: ['anthropic', 'openai'].includes(b.kind) ? b.kind : (b.kind === '' ? '' : old.kind || ''),
        key: b.clearKey ? '' : (b.key ? String(b.key).trim() : old.key || ''),
        cfId: b.clearGate ? '' : (b.cfId ? String(b.cfId).trim() : old.cfId || ''),
        cfSecret: b.clearGate ? '' : (b.cfSecret ? String(b.cfSecret).trim() : old.cfSecret || ''),
      };
      await store.setJson('model', next);
    }
    if (body.prefs && typeof body.prefs === 'object') {
      const p = await prefsOf(store), b = body.prefs;
      if (['short', 'normal', 'long'].includes(b.length)) p.length = b.length;
      if (['idle', 'always', 'off'].includes(b.route)) { p.route = b.route; p.routeChosen = true; }
      if (M.VOICES.includes(b.voice)) p.voice = b.voice;
      if (typeof b.pairLock === 'boolean') p.pairLock = b.pairLock;
      if (Number.isFinite(Number(b.keepDays))) p.keepDays = Math.max(0, Math.min(3650, Math.round(Number(b.keepDays))));
      if (typeof b.tz === 'string' && b.tz) { try { new Intl.DateTimeFormat('ko-KR', { timeZone: b.tz }); p.tz = b.tz; } catch { /* 모르는 시간대는 받지 않습니다 */ } }
      await store.setJson('prefs', p);
    }
    return json({ model: modelView(await modelOf(store, env), env), prefs: await prefsOf(store) });
  }
  if (path === '/test' && method === 'POST') {
    const conf = await modelOf(store, env);
    if (!conf) return json({ ok: false, error: '모델 주소와 이름을 먼저 넣어 주세요.' });
    try {
      const text = await M.ask(conf, { system: '한 문장으로만 답한다.', messages: [{ role: 'user', content: '잘 들리면 "잘 들립니다"라고만 답해 줘.' }], maxTokens: 40, timeoutMs: 25000 });
      return json({ ok: true, text: C.clip(C.plain(text), 80) });
    } catch (e) { return json({ ok: false, error: sorry(e) }); }
  }

  // 잇기를 기다리는 안경. 휴대폰은 숫자를 치지 않고, 렌즈의 숫자와 같은지만 보고 누릅니다.
  // 예전에 이었던 안경(지웠다 다시 깐 것)은 '다시 잇기'로 따로 표시합니다.
  if (path === '/pairs' && method === 'GET') {
    const out = [];
    for (const row of await store.like('pair:')) {
      let p = null; try { p = JSON.parse(row.v); } catch { continue; }
      if (p.key || p.done || p.expires < Date.now()) continue;
      const was = p.dev ? await store.getJson('dev:' + p.dev, null) : null;
      out.push({ code: p.code, known: !!was, label: was ? (was.label || '안경') : '', left: Math.max(0, Math.round((p.expires - Date.now()) / 1000)) });
    }
    // 예전에 이었던 안경이 먼저, 그다음 새 안경.
    out.sort((x, y) => Number(y.known) - Number(x.known));
    return json({ pairs: out.slice(0, 5) });
  }

  if (path === '/keys' && method === 'GET') return json({ keys: await store.keyList(), me: me.id });
  if (path === '/logs' && method === 'GET') {
    const glasses = [];
    for (const k of (await store.keyList()).filter((x) => x.kind === 'agent')) glasses.push({ id: k.id, label: k.label, ...(await store.getJson('seen:' + k.id, { at: 0, app: '' })) });
    return json({ logs: (await store.getJson('glasslog', [])).slice().reverse(), glasses, latest: await latest(store, env), apk: ROOM_APK });
  }
  if (path === '/logs' && method === 'DELETE') { await store.del('glasslog'); return json({ ok: true }); }
  // JASYNQ 연결 코드(내 이음 전용): 5분 동안 한 칸에 두었다가 안경이 한 번 받아 가면 지웁니다.
  if (path === '/glasses/jasynq' && method === 'POST') {
    const code = String(body.code || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
    if (!/^[A-HJKMNP-TV-Z2-9]{10}$/.test(code)) return bad(400, '연결 코드는 JASYNQ 가 준 열 글자(XXXXX-XXXXX)입니다');
    await store.setJson('jascode', { code: code.slice(0, 5) + '-' + code.slice(5), at: Date.now() });
    return json({ ok: true });
  }
  // 휴대폰에서 렌즈로 글 보내기(장보기 목록, 읽을 글 같은 것). 안경 앱이 열려 있으면 곧 뜹니다.
  if (path === '/glasses/note' && method === 'POST') {
    const text = String(body.text || '').trim();
    if (!text) return bad(400, '보낼 글을 넣어 주세요');
    const item = await B.add(store, { kind: 'note', text: C.clip(text, 2000), from: '휴대폰' });
    return json({ ok: true, id: item.id });
  }
  // 휴대폰 소리 번역 켜기: 휴대폰 앱(Glim 연결)이 쓸 열쇠를 6시간짜리로 만들어 줍니다.
  if (path === '/live/start' && method === 'POST') {
    // 켜 둔 열쇠는 하나만: 예전 것은 지웁니다.
    for (const k of (await store.keyList()).filter((x) => x.kind === 'live')) await store.keyDelete(k.id);
    const secret = mint('glv');
    await store.keyAdd('live', await sha(secret), '소리 번역', Date.now() + L.LIVE_HOURS * 3600000);
    const to = ['ko', 'en', 'ja', 'zh'].includes(body.to) ? body.to : 'ko';
    await store.setJson('live', { ...(await store.getJson('live', {})), on: true, at: Date.now(), to });
    return json({ ok: true, base: origin, key: secret, to, hours: L.LIVE_HOURS });
  }
  if (path === '/live' && method === 'GET') return json(L.liveView(await store.getJson('live', {}), Number(url.searchParams.get('since') || 0)));
  if (path === '/live/stop' && method === 'POST') {
    for (const k of (await store.keyList()).filter((x) => x.kind === 'live')) await store.keyDelete(k.id);
    await store.setJson('live', { ...(await store.getJson('live', {})), on: false, at: Date.now() });
    return json({ ok: true });
  }
  if (path === '/keys' && method === 'POST') {
    const kind = body.kind === 'mcp' ? 'mcp' : body.kind === 'agent' ? 'agent' : '';
    if (!kind) return bad(400, '어떤 연결인지 알 수 없습니다');
    const secret = mint(kind === 'agent' ? 'gla' : 'glm');
    const id = await store.keyAdd(kind, await sha(secret), C.clip(C.squash(body.label), 30));
    return json(kind === 'agent' ? { id, kind, url: origin + '/agent/sse', secret } : { id, kind, url: `${origin}/mcp/${secret}` });
  }
  if ((m = path.match(/^\/keys\/([a-z0-9]+)$/)) && method === 'DELETE') {
    await store.keyDelete(m[1]);
    return json({ ok: true }, 200, m[1] === me.id ? { 'set-cookie': setCookie('', 0) } : {});
  }
  if (path === '/wipe' && method === 'POST') {
    if (body.sure !== '모두 지우기') return bad(400, '확인 글이 맞지 않습니다');
    await store.wipe();
    return json({ ok: true, days: TRASH_DAYS });
  }

  // 휴지통: 지운 것은 여기서 30일을 기다립니다.
  if (path === '/trash' && method === 'GET') return json({ ...(await store.trash()), memo: await store.getJson('memo_trash', null), days: TRASH_DAYS });
  if (path === '/trash/restore' && method === 'POST') {
    let ok = false;
    if (body.room) ok = await store.roomRestore(String(body.room));
    else if (body.turn) ok = await store.turnRestore(Number(body.turn));
    else if (body.memo) { const t = await store.getJson('memo_trash', null); if (t && !(await store.get('memo'))) { await store.set('memo', t.memo); await store.del('memo_trash'); ok = true; } }
    else if (body.all) { for (const r of (await store.trash()).rooms) await store.roomRestore(r.id); ok = true; }
    return ok ? json({ ok: true }) : bad(404, '되살릴 것을 찾지 못했습니다');
  }
  if (path === '/trash/empty' && method === 'POST') {
    if (body.sure !== '휴지통 비우기') return bad(400, '확인 글이 맞지 않습니다');
    return json({ ok: true, ...(await store.reap(Date.now() + 1000)) });
  }

  // 보관 상태: 얼마나 있고, 사본은 언제 맞췄고, 휴지통에 무엇이 있는지.
  if (path === '/safety' && method === 'GET') {
    return json({ counts: await store.counts(), trash: await store.trashCount(), copy: await store.copyState(), exported: Number(await store.get('exported_at') || 0), days: TRASH_DAYS });
  }
  if (path === '/copy/sync' && method === 'POST') return json(await store.mirror(1000));
  if (path === '/copy/restore' && method === 'POST') return json(await store.copyRestore(Number(body.after) || 0));

  // 통째로 내려받기(한 쪽씩)와 가져오기. 열쇠와 모델 설정은 넣지 않습니다.
  if (path === '/export' && method === 'GET') {
    const after = Number(url.searchParams.get('after')) || 0;
    const page = await store.dump(after);
    if (page.done) ctx.waitUntil(store.set('exported_at', Date.now()));
    return json({ app: 'glim-rooms', v: 1, at: Date.now(), ...page });
  }
  if (path === '/import' && method === 'POST') {
    if (!body || body.app !== 'glim-rooms') return bad(400, '대화방에서 내려받은 글이 아닙니다');
    const r = await store.load(body);
    ctx.waitUntil(store.mirror(1000).catch(() => {}));
    return json({ ok: true, ...r });
  }
  return bad(404, '없는 주소입니다');
}

const PAGE_HEADERS = {
  'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store',
  'content-security-policy': "default-src 'self'; style-src 'unsafe-inline' https://cdn.jsdelivr.net; font-src https://cdn.jsdelivr.net; script-src 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
  'referrer-policy': 'no-referrer', 'x-content-type-options': 'nosniff',
};
const ICON = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512"><defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#0D2016"/><stop offset="1" stop-color="#030605"/></linearGradient><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#C2FFD9"/><stop offset="1" stop-color="#34D97F"/></linearGradient></defs><rect width="512" height="512" rx="116" fill="url(#bg)"/><path d="M232 112h150a56 56 0 0 1 56 56v74a56 56 0 0 1-56 56h-150a56 56 0 0 1-56-56v-74a56 56 0 0 1 56-56z" fill="none" stroke="url(#g)" stroke-width="26" stroke-linejoin="round" opacity=".75"/><path d="M130 196h150a56 56 0 0 1 56 56v74a56 56 0 0 1-56 56h-98l-46 42v-42h-6a56 56 0 0 1-56-56v-74a56 56 0 0 1 56-56z" fill="url(#g)" stroke="#06100A" stroke-width="22" stroke-linejoin="round" paint-order="stroke"/><circle cx="157" cy="289" r="16" fill="#06120B"/><circle cx="205" cy="289" r="16" fill="#06120B"/><circle cx="253" cy="289" r="16" fill="#06120B"/></svg>`;

export default {
  async fetch(req, env, ctx) {
    const url = new URL(req.url);
    const p = url.pathname;
    try {
      if (p === '/health') return json({ ok: true });
      if (p === '/icon.svg') return new Response(ICON, { headers: { 'content-type': 'image/svg+xml', 'cache-control': 'public, max-age=86400' } });
      if (p === '/manifest.webmanifest') {
        return json({ name: '이음 — 기억하는 대화', short_name: '이음', start_url: '/', display: 'standalone', background_color: '#050807', theme_color: '#050807', icons: [{ src: '/icon.svg', sizes: 'any', type: 'image/svg+xml' }] }, 200, { 'content-type': 'application/manifest+json' });
      }
      if (p === '/' && req.method === 'GET') return new Response(ui, { headers: PAGE_HEADERS });
      if (!env.DB) return bad(500, '저장소(D1)가 이어져 있지 않습니다. 배포 설정의 DB 를 확인해 주세요.');
      const store = new Store(env.DB, env.BAK || null);
      await store.init();
      if (p === '/agent/sse' || p === '/api/sse' || p === '/sse') return await agent(req, env, ctx, store);
      if (p === '/agent/rooms' || p === '/agent/recent') return await lensView(req, store, url);
      if (p === '/agent/hear') return await hearIt(req, env, store);
      if (p === '/agent/read') return await readIt(req, env, store);
      if (p === '/agent/live') return await liveLens(req, store, url);
      if (p === '/live/chunk') return await liveChunk(req, env, store);
      if (p === '/live/stop') return await liveStop(req, store);
      if (p === '/agent/jasynq') return await jasClaim(req, store);
      if (p === '/agent/say') return await sayIt(req, env, ctx, store);
      if (p === '/agent/log') return await glassLog(req, store);
      if (p === '/agent/check') return await glassCheck(req, env, store, url);
      if (p === '/agent/inbox' || p.startsWith('/agent/inbox/')) return await inbox(req, env, store, url);
      if (p === '/pair/start' && req.method === 'POST') return await pairStart(req, store);
      if (p === '/pair/poll' && req.method === 'GET') return await pairPoll(req, store, url);
      if (p === '/pair/done' && req.method === 'POST') return await pairDone(req, store, url);
      if (p.startsWith('/mcp/')) return await mcp(req, env, store, p.slice(5));
      if (p.startsWith('/api/')) return await api(req, env, ctx, store, url);
      return bad(404, '없는 주소입니다');
    } catch (e) {
      return bad(500, '서버에서 일이 꼬였습니다: ' + C.clip(String(e && e.message || e), 160));
    }
  },

  /** 밤마다 한 번: 사본을 끝까지 맞추고, 휴지통에서 오래된 것을 치웁니다. 아무도 말을 걸지 않은 날에도 돕니다. */
  async scheduled(event, env, ctx) {
    if (!env.DB) return;
    const store = new Store(env.DB, env.BAK || null);
    await store.init();
    for (let i = 0; i < 20; i++) { const r = await store.mirror(1000); if (!r.on || !r.more) break; }
    await store.del('purged');
    await tidy(store, await prefsOf(store));
    await B.tidy(store);
  },
};
