// 모델과 주고받기. 두 가지 꼴을 받습니다.
//   · OpenAI 꼴  — …/chat/completions  (OpenAI, 그와 같은 꼴을 쓰는 곳들, 집에 둔 서버)
//   · Anthropic 꼴 — …/v1/messages
// 주소를 보고 어느 꼴인지 가립니다. 열쇠는 이 파일 밖으로 나가지 않습니다.

import { clip, squash } from './core.js';

export function kindOf(conf) {
  if (conf.kind === 'anthropic' || conf.kind === 'openai') return conf.kind;
  let host = '';
  try { host = new URL(conf.url).host; } catch { /* 아래에서 주소 꼴로 가립니다 */ }
  return /(^|\.)anthropic\.com$/.test(host) || /\/messages\/?$/.test(String(conf.url || '')) ? 'anthropic' : 'openai';
}

export function endpoint(conf) {
  const base = String(conf.url || '').trim().replace(/\/+$/, '');
  if (kindOf(conf) === 'anthropic') {
    if (base.endsWith('/messages')) return base;
    return (base.endsWith('/v1') ? base : base + '/v1') + '/messages';
  }
  if (base.endsWith('/chat/completions')) return base;
  if (/\/(v\d+[a-z0-9]*|openai)$/.test(base)) return base + '/chat/completions';
  return base + '/v1/chat/completions';
}

function dataUrl(p) { return p.url || `data:${p.mime || 'image/jpeg'};base64,${p.data}`; }

function toOpenAI(m) {
  if (typeof m.content === 'string') return { role: m.role, content: m.content };
  return { role: m.role, content: m.content.map((p) => p.type === 'image' ? { type: 'image_url', image_url: { url: dataUrl(p) } } : { type: 'text', text: p.text }) };
}

function toAnthropic(m) {
  if (typeof m.content === 'string') return { role: m.role, content: m.content };
  return { role: m.role, content: m.content.map((p) => {
    if (p.type !== 'image') return { type: 'text', text: p.text };
    const d = /^data:([^;,]+);base64,(.*)$/s.exec(p.url || '');
    if (d) return { type: 'image', source: { type: 'base64', media_type: d[1], data: d[2] } };
    if (p.url) return { type: 'image', source: { type: 'url', url: p.url } };
    return { type: 'image', source: { type: 'base64', media_type: p.mime || 'image/jpeg', data: p.data } };
  }) };
}

/** 보낼 주소·머리글·본문. tokenField 는 길이 한도의 이름이 다른 곳을 위한 것입니다. */
export function build(conf, input, tokenField = 'max_tokens') {
  const kind = kindOf(conf);
  const headers = { 'content-type': 'application/json', accept: 'text/event-stream' };
  if (conf.cfId && conf.cfSecret) { headers['CF-Access-Client-Id'] = conf.cfId; headers['CF-Access-Client-Secret'] = conf.cfSecret; }
  const max = input.maxTokens || 700;
  if (kind === 'anthropic') {
    if (conf.key) headers['x-api-key'] = conf.key;
    headers['anthropic-version'] = '2023-06-01';
    return { kind, url: endpoint(conf), headers, body: { model: conf.model, max_tokens: max, system: input.system, messages: input.messages.map(toAnthropic), stream: true } };
  }
  if (conf.key) headers.authorization = 'Bearer ' + conf.key;
  const body = { model: conf.model, messages: [{ role: 'system', content: input.system }, ...input.messages.map(toOpenAI)], stream: true };
  body[tokenField] = max;
  return { kind, url: endpoint(conf), headers, body };
}

/** 흘러오는 한 줄에서 글 조각을 꺼냅니다. */
export function piece(kind, raw) {
  const line = raw.trim();
  if (!line || line.startsWith(':') || line.startsWith('event:') || line.startsWith('id:') || line.startsWith('retry:')) return {};
  const payload = line.startsWith('data:') ? line.slice(5).trim() : line;
  if (payload === '[DONE]') return { done: true };
  let o;
  try { o = JSON.parse(payload); } catch { return {}; }
  if (!o || typeof o !== 'object') return {};
  if (o.error || o.type === 'error') {
    const e = o.error || {};
    return { error: (typeof e === 'string' ? e : e.message) || '모델 서버가 거절했습니다', done: true };
  }
  if (kind === 'anthropic') {
    if (o.type === 'content_block_delta' && o.delta && o.delta.type === 'text_delta') return { text: o.delta.text || '' };
    if (o.type === 'message_stop') return { done: true };
    if (o.type === 'message' && Array.isArray(o.content)) return { text: o.content.filter((c) => c.type === 'text').map((c) => c.text).join(''), done: true };
    return {};
  }
  const ch = Array.isArray(o.choices) ? o.choices[0] : null;
  if (!ch) {
    // Ollama 꼴
    const t = o.message && typeof o.message.content === 'string' ? o.message.content : '';
    return { text: t, done: o.done === true };
  }
  let t = '';
  const c = (ch.delta && ch.delta.content) ?? (ch.message && ch.message.content) ?? '';
  if (typeof c === 'string') t = c;
  else if (Array.isArray(c)) t = c.map((p) => (typeof p === 'string' ? p : p.text || '')).join('');
  return { text: t, done: !!ch.finish_reason && !(ch.delta && ch.delta.content) ? true : false };
}

