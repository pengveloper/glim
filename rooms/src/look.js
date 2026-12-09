// 보면서 번역 · 휴대폰 소리 번역: 모델에 넘길 말과, 돌아온 글을 렌즈에 맞게 다듬는 부분.
// 저장소나 네트워크를 쓰지 않아 그대로 시험됩니다.
import * as C from './core.js';

export const READ_IMG_MAX = 1_600_000; // data URL 글자 수
export const LIVE_KEEP = 20;
export const LIVE_FRESH_MS = 30_000;
export const LIVE_HOURS = 6;

const LANGS = { ko: '한국어', en: '영어', ja: '일본어', zh: '중국어' };
export const langName = (l) => LANGS[l] || '한국어';

/** 카메라 한 장에서 글자를 읽어 옮기라는 지시. */
export function readSystem(to = 'ko') {
  return [
    '사진 속에 보이는 글자를 읽어 옮기는 일을 한다.',
    '간판, 메뉴, 화면 자막, 안내문, 책 같은 글자를 위에서 아래로 읽는다.',
    `한 줄에 하나씩 "원문 ⇒ ${langName(to)} 번역" 꼴로만 쓴다. 이미 ${langName(to)}인 글은 "⇒" 없이 그대로 쓴다.`,
    '읽기 어려운 글자는 짐작하지 말고 뺀다. 여덟 줄을 넘기지 않는다.',
    '글자가 하나도 없으면 "없음" 한 단어만 쓴다. 다른 설명은 붙이지 않는다.',
  ].join('\n');
}

/** 돌아온 글을 줄로 나눕니다. [{src, to}] — to 가 비면 이미 원하는 말이던 글. */
export function readLines(text) {
  const t = String(text || '').trim();
  if (!t || /^없음[.。]?$/.test(t)) return [];
  const out = [];
  for (let raw of t.split(/\r?\n/)) {
    raw = raw.replace(/\*\*/g, '').replace(/^\s*(?:[-*•·]|\d+[.)])\s+/, '').trim();
    if (!raw || /^없음[.。]?$/.test(raw)) continue;
    const m = raw.split(/\s*(?:⇒|=>|->|→)\s*/);
    const src = C.clip(m[0].replace(/^["“]|["”]$/g, ''), 80);
    const to = m.length > 1 ? C.clip(m.slice(1).join(' ').replace(/^["“]|["”]$/g, ''), 120) : '';
    if (src || to) out.push({ src, to });
    if (out.length >= 8) break;
  }
  return out;
}

/** 방금 들린 말을 옮기라는 지시. */
export function liveSystem(to = 'ko') {
  return [
    `방금 들린 말을 ${langName(to)}로 옮긴다. 영상이나 통화에서 받아 적은 글이라 앞뒤가 잘렸을 수 있다.`,
    `이미 ${langName(to)}이면 그대로 쓴다. 자연스러운 자막처럼 짧게 옮기고, 옮긴 글만 쓴다.`,
  ].join('\n');
}

/** 한 토막을 기록에 더합니다. 최근 LIVE_KEEP 개만 남깁니다. */
export function liveAdd(state, entry, now = Date.now()) {
  const lines = Array.isArray(state && state.lines) ? state.lines.slice() : [];
  const n = (state && state.n || 0) + 1;
  lines.push({ n, at: now, src: C.clip(String(entry.src || ''), 300), to: C.clip(String(entry.to || ''), 300) });
  return { on: true, at: now, n, to: (state && state.to) || 'ko', lines: lines.slice(-LIVE_KEEP) };
}

/** 안경에 보여 줄 모양. since 보다 뒤의 줄만. */
export function liveView(state, since = 0, now = Date.now()) {
  const s = state || {};
  const fresh = !!s.on && now - (s.at || 0) < LIVE_FRESH_MS;
  return { on: !!s.on, fresh, at: s.at || 0, n: s.n || 0, lines: (s.lines || []).filter((l) => l.n > since) };
}

/** 받아 적은 글이 옮길 거리가 되는지(빈 글·흔한 헛들림은 버림). */
export function worth(text) {
  const t = String(text || '').trim();
  if (t.length < 2) return false;
  if (/^(?:\.+|…+|감사합니다\.?|시청해 주셔서 감사합니다\.?|thank you\.?|you)$/i.test(t)) return false;
  return true;
}
