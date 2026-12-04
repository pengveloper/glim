/*
  QR 만들기 — 바이트 모드, 오류 정정 M, 버전 1~20.

  설정 QR 은 안경을 쓰려면 반드시 있어야 하는데, 인터넷이 없는 자리에서 안경을 설정하는 일이
  잦습니다(모델을 띄운 PC 자체가 바깥과 끊겨 있기도 합니다). 그래서 바깥 라이브러리를 받아 쓰지
  않고 여기에 직접 넣습니다. 결과는 표준 구현(segno)과 비트 단위로 맞춰 확인했습니다.

  쓰는 법:  var m = QR.make("GLIM1 url=…");   // m[row][col] 이 true 면 검은 칸
*/
var QR = (function () {
  "use strict";

  // ---- GF(256). 생성 다항식 0x11d. ----
  var EXP = new Uint8Array(512), LOG = new Uint8Array(256);
  (function () {
    for (var i = 0, x = 1; i < 255; i++) {
      EXP[i] = x; LOG[x] = i;
      x <<= 1;
      if (x & 0x100) x ^= 0x11d;
    }
    for (var j = 255; j < 512; j++) EXP[j] = EXP[j - 255];
  })();

  function mul(a, b) { return (a === 0 || b === 0) ? 0 : EXP[LOG[a] + LOG[b]]; }

  /** 오류 정정 부호 n 개를 만드는 생성 다항식. */
  function genPoly(n) {
    var g = [1];
    for (var i = 0; i < n; i++) {
      var ng = new Array(g.length + 1).fill(0);
      for (var j = 0; j < g.length; j++) {
        ng[j] ^= g[j];
        ng[j + 1] ^= mul(g[j], EXP[i]);
      }
      g = ng;
    }
    return g;
  }

  /** data 블록에 대한 오류 정정 바이트. */
  function ecBytes(data, n) {
    var g = genPoly(n);
    var buf = data.concat(new Array(n).fill(0));
    for (var i = 0; i < data.length; i++) {
      var f = buf[i];
      if (f === 0) continue;
      for (var j = 0; j < g.length; j++) buf[i + j] ^= mul(g[j], f);
    }
    return buf.slice(data.length);
  }

  // ---- 버전별 표 (오류 정정 M 만). [전체 코드워드, EC/블록, 1군 블록수, 1군 데이터, 2군 블록수, 2군 데이터] ----
  var M = {
    1:[26,10,1,16,0,0], 2:[44,16,1,28,0,0], 3:[70,26,1,44,0,0], 4:[100,18,2,32,0,0],
    5:[134,24,2,43,0,0], 6:[172,16,4,27,0,0], 7:[196,18,4,31,0,0], 8:[242,22,2,38,2,39],
    9:[292,22,3,36,2,37], 10:[346,26,4,43,1,44], 11:[404,30,1,50,4,51], 12:[466,22,6,36,2,37],
    13:[532,22,8,37,1,38], 14:[581,24,4,40,5,41], 15:[655,24,5,41,5,42], 16:[733,28,7,45,3,46],
    17:[815,28,10,46,1,47], 18:[901,26,9,43,4,44], 19:[991,26,3,44,11,45], 20:[1085,26,3,41,13,42]
  };

  /** 버전별 정렬 무늬 중심 좌표. */
  var ALIGN = {
    1:[], 2:[6,18], 3:[6,22], 4:[6,26], 5:[6,30], 6:[6,34], 7:[6,22,38], 8:[6,24,42],
    9:[6,26,46], 10:[6,28,50], 11:[6,30,54], 12:[6,32,58], 13:[6,34,62], 14:[6,26,46,66],
    15:[6,26,48,70], 16:[6,26,50,74], 17:[6,30,54,78], 18:[6,30,56,82], 19:[6,30,58,86], 20:[6,34,62,90]
  };

  function dataCount(v) { var t = M[v]; return t[0] - t[1] * (t[2] + t[4]); }

  /** 바이트 모드에서 길이 칸이 몇 비트인지. */
  function lenBits(v) { return v < 10 ? 8 : 16; }

  function utf8(s) {
    var out = [];
    for (var i = 0; i < s.length; i++) {
      var c = s.codePointAt(i);
      if (c > 0xffff) i++;
      if (c < 0x80) out.push(c);
      else if (c < 0x800) out.push(0xc0 | (c >> 6), 0x80 | (c & 63));
      else if (c < 0x10000) out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
      else out.push(0xf0 | (c >> 18), 0x80 | ((c >> 12) & 63), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
    }
    return out;
  }

  function pickVersion(n) {
    for (var v = 1; v <= 20; v++) {
      if (dataCount(v) >= 2 + (lenBits(v) / 8) + n) return v; // 모드 4비트 + 길이 + 본문
    }
    return 0;
  }

  // ---- 비트 쌓기 ----
  function Bits() { this.bytes = []; this.n = 0; }
  Bits.prototype.put = function (val, len) {
    for (var i = len - 1; i >= 0; i--) {
      var bit = (val >>> i) & 1;
      if (this.n % 8 === 0) this.bytes.push(0);
      if (bit) this.bytes[this.bytes.length - 1] |= 0x80 >>> (this.n % 8);
      this.n++;
    }
  };

  function codewords(text, v) {
    var body = utf8(text);
    var b = new Bits();
    b.put(4, 4);                      // 바이트 모드
    b.put(body.length, lenBits(v));
    for (var i = 0; i < body.length; i++) b.put(body[i], 8);

    var cap = dataCount(v) * 8;
    b.put(0, Math.min(4, cap - b.n)); // 끝 신호
    while (b.n % 8 !== 0) b.put(0, 1);
    var pad = [0xec, 0x11], k = 0;
    while (b.bytes.length < dataCount(v)) b.bytes.push(pad[k++ % 2]);
    return b.bytes;
  }

  /** 블록으로 나누고 오류 정정을 붙여 번갈아 엮습니다. */
  function interleave(data, v) {
    var t = M[v], ec = t[1], g1 = t[2], d1 = t[3], g2 = t[4], d2 = t[5];
    var blocks = [], p = 0, i, j;
    for (i = 0; i < g1; i++) { blocks.push(data.slice(p, p + d1)); p += d1; }
    for (i = 0; i < g2; i++) { blocks.push(data.slice(p, p + d2)); p += d2; }
    var ecs = blocks.map(function (bl) { return ecBytes(bl, ec); });

    var out = [], maxD = Math.max(d1, d2);
    for (j = 0; j < maxD; j++) for (i = 0; i < blocks.length; i++) if (j < blocks[i].length) out.push(blocks[i][j]);
    for (j = 0; j < ec; j++) for (i = 0; i < ecs.length; i++) out.push(ecs[i][j]);
    return out;
  }

  // ---- 바탕 깔기 ----
  function blank(size) {
    var m = [], r;
    for (r = 0; r < size; r++) m.push(new Array(size).fill(null));
    return m;
  }

  function finder(m, r, c) {
    for (var dr = -1; dr <= 7; dr++) for (var dc = -1; dc <= 7; dc++) {
      var rr = r + dr, cc = c + dc;
      if (rr < 0 || cc < 0 || rr >= m.length || cc >= m.length) continue;
      var on = (dr >= 0 && dr <= 6 && (dc === 0 || dc === 6)) ||
               (dc >= 0 && dc <= 6 && (dr === 0 || dr === 6)) ||
               (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4);
      m[rr][cc] = on;
    }
  }

  function alignAt(m, r, c) {
    for (var dr = -2; dr <= 2; dr++) for (var dc = -2; dc <= 2; dc++) {
      m[r + dr][c + dc] = Math.max(Math.abs(dr), Math.abs(dc)) !== 1;
    }
  }

  function skeleton(v) {
    var size = v * 4 + 17, m = blank(size), i;
    finder(m, 0, 0); finder(m, 0, size - 7); finder(m, size - 7, 0);

    for (i = 8; i < size - 8; i++) {           // 시간 무늬
      m[6][i] = i % 2 === 0;
      m[i][6] = i % 2 === 0;
    }

    var a = ALIGN[v];
    for (var x = 0; x < a.length; x++) for (var y = 0; y < a.length; y++) {
      var r = a[x], c = a[y];
      if ((r <= 8 && c <= 8) || (r <= 8 && c >= size - 9) || (r >= size - 9 && c <= 8)) continue;
      alignAt(m, r, c);
    }

    m[size - 8][8] = true;                     // 늘 검은 칸

    // 형식 정보 자리를 비워 둡니다(나중에 채웁니다).
    for (i = 0; i <= 8; i++) { if (m[8][i] === null) m[8][i] = false; if (m[i][8] === null) m[i][8] = false; }
    for (i = 0; i < 8; i++) { if (m[8][size - 1 - i] === null) m[8][size - 1 - i] = false; if (m[size - 1 - i][8] === null) m[size - 1 - i][8] = false; }

    if (v >= 7) {                              // 버전 정보 자리
      for (i = 0; i < 6; i++) for (var k = 0; k < 3; k++) {
        m[i][size - 11 + k] = false; m[size - 11 + k][i] = false;
      }
    }
    return m;
  }

  /** 자료가 들어가도 되는 칸인지. skeleton 에서 이미 쓴 칸은 null 이 아닙니다. */
  function free(mask, r, c) { return mask[r][c] === null; }

  function place(m, bytes) {
    var size = m.length, dir = -1, row = size - 1, bit = 0, total = bytes.length * 8;
    for (var col = size - 1; col > 0; col -= 2) {
      if (col === 6) col--;                    // 세로 시간 무늬는 건너뜁니다
      while (true) {
        for (var k = 0; k < 2; k++) {
          var c = col - k;
          if (free(m, row, c)) {
            var v = bit < total ? ((bytes[bit >> 3] >>> (7 - (bit & 7))) & 1) === 1 : false;
            m[row][c] = v;
            bit++;
          }
        }
        row += dir;
        if (row < 0 || row >= size) { row -= dir; dir = -dir; break; }
      }
    }
  }

  var MASKS = [
    function (r, c) { return (r + c) % 2 === 0; },
    function (r) { return r % 2 === 0; },
    function (r, c) { return c % 3 === 0; },
    function (r, c) { return (r + c) % 3 === 0; },
    function (r, c) { return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0; },
    function (r, c) { return ((r * c) % 2) + ((r * c) % 3) === 0; },
    function (r, c) { return (((r * c) % 2) + ((r * c) % 3)) % 2 === 0; },
    function (r, c) { return (((r + c) % 2) + ((r * c) % 3)) % 2 === 0; }
  ];

  /** 형식 정보 15비트. EC 레벨 M 은 00. */
  function formatBits(maskNo) {
    var data = (0 << 3) | maskNo;              // M = 0b00
    var rem = data << 10;
    for (var i = 14; i >= 10; i--) if ((rem >>> i) & 1) rem ^= 0x537 << (i - 10);
    return ((data << 10) | rem) ^ 0x5412;
  }

  function versionBits(v) {
    var rem = v << 12;
    for (var i = 17; i >= 12; i--) if ((rem >>> i) & 1) rem ^= 0x1f25 << (i - 12);
    return (v << 12) | rem;
  }

  /**
   * 형식 정보를 두 벌 넣습니다. 큰 자리 비트가 먼저 들어갑니다:
   * f[0] 이 15비트 가운데 가장 큰 자리이고, f[0] 은 (8,0) 과 (8, 끝) 에 갑니다.
   */
  function putFormat(m, maskNo) {
    var size = m.length, bits = formatBits(maskNo), j;
    var f = function (k) { return ((bits >>> (14 - k)) & 1) === 1; };

    for (j = 0; j <= 5; j++) m[8][j] = f(j);
    m[8][7] = f(6);
    m[8][8] = f(7);
    m[7][8] = f(8);
    for (j = 9; j <= 14; j++) m[14 - j][8] = f(j);

    // 두 번째 사본: 아래 세로 토막이 f[0]부터 위로, 오른쪽 가로 토막이 f[7]부터 오른쪽으로.
    for (j = 0; j <= 6; j++) m[size - 1 - j][8] = f(j);
    for (j = 7; j <= 14; j++) m[8][size - 15 + j] = f(j);

    m[size - 8][8] = true;
  }

  function putVersion(m, v) {
    if (v < 7) return;
    var size = m.length, bits = versionBits(v);
    for (var i = 0; i < 18; i++) {
      var on = ((bits >>> i) & 1) === 1;
      var r = Math.floor(i / 3), c = i % 3;
      m[r][size - 11 + c] = on;
      m[size - 11 + c][r] = on;
    }
  }

  // ---- 벌점. 표준의 네 가지 규칙. ----
  function penalty(m) {
    var size = m.length, score = 0, r, c, i, run, dark = 0;

    for (r = 0; r < size; r++) {
      run = 1;
      for (c = 1; c < size; c++) {
        if (m[r][c] === m[r][c - 1]) { run++; } else { if (run >= 5) score += run - 2; run = 1; }
      }
      if (run >= 5) score += run - 2;
    }
    for (c = 0; c < size; c++) {
      run = 1;
      for (r = 1; r < size; r++) {
        if (m[r][c] === m[r - 1][c]) { run++; } else { if (run >= 5) score += run - 2; run = 1; }
      }
      if (run >= 5) score += run - 2;
    }

    for (r = 0; r < size - 1; r++) for (c = 0; c < size - 1; c++) {
      var a = m[r][c];
      if (a === m[r][c + 1] && a === m[r + 1][c] && a === m[r + 1][c + 1]) score += 3;
    }

    var pat1 = [true, false, true, true, true, false, true, false, false, false, false];
    var pat2 = [false, false, false, false, true, false, true, true, true, false, true];
    function matches(get, at) {
      for (var k = 0; k < 11; k++) if (get(at + k) !== pat1[k]) return false;
      return true;
    }
    function matches2(get, at) {
      for (var k = 0; k < 11; k++) if (get(at + k) !== pat2[k]) return false;
      return true;
    }
    for (r = 0; r < size; r++) {
      (function (row) {
        var get = function (x) { return x >= 0 && x < size ? m[row][x] : false; };
        for (var x = 0; x <= size - 11; x++) { if (matches(get, x)) score += 40; if (matches2(get, x)) score += 40; }
      })(r);
    }
    for (c = 0; c < size; c++) {
      (function (col) {
        var get = function (y) { return y >= 0 && y < size ? m[y][col] : false; };
        for (var y = 0; y <= size - 11; y++) { if (matches(get, y)) score += 40; if (matches2(get, y)) score += 40; }
      })(c);
    }

    for (r = 0; r < size; r++) for (c = 0; c < size; c++) if (m[r][c]) dark++;
    var pct = (dark * 100) / (size * size);
    score += Math.floor(Math.abs(pct - 50) / 5) * 10;
    return score;
  }

  /**
   * @param force 덮개 번호 0~7 을 주면 그것만 씁니다. 없으면 벌점이 가장 낮은 것을 고릅니다.
   * @return true/false 의 2차원 배열. 가장자리 여백은 붙이지 않습니다.
   */
  function make(text, force) {
    var body = utf8(text);
    var v = pickVersion(body.length);
    if (!v) throw new Error("설정이 너무 깁니다");

    var bytes = interleave(codewords(text, v), v);
    var skel = skeleton(v);

    var best = null, bestScore = Infinity;
    for (var k = 0; k < 8; k++) {
      if (force !== undefined && force !== null && k !== force) continue;
      var m = skel.map(function (row) { return row.slice(); });
      place(m, bytes);
      // 자료 칸에만 덮개를 씌웁니다. 기능 칸은 skeleton 에서 이미 정해졌습니다.
      for (var r = 0; r < m.length; r++) for (var c = 0; c < m.length; c++) {
        if (free(skel, r, c) && MASKS[k](r, c)) m[r][c] = !m[r][c];
      }
      putFormat(m, k);
      putVersion(m, v);
      var s = penalty(m);
      if (s < bestScore) { bestScore = s; best = m; }
    }
    return best;
  }

  return { make: make, version: function (t) { return pickVersion(utf8(t).length); } };
})();

if (typeof module !== "undefined" && module.exports) module.exports = QR;
