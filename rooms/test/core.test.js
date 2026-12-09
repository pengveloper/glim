// node test/core.test.js — 규칙만 봅니다. 저장소도 네트워크도 없습니다.
import * as C from '../src/core.js';
import * as L from '../src/look.js';

let pass = 0, fail = 0;
function eq(name, got, want) {
  const a = JSON.stringify(got), b = JSON.stringify(want);
  if (a === b) pass++; else { fail++; console.log(`실패: ${name}\n   나온 것 ${a}\n   바란 것 ${b}`); }
}
function ok(name, cond) { eq(name, !!cond, true); }

// ── 글 다듬기
eq('squash', C.squash('  가  나\n다 '), '가 나 다');
eq('bare', C.bare(' 여행 계획! '), '여행계획');
eq('titleFrom 짧은 말', C.titleFrom('도쿄 맛집 알려 줘?'), '도쿄 맛집 알려 줘');
ok('titleFrom 긴 말은 낱말에서 끊는다', C.titleFrom('다음 달에 부모님 모시고 갈 제주도 숙소를 좀 찾아보고 싶어').length <= 18);
eq('titleFrom 군말 떼기', C.titleFrom('음, 혹시 환율 얼마야'), '혹시 환율 얼마야');
eq('titleFrom 빈 말', C.titleFrom('  '), '새 방');
eq('cleanTitle', C.cleanTitle('제목: "제주 숙소 찾기".\n설명'), '제주 숙소 찾기');

eq('plain 굵은 글씨', C.plain('**결론**은 이렇습니다.'), '결론은 이렇습니다.');
eq('plain 목록', C.plain('- 첫째\n- 둘째\n1. 셋째'), '첫째\n둘째\n셋째');
eq('plain 제목', C.plain('## 요약\n본문'), '요약\n본문');
eq('plain 곱셈은 남긴다', C.plain('3 * 4 = 12'), '3 * 4 = 12');
eq('plain 빼기로 시작하는 수', C.plain('-3도입니다'), '-3도입니다');
{
  // 조각이 기호 한가운데서 끊겨도 같은 글이 나와야 합니다.
  const whole = '# 제목\n- **하나**: 값\n- 둘\n\n끝 `코드` 입니다.';
  for (const size of [1, 2, 3, 5, 100]) {
    const p = new C.Plain(); let out = '';
    for (let i = 0; i < whole.length; i += size) out += p.push(whole.slice(i, i + size));
    out += p.end();
    eq('Plain 조각 크기 ' + size, out, '제목\n하나: 값\n둘\n\n끝 코드 입니다.');
  }
}

