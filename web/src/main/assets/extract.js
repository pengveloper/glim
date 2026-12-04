/*
  본문만 뽑아내기.

  안경 화면에 웹 페이지를 그대로 띄우면 아무것도 읽히지 않습니다. 메뉴·광고·바닥글을 걷어내고
  읽을 글만 남겨 렌즈 폭으로 다시 흘려야 합니다. HTML 을 읽고 고르는 일은 WebView 안에서
  하는 게 가장 정확해서(리디렉션·자바스크립트·문자 집합을 브라우저가 이미 처리해 둡니다)
  여기서 뽑아 글로 내보냅니다.

  내보내는 모양은 읽기 대기열과 똑같습니다. 그래서 받는 쪽은 파서가 하나뿐입니다.

    #t 제목
    #s 사이트
    #l 3 https://… 보이는 글
    h|p|i|q|c 한 줄      새 덩이
    + 한 줄              앞 덩이에 이어

  링크는 본문 안에 `자세히[3]` 처럼 번호가 박힙니다. 포인터가 없는 기기라 번호를 말하는 쪽이
  커서를 옮기는 것보다 빠릅니다.
*/
(function () {
  "use strict";

  var MAX_CHARS = 120000;   // 아주 긴 쪽에서 안경이 버벅이지 않게
  var MAX_LINKS = 60;

  // ---- 걷어낼 것 ----
  var DROP = "script,style,noscript,iframe,svg,canvas,form,button,input,select,textarea," +
             "nav,header,footer,aside,figure figcaption,template,dialog";
  var JUNK = /(^|[-_\s])(nav|menu|header|footer|sidebar|aside|share|social|comment|related|recommend|promo|advert|ads?|banner|cookie|popup|modal|subscribe|newsletter|breadcrumb|pagination|toolbar|skip|hidden)([-_\s]|$)/i;

  function junky(el) {
    var s = (el.className && el.className.baseVal !== undefined ? el.className.baseVal : el.className) || "";
    return JUNK.test(" " + s + " ") || JUNK.test(" " + (el.id || "") + " ");
  }

  function visible(el) {
    if (el.hidden) return false;
    if (el.getAttribute && el.getAttribute("aria-hidden") === "true") return false;
    var st = null;
    try { st = window.getComputedStyle(el); } catch (e) { return true; }
    if (!st) return true;
    return st.display !== "none" && st.visibility !== "hidden";
  }

  // ---- 본문 덩어리 고르기 ----
  // 문단이 많고 링크가 적은 곳이 본문일 가능성이 큽니다.
  function pickRoot(root) {
    var best = null, bestScore = 0;
    var holders = root.querySelectorAll("article,main,[role=main],section,div,td");
    for (var i = 0; i < holders.length; i++) {
      var el = holders[i];
      if (junky(el) || !visible(el)) continue;
      var ps = el.querySelectorAll(":scope > p, :scope > ul > li, :scope > ol > li, :scope > h2, :scope > h3, :scope > pre, :scope > blockquote");
      if (!ps.length) continue;
      var text = 0;
      for (var j = 0; j < ps.length; j++) text += (ps[j].innerText || "").trim().length;
      if (text < 140) continue;
      var links = el.querySelectorAll("a").length;
      var score = text - links * 40;
      if (el.tagName === "ARTICLE" || el.getAttribute("role") === "main" || el.tagName === "MAIN") score *= 1.6;
      if (score > bestScore) { bestScore = score; best = el; }
    }
    return best || root;
  }

  // ---- 내보내기 ----
  var out = [];
  var links = [];
  var seen = Object.create(null);
  var chars = 0;

  function put(kind, text) {
    if (chars > MAX_CHARS) return;
    var lines = String(text).replace(/\r\n/g, "\n").split("\n");
    var wrote = false;
    for (var i = 0; i < lines.length; i++) {
      var l = lines[i].replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, " ");
      if (kind !== "c") l = l.replace(/[ \t]+/g, " ").trim();
      if (!l && kind !== "c") continue;
      out.push((wrote ? "+" : kind) + " " + l);
      wrote = true;
      chars += l.length;
    }
  }

  /** 글 안의 링크에 번호를 붙여 돌려줍니다: "자세히[3]". */
  function textWithLinks(el) {
    var parts = [];
    walk(el);
    return parts.join("").replace(/[ \t]+/g, " ").trim();

    function walk(node) {
      for (var n = node.firstChild; n; n = n.nextSibling) {
        if (n.nodeType === 3) { parts.push(n.nodeValue); continue; }
        if (n.nodeType !== 1) continue;
        if (n.matches && n.matches(DROP)) continue;
        if (n.tagName === "A") {
          var href = n.getAttribute("href") || "";
          var label = (n.innerText || n.textContent || "").replace(/\s+/g, " ").trim();
          if (!href || href.charAt(0) === "#" || /^(javascript|mailto|tel):/i.test(href)) { parts.push(label); continue; }
          var abs = n.href || href;
          var num = seen[abs];
          if (num === undefined) {
            if (links.length >= MAX_LINKS) { parts.push(label); continue; }
            num = links.length + 1;
            seen[abs] = num;
            links.push({ n: num, href: abs, text: label || abs });
          }
          parts.push(label + "[" + num + "]");
          continue;
        }
        if (n.tagName === "BR") { parts.push("\n"); continue; }
        walk(n);
      }
    }
  }

  function emit(root) {
    var want = "h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,dt,dd";
    var nodes = root.querySelectorAll(want);
    var last = "";
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (junky(el) || !visible(el)) continue;
      // 중첩된 목록 안의 p 처럼 두 번 나오는 것을 막습니다.
      if (el.parentElement && el.parentElement.closest && el.parentElement.closest("li,blockquote,pre") &&
          el.tagName === "P") continue;

      var tag = el.tagName;
      var text = tag === "PRE" ? (el.innerText || el.textContent || "") : textWithLinks(el);
      if (!text || !text.trim()) continue;
      if (text === last) continue;      // 같은 글이 잇따르면 한 번만
      last = text;

      if (/^H[1-6]$/.test(tag)) put("h", text);
      else if (tag === "LI" || tag === "DD" || tag === "DT") put("i", text);
      else if (tag === "BLOCKQUOTE") put("q", text);
      else if (tag === "PRE") put("c", text.replace(/\s+$/, ""));
      else put("p", text);
    }
  }

  function title(doc) {
    var og = doc.querySelector('meta[property="og:title"],meta[name="twitter:title"]');
    var t = (og && og.getAttribute("content")) || "";
    if (!t) { var h1 = doc.querySelector("h1"); t = (h1 && h1.innerText) || ""; }
    if (!t) t = doc.title || "";
    return t.replace(/\s+/g, " ").trim().slice(0, 140);
  }

  try {
    var doc = document;
    // 원본을 건드리지 않게 복제본에서 걷어냅니다.
    var clone = doc.body ? doc.body.cloneNode(true) : null;
    if (clone) {
      var drop = clone.querySelectorAll(DROP);
      for (var i = 0; i < drop.length; i++) if (drop[i].parentNode) drop[i].parentNode.removeChild(drop[i]);
      var all = clone.querySelectorAll("*");
      for (var j = 0; j < all.length; j++) if (junky(all[j]) && all[j].parentNode) all[j].parentNode.removeChild(all[j]);
    }

    var head = [];
    head.push("#t " + title(doc));
    head.push("#s " + location.host.replace(/^www\./, ""));

    emit(clone ? pickRoot(clone) : doc.body);

    // 본문을 못 찾았으면 쪽 전체에서 다시 한 번
    if (!out.length && doc.body) { out = []; links = []; seen = Object.create(null); chars = 0; emit(doc.body); }

    for (var k = 0; k < links.length; k++) {
      head.push("#l " + links[k].n + " " + links[k].href + " " + links[k].text.replace(/\s+/g, " ").slice(0, 80));
    }
    return head.concat(out).join("\n");
  } catch (e) {
    return "#t 읽지 못했습니다\np " + (e && e.message ? String(e.message).slice(0, 200) : "알 수 없는 까닭");
  }
})();
