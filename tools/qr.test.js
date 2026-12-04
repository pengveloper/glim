/*
  QR 만들기 되돌이 시험.  node tools/qr.test.js

  qr.golden.json 에 든 모눈은 OpenCV 의 QR 해독기로 되읽어 확인한 것입니다. 손으로 쓴 인코더라
  한 칸만 어긋나도 안경이 설정을 못 읽으므로, 고칠 때마다 이 모눈과 맞는지 봅니다.
  모눈을 일부러 바꿨다면 새로 만들기 전에 반드시 해독기로 다시 확인하세요.
*/
"use strict";
const fs = require("fs");
const path = require("path");
const QR = require(path.join(__dirname, "qr.js"));

const golden = JSON.parse(fs.readFileSync(path.join(__dirname, "qr.golden.json"), "utf8"));

let pass = 0, fail = 0;
function ok(what, cond, extra) {
  if (cond) pass++;
  else { fail++; console.log("  FAIL  " + what + (extra ? "\n        " + extra : "")); }
}

// 기록해 둔 모눈과 한 칸도 다르지 않아야 합니다.
for (const [text, want] of Object.entries(golden)) {
  let got;
  try { got = QR.make(text).map(r => r.map(b => b ? "1" : "0").join("")).join("\n"); }
  catch (e) { got = "ERR " + e.message; }
  const same = got === want;
  let where = "";
  if (!same && !got.startsWith("ERR")) {
    const a = got.split("\n"), b = want.split("\n");
    if (a.length !== b.length) where = `크기 ${a.length} / 기준 ${b.length}`;
    else {
      const d = [];
      for (let r = 0; r < b.length; r++) for (let c = 0; c < b.length; c++) if (a[r][c] !== b[r][c]) d.push(`(${r},${c})`);
      where = `다른 칸 ${d.length}개: ${d.slice(0, 8).join(" ")}`;
    }
  }
  ok(`모눈이 같다 — ${text.slice(0, 44)}`, same, where || got.slice(0, 60));
}

// 길이에 맞는 버전을 고릅니다.
ok("짧은 글은 버전 1", QR.version("A") === 1, String(QR.version("A")));
ok("긴 글은 큰 버전", QR.version("x".repeat(200)) === 10, String(QR.version("x".repeat(200))));
ok("한글은 글자당 세 바이트로 센다", QR.version("가".repeat(100)) > QR.version("a".repeat(100)));

// 크기는 늘 4v+17.
for (const t of ["A", "x".repeat(60), "x".repeat(300)]) {
  const m = QR.make(t);
  ok(`크기가 4v+17 — ${t.length}자`, m.length === QR.version(t) * 4 + 17, String(m.length));
  ok(`가로세로가 같다 — ${t.length}자`, m.every(r => r.length === m.length));
}

// 세 개의 찾기 무늬는 늘 같은 자리에 같은 모양으로.
(function () {
  const m = QR.make("GLIM1 url=http://a.b model=m");
  const n = m.length;
  const corners = [[0, 0], [0, n - 7], [n - 7, 0]];
  let good = true;
  for (const [r0, c0] of corners) {
    for (let r = 0; r < 7; r++) for (let c = 0; c < 7; c++) {
      const want = (r === 0 || r === 6 || c === 0 || c === 6) || (r >= 2 && r <= 4 && c >= 2 && c <= 4);
      if (m[r0 + r][c0 + c] !== want) good = false;
    }
  }
  ok("찾기 무늬 세 개", good);
  ok("늘 검은 칸", m[n - 8][8] === true);
  // 시간 무늬
  let timing = true;
  for (let i = 8; i < n - 8; i++) { if (m[6][i] !== (i % 2 === 0) || m[i][6] !== (i % 2 === 0)) timing = false; }
  ok("시간 무늬", timing);
})();

// 너무 길면 조용히 틀린 QR 을 내놓지 않고 알려 줍니다.
ok("너무 길면 알려 준다", (function () {
  try { QR.make("x".repeat(5000)); return false; } catch (e) { return true; }
})());

console.log(`\n통과 ${pass}, 실패 ${fail}`);
process.exit(fail ? 1 : 0);