// ── 명령
const cmd = (s) => C.command(s);
eq('새 방', cmd('새 방'), { kind: 'new', title: '' });
eq('새 방 만들어 줘', cmd('새 방 만들어 줘.'), { kind: 'new', title: '' });
eq('새 대화 시작', cmd('새 대화 시작해 줘'), { kind: 'new', title: '' });
eq('새 방 제목', cmd('새 방 제주 여행'), { kind: 'new', title: '제주 여행' });
eq('제목으로 새 방', cmd('제주 여행으로 새 방 만들어 줘'), { kind: 'new', title: '제주 여행' });
eq('new room', cmd('new room tax filing'), { kind: 'new', title: 'tax filing' });
eq('방으로', cmd('여행 방으로 가자'), { kind: 'switch', name: '여행', strong: true });
eq('방으로 바꿔 줘', cmd('코딩 방으로 바꿔 줘'), { kind: 'switch', name: '코딩', strong: true });
eq('이름 방', cmd('운동 방'), { kind: 'switch', name: '운동', strong: true });
eq('방 열어', cmd('회사 일 방 열어 줘'), { kind: 'switch', name: '회사 일', strong: false });
eq('이전 방', cmd('이전 방으로 돌아가'), { kind: 'back' });
eq('아까 방', cmd('아까 방'), { kind: 'back' });
eq('방 목록', cmd('방 목록 알려 줘'), { kind: 'list' });
eq('무슨 방 있어', cmd('무슨 방이 있어'), { kind: 'list' });
eq('지금 무슨 방', cmd('지금 무슨 방이야'), { kind: 'where' });
eq('이름 바꾸기', cmd('방 이름 제주 가족여행으로 바꿔 줘'), { kind: 'rename', title: '제주 가족여행' });
eq('옮기기', cmd('이거 여행 방으로 옮겨 줘'), { kind: 'move', name: '여행' });
eq('방금 거 옮기기', cmd('방금 거 요리 방으로 보내'), { kind: 'move', name: '요리' });
eq('기억해', cmd('기억해 둬 나는 땅콩을 못 먹어'), { kind: 'memo', text: '나는 땅콩을 못 먹어' });
eq('뒤에 기억해 둬', cmd('내 차는 흰색 아반떼야 기억해 둬'), { kind: 'memo', text: '내 차는 흰색 아반떼야' });
eq('라고 기억해 줘', cmd('회의는 매주 화요일이라고 기억해 줘'), { kind: 'memo', text: '회의는 매주 화요일' });
eq('remember', cmd('remember that I park on level 3'), { kind: 'memo', text: 'I park on level 3' });
// 보통 물음을 명령으로 듣지 않아야 합니다.
for (const s of [
  '오늘 날씨 어때', '방 청소 순서 알려 줘', '너 그거 기억해', '아까 말한 식당 기억해?', '새 방을 구하려면 보증금이 얼마나 필요해',
  '회의실 방 예약은 어떻게 해', '이 방 온도가 몇 도야', '우리 집 방 바꿔도 될까', '다른 방', '그 방', '새로 나온 아이폰 어때',
  '기억해', '방', '아이 방을 어떻게 꾸밀까', '이전 방 주인이 두고 간 짐은 어떻게 해',
]) eq('명령 아님: ' + s, cmd(s), null);
eq('긴 말은 명령이 아니다', cmd('여행 방으로 가서 지난번에 이야기하던 숙소 얘기를 이어서 하고 싶은데 거기 조식이 포함이었는지 다시 알려 줘'), null);

const rooms = [
  { id: 'a', title: '제주 가족여행', summary: '3월 숙소와 렌터카' },
  { id: 'b', title: '코딩', summary: '' },
  { id: 'c', title: '이사 준비', summary: '보증금과 일정' },
];
eq('matchRoom 같은 이름', C.matchRoom('코딩', rooms)?.id, 'b');
eq('matchRoom 띄어쓰기', C.matchRoom('제주가족 여행', rooms)?.id, 'a');
eq('matchRoom 앞머리', C.matchRoom('제주', rooms)?.id, 'a');
eq('matchRoom 품은 말', C.matchRoom('가족여행', rooms)?.id, 'a');
eq('matchRoom 없음', C.matchRoom('주식', rooms), null);
eq('matchRoom 한 글자는 우연', C.matchRoom('사', rooms), null);

// ── 맥락
{
  const turns = [
    { role: 'agent', text: '앞이 잘린 답' },
    { role: 'user', text: '렌터카는 어디가 싸?' },
    { role: 'agent', text: '공항 밖 업체가 쌉니다.' },
  ];
  const c = C.context({ memo: '- 운전은 아내가 한다', room: { title: '제주 가족여행', summary: '3월 둘째 주, 어른 넷.' }, turns, ask: '그럼 보험은?', now: Date.UTC(2026, 11, 6, 3), meta: { location: '서울 서대문구' } });
  ok('system 에 메모', c.system.includes('운전은 아내가 한다'));
  ok('system 에 요약', c.system.includes('3월 둘째 주'));
  ok('system 에 방 이름', c.system.includes('이 방: 제주 가족여행'));
  ok('system 에 때와 곳', c.system.includes('2026') && c.system.includes('서대문구'));
  eq('사용자 말로 시작', c.messages[0], { role: 'user', content: '렌터카는 어디가 싸?' });
  eq('마지막은 새 물음', c.messages[c.messages.length - 1], { role: 'user', content: '그럼 보험은?' });
  eq('말 차례가 번갈아', c.messages.map((m) => m.role), ['user', 'assistant', 'user']);
}
{
  const c = C.context({ room: { title: '새 방' }, turns: [{ role: 'user', text: '하나' }, { role: 'user', text: '둘' }], ask: '셋' });
  eq('같은 쪽 말은 합친다', c.messages, [{ role: 'user', content: '하나\n둘\n셋' }]);
  ok('메모 없으면 메모 칸도 없다', !c.system.includes('사용자에 대한 메모:\n'));
}
{
  const many = []; for (let i = 0; i < 60; i++) many.push({ role: i % 2 ? 'agent' : 'user', text: '말' + i + ' ' + '가'.repeat(300) });
  const c = C.context({ room: { title: 't' }, turns: many, ask: '끝' });
  const chars = c.messages.reduce((n, m) => n + (typeof m.content === 'string' ? m.content.length : 0), 0);
  ok('글자 한도를 지킨다', chars <= C.LIMITS.recentChars + 400);
  ok('가장 최근 말이 들어 있다', JSON.stringify(c.messages).includes('말59'));
  ok('오래된 말은 빠진다', !JSON.stringify(c.messages).includes('말3 '));
  eq('사용자 말로 시작', c.messages[0].role, 'user');
}
{
  const c = C.context({ room: { title: 't' }, turns: [{ role: 'user', text: '앞' }, { role: 'agent', text: '답' }], ask: '', images: [{ url: 'https://x/y.jpg' }] });
  const last = c.messages[c.messages.length - 1];
  eq('사진은 새 물음에만', last.content[1], { type: 'image', url: 'https://x/y.jpg' });
  ok('사진만 오면 물음을 채운다', last.content[0].text.length > 0);
  ok('page 는 길게', C.context({ style: 'page', room: {}, turns: [], ask: 'a' }).system.includes('문단으로'));
}

