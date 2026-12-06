// 저장소(D1). 방, 오간 말, 설정, 열쇠.
//
// 기록이 날아가지 않게 하는 일도 여기서 합니다.
//   · 지운 것은 바로 없애지 않고 휴지통에 둡니다(지운 때를 적어 둘 뿐). 30일 뒤에야 정말 지웁니다.
//   · 둘째 저장소(사본)가 이어져 있으면 오간 말을 거기에도 덧붙여 둡니다. 사본은 덧붙이기만 합니다 —
//     첫째 저장소에서 지워지거나 망가져도 사본에는 남고, 휴지통을 비울 때만 함께 지웁니다.
//   · 표의 꼴을 바꿀 때는 덧붙이기만 합니다. 있는 칸을 없애거나 바꾸지 않습니다.
// 열쇠는 글자 그대로 두지 않고 지문(SHA-256)만 둡니다. 사진은 두지 않습니다.

const SCHEMA = [
  `CREATE TABLE IF NOT EXISTS rooms (
     id TEXT PRIMARY KEY, title TEXT NOT NULL, summary TEXT NOT NULL DEFAULT '', summed INTEGER NOT NULL DEFAULT 0,
     pinned INTEGER NOT NULL DEFAULT 0, auto_title INTEGER NOT NULL DEFAULT 1, created INTEGER NOT NULL, updated INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS turns (
     id INTEGER PRIMARY KEY AUTOINCREMENT, room TEXT NOT NULL, role TEXT NOT NULL, text TEXT NOT NULL,
     via TEXT NOT NULL DEFAULT '', at INTEGER NOT NULL, pic INTEGER NOT NULL DEFAULT 0)`,
  `CREATE INDEX IF NOT EXISTS turns_room ON turns(room, id)`,
  `CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS keys (
     id TEXT PRIMARY KEY, kind TEXT NOT NULL, hash TEXT NOT NULL UNIQUE, label TEXT NOT NULL DEFAULT '',
     created INTEGER NOT NULL, used INTEGER NOT NULL DEFAULT 0, expires INTEGER NOT NULL DEFAULT 0)`,
];

// 2판: 휴지통(deleted = 지운 때, 0 이면 살아 있음)과 말마다의 이름표(k). 이름표는 사본과 내려받은 글에서
// 같은 말을 알아보는 데 씁니다.
const V2 = [
  `ALTER TABLE rooms ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0`,
  `ALTER TABLE turns ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0`,
  `ALTER TABLE turns ADD COLUMN k TEXT NOT NULL DEFAULT ''`,
];
const V2_AFTER = [
  `UPDATE turns SET k = 'i' || id WHERE k = ''`,
  `CREATE UNIQUE INDEX IF NOT EXISTS turns_k ON turns(k)`,
];

// 사본 쪽의 표. 첫째 저장소와 같은 칸을 가집니다.
const COPY = [
  `CREATE TABLE IF NOT EXISTS rooms (
     id TEXT PRIMARY KEY, title TEXT NOT NULL, summary TEXT NOT NULL DEFAULT '', summed INTEGER NOT NULL DEFAULT 0,
     pinned INTEGER NOT NULL DEFAULT 0, auto_title INTEGER NOT NULL DEFAULT 1, created INTEGER NOT NULL, updated INTEGER NOT NULL,
     deleted INTEGER NOT NULL DEFAULT 0)`,
  `CREATE TABLE IF NOT EXISTS turns (
     k TEXT PRIMARY KEY, src INTEGER NOT NULL DEFAULT 0, room TEXT NOT NULL, role TEXT NOT NULL, text TEXT NOT NULL,
     via TEXT NOT NULL DEFAULT '', at INTEGER NOT NULL, pic INTEGER NOT NULL DEFAULT 0)`,
  `CREATE INDEX IF NOT EXISTS turns_src ON turns(src)`,
  `CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)`,
];

export const TRASH_DAYS = 30;
export { SCHEMA };

let ready = null, copyReady = null;

export function rid(n = 10) {
  const a = new Uint8Array(n);
  crypto.getRandomValues(a);
  return Array.from(a, (b) => 'abcdefghijklmnopqrstuvwxyz0123456789'[b % 36]).join('');
}

const ROOM_COLS = 'id,title,summary,summed,pinned,auto_title,created,updated,deleted';