export class ModelError extends Error {
  constructor(status, detail) {
    super(explain(status, detail));
    this.status = status; this.detail = detail;
  }
}

function explain(status, detail) {
  let d = '';
  try { const o = JSON.parse(detail); d = (o.error && (o.error.message || o.error)) || o.message || ''; } catch { d = detail; }
  d = clip(squash(typeof d === 'string' ? d : JSON.stringify(d)), 140);
  const head = status === 401 || status === 403 ? '모델이 열쇠를 받아 주지 않습니다.'
    : status === 404 ? '모델 주소나 모델 이름이 맞지 않습니다.'
    : status === 429 ? '모델 쪽 사용 한도에 걸렸습니다.'
    : status === 0 ? '모델에 닿지 못했습니다.'
    : status >= 500 ? '모델 서버가 답하지 못했습니다.'
    : '모델이 물음을 받아 주지 않았습니다.';
  return d ? `${head} (${d})` : head;
}

/**
 * 묻고, 흘러오는 답을 조각마다 알려 주고, 다 모은 글을 돌려줍니다.
 * @param f 시험에서 바꿔 끼우는 fetch
 */
export async function ask(conf, input, onDelta = () => {}, f = fetch) {
  if (!conf || !conf.url || !conf.model) throw new ModelError(0, '모델 설정이 비어 있습니다');
  const ctl = new AbortController();
  const timer = setTimeout(() => ctl.abort(), input.timeoutMs || 60000);
  try {
    let req = build(conf, input);
    const send = () => f(req.url, { method: 'POST', headers: req.headers, body: JSON.stringify(req.body), signal: ctl.signal });
    let res;
    try { res = await send(); } catch (e) { throw new ModelError(0, String(e && e.message || e)); }
    if (res.status === 400 && req.kind === 'openai') {
      const detail = await res.text();
      // 길이 한도의 이름이 바뀐 모델들이 있습니다. 한 번만 이름을 바꿔 다시 보냅니다.
      if (!/max_completion_tokens/.test(detail)) throw new ModelError(400, detail);
      req = build(conf, input, 'max_completion_tokens');
      try { res = await send(); } catch (e) { throw new ModelError(0, String(e && e.message || e)); }
    }
    if (!res.ok) throw new ModelError(res.status, await res.text());

    const type = res.headers.get('content-type') || '';
    let whole = '';
    if (type.includes('application/json') && !type.includes('ndjson')) {
      const p = piece(req.kind, await res.text());
      if (p.error) throw new ModelError(502, p.error);
      whole = p.text || '';
      if (whole) onDelta(whole);
      return whole;
    }
    const reader = res.body.getReader();
    const dec = new TextDecoder();
    let buf = '', done = false;
    while (!done) {
      const r = await reader.read();
      if (r.done) break;
      buf += dec.decode(r.value, { stream: true });
      let nl;
      while ((nl = buf.indexOf('\n')) >= 0) {
        const p = piece(req.kind, buf.slice(0, nl));
        buf = buf.slice(nl + 1);
        if (p.error) throw new ModelError(502, p.error);
        if (p.text) { whole += p.text; onDelta(p.text); }
        if (p.done) { done = true; break; }
      }
    }
    if (!done && buf.trim()) {
      const p = piece(req.kind, buf);
      if (p.error) throw new ModelError(502, p.error);
      if (p.text) { whole += p.text; onDelta(p.text); }
    }
    try { reader.cancel(); } catch { /* 이미 닫혔습니다 */ }
    return whole;
  } catch (e) {
    if (e instanceof ModelError) throw e;
    if (e && e.name === 'AbortError') throw new ModelError(0, '답이 너무 늦습니다');
    throw new ModelError(0, String(e && e.message || e));
  } finally { clearTimeout(timer); }
}

// ───────────────────────── 받아 적기
//
// 안경에 받아 적기가 없을 때, 안경 앱이 녹음한 소리를 넣어 둔 OpenAI 꼴 모델에 맡깁니다.