// ── 방 고르기
ok('지금 방이 없으면 고른다', C.needsRoute({ current: null, now: 1 }));
ok('막 말했으면 그대로', !C.needsRoute({ current: 'a', lastAt: 1000, now: 1000 + 60000 }));
ok('한참 뒤면 다시 고른다', C.needsRoute({ current: 'a', lastAt: 0, now: 4 * 3600e3 }));
ok('끄면 그대로', !C.needsRoute({ current: 'a', lastAt: 0, now: 9 * 3600e3, mode: 'off' }));
ok('꺼도 방이 없으면 고른다', C.needsRoute({ current: null, now: 1, mode: 'off' }));
ok('매번 고르기', C.needsRoute({ current: 'a', lastAt: 1000, now: 2000, mode: 'always' }));
{
  const p = C.routePrompt(rooms, '렌터카 보험 다시 알려 줘');
  ok('방 번호와 요약', p.user.includes('1. 제주 가족여행 — 3월 숙소와 렌터카') && p.user.includes('3. 이사 준비'));
  eq('번호', C.routeParse('1', rooms, 'x').room.id, 'a');
  eq('번호와 군말', C.routeParse('답: 3번 방입니다', rooms, 'x').room.id, 'c');
  eq('새 이야기', C.routeParse('0 주식 공부', rooms, 'x'), { fresh: '주식 공부' });
  eq('새 이야기 제목 없음', C.routeParse('0', rooms, '금리 전망이 어때?'), { fresh: '금리 전망이 어때' });
  eq('범위 밖 번호', C.routeParse('9', rooms, '금리 전망'), { fresh: '금리 전망' });
  eq('엉뚱한 답', C.routeParse('잘 모르겠습니다', rooms, '금리 전망'), { fresh: '금리 전망' });
}

// ── 요약
{
  const short = [1, 2, 3, 4].map((i) => ({ id: i, role: i % 2 ? 'user' : 'agent', text: '짧음' }));
  eq('짧으면 접지 않는다', C.sumPlan(short), null);
  const long = []; for (let i = 1; i <= 20; i++) long.push({ id: i, role: i % 2 ? 'user' : 'agent', text: '가'.repeat(300) });
  const plan = C.sumPlan(long);
  ok('길면 접는다', plan && plan.upto >= 12 && plan.upto <= 14);
  eq('남기는 쪽은 사용자 말로 시작', long.find((t) => t.id === plan.upto + 1).role, 'user');
  ok('접는 글에 말한 쪽 표시', plan.text.startsWith('사용자: ') && plan.text.includes('\n답: '));
  const many = []; for (let i = 1; i <= 19; i++) many.push({ id: i, role: i % 2 ? 'user' : 'agent', text: '짧' });
  ok('짧아도 많으면 접는다', C.sumPlan(many) !== null);
  ok('요약 물음에 앞 요약', C.sumPrompt('앞 요약', '새 말', '방').user.includes('앞서 적어 둔 것:\n앞 요약'));
}