export class Store {
  /** @param copy 둘째 저장소. 없으면 사본 없이 돕니다. */
  constructor(db, copy = null) { this.db = db; this.copy = copy; }

  /** 표가 없으면 만들고, 옛 꼴이면 새 꼴로 덧붙입니다. 한 번만 합니다. */
  async init() {
    if (!ready) ready = this.migrate().catch((e) => { ready = null; throw e; });
    await ready;
  }
  async migrate() {
    await this.db.batch(SCHEMA.map((s) => this.db.prepare(s)));
    const v = Number(await this.get('schema') || 1);
    if (v < 2) {
      // 이미 덧붙인 칸이면 그냥 넘어갑니다. 도중에 끊겼다가 다시 돌아도 되게.
      for (const s of V2) { try { await this.db.prepare(s).run(); } catch (e) { if (!/duplicate column/i.test(String(e && e.message))) throw e; } }
      await this.db.batch(V2_AFTER.map((s) => this.db.prepare(s)));
      await this.set('schema', '2');
    }
  }
  async copyInit() {
    if (!this.copy) return false;
    if (!copyReady) copyReady = this.copy.batch(COPY.map((s) => this.copy.prepare(s))).catch((e) => { copyReady = null; throw e; });
    await copyReady;
    return true;
  }

  // ── 설정
  async get(k) { const r = await this.db.prepare('SELECT v FROM kv WHERE k=?').bind(k).first(); return r ? r.v : null; }
  async set(k, v) { await this.db.prepare('INSERT INTO kv (k,v) VALUES (?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').bind(k, String(v)).run(); }
  async del(k) { await this.db.prepare('DELETE FROM kv WHERE k=?').bind(k).run(); }
  async like(prefix) { const r = await this.db.prepare("SELECT k, v FROM kv WHERE k LIKE ? ESCAPE '\\'").bind(prefix.replace(/[\\%_]/g, (c) => '\\' + c) + '%').all(); return r.results || []; }
  async getJson(k, dflt) { const v = await this.get(k); if (v == null) return dflt; try { return JSON.parse(v); } catch { return dflt; } }
  async setJson(k, o) { await this.set(k, JSON.stringify(o)); }

  // ── 방 (살아 있는 것만)
  async rooms() {
    const r = await this.db.prepare(
      `SELECT r.*, (SELECT text FROM turns t WHERE t.room=r.id AND t.deleted=0 ORDER BY t.id DESC LIMIT 1) AS last,
              (SELECT COUNT(*) FROM turns t WHERE t.room=r.id AND t.deleted=0) AS n
       FROM rooms r WHERE r.deleted=0 ORDER BY r.pinned DESC, r.updated DESC LIMIT 300`).all();
    return r.results || [];
  }
  async room(id) { return id ? await this.db.prepare('SELECT * FROM rooms WHERE id=? AND deleted=0').bind(id).first() : null; }
  async roomCreate(title, auto = 1, now = Date.now()) {
    const id = rid();
    await this.db.prepare('INSERT INTO rooms (id,title,auto_title,created,updated) VALUES (?,?,?,?,?)').bind(id, title, auto ? 1 : 0, now, now).run();
    return await this.room(id);
  }
  async roomPatch(id, f) {
    const cols = [], vals = [];
    for (const k of ['title', 'summary', 'summed', 'pinned', 'auto_title', 'updated']) if (f[k] !== undefined) { cols.push(k + '=?'); vals.push(f[k]); }
    if (!cols.length) return;
    await this.db.prepare(`UPDATE rooms SET ${cols.join(',')} WHERE id=?`).bind(...vals, id).run();
  }
  /** 휴지통으로. 방과, 그때 살아 있던 말들에 같은 때를 적어 둡니다. 되살릴 때 그 말들만 함께 돌아옵니다. */
  async roomDelete(id, now = Date.now()) {
    await this.db.batch([
      this.db.prepare('UPDATE turns SET deleted=? WHERE room=? AND deleted=0').bind(now, id),
      this.db.prepare('UPDATE rooms SET deleted=? WHERE id=? AND deleted=0').bind(now, id),
    ]);
  }

