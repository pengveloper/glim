// node test/model.test.js — 모델 서버 없이, 가짜 fetch 로 두 가지 꼴을 봅니다.
import * as M from '../src/model.js';

let pass = 0, fail = 0;
function eq(name, got, want) {
  const a = JSON.stringify(got), b = JSON.stringify(want);
  if (a === b) pass++; else { fail++; console.log(`실패: ${name}\n   나온 것 ${a}\n   바란 것 ${b}`); }
}
const ok = (name, c) => eq(name, !!c, true);

/** 글을 n 글자씩 끊어 흘려보내는 응답. 줄 한가운데서 끊기는 것을 흉내 냅니다. */
function stream(text, n = 7, type = 'text/event-stream') {
  const bytes = new TextEncoder().encode(text);
  let i = 0;
  const body = new ReadableStream({ pull(c) { if (i >= bytes.length) return c.close(); c.enqueue(bytes.slice(i, i + n)); i += n; } });
  return new Response(body, { status: 200, headers: { 'content-type': type } });
}

// ── 주소
eq('OpenAI 주소', M.endpoint({ url: 'https://api.openai.com' }), 'https://api.openai.com/v1/chat/completions');
eq('v1 로 끝나는 주소', M.endpoint({ url: 'https://x.dev/openai/v1/' }), 'https://x.dev/openai/v1/chat/completions');
eq('v1beta/openai', M.endpoint({ url: 'https://g.example/v1beta/openai' }), 'https://g.example/v1beta/openai/chat/completions');
eq('다 적은 주소', M.endpoint({ url: 'http://192.168.0.5:11434/v1/chat/completions' }), 'http://192.168.0.5:11434/v1/chat/completions');
eq('Anthropic 주소', M.endpoint({ url: 'https://api.anthropic.com' }), 'https://api.anthropic.com/v1/messages');
eq('Anthropic v1', M.endpoint({ url: 'https://api.anthropic.com/v1' }), 'https://api.anthropic.com/v1/messages');
eq('꼴 가리기', [M.kindOf({ url: 'https://api.anthropic.com' }), M.kindOf({ url: 'https://api.openai.com/v1' }), M.kindOf({ url: 'https://gw.example/v1/messages' }), M.kindOf({ url: 'http://home:1234', kind: 'anthropic' })],
  ['anthropic', 'openai', 'anthropic', 'anthropic']);

// ── 보내는 글
const input = { system: '체계', maxTokens: 300, messages: [
  { role: 'user', content: '앞 물음' }, { role: 'assistant', content: '앞 답' },
  { role: 'user', content: [{ type: 'text', text: '이게 뭐야' }, { type: 'image', url: 'https://cdn/x.jpg' }] },
] };
{
  const r = M.build({ url: 'https://api.openai.com/v1', model: 'm', key: 'K' }, input);
  eq('OpenAI 머리글', [r.headers.authorization, r.headers['x-api-key']], ['Bearer K', undefined]);
  eq('OpenAI 본문', [r.body.model, r.body.max_tokens, r.body.stream, r.body.messages.length, r.body.messages[0]], ['m', 300, true, 4, { role: 'system', content: '체계' }]);
  eq('OpenAI 사진', r.body.messages[3].content[1], { type: 'image_url', image_url: { url: 'https://cdn/x.jpg' } });
  eq('길이 한도 이름 바꾸기', [M.build({ url: 'https://api.openai.com/v1', model: 'm' }, input, 'max_completion_tokens').body.max_completion_tokens, M.build({ url: 'https://api.openai.com/v1', model: 'm' }, input, 'max_completion_tokens').body.max_tokens], [300, undefined]);
}
{
  const r = M.build({ url: 'https://api.anthropic.com', model: 'c', key: 'K' }, input);
  eq('Anthropic 머리글', [r.headers['x-api-key'], r.headers['anthropic-version'], r.headers.authorization], ['K', '2023-06-01', undefined]);
  eq('Anthropic 본문', [r.body.system, r.body.max_tokens, r.body.messages.length, r.body.messages[0].role], ['체계', 300, 3, 'user']);
  eq('Anthropic 사진 주소', r.body.messages[2].content[1], { type: 'image', source: { type: 'url', url: 'https://cdn/x.jpg' } });
  const d = M.build({ url: 'https://api.anthropic.com', model: 'c' }, { system: '', messages: [{ role: 'user', content: [{ type: 'text', text: 'a' }, { type: 'image', url: 'data:image/png;base64,QUJD' }] }] });
  eq('Anthropic 사진 자료', d.body.messages[0].content[1], { type: 'image', source: { type: 'base64', media_type: 'image/png', data: 'QUJD' } });
}
{
  const r = M.build({ url: 'https://home.example', model: 'm', cfId: 'id', cfSecret: 'sec' }, input);
  eq('관문 머리글', [r.headers['CF-Access-Client-Id'], r.headers['CF-Access-Client-Secret']], ['id', 'sec']);
}

