#!/usr/bin/env python3
"""
카탈로그 쪽(docs/index.html)의 '더 있는 앱' 자리를 다시 짭니다.

앱 목록은 tools/apps.tsv 에서, 앱마다의 긴 설명은 아래 MORE 에서 옵니다.
처음 여덟 개는 쪽 위쪽에 렌즈 미리보기와 함께 손으로 짠 자리가 따로 있어 여기서 다루지 않습니다.
    python3 tools/site.py
"""
import json, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FIRST = ["pad", "ask", "web", "route", "hud", "relay", "read", "cue", "talk"]

# id: (왜 안경이어야 하는지, 필요한 것들)
MORE = {
 "bus":     ("정류소에서 휴대폰을 꺼내 앱을 열고 정류소를 찾는 삼십 초를 없앱니다. 서울과 전국 공공 API 를 직접 읽습니다.", ["휴대폰 자리", "공공 API 열쇠"]),
 "caption": ("시끄러운 식당, 마스크 쓴 상대, 웅얼거리는 강연. 굳은 글만 위로 올려 글자가 춤추지 않고, 놓친 줄은 되짚어 봅니다.", ["마이크"]),
 "height":  ("눈높이를 알면 내려다본 각이 거리이고 올려다본 각이 높이입니다. 보는 동안 숫자가 그 자리에서 바뀝니다.", ["머리 센서"]),
 "level":   ("고개를 기울여도 선은 수평을 지킵니다. 그 선에 액자 윗변을 겹쳐 보면 됩니다. 경사로 기준(1/12)도 봐 줍니다.", ["머리 센서"]),
 "neck":    ("각도가 아니라 이어진 시간을 봅니다. 잠깐 든 것은 쉰 것으로 치지 않고, 목이 받는 무게를 kg 으로 보여 줍니다.", ["머리 센서"]),
 "stretch": ("스트레칭 영상은 따라 하는지 알 길이 없습니다. 여기서는 덜 가면 시간이 멈춥니다. 화면을 안 봐도 소리로 따라 합니다.", ["머리 센서"]),
 "doze":    ("힘이 풀려 천천히 떨어졌다 홱 들리는 고개와, 책을 보려고 숙인 고개를 가려냅니다. 운전 중 안전장치는 아닙니다.", ["머리 센서"]),
 "count":   ("손목시계는 팔이 움직이는 운동만 셉니다. 머리는 몸통이 움직이면 같이 움직입니다. 하나씩 소리 내어 세어 줍니다.", ["머리 센서"]),
 "stride":  ("머리는 몸통에 붙어 있어 몸의 튐을 그대로 받습니다. 고칠 것 하나만 삼십 초에 한 번 말로 알려 줍니다.", ["머리 센서"]),
 "tilt":    ("지하철 손잡이를 잡고, 장 본 봉지를 들고도 합니다. 규칙은 원래 것 그대로입니다.", ["머리 센서"]),
 "nodok":   ("curl 한 줄로 안경에 묻고 기다립니다. 끄덕이면 yes, 가로저으면 no, 답이 없으면 timeout. 설거지를 하다가도 답합니다.", ["머리 센서", "같은 Wi-Fi"]),
 "tune":    ("두 손은 줄과 줄감개에 있습니다. 고개를 숙이지 않고 맞춥니다. 배음이 센 소리에서도 옥타브를 틀리지 않습니다.", ["마이크"]),
 "sound":   ("이어폰을 끼고 있거나 귀가 잘 안 들릴 때. 소리를 받아 적지 않고 크기·높이·되풀이의 모양만 봅니다.", ["마이크"]),
 "filler":  ("녹음해서 다시 들어야 아는 것을 말하는 동안 봅니다. 숫자가 올라가는 것만으로도 버릇이 줄어듭니다.", ["마이크"]),
 "timer":   ("\"삼 분\", \"세 시간\", \"스무 분\", \"한 시간 반\" 을 다 알아듣습니다. 손이 젖어 있어도, 타이머가 여러 개여도 됩니다.", ["마이크"]),
 "memo":    ("메모가 사라지는 까닭은 적기까지 걸리는 시간입니다. 모은 것은 같은 Wi-Fi 의 휴대폰에서 주소로 열어 가져갑니다.", ["마이크"]),
 "sun":     ("\"남향이에요\" 가 정말인지, 겨울 오후에도 볕이 드는지. 그 시각의 해 높이까지 고개를 들어 앞이 트였는지도 봅니다.", ["머리 센서", "휴대폰 자리"]),
 "star":    ("휴대폰을 하늘로 들면 밝은 화면에 별이 덜 보입니다. 초록 글씨 몇 자는 밤눈을 덜 해칩니다. 행성 다섯과 달까지.", ["머리 센서", "휴대폰 자리"]),
 "pin":     ("메모는 대개 '언제' 가 아니라 '어디서' 필요합니다. 그 자리에서 보던 쪽까지 박혀서, 고개를 돌리면 화살표가 앞을 가리킵니다.", ["머리 센서", "휴대폰 자리", "마이크"]),
 "hue":     ("옷을 맞춰 입을 때, 전선 색을 볼 때, 익은 과일을 고를 때. 사진은 찍지 않고 가운데 색만 읽습니다.", ["카메라"]),
 "price":   ("글자는 모델이 읽고 셈은 안경이 합니다. 모델에게 셈을 맡기면 그럴듯한 틀린 숫자가 나옵니다. $12.99/lb 는 100g 값으로도.", ["카메라", "내 모델"]),
 "steps":   ("손에 밀가루가 묻었을 때가 바로 다음 단계가 궁금한 때입니다. \"5분\" 이 들어 있으면 저절로 잽니다.", ["내 모델", "마이크", "머리 센서"]),
 "glance":  ("계속 떠드는 안내가 아니라, 옆에서 가끔 \"저기 빵집 있네\" 하는 동행. 서 있으면 쉬고, 같은 말은 다시 하지 않습니다.", ["카메라", "내 모델"]),
 "label":   ("주전자를 보며 \"kettle\" 을 듣는 것과 목록에서 읽는 것은 다릅니다. 영어·일본어·중국어 등 일곱 가지 말.", ["카메라", "내 모델"]),
 "vocab":   ("버스 손잡이를 잡고도, 설거지를 하면서도 됩니다. 아는 것은 며칠 뒤에, 모르는 것은 십 분 뒤에 다시 나옵니다.", ["머리 센서"]),
 "quote":   ("책을 덮고 휴대폰을 들면 읽던 흐름이 끊깁니다. 문장을 보고 탭하면 옮겨져 책별로 쌓이고, 나중에 한꺼번에 꺼냅니다.", ["카메라", "내 모델"]),
 "rsvp":    ("영어용 앱처럼 낱말 하나씩 띄우면 한국어는 어색합니다. 짧은 어절은 묶고, 빠르기는 글자 수로 재고, 쉼표에서 숨을 쉽니다.", ["카메라는 골라서"]),
}