  // ── 오간 말
  async turnAdd(room, role, text, via, at = Date.now(), pic = 0) {
    const r = await this.db.batch([
      this.db.prepare('INSERT INTO turns (room,role,text,via,at,pic,k) VALUES (?,?,?,?,?,?,?)').bind(room, role, text, via || '', at, pic ? 1 : 0, rid(14)),
      this.db.prepare('UPDATE rooms SET updated=? WHERE id=?').bind(at, room),
    ]);
    return r[0].meta.last_row_id;
  }
  /** 요약에 접히지 않은 말들, 오래된 것부터. */
  async turnsAfter(room, after = 0, limit = 120) {
    const r = await this.db.prepare('SELECT * FROM (SELECT * FROM turns WHERE room=? AND id>? AND deleted=0 ORDER BY id DESC LIMIT ?) ORDER BY id ASC').bind(room, after, limit).all();
    return r.results || [];
  }
  /** 화면에 보여 줄 한 쪽. before 보다 오래된 것 가운데 가장 최근 limit 개, 오래된 것부터. */
  async turnsPage(room, before = 0, limit = 60) {
    const r = before
      ? await this.db.prepare('SELECT * FROM (SELECT * FROM turns WHERE room=? AND id<? AND deleted=0 ORDER BY id DESC LIMIT ?) ORDER BY id ASC').bind(room, before, limit).all()
      : await this.db.prepare('SELECT * FROM (SELECT * FROM turns WHERE room=? AND deleted=0 ORDER BY id DESC LIMIT ?) ORDER BY id ASC').bind(room, limit).all();
    return r.results || [];
  }
  async turnsAll(room) { const r = await this.db.prepare('SELECT * FROM turns WHERE room=? AND deleted=0 ORDER BY id ASC LIMIT 5000').bind(room).all(); return r.results || []; }
  async turn(id) { return await this.db.prepare('SELECT * FROM turns WHERE id=? AND deleted=0').bind(id).first(); }
  async turnDelete(id, now = Date.now()) { await this.db.prepare('UPDATE turns SET deleted=? WHERE id=? AND deleted=0').bind(now, id).run(); }
  async turnsMove(ids, room, now = Date.now()) {
    if (!ids.length) return;
    await this.db.batch([
      ...ids.map((id) => this.db.prepare('UPDATE turns SET room=? WHERE id=?').bind(room, id)),
      this.db.prepare('UPDATE rooms SET updated=? WHERE id=?').bind(now, room),
    ]);
  }
  async counts() {
    const r = await this.db.prepare('SELECT (SELECT COUNT(*) FROM rooms WHERE deleted=0) AS rooms, (SELECT COUNT(*) FROM turns WHERE deleted=0) AS turns').first();
    return r || { rooms: 0, turns: 0 };
  }
  async search(q, limit = 40) {
    const like = '%' + String(q).replace(/[\\%_]/g, (c) => '\\' + c) + '%';
    const r = await this.db.prepare(
      `SELECT t.id, t.room, t.role, t.text, t.at, r.title FROM turns t JOIN rooms r ON r.id=t.room
       WHERE t.deleted=0 AND r.deleted=0 AND t.text LIKE ? ESCAPE '\\' ORDER BY t.id DESC LIMIT ?`).bind(like, limit).all();
    const rooms = await this.db.prepare(`SELECT id, title, summary, updated FROM rooms WHERE deleted=0 AND (title LIKE ? ESCAPE '\\' OR summary LIKE ? ESCAPE '\\') ORDER BY updated DESC LIMIT 12`).bind(like, like).all();
    return { turns: r.results || [], rooms: rooms.results || [] };
  }

