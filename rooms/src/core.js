// 대화방의 규칙. 저장소도 네트워크도 모릅니다. 시험이 이 파일을 봅니다.
//
// 풀려는 문제는 하나입니다. 안경의 기본 대화는 기록만 남고 맥락이 이어지지 않으며, 주제별로
// 나눌 수도 없습니다. 여기서는 방마다 지금까지의 요약과 최근 대화를 들고 있다가 물을 때마다
// 함께 보내고, 모든 방이 같이 쓰는 메모를 둡니다. 방은 말로 바꾸고, 오랜만에 말을 걸면
// 어느 방 이야기인지 먼저 가려냅니다.

export const LIMITS = {
  recentTurns: 14,        // 한 번에 함께 보내는 최근 말의 수
  recentChars: 6000,      // 그 글자 수 한도
  sumAfterChars: 4200,    // 요약에 접어 넣기 시작하는 분량
  sumAfterTurns: 18,
  keepTurns: 6,           // 요약하지 않고 그대로 남기는 마지막 말
  memoChars: 2400,
  summaryChars: 1600,
  titleChars: 18,
  sessionGapMs: 3 * 3600 * 1000, // 이만큼 조용했다가 말을 걸면 방을 다시 고릅니다
  pendingMs: 90 * 1000,   // 사진을 기다리는 물음이 살아 있는 시간
};

// ───────────────────────── 글 다듬기

export function squash(s) {
  return String(s ?? '').replace(/\s+/g, ' ').trim();
}

