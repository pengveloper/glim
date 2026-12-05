#!/usr/bin/env python3
"""릴리스 안내 글을 앱 목록(tools/apps.tsv)에서 만듭니다. 앱을 더해도 워크플로를 고치지 않습니다."""
import os, sys

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
repo = os.environ.get("GITHUB_REPOSITORY", "pengveloper/glim")
title = os.environ.get("TITLE", "Glim · 최신 빌드")
sha = os.environ.get("GITHUB_SHA", "")[:12]
signed = os.environ.get("SIGNED_WITH", "디버그 키")
built = set(sys.argv[1:])

groups = {}
for line in open(os.path.join(root, "tools", "apps.tsv"), encoding="utf-8"):
    if not line.strip() or line.startswith("#"):
        continue
    aid, name, group, blurb = (line.rstrip("\n").split("\t") + ["", "", ""])[:4]
    if built and aid not in built:
        continue
    groups.setdefault(group, []).append((aid, name, blurb))

out = ["%s · %s" % (title, sha), "", "**받기** — 휴대폰 브라우저에서 바로", ""]
for group, apps in groups.items():
    out.append("**%s**" % group)
    for aid, name, blurb in apps:
        out.append("- [%s](https://github.com/%s/releases/download/ask-latest/glim-%s.apk) — %s" % (name, repo, aid, blurb))
    out.append("")
out += [
    "**안경에 넣기** — Hi Rokid → 홈 → 도구상자 → 안경 앱 관리에서 받은 APK 를 고릅니다.",
    "'휴대폰' 묶음의 앱만 휴대폰에 그대로 설치합니다.",
    "",
    "**모델을 쓰는 앱**은 '보고 묻기'에 넣은 설정을 같이 씁니다. `tools/setup-qr.html` 로 만든 QR 을",
    "보고 묻기에서 한 번만 읽으면 됩니다.",
    "",
    "**자리를 쓰는 앱**(길 안내, 버스 등)은 안경에 GPS 가 없어 휴대폰의 자리를 빌립니다.",
    "안경과 휴대폰에 HUD 커넥터를 넣고, 휴대폰 쪽에서 '자리 빌려주기'를 켜세요.",
    "",
    "서명: %s." % signed,
    "앱끼리 설정과 자리를 나누려면 서명이 같아야 합니다. 여기 있는 것들은 한 번에 같이 만든 것이라 서로 통합니다.",
    "",
    "실제 로키드 글래스 2 에서 확인했는지는 README 의 진행 상황 표를 보세요.",
]
print("\n".join(out))
