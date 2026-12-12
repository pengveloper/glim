#!/usr/bin/env python3
"""tools/ 의 설정 QR 만드는 쪽을 소개 사이트(docs/setup/)에도 올립니다.

안경 앱들이 "glim.oddunit.co.kr/setup" 에서 QR 을 만들라고 안내하므로, tools/ 쪽을 고치면 이것도 돌려 주세요.
    python3 tools/publish-setup.py          # 복사
    python3 tools/publish-setup.py --check  # 어긋나 있으면 실패
"""
import pathlib, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
PAGES = {"setup-qr.html": "index.html", "bus-qr.html": "bus.html"}


STEPS = {
    "index.html": (
        '<p class="sub"><b>이렇게 씁니다.</b> ① 아래에서 쓰는 곳(처음이면 <b>OpenAI</b>)을 고르고 키를 넣습니다. '
        'OpenAI 키는 platform.openai.com › API keys 에서 만들고, 요금은 OpenAI 에 직접 냅니다. '
        '② 넣는 대로 아래에 QR 이 바로 그려집니다. ③ 안경에서 <b>보고 묻기</b> 앱을 열고 이 화면의 QR 을 바라보면 설정이 들어갑니다. '
        '한 번 넣으면 기억·요리·확대 읽기 같은 다른 Glim 앱도 같이 씁니다. '
        '넣은 값은 어디로도 보내지 않고 이 브라우저 안에서만 QR 로 그려집니다.</p>'
    ),
    "bus.html": (
        '<p class="sub"><b>이렇게 씁니다.</b> ① 공공데이터포털(data.go.kr)에서 버스 도착 정보 활용 신청을 하고 받은 키를 넣습니다. '
        '② 넣는 대로 아래에 QR 이 바로 그려집니다. ③ 안경에서 <b>버스</b> 앱을 열고 이 화면의 QR 을 바라봅니다. '
        '넣은 값은 어디로도 보내지 않고 이 브라우저 안에서만 QR 로 그려집니다.</p>'
    ),
}


def build(src: str, name: str = "") -> str:
    import re
    # 사이트에서는 qr.js 가 한 단계 위에 있습니다.
    out = src.replace('<script src="qr.js"></script>', '<script src="../qr.js"></script>')
    # 사이트로 온 사람에게는 파일 이야기 대신 쓰는 순서를 보여 줍니다.
    if name in STEPS:
        out = re.sub(r'<p class="sub">.*?</p>', lambda _: STEPS[name], out, count=1, flags=re.S)
    return out


def main() -> int:
    bad = []
    for a, b in PAGES.items():
        want = build((ROOT / "tools" / a).read_text(encoding="utf-8"), b)
        out = ROOT / "docs" / "setup" / b
        if "--check" in sys.argv:
            if not out.exists() or out.read_text(encoding="utf-8") != want:
                bad.append(b)
        else:
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_text(want, encoding="utf-8")
    for b in bad:
        print("다시 올려야 함: docs/setup/" + b)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
