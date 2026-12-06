<script def>
{
  "navigationBarTitleText": "대화방"
}
</script>

<script setup>
// 대화방 — 안경에서 말로 묻고 렌즈로 읽습니다.
//
// 방과 맥락은 서버가 쥡니다. 여기서는 듣고, 보내고, 흘러오는 답을 보여 주기만 합니다.
//   탭            듣기 시작 / 그만 듣기 / 답을 기다리는 중이면 그만두기
//   위아래로 쓸기  긴 답 넘기기
//   "Hi Rokid"    이 화면이 떠 있는 동안에는 여기서 듣습니다
import { BASE, LANG } from '../../config.js';

const KEY = 'glim.rooms.key';
const DEV = 'glim.rooms.device';
const STEP = 110;

const HINT_IDLE = '탭: 말하기 · 쓸기: 넘기기 · 두 번 탭: 닫기';
const HINT_LISTEN = '말이 끝나면 보냅니다 · 탭: 그만 듣기';
const HINT_WAIT = '탭: 그만두기';

function load(k) { try { return localStorage.getItem(k) || ''; } catch (e) { return ''; } }
function save(k, v) { try { if (v) localStorage.setItem(k, v); else localStorage.removeItem(k); } catch (e) { /* 저장소가 없는 곳 */ } }
function rid() {
  try { return crypto.randomUUID(); } catch (e) { return 'g' + Date.now().toString(36) + Math.floor(Math.random() * 1e9).toString(36); }
}
function two(n) { return n < 10 ? '0' + n : '' + n; }
function clock() {
  const d = new Date();
  return d.getFullYear() + '-' + two(d.getMonth() + 1) + '-' + two(d.getDate()) + ' ' + two(d.getHours()) + ':' + two(d.getMinutes()) + ':' + two(d.getSeconds());
}