  // ── 휴지통
  async trash() {
    const rooms = await this.db.prepare(
      `SELECT r.id, r.title, r.deleted, (SELECT COUNT(*) FROM turns t WHERE t.room=r.id AND t.deleted=r.deleted) AS n
       FROM rooms r WHERE r.deleted>0 ORDER BY r.deleted DESC LIMIT 200`).all();
    const turns = await this.db.prepare(
      `SELECT t.id, t.room, t.role, t.text, t.at, t.deleted, r.title FROM turns t JOIN rooms r ON r.id=t.room
       WHERE t.deleted>0 AND r.deleted=0 ORDER BY t.deleted DESC LIMIT 200`).all();
    return { rooms: rooms.results || [], turns: turns.results || [] };
  }
  async trashCount() {
    const r = await this.db.prepare('SELECT (SELECT COUNT(*) FROM rooms WHERE deleted>0) AS rooms, (SELECT COUNT(*) FROM turns WHERE deleted>0) AS turns').first();
    return r || { rooms: 0, turns: 0 };
  }
  /** 방을 되살립니다. 방과 함께 지워진 말만 돌아오고, 그 전에 따로 지운 말은 휴지통에 남습니다. */
  async roomRestore(id) {
    const r = await this.db.prepare('SELECT deleted FROM rooms WHERE id=? AND deleted>0').bind(id).first();
    if (!r) return false;
    await this.db.batch([
      this.db.prepare('UPDATE turns SET deleted=0 WHERE room=? AND deleted=?').bind(id, r.deleted),
      this.db.prepare('UPDATE rooms SET deleted=0 WHERE id=?').bind(id),
    ]);
    return true;
  }
  async turnRestore(id) { const r = await this.db.prepare('UPDATE turns SET deleted=0 WHERE id=? AND deleted>0 AND room IN (SELECT id FROM rooms WHERE deleted=0)').bind(id).run(); return r.meta.changes > 0; }

  /** 보관 기간이 지난 말을 휴지통으로 보냅니다. 바로 없애지 않습니다. */
  async purge(before, now = Date.now()) {
    await this.db.prepare('UPDATE turns SET deleted=? WHERE at<? AND deleted=0').bind(now, before).run();
  }
  /** 모두 휴지통으로. 메모도 따로 간직해 둡니다. */
  async wipe(now = Date.now()) {
    const memo = await this.get('memo');
    if (memo) await this.setJson('memo_trash', { memo, at: now });
    await this.db.batch([
      this.db.prepare('UPDATE turns SET deleted=? WHERE deleted=0').bind(now),
      this.db.prepare('UPDATE rooms SET deleted=? WHERE deleted=0').bind(now),
      this.db.prepare("DELETE FROM kv WHERE k='memo' OR k LIKE 'cur:%' OR k LIKE 'pend:%' OR k LIKE 'mid:%'"),
    ]);
  }
  /**
   * 휴지통에서 [before] 보다 먼저 지운 것을 정말 지웁니다. 사본에서도 함께 지웁니다.
   * 정말 지우는 곳은 여기 하나뿐입니다.
   */
  async reap(before) {
    const gone = await this.db.prepare('SELECT k FROM turns WHERE deleted>0 AND deleted<? LIMIT 2000').bind(before).all();
    const rooms = await this.db.prepare('SELECT id FROM rooms WHERE deleted>0 AND deleted<? LIMIT 300').bind(before).all();
    const ks = (gone.results || []).map((r) => r.k), ids = (rooms.results || []).map((r) => r.id);
    if (!ks.length && !ids.length) return { turns: 0, rooms: 0 };
    if (await this.copyInit()) {
      for (let i = 0; i < ks.length; i += 50) await this.copy.batch(ks.slice(i, i + 50).map((k) => this.copy.prepare('DELETE FROM turns WHERE k=?').bind(k)));
      for (let i = 0; i < ids.length; i += 50) await this.copy.batch(ids.slice(i, i + 50).map((id) => this.copy.prepare('DELETE FROM rooms WHERE id=?').bind(id)));
    }
    await this.db.batch([
      this.db.prepare('DELETE FROM turns WHERE deleted>0 AND deleted<?').bind(before),
      this.db.prepare('DELETE FROM rooms WHERE deleted>0 AND deleted<? AND NOT EXISTS (SELECT 1 FROM turns t WHERE t.room=rooms.id)').bind(before),
    ]);
    const mt = await this.getJson('memo_trash', null);
    if (mt && mt.at < before) await this.del('memo_trash');
    return { turns: ks.length, rooms: ids.length };
  }

