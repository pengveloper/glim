// 저장소(D1). 방, 오간 말, 설정, 열쇠.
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

export { SCHEMA };

let ready = null;

export function rid(n = 10) {
  const a = new Uint8Array(n);
  crypto.getRandomValues(a);
  return Array.from(a, (b) => 'abcdefghijklmnopqrstuvwxyz0123456789'[b % 36]).join('');
}

export class Store {
  constructor(db) { this.db = db; }

  /** 표가 없으면 만듭니다. 한 번만 합니다. */
  async init() {
    if (!ready) ready = this.db.batch(SCHEMA.map((s) => this.db.prepare(s))).catch((e) => { ready = null; throw e; });
    await ready;
  }

  // ── 설정
  async get(k) { const r = await this.db.prepare('SELECT v FROM kv WHERE k=?').bind(k).first(); return r ? r.v : null; }
  async set(k, v) { await this.db.prepare('INSERT INTO kv (k,v) VALUES (?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').bind(k, String(v)).run(); }
  async del(k) { await this.db.prepare('DELETE FROM kv WHERE k=?').bind(k).run(); }
  async like(prefix) { const r = await this.db.prepare("SELECT k, v FROM kv WHERE k LIKE ? ESCAPE '\\'").bind(prefix.replace(/[\\%_]/g, (c) => '\\' + c) + '%').all(); return r.results || []; }
  async getJson(k, dflt) { const v = await this.get(k); if (v == null) return dflt; try { return JSON.parse(v); } catch { return dflt; } }
  async setJson(k, o) { await this.set(k, JSON.stringify(o)); }

  // ── 방
  async rooms() {
    const r = await this.db.prepare(
      `SELECT r.*, (SELECT text FROM turns t WHERE t.room=r.id ORDER BY t.id DESC LIMIT 1) AS last,
              (SELECT COUNT(*) FROM turns t WHERE t.room=r.id) AS n
       FROM rooms r ORDER BY r.pinned DESC, r.updated DESC LIMIT 300`).all();
    return r.results || [];
  }
  async room(id) { return id ? await this.db.prepare('SELECT * FROM rooms WHERE id=?').bind(id).first() : null; }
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
  async roomDelete(id) {
    await this.db.batch([this.db.prepare('DELETE FROM turns WHERE room=?').bind(id), this.db.prepare('DELETE FROM rooms WHERE id=?').bind(id)]);
  }

  // ── 오간 말
  async turnAdd(room, role, text, via, at = Date.now(), pic = 0) {
    const r = await this.db.batch([
      this.db.prepare('INSERT INTO turns (room,role,text,via,at,pic) VALUES (?,?,?,?,?,?)').bind(room, role, text, via || '', at, pic ? 1 : 0),
      this.db.prepare('UPDATE rooms SET updated=? WHERE id=?').bind(at, room),
    ]);
    return r[0].meta.last_row_id;
  }
  /** 요약에 접히지 않은 말들, 오래된 것부터. */
  async turnsAfter(room, after = 0, limit = 120) {
    const r = await this.db.prepare('SELECT * FROM (SELECT * FROM turns WHERE room=? AND id>? ORDER BY id DESC LIMIT ?) ORDER BY id ASC').bind(room, after, limit).all();
    return r.results || [];
  }
  /** 화면에 보여 줄 한 쪽. before 보다 오래된 것 가운데 가장 최근 limit 개, 오래된 것부터. */
  async turnsPage(room, before = 0, limit = 60) {
    const r = before
      ? await this.db.prepare('SELECT * FROM (SELECT * FROM turns WHERE room=? AND id<? ORDER BY id DESC LIMIT ?) ORDER BY id ASC').bind(room, before, limit).all()
      : await this.db.prepare('SELECT * FROM (SELECT * FROM turns WHERE room=? ORDER BY id DESC LIMIT ?) ORDER BY id ASC').bind(room, limit).all();
    return r.results || [];
  }
  async turnsAll(room) { const r = await this.db.prepare('SELECT * FROM turns WHERE room=? ORDER BY id ASC LIMIT 5000').bind(room).all(); return r.results || []; }
  async turn(id) { return await this.db.prepare('SELECT * FROM turns WHERE id=?').bind(id).first(); }
  async turnDelete(id) { await this.db.prepare('DELETE FROM turns WHERE id=?').bind(id).run(); }
  async turnsMove(ids, room, now = Date.now()) {
    if (!ids.length) return;
    await this.db.batch([
      ...ids.map((id) => this.db.prepare('UPDATE turns SET room=? WHERE id=?').bind(room, id)),
      this.db.prepare('UPDATE rooms SET updated=? WHERE id=?').bind(now, room),
    ]);
  }
  async counts() {
    const r = await this.db.prepare('SELECT (SELECT COUNT(*) FROM rooms) AS rooms, (SELECT COUNT(*) FROM turns) AS turns').first();
    return r || { rooms: 0, turns: 0 };
  }
  async search(q, limit = 40) {
    const like = '%' + String(q).replace(/[\\%_]/g, (c) => '\\' + c) + '%';
    const r = await this.db.prepare(
      `SELECT t.id, t.room, t.role, t.text, t.at, r.title FROM turns t JOIN rooms r ON r.id=t.room
       WHERE t.text LIKE ? ESCAPE '\\' ORDER BY t.id DESC LIMIT ?`).bind(like, limit).all();
    const rooms = await this.db.prepare(`SELECT id, title, summary, updated FROM rooms WHERE title LIKE ? ESCAPE '\\' OR summary LIKE ? ESCAPE '\\' ORDER BY updated DESC LIMIT 12`).bind(like, like).all();
    return { turns: r.results || [], rooms: rooms.results || [] };
  }
  /** before 보다 오래된 말을 지우고, 그래서 비게 된(고정하지 않은) 방도 치웁니다. */
  async purge(before) {
    await this.db.batch([
      this.db.prepare('DELETE FROM turns WHERE at<?').bind(before),
      this.db.prepare('DELETE FROM rooms WHERE pinned=0 AND updated<? AND NOT EXISTS (SELECT 1 FROM turns t WHERE t.room=rooms.id)').bind(before),
    ]);
  }
  async wipe() {
    await this.db.batch([
      this.db.prepare('DELETE FROM turns'), this.db.prepare('DELETE FROM rooms'),
      this.db.prepare("DELETE FROM kv WHERE k='memo' OR k LIKE 'cur:%' OR k LIKE 'pend:%'"),
    ]);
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
  /** 하루에 한 번만 적습니다. 물을 때마다 쓰지 않으려고. */
  async keyTouch(k, now = Date.now()) {
    if (now - (k.used || 0) > 6 * 3600 * 1000) await this.db.prepare('UPDATE keys SET used=? WHERE id=?').bind(now, k.id).run();
  }
  async keyList() { const r = await this.db.prepare("SELECT id, kind, label, created, used FROM keys WHERE kind!='link' ORDER BY created DESC").all(); return r.results || []; }
  async keyDelete(id) { await this.db.prepare('DELETE FROM keys WHERE id=?').bind(id).run(); }
  async keyCount(kind) { const r = await this.db.prepare('SELECT COUNT(*) AS n FROM keys WHERE kind=?').bind(kind).first(); return r ? r.n : 0; }
}