// ── 흘러오는 답
const openaiStream = [
  ': keep-alive', '',
  'data: {"choices":[{"delta":{"role":"assistant","content":""}}]}', '',
  'data: {"choices":[{"delta":{"content":"안녕"}}]}', '',
  'data: {"choices":[{"delta":{"content":"하세요"}}]}', '',
  'data: {"choices":[{"delta":{},"finish_reason":"stop"}]}', '',
  'data: [DONE]', '',
].join('\n');
const anthropicStream = [
  'event: message_start', 'data: {"type":"message_start","message":{"id":"m"}}', '',
  'event: content_block_start', 'data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}', '',
  'event: ping', 'data: {"type":"ping"}', '',
  'event: content_block_delta', 'data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"반갑"}}', '',
  'event: content_block_delta', 'data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"습니다"}}', '',
  'event: message_stop', 'data: {"type":"message_stop"}', '',
].join('\n');

for (const n of [1, 5, 64, 4096]) {
  const got = [];
  const text = await M.ask({ url: 'https://api.openai.com/v1', model: 'm', key: 'k' }, input, (d) => got.push(d), async () => stream(openaiStream, n));
  eq('OpenAI 흐름 ' + n, [text, got.join('')], ['안녕하세요', '안녕하세요']);
  const got2 = [];
  const text2 = await M.ask({ url: 'https://api.anthropic.com', model: 'c', key: 'k' }, input, (d) => got2.push(d), async () => stream(anthropicStream, n));
  eq('Anthropic 흐름 ' + n, [text2, got2.join('')], ['반갑습니다', '반갑습니다']);
}
{
  const ollama = '{"message":{"content":"집"},"done":false}\n{"message":{"content":" 서버"},"done":false}\n{"message":{"content":""},"done":true}\n';
  eq('Ollama 꼴', await M.ask({ url: 'http://home:11434', model: 'm' }, input, () => {}, async () => stream(ollama, 9, 'application/x-ndjson')), '집 서버');
  const whole = new Response(JSON.stringify({ choices: [{ message: { content: '한 번에' }, finish_reason: 'stop' }] }), { headers: { 'content-type': 'application/json' } });
  eq('흘려보내지 않는 서버', await M.ask({ url: 'https://x/v1', model: 'm' }, input, () => {}, async () => whole), '한 번에');
  const noDone = 'data: {"choices":[{"delta":{"content":"끝 표시 없이"}}]}';
  eq('끝 표시 없이 끊긴 흐름', await M.ask({ url: 'https://x/v1', model: 'm' }, input, () => {}, async () => stream(noDone, 11)), '끝 표시 없이');
}

// ── 거절과 고장
async function failure(res, conf = { url: 'https://api.openai.com/v1', model: 'm', key: 'k' }) {
  try { await M.ask(conf, input, () => {}, typeof res === 'function' ? res : async () => res); return null; } catch (e) { return e; }
}
{
  const e = await failure(new Response('{"error":{"message":"Incorrect API key"}}', { status: 401 }));
  ok('401', e instanceof M.ModelError && e.status === 401 && e.message.includes('열쇠') && e.message.includes('Incorrect API key'));
  ok('404', (await failure(new Response('not found', { status: 404 }))).message.includes('주소나 모델 이름'));
  ok('429', (await failure(new Response('{}', { status: 429 }))).message.includes('한도'));
  ok('500', (await failure(new Response('boom', { status: 503 }))).message.includes('답하지 못했습니다'));
  ok('닿지 못함', (await failure(async () => { throw new Error('ECONNREFUSED'); })).status === 0);
  ok('빈 설정', (await failure(new Response('x'), { url: '', model: '' })).status === 0);
  const midErr = 'data: {"choices":[{"delta":{"content":"앞"}}]}\n\ndata: {"error":{"message":"overloaded"}}\n\n';
  ok('흐름 중간의 거절', (await failure(stream(midErr))).message.includes('overloaded'));
  const aErr = 'event: error\ndata: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}\n\n';
  ok('Anthropic 거절', (await failure(stream(aErr), { url: 'https://api.anthropic.com', model: 'c', key: 'k' })).message.includes('Overloaded'));
}
{
  // 길이 한도의 이름이 다른 모델: 400 을 받으면 이름을 바꿔 한 번 더 보냅니다.
  const seen = [];
  const f = async (url, init) => {
    const body = JSON.parse(init.body); seen.push(Object.keys(body).filter((k) => k.startsWith('max_'))[0]);
    if (body.max_tokens) return new Response('{"error":{"message":"Unsupported parameter: \'max_tokens\'. Use \'max_completion_tokens\' instead."}}', { status: 400 });
    return stream(openaiStream);
  };
  eq('이름 바꿔 다시', [await M.ask({ url: 'https://api.openai.com/v1', model: 'm', key: 'k' }, input, () => {}, f), seen], ['안녕하세요', ['max_tokens', 'max_completion_tokens']]);
  ok('다른 400 은 그대로 알린다', (await failure(new Response('{"error":{"message":"bad image"}}', { status: 400 }))).message.includes('bad image'));
}

