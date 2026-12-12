#!/usr/bin/env python3
"""Glim 소개 사이트(docs/)의 방문 통계(Google 애널리틱스 4) 태그를 한곳에서 관리한다.

  python3 tools/analytics.py          # docs/ 아래 모든 HTML 에 태그를 넣거나 최신으로 맞춘다
  python3 tools/analytics.py --check  # 빠진 페이지가 있으면 실패(새 페이지를 만든 뒤 돌려 볼 것)

정해 둔 것
- 광고용 저장(ad_storage 등)은 모든 곳에서 끈다.
- 유럽경제지역·영국·스위스에서는 통계용 쿠키도 끄고 시작한다(동의 창을 두지 않으므로).
- Google 신호(교차 기기 추적)와 광고 개인화는 쓰지 않는다.

측정 ID(G-…)는 페이지에 그대로 드러나는 공개 값이라 비밀이 아니다.
"""
import pathlib
import re
import sys

MEASUREMENT_ID = "G-8011WME99J"

STRICT_REGIONS = [
    "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IS", "IE", "IT",
    "LV", "LI", "LT", "LU", "MT", "NL", "NO", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "GB", "CH",
]

START = "<!-- analytics:start (tools/analytics.py 가 넣는다) -->"
END = "<!-- analytics:end -->"

SNIPPET = f"""{START}
<script async src="https://www.googletagmanager.com/gtag/js?id={MEASUREMENT_ID}"></script>
<script>
window.dataLayer = window.dataLayer || [];
function gtag(){{dataLayer.push(arguments);}}
gtag("consent", "default", {{ad_storage: "denied", ad_user_data: "denied", ad_personalization: "denied", analytics_storage: "granted"}});
gtag("consent", "default", {{analytics_storage: "denied", region: {STRICT_REGIONS!r}}});
gtag("js", new Date());
gtag("config", "{MEASUREMENT_ID}", {{allow_google_signals: false, allow_ad_personalization_signals: false}});
</script>
{END}"""

BLOCK = re.compile(re.escape(START) + r".*?" + re.escape(END), re.S)


def ensure(html: str) -> str:
    if START in html:
        return BLOCK.sub(lambda _: SNIPPET, html, count=1)
    i = html.lower().find("</head>")
    if i < 0:
        return html
    return html[:i] + SNIPPET + "\n" + html[i:]


def main() -> int:
    root = pathlib.Path(__file__).resolve().parent.parent / "docs"
    check = "--check" in sys.argv
    missing, changed = [], []
    for p in sorted(root.rglob("*.html")):
        s = p.read_text(encoding="utf-8")
        # 설정 QR 쪽은 열쇠를 넣는 곳이라 통계 태그를 넣지 않습니다.
        if "</head>" not in s.lower() or p.relative_to(root).parts[0] == "setup":
            continue
        t = ensure(s)
        if t != s:
            (missing if check else changed).append(p.relative_to(root))
            if not check:
                p.write_text(t, encoding="utf-8")
    if check:
        for m in missing:
            print("태그가 없거나 낡음:", m)
        return 1 if missing else 0
    for c in changed:
        print("넣음:", c)
    return 0


if __name__ == "__main__":
    sys.exit(main())
