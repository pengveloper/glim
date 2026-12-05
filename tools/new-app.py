#!/usr/bin/env python3
"""
새 Glim 앱의 뼈대를 만듭니다.

    python3 tools/new-app.py tune 조율 조 --perm RECORD_AUDIO

만드는 것: 빌드 파일, 매니페스트, 이름, 앱 그림(한글 한 글자), 단위 시험 껍데기,
settings.gradle.kts 의 include 한 줄. 이미 있는 파일은 건드리지 않습니다.
앱의 알맹이(순수 로직, Check, MainActivity)는 손으로 씁니다.

앱 그림은 Noto Sans CJK 의 글자 윤곽을 벡터로 옮긴 것입니다(SIL OFL 1.1).
    python3 tools/new-app.py --icon-only ask 묻   # 그림만 다시
"""
import argparse, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"

PERMS = {
    "CAMERA": ('    <uses-permission android:name="android.permission.CAMERA" />\n'
               '    <uses-feature android:name="android.hardware.camera" android:required="false" />\n'),
    "RECORD_AUDIO": '    <uses-permission android:name="android.permission.RECORD_AUDIO" />\n',
    "INTERNET": ('    <uses-permission android:name="android.permission.INTERNET" />\n'
                 '    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />\n'),
    "LOCATION": ('    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />\n'
                 '    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />\n'),
    "VIBRATE": '    <uses-permission android:name="android.permission.VIBRATE" />\n',
}

GRADLE = '''import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.glim.%(id)s"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.glim.%(id)s"
        // 로키드 글래스 2 의 YodaOS-Sprite 는 Android 12 / API 32 기반입니다.
        minSdk = 31
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    // 릴리스 서명 키는 저장소에 두지 않습니다. 릴리스 워크플로가 비밀값에서 임시 파일로 풀어 씁니다.
    val keystore = System.getenv("GLIM_KEYSTORE")
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storeType = "PKCS12"
                storePassword = System.getenv("GLIM_KEYSTORE_PASSWORD")
                keyAlias = "glim"
                keyPassword = System.getenv("GLIM_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // 릴리스 빌드의 lint 는 이 빌드가 허락한 저장소가 주지 않는 도구를 더 받아 옵니다.
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // 렌즈 화면, 손짓, 머리 움직임, 소리, 카메라, 자리, 모델. 바깥 라이브러리는 쓰지 않습니다.
    implementation(project(":kit"))

    testImplementation("junit:junit:4.13.2")
}
'''

MANIFEST = '''<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

%(perms)s    <application
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:supportsRtl="true"%(clear)s
        android:theme="@style/Theme.Lens">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:screenOrientation="portrait"
            android:configChanges="orientation|screenSize|keyboardHidden"
            android:windowSoftInputMode="stateAlwaysHidden|adjustNothing"
            android:launchMode="singleTask">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
'''

TEST = '''package com.glim.%(id)s

import org.junit.Assert.assertEquals
import org.junit.Test

/** 기기 없이 돌리는 시험. 순수 로직을 [Check] 가 훑습니다. */
class %(cls)sTest {
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
'''

ICON = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/lens_icon_bg" />
    <foreground android:drawable="@drawable/ic_launcher_fg" />
    <monochrome android:drawable="@drawable/ic_launcher_fg" />
</adaptive-icon>
'''


def glyph_path(ch, box=40.0, cx=54.0, cy=54.0):
    """글자 하나의 윤곽을 108 모눈 가운데에 맞춘 pathData 로."""
    from fontTools.ttLib import TTCollection
    from fontTools.pens.svgPathPen import SVGPathPen
    from fontTools.pens.boundsPen import BoundsPen
    from fontTools.pens.transformPen import TransformPen
    col = TTCollection(FONT)
    font = next((f for f in col.fonts if "KR" in f["name"].getDebugName(1)), col.fonts[0])
    gs = font.getGlyphSet()
    name = font.getBestCmap().get(ord(ch))
    if name is None:
        sys.exit("글꼴에 '%s' 가 없습니다" % ch)
    bp = BoundsPen(gs); gs[name].draw(bp)
    x0, y0, x1, y1 = bp.bounds
    s = box / max(x1 - x0, y1 - y0)
    # 글꼴은 y 가 위로, 화면은 아래로 자랍니다.
    t = (s, 0, 0, -s, cx - s * (x0 + x1) / 2, cy + s * (y0 + y1) / 2)
    pen = SVGPathPen(gs, ntos=lambda v: ("%.2f" % v).rstrip("0").rstrip("."))
    gs[name].draw(TransformPen(pen, t))
    return pen.getCommands()


def icon_xml(ch):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- \'%s\' 한 글자. Noto Sans CJK 의 윤곽을 옮긴 것입니다(SIL OFL 1.1). -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
            '    <path\n        android:fillColor="#6EF7A0"\n        android:pathData="%s" />\n'
            '</vector>\n') % (ch, glyph_path(ch))


def put(path, text, force=False):
    if os.path.exists(path) and not force:
        print("  그대로  ", os.path.relpath(path, ROOT)); return
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print("  만듦    ", os.path.relpath(path, ROOT))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("id"); ap.add_argument("name"); ap.add_argument("glyph", nargs="?")
    ap.add_argument("--perm", default="", help="쉼표로: " + ",".join(PERMS))
    ap.add_argument("--icon-only", action="store_true")
    a = ap.parse_args()
    if a.icon_only:
        # new-app.py --icon-only <id> <글자>
        put(os.path.join(ROOT, a.id, "src/main/res/drawable/ic_launcher_fg.xml"), icon_xml(a.name), force=True)
        return
    app = os.path.join(ROOT, a.id)
    perms = [p for p in a.perm.split(",") if p]
    for p in perms:
        if p not in PERMS: sys.exit("모르는 권한: " + p)
    body = "".join(PERMS[p] for p in perms)
    if body: body += "\n"
    clear = '\n        android:usesCleartextTraffic="true"' if "INTERNET" in perms else ""
    v = {"id": a.id, "cls": a.id[0].upper() + a.id[1:], "perms": body, "clear": clear}

    put(os.path.join(app, "build.gradle.kts"), GRADLE % v)
    put(os.path.join(app, "src/main/AndroidManifest.xml"), MANIFEST % v)
    put(os.path.join(app, "src/main/res/values/strings.xml"),
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <string name="app_name">%s</string>\n</resources>\n' % a.name)
    put(os.path.join(app, "src/main/res/mipmap-anydpi-v26/ic_launcher.xml"), ICON)
    put(os.path.join(app, "src/main/res/drawable/ic_launcher_fg.xml"), icon_xml(a.glyph or a.name[0]))
    put(os.path.join(app, "src/test/java/com/glim/%s/%sTest.kt" % (a.id, v["cls"])), TEST % v)
    os.makedirs(os.path.join(app, "src/main/java/com/glim", a.id), exist_ok=True)

    sp = os.path.join(ROOT, "settings.gradle.kts")
    s = open(sp, encoding="utf-8").read()
    line = 'include(":%s")' % a.id
    if line not in s:
        open(sp, "w", encoding="utf-8").write(s.rstrip("\n") + "\n" + line + "\n")
        print("  넣음    ", line)


if __name__ == "__main__":
    main()