// ── 메모
eq('메모 보태기', C.memoAdd('', '땅콩을 못 먹는다'), '- 땅콩을 못 먹는다');
eq('같은 줄은 한 번만', C.memoAdd('- 땅콩을 못 먹는다', '땅콩을  못 먹는다.'), '- 땅콩을 못 먹는다');
eq('줄을 잇는다', C.memoAdd('- 가', '나'), '- 가\n- 나');
ok('넘치면 오래된 줄부터 뺀다', (() => { let m = ''; for (let i = 0; i < 400; i++) m = C.memoAdd(m, '줄 ' + i + ' ' + '가'.repeat(20)); return m.length <= C.LIMITS.memoChars && m.includes('줄 399') && !m.includes('줄 0 '); })());

// ── 안경 규격
{
  const body = { message_id: '1779620196', agent_id: 'ag', user_id: 'U1', message: [{ role: 'user', type: 'text', text: '안녕', image_url: null }],
    metadata: { language: 'ko-KR', location: '서울', current_time: '2026-12-06 12:00:00', weather: '맑음', battery: '90' } };
  const a = C.readAsk(body);
  eq('readAsk', [a.messageId, a.agentId, a.user, a.text, a.images, a.meta.location], ['1779620196', 'ag', 'U1', '안녕', [], '서울']);
  const pic = C.readAsk({ message_id: 1, agent_id: 2, message: [{ role: 'user', type: 'image', text: '', image_url: 'https://cdn/x.jpg' }, { role: 'agent', type: 'text', text: '지난 답' }] });
  eq('사진만 온 말', [pic.text, pic.images, pic.user], ['', ['https://cdn/x.jpg'], 'me']);
  eq('이상한 주소는 버린다', C.readAsk({ message: [{ role: 'user', type: 'image', image_url: 'file:///etc/passwd' }] }).images, []);
  eq('message 가 없을 때', C.readAsk({ query: '물음' }).text, '물음');
  eq('빈 글', C.readAsk(null).text, '');
  const f = C.answerFrame(a, '네', false);
  ok('event:message 로 시작', f.startsWith('event:message\ndata:{') && f.endsWith('\n\n'));
  eq('frame 내용', JSON.parse(f.split('data:')[1]), { role: 'agent', type: 'answer', answer_stream: '네', message_id: '1779620196', agent_id: 'ag', is_finish: false });
  const ph = C.photoFrames(a).split('\n\n').filter(Boolean).map((x) => JSON.parse(x.split('data:')[1]));
  eq('사진 부탁', [ph[0].type, ph[0].tool_call.command, ph[0].is_finish, ph[1].is_finish], ['tool_call', 'take_photo', false, true]);
}
for (const s of ['이게 뭐야', '이거 뭐라고 써 있어', '저거 무슨 건물이야', '이거 좀 봐 줘', '앞에 뭐가 있어', '사진 찍어서 설명해 줘', '이거 번역해 줘', '여기 어디야', 'what is this'])
  ok('눈앞을 묻는 말: ' + s, C.wantsPhoto(s));
for (const s of ['오늘 뭐 먹지', '아까 말한 거 다시 설명해 줘', '환율 얼마야', '방금 네가 말한 이거 뭐야', '뉴스 좀 봐 줘', '번역이 뭐야'])
  ok('눈앞이 아닌 말: ' + s, !C.wantsPhoto(s));

// ── 내보내기 · 도구
{
  const txt = C.exportText({ title: '제주', summary: '요약' }, [{ role: 'user', text: '물음', at: Date.UTC(2026, 11, 6), via: '안경' }, { role: 'agent', text: '답', at: Date.UTC(2026, 11, 6) }]);
  ok('내보내기', txt.startsWith('# 제주\n') && txt.includes('나 · 안경') && txt.includes('\n답\n'));
  ok('도구 이름이 겹치지 않는다', new Set(C.TOOLS.map((t) => t.name)).size === C.TOOLS.length && C.TOOLS.every((t) => t.inputSchema.type === 'object'));
}

