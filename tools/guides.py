#!/usr/bin/env python3
"""앱마다 렌즈에서 보는 '쓰는 법'을 소개 사이트의 앱 목록(docs/index.html 의 APPS·REQ)에서 만듭니다.

사이트와 렌즈의 설명이 어긋나지 않게 한곳(사이트)에서 고치고 이것을 돌립니다.
    python3 tools/guides.py          # kit/.../Guides.kt 를 새로 씀
    python3 tools/guides.py --check  # 어긋나 있으면 실패
"""
import pathlib, re, sys, json

ROOT = pathlib.Path(__file__).resolve().parent.parent
SITE = ROOT / "docs" / "index.html"
OUT = ROOT / "kit" / "src" / "main" / "java" / "com" / "glim" / "kit" / "Guides.kt"


def parse():
    s = SITE.read_text(encoding="utf-8")
    apps = {}
    for m in re.finditer(r'^\s*\["([a-z]+)","((?:[^"\\]|\\.)*)","(?:[^"\\]|\\.)*","((?:[^"\\]|\\.)*)"\]', s, re.M):
        apps[m.group(1)] = (json.loads('"' + m.group(2) + '"'), json.loads('"' + m.group(3) + '"'))
    ai = json.loads(re.search(r'^var AI = ("(?:[^"\\]|\\.)*");', s, re.M).group(1))
    body = re.search(r'^var REQ = \{(.*?)^\};', s, re.M | re.S).group(1)
    req = {}
    for m in re.finditer(r'(\w+):(AI(?:\+("(?:[^"\\]|\\.)*"))?|("(?:[^"\\]|\\.)*"))', body):
        k = m.group(1)
        if m.group(4):
            req[k] = json.loads(m.group(4))
        else:
            req[k] = ai + ((" " + json.loads(m.group(3)).strip()) if m.group(3) else "")
    return apps, req


def kt(x):
    return json.dumps(x, ensure_ascii=False).replace("$", "\\$")


def build():
    apps, req = parse()
    rows = []
    for k in sorted(apps):
        name, what = apps[k]
        rows.append(f'        {kt(k)} to Guide({kt(name)}, {kt(what)}, {kt(req.get(k, ""))}),')
    return """package com.glim.kit

// tools/guides.py 가 소개 사이트(docs/index.html)의 앱 목록에서 만듭니다. 손으로 고치지 말고 사이트를 고친 뒤 다시 돌리세요.

/** 앱마다 렌즈에서 보는 쓰는 법: 무엇을 하는 앱인지와 처음 준비. 손짓은 [LensActivity] 가 모든 앱에 같게 덧붙입니다. */
object Guides {
    data class Guide(val name: String, val what: String, val need: String)

    /** 패키지 이름 끝(com.glim.<id>)으로 찾습니다. */
    fun of(id: String): Guide? = ALL[id]

    val ALL: Map<String, Guide> = mapOf(
""" + "\n".join(rows) + """
    )
}
"""


def main():
    want = build()
    if "--check" in sys.argv:
        if not OUT.exists() or OUT.read_text(encoding="utf-8") != want:
            print("다시 만들어야 함: kit/src/main/java/com/glim/kit/Guides.kt (python3 tools/guides.py)")
            return 1
        return 0
    OUT.write_text(want, encoding="utf-8")
    print("만듦:", len(want.splitlines()), "줄")
    return 0


if __name__ == "__main__":
    sys.exit(main())