/** 견주기용. 띄어쓰기·문장부호·대소문자를 지웁니다. */
export function bare(s) {
  return squash(s).toLowerCase().replace(/[\s.,!?~…·:;'"“”‘’()\[\]]/g, '');
}

export function clip(s, n) {
  const t = String(s ?? '');
  return t.length <= n ? t : t.slice(0, Math.max(0, n - 1)).trimEnd() + '…';
}

/** 첫 물음에서 임시 제목을 뽑습니다. 모델이 지은 제목이 오면 그것으로 바뀝니다. */
export function titleFrom(text, n = LIMITS.titleChars) {
  let t = squash(text).replace(/^(음+|어+|저기|있잖아|그런데|근데|혹시|저)[,\s]+/u, '');
  t = t.replace(/[?!.。]+$/u, '');
  if (!t) return '새 방';
  if (t.length <= n) return t;
  const cut = t.slice(0, n);
  const sp = cut.lastIndexOf(' ');
  return (sp >= Math.floor(n / 2) ? cut.slice(0, sp) : cut).trim();
}

/** 모델이 지어 온 제목을 한 줄로. 따옴표·마침표·머리말을 벗깁니다. */
export function cleanTitle(s, n = LIMITS.titleChars + 6) {
  let t = squash(String(s ?? '').split('\n')[0]).replace(/^(제목|title)\s*[:：]\s*/i, '');
  for (let i = 0; i < 3; i++) t = t.replace(/^["'“‘「『《\[(\s]+|["'”’」』》\]).。!?\s]+$/g, '');
  return clip(squash(t), n);
}

/**
 * 귀로 듣고 렌즈로 읽을 글. 흘러오는 조각을 받아 꾸밈 기호를 걷어 냅니다.
 * 조각이 기호 한가운데서 끊겨도 되도록 줄 머리만 잠깐 붙들어 둡니다.
 */
export class Plain {
  constructor() { this.head = ''; this.atStart = true; this.stars = 0; this.prev = ''; }
  /** 별표 묶음을 어떻게 할지. 둘 이상은 굵은 글씨 표시라 지우고, 하나는 곱셈이면 남깁니다. */
  flushStars(next) {
    const n = this.stars; this.stars = 0;
    if (!n || n >= 2) return '';
    const before = this.prev === '' || /\s/.test(this.prev);
    const after = next === '' || /[\s.,!?:;)\]]/.test(next);
    return before === after ? '*' : '';
  }
  inline(text) {
    let out = '';
    for (const ch of text) {
      if (ch === '`') continue;
      if (ch === '*') { this.stars++; continue; }
      if (this.stars) out += this.flushStars(ch);
      out += ch; this.prev = ch;
    }
    return out;
  }
  push(delta) {
    let out = '';
    for (const ch of String(delta ?? '')) {
      if (ch === '\r') continue;
      if (ch === '\n') {
        if (this.atStart) this.head = '';
        this.atStart = true;
        out += this.inline('\n');
        continue;
      }
      if (!this.atStart) { out += this.inline(ch); continue; }
      this.head += ch;
      // 줄 머리의 "- ", "* ", "# ", "> ", "1. " 을 지웁니다. 다 보일 때까지 잠깐 붙들어 둡니다.
      if (this.head.length < 8 && /^\s*(?:[-*•>#]+|\d{1,2}[.)]?)?\s*$/.test(this.head)) continue;
      const kept = this.head.replace(/^\s*(?:[-*•>]\s+|#+\s*|\d{1,2}[.)]\s+)/, '');
      this.head = ''; this.atStart = false;
      out += this.inline(kept);
    }
    return out;
  }
  /** 흐름이 끝났을 때 붙들고 있던 것을 내놓습니다. */
  end() {
    const h = this.head.replace(/^\s*(?:[-*•>#]+\s*)$/, ''); this.head = '';
    return this.inline(h) + this.flushStars('');
  }
}

export function plain(text) {
  const p = new Plain();
  return (p.push(text) + p.end()).replace(/\n{3,}/g, '\n\n').trim();
}

// ───────────────────────── 말로 하는 명령

const STOP_NAMES = new Set(['새', '새로운', '이', '그', '저', '다른', '이전', '아까', '전', '무슨', '어느', '어떤', '지금', '여기', '모든', '아무']);

/** 평소에 이야기하는 방. 따로 방을 만들지 않으면 모든 말이 여기에 쌓입니다. */
export const MAIN = '기본 대화';
const MAIN_ALIASES = new Set(['기본', '기본대화', '처음', '원래', '평소', '메인', '보통', '일반']);
const TAIL = '(?:\\s*(?:줘|줄래|주세요|줘요|봐|하자))?[.!~\\s]*$';

/**
 * 방을 다루는 말이면 그 뜻을, 아니면 null.
 *
 * 받아쓰기는 띄어쓰기와 문장부호가 들쭉날쭉하므로 넉넉히 받되, 보통 물음을 명령으로 잘못 듣지
 * 않게 짧은 말만 봅니다. 없는 방 이름은 "…방으로"처럼 뜻이 뚜렷할 때만 새로 만듭니다(strong).
 */
export function command(raw) {
  const t = squash(raw).replace(/[.!~]+$/, '').trim();
  if (!t || t.length > 60) return null;
  let m;

  // 기억해 둬
  if ((m = t.match(/^(?:이거\s*)?기억해(?:\s*(?:둬|줘|놔|두세요|주세요))?[\s,:]+(.{3,})$/u))) return { kind: 'memo', text: m[1].trim() };
  if ((m = t.match(/^(.{3,}?)(?:\s*(?:라고|이라고))?[\s,]*기억해\s*(?:둬|줘|놔|두세요|주세요)$/u))) return { kind: 'memo', text: m[1].trim() };
  if ((m = t.match(/^(?:메모에|메모로)\s*(?:적어|써|남겨)(?:\s*(?:둬|줘|놔))?[\s,:]+(.{3,})$/u))) return { kind: 'memo', text: m[1].trim() };
  if ((m = t.match(/^remember(?:\s+that)?[\s,:]+(.{3,})$/i))) return { kind: 'memo', text: m[1].trim() };

  if (t.length > 34) return null;

  // 방 목록 · 지금 방
  if (/^(?:방\s*(?:목록|리스트)|(?:무슨|어떤)\s*방(?:이|들이)?\s*있|방\s*뭐\s*있|list\s+(?:my\s+)?rooms)/iu.test(t)) return { kind: 'list' };
  if (/^(?:(?:지금|여기)\s*(?:은|는)?\s*(?:무슨|어느|어떤)\s*방|(?:지금\s*)?어느\s*방|which\s+room)/iu.test(t)) return { kind: 'where' };

  // 이전 방
  if (new RegExp('^(?:이전|아까|전|직전)\\s*방(?:\\s*(?:으로|로))?(?:\\s*(?:가|가자|돌아가|돌아가자|이동|바꿔))?' + TAIL, 'u').test(t)
    || /^(?:previous|last)\s+room$/i.test(t)) return { kind: 'back' };

  // 방금 것 옮기기: "이거 여행 방으로 옮겨"
  if ((m = t.match(new RegExp('^(?:이거|이건|방금\\s*(?:거|것|대화|얘기)?)[\\s,]*(.+?)\\s*방\\s*(?:으로|로)\\s*(?:옮겨|보내|넘겨)' + TAIL, 'u')))) {
    return { kind: 'move', name: m[1].trim() };
  }

  // 이름 바꾸기: "방 이름 여행으로 바꿔"
  if ((m = t.match(new RegExp('^(?:이\\s*)?방\\s*(?:이름|제목)\\s*(?:을|은)?\\s*(.+?)\\s*(?:으로|로)\\s*(?:바꿔|해|지어|변경)' + TAIL, 'u')))) {
    return { kind: 'rename', title: m[1].trim() };
  }
  if ((m = t.match(/^rename\s+(?:this\s+)?room\s+to\s+(.+)$/i))) return { kind: 'rename', title: m[1].trim() };

  // 새 방
  if ((m = t.match(new RegExp('^(?:새|새로운)\\s*(?:방|대화|주제|채팅)(?:\\s*(?:하나))?(?:\\s*(?:만들어|열어|시작해|시작|파))?' + TAIL, 'u')))) return { kind: 'new', title: '' };
  if ((m = t.match(new RegExp('^(.+?)\\s*(?:으로|로|라는|이라는)?\\s*(?:새|새로운)\\s*(?:방|대화)\\s*(?:만들어|열어|시작해|시작|파)' + TAIL, 'u')))) return { kind: 'new', title: m[1].trim() };
  if ((m = t.match(/^(?:새|새로운)\s*(?:방|대화|주제)[\s,:]+(?:이름은\s*)?(.+)$/u))) {
    const title = m[1].replace(/\s*(?:으로|로)?\s*(?:만들어|열어|시작해|시작)(?:\s*줘)?$/u, '').trim();
    return { kind: 'new', title };
  }
  if ((m = t.match(/^new\s+(?:room|chat|topic)(?:[\s,:]+(.+))?$/i))) return { kind: 'new', title: (m[1] || '').trim() };

  // 기본 방으로: "기본 방으로", "원래 방으로", "평소 대화로"
  if (new RegExp('^(?:기본|원래|처음|평소|메인)\\s*(?:방|대화|대화방)(?:\\s*(?:으로|로))?(?:\\s*(?:가|가자|돌아가|돌아가자|이동|바꿔|열어))?' + TAIL, 'u').test(t)) return { kind: 'main' };

  // 방 바꾸기
  if ((m = t.match(new RegExp('^(.+?)\\s*방\\s*(으로|로)\\s*(?:가|가자|갈래|바꿔|열어|이동|이동해|넘어가|전환|전환해|옮겨)?' + TAIL, 'u')))) {
    const name = m[1].trim();
    if (!STOP_NAMES.has(name)) return { kind: 'switch', name, strong: true };
  }
  if ((m = t.match(new RegExp('^(.+?)\\s*방\\s*(?:열어|가자|이동|이동해|전환)' + TAIL, 'u')))) {
    const name = m[1].trim();
    if (!STOP_NAMES.has(name)) return { kind: 'switch', name, strong: false };
  }
  if ((m = t.match(/^(.{1,14}?)\s*방$/u))) {
    const name = m[1].trim();
    if (!STOP_NAMES.has(name) && !/\s(?:이|가|은|는|을|를|에|의)$/.test(' ' + name)) return { kind: 'switch', name, strong: true };
  }
  if ((m = t.match(/^(?:switch|go)\s+to\s+(?:the\s+)?(.+?)(?:\s+room)?$/i))) return { kind: 'switch', name: m[1].trim(), strong: /room$/i.test(t) };

  return null;
}

/** 이름으로 방 찾기. 똑같은 것 → 앞머리가 같은 것 → 품고 있는 것. 못 찾으면 null. */
export function matchRoom(name, rooms) {
  if (MAIN_ALIASES.has(bare(name))) { const m = rooms.find((r) => r.title === MAIN); if (m) return m; }
  const want = bare(name);
  if (!want) return null;
  let best = null, score = 0;
  for (const r of rooms) {
    const have = bare(r.title);
    if (!have) continue;
    let s = 0;
    if (have === want) s = 100;
    else if (have.startsWith(want) || want.startsWith(have)) s = 60 + Math.min(have.length, want.length);
    else if (have.includes(want) || want.includes(have)) s = 30 + Math.min(have.length, want.length);
    if (s > score) { score = s; best = r; }
  }
  // 한 글자짜리가 긴 제목에 우연히 들어 있는 것은 치지 않습니다.
  if (best && score < 100 && Math.min(want.length, bare(best.title).length) < 2) return null;
  return best;
}

// ───────────────────────── 다른 방에서 찾아 쓰기
//
// "내 안경 모델명이 뭐였지?"처럼 다른 방에서 나눈 이야기가 필요할 때, 물음의 낱말로 모든 방을 찾아
// 가장 잘 맞는 말 몇 개를 함께 보냅니다. 방은 정리용이고, 기억은 방을 넘어 이어집니다.

const PARTICLES = ['이었지', '였지', '이었나', '였나', '이었어', '였어', '이에요', '예요', '입니다', '에서는', '에서', '으로', '에게', '한테', '까지', '부터', '보다', '처럼', '이랑', '하고', '이야', '이지', '이고', '은', '는', '이', '가', '을', '를', '의', '에', '로', '와', '과', '도', '만', '야', '지', '랑'];
const STOP_WORDS = new Set(['내', '나', '저', '제', '우리', '너', '뭐', '뭐야', '뭐였지', '뭐였', '뭐더라', '뭐지', '무엇', '무슨', '어떤', '어떻게', '어디', '언제', '누구', '왜', '얼마', '그거', '이거', '저거', '그게', '이게', '그것', '이것', '좀', '다시', '알려', '알려줘', '말해', '말해줘', '줘', '해줘', '있어', '있지', '없어', '했지', '했던', '하던', '그때', '아까', '전에', '지난번', '요즘', '오늘', '어제', '혹시', '그리고', '근데', '정도', '것', '거', '수', '때', '더', '또', '잘', '안', '못', '같아', '생각', '기억', '기억나', '기억해', 'what', 'the', 'my', 'is', 'was', 'a', 'an', 'of', 'do', 'did', 'i']);

/** 물음에서 찾아볼 낱말(두 자 이상, 조사·흔한 말 빼고), 긴 것부터 다섯 개까지. */
export function keywords(text) {
  const out = [];
  for (let w of String(text || '').toLowerCase().split(/[^0-9a-z\uac00-\ud7a3]+/u)) {
    if (!w || STOP_WORDS.has(w)) continue;
    for (const p of PARTICLES) { if (w.length > p.length + 1 && w.endsWith(p)) { w = w.slice(0, -p.length); break; } }
    if (w.length < 2 || STOP_WORDS.has(w) || /^\d{1,2}$/.test(w)) continue;
    if (!out.includes(w)) out.push(w);
  }
  return out.sort((a, b) => b.length - a.length).slice(0, 5);
}

/**
 * 찾은 말들 가운데 함께 보낼 것을 고릅니다. 낱말이 많이 맞을수록, 최근일수록 앞에 둡니다.
 * 지금 방의 아직 접히지 않은 말은 이미 보내므로 뺍니다.
 * @param rows {id, room, role, text, at, title}
 */
export function recallPick(rows, kws, o = {}) {
  if (!kws.length) return '';
  const seen = new Set(), scored = [];
  for (const r of rows) {
    if (seen.has(r.id)) continue; seen.add(r.id);
    if (o.room && r.room === o.room && r.id > (o.summed || 0)) continue;
    const low = String(r.text || '').toLowerCase();
    const hit = kws.filter((k) => low.includes(k)).length;
    if (!hit) continue;
    scored.push({ r, hit });
  }
  if (!scored.length) return '';
  // 낱말이 둘 이상이면, 하나만 맞는 것은 다른 것이 없을 때만 씁니다.
  const need = kws.length >= 2 && scored.some((x) => x.hit >= 2) ? 2 : 1;
  const pick = scored.filter((x) => x.hit >= need).sort((a, b) => b.hit - a.hit || b.r.at - a.r.at).slice(0, o.max || 8);
  const lines = [];
  let chars = 0;
  for (const { r } of pick) {
    const day = new Date(r.at).toISOString().slice(0, 10);
    const line = `[${clip(squash(r.title || '방'), 20)} · ${day}] ${r.role === 'user' ? '나' : '답'}: ${clip(squash(r.text), 240)}`;
    if (chars + line.length > (o.chars || 1600)) break;
    lines.push(line); chars += line.length;
  }
  return lines.join('\n');
}

/** 다른 방들의 이름과 한 줄 요약. 어떤 이야기를 어디서 했는지 알게 합니다. */
export function roomIndex(rooms, current, max = 10) {
  return rooms.filter((r) => r.id !== current).slice(0, max)
    .map((r) => '- ' + clip(squash(r.title), 24) + (r.summary ? ' — ' + clip(squash(r.summary), 80) : '')).join('\n');
}

// ───────────────────────── 맥락 조립

function when(now, tz) {
  try {
    return new Intl.DateTimeFormat('ko-KR', { timeZone: tz || 'Asia/Seoul', dateStyle: 'full', timeStyle: 'short' }).format(new Date(now));
  } catch { return new Date(now).toISOString(); }
}

/**
 * 모델에 보낼 것을 짭니다.
 * @param o.turns 요약에 아직 접히지 않은 말들, 오래된 것부터. {role:'user'|'agent', text}
 * @param o.style 'lens' 는 귀와 렌즈로, 'page' 는 휴대폰 화면으로 받습니다.
 */
export function context(o) {
  const L = { ...LIMITS, ...(o.limits || {}) };
  const lens = (o.style || 'lens') === 'lens';
  const sys = [];
  sys.push(lens
    ? '너는 사용자의 안경에서 듣고 답하는 대화 상대다. 답은 귀로 듣고 작은 렌즈로 읽는다.'
    : '너는 사용자의 대화 상대다. 사용자는 안경에서 하던 이야기를 휴대폰에서 이어 쓰고 있다.');
  sys.push([
    lens ? '- 결론부터 한두 문장으로 말한다. 더 필요한 말만 짧게 덧붙인다. 길게 설명해 달라고 하면 그때 길게 말한다.'
         : '- 결론부터 말하고, 필요한 만큼 문단으로 풀어 쓴다.',
    '- 목록 기호, 굵은 글씨, 제목, 표, 코드 블록 같은 꾸밈을 쓰지 않는다. 평범한 문장으로 말한다.',
    '- 사용자가 쓴 말로 답한다.',
    '- 모르는 것은 모른다고 말한다. 지어내지 않는다.',
    "- 아래 '사용자에 대한 메모', '이 방의 지금까지', '다른 방에서 찾은 말'은 이미 아는 것으로 여기고 다시 묻지 않는다. 물음과 상관없으면 꺼내지 않는다.",
    "- 다른 방에서 찾은 말을 쓰면 그 방 이름을 짧게 밝힌다(예: '안경 방에서 말씀하신 대로').",
  ].join('\n'));
  if (o.length === 'short' && lens) sys.push('- 답은 두 문장을 넘기지 않는다.');
  if (o.length === 'long' && lens) sys.push('- 충분히 자세하게 말해도 된다.');

  const about = [];
  about.push('지금: ' + when(o.now ?? Date.now(), o.tz));
  const meta = o.meta || {};
  if (meta.location) about.push('있는 곳: ' + clip(squash(meta.location), 80));
  if (meta.weather) about.push('날씨: ' + clip(squash(meta.weather), 40));
  sys.push(about.join('\n'));

  const memo = squash(o.memo ? String(o.memo).replace(/\n+/g, '\n') : '');
  if (o.memo && memo) sys.push('사용자에 대한 메모:\n' + clip(String(o.memo).trim(), L.memoChars));
  if (o.others) sys.push('다른 방들:\n' + o.others);
  if (o.recall) sys.push('다른 방에서 찾은 말 (물음과 관련 있을 때만 쓴다):\n' + o.recall);
  const room = o.room || {};
  const head = '이 방: ' + (room.title || '이름 없는 방');
  if (room.summary) sys.push(head + '\n이 방의 지금까지:\n' + clip(String(room.summary).trim(), L.summaryChars));
  else sys.push(head);

  // 뒤에서부터 한도만큼. 맨 앞은 사용자 말이 오도록 맞춥니다.
  const picked = [];
  let chars = 0;
  const turns = o.turns || [];
  for (let i = turns.length - 1; i >= 0 && picked.length < L.recentTurns; i--) {
    const t = turns[i];
    const len = String(t.text || '').length;
    if (picked.length && chars + len > L.recentChars) break;
    picked.unshift(t); chars += len;
  }
  while (picked.length && picked[0].role !== 'user') picked.shift();

  const messages = [];
  for (const t of picked) {
    const role = t.role === 'user' ? 'user' : 'assistant';
    const text = String(t.text || '').trim();
    if (!text) continue;
    const last = messages[messages.length - 1];
    if (last && last.role === role) last.content += '\n' + text;
    else messages.push({ role, content: text });
  }
  const ask = String(o.ask || '').trim();
  const pics = (o.images || []).filter(Boolean);
  const content = pics.length ? [{ type: 'text', text: ask || '이게 무엇인지 알려 줘.' }, ...pics.map((p) => ({ type: 'image', ...p }))] : ask;
  const last = messages[messages.length - 1];
  if (last && last.role === 'user' && !pics.length) last.content += '\n' + ask;
  else messages.push({ role: 'user', content });
  return { system: sys.join('\n\n'), messages };
}

// ───────────────────────── 방 고르기

/**
 * 방을 다시 골라야 하는 때인가.
 * @param o.mode 'idle' 한참 조용했다가 말을 건 때만(기본) · 'always' 말할 때마다 · 'off' 고르지 않음
 */
export function needsRoute(o) {
  if (!o.current) return true;
  if (o.mode === 'off') return false;
  if (o.mode === 'always') return true;
  return (o.now - (o.lastAt || 0)) > (o.gapMs ?? LIMITS.sessionGapMs);
}

export function routePrompt(rooms, text) {
  const lines = rooms.slice(0, 24).map((r, i) => `${i + 1}. ${clip(squash(r.title), 30)}${r.summary ? ' — ' + clip(squash(r.summary), 90) : ''}`);
  return {
    system: [
      '사용자의 말이 아래 대화방 가운데 어느 방 이야기인지 고른다.',
      '맞는 방이 있으면 그 번호만 쓴다. 어느 방에도 맞지 않는 새 이야기면 0 을 쓰고, 한 칸 띄운 뒤 그 이야기에 붙일 짧은 제목(열두 자 안쪽)을 쓴다.',
      '다른 말은 쓰지 않는다. 애매하면 0 을 고른다.',
    ].join('\n'),
    user: '대화방:\n' + (lines.join('\n') || '(아직 없음)') + '\n\n사용자의 말:\n' + clip(squash(text), 400),
  };
}

/** @returns {{room:object}|{fresh:string}} */
export function routeParse(reply, rooms, text) {
  const line = squash(String(reply ?? '').split('\n').find((l) => l.trim()) || '');
  const m = line.match(/^\D{0,6}?(\d{1,2})\b[.):\s-]*(.*)$/);
  if (m) {
    const n = Number(m[1]);
    if (n >= 1 && n <= Math.min(rooms.length, 24)) return { room: rooms[n - 1] };
    if (n === 0) {
      const t = cleanTitle(m[2]);
      return { fresh: t || titleFrom(text) };
    }
  }
  return { fresh: titleFrom(text) };
}

// ───────────────────────── 요약에 접어 넣기

/**
 * 요약할 때가 되었으면 접어 넣을 말들을 돌려줍니다. 마지막 몇 마디는 그대로 둡니다.
 * @param turns 아직 접히지 않은 말들, 오래된 것부터. {id, role, text}
 */
export function sumPlan(turns, limits = LIMITS) {
  if (turns.length <= limits.keepTurns) return null;
  const chars = turns.reduce((n, t) => n + String(t.text || '').length, 0);
  if (chars < limits.sumAfterChars && turns.length < limits.sumAfterTurns) return null;
  let cut = turns.length - limits.keepTurns;
  // 물음과 답이 갈라지지 않게, 남기는 쪽이 사용자 말로 시작하도록 맞춥니다.
  while (cut > 0 && turns[cut].role !== 'user') cut--;
  if (cut <= 0) return null;
  const fold = turns.slice(0, cut);
  return { upto: fold[fold.length - 1].id, text: fold.map((t) => (t.role === 'user' ? '사용자: ' : '답: ') + squash(t.text)).join('\n') };
}

export function sumPrompt(prev, text, title) {
  return {
    system: [
      '대화방의 지금까지를 다음 대화에서 이어 갈 수 있게 적어 둔다.',
      '정해진 것, 사용자가 밝힌 사정과 취향, 아직 남은 물음, 나온 이름·날짜·숫자를 빠뜨리지 않는다.',
      '인사와 군말은 뺀다. 꾸밈 기호 없이 짧은 문장들로, 여덟 문장 안쪽으로 쓴다. 지어내지 않는다.',
    ].join('\n'),
    user: `방 제목: ${title || '이름 없는 방'}\n\n` + (prev ? '앞서 적어 둔 것:\n' + prev + '\n\n' : '') + '새로 오간 말:\n' + clip(text, 9000) + '\n\n앞서 적어 둔 것과 새로 오간 말을 합쳐 다시 적어라.',
  };
}

export function titlePrompt(ask, answer) {
  return {
    system: '오간 말에 붙일 대화방 제목을 짓는다. 열두 자 안쪽의 명사구 하나만 쓴다. 따옴표, 마침표, 다른 말은 쓰지 않는다.',
    user: '사용자: ' + clip(squash(ask), 300) + '\n답: ' + clip(squash(answer), 300),
  };
}

// ───────────────────────── 메모

export function memoAdd(memo, line, now = Date.now()) {
  const add = squash(line);
  if (!add) return String(memo || '');
  const lines = String(memo || '').split('\n').map((l) => l.trim()).filter(Boolean);
  if (lines.some((l) => bare(l.replace(/^-\s*/, '')) === bare(add))) return lines.join('\n');
  lines.push('- ' + add);
  let out = lines.join('\n');
  // 넘치면 오래된 줄부터 덜어 냅니다.
  while (out.length > LIMITS.memoChars && lines.length > 1) { lines.shift(); out = lines.join('\n'); }
  return out;
}

// ───────────────────────── 안경이 보내고 받는 글 (사용자 지정 에이전트 규격)
//
// 받는 글: {message_id, agent_id, user_id, message:[{role,type:'text'|'image',text,image_url}], metadata}
// 보내는 글: "event:message\ndata:{role:'agent',type:'answer',answer_stream,message_id,agent_id,is_finish}\n\n"
// 줄 머리가 data: 로 시작하면 안경이 받지 못하므로 event:message 를 꼭 앞에 둡니다.

export function readAsk(body) {
  const b = body && typeof body === 'object' ? body : {};
  const list = Array.isArray(b.message) ? b.message : [];
  const texts = [], images = [];
  for (const m of list) {
    if (!m || typeof m !== 'object') continue;
    if (m.role && m.role !== 'user') continue;
    const type = m.type || 'text';
    const text = typeof m.text === 'string' ? m.text : (typeof m.content === 'string' ? m.content : '');
    if (type === 'image' || (m.image_url && type !== 'text')) {
      if (typeof m.image_url === 'string' && /^(https?:|data:image\/)/i.test(m.image_url)) images.push(m.image_url);
      if (text && type !== 'image') texts.push(text);
    } else if (text) texts.push(text);
  }
  if (!list.length) for (const k of ['text', 'query', 'content', 'input']) if (typeof b[k] === 'string' && b[k]) { texts.push(b[k]); break; }
  const meta = b.metadata && typeof b.metadata === 'object' ? b.metadata : {};
  return {
    messageId: String(b.message_id ?? ''), agentId: String(b.agent_id ?? ''),
    user: String(b.user_id ?? 'me').slice(0, 80) || 'me',
    text: squash(texts.join('\n')), images,
    meta: {
      language: typeof meta.language === 'string' ? meta.language : '',
      location: typeof meta.location === 'string' ? meta.location : '',
      weather: typeof meta.weather === 'string' ? meta.weather : '',
      time: typeof meta.current_time === 'string' ? meta.current_time : '',
    },
  };
}

export function frame(data) { return 'event:message\ndata:' + JSON.stringify(data) + '\n\n'; }

/** @param extra Glim 의 안경 앱에만 덧붙여 보내는 것(지금 방 이름 따위). 다른 곳에는 규격 그대로 보냅니다. */
export function answerFrame(ask, text, finish, extra) {
  return frame({ role: 'agent', type: 'answer', answer_stream: text, message_id: ask.messageId, agent_id: ask.agentId, is_finish: !!finish, ...(extra || {}) });
}

/** 안경에게 한 장 찍어 보내 달라고 합니다. */
export function photoFrames(ask) {
  const ids = { message_id: ask.messageId, agent_id: ask.agentId };
  return frame({ role: 'agent', type: 'tool_call', tool_call: { handling_required: true, command: 'take_photo', action: 'capture' }, ...ids, is_finish: false })
    + frame({ role: 'agent', type: 'tool_call', ...ids, is_finish: true });
}

const SEE = [
  /(이게|이거|이건|이것|저게|저거|저건|저것|요거|여기)\s*(뭐|무엇|뭔|무슨|어디|누구|얼마|몇)/u,
  /(이거|이것|저거|저것|여기|앞에|앞을|눈앞|주변|주위)\s*(좀\s*)?(봐|보고|보이|읽어|번역|설명|찍어|확인)/u,
  /(뭐라고|뭐라)\s*(써|쓰여|적혀|쓰였|적혔)/u,
  /(사진|한\s*장)\s*(좀\s*)?찍어/u,
  /(앞에|눈앞에|주변에|여기)\s*(뭐가|뭐|무엇이)\s*(있|보)/u,
  /^(읽어|번역해|찍어)\s*(줘|봐|줄래)?$/u,
  /what(?:'s| is) (this|that|in front)/i, /(look at|read|translate) (this|that)/i, /take a (photo|picture)/i,
];
const EARLIER = /(아까|방금|전에|앞에서|위에서)\s*(네가|내가|우리가)?\s*(말|얘기|이야기|물어|답|설명|쓴|한)/u;

/** 눈앞의 것을 묻는 말인가. 그러면 사진이 있어야 답할 수 있습니다. */
export function wantsPhoto(text) {
  const t = squash(text);
  if (!t || EARLIER.test(t)) return false;
  return SEE.some((re) => re.test(t));
}

// ───────────────────────── 내보내기 · 연결용 도구 목록

export function exportText(room, turns, tz) {
  const out = ['# ' + (room.title || '이름 없는 방'), ''];
  if (room.summary) out.push('지금까지: ' + squash(room.summary), '');
  for (const t of turns) {
    const who = t.role === 'user' ? '나' : '답';
    out.push(`[${when(t.at, tz)}] ${who}${t.via ? ' · ' + t.via : ''}`, String(t.text || '').trim(), '');
  }
  return out.join('\n');
}

/** 다른 대화 서비스에서 이 방들을 읽고 쓰게 하는 도구들(MCP). */
const RO = { readOnlyHint: true, destructiveHint: false, openWorldHint: false };
const RW = { readOnlyHint: false, destructiveHint: false, openWorldHint: false };
const TOOL_LIST = [
  { name: 'rooms_list', description: '안경에서 나눈 대화방의 목록. 제목, 요약, 마지막으로 말한 때.', inputSchema: { type: 'object', properties: {}, additionalProperties: false } },
  { name: 'room_read', description: '대화방 하나의 요약과 최근 대화. room 에는 방 id 나 제목을 넣는다.',
    inputSchema: { type: 'object', properties: { room: { type: 'string' }, limit: { type: 'integer', minimum: 1, maximum: 100 } }, required: ['room'], additionalProperties: false } },
  { name: 'rooms_search', description: '모든 대화방에서 낱말을 찾는다.',
    inputSchema: { type: 'object', properties: { query: { type: 'string' } }, required: ['query'], additionalProperties: false } },
  { name: 'room_note', description: '대화방에 글을 남긴다. 안경에서 그 방을 열면 이어서 볼 수 있다. room 을 비우면 "받은 글" 방에 남긴다.',
    inputSchema: { type: 'object', properties: { room: { type: 'string' }, text: { type: 'string' } }, required: ['text'], additionalProperties: false } },
  { name: 'glasses_photo', description: '사용자의 안경에 사진을 부탁한다. 렌즈에 why 가 뜨고, 사용자가 관자놀이를 톡 하면 눈앞을 찍어 보낸다. wait_seconds 동안 기다렸다가 사진을 돌려준다. 그 안에 안 오면 id 를 돌려주니 glasses_get 으로 다시 받는다. 부탁한 뒤 사용자에게 안경을 보라고 말해 줄 것. 안경에서 대화방 앱이 열려 있어야 뜬다.',
    inputSchema: { type: 'object', properties: { why: { type: 'string', description: '렌즈에 뜰 짧은 부탁. 예: "책상 위 보드 배선 찍어 주세요"' }, wait_seconds: { type: 'integer', minimum: 0, maximum: 25 }, describe: { type: 'boolean', description: '사진을 글로도 풀어 줄지. 그림을 못 받는 곳이면 true.' } }, required: ['why'], additionalProperties: false } },
  { name: 'glasses_video', description: '사용자의 안경에 짧은 영상을 부탁한다. 사용자가 톡 하면 seconds 초 동안 1초마다 눈앞을 한 장씩 찍고, 그동안 사용자가 한 말을 받아 적는다. 이어진 사진들과 받아 적은 말을 돌려준다. 움직임·순서·소리 설명이 필요할 때 쓴다(예: 기계가 어떻게 움직이는지, 조립 순서).',
    inputSchema: { type: 'object', properties: { why: { type: 'string', description: '렌즈에 뜰 짧은 부탁. 예: "프린터가 종이를 먹는 순간을 찍어 주세요"' }, seconds: { type: 'integer', minimum: 3, maximum: 15 }, wait_seconds: { type: 'integer', minimum: 0, maximum: 25 }, describe: { type: 'boolean' } }, required: ['why'], additionalProperties: false } },
  { name: 'glasses_get', description: 'glasses_photo 나 glasses_video 로 부탁한 것을 받는다. 아직이면 wait_seconds 동안 기다린다.',
    inputSchema: { type: 'object', properties: { id: { type: 'string' }, wait_seconds: { type: 'integer', minimum: 0, maximum: 25 }, describe: { type: 'boolean' } }, required: ['id'], additionalProperties: false } },
  { name: 'glasses_message', description: '사용자의 안경 렌즈에 짧은 글을 띄운다. 작업이 끝났다거나, 확인이 필요하다는 알림에 쓴다. 두세 문장 안으로.',
    inputSchema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'], additionalProperties: false } },
  { name: 'memo_read', description: '모든 방이 함께 쓰는, 사용자에 대한 메모.', inputSchema: { type: 'object', properties: {}, additionalProperties: false } },
  { name: 'memo_add', description: '사용자에 대한 메모에 한 줄을 보탠다. 사용자가 기억해 달라고 한 것만 넣는다.',
    inputSchema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'], additionalProperties: false } },
];

/** 읽기만 하는 도구와 무언가를 남기는 도구를 표시해 둡니다(ChatGPT 같은 곳이 이걸 보고 묻거나 막습니다). */
const READ_ONLY = new Set(['rooms_list', 'room_read', 'rooms_search', 'memo_read', 'glasses_get']);
export const TOOLS = TOOL_LIST.map((t) => ({ ...t, annotations: { title: t.name, ...(READ_ONLY.has(t.name) ? RO : RW) } }));


// ───────────────────────── 새 판 번호

export function verOf(names, app = 'room') {
  let best = '';
  for (const n of names) {
    const m = new RegExp(`^glim-${app}-(\\d+\\.\\d+\\.\\d+)\\.apk$`).exec(n);
    if (m && newer(m[1], best)) best = m[1];
  }
  return best;
}

/** a 가 b 보다 새 판인가. "0.10.0" > "0.9.1" */
export function newer(a, b) {
  const pa = String(a || '').split('.').map(Number), pb = String(b || '').split('.').map(Number);
  if (!a) return false;
  if (!b) return true;
  for (let i = 0; i < 3; i++) { if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) > (pb[i] || 0); }
  return false;
}