export default {
  data: {
    mode: 'boot',      // boot · pair · talk
    room: '대화방',
    state: '',
    code: '',
    pairNote: '',
    heard: '',
    answer: '',
    guide: '',
    hint: '',
    top: 0,
  },

  onLoad() {
    this._key = load(KEY);
    this._dev = load(DEV);
    if (!this._dev) { this._dev = rid(); save(DEV, this._dev); }
    this._alive = true;
    this._scroll = 0;
    if (!BASE) {
      this.setData({ mode: 'pair', code: '— — —', pairNote: '서버 주소가 비어 있습니다. config.js 에 주소를 넣고 다시 꾸려 주세요.' });
      return;
    }
    if (this._key) this.idle('탭하거나 "Hi Rokid"라고 부르고 말하세요.');
    else this.pair();
  },
  onHide() { this.stopListening(); },
  onUnload() {
    this._alive = false;
    this.stopListening();
    if (this._ctl) { try { this._ctl.abort(); } catch (e) { /* 이미 끝났습니다 */ } }
    if (this._timer) clearTimeout(this._timer);
  },

  // ── 짝짓기: 숫자를 띄우고, 휴대폰에서 그 숫자를 넣어 줄 때까지 기다립니다
  async pair() {
    this.setData({ mode: 'pair', room: '대화방', state: '', code: '··· ···', pairNote: '숫자를 받는 중…', hint: '' });
    let p = null;
    try {
      const res = await fetch(BASE + '/pair/start', { method: 'POST', timeout: 15000 });
      if (res.ok) p = await res.json();
    } catch (e) { p = null; }
    if (!this._alive) return;
    if (!p || !p.code) {
      this.setData({ code: '— — —', pairNote: '서버에 닿지 못했습니다. 잠시 뒤에 다시 해 봅니다.' });
      this._timer = setTimeout(() => this.pair(), 6000);
      return;
    }
    this.setData({ code: p.code.slice(0, 3) + ' ' + p.code.slice(3), pairNote: '휴대폰에서 넣어 주기를 기다리는 중…' });
    this.pollPair(p, Date.now() + (p.minutes || 10) * 60000);
  },
  async pollPair(p, until) {
    if (!this._alive) return;
    let r = null;
    try {
      const res = await fetch(BASE + '/pair/poll?id=' + encodeURIComponent(p.id), { headers: { 'x-pair': p.poll }, timeout: 15000 });
      if (res.ok) r = await res.json();
    } catch (e) { r = null; }
    if (!this._alive) return;
    if (r && r.state === 'ready' && r.key) {
      this._key = r.key;
      save(KEY, r.key);
      this.idle('짝이 맞았습니다. 탭해서 말해 보세요.');
      return;
    }
    if ((r && r.state === 'gone') || Date.now() > until) { this.pair(); return; }
    this._timer = setTimeout(() => this.pollPair(p, until), 2500);
  },

  idle(guide) {
    this._busy = false;
    const next = { mode: 'talk', state: '', hint: HINT_IDLE };
    if (guide !== undefined) next.guide = guide;
    this.setData(next);
  },

  // ── 듣기
  listen() {
    if (!this._key || this._listening) return;
    if (this._busy) this.cancel();
    if (typeof SpeechRecognition === 'undefined') { this.idle('이 안경에서는 말 알아듣기를 쓸 수 없습니다.'); return; }
    let rec;
    try { rec = new SpeechRecognition(); } catch (e) { this.idle('말 알아듣기를 시작하지 못했습니다.'); return; }
    this._rec = rec;
    this._final = '';
    rec.lang = LANG;
    rec.continuous = false;
    try { rec.interimResults = true; } catch (e) { /* 중간 결과가 없는 곳 */ }
    rec.maxAlternatives = 1;
    rec.onresult = (ev) => {
      let done = '', live = '';
      try {
        for (let i = 0; i < ev.results.length; i++) {
          const r = ev.results[i];
          const t = (r[0] && r[0].transcript) || '';
          if (r.isFinal) done += t; else live += t;
        }
      } catch (e) { /* 꼴이 다른 결과는 버립니다 */ }
      if (done) this._final = done.trim();
      const shown = (done + live).trim();
      if (shown) this.setData({ heard: shown });
    };
    rec.onerror = () => { this._failed = true; };
    rec.onend = () => {
      if (this._rec !== rec) return;
      this._rec = null;
      this._listening = false;
      if (!this._alive) return;
      const text = this._final;
      if (text) this.ask(text);
      else this.idle(this._failed ? '잘 듣지 못했습니다. 탭해서 다시 말해 주세요.' : '들린 말이 없습니다. 탭해서 다시 말해 주세요.');
    };
    this._failed = false;
    try {
      rec.start();
      this._listening = true;
      this._scroll = 0;
      this.setData({ mode: 'talk', state: '듣는 중', heard: '', answer: '', guide: '', hint: HINT_LISTEN, top: 0 });
    } catch (e) {
      this._rec = null;
      this.idle('지금은 들을 수 없습니다. 탭해서 다시 해 주세요.');
    }
  },
  stopListening() {
    const rec = this._rec;
    if (!rec) return;
    try { rec.stop(); } catch (e) { try { rec.abort(); } catch (e2) { /* 이미 멈췄습니다 */ } }
  },

  cancel() {
    if (this._ctl) { try { this._ctl.abort(); } catch (e) { /* 이미 끝났습니다 */ } }
    this._ctl = null;
    this._busy = false;
  },

  // ── 묻기
  async ask(text, image) {
    this._busy = true;
    const ctl = new AbortController();
    this._ctl = ctl;
    this._scroll = 0;
    this.setData({ mode: 'talk', heard: text, answer: '', guide: '', state: image ? '보고 생각하는 중' : '생각하는 중', hint: HINT_WAIT, top: 0 });
    const message = [{ role: 'user', type: 'text', text: text, image_url: null }];
    if (image) message.push({ role: 'user', type: 'image', text: '', image_url: image });
    const body = { message_id: String(Date.now()), agent_id: 'glim-aiui', user_id: this._dev, message: message, metadata: { language: LANG, current_time: clock() } };

    let answer = '', wantPhoto = false, room = '';
    const eat = (frame) => {
      const at = frame.indexOf('data:');
      if (at < 0) return;
      let o = null;
      try { o = JSON.parse(frame.slice(at + 5)); } catch (e) { return; }
      if (!o) return;
      if (o.type === 'tool_call' && o.tool_call && o.tool_call.command === 'take_photo') wantPhoto = true;
      if (o.type === 'answer' && o.answer_stream) {
        answer += o.answer_stream;
        this.setData({ answer: answer, state: '' });
      }
      if (o.glim && o.glim.room) room = o.glim.room;
    };

    try {
      const res = await fetch(BASE + '/agent/sse', {
        method: 'POST',
        headers: { 'content-type': 'application/json', authorization: 'Bearer ' + this._key, 'x-glim-client': 'aiui' },
        body: JSON.stringify(body),
        signal: ctl.signal,
        timeout: 90000,
      });
      if (res.status === 401) {
        // 휴대폰에서 이 안경의 연결을 끊은 것입니다. 다시 짝을 짓습니다.
        this._key = '';
        save(KEY, '');
        this._busy = false;
        this.pair();
        return;
      }
      if (!res.ok) throw new Error('status ' + res.status);
      let buf = '';
      const feed = (chunk) => {
        buf += chunk;
        let cut = buf.indexOf('\n\n');
        while (cut >= 0) { eat(buf.slice(0, cut)); buf = buf.slice(cut + 2); cut = buf.indexOf('\n\n'); }
      };
      if (res.body && res.body.getReader && typeof TextDecoder !== 'undefined') {
        const reader = res.body.getReader();
        const dec = new TextDecoder();
        for (;;) {
          const r = await reader.read();
          if (r.done) break;
          feed(dec.decode(r.value, { stream: true }));
        }
      } else {
        feed(await res.text());
      }
      if (buf.trim()) eat(buf);
    } catch (e) {
      if (!this._alive || this._ctl !== ctl) return; // 그만두었거나 새 물음이 시작되었습니다
      this._ctl = null;
      this.idle(answer ? undefined : '서버에 닿지 못했습니다. 연결을 확인하고 다시 말해 주세요.');
      return;
    }
    if (!this._alive || this._ctl !== ctl) return;
    this._ctl = null;
    if (room) this.setData({ room: room });

    if (wantPhoto && !image) {
      this.setData({ state: '한 장 찍는 중' });
      let shot = '';
      try { shot = await this.shoot(); } catch (e) { shot = ''; }
      if (!this._alive) return;
      if (shot) { this.ask(text, shot); return; }
      this.idle('사진을 찍지 못했습니다. 카메라 권한을 확인해 주세요.');
      return;
    }
    this.idle(answer ? '' : '답을 받지 못했습니다. 다시 말해 주세요.');
  },

  /** 눈앞을 한 장 찍어 글자로 바꿉니다. 저장하지 않습니다. */
  async shoot() {
    let stream = null;
    try {
      stream = await navigator.mediaDevices.getUserMedia({ video: true });
      const track = stream.getVideoTracks()[0];
      const blob = await new ImageCapture(track).takePhoto({ mode: 'telephoto' });
      const bytes = new Uint8Array(await blob.arrayBuffer());
      let bin = '';
      for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
      return 'data:' + (blob.type || 'image/jpeg') + ';base64,' + btoa(bin);
    } finally {
      if (stream) { try { stream.getTracks().forEach((t) => t.stop()); } catch (e) { /* 이미 닫혔습니다 */ } }
    }
  },

  // ── 손과 목소리
  tap() {
    if (this.data.mode !== 'talk') return;
    if (this._listening) { this.stopListening(); return; }
    if (this._busy) { this.cancel(); this.idle('그만두었습니다.'); return; }
    this.listen();
  },
  move(dir) {
    if (this.data.mode !== 'talk') return;
    this._scroll = Math.max(0, this._scroll + dir * STEP);
    this.setData({ top: this._scroll });
  },
  onScroll(event) {
    const d = event && event.detail;
    if (d && typeof d.scrollTop === 'number') this._scroll = d.scrollTop;
  },
  onKeyDown(event) {
    const code = event.code;
    if (code === 'Enter' || code === 'GlobalHook') { event.preventDefault(); this.tap(); return; }
    if (code === 'ArrowDown') { event.preventDefault(); this.move(1); return; }
    if (code === 'ArrowUp') { event.preventDefault(); this.move(-1); }
  },
  onKeyUp(event) {
    const code = event.code;
    if (code === 'Enter' || code === 'ArrowDown' || code === 'ArrowUp') event.preventDefault();
  },
  onVoiceWakeup(event) {
    // 이 화면이 떠 있는 동안에는 부르는 말을 여기서 받습니다.
    if (this.data.mode !== 'talk' || !this._key) return;
    event.preventDefault();
    if (!this._listening) this.listen();
  },
};
</script>

