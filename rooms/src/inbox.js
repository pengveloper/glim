// 안경 받은 편지함: 밖의 서비스(Claude·ChatGPT 의 커넥터)가 안경에 부탁하는 것.
//
//  - 사진 부탁: "이것 좀 찍어 줘" → 안경에 뜨고, 주인이 톡 하면 찍어 올립니다. 부탁한 쪽이 받아 갑니다.
//  - 글: 안경 렌즈에 띄울 짧은 글. 작업이 끝났다거나, 확인해 달라는 말.
//
// 기록(방과 말)과는 따로 둡니다. 사본에도, 내려받기에도 들어가지 않고, 하루가 지나면 지웁니다.

export const PHOTO_WAIT_MS = 15 * 60000;   // 찍어 주기를 기다리는 시간
export const KEEP_MS = 24 * 3600000;       // 찍은 사진과 글을 남겨 두는 시간
export const IMG_MAX = 1_800_000;          // base64 글자 수 (D1 한 칸에 들어가게)

const rid = () => [...crypto.getRandomValues(new Uint8Array(8))].map((b) => b.toString(36).padStart(2, '0')).join('').slice(0, 12);

export function b64(bytes) {
  const u = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let s = '';
  for (let i = 0; i < u.length; i += 0x8000) s += String.fromCharCode.apply(null, u.subarray(i, i + 0x8000));
  return btoa(s);
}

export async function add(store, { kind, why = '', text = '', from = '' }, now = Date.now()) {
  if (kind !== 'photo' && kind !== 'note') throw new Error('모르는 부탁입니다');
  const item = { id: rid(), kind, why: String(why).slice(0, 200), text: String(text).slice(0, 2000), from: String(from).slice(0, 40), at: now, state: 'wait' };
  await store.setJson('box:' + item.id, item);
  return item;
}

export async function item(store, id) {
  if (!/^[a-z0-9]{6,20}$/.test(String(id || ''))) return null;
  return store.getJson('box:' + id, null);
}

function alive(it, now) {
  if (it.state !== 'wait') return false;
  return now - it.at < (it.kind === 'photo' ? PHOTO_WAIT_MS : KEEP_MS);
}

/** 안경이 아직 보여 주지 않은 것. 오래된 것부터. */
export async function waiting(store, now = Date.now()) {
  const all = (await store.like('box:')).map((r) => { try { return JSON.parse(r.v); } catch { return null; } }).filter(Boolean);
  return all.filter((it) => alive(it, now)).sort((a, b) => a.at - b.at).slice(0, 5)
    .map(({ id, kind, why, text, from, at }) => ({ id, kind, why, text, from, at }));
}

export async function photo(store, id, bytes, now = Date.now()) {
  const it = await item(store, id);
  if (!it || it.kind !== 'photo') return { status: 404, error: '그런 부탁이 없습니다' };
  if (!alive(it, now)) return { status: 410, error: '부탁이 지났거나 이미 처리했습니다' };
  const data = b64(bytes);
  if (data.length > IMG_MAX) return { status: 413, error: '사진이 너무 큽니다' };
  if (data.length < 100) return { status: 400, error: '사진이 비었습니다' };
  await store.set('boximg:' + id, data);
  await store.setJson('box:' + id, { ...it, state: 'done', done: now });
  return { status: 200 };
}

export async function close(store, id, state, now = Date.now()) {
  const it = await item(store, id);
  if (!it) return { status: 404, error: '그런 부탁이 없습니다' };
  if (it.state === 'wait') await store.setJson('box:' + id, { ...it, state, done: now });
  return { status: 200 };
}

/** 부탁한 쪽이 받아 갈 때. @returns { item, img } */
export async function result(store, id) {
  const it = await item(store, id);
  if (!it) return null;
  const img = it.state === 'done' && it.kind === 'photo' ? await store.get('boximg:' + id) : null;
  return { item: it, img };
}

/** 정해진 시간 동안 사진을 기다립니다(끝나거나 거절되면 곧바로). */
export async function await_(store, id, ms, step = 1500, sleep = (t) => new Promise((r) => setTimeout(r, t))) {
  const end = Date.now() + Math.max(0, Math.min(ms, 25000));
  for (;;) {
    const r = await result(store, id);
    if (!r || r.item.state !== 'wait' || Date.now() >= end) return r;
    await sleep(Math.min(step, Math.max(0, end - Date.now())));
  }
}

export async function tidy(store, now = Date.now()) {
  for (const r of await store.like('box:')) {
    let it; try { it = JSON.parse(r.v); } catch { it = null; }
    if (!it || now - it.at > KEEP_MS) { await store.del(r.k); if (it) await store.del('boximg:' + it.id); }
  }
}
