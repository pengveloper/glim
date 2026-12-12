// node test/e2e.test.js — 서버를 진짜 Workers 런타임(로컬)에 띄우고, 가짜 모델 서버를 붙여
// 안경이 부르는 길, 휴대폰 화면이 쓰는 길, 다른 서비스가 읽는 길을 끝에서 끝까지 봅니다.
import http from 'node:http';
import { spawn } from 'node:child_process';
import { rmSync, readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { setTimeout as sleep } from 'node:timers/promises';

const PORT = 8799, MODEL_PORT = 8798;
const BASE = `http://127.0.0.1:${PORT}`;
let pass = 0, fail = 0;
function eq(name, got, want) {
  const a = JSON.stringify(got), b = JSON.stringify(want);
  if (a === b) pass++; else { fail++; console.log(`실패: ${name}\n   나온 것 ${a}\n   바란 것 ${b}`); }
}
const ok = (name, c, note = '') => { if (c) pass++; else { fail++; console.log(`실패: ${name} ${note}`); } };

// ── 가짜 모델. 받은 것을 적어 두고, 물음의 종류에 따라 정해진 답을 흘려보냅니다.
const seen = [];
const model = http.createServer((req, res) => {
  let raw = '';
  req.on('data', (d) => { raw += d; });
  req.on('end', () => {
    if (req.url === '/release') { res.writeHead(200, { 'content-type': 'application/json' }); return res.end('{"assets":[{"name":"glim-room.apk"},{"name":"glim-room-0.9.0.apk"},{"name":"glim-ask-1.0.0.apk"}]}'); }
    if (req.url.endsWith('/audio/transcriptions')) {
      const ct = req.headers['content-type'] || '';
      const fine = ct.startsWith('multipart/form-data') && raw.includes('gpt-4o-mini-transcribe') && raw.includes('filename="say.wav"') && raw.includes('RIFF');
      seen.push({ url: req.url, auth: req.headers.authorization || '', hear: fine, lang: (raw.match(/name="language"\r\n\r\n([a-z]+)/) || [])[1] });
      res.writeHead(fine ? 200 : 400, { 'content-type': 'application/json' });
      return res.end(fine ? '{"text":" 제주 날씨 어때 "}' : '{"error":{"message":"bad form"}}');
    }
    if (req.url.endsWith('/audio/speech')) {
      const b = JSON.parse(raw || '{}');
      seen.push({ url: req.url, auth: req.headers.authorization || '', say: b });
      res.writeHead(200, { 'content-type': 'audio/mpeg' });
      return res.end(Buffer.from([0xff, 0xf3, 0x44, 0xc4, 1, 2, 3]));
    }
    const body = JSON.parse(raw || '{}');
    const anthropic = req.url.endsWith('/messages');
    const system = anthropic ? body.system : body.messages[0].content;
    const msgs = anthropic ? body.messages : body.messages.slice(1);
    const last = msgs[msgs.length - 1];
    const lastText = typeof last.content === 'string' ? last.content : last.content.map((p) => p.text || '').join('');
    const hasImage = typeof last.content !== 'string' && last.content.some((p) => p.type === 'image_url' || p.type === 'image');
    const imgN = typeof last.content !== 'string' ? last.content.filter((p) => p.type === 'image_url' || p.type === 'image').length : 0;
    seen.push({ url: req.url, auth: req.headers.authorization || req.headers['x-api-key'] || '', system, msgs, lastText, hasImage, imgN, max: body.max_tokens });
    if ((req.headers.authorization || '') === 'Bearer BAD') { res.writeHead(401, { 'content-type': 'application/json' }); return res.end('{"error":{"message":"Incorrect API key provided"}}'); }
    let reply;
    if (system.includes('사진 속에 보이는 글자를 읽어')) reply = hasImage ? '1. EXIT ⇒ 출구\n**PUSH** => 미세요\n비상구' : '없음';
    else if (system.includes('방금 들린 말을')) reply = '제주 날씨는 어때요?';
    else if (system.includes('어느 방 이야기인지')) {
      const said = lastText.split('사용자의 말:\n')[1] || '';
      const lines = lastText.split('\n').filter((l) => /^\d+\. /.test(l));
      const find = (w) => { const l = lines.find((x) => x.includes(w)); return l ? l.split('.')[0] : null; };
      reply = said.includes('렌터카') ? (find('제주') || '0 렌터카') : said.includes('파이썬') ? (find('코딩') || '0 코딩') : '0 주식 공부';
    } else if (system.includes('제목을 짓는다')) reply = '"제주 3월 여행"';
    else if (system.includes('지금까지를 다음 대화에서')) reply = '요약입니다. 3월 제주 여행을 준비 중이고 렌터카를 알아보고 있다.';
    else if (hasImage) reply = '사진에는 **초록색 표지판**이 보입니다.';
    else if (lastText.includes('길게')) reply = '긴 답입니다. ' + '가나다라마바사 '.repeat(90);
    else reply = `답: ${lastText.split('\n').pop()} (말 ${msgs.length}개)`;
    const parts = reply.match(/[\s\S]{1,9}/g) || [''];
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    if (anthropic) {
      for (const p of parts) res.write(`event: content_block_delta\ndata: ${JSON.stringify({ type: 'content_block_delta', delta: { type: 'text_delta', text: p } })}\n\n`);
      res.end('event: message_stop\ndata: {"type":"message_stop"}\n\n');
    } else {
      for (const p of parts) res.write(`data: ${JSON.stringify({ choices: [{ delta: { content: p } }] })}\n\n`);
      res.end('data: [DONE]\n\n');
    }
  });
});
await new Promise((r) => model.listen(MODEL_PORT, '127.0.0.1', r));

rmSync('.tmp/e2e', { recursive: true, force: true });
const dev = spawn('npx', ['wrangler', 'dev', '--local', '--port', String(PORT), '--ip', '127.0.0.1', '--persist-to', '.tmp/e2e', '--var', 'SETUP_CODE:첫-코드-123', '--var', 'RELEASE_API:http://127.0.0.1:' + MODEL_PORT + '/release', '--test-scheduled', '--show-interactive-dev-session=false'],
  { detached: true, stdio: ['ignore', 'pipe', 'pipe'], env: { ...process.env, CI: '1', WRANGLER_SEND_METRICS: 'false', NO_PROXY: '127.0.0.1,localhost', no_proxy: '127.0.0.1,localhost' } });
let log = '';
dev.stdout.on('data', (d) => { log += d; });
dev.stderr.on('data', (d) => { log += d; });
// wrangler 가 띄운 런타임까지 함께 내립니다. 남아 있으면 다음 시험이 옛 서버를 보게 됩니다.
const stop = () => { try { process.kill(-dev.pid, 'SIGTERM'); } catch { /* 이미 내려갔습니다 */ } model.close(); };

let up = false;
for (let i = 0; i < 90 && !up; i++) {
  await sleep(500);
  try { up = (await fetch(BASE + '/health')).ok; } catch { /* 아직 뜨는 중 */ }
}
if (!up) { console.log('서버가 뜨지 않았습니다.\n' + log.slice(-2000)); stop(); process.exit(1); }

let jar = '';
async function call(method, path, body, opt = {}) {
  const headers = { ...(opt.headers || {}) };
  if (method !== 'GET' && !opt.noMark) headers['x-glim'] = '1';
  if (body !== undefined) headers['content-type'] = 'application/json';
  if (jar && !opt.noCookie) headers.cookie = jar;
  const res = await fetch(BASE + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const set = res.headers.get('set-cookie');
  if (set && !opt.keepJar) jar = set.split(';')[0];
  const text = await res.text();
  let data = null;
  try { data = JSON.parse(text); } catch { /* 글 그대로 */ }
  return { status: res.status, data, text, res };
}

/** 안경이 하듯 부릅니다. 받은 조각들을 풀어서 돌려줍니다. */
let mid = 1000;
async function glasses(key, message, user = 'U1') {
  const body = { message_id: String(++mid), agent_id: 'agent-1', user_id: user, message, metadata: { language: 'ko-KR', location: '서울 서대문구', current_time: '2026-12-06 12:00:00', weather: '맑음', battery: '80' } };
  const res = await fetch(BASE + '/agent/sse', { method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + key }, body: JSON.stringify(body) });
  const raw = await res.text();
  const frames = raw.split('\n\n').filter((f) => f.startsWith('event:message')).map((f) => JSON.parse(f.split('\ndata:')[1]));
  return { status: res.status, raw, frames, text: frames.filter((f) => f.type === 'answer').map((f) => f.answer_stream).join(''), mid: String(mid) };
}
const say = (key, text, user) => glasses(key, [{ role: 'user', type: 'text', text, image_url: null }], user);
const settle = () => sleep(700); // 답을 보낸 뒤에 하는 일(제목·요약)이 끝나기를 기다립니다

try {
  // ── 화면과 문지기
  const page = await call('GET', '/');
  ok('화면이 뜬다', page.status === 200 && page.res.headers.get('content-type').includes('text/html') && page.res.headers.get('content-security-policy').includes("frame-ancestors 'none'"));
  eq('아직 주인이 없다', (await call('GET', '/api/state')).data, { claimed: false, authed: false, reenter: true });
  eq('들어오기 전에는 못 본다', (await call('GET', '/api/rooms')).status, 401);
  eq('틀린 코드', (await call('POST', '/api/claim', { code: '아무거나' })).status, 403);
  eq('표시 없는 요청은 받지 않는다', (await call('POST', '/api/claim', { code: '첫-코드-123' }, { noMark: true })).status, 403);
  const claim = await call('POST', '/api/claim', { code: '첫-코드-123' });
  ok('맞는 코드로 주인이 된다', claim.status === 200 && jar.startsWith('glim=glw_') && /HttpOnly; Secure; SameSite=Strict/.test(claim.res.headers.get('set-cookie')));
  let st = (await call('GET', '/api/state')).data;
  eq('들어온 뒤', [st.claimed, st.authed, st.model.set, st.prefs.route, st.counts], [true, true, false, 'off', { rooms: 0, turns: 0 }]);

  // ── 안경 열쇠
  const ak = (await call('POST', '/api/keys', { kind: 'agent', label: '내 안경' })).data;
  ok('안경 열쇠', ak.secret.startsWith('gla_') && ak.url === BASE + '/agent/sse');
  eq('열쇠 없이', (await glasses('', [{ role: 'user', type: 'text', text: '안녕' }])).status, 401);
  eq('틀린 열쇠', (await say('gla_wrong', '안녕')).status, 401);
  eq('GET 은 받지 않는다', (await fetch(BASE + '/agent/sse', { headers: { authorization: 'Bearer ' + ak.secret } })).status, 405);
  const none = await say(ak.secret, '안녕');
  ok('모델이 없을 때의 말', none.text.includes('모델이 연결되지 않았습니다') && none.frames.at(-1).is_finish === true);

  // ── 모델 넣기
  eq('이상한 주소', (await call('PUT', '/api/settings', { model: { url: 'ftp://x', model: 'm' } })).status, 400);
  const setm = (await call('PUT', '/api/settings', { model: { url: `http://127.0.0.1:${MODEL_PORT}/v1`, model: 'fake-big', fast: 'fake-small', key: 'sk-test-1234' } })).data;
  // 아래 시험들은 '주제마다 저절로 나누기'에서 합니다. 기본값('한 방에서 계속')은 뒤에서 따로 봅니다.
  await call('PUT', '/api/settings', { prefs: { route: 'idle' } });
  eq('모델 설정이 보이는 꼴', [setm.model.set, setm.model.kind, setm.model.key, setm.model.tail, JSON.stringify(setm).includes('sk-test')], [true, 'openai', true, '1234', false]);
  eq('연결 시험', (await call('POST', '/api/test', {})).data.ok, true);
  eq('모델에 간 열쇠', seen.at(-1).auth, 'Bearer sk-test-1234');

  // ── 첫 말: 방이 생기고, 제목이 붙는다
  const a1 = await say(ak.secret, '제주도 3월 날씨 어때?');
  ok('규격: event:message 로 시작', a1.raw.includes('event:message\ndata:{') && !/^data:/m.test(a1.raw.replace(/event:message\ndata:/g, '')));
  ok('규격: 받은 번호를 그대로', a1.frames.every((f) => f.message_id === a1.mid && f.agent_id === 'agent-1' && f.role === 'agent'));
  eq('규격: 마지막만 끝 표시', a1.frames.map((f) => f.is_finish).filter(Boolean).length, 1);
  ok('규격: 끝 조각이 마지막', a1.frames.at(-1).is_finish === true);
  eq('답', a1.text, '답: 제주도 3월 날씨 어때? (말 1개)');
  let q = seen.findLast((s) => s.system.includes('귀로 듣고') && s.lastText.includes('제주도 3월'));
  ok('안경용 지시', q.system.includes('귀로 듣고 작은 렌즈로') && q.system.includes('서울 서대문구') && q.max === 440);
  await settle();
  let rooms = (await call('GET', '/api/rooms')).data.rooms;
  eq('방 하나, 제목은 모델이 지음', [rooms.length, rooms[0].title, rooms[0].n, rooms[0].auto_title], [1, '제주 3월 여행', 2, 0]);
  const jeju = rooms[0].id;
  eq('제목 짓기는 가벼운 모델로', seen.find((s) => s.system.includes('제목을 짓는다')) && true, true);

  // ── 맥락이 이어진다
  const a2 = await say(ak.secret, '그럼 옷은 어떻게 입어?');
  q = seen.at(-1);
  eq('앞말이 함께 간다', q.msgs.map((m) => [m.role, m.content]), [['user', '제주도 3월 날씨 어때?'], ['assistant', '답: 제주도 3월 날씨 어때? (말 1개)'], ['user', '그럼 옷은 어떻게 입어?']]);
  ok('방 이름이 지시에', q.system.includes('이 방: 제주 3월 여행'));
  eq('같은 방에 쌓인다', a2.text, '답: 그럼 옷은 어떻게 입어? (말 3개)');

  // ── 말로 방 다루기
  eq('새 방', (await say(ak.secret, '새 방 코딩')).text, '코딩 방을 열었습니다. 말씀하세요.');
  const beforeCmd = seen.length;
  eq('방 목록', (await say(ak.secret, '방 목록 알려 줘')).text, '방이 2개 있습니다. 코딩, 제주 3월 여행.');
  eq('지금 방', (await say(ak.secret, '지금 무슨 방이야')).text, '지금은 코딩 방입니다.');
  eq('명령은 모델을 부르지 않는다', seen.length, beforeCmd);
  await say(ak.secret, '파이썬 리스트 정렬은?');
  q = seen.at(-1);
  eq('새 방은 맥락이 따로', [q.msgs.length, q.system.includes('이 방: 코딩')], [1, true]);
  eq('방 바꾸기', (await say(ak.secret, '제주 방으로 가자')).text, '제주 3월 여행 방입니다.');
  await say(ak.secret, '숙소는 어디가 좋아?');
  eq('돌아온 방의 맥락', seen.at(-1).msgs.length, 5);
  eq('이전 방', (await say(ak.secret, '이전 방')).text, '코딩 방입니다.');
  eq('없는 방은 새로', (await say(ak.secret, '운동 방으로')).text, '운동 방이 없어서 새로 열었습니다. 말씀하세요.');
  eq('이름 바꾸기', (await say(ak.secret, '방 이름 헬스로 바꿔 줘')).text, '방 이름을 헬스로 바꿨습니다.');
  ok('뜻이 흐린 말은 물음으로', (await say(ak.secret, '회사 방 열어')).text.startsWith('답: 회사 방 열어'));
  rooms = (await call('GET', '/api/rooms')).data.rooms;
  eq('방 이름들', rooms.map((r) => r.title).sort(), ['제주 3월 여행', '코딩', '헬스']);
  const gym = rooms.find((r) => r.title === '헬스').id, coding = rooms.find((r) => r.title === '코딩').id;

  // 방금 것 옮기기: 헬스 방에 잘못 들어간 말을 코딩 방으로
  eq('옮기기', (await say(ak.secret, '이거 코딩 방으로 옮겨 줘')).text, '방금 대화를 코딩 방으로 옮겼습니다. 여기서 이어 가세요.');
  eq('옮긴 뒤 헬스 방', (await call('GET', `/api/rooms/${gym}/turns`)).data.turns.length, 0);
  eq('옮긴 뒤 코딩 방', (await call('GET', `/api/rooms/${coding}/turns`)).data.turns.map((t) => t.text).slice(-2), ['회사 방 열어', '답: 회사 방 열어 (말 1개)']);

  // ── 기억해 둬
  eq('기억', (await say(ak.secret, '기억해 둬 나는 땅콩을 못 먹어')).text, '기억해 두었습니다. 나는 땅콩을 못 먹어');
  eq('메모', (await call('GET', '/api/memo')).data.memo, '- 나는 땅콩을 못 먹어');
  await say(ak.secret, '간식 추천해 줘');
  ok('메모가 지시에 들어간다', seen.at(-1).system.includes('사용자에 대한 메모:\n- 나는 땅콩을 못 먹어'));

  // ── 영상으로 묻기: 1초마다 찍은 여러 장을 한 번에 (최대 8장)
  {
    const px = 'data:image/jpeg;base64,' + Buffer.from('frame').toString('base64');
    const msg = [{ role: 'user', type: 'text', text: '[안경 카메라로 10초 동안 1초마다 찍은 사진 10장입니다.]\n지금 뭐 하는 거야?', image_url: null }];
    for (let i = 0; i < 10; i++) msg.push({ role: 'user', type: 'image', text: '', image_url: px });
    const v = await glasses(ak.secret, msg);
    ok('영상으로 묻기: 여러 장이 모델에 간다', v.status === 200 && seen.at(-1).imgN === 8, JSON.stringify({ st: v.status, n: seen.at(-1).imgN }));
  }

  // ── 눈앞을 묻는 말 → 사진 부탁 → 사진이 오면 그 물음으로 답
  const p1 = await say(ak.secret, '이게 뭐야');
  eq('사진 부탁', [p1.frames.map((f) => f.type), p1.frames[0].tool_call.command, p1.frames.at(-1).is_finish, p1.text], [['tool_call', 'tool_call'], 'take_photo', true, '']);
  const beforePic = seen.length;
  const p2 = await glasses(ak.secret, [{ role: 'user', type: 'image', text: '', image_url: 'data:image/jpeg;base64,/9j/4AAQSkZJRg==' }]);
  q = seen.at(-1);
  eq('사진과 기다리던 물음', [seen.length - beforePic, q.hasImage, q.lastText], [1, true, '이게 뭐야']);
  eq('꾸밈을 걷어 낸 답', p2.text, '사진에는 초록색 표지판이 보입니다.');
  const lastTurns = (await call('GET', `/api/rooms/${coding}/turns`)).data.turns.slice(-2);
  eq('사진은 두지 않고 표시만', [lastTurns[0].text, lastTurns[0].pic, lastTurns[1].text], ['이게 뭐야', 1, '사진에는 초록색 표지판이 보입니다.']);

  // ── 방 고르기
  // 처음 말을 거는 사람(지금 방이 없음): 있는 방 가운데서 고른다
  await say(ak.secret, '렌터카 보험은 꼭 들어야 해?', 'U2');
  const route = seen.findLast((s) => s.system.includes('어느 방 이야기인지'));
  ok('방 고르는 물음', route.lastText.includes('제주 3월 여행') && route.lastText.includes('렌터카 보험') && route.max === 40);
  eq('고른 방에 쌓인다', (await call('GET', `/api/rooms/${jeju}/turns`)).data.turns.at(-2).text, '렌터카 보험은 꼭 들어야 해?');
  // 어느 방도 아니면 새 방
  await say(ak.secret, '주식 공부를 시작하려는데', 'U3');
  rooms = (await call('GET', '/api/rooms')).data.rooms;
  ok('새 이야기는 새 방', rooms.some((r) => r.title === '주식 공부'));
  // 말할 때마다 고르기: 코딩 방에 있다가 제주 이야기를 하면 알리고 옮겨 간다
  eq('고르는 방식 바꾸기', (await call('PUT', '/api/settings', { prefs: { route: 'always', length: 'short' } })).data.prefs.route, 'always');
  const hop = await say(ak.secret, '렌터카 반납은 몇 시까지야?');
  ok('옮겨 간다고 알린다', hop.text.startsWith('제주 3월 여행 방에서 이어 갑니다. 답: 렌터카 반납'), hop.text);
  eq('알리는 말은 적어 두지 않는다', (await call('GET', `/api/rooms/${jeju}/turns`)).data.turns.at(-1).text.startsWith('답: 렌터카 반납'), true);
  eq('짧게 답하기', seen.at(-1).max, 180);
  const stay = await say(ak.secret, '렌터카 주유는?');
  ok('같은 방이면 알리지 않는다', stay.text.startsWith('답: 렌터카 주유'));
  await call('PUT', '/api/settings', { prefs: { route: 'idle', length: 'normal' } });
  eq('목소리 고르기', (await call('PUT', '/api/settings', { prefs: { voice: 'sage' } })).data.prefs.voice, 'sage');
  eq('모르는 목소리는 받지 않는다', (await call('PUT', '/api/settings', { prefs: { voice: 'robot' } })).data.prefs.voice, 'sage');
  await call('PUT', '/api/settings', { prefs: { voice: 'nova' } });

  // ── 길어지면 요약에 접어 넣는다
  for (let i = 0; i < 4; i++) { await say(ak.secret, `길게 설명해 줘 ${i}`); await settle(); }
  await settle();
  const jr = (await call('GET', `/api/rooms/${jeju}`)).data.room;
  ok('요약이 생긴다', jr.summary.startsWith('요약입니다.') && jr.summed > 0, JSON.stringify(jr));
  const sumAsk = seen.findLast((s) => s.system.includes('지금까지를 다음 대화에서'));
  ok('요약 물음에 오간 말', sumAsk.lastText.includes('사용자: 제주도 3월 날씨 어때?') && sumAsk.lastText.includes('방 제목: 제주 3월 여행'));
  await say(ak.secret, '그래서 결론은?');
  q = seen.at(-1);
  ok('요약이 지시에 들어가고, 접힌 말은 빠진다', q.system.includes('이 방의 지금까지:\n요약입니다.') && !JSON.stringify(q.msgs).includes('제주도 3월 날씨 어때?') && q.msgs[0].role === 'user');

  // ── 휴대폰에서 이어 쓰기
  const web = await call('POST', `/api/rooms/${jeju}/ask`, { text: '휴대폰에서 이어서 물어봐' });
  const lines = web.text.split('\n\n').filter((l) => l.startsWith('data: ')).map((l) => JSON.parse(l.slice(6)));
  ok('휴대폰 답이 흘러온다', lines.filter((l) => l.delta).map((l) => l.delta).join('').startsWith('답: 휴대폰에서 이어서 물어봐') && lines.at(-1).done === true && lines.at(-1).room === jeju);
  q = seen.at(-1);
  ok('휴대폰용 지시와 같은 맥락', q.system.includes('휴대폰에서 이어 쓰고') && q.system.includes('요약입니다.') && q.max === 1400);
  eq('어디서 한 말인지', (await call('GET', `/api/rooms/${jeju}/turns`)).data.turns.at(-1).via, '휴대폰');
  eq('빈 말은 받지 않는다', (await call('POST', `/api/rooms/${jeju}/ask`, { text: '  ' })).status, 400);
  const made = (await call('POST', '/api/rooms', {})).data.room;
  eq('휴대폰에서 연 방', [made.title, made.auto_title], ['새 방', 1]);

  // ── 방 손보기, 찾기, 내보내기
  eq('이름·고정', (({ title, pinned }) => [title, pinned])((await call('PATCH', `/api/rooms/${made.id}`, { title: '  장보기  ', pinned: true })).data.room), ['장보기', 1]);
  eq('고정한 방이 맨 위', (await call('GET', '/api/rooms')).data.rooms[0].title, '장보기');
  const found = (await call('GET', '/api/search?q=' + encodeURIComponent('렌터카'))).data;
  ok('찾기', found.turns.length >= 3 && found.turns.every((t) => t.text.includes('렌터카')) && found.turns[0].title === '제주 3월 여행');
  eq('짧은 말은 찾지 않는다', (await call('GET', '/api/search?q=a')).data, { turns: [], rooms: [] });
  eq('찾는 말의 기호는 글자로', (await call('GET', '/api/search?q=' + encodeURIComponent('%%'))).data.turns.length, 0);
  const exp = await call('GET', `/api/rooms/${jeju}/export`);
  ok('내보내기', exp.text.startsWith('# 제주 3월 여행') && exp.text.includes('제주도 3월 날씨 어때?') && exp.res.headers.get('content-disposition').includes('.md'));
  const t0 = (await call('GET', `/api/rooms/${coding}/turns`)).data.turns;
  await call('POST', `/api/turns/${t0[0].id}/move`, { room: made.id });
  eq('말 하나 옮기기', (await call('GET', `/api/rooms/${made.id}/turns`)).data.turns.map((t) => t.id), [t0[0].id]);
  await call('DELETE', `/api/turns/${t0[0].id}`);
  eq('말 하나 지우기', (await call('GET', `/api/rooms/${made.id}/turns`)).data.turns.length, 0);
  eq('방 지우기', [(await call('DELETE', `/api/rooms/${made.id}`)).status, (await call('GET', `/api/rooms/${made.id}`)).status], [200, 404]);
  eq('메모 고치기', [(await call('PUT', '/api/memo', { memo: '- 고친 메모' })).status, (await call('GET', '/api/memo')).data.memo], [200, '- 고친 메모']);

  // ── 다른 대화 서비스가 읽고 쓰는 길 (MCP)
  const mk = (await call('POST', '/api/keys', { kind: 'mcp', label: '내 대화 앱' })).data;
  ok('연결 주소', mk.url.startsWith(BASE + '/mcp/glm_') && !mk.secret);
  const mcp = async (body, url = mk.url, method = 'POST') => {
    const res = await fetch(url, { method, headers: { 'content-type': 'application/json', accept: 'application/json, text/event-stream' }, body: method === 'POST' ? JSON.stringify(body) : undefined });
    const text = await res.text();
    return { status: res.status, data: text ? JSON.parse(text) : null };
  };
  eq('틀린 주소', (await mcp({ jsonrpc: '2.0', id: 1, method: 'ping' }, BASE + '/mcp/glm_nope')).status, 401);
  eq('GET 은 받지 않는다', (await mcp(null, mk.url, 'GET')).status, 405);
  const init = (await mcp({ jsonrpc: '2.0', id: 1, method: 'initialize', params: { protocolVersion: '2025-03-26', capabilities: {}, clientInfo: { name: 't', version: '1' } } })).data;
  eq('인사', [init.result.protocolVersion, init.result.serverInfo.name, !!init.result.capabilities.tools], ['2025-03-26', 'glim-rooms', true]);
  eq('모르는 판은 가장 새 판으로', (await mcp({ jsonrpc: '2.0', id: 2, method: 'initialize', params: { protocolVersion: '1999-01-01' } })).data.result.protocolVersion, '2025-06-18');
  eq('알림에는 답하지 않는다', (await mcp({ jsonrpc: '2.0', method: 'notifications/initialized' })).status, 202);
  eq('도구 목록', (await mcp({ jsonrpc: '2.0', id: 3, method: 'tools/list' })).data.result.tools.map((t) => t.name), ['rooms_list', 'room_read', 'rooms_search', 'room_note', 'glasses_photo', 'glasses_video', 'glasses_get', 'glasses_message', 'memo_read', 'memo_add']);
  const callTool = async (name, args) => (await mcp({ jsonrpc: '2.0', id: 9, method: 'tools/call', params: { name, arguments: args } })).data.result;
  ok('방 목록 읽기', (await callTool('rooms_list', {})).content[0].text.includes('제주 3월 여행'));
  const read = await callTool('room_read', { room: '제주', limit: 4 });
  ok('방 읽기(제목으로)', read.isError === false && read.content[0].text.includes('지금까지: 요약입니다.') && read.content[0].text.includes('사용자: 휴대폰에서 이어서 물어봐'));
  ok('찾기 도구', (await callTool('rooms_search', { query: '렌터카' })).content[0].text.includes('제주 3월 여행'));
  eq('글 남기기', (await callTool('room_note', { text: '밖에서 정리한 일정입니다.' })).content[0].text, '받은 글 방에 남겼습니다.');
  rooms = (await call('GET', '/api/rooms')).data.rooms;
  const inbox = rooms.find((r) => r.title === '받은 글');
  eq('받은 글 방', [(await call('GET', `/api/rooms/${inbox.id}/turns`)).data.turns.map((t) => [t.role, t.via, t.text])], [[['agent', '밖에서', '밖에서 정리한 일정입니다.']]]);
  await callTool('room_note', { text: '둘째 글' });
  eq('받은 글 방은 하나', (await call('GET', '/api/rooms')).data.rooms.filter((r) => r.title === '받은 글').length, 1);
  await callTool('memo_add', { text: '아침형 인간' });
  eq('메모 도구', (await callTool('memo_read', {})).content[0].text, '- 고친 메모\n- 아침형 인간');
  eq('없는 방', (await callTool('room_read', { room: 'zzzz' })).isError, true);
  eq('모르는 도구', (await mcp({ jsonrpc: '2.0', id: 4, method: 'tools/call', params: { name: 'rm_rf', arguments: {} } })).data.error.code, -32602);
  eq('모르는 일', (await mcp({ jsonrpc: '2.0', id: 5, method: 'resources/list' })).data.error.code, -32601);
  // ── 안경 받은 편지함: 밖에서 사진을 부탁하고, 안경이 찍어 올린다
  {
    const box = async (path, opt = {}, k = ak.secret) => { const r = await fetch(BASE + path, { ...opt, headers: { authorization: 'Bearer ' + k, ...(opt.headers || {}) } }); return { status: r.status, data: await r.json() }; };
    eq('편지함은 안경 열쇠로만', (await box('/agent/inbox', {}, 'gla_wrong')).status, 401);
    eq('처음엔 비었다', (await box('/agent/inbox')).data.items, []);
    ok('편지함에 새 판 알림', 'latest' in (await box('/agent/inbox')).data);
    {
      const sent = await call('POST', '/api/glasses/note', { text: '우유, 달걀, 두부' });
      ok('휴대폰에서 렌즈로 글을 보낸다', sent.status === 200 && sent.data.ok && sent.data.id, JSON.stringify(sent));
      const n = (await box('/agent/inbox')).data.items[0];
      ok('안경 편지함에 뜬다', n && n.kind === 'note' && n.text === '우유, 달걀, 두부' && n.from === '휴대폰', JSON.stringify(n));
      eq('확인하면 빠진다', (await box(`/agent/inbox/${n.id}?do=seen`, { method: 'POST' })).status, 200);
      eq('빈 글은 거절', (await call('POST', '/api/glasses/note', { text: '  ' })).status, 400);
      eq('편지함이 다시 빈다', (await box('/agent/inbox')).data.items, []);
    }
    {
      // JASYNQ 연결 코드: 휴대폰이 넣고 안경이 한 번 받아 간다
      eq('틀린 코드는 거절', (await call('POST', '/api/glasses/jasynq', { code: 'ABC' })).status, 400);
      eq('헷갈리는 글자도 거절', (await call('POST', '/api/glasses/jasynq', { code: 'ABCDE-FGHJ0' })).status, 400);
      eq('코드를 넣는다', (await call('POST', '/api/glasses/jasynq', { code: 'abcde fghjk' })).status, 200);
      eq('안경 편지함에 표시', (await box('/agent/inbox')).data.jasynq, true);
      const claim = await box('/agent/jasynq', { method: 'POST' });
      ok('안경이 받아 간다', claim.status === 200 && claim.data.code === 'ABCDE-FGHJK', JSON.stringify(claim));
      eq('한 번만 준다', (await box('/agent/jasynq', { method: 'POST' })).status, 404);
      eq('표시가 꺼진다', (await box('/agent/inbox')).data.jasynq, false);
      eq('기능 표시는 기본 꺼짐', (await call('GET', '/api/state')).data.jasynq, false);
    }
    const jpeg = new Uint8Array(3000).map((_, i) => (i * 7) % 256); jpeg.set([0xff, 0xd8, 0xff], 0);
    // 부탁한 쪽은 기다리고, 그 사이 안경이 목록을 보고 찍어 올린다
    const asking = callTool('glasses_photo', { why: '책상 위 보드 배선 찍어 주세요', wait_seconds: 12 });
    let seenItem = null;
    for (let i = 0; i < 20 && !seenItem; i++) { await new Promise((r) => setTimeout(r, 300)); seenItem = (await box('/agent/inbox')).data.items[0]; }
    ok('안경에 부탁이 뜬다', seenItem && seenItem.kind === 'photo' && seenItem.why === '책상 위 보드 배선 찍어 주세요' && seenItem.from === '내 대화 앱', JSON.stringify(seenItem));
    eq('사진 올리기', (await box(`/agent/inbox/${seenItem.id}?do=photo`, { method: 'POST', headers: { 'content-type': 'image/jpeg' }, body: jpeg })).status, 200);
    const got1 = await asking;
    ok('부탁한 쪽이 사진을 받는다', got1.isError === false && got1.content[1].type === 'image' && got1.content[1].mimeType === 'image/jpeg' && Buffer.from(got1.content[1].data, 'base64').equals(Buffer.from(jpeg)), JSON.stringify(got1).slice(0, 200));
    eq('찍은 뒤엔 목록에서 빠진다', (await box('/agent/inbox')).data.items.length, 0);
    eq('같은 부탁에 두 번 못 올린다', (await box(`/agent/inbox/${seenItem.id}?do=photo`, { method: 'POST', body: jpeg })).status, 410);
    const later = await callTool('glasses_get', { id: seenItem.id, wait_seconds: 0 });
    eq('나중에 다시 받아도 같은 사진', later.content[1].data, got1.content[1].data);
    // 기다리지 않는 부탁, 그리고 넘기기
    const quick = await callTool('glasses_photo', { why: '냉장고 안', wait_seconds: 0 });
    const qid = quick.content[0].text.match(/id ([a-z0-9]+)/)[1];
    ok('기다리지 않으면 id 를 준다', quick.content[0].text.includes('아직 찍지 않았습니다'));
    eq('넘기기', (await box(`/agent/inbox/${qid}?do=skip`, { method: 'POST' })).status, 200);
    ok('넘긴 것을 알려 준다', (await callTool('glasses_get', { id: qid })).content[0].text.includes('넘겼습니다'));
    eq('빈 부탁은 안 된다', (await callTool('glasses_photo', { why: '  ' })).isError, true);
    eq('없는 부탁', (await callTool('glasses_get', { id: 'zzzzzzzz', wait_seconds: 0 })).isError, true);
    // 그림을 못 받는 곳을 위해 글로 풀어 준다
    const desc = await callTool('glasses_get', { id: seenItem.id, wait_seconds: 0, describe: true });
    ok('사진 풀이', desc.content[0].text.includes('사진 풀이:') && desc.content[0].text.includes('초록색 표지판'), desc.content[0].text);
    ok('묻지 않으면 풀지 않는다', !later.content[0].text.includes('사진 풀이'));
    const anno = (await mcp({ jsonrpc: '2.0', id: 3, method: 'tools/list' })).data.result.tools;
    eq('읽기 도구 표시', anno.filter((t) => t.annotations.readOnlyHint).map((t) => t.name), ['rooms_list', 'room_read', 'rooms_search', 'glasses_get', 'memo_read']);
    // 영상: 1초마다 한 장, 그동안 한 말
    const vid = callTool('glasses_video', { why: '프린터가 종이 먹는 순간', seconds: 30, wait_seconds: 12 });
    let vItem = null;
    for (let i = 0; i < 20 && !vItem; i++) { await new Promise((r) => setTimeout(r, 300)); vItem = (await box('/agent/inbox')).data.items.find((x) => x.kind === 'video'); }
    eq('영상 부탁이 뜬다(초는 15까지)', [vItem && vItem.why, vItem && vItem.seconds], ['프린터가 종이 먹는 순간', 15]);
    const f64 = Buffer.from(jpeg).toString('base64');
    eq('사진이 빈 영상은 거절', (await box(`/agent/inbox/${vItem.id}?do=video`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ frames: [] }) })).status, 400);
    eq('너무 많은 사진은 거절', (await box(`/agent/inbox/${vItem.id}?do=video`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ frames: Array(16).fill(f64) }) })).status, 413);
    eq('영상 올리기', (await box(`/agent/inbox/${vItem.id}?do=video`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ frames: [f64, f64, f64], said: '여기서 걸려요', every: 1 }) })).status, 200);
    const v = await vid;
    ok('부탁한 쪽이 사진들과 말을 받는다', v.content.length === 4 && v.content.slice(1).every((c) => c.type === 'image') && v.content[0].text.includes('3장') && v.content[0].text.includes('여기서 걸려요'), JSON.stringify(v.content[0]));
    // 안경의 연결 점검
    eq('점검은 안경 열쇠로만', (await box('/agent/check', {}, 'gla_wrong')).status, 401);
    const ck = (await box('/agent/check?deep=1')).data;
    ok('점검: 모델·받아 적기', ck.ok && ck.model.set && ck.model.kind === 'openai' && ck.hear === true && ck.model.ok === true && typeof ck.model.ms === 'number' && ck.latest === '0.9.0', JSON.stringify(ck));
    // 안경이 겪은 문제를 적어 두고 휴대폰에서 본다
    eq('기록은 안경 열쇠로만', (await box('/agent/log', { method: 'POST', body: '{}' }, 'gla_wrong')).status, 401);
    eq('기록 남기기', (await box('/agent/log', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ items: [{ kind: 'crash', text: 'java.lang.IllegalStateException: x', app: '1.0 (42)' }, { kind: 'weird', text: '받아 적기 실패 502' }, { text: '' }] }) })).status, 200);
    const lg = (await call('GET', '/api/logs')).data;
    eq('휴대폰에서 기록 보기', lg.logs.map((l) => [l.kind, l.text]), [['error', '받아 적기 실패 502'], ['crash', 'java.lang.IllegalStateException: x']]);
    ok('안경이 열려 있던 때', lg.glasses.some((g) => g.at > Date.now() - 120000), JSON.stringify(lg.glasses));
    ok('새 판 알림', lg.latest === '0.9.0' && lg.apk.endsWith('glim-room.apk'), lg.latest);
    eq('기록 지우기', [(await call('DELETE', '/api/logs')).status, (await call('GET', '/api/logs')).data.logs.length], [200, 0]);
    // 기본값 '한 방에서 계속': 방을 저절로 만들지 않고, 다른 방의 말을 찾아 함께 보낸다
    await call('PUT', '/api/settings', { prefs: { route: 'off' } });
    const nRooms = (await call('GET', '/api/rooms')).data.rooms.length;
    eq('기본 방으로', (await say(ak.secret, '기본 방으로')).text, '기본 대화 방입니다.');
    await say(ak.secret, '파이썬 리스트 정렬은 어떻게 해?');
    await say(ak.secret, '주식 공부는 뭐부터 해?');
    const rs = (await call('GET', '/api/rooms')).data.rooms;
    eq('방이 저절로 늘지 않는다', rs.length, nRooms + 1);
    ok('기본 대화는 맨 위 고정', rs.find((r) => r.title === '기본 대화').pinned === 1);
    await say(ak.secret, '제주 렌터카 보험 다시 알려줘');
    const qa = seen.findLast((x) => x.system.includes('귀로 듣고') && x.lastText.includes('렌터카 보험 다시'));
    ok('다른 방에서 찾은 말', qa.system.includes('다른 방에서 찾은 말') && qa.system.includes('렌터카') && qa.system.includes('다른 방들:'), qa.system.slice(-600));
    // 방 합치기와 여러 방 지우기
    const r2 = (await call('GET', '/api/rooms')).data.rooms;
    const main = r2.find((r) => r.title === '기본 대화');
    const others = r2.filter((r) => r.id !== main.id && r.title !== '받은 글').slice(0, 1);
    const mg = (await call('POST', '/api/rooms/merge', { into: main.id, from: others.map((r) => r.id) })).data;
    ok('합치기', mg.ok && mg.moved >= 1 && mg.room.id === main.id, JSON.stringify(mg).slice(0, 200));
    ok('합친 방은 휴지통에', !(await call('GET', '/api/rooms')).data.rooms.some((r) => r.id === others[0].id));
    eq('합칠 방 없이', (await call('POST', '/api/rooms/merge', { into: main.id, from: [] })).status, 400);
    const tmp = (await call('POST', '/api/rooms', { title: '지울 방' })).data.room;
    eq('여러 방 지우기', (await call('POST', '/api/rooms/delete', { ids: [tmp.id] })).data.n, 1);
    // 같은 안경이 다시 잇기를 기다리면 휴대폰에 숫자 없이 뜬다
    const devHash = 'ab'.repeat(16);
    const ps1 = await (await fetch(BASE + '/pair/start', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ dev: devHash }) })).json();
    eq('처음 보는 안경은 새 안경으로', (await call('GET', '/api/pairs')).data.pairs.filter((x) => x.code === ps1.code).map((x) => x.known), [false]);
    await call('POST', '/api/pair', { code: ps1.code });
    const k1 = (await (await fetch(BASE + '/pair/poll?id=' + ps1.id, { headers: { 'x-pair': ps1.poll } })).json()).key;
    const ps2 = await (await fetch(BASE + '/pair/start', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ dev: devHash }) })).json();
    eq('다시 깐 안경은 예전 안경으로', (await call('GET', '/api/pairs')).data.pairs.filter((x) => x.code === ps2.code).map((x) => x.known), [true]);
    await call('POST', '/api/pair', { code: ps2.code });
    const k2 = (await (await fetch(BASE + '/pair/poll?id=' + ps2.id, { headers: { 'x-pair': ps2.poll } })).json()).key;
    eq('예전 열쇠는 거둔다', [(await box('/agent/inbox', {}, k1)).status, (await box('/agent/inbox', {}, k2)).status], [401, 200]);
    // 잠금: 이미 이은 안경만 다시 잇는다
    const startAs = (dev) => fetch(BASE + '/pair/start', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(dev ? { dev } : {}) });
    eq('잠근다', (await call('PUT', '/api/settings', { prefs: { pairLock: true } })).data.prefs.pairLock, true);
    eq('잠그면 처음 보는 안경은 거절', (await startAs('cd'.repeat(16))).status, 403);
    eq('알아볼 수 없는 안경도 거절', (await startAs('')).status, 403);
    eq('이은 적 있는 안경은 받는다', (await startAs(devHash)).status, 200);
    eq('푼다', (await call('PUT', '/api/settings', { prefs: { pairLock: false } })).data.prefs.pairLock, false);
    await call('PUT', '/api/settings', { prefs: { route: 'idle' } });
    // 렌즈에 글 띄우기
    eq('글 띄우기', (await callTool('glasses_message', { text: '배선 확인 끝났습니다. 빨간 선만 바꾸세요.' })).content[0].text.startsWith('안경에 띄웠습니다'), true);
    const note = (await box('/agent/inbox')).data.items[0];
    eq('안경이 글을 본다', [note.kind, note.text], ['note', '배선 확인 끝났습니다. 빨간 선만 바꾸세요.']);
    eq('본 글은 빠진다', [(await box(`/agent/inbox/${note.id}?do=seen`, { method: 'POST' })).status, (await box('/agent/inbox')).data.items.length], [200, 0]);
    eq('모르는 일', (await box(`/agent/inbox/${note.id}?do=eat`, { method: 'POST' })).status, 400);
  }
  eq('묶음 요청', (await mcp([{ jsonrpc: '2.0', id: 6, method: 'ping' }, { jsonrpc: '2.0', method: 'notifications/initialized' }])).data.length, 1);
  // 받은 글 방은 방 고르기의 후보가 아닙니다
  await say(ak.secret, '파이썬 딕셔너리는?', 'U4');
  ok('받은 글은 후보에서 빠진다', !seen.findLast((s) => s.system.includes('어느 방 이야기인지')).lastText.includes('받은 글'));

  // ── 안경 앱 짝짓기: 안경이 숫자를 띄우고, 휴대폰에서 그 숫자를 넣으면 안경이 열쇠를 받아 간다
  const ps = await (await fetch(BASE + '/pair/start', { method: 'POST' })).json();
  ok('짝짓기 시작', /^\d{6}$/.test(ps.code) && ps.poll.startsWith('glq_') && ps.minutes === 10);
  const poll = async (id = ps.id, secret = ps.poll) => (await (await fetch(BASE + '/pair/poll?id=' + id, { headers: { 'x-pair': secret } })).json());
  eq('아직 기다림', await poll(), { state: 'wait' });
  eq('받는 쪽 비밀이 틀리면', await poll(ps.id, 'glq_wrong'), { state: 'gone' });
  eq('들어오지 않은 사람은 못 붙인다', (await call('POST', '/api/pair', { code: ps.code }, { noCookie: true, keepJar: true })).status, 401);
  eq('틀린 숫자', (await call('POST', '/api/pair', { code: ps.code === '111111' ? '222222' : '111111' })).status, 404);
  eq('숫자가 아닌 것', (await call('POST', '/api/pair', { code: 'abc' })).status, 400);
  const pst = async (pid) => (await call('GET', '/api/pair/state?pid=' + pid)).data;
  const acc = (await call('POST', '/api/pair', { code: ps.code.slice(0, 3) + ' ' + ps.code.slice(3) })).data;
  ok('맞는 숫자', acc.ok === true && acc.pid === ps.id, JSON.stringify(acc));
  eq('휴대폰이 보는 진행: 수락', await pst(acc.pid), { state: 'accepted' });
  eq('수락한 숫자는 목록에서 빠진다', ((await call('GET', '/api/pairs')).data.pairs || []).some((x) => x.code === ps.code), false);
  eq('같은 숫자를 또 넣으면 없다', (await call('POST', '/api/pair', { code: ps.code })).status, 404);
  const got = await poll();
  ok('안경이 열쇠를 받는다', got.state === 'ready' && got.key.startsWith('gla_'));
  eq('휴대폰이 보는 진행: 안경이 받음', await pst(acc.pid), { state: 'delivered' });
  eq('응답이 끊겨도 다시 받을 수 있다', (await poll()).key, got.key);
  eq('받았다는 알림도 비밀이 맞아야', (await (await fetch(BASE + '/pair/done?id=' + ps.id, { method: 'POST', headers: { 'x-pair': 'glq_wrong' } })).json()), { ok: false });
  eq('받았다고 알림', (await (await fetch(BASE + '/pair/done?id=' + ps.id, { method: 'POST', headers: { 'x-pair': ps.poll } })).json()), { ok: true });
  eq('휴대폰이 보는 진행: 끝', await pst(acc.pid), { state: 'done' });
  eq('알린 뒤에는 열쇠를 다시 주지 않는다', await poll(), { state: 'gone' });
  eq('없는 짝짓기', await pst('nosuchpair00'), { state: 'gone' });
  eq('들어오지 않은 사람은 진행을 못 본다', (await call('GET', '/api/pair/state?pid=' + acc.pid, undefined, { noCookie: true, keepJar: true })).status, 401);
  const app = await fetch(BASE + '/agent/sse', { method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + got.key, 'x-glim-client': 'aiui' },
    body: JSON.stringify({ message_id: 'p1', agent_id: 'glim-aiui', user_id: 'U1', message: [{ role: 'user', type: 'text', text: '지금 무슨 방이야' }] }) });
  const appFrames = (await app.text()).split('\n\n').filter((f) => f.startsWith('event:message')).map((f) => JSON.parse(f.split('\ndata:')[1]));
  ok('안경 앱에는 방 이름을 덧붙인다', appFrames.at(-1).is_finish === true && typeof appFrames.at(-1).glim.room === 'string' && appFrames.at(-1).glim.room.length > 0 && !appFrames[0].glim, JSON.stringify(appFrames));
  ok('다른 곳에는 규격 그대로', !(await say(ak.secret, '지금 무슨 방이야')).frames.some((f) => 'glim' in f));
  {
    const view = async (path, k = got.key) => { const r = await fetch(BASE + path, { headers: { authorization: 'Bearer ' + k } }); return { status: r.status, data: await r.json() }; };
    eq('안경 열쇠 없이는 못 본다', (await view('/agent/rooms?user=U1', 'gla_wrong')).status, 401);
    const lr = (await view('/agent/rooms?user=U1')).data;
    ok('안경이 보는 방 목록', lr.rooms.length >= 3 && lr.rooms.some((r) => r.id === lr.current) && lr.rooms.every((r) => typeof r.title === 'string'), JSON.stringify(lr));
    const rc = (await view('/agent/recent?user=U1')).data;
    ok('안경이 보는 최근 대화', rc.room && rc.room.id === lr.current && rc.turns.length > 0 && rc.turns.length <= 8 && rc.turns.every((t) => t.role && t.text), JSON.stringify(rc).slice(0, 300));
    eq('처음 보는 사람은 빈 방', (await view('/agent/recent?user=nobody')).data, { room: null, turns: [] });
    eq('POST 는 받지 않는다', (await fetch(BASE + '/agent/rooms', { method: 'POST', headers: { authorization: 'Bearer ' + got.key } })).status, 405);
    // 받아 적기가 없는 안경: 녹음한 소리를 서버가 받아 적는다
    const wav = new Uint8Array(4000); wav.set([82, 73, 70, 70], 0);
    const hear = async (body, k = got.key, extra = {}) => { const r = await fetch(BASE + '/agent/hear', { method: 'POST', headers: { authorization: 'Bearer ' + k, 'content-type': 'audio/wav', 'x-lang': 'ko-KR', ...extra }, body }); return { status: r.status, data: await r.json() }; };
    const h = await hear(wav);
    eq('녹음을 받아 적는다', h, { status: 200, data: { text: '제주 날씨 어때' } });
    const hs = seen.filter((x) => x.url && x.url.endsWith('/audio/transcriptions')).at(-1);
    ok('모델에 제대로 넘긴다', hs && hs.hear && hs.lang === 'ko' && hs.auth === 'Bearer sk-test-1234', JSON.stringify(hs));
    eq('열쇠 없이는 못 맡긴다', (await hear(wav, 'gla_wrong')).status, 401);
    eq('너무 짧으면 빈 글', (await hear(new Uint8Array(10))).data, { text: '' });
    await hear(wav, got.key, { 'x-lang': 'auto' });
    const ha = seen.filter((x) => x.url && x.url.endsWith('/audio/transcriptions')).at(-1);
    ok('auto 면 말을 정하지 않는다', ha && ha.hear && ha.lang === undefined, JSON.stringify(ha));
    eq('너무 길면 거절', (await hear(new Uint8Array(4 * 1024 * 1024 + 10))).status, 413);
    eq('GET 은 받지 않는다', (await fetch(BASE + '/agent/hear', { headers: { authorization: 'Bearer ' + got.key } })).status, 405);
    // 보면서 번역: 카메라 한 장에서 글자를 읽어 옮긴다
    const readIt = async (body, k = got.key) => { const r = await fetch(BASE + '/agent/read', { method: 'POST', headers: { authorization: 'Bearer ' + k, 'content-type': 'application/json' }, body: JSON.stringify(body) }); return { status: r.status, data: await r.json() }; };
    const jpg = 'data:image/jpeg;base64,' + Buffer.from('fakejpeg').toString('base64');
    const rd = await readIt({ image: jpg });
    ok('사진 글자를 읽어 옮긴다', rd.status === 200 && rd.data.lines.length === 3 && rd.data.lines[0].src === 'EXIT' && rd.data.lines[0].to === '출구' && rd.data.lines[1].to === '미세요' && rd.data.lines[2].to === '' && typeof rd.data.ms === 'number', JSON.stringify(rd));
    ok('모델에 사진을 넘긴다', seen.at(-1).hasImage && seen.at(-1).system.includes('한국어 번역'), JSON.stringify(seen.at(-1)).slice(0, 200));
    eq('열쇠 없이는 못 읽힌다', (await readIt({ image: jpg }, 'gla_wrong')).status, 401);
    eq('사진 꼴이 아니면 거절', (await readIt({ image: 'http://x/y.jpg' })).status, 400);
    eq('너무 큰 사진은 거절', (await readIt({ image: 'data:image/jpeg;base64,' + 'A'.repeat(1_700_000) })).status, 413);
    // 휴대폰 소리 번역: 휴대폰이 열쇠를 받아 소리를 보내면 안경이 옮긴 글을 받는다
    eq('소리 번역은 들어와야 켠다', (await call('POST', '/api/live/start', {}, { noCookie: true, keepJar: true })).status, 401);
    const ls = await call('POST', '/api/live/start', { to: 'ko' });
    ok('소리 번역 열쇠를 준다', ls.status === 200 && ls.data.key.startsWith('glv_') && ls.data.base === BASE && ls.data.hours === 6, JSON.stringify(ls.data));
    const chunk = async (body, k = ls.data.key, extra = {}) => { const r = await fetch(BASE + '/live/chunk', { method: 'POST', headers: { authorization: 'Bearer ' + k, 'content-type': 'audio/wav', ...extra }, body }); return { status: r.status, data: await r.json() }; };
    const ck1 = await chunk(wav);
    eq('소리를 받아 적고 옮긴다', ck1, { status: 200, data: { text: '제주 날씨 어때', to: '제주 날씨는 어때요?' } });
    const lh = seen.filter((x) => x.url && x.url.endsWith('/audio/transcriptions')).at(-1);
    ok('들리는 말을 모르면 알아서 듣게 한다', lh && lh.hear && lh.lang === undefined, JSON.stringify(lh));
    eq('안경 열쇠로는 소리를 못 보낸다', (await chunk(wav, got.key)).status, 401);
    eq('짧은 토막은 그냥 넘긴다', (await chunk(new Uint8Array(10))).data, { text: '', to: '' });
    const lv = (await view('/agent/live')).data;
    ok('안경이 옮긴 글을 받는다', lv.on && lv.fresh && lv.n === 1 && lv.lines.length === 1 && lv.lines[0].to === '제주 날씨는 어때요?' && lv.lines[0].src === '제주 날씨 어때', JSON.stringify(lv));
    eq('본 줄 뒤만 받는다', (await view('/agent/live?since=1')).data.lines, []);
    eq('휴대폰 열쇠로는 안경 쪽을 못 본다', (await view('/agent/live', ls.data.key)).status, 401);
    ok('받은 편지함이 소리 번역을 알린다', (await view('/agent/inbox')).data.live === true);
    ok('휴대폰에서도 본다', (await call('GET', '/api/live')).data.lines.length === 1);
    eq('휴대폰 앱이 끈다', (await fetch(BASE + '/live/stop', { method: 'POST', headers: { authorization: 'Bearer ' + ls.data.key } })).status, 200);
    ok('끄면 편지함에서 사라진다', (await view('/agent/inbox')).data.live === false && (await view('/agent/live')).data.on === false);
    ok('휴대폰 화면에서도 끈다', (await call('POST', '/api/live/stop', {})).data.ok === true);
    // 한국어 목소리가 없는 안경: 서버가 답을 소리로 만들어 준다
    const sayIt = async (body, k = got.key) => { const r = await fetch(BASE + '/agent/say', { method: 'POST', headers: { authorization: 'Bearer ' + k, 'content-type': 'application/json' }, body: JSON.stringify(body) }); return { status: r.status, type: r.headers.get('content-type'), bytes: new Uint8Array(await r.arrayBuffer()) }; };
    const sv = await sayIt({ text: '**제주는** 맑아요.' });
    ok('글을 소리로 돌려준다', sv.status === 200 && sv.type === 'audio/mpeg' && sv.bytes[0] === 0xff && sv.bytes.length === 7, JSON.stringify({ ...sv, bytes: sv.bytes.length }));
    const ss = seen.filter((x) => x.url && x.url.endsWith('/audio/speech')).at(-1);
    ok('모델에 다듬은 글과 기본 목소리로 부탁한다', ss && ss.say.input === '제주는 맑아요.' && ss.say.voice === 'nova' && ss.auth === 'Bearer sk-test-1234', JSON.stringify(ss));
    eq('열쇠 없이는 못 맡긴다', (await sayIt({ text: '가' }, 'gla_wrong')).status, 401);
    eq('빈 글은 거절', (await sayIt({ text: '  ' })).status, 400);
    eq('GET 은 받지 않는다', (await fetch(BASE + '/agent/say', { headers: { authorization: 'Bearer ' + got.key } })).status, 405);
  }

  // ── 안경에 넣는 에이전트(aiui/)의 논리를 이 서버에 붙여 돌려 봅니다.
  // 안경의 실행 환경은 여기 없으므로 말 알아듣기·카메라·저장소는 흉내로 채웁니다. 화면 그리기는 보지 못합니다.
  {
    const ink = readFileSync(new URL('../../aiui/pages/index/index.ink', import.meta.url), 'utf8');
    const src = ink.split('<script setup>')[1].split('</script>')[0]
      .replace("import { BASE, LANG } from '../../config.js';", `const BASE = ${JSON.stringify(BASE)}, LANG = 'ko-KR';`);
    ok('에이전트 글에서 설정 줄을 찾았다', src.includes('const BASE = "http'));
    mkdirSync('.tmp', { recursive: true });
    writeFileSync('.tmp/agent.mjs', src);
    const box = new Map();
    globalThis.localStorage = { getItem: (k) => (box.has(k) ? box.get(k) : null), setItem: (k, v) => box.set(k, String(v)), removeItem: (k) => box.delete(k) };
    let nextSaid = '';
    globalThis.SpeechRecognition = class {
      start() { setTimeout(() => { if (nextSaid) this.onresult({ results: [Object.assign([{ transcript: nextSaid }], { isFinal: true })] }); this.onend(); }, 20); }
      stop() {} abort() {}
    };
    let shots = 0, tracksStopped = 0;
    const media = { getUserMedia: async () => ({ getVideoTracks: () => [{}], getTracks: () => [{ stop: () => { tracksStopped++; } }] }) };
    try { globalThis.navigator.mediaDevices = media; } catch { Object.defineProperty(globalThis, 'navigator', { value: { mediaDevices: media }, configurable: true }); }
    globalThis.ImageCapture = class { async takePhoto() { shots++; return new Blob([new Uint8Array([255, 216, 255, 224, 1, 2, 3])], { type: 'image/jpeg' }); } };
    const mod = await import(new URL('../.tmp/agent.mjs?' + Date.now(), import.meta.url));
    const page = Object.create(mod.default);
    page.data = { ...mod.default.data };
    page.setData = function (o) { Object.assign(this.data, o); };
    const until = async (cond, ms = 8000) => { const end = Date.now() + ms; while (Date.now() < end) { if (cond()) return true; await sleep(40); } return false; };
    const key = (code) => { const e = { code, prevented: false, preventDefault() { this.prevented = true; } }; page.onKeyDown(e); return e; };

    page.onLoad();
    ok('처음 열면 숫자를 띄운다', await until(() => /^\d{3} \d{3}$/.test(page.data.code)) && page.data.mode === 'pair', JSON.stringify(page.data));
    eq('짝이 없을 때 탭은 아무 일도 하지 않는다', [key('Enter').prevented, page.data.mode], [true, 'pair']);
    eq('휴대폰에서 숫자 넣기', (await call('POST', '/api/pair', { code: page.data.code })).data.ok, true);
    ok('열쇠를 받아 말할 준비가 된다', await until(() => page.data.mode === 'talk') && box.get('glim.rooms.key').startsWith('gla_') && page.data.hint.includes('탭: 말하기'));

    nextSaid = '렌터카 반납 전에 주유해야 해?';
    key('Enter');
    ok('탭하면 듣는다', page.data.state === '듣는 중');
    ok('들은 말을 보내고 답을 띄운다', await until(() => page.data.answer.startsWith('답: 렌터카 반납 전에 주유해야 해?') && page.data.state === '' && page.data.hint.includes('탭: 말하기')), JSON.stringify(page.data));
    ok('지금 방 이름이 뜬다', page.data.room.length > 0 && page.data.room !== '대화방', page.data.room);
    eq('들은 말도 남긴다', page.data.heard, '렌터카 반납 전에 주유해야 해?');

    nextSaid = '새 방 장보기';
    page.onVoiceWakeup({ preventDefault() { this.done = true; } });
    ok('부르는 말로도 듣고, 방 명령이 통한다', await until(() => page.data.answer === '장보기 방을 열었습니다. 말씀하세요.' && page.data.room === '장보기'), JSON.stringify(page.data));

    nextSaid = '이게 뭐야';
    key('Enter');
    ok('눈앞을 물으면 찍어서 다시 보낸다', await until(() => page.data.answer === '사진에는 초록색 표지판이 보입니다.' && page.data.hint.includes('탭: 말하기')) && shots === 1 && tracksStopped === 1, JSON.stringify([page.data, shots, tracksStopped]));
    ok('사진은 글자 주소로 간다', seen.at(-1).hasImage && seen.at(-1).lastText === '이게 뭐야');

    eq('쓸어서 넘기기', [key('ArrowDown').prevented, page.data.top, (key('ArrowUp'), page.data.top), (key('ArrowUp'), page.data.top)], [true, 110, 0, 0]);
    // 답을 기다리는 중에 탭하면 그만둔다
    nextSaid = '길게 설명해 줘';
    key('Enter');
    await until(() => page.data.state === '생각하는 중' || page.data.answer.length > 0);
    key('Enter');
    eq('기다리는 중의 탭은 그만두기', [page.data.guide, page.data.hint.includes('탭: 말하기')], ['그만두었습니다.', true]);
    nextSaid = '';
    key('Enter');
    ok('들린 말이 없으면 그렇게 알린다', await until(() => page.data.guide.includes('들린 말이 없습니다')));

    // 휴대폰에서 이 안경의 연결을 끊으면, 다음 말에서 다시 짝짓기로 돌아간다
    const mineKeys = (await call('GET', '/api/keys')).data.keys.filter((k) => k.label === '안경 앱');
    for (const k of mineKeys) await call('DELETE', '/api/keys/' + k.id);
    nextSaid = '아직 되나';
    key('Enter');
    ok('끊긴 열쇠는 버리고 다시 짝을 짓는다', await until(() => page.data.mode === 'pair' && /^\d{3} \d{3}$/.test(page.data.code)) && !box.has('glim.rooms.key'), JSON.stringify(page.data));
    page.onUnload();
  }

  // ── 모델이 거절할 때: 안경에는 말로 알린다
  await call('PUT', '/api/settings', { model: { key: 'BAD' } });
  const turnsBefore = (await call('GET', '/api/state')).data.counts.turns;
  const badKey = await say(ak.secret, '안녕');
  ok('열쇠가 틀리면 그렇게 말한다', badKey.text.includes('모델이 열쇠를 받아 주지 않습니다') && badKey.frames.at(-1).is_finish === true, badKey.raw);
  eq('연결 시험도 알린다', (await call('POST', '/api/test', {})).data.ok, false);
  eq('답을 못 받아도 물음은 남는다', (await call('GET', '/api/state')).data.counts.turns, turnsBefore + 1);
  // Anthropic 꼴로도 같은 길이 돕니다
  await call('PUT', '/api/settings', { model: { url: `http://127.0.0.1:${MODEL_PORT}`, kind: 'anthropic', key: 'ak-ant' } });
  const ant = await say(ak.secret, '다른 꼴로도 되나');
  q = seen.at(-1);
  ok('Anthropic 꼴', ant.text.startsWith('답: 다른 꼴로도 되나') && q.url === '/v1/messages' && q.auth === 'ak-ant' && typeof q.system === 'string');

  // ── 기록이 날아가지 않게
  {
    const before = (await call('GET', '/api/safety')).data;
    ok('보관 상태', before.counts.turns > 10 && before.copy.on === true && before.days === 30, JSON.stringify(before));

    // 같은 말이 두 번 오면 한 번만 적는다
    const same = { message_id: 'same-1', agent_id: 'agent-1', user_id: 'U1', message: [{ role: 'user', type: 'text', text: '같은 말 두 번' }] };
    const send = async () => (await (await fetch(BASE + '/agent/sse', { method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + ak.secret }, body: JSON.stringify(same) })).text());
    const textOf = (raw) => raw.split('\n\n').filter((f) => f.startsWith('event:message')).map((f) => JSON.parse(f.split('\ndata:')[1]).answer_stream).join('');
    const r1 = await send(), r2 = await send();
    ok('다시 온 같은 말에는 아까의 답', textOf(r1).startsWith('답: 같은 말 두 번') && textOf(r2) === textOf(r1), textOf(r2));
    eq('모델은 한 번만 부른다', seen.filter((x) => (x.lastText || '').endsWith('같은 말 두 번')).length, 1);
    eq('한 번만 적는다', (await call('GET', '/api/state')).data.counts.turns, before.counts.turns + 2);
    // 답이 오다 끊겨 같은 말을 다시 보내면, 물음은 한 번만 적힌다
    const cut = { message_id: 'cut-1', agent_id: 'agent-1', user_id: 'U1', message: [{ role: 'user', type: 'text', text: '끊겼다 다시 묻기' }] };
    const ctl = new AbortController();
    const half = await fetch(BASE + '/agent/sse', { method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + ak.secret }, body: JSON.stringify(cut), signal: ctl.signal });
    const rd = half.body.getReader(); await rd.read(); ctl.abort();
    await sleep(800);
    const n0 = (await call('GET', '/api/state')).data.counts.turns;
    const again2 = await (await fetch(BASE + '/agent/sse', { method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + ak.secret }, body: JSON.stringify(cut) })).text();
    ok('다시 보내면 답이 온다', textOf(again2).includes('끊겼다 다시 묻기'), textOf(again2));
    await sleep(300);
    const qs = (await call('GET', '/api/search?q=' + encodeURIComponent('끊겼다 다시 묻기'))).data.turns.filter((t) => t.role === 'user');
    eq('물음은 한 번만', qs.length, 1);
    ok('수가 맞다', (await call('GET', '/api/state')).data.counts.turns - n0 <= 1);

    // 지운 것은 휴지통에서 기다린다
    const victim = (await call('GET', '/api/rooms')).data.rooms.find((r) => r.title === '코딩');
    await call('DELETE', `/api/rooms/${victim.id}`);
    eq('지운 방은 보이지 않는다', (await call('GET', `/api/rooms/${victim.id}`)).status, 404);
    let tr = (await call('GET', '/api/trash')).data;
    eq('휴지통에 말과 함께 있다', tr.rooms.filter((r) => r.id === victim.id).map((r) => r.n), [victim.n]);
    ok('찾기에도 나오지 않는다', !(await call('GET', '/api/search?q=' + encodeURIComponent('파이썬'))).data.turns.some((t) => t.room === victim.id));
    eq('방 되살리기', (await call('POST', '/api/trash/restore', { room: victim.id })).status, 200);
    const again = (await call('GET', `/api/rooms/${victim.id}/turns`)).data.turns;
    eq('말까지 돌아온다', again.length, victim.n);
    await call('DELETE', `/api/turns/${again[0].id}`);
    tr = (await call('GET', '/api/trash')).data;
    ok('지운 말 하나도 휴지통에', tr.turns.some((t) => t.id === again[0].id) && tr.days === 30);
    await call('POST', '/api/trash/restore', { turn: again[0].id });
    eq('말 하나 되살리기', (await call('GET', `/api/rooms/${victim.id}/turns`)).data.turns[0].id, again[0].id);
    eq('없는 것은 되살릴 수 없다', (await call('POST', '/api/trash/restore', { room: 'nope1' })).status, 404);

    // 둘째 저장소의 사본
    ok('사본 맞추기', (await call('POST', '/api/copy/sync', {})).data.on === true);
    const cs = (await call('GET', '/api/safety')).data;
    ok('사본에 다 있다', cs.copy.turns >= cs.counts.turns && cs.copy.rooms >= cs.counts.rooms && cs.copy.at > 0, JSON.stringify(cs));
    eq('되돌릴 것이 없으면 그대로', (({ added, done }) => [added, done])((await call('POST', '/api/copy/restore', {})).data), [0, true]);
    eq('밤마다 도는 일', (await fetch(BASE + '/__scheduled?cron=17+18+*+*+*')).status, 200);

    // 통째로 내려받고, 다 지운 뒤, 다시 넣는다
    const dump = (await call('GET', '/api/export')).data;
    ok('내려받기', dump.app === 'glim-rooms' && dump.done === true && dump.rooms.length === cs.counts.rooms && dump.turns.length === cs.counts.turns && !/sk-test|ak-ant|gla_|glw_/.test(JSON.stringify(dump)), JSON.stringify([dump.rooms.length, dump.turns.length, cs.counts]));
    ok('내려받은 때를 적어 둔다', await (async () => { await sleep(300); return (await call('GET', '/api/safety')).data.exported > 0; })());
    await call('POST', '/api/wipe', { sure: '모두 지우기' });
    const wiped = (await call('GET', '/api/safety')).data;
    ok('모두 지워도 휴지통에 남는다', wiped.counts.turns === 0 && wiped.trash.turns >= dump.turns.length && wiped.copy.turns >= dump.turns.length, JSON.stringify(wiped));
    ok('메모도 휴지통에', (await call('GET', '/api/trash')).data.memo.memo === dump.memo);
    eq('확인 글 없이는 비우지 않는다', (await call('POST', '/api/trash/empty', { sure: 'x' })).status, 400);
    await call('POST', '/api/trash/empty', { sure: '휴지통 비우기' });
    const empty = (await call('GET', '/api/safety')).data;
    eq('비우면 사본에서도 지운다', [empty.counts, empty.trash, empty.copy.turns, empty.copy.rooms], [{ rooms: 0, turns: 0 }, { rooms: 0, turns: 0 }, 0, 0]);
    const back = (await call('POST', '/api/import', dump)).data;
    eq('가져오기', [back.rooms, back.turns], [dump.rooms.length, dump.turns.length]);
    eq('다시 가져와도 늘지 않는다', (({ rooms, turns }) => [rooms, turns])((await call('POST', '/api/import', dump)).data), [0, 0]);
    eq('가져온 뒤의 수', (await call('GET', '/api/state')).data.counts, cs.counts);
    eq('메모도 돌아온다', (await call('GET', '/api/memo')).data.memo, dump.memo);
    eq('남의 글은 받지 않는다', (await call('POST', '/api/import', { app: 'x' })).status, 400);
    await call('POST', '/api/copy/sync', {});
    eq('가져온 것이 사본에도 실린다', (await call('GET', '/api/safety')).data.copy.turns, dump.turns.length);
    eq('방의 말이 순서대로 돌아왔다', (await call('GET', `/api/rooms/${victim.id}/turns`)).data.turns.map((t) => t.text), again.map((t) => t.text));
  }

  // ── 기기 들이기와 내보내기
  const keys = (await call('GET', '/api/keys')).data;
  eq('열쇠 목록', [keys.keys.map((k) => k.kind).sort(), JSON.stringify(keys).includes('hash')], [['agent', 'mcp', 'web'], false]);
  const link = (await call('POST', '/api/link', {})).data;
  const token = link.url.split('#enter=')[1];
  const mine = jar;
  const other = await call('POST', '/api/enter', { link: token }, { noCookie: true, keepJar: true });
  ok('다른 기기 들이기', other.status === 200 && /glim=glw_/.test(other.res.headers.get('set-cookie')));
  eq('들이는 주소는 한 번만', (await call('POST', '/api/enter', { link: token }, { noCookie: true, keepJar: true })).status, 403);
  eq('기기가 둘', (await call('GET', '/api/keys')).data.keys.filter((k) => k.kind === 'web').length, 2);
  await call('DELETE', `/api/keys/${ak.id}`);
  eq('끊은 안경 열쇠', (await say(ak.secret, '안녕')).status, 401);
  eq('지우기 확인 글', (await call('POST', '/api/wipe', { sure: '네' })).status, 400);
  await call('POST', '/api/wipe', { sure: '모두 지우기' });
  eq('모두 지운 뒤', [(await call('GET', '/api/state')).data.counts, (await call('GET', '/api/memo')).data.memo], [{ rooms: 0, turns: 0 }, '']);
  await call('POST', '/api/logout', {});
  jar = mine;
  eq('나간 뒤', (await call('GET', '/api/rooms')).status, 401);
  // 기기를 다 잃어도, 남겨 둔 코드로 다시 들어와 기록에 닿을 수 있다
  jar = '';
  for (let i = 0; i < 3; i++) await call('POST', '/api/claim', { code: '틀린 코드' });
  eq('남겨 둔 코드로 다시 들어온다', [(await call('POST', '/api/claim', { code: '첫-코드-123' })).status, (await call('GET', '/api/rooms')).status], [200, 200]);
  jar = '';
  for (let i = 0; i < 8; i++) await call('POST', '/api/claim', { code: '틀린 코드 ' + i });
  eq('여러 번 틀리면 잠깐 막는다', (await call('POST', '/api/claim', { code: '첫-코드-123' })).status, 429);
} catch (e) {
  fail++;
  console.log('시험이 멈췄습니다: ' + (e && e.stack || e));
  console.log(log.slice(-1500));
}

stop();
console.log(`e2e: 통과 ${pass}, 실패 ${fail}`);
process.exit(fail ? 1 : 0);