export const HEAR_MODEL = 'gpt-4o-mini-transcribe';
export const HEAR_MAX = 4 * 1024 * 1024;

export function hearUrl(conf) { return endpoint(conf).replace(/\/chat\/completions$/, '') + '/audio/transcriptions'; }

/** @returns {Promise<string>} 받아 적은 글. 실패하면 ModelError. */
export async function hear(conf, audio, lang = 'ko', fetcher = fetch) {
  if (kindOf(conf) !== 'openai') throw new HearError('받아 적기는 OpenAI 꼴 모델에서만 됩니다. 설정에서 OpenAI 모델을 넣어 주세요', 400);
  const form = new FormData();
  form.append('model', conf.hear || HEAR_MODEL);
  const l = String(lang || '').split('-')[0].replace(/[^a-z]/gi, '').slice(0, 5);
  if (l) form.append('language', l);
  form.append('response_format', 'json');
  form.append('file', new Blob([audio], { type: 'audio/wav' }), 'say.wav');
  const headers = {};
  if (conf.key) headers.authorization = 'Bearer ' + conf.key;
  if (conf.cfId && conf.cfSecret) { headers['CF-Access-Client-Id'] = conf.cfId; headers['CF-Access-Client-Secret'] = conf.cfSecret; }
  let res;
  try { res = await fetcher(hearUrl(conf), { method: 'POST', headers, body: form }); }
  catch { throw new HearError('받아 적기 서버에 닿지 못했습니다', 502); }
  const text = await res.text();
  if (!res.ok) {
    const why = res.status === 401 ? '모델 열쇠가 맞지 않습니다' : res.status === 404 ? '이 모델 서버는 받아 적기를 하지 않습니다' : res.status === 429 ? '모델 사용량이 잠시 넘쳤습니다' : `받아 적기에 실패했습니다 (${res.status})`;
    throw new HearError(why, res.status === 429 ? 429 : 502);
  }
  try { return String(JSON.parse(text).text || '').trim(); } catch { throw new HearError('받아 적기 답을 읽지 못했습니다', 502); }
}

// ───────────────────────── 읽어 주기
//
// 안경에 한국어 목소리가 없을 때, 답을 넣어 둔 OpenAI 꼴 모델로 소리(mp3)로 만들어 돌려줍니다.

export const SAY_MODEL = 'gpt-4o-mini-tts';
export const SAY_MAX = 1500;
export const VOICES = ['nova', 'shimmer', 'coral', 'alloy', 'sage', 'onyx', 'echo', 'ash'];

export function sayUrl(conf) { return endpoint(conf).replace(/\/chat\/completions$/, '') + '/audio/speech'; }

/** 말할 글을 다듬습니다: 표시 기호를 빼고 길이를 자릅니다. */
export function sayText(text) {
  return String(text || '').replace(/[*_`#>|]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, SAY_MAX);
}

/** @returns {Promise<ArrayBuffer>} mp3. 실패하면 HearError. */
export async function say(conf, text, voice = 'nova', fetcher = fetch) {
  if (kindOf(conf) !== 'openai') throw new HearError('읽어 주기는 OpenAI 꼴 모델에서만 됩니다', 400);
  const model = conf.say || SAY_MODEL;
  const body = { model, input: sayText(text), voice: VOICES.includes(voice) ? voice : 'nova', response_format: 'mp3' };
  if (/^gpt-4o/.test(model)) body.instructions = '한국어로 자연스럽고 또렷하게, 조금 빠른 보통 속도로 읽는다. 안경 스피커로 듣는 짧은 답이다.';
  const headers = { 'content-type': 'application/json' };
  if (conf.key) headers.authorization = 'Bearer ' + conf.key;
  if (conf.cfId && conf.cfSecret) { headers['CF-Access-Client-Id'] = conf.cfId; headers['CF-Access-Client-Secret'] = conf.cfSecret; }
  let res;
  try { res = await fetcher(sayUrl(conf), { method: 'POST', headers, body: JSON.stringify(body) }); }
  catch { throw new HearError('읽어 주기 서버에 닿지 못했습니다', 502); }
  if (!res.ok) {
    const why = res.status === 401 ? '모델 열쇠가 맞지 않습니다' : res.status === 404 ? '이 모델 서버는 읽어 주기를 하지 않습니다' : res.status === 429 ? '모델 사용량이 잠시 넘쳤습니다' : `읽어 주기에 실패했습니다 (${res.status})`;
    throw new HearError(why, res.status === 429 ? 429 : 502);
  }
  return await res.arrayBuffer();
}

export class HearError extends Error {
  constructor(message, status = 502) { super(message); this.status = status; }
}