// ── 받아 적기
{
  const oa = { url: 'https://api.openai.com/v1', model: 'chat-latest', key: 'sk-x' };
  eq('받아 적기 주소', M.hearUrl(oa), 'https://api.openai.com/v1/audio/transcriptions');
  eq('주소 끝이 대화여도', M.hearUrl({ ...oa, url: 'https://x.dev/v1/chat/completions' }), 'https://x.dev/v1/audio/transcriptions');
  let got;
  const t = await M.hear(oa, new Uint8Array([1, 2, 3]), 'ko-KR', async (u, o) => { got = { u, o }; return new Response('{"text":"  안녕 "}'); });
  eq('받아 적은 글', t, '안녕');
  ok('폼으로 보낸다', got.o.body instanceof FormData && got.o.body.get('model') === M.HEAR_MODEL && got.o.body.get('language') === 'ko' && got.o.headers.authorization === 'Bearer sk-x');
  const fails = async (conf, res) => { try { await M.hear(conf, new Uint8Array(3), 'ko', async () => res); return null; } catch (e) { return [e.status, e.message]; } };
  eq('Anthropic 은 안 된다', (await fails({ url: 'https://api.anthropic.com', model: 'c', kind: 'anthropic' }, null))[0], 400);
  eq('열쇠가 틀리면', await fails(oa, new Response('{}', { status: 401 })), [502, '모델 열쇠가 맞지 않습니다']);
  eq('받아 적기를 안 하는 서버', (await fails(oa, new Response('{}', { status: 404 })))[1], '이 모델 서버는 받아 적기를 하지 않습니다');
  eq('닿지 못하면', await (async () => { try { await M.hear(oa, new Uint8Array(3), 'ko', async () => { throw new Error('x'); }); } catch (e) { return e.message; } })(), '받아 적기 서버에 닿지 못했습니다');
}

// ── 읽어 주기
{
  const oa = { url: 'https://api.openai.com/v1', model: 'chat-latest', key: 'sk-x' };
  eq('읽어 주기 주소', M.sayUrl(oa), 'https://api.openai.com/v1/audio/speech');
  eq('표시 기호를 뺀다', M.sayText('**굵게** `코드`\n\n# 제목'), '굵게 코드 제목');
  eq('길이를 자른다', M.sayText('가'.repeat(5000)).length, M.SAY_MAX);
  let got;
  const mp3 = await M.say(oa, '안녕하세요', 'coral', async (u, o) => { got = { u, o: { ...o, body: JSON.parse(o.body) } }; return new Response(new Uint8Array([0xff, 0xf3, 1])); });
  eq('소리를 돌려준다', new Uint8Array(mp3).length, 3);
  ok('제대로 부탁한다', got.u.endsWith('/audio/speech') && got.o.body.model === M.SAY_MODEL && got.o.body.voice === 'coral' && got.o.body.response_format === 'mp3' && got.o.body.instructions && got.o.headers.authorization === 'Bearer sk-x', JSON.stringify(got));
  await M.say(oa, '가', 'nobody', async (u, o) => { got = JSON.parse(o.body); return new Response(new Uint8Array(1)); });
  eq('모르는 목소리는 기본으로', got.voice, 'nova');
  await M.say({ ...oa, say: 'tts-1' }, '가', 'nova', async (u, o) => { got = JSON.parse(o.body); return new Response(new Uint8Array(1)); });
  ok('옛 모델에는 지시를 붙이지 않는다', got.model === 'tts-1' && !('instructions' in got));
  const fails = async (conf, res) => { try { await M.say(conf, '가', 'nova', async () => res); return null; } catch (e) { return [e.status, e.message]; } };
  eq('Anthropic 은 안 된다', (await fails({ url: 'https://api.anthropic.com', model: 'c', kind: 'anthropic' }, null))[0], 400);
  eq('사용량이 넘치면', await fails(oa, new Response('{}', { status: 429 })), [429, '모델 사용량이 잠시 넘쳤습니다']);
}

// ── 새 판 번호 읽기
{
  const W = await import('../src/core.js');
  eq('판 번호 읽기', W.verOf(['glim-room.apk', 'glim-room-0.5.0.apk', 'glim-ask-0.9.0.apk', 'glim-room-0.10.1.apk']), '0.10.1');
  eq('없으면 빈 글', W.verOf(['glim-room.apk']), '');
  eq('새 판 비교', [W.newer('0.10.0', '0.9.9'), W.newer('0.5.0', '0.5.0'), W.newer('1.0.0', ''), W.newer('', '1.0.0')], [true, false, true, false]);
}

console.log(`model: 통과 ${pass}, 실패 ${fail}`);
process.exit(fail ? 1 : 0);
