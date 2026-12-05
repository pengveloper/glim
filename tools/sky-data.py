#!/usr/bin/env python3
"""
'하늘' 앱이 읽는 별과 별자리 선 자료(sky/src/main/assets/sky.txt)를 만듭니다.

    python3 -I tools/sky-data.py <d3-celestial 의 data 폴더>

자료는 d3-celestial(https://github.com/ofrohn/d3-celestial, BSD-3-Clause, Olaf Frohn)의
stars.6.json · constellations.lines.json · constellations.json 에서 추립니다.
맨눈으로 보이는 밝기까지의 별과, 별자리 선이 지나는 별만 남깁니다.
"""
import json, math, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MAG = 4.6

def ra(lon): return lon % 360.0

def apart(a, b):
    r1, d1, r2, d2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    c = math.sin(d1) * math.sin(d2) + math.cos(d1) * math.cos(d2) * math.cos(r1 - r2)
    return math.degrees(math.acos(max(-1.0, min(1.0, c))))

def named():
    """이름을 아는 밝은 별. 손으로 적어 둔 목록(시, 도)을 자료의 별과 가장 가까운 것끼리 맞춥니다."""
    src = open(os.path.join(ROOT, "tools/star-names.tsv"), encoding="utf-8").read()
    out = []
    for line in src.splitlines():
        if not line.strip() or line.startswith("#"): continue
        name, note, h, d = line.split("\t")
        out.append((name, note, float(h) * 15.0, float(d)))
    return out

def main():
    src = sys.argv[1]
    stars = [(ra(f["geometry"]["coordinates"][0]), f["geometry"]["coordinates"][1], float(f["properties"]["mag"]))
             for f in json.load(open(os.path.join(src, "stars.6.json"), encoding="utf-8"))["features"]]
    lines = json.load(open(os.path.join(src, "constellations.lines.json"), encoding="utf-8"))["features"]
    names = {f["id"]: f["properties"] for f in json.load(open(os.path.join(src, "constellations.json"), encoding="utf-8"))["features"]}

    keep = {i for i, s in enumerate(stars) if s[2] <= MAG}
    # 선이 지나는 별은 어두워도 남깁니다. 선 끝에 별이 없으면 허공에 그은 것처럼 보입니다.
    grid = {}
    for i, s in enumerate(stars): grid.setdefault((int(s[0]), int(s[1])), []).append(i)
    def nearest(p, within):
        best, bd = None, within
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for i in grid.get(((int(p[0]) + dx) % 360, int(p[1]) + dy), []):
                    d = apart(p, stars[i])
                    if d < bd: best, bd = i, d
        return best
    for f in lines:
        for seg in f["geometry"]["coordinates"]:
            for lon, lat in seg:
                i = nearest((ra(lon), lat), 0.08)
                if i is not None: keep.add(i)

    label = {}
    for name, note, r, d in named():
        best = min(range(len(stars)), key=lambda i: apart((r, d), stars[i]) + 0.02 * stars[i][2])
        if apart((r, d), stars[best]) > 0.4: sys.exit("자료에 '%s' 가 없습니다" % name)
        label[best] = (name, note); keep.add(best)

    out = ["# 별과 별자리 선. tools/sky-data.py 가 만듭니다. 손으로 고치지 마세요.",
           "# 자료: d3-celestial (BSD-3-Clause, Copyright (c) 2015 Olaf Frohn). 2000년 기준 자리.",
           "# S 적경(천분의 일 도) 적위(천분의 일 도) 밝기(십분의 일 등급) [이름|덧말]"]
    for i in sorted(keep, key=lambda i: stars[i][2]):
        r, d, m = stars[i]
        tail = ("\t%s|%s" % label[i]) if i in label else ""
        out.append("S %d %d %d%s" % (round(r * 1000), round(d * 1000), round(m * 10), tail))
    out.append("# C 약자|우리말 이름|순위(1 이 가장 알아보기 쉬움)   L 꺾은선의 점들")
    n = 0
    for f in sorted(lines, key=lambda f: f["id"]):
        p = names.get(f["id"], {})
        ko = re.sub(r"자리$", "", p.get("ko") or p.get("name") or f["id"])
        out.append("C %s|%s|%s" % (f["id"], ko, f["properties"].get("rank", "3")))
        for seg in f["geometry"]["coordinates"]:
            out.append("L " + " ".join("%d,%d" % (round(ra(lon) * 1000), round(lat * 1000)) for lon, lat in seg)); n += 1
    path = os.path.join(ROOT, "sky/src/main/assets/sky.txt")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "w", encoding="utf-8").write("\n".join(out) + "\n")
    print("별 %d개(이름 %d), 별자리 %d개, 선 %d줄, %d바이트" % (len(keep), len(label), len(lines), n, os.path.getsize(path)))

if __name__ == "__main__":
    main()