  // ── 사본 (둘째 저장소)
  /**
   * 아직 사본에 없는 말을 덧붙입니다. 방은 수가 적으니 통째로 맞춥니다.
   * 덧붙이기만 합니다. 첫째 저장소에서 지워진 것을 사본에서 따라 지우지 않습니다.
   */
  async mirror(limit = 400, now = Date.now()) {
    if (!(await this.copyInit())) return { on: false };
    const last = Number(await this.get('copy_last') || 0);
    const rows = (await this.db.prepare('SELECT * FROM turns WHERE id>? ORDER BY id ASC LIMIT ?').bind(last, limit).all()).results || [];
    for (let i = 0; i < rows.length; i += 40) {
      await this.copy.batch(rows.slice(i, i + 40).map((t) => this.copy.prepare(
        'INSERT INTO turns (k,src,room,role,text,via,at,pic) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(k) DO NOTHING').bind(t.k, t.id, t.room, t.role, t.text, t.via, t.at, t.pic)));
    }
    const rooms = (await this.db.prepare(`SELECT ${ROOM_COLS} FROM rooms LIMIT 500`).all()).results || [];
    for (let i = 0; i < rooms.length; i += 40) {
      await this.copy.batch(rooms.slice(i, i + 40).map((r) => this.copy.prepare(
        `INSERT INTO rooms (${ROOM_COLS}) VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET title=excluded.title, summary=excluded.summary,
         summed=excluded.summed, pinned=excluded.pinned, auto_title=excluded.auto_title, updated=excluded.updated, deleted=excluded.deleted`)
        .bind(r.id, r.title, r.summary, r.summed, r.pinned, r.auto_title, r.created, r.updated, r.deleted)));
    }
    const memo = await this.get('memo');
    if (memo != null) await this.copy.prepare('INSERT INTO kv (k,v) VALUES (?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').bind('memo', memo).run();
    if (rows.length) await this.set('copy_last', rows[rows.length - 1].id);
    await this.set('copy_at', now);
    return { on: true, added: rows.length, more: rows.length === limit };
  }
  async copyState() {
    if (!this.copy) return { on: false };
    try {
      await this.copyInit();
      const r = await this.copy.prepare('SELECT (SELECT COUNT(*) FROM turns) AS turns, (SELECT COUNT(*) FROM rooms) AS rooms').first();
      return { on: true, at: Number(await this.get('copy_at') || 0), turns: r ? r.turns : 0, rooms: r ? r.rooms : 0 };
    } catch (e) { return { on: true, error: String(e && e.message || e).slice(0, 120) }; }
  }
  /**
   * 사본에만 있는 것을 첫째 저장소로 되돌립니다. 이미 있는 것은 건드리지 않습니다.
   * 한 번에 조금씩 합니다. @param after 사본에서 여기까지는 본 것(src). @returns 다음에 이어갈 자리.
   */
  async copyRestore(after = 0, limit = 300) {
    if (!(await this.copyInit())) return { on: false, done: true, added: 0 };
    let added = 0;
    if (!after) {
      const rooms = (await this.copy.prepare(`SELECT ${ROOM_COLS} FROM rooms LIMIT 500`).all()).results || [];
      for (let i = 0; i < rooms.length; i += 40) {
        const res = await this.db.batch(rooms.slice(i, i + 40).map((r) => this.db.prepare(
          `INSERT INTO rooms (${ROOM_COLS}) VALUES (?,?,?,?,?,?,?,?,0) ON CONFLICT(id) DO NOTHING`).bind(r.id, r.title, r.summary, 0, r.pinned, r.auto_title, r.created, r.updated)));
        added += res.reduce((n, x) => n + (x.meta.changes || 0), 0);
      }
    }
    const rows = (await this.copy.prepare('SELECT * FROM turns WHERE src>? ORDER BY src ASC LIMIT ?').bind(after, limit).all()).results || [];
    for (let i = 0; i < rows.length; i += 40) {
      const res = await this.db.batch(rows.slice(i, i + 40).map((t) => this.db.prepare(
        'INSERT INTO turns (room,role,text,via,at,pic,k) VALUES (?,?,?,?,?,?,?) ON CONFLICT(k) DO NOTHING').bind(t.room, t.role, t.text, t.via, t.at, t.pic, t.k)));
      added += res.reduce((n, x) => n + (x.meta.changes || 0), 0);
    }
    return { on: true, added, next: rows.length ? rows[rows.length - 1].src : after, done: rows.length < limit };
  }