<page>
  <view class="page">
    <view class="head">
      <text class="room">{{room}}</text>
      <text class="state">{{state}}</text>
    </view>
    <view class="rule"></view>

    <view class="pair" wx:if="{{mode === 'pair'}}">
      <text class="pair-how">휴대폰의 대화방 화면에서 연결 › 안경 짝짓기에 이 숫자를 넣으세요</text>
      <text class="pair-code">{{code}}</text>
      <text class="pair-note">{{pairNote}}</text>
    </view>

    <scroll-view class="body" wx:if="{{mode === 'talk'}}" scroll-y="true" scroll-top="{{top}}" bindscroll="onScroll">
      <text class="heard" wx:if="{{heard}}">{{heard}}</text>
      <text class="answer" wx:if="{{answer}}">{{answer}}</text>
      <text class="guide" wx:if="{{guide}}">{{guide}}</text>
    </scroll-view>

    <view class="rule"></view>
    <text class="hint">{{hint}}</text>
  </view>
</page>

<style>
.page {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  padding: 12px 16px;
  color: rgba(64, 255, 94, 0.72);
  background: #000000;
  font-family: sans-serif;
}
.head {
  display: flex;
  flex-direction: row;
  justify-content: space-between;
  align-items: center;
  height: 22px;
}
.room {
  font-size: 14px;
  font-weight: 500;
  color: rgba(64, 255, 94, 0.72);
}
.state {
  font-size: 12px;
  color: #40ff5e;
}
.rule {
  width: 100%;
  height: 1px;
  margin: 6px 0;
  background: rgba(64, 255, 94, 0.24);
}
.body {
  flex: 1;
  width: 100%;
}
.heard {
  display: block;
  font-size: 13px;
  line-height: 1.4;
  color: rgba(64, 255, 94, 0.48);
  margin-bottom: 6px;
}
.answer {
  display: block;
  font-size: 18px;
  line-height: 1.45;
  color: #40ff5e;
}
.guide {
  display: block;
  font-size: 15px;
  line-height: 1.45;
  color: rgba(64, 255, 94, 0.72);
}
.pair {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.pair-how {
  font-size: 13px;
  line-height: 1.4;
  text-align: center;
  color: rgba(64, 255, 94, 0.72);
}
.pair-code {
  font-size: 46px;
  font-weight: 600;
  letter-spacing: 0.08em;
  margin: 14px 0;
  color: #40ff5e;
}
.pair-note {
  font-size: 12px;
  text-align: center;
  color: rgba(64, 255, 94, 0.48);
}
.hint {
  height: 16px;
  font-size: 11px;
  color: rgba(64, 255, 94, 0.48);
}
</style>