GLYPH = {}  # 앱 그림의 글자. 각 앱의 ic_launcher_fg.xml 첫머리 주석에서 읽습니다.

def glyph(aid):
    p = os.path.join(ROOT, aid, "src/main/res/drawable/ic_launcher_fg.xml")
    try:
        m = re.search(r"<!-- '(.)' 한 글자", open(p, encoding="utf-8").read())
        return m.group(1) if m else ""
    except OSError:
        return ""

def main():
    apps = []
    for line in open(os.path.join(ROOT, "tools/apps.tsv"), encoding="utf-8"):
        if not line.strip() or line.startswith("#"):
            continue
        aid, name, group, blurb = (line.rstrip("\n").split("\t") + ["", "", ""])[:4]
        if aid in FIRST:
            continue
        if aid not in MORE:
            sys.exit("MORE 에 '%s' 의 설명이 없습니다" % aid)
        why, needs = MORE[aid]
        apps.append({"id": aid, "name": name, "group": group, "what": blurb, "why": why, "needs": needs, "glyph": glyph(aid) or name[0]})
    data = json.dumps(apps, ensure_ascii=False, separators=(",", ":"))

    p = os.path.join(ROOT, "docs/index.html")
    s = open(p, encoding="utf-8").read()
    a, b = "/*MORE-DATA*/", "/*END-MORE-DATA*/"
    if a not in s or b not in s:
        sys.exit("docs/index.html 에 자리 표시가 없습니다")
    s = s[:s.index(a) + len(a)] + "var MORE=" + data + ";" + s[s.index(b):]
    s = re.sub(r'(<span id="more-n">)[^<]*(</span>)', r"\g<1>%d\g<2>" % len(apps), s)
    open(p, "w", encoding="utf-8").write(s)
    print("앱 %d개를 넣었습니다" % len(apps))

if __name__ == "__main__":
    main()