  // ── 통째로 내려받기 · 가져오기
  /** 한 쪽씩. 휴지통의 것과 열쇠·모델 설정은 넣지 않습니다. */
  async dump(after = 0, limit = 2000) {
    const turns = (await this.db.prepare('SELECT id,room,role,text,via,at,pic,k FROM turns WHERE deleted=0 AND id>? ORDER BY id ASC LIMIT ?').bind(after, limit).all()).results || [];
    const out = { turns, next: turns.length ? turns[turns.length - 1].id : after, done: turns.length < limit };
    if (!after) {
      out.rooms = (await this.db.prepare('SELECT id,title,summary,pinned,auto_title,created,updated FROM rooms WHERE deleted=0 LIMIT 1000').all()).results || [];
      out.memo = (await this.get('memo')) || '';
    }
    return out;
  }
  /** 내려받은 글을 다시 넣습니다. 같은 방, 같은 말은 건너뜁니다. 몇 번을 넣어도 한 번 넣은 것과 같습니다. */
  async load(data) {
    let rooms = 0, turns = 0;
    const rs = Array.isArray(data.rooms) ? data.rooms.filter((r) => r && typeof r.id === 'string' && /^[a-z0-9]{4,20}$/.test(r.id) && typeof r.title === 'string') : [];
    for (let i = 0; i < rs.length; i += 40) {
      const res = await this.db.batch(rs.slice(i, i + 40).map((r) => this.db.prepare(
        'INSERT INTO rooms (id,title,summary,summed,pinned,auto_title,created,updated) VALUES (?,?,?,0,?,?,?,?) ON CONFLICT(id) DO NOTHING')
        .bind(r.id, String(r.title).slice(0, 60), String(r.summary || '').slice(0, 4000), r.pinned ? 1 : 0, r.auto_title ? 1 : 0, Number(r.created) || Date.now(), Number(r.updated) || Date.now())));
      rooms += res.reduce((n, x) => n + (x.meta.changes || 0), 0);
    }
    const ts = Array.isArray(data.turns) ? data.turns.filter((t) => t && typeof t.room === 'string' && typeof t.text === 'string' && typeof t.k === 'string' && t.k.length >= 2 && t.k.length <= 40) : [];
    for (let i = 0; i < ts.length; i += 40) {
      const res = await this.db.batch(ts.slice(i, i + 40).map((t) => this.db.prepare(
        'INSERT INTO turns (room,role,text,via,at,pic,k) VALUES (?,?,?,?,?,?,?) ON CONFLICT(k) DO NOTHING')
        .bind(t.room, t.role === 'user' ? 'user' : 'agent', t.text.slice(0, 20000), String(t.via || '').slice(0, 20), Number(t.at) || Date.now(), t.pic ? 1 : 0, t.k)));
      turns += res.reduce((n, x) => n + (x.meta.changes || 0), 0);
    }
    if (typeof data.memo === 'string' && data.memo.trim() && !(await this.get('memo'))) await this.set('memo', data.memo.slice(0, 4000));
    return { rooms, turns };
  }

  // ── 열쇠
  async keyAdd(kind, hash, label = '', expires = 0, now = Date.now()) {
    const id = rid(8);
    await this.db.prepare('INSERT INTO keys (id,kind,hash,label,created,expires) VALUES (?,?,?,?,?,?)').bind(id, kind, hash, label, now, expires).run();
    return id;
  }
  async keyFind(hash, now = Date.now()) {
    const k = await this.db.prepare('SELECT * FROM keys WHERE hash=?').bind(hash).first();
    if (!k) return null;
    if (k.expires && k.expires < now) { await this.keyDelete(k.id); return null; }
    return k;
  }
  /** 가끔만 적습니다. 물을 때마다 쓰지 않으려고. */
  async keyTouch(k, now = Date.now()) {
    if (now - (k.used || 0) > 6 * 3600 * 1000) await this.db.prepare('UPDATE keys SET used=? WHERE id=?').bind(now, k.id).run();
  }
  async keyList() { const r = await this.db.prepare("SELECT id, kind, label, created, used FROM keys WHERE kind!='link' ORDER BY created DESC").all(); return r.results || []; }
  async keyDelete(id) { await this.db.prepare('DELETE FROM keys WHERE id=?').bind(id).run(); }
  async keyCount(kind) { const r = await this.db.prepare('SELECT COUNT(*) AS n FROM keys WHERE kind=?').bind(kind).first(); return r ? r.n : 0; }
}