// ── 방을 넘어 기억하기
{
  eq('낱말 고르기', C.keywords('내 안경 모델명이 뭐였지?'), ['모델명', '안경']);
  eq('흔한 말 빼기', C.keywords('그거 다시 알려줘'), []);
  eq('영어 낱말', C.keywords('what was my Rokid model?'), ['rokid', 'model']);
  const rows = [
    { id: 1, room: 'a', role: 'user', text: '내 안경은 Rokid Glasses 2 모델이야', at: 1000, title: '안경' },
    { id: 2, room: 'b', role: 'agent', text: '안경 닦는 법은 극세사 천으로', at: 2000, title: '살림' },
    { id: 3, room: 'c', role: 'user', text: '오늘 점심 뭐 먹지', at: 3000, title: '기본 대화' },
    { id: 1, room: 'a', role: 'user', text: '내 안경은 Rokid Glasses 2 모델이야', at: 1000, title: '안경' },
  ];
  const got = C.recallPick(rows, ['모델', '안경'], {});
  ok('두 낱말이 맞는 말만', got.includes('Rokid Glasses 2') && !got.includes('극세사'), got);
  ok('한 낱말뿐이면 그것이라도', C.recallPick(rows, ['극세사', '천'], {}).includes('극세사'));
  eq('지금 방의 새 말은 빼기', C.recallPick(rows, ['모델', '안경'], { room: 'a', summed: 0 }), C.recallPick([rows[1]], ['모델', '안경'], {}));
  eq('낱말이 없으면 빈 글', C.recallPick(rows, [], {}), '');
  ok('방 목록 한 줄씩', C.roomIndex([{ id: 'a', title: '안경', summary: 'Rokid 이야기' }, { id: 'b', title: '여행' }], 'b') === '- 안경 — Rokid 이야기');
  eq('기본 방으로', C.command('기본 방으로'), { kind: 'main' });
  eq('원래 대화로 돌아가', C.command('원래 대화로 돌아가'), { kind: 'main' });
  eq('기본이라는 이름으로 찾기', C.matchRoom('처음', [{ id: 'x', title: '여행' }, { id: 'm', title: C.MAIN }]).id, 'm');
  const cx = C.context({ room: { title: C.MAIN }, turns: [], ask: '안경 모델?', recall: '[안경 · 2026-12-01] 나: Rokid', others: '- 안경' });
  ok('맥락에 다른 방 말', cx.system.includes('다른 방에서 찾은 말') && cx.system.includes('다른 방들:'));
}

// ── 보면서 번역 · 소리 번역
eq('글자 없음', L.readLines('없음'), []);
eq('빈 답', L.readLines(''), []);
eq('줄 나누기', L.readLines('1. "OPEN" ⇒ 영업 중\n- 출구\n**Sale** -> 할인'), [{ src: 'OPEN', to: '영업 중' }, { src: '출구', to: '' }, { src: 'Sale', to: '할인' }]);
eq('화살표 꼴들', L.readLines('A => 가\nB → 나').map((x) => x.to), ['가', '나']);
eq('여덟 줄까지', L.readLines(Array.from({ length: 12 }, (_, i) => `w${i} ⇒ ${i}`).join('\n')).length, 8);
ok('읽기 지시에 옮길 말', L.readSystem('en').includes('영어 번역'));
ok('헛들림은 버림', !L.worth('시청해 주셔서 감사합니다.') && !L.worth('.') && !L.worth('') && L.worth('Where is the station?'));
{
  let st = {};
  for (let i = 0; i < 25; i++) st = L.liveAdd(st, { src: 's' + i, to: 't' + i }, 1000 + i);
  eq('최근 스무 줄만', [st.lines.length, st.lines[0].n, st.n, st.on], [20, 6, 25, true]);
  eq('본 뒤만', L.liveView(st, 23, 1030).lines.map((l) => l.n), [24, 25]);
  ok('오래되면 신선하지 않음', L.liveView(st, 0, 1024 + L.LIVE_FRESH_MS + 1).fresh === false && L.liveView(st, 0, 1030).fresh === true);
}

console.log(`core: 통과 ${pass}, 실패 ${fail}`);
process.exit(fail ? 1 : 0);
