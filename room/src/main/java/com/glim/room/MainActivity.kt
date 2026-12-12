package com.glim.room

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.provider.Settings
import java.net.InetAddress
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.util.Base64
import com.glim.kit.Ears
import com.glim.kit.Eye
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Keys
import com.glim.kit.Mic
import com.glim.kit.MicTune
import com.glim.kit.Clip
import com.glim.kit.Cue
import com.glim.kit.Voice
import com.glim.kit.Serve
import com.glim.kit.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 이음 — 한 방에서 계속 이야기하고, 필요할 때만 방을 나눕니다. 다른 방의 이야기도 기억해 답합니다.
 *
 * 방과 기록은 내 대화방 서버에 있습니다. 처음 열면 여섯 자리 숫자가 뜨고, 휴대폰의 대화방 화면
 * (연결 › 안경 짝짓기)에 그 숫자를 넣으면 이 안경이 이어집니다.
 *
 *   톡              말하기 / 그만 듣기 / 기다리는 중이면 그만두기 / 실패했으면 다시 보내기
 *   앞으로 쓸기       처음 화면·답의 끝에서는 '보고 묻기'(한 장 찍고 물음 듣기), 긴 답에서는 다음 쪽
 *   뒤로 쓸기         앞 쪽, 목록에서 고르기
 *   길게             방 목록 · 지난 대화 · 새 방 · 보고 묻기 · 설정
 *
 * 편하게: 앱을 열면 바로 듣고, 답을 읽어 준 뒤 잠깐 더 들어 이어 묻게 합니다(둘 다 끌 수 있음).
 * 밖의 부탁: Claude 같은 곳이 커넥터로 사진을 부탁하거나 글을 보내면 렌즈에 띄웁니다(앱이 열려 있을 때).
 * 권한은 쓰는 만큼만: 마이크·카메라(묻고 볼 때), 인터넷, 알림과 앞쪽 서비스(메뉴에서 '부탁 기다리기'를 켰을 때만).
 *
 * "새 방 제주 여행", "여행 방으로", "방 목록", "기억해 둬 …", "이게 뭐야" 같은 말은 서버가 알아듣습니다.
 *
 * 끊김에 강하게: 닿지 못하면 같은 물음 번호로 두 번까지 다시 보냅니다(서버가 두 번 적지 않습니다).
 * 그래도 안 되면 물음을 들고 있다가 탭 한 번으로 다시 보냅니다.
 */
class MainActivity : LensActivity() {

    companion object { @Volatile private var crashHooked = false }

    private val LINK_STEPS = listOf("인터넷", "서버", "휴대폰", "완료")
    private val SETUP_STEPS = listOf("와이파이", "서버 주소", "휴대폰", "완료")

    private enum class Stage { INTRO, SETUP, PAIR, LINKED, JAS, HOME, HEAR, THINK, SHOT, ANSWER, ROOMS, RECENT, FAIL, BOX, REC, CHECK, MENU, READ, LIVE, CLIP, EAR, GUIDE }

    private lateinit var ears: Ears
    private lateinit var eye: Eye
    private lateinit var voice: Voice
    private val cue = Cue()
    private val keep by lazy { getSharedPreferences("room", Context.MODE_PRIVATE) }

    private var stage = Stage.HOME
    private var base = Edition.BASE.orEmpty()
    private var key = ""
    private var device = ""
    private var room = ""
    private var heard = ""
    private var answer = ""
    private var page = 0
    private var why = ""
    private var code = ""
    private var aloud = true
    private var camOk = false
    private var online: Boolean? = null
    private var rooms: Talk.Rooms? = null
    private var pick = 0
    private var recent: Talk.Recent? = null
    private var recentAt = 0
    private var lastLine = ""
    /** 실패했을 때 다시 보낼 물음: (번호, 글, 사진) */
    private var pending: Triple<String, String, String?>? = null
    @Volatile private var turn = 0
    private var intro = 0
    private lateinit var qr: ImageView
    private lateinit var face: Face

    // 편하게 쓰기
    private var autoOpen = true      // 열면 바로 듣기
    private var waitBg = false       // 앱을 닫아도 부탁 기다리기
    private var update = ""          // 새 판 번호(있으면)
    private var checkRows: List<String> = emptyList()
    private var follow = true        // 답 뒤에 이어 듣기
    private var following = false    // 지금 조용히 이어 듣는 중
    private var lt = 0               // 듣기 차례(지난 듣기의 답을 버리려고)
    private var look: String? = null // 보고 묻기: 찍어 둔 사진
    // 영상으로 묻기
    @Volatile private var clipTok = 0
    private var clipFrames = ArrayList<String>()
    private var clipLeft = 0
    private var clipMic: Mic? = null
    private var clipPcm = ShortArray(0)
    @Volatile private var clipN = 0
    @Volatile private var clipRate = 16000
    private var pendFrames: List<String> = emptyList()
    // 들은 것 묻기
    @Volatile private var earTok = 0
    private var earMic: Mic? = null
    private var earPcm = ShortArray(0)
    @Volatile private var earN = 0
    @Volatile private var earRate = 16000
    private var earAt = 0L
    private var earCtx: String? = null   // 받아 적은 소리(다음 물음에 붙임)
    private var earSecs = 0
    // 설명서
    private var guideTitle = ""
    private var guideText = ""
    // 보면서 번역
    private val pace = Look.Pace()
    private var readLines: List<Look.Line> = emptyList()
    private var readAt = 0L
    private var readMs = 0L
    private var readTurn = 0
    // 휴대폰 소리 자막
    private var liveOn = false      // 받은 편지함이 알려 준 것(휴대폰에서 켜 두었는지)
    private var liveFresh = false
    private var liveLines: List<Look.Heard> = emptyList()
    private var liveTurn = 0
    private var resumedNow = false
    private var pausedAt = 0L
    private var fresh = true

    // 밖의 부탁
    private val boxQ = ArrayDeque<Talk.Box>()
    private val boxSeen = HashSet<String>()
    private var box: Talk.Box? = null
    @Volatile private var boxBusy = false
    // 문장마다 읽기: 흘러온 답에서 어디까지 읽었는지
    private var spoken = 0
    // 안경에서 생긴 문제 기록
    @Volatile private var notesBusy = false
    private var net: ConnectivityManager.NetworkCallback? = null
    private val appVer by lazy { try { val i = packageManager.getPackageInfo(packageName, 0); "${i.versionName} (${i.longVersionCode})" } catch (e: Exception) { "?" } }
    // 영상 부탁: 1초마다 한 장 + 그동안 한 말
    private var recFrames = ArrayList<String>()
    private var recLeft = 0
    private var recMic: Mic? = null
    private var recPcm = ShortArray(0)
    @Volatile private var recN = 0
    @Volatile private var recRate = 16000
    @Volatile private var recTok = 0
    // 카메라는 쓸 때만 켜고, 한동안 안 쓰면 끕니다(배터리·열·카메라 불빛).
    private var camOff: Runnable? = null
    private var camWaiting = ArrayList<Pair<() -> Unit, (String) -> Unit>>()
    // 렌즈 메뉴
    private class Pick(val label: String, val right: () -> String = { "" }, val tone: Int = 0, val run: () -> Unit)
    private var menu: List<Pick> = emptyList()
    private var menuTitle = ""
    private var menuAt = 0
    private var menuUp: (() -> Unit)? = null
    @Volatile private var sayFailNoted = false
    // JASYNQ(나만 쓰는 판): 기기 연결로 요약만 읽습니다.
    private var jasDevice = ""
    @Volatile private var jasToken = ""
    @Volatile private var jasUntil = 0L
    private var jasSum: Jas.Summary? = null
    private var jasErr = ""
    private var jasAt = 0
    private var jasOpen = false
    private var jasLoadedAt = 0L
    @Volatile private var jasBusy = false

    /** 답을 손으로 넘겼으면, 읽는 곳을 따라 쪽을 넘기지 않습니다. */
    private var paged = false
    private val boxPoll = object : Runnable {
        override fun run() { if (!resumedNow || key.isEmpty()) return; fetchBox(); ui.postDelayed(this, 6000) }
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        // 앱이 멈추면 까닭을 적어 두었다가, 다음에 열 때 서버로 보냅니다(휴대폰 설정 › 안경 상태에서 봅니다).
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (!crashHooked) Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
                val list = Talk.notesAdd(Talk.notesRead(keep.getString("notes", null)), Talk.Note("crash", "[${t.name}] " + sw.toString().take(1400), System.currentTimeMillis()))
                keep.edit().putString("notes", Talk.notesJson(list, appVer)).commit()
            } catch (x: Throwable) {}
            prev?.uncaughtException(t, e)
        }
        crashHooked = true
        ears = Ears(this); eye = Eye(this); voice = Voice(this)
        // 안경에 받아 적기가 없으면, 녹음해서 대화방 서버에 맡깁니다(서버가 넣어 둔 OpenAI 모델로 받아 적습니다).
        ears.cloud = object : Ears.Cloud {
            override fun hear(wav: ByteArray, lang: String, done: (String?, String?) -> Unit) {
                Thread({
                    val (st, body) = http("POST", "$base/agent/hear", null, auth() + mapOf("Content-Type" to "audio/wav", "x-lang" to lang), wav)
                    if (st == 401) ui.post { forget() }
                    val text = Talk.heard(body)
                    if (text != null) done(text, null) else done(null, Talk.hearFail(st, body))
                }, "room-hear").start()
            }
        }
        // 안경에 한국어 목소리가 없으면, 서버가 답을 소리로 만들어 보냅니다.
        voice.cloud = object : Voice.Cloud {
            override fun speak(text: String, done: (ByteArray?) -> Unit) {
                Thread({
                    val (st, mp3) = httpBytes("POST", "$base/agent/say", Talk.sayBody(text).toByteArray(Charsets.UTF_8), auth() + mapOf("Content-Type" to "application/json"))
                    if (st == 401) ui.post { forget() }
                    if (st != 200 && !sayFailNoted) { sayFailNoted = true; ui.post { note("error", "읽어 주기 실패 status=$st") } }
                    done(if (st == 200) mp3 else null)
                }, "room-say").start()
            }
        }
        // 긴 답은 읽어 주는 곳을 따라 쪽을 넘깁니다(손으로 넘기면 멈춤).
        voice.onPiece = { t -> follow(t) }
        // 렌즈 화면은 직접 그립니다(Face). 고르기 같은 잠깐 화면이 뜰 때만 글자 화면이 돌아옵니다.
        face = Face(this) { busy }
        canvas.addView(face, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        bare(true)
        qr = ImageView(this).apply { visibility = View.GONE; setBackgroundColor(Color.BLACK) }
        // 글자는 왼쪽 절반에 두고, QR 은 오른쪽에 둡니다(렌즈 너비의 4할 남짓).
        val side = minOf((resources.displayMetrics.widthPixels * 0.42f).toInt(), (170 * resources.displayMetrics.density).toInt())
        canvas.addView(qr, FrameLayout.LayoutParams(side, side, Gravity.END or Gravity.CENTER_VERTICAL))
        // 나만 쓰는 판은 내 서버에 고정, 공개판은 처음 열 때 휴대폰으로 넣은 자기 서버.
        base = Edition.BASE ?: Talk.base(keep.getString("base", null)).orEmpty()
        key = keep.getString("key", "").orEmpty()
        device = keep.getString("device", null) ?: UUID.randomUUID().toString().also { keep.edit().putString("device", it).apply() }
        room = keep.getString("room", "").orEmpty()
        jasDevice = if (Edition.MINE) keep.getString("jasDev", "").orEmpty() else ""
        lastLine = keep.getString("last", "").orEmpty()
        aloud = keep.getBoolean("aloud", true)
        autoOpen = keep.getBoolean("auto", true)
        follow = keep.getBoolean("follow", true)
        waitBg = keep.getBoolean("waitBg", false)
        voice.preferCloud = keep.getBoolean("cloudVoice", false)
        cue.on = keep.getBoolean("cue", true)
        face.scale = keep.getFloat("scale", 1f)
        voice.warm()
        when {
            !keep.getBoolean("intro", false) -> { stage = Stage.INTRO; draw() }
            key.isEmpty() -> pair()
            else -> { stage = Stage.HOME; draw(); refresh() }
        }
    }

    override fun onResume() {
        super.onResume()
        resumedNow = true
        Wait.appOpen = true
        if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > 20_000) fresh = true
        // 부탁 알림을 눌러 열었으면 듣기 대신 부탁부터 보여 줍니다.
        if (intent?.action == Wait.ACTION_BOX) { fresh = false; setIntent(Intent(intent).setAction(Intent.ACTION_MAIN)) }
        // 카메라와 마이크를 한 번에 묻습니다(따로 물으면 창이 겹칩니다).
        need(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO) { _ ->
            val open = fresh; fresh = false
            if (open && autoOpen && key.isNotEmpty() && stage == Stage.HOME && has(Manifest.permission.RECORD_AUDIO))
                later(450) { if (resumedNow && stage == Stage.HOME) listen() }
        }
        if (key.isNotEmpty() && stage == Stage.HOME) refresh()
        ui.removeCallbacks(boxPoll); ui.postDelayed(boxPoll, 1200)
        later(2500) { firstRunNote(); sendNotes() }
        // 연결이 돌아오면, 보내지 못한 물음을 저절로 다시 보냅니다.
        if (net == null) try {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(n: Network) { ui.postDelayed({
                    if (!resumedNow) return@postDelayed
                    when {
                        stage == Stage.FAIL && pending != null -> pending?.let { (id, t, img) -> why = "연결이 돌아와 다시 보냅니다"; ask(t, img, id, frames = pendFrames) }
                        stage == Stage.PAIR && code.isEmpty() && pairFails > 0 -> { why = "연결이 돌아와 다시 해 봅니다"; pair() }
                        stage == Stage.HOME && key.isNotEmpty() -> refresh()
                    }
                }, 1500) }
            }
            getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(cb); net = cb
        } catch (e: Exception) {}
    }

    /**
     * 연결 점검: 서버·열쇠·모델·받아 적기를 봅니다. [full] 이면 이어서 스피커, 마이크(3초 말해 보기와 받아 적기),
     * 카메라(한 장)까지 실제로 해 봅니다. 결과는 렌즈에 띄우고 기록에도 남깁니다(휴대폰 설정 › 안경 상태).
     */
    private var checkFull = false
    private fun check(full: Boolean = checkFull) {
        hushEars(); voice.hush(); turn++
        val mine = turn
        checkFull = full
        stage = Stage.CHECK; checkRows = listOf("· 서버를 보는 중…"); why = ""; draw()
        val mic = has(Manifest.permission.RECORD_AUDIO); val cam = has(Manifest.permission.CAMERA)
        val native = try { android.speech.SpeechRecognizer.isRecognitionAvailable(this) } catch (e: Exception) { false }
        Thread({
            val (st, body) = if (key.isEmpty()) (401 to null) else http("GET", "$base/agent/check?deep=1", headers = auth())
            val rows = Talk.checkLines(st, body, mic, cam, native, appVer, voice.where) + (if (st <= 0) netRows() else emptyList())
            ui.post {
                if (mine != turn || stage != Stage.CHECK) return@post
                checkRows = if (full) rows.filter { !it.endsWith("마이크") && !it.endsWith("카메라") && !it.contains("권한 없음") && !it.contains("준비 안 됨") } else rows
                draw()
                if (full) speakTest(mine) else checkDone()
            }
        }, "room-check").start()
    }

    private fun row(r: String) { checkRows = checkRows + r; draw() }
    private fun rowSet(r: String) { checkRows = checkRows.dropLast(1) + r; draw() }
    private fun checkDone() {
        if (checkRows.any { it.startsWith("✗") }) cue.oops() else cue.ok()
        note("info", (if (checkFull) "전체 점검 " else "연결 점검 ") + "${android.os.Build.MODEL} SDK${android.os.Build.VERSION.SDK_INT}\n" + checkRows.joinToString("\n"))
    }

    /** 스피커: 한 문장을 읽어 보고, 끝까지 읽는 데 걸린 시간을 봅니다(너무 빨리 끝나면 소리가 안 난 것). */
    private fun speakTest(mine: Int) {
        row("· 스피커로 한 문장 읽는 중…")
        val t0 = System.currentTimeMillis()
        var settled = false
        val next = { ok: Boolean ->
            if (!settled && mine == turn && stage == Stage.CHECK) {
                settled = true
                val ms = System.currentTimeMillis() - t0
                rowSet(if (ok && ms > 900) "✓ 말소리 (${voice.where} 목소리) ${ms / 100 / 10.0}초" else if (ok) "✗ 말소리가 나지 않음 (${voice.where})" else "✗ 말소리 응답 없음 (${voice.where})")
                micTest(mine)
            }
        }
        voice.say("소리 점검입니다. 이 말이 들리면 스피커는 괜찮습니다.", done = { ui.post { next(true) } })
        later(20_000) { next(false) }
    }

    /** 마이크: 3초 동안 말해 보게 하고, 소리 크기를 잰 뒤 서버에 받아 적게 해 봅니다. */
    private fun micTest(mine: Int) {
        if (!has(Manifest.permission.RECORD_AUDIO)) { row("✗ 마이크 권한 없음 · 안경 설정에서 이음 마이크 허용"); camTest(mine); return }
        row("▸ 지금 \"안녕하세요\"라고 말해 보세요 (3초)")
        cue.listen()
        later(cue.listenMs) {
            if (mine != turn || stage != Stage.CHECK) return@later
            val pcm = ShortArray(16000 * 5); val levels = ArrayList<Double>()
            val lock = Any(); var n = 0; var rate = 16000
            val m = Mic()
            val tuned = MicTune.saved(this)
            val got = { buf: ShortArray, r: Int -> synchronized(lock) { rate = r; levels.add(Clip.rms(buf)); val k = minOf(buf.size, pcm.size - n); if (k > 0) { System.arraycopy(buf, 0, pcm, n, k); n += k } } }
            val ok = if (tuned != null) m.startWay(tuned, got) else m.startFrom(m.speechSources, got)
            if (tuned != null) row("· 맞춘 마이크: ${tuned.name}")
            if (!ok) { rowSet("✗ 마이크를 열지 못함 · 다른 앱이 쓰는 중일 수 있음"); camTest(mine); return@later }
            later(3500) {
                m.stop()
                if (mine != turn || stage != Stage.CHECK) return@later
                cue.got()
                val (lv, len, rt) = synchronized(lock) { Triple(ArrayList(levels), n, rate) }
                val sorted = lv.sorted()
                val floor = sorted.getOrElse(sorted.size / 10) { 0.0 }
                val peak = sorted.lastOrNull() ?: 0.0
                val zeros = lv.count { it == 0.0 }
                val stats = "최고 ${peak.toInt()} · 바탕 ${floor.toInt()}"
                rowSet(when {
                    lv.isEmpty() || zeros == lv.size -> "✗ 마이크에서 소리가 0만 들어옴"
                    peak < maxOf(floor * 2.5, floor + 80) -> "✗ 말소리가 거의 안 잡힘 ($stats)"
                    else -> "✓ 마이크 ($stats)"
                })
                if (len < 4000 || zeros == lv.size) { camTest(mine); return@later }
                row("· 받아 적는 중…")
                val wav = Clip.wav(pcm, len, rt)
                Thread({
                    val (st, body) = http("POST", "$base/agent/hear", null, auth() + mapOf("Content-Type" to "audio/wav", "x-lang" to "ko-KR"), wav)
                    val text = Talk.heard(body)
                    ui.post {
                        if (mine != turn || stage != Stage.CHECK) return@post
                        rowSet(when {
                            text == null -> "✗ 받아 적기 실패 · " + Talk.hearFail(st, body).take(30)
                            text.isBlank() -> "✗ 받아 적은 말이 없음"
                            else -> "✓ 받아 적음: \"" + text.take(24) + "\""
                        })
                        camTest(mine)
                    }
                }, "room-check-hear").start()
            }
        }
    }

    /** 카메라: 켜서 한 장 찍어 보고 끕니다. 사진은 어디에도 보내지 않습니다. */
    private fun camTest(mine: Int) {
        if (!has(Manifest.permission.CAMERA)) { row("✗ 카메라 권한 없음"); checkDone(); return }
        row("· 카메라 켜는 중…")
        val t0 = System.currentTimeMillis()
        withCam(fail = { err -> if (mine == turn && stage == Stage.CHECK) { rowSet("✗ 카메라: $err"); checkDone() } }) {
            if (mine != turn || stage != Stage.CHECK) return@withCam
            eye.shot(ok = { jpeg ->
                if (mine == turn && stage == Stage.CHECK) {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
                    rowSet("✓ 카메라 ${o.outWidth}×${o.outHeight} · ${(System.currentTimeMillis() - t0) / 100 / 10.0}초")
                    camClose(); checkDone()
                }
            }, fail = { err -> if (mine == turn && stage == Stage.CHECK) { rowSet("✗ 카메라: $err"); camClose(); checkDone() } })
        }
    }

    /** 새 판을 처음 열 때 한 번, 이 안경의 사정을 기록에 남깁니다(문제를 찾을 때 씁니다). */
    private fun firstRunNote() {
        if (keep.getString("noted", "") == appVer || key.isEmpty()) return
        keep.edit().putString("noted", appVer).apply()
        val native = try { android.speech.SpeechRecognizer.isRecognitionAvailable(this) } catch (e: Exception) { false }
        note("info", "새 판 처음 실행 ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (SDK${android.os.Build.VERSION.SDK_INT}) · 안경 받아 적기 ${if (native) "있음" else "없음"} · 마이크 ${if (has(Manifest.permission.RECORD_AUDIO)) "허용" else "없음"}")
    }

    /** 문제 하나를 적어 둡니다. 곧 서버로 보냅니다. */
    private fun note(kind: String, text: String) {
        try {
            val list = Talk.notesAdd(Talk.notesRead(keep.getString("notes", null)), Talk.Note(kind, text, System.currentTimeMillis()))
            keep.edit().putString("notes", Talk.notesJson(list, appVer)).apply()
        } catch (e: Exception) {}
        later(1500) { sendNotes() }
    }

    private fun sendNotes() {
        if (notesBusy || key.isEmpty()) return
        val raw = keep.getString("notes", null) ?: return
        val list = Talk.notesRead(raw)
        if (list.isEmpty()) return
        notesBusy = true
        Thread({
            try {
                val (st, _) = http("POST", "$base/agent/log", Talk.notesJson(list, appVer), auth() + mapOf("Content-Type" to "application/json"))
                if (st == 200) ui.post {
                    // 보내는 사이에 새로 적힌 것은 남깁니다.
                    val now = Talk.notesRead(keep.getString("notes", null)).filter { n -> list.none { it.at == n.at && it.text == n.text } }
                    keep.edit().apply { if (now.isEmpty()) remove("notes") else putString("notes", Talk.notesJson(now, appVer)) }.apply()
                }
            } finally { notesBusy = false }
        }, "room-notes").start()
    }

    /** 앱 목록에서 다시 열었을 때: 쉬고 있으면 바로 듣습니다. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Wait.ACTION_BOX) return
        if (key.isNotEmpty() && autoOpen && (stage == Stage.HOME || stage == Stage.ANSWER || stage == Stage.FAIL)) { fresh = true; if (stage != Stage.HOME) { stage = Stage.HOME; why = "" } }
    }

    override fun onPause() {
        resumedNow = false; pausedAt = System.currentTimeMillis()
        Wait.appOpen = false
        if (waitBg && key.isNotEmpty()) Wait.start(this)
        ui.removeCallbacks(boxPoll)
        lt++; following = false; look = null
        if (stage == Stage.REC) { stopRec(send = false); stage = Stage.BOX; why = "중간에 멈췄습니다 · 톡: 다시 찍기" }
        if (stage == Stage.CLIP) { stopClip(send = false); stage = Stage.HOME; why = "중간에 멈췄습니다" }
        if (stage == Stage.EAR) { stopEar(send = false); stage = Stage.HOME; why = "중간에 멈췄습니다" }
        ears.stop(); camClose(); voice.hush()
        if (stage == Stage.HEAR) stage = Stage.HOME
        if (stage == Stage.CHECK) { turn++; stage = Stage.HOME }
        super.onPause()
    }

    override fun onDestroy() {
        turn++; voice.shut(); serve?.stop(); serve = null
        net?.let { try { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) } catch (e: Exception) {} }
        net = null
        super.onDestroy()
    }

    // ---- 서버와 ----

    private fun http(method: String, url: String, body: String? = null, headers: Map<String, String> = emptyMap(), bytes: ByteArray? = null): Pair<Int, String?> = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 8_000; c.readTimeout = if (bytes != null) 30_000 else 15_000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (method == "POST") { c.doOutput = true; c.outputStream.use { it.write(bytes ?: (body ?: "").toByteArray()) } }
        val st = c.responseCode
        val s = if (st in 200..299) c.inputStream.bufferedReader().readText() else null
        c.disconnect(); st to s
    } catch (e: Exception) { netErr = why(e); -1 to null }

    /** 마지막 연결 실패의 까닭(사람 말). */
    @Volatile private var netErr = ""
    private fun why(e: Throwable): String {
        val chain = ArrayList<Pair<String, String>>()
        var t: Throwable? = e
        while (t != null && chain.size < 5) { chain.add(t.javaClass.simpleName to (t.message ?: "")); t = t.cause }
        return Talk.netWhy(chain)
    }

    /**
     * 연결 진단: 네트워크가 있는지, 안경 시각, 서버 주소 찾기, 일반 인터넷, 이음 서버를 차례로 봅니다.
     * 화면 스레드가 아닌 곳에서 부릅니다.
     */
    private fun netRows(): List<String> {
        val rows = ArrayList<String>()
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = try { cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) } } catch (e: Exception) { null }
        if (caps == null) rows.add("✗ 인터넷 연결 없음 · 와이파이나 휴대폰 핫스팟에 이어 주세요")
        else {
            val via = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "와이파이"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "블루투스(휴대폰)"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "모바일"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "기타"
            }
            rows.add(if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "✓ 네트워크 ($via)" else "✗ 네트워크 ($via) · 인터넷 확인이 안 됨")
        }
        val now = Date()
        val year = SimpleDateFormat("yyyy", Locale.US).format(now).toInt()
        rows.add((if (Talk.clockOk(year)) "✓ " else "✗ ") + "안경 시각 " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(now) + if (Talk.clockOk(year)) "" else " · 날짜가 틀림")
        val host = try { URL(base).host } catch (e: Exception) { "" }
        val dns = try { InetAddress.getAllByName(host); true } catch (e: Exception) { false }
        rows.add(if (dns) "✓ 서버 주소 찾음" else "✗ 서버 주소를 못 찾음 (DNS)")
        val (g, _) = http("GET", "https://www.gstatic.com/generate_204")
        val net = g in 200..399
        rows.add(if (net) "✓ 일반 인터넷" else "✗ 일반 인터넷 · " + netErr.substringBefore(" · "))
        val (h, _) = http("GET", "$base/health")
        val srv = h == 200
        rows.add(if (srv) "✓ 이음 서버" else if (h > 0) "✗ 이음 서버 응답 $h" else "✗ 이음 서버 · " + netErr.substringBefore(" · "))
        // 무엇을 하면 되는지 한 줄
        rows.add(when {
            caps == null -> "→ 안경을 와이파이나 휴대폰 핫스팟에 이어 주세요"
            !Talk.clockOk(year) -> "→ 안경 날짜·시간을 맞춰 주세요(보안 연결에 필요)"
            !net -> "→ 이 와이파이에서 인터넷이 안 됩니다. 다른 와이파이나 핫스팟으로"
            !srv -> "→ 인터넷은 되는데 이음 서버만 막힘. 결과를 알려 주세요"
            else -> "→ 지금은 이어집니다. 잠시 뒤 다시 해 봅니다"
        })
        return rows
    }

    private fun hostName(): String = try { URL(base).host.removePrefix("www.").let { if (it.length > 30) it.take(29) + "…" else it } } catch (e: Exception) { "" }

    private fun wifi() {
        try { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (x: Exception) { why = "설정 화면을 열 수 없습니다"; draw() } }
    }

    /** 소리처럼 글이 아닌 답을 받을 때. */
    private fun httpBytes(method: String, url: String, body: ByteArray?, headers: Map<String, String> = emptyMap()): Pair<Int, ByteArray?> = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 8_000; c.readTimeout = 20_000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body) } }
        val st = c.responseCode
        val b = if (st in 200..299) c.inputStream.use { it.readBytes() } else null
        c.disconnect(); st to b
    } catch (e: Exception) { -1 to null }

    // ---- 카메라: 쓸 때만 ----

    /** 카메라를 켜고(이미 켜졌으면 바로) [run]. 1분 동안 안 쓰면 저절로 끕니다. */
    private fun withCam(fail: (String) -> Unit = { camFail(it) }, run: () -> Unit) {
        if (!has(Manifest.permission.CAMERA)) {
            need(Manifest.permission.CAMERA) { ok -> if (ok) withCam(fail, run) else fail("카메라 권한이 있어야 찍을 수 있습니다") }
            return
        }
        camOff?.let { ui.removeCallbacks(it) }; camOff = null
        if (camOk) { run(); camLater(); return }
        camWaiting.add(run to fail)
        if (camWaiting.size > 1) return
        eye.start(ready = {
            camOk = true
            val w = camWaiting; camWaiting = ArrayList()
            w.forEach { it.first() }; camLater()
        }, fail = { err ->
            camOk = false
            val w = camWaiting; camWaiting = ArrayList()
            w.forEach { it.second(err) }
        })
    }

    private fun camLater() {
        camOff?.let { ui.removeCallbacks(it) }
        camOff = later(60_000) { if (stage != Stage.REC && stage != Stage.SHOT && stage != Stage.BOX && stage != Stage.READ && stage != Stage.CLIP) camClose() else camLater() }
    }

    private fun camClose() {
        camOff?.let { ui.removeCallbacks(it) }; camOff = null
        camWaiting.clear()
        try { eye.stop() } catch (e: Exception) {}
        camOk = false
    }

    private fun auth() = mapOf("Authorization" to "Bearer $key")
    private fun userQ() = "user=" + URLEncoder.encode(device, "UTF-8")

    /** 첫 화면에 띄울 것: 지금 방 이름과 마지막으로 나눈 말. 닿지 않아도 지난번 것을 그대로 보여 줍니다. */
    private fun refresh() {
        if (Edition.MINE && jasDevice.isNotEmpty() && System.currentTimeMillis() - jasLoadedAt > 5 * 60_000) jasLoad()
        Thread({
            val (st, body) = http("GET", "$base/agent/recent?${userQ()}", headers = auth())
            val r = Talk.recent(body)
            ui.post {
                online = st in 200..299
                if (st == 401) { forget(); return@post }
                if (r != null) {
                    recent = r
                    if (r.title.isNotEmpty()) { room = r.title; keep.edit().putString("room", room).apply() }
                    r.lines.lastOrNull { !it.me }?.let { lastLine = it.text; keep.edit().putString("last", lastLine).apply() }
                }
                if (stage == Stage.HOME && !busy) draw()
            }
        }, "room-refresh").start()
    }

    private fun forget() { key = ""; keep.edit().remove("key").apply(); pair() }

    // ---- JASYNQ (나만 쓰는 판, 읽기만) ----

    private fun jasHttp(method: String, path: String, body: String? = null, token: String = ""): Pair<Int, String?> {
        val h = HashMap<String, String>()
        if (body != null) h["Content-Type"] = "application/json"
        if (token.isNotEmpty()) h["Authorization"] = "Bearer $token"
        return http(method, Edition.JASYNQ + path, body, h)
    }

    /** 15분짜리 세션. 남은 시간이 1분 넘으면 그대로 씁니다. 화면 스레드가 아닌 곳에서. */
    private fun jasSession(): Pair<String?, String> {
        if (jasToken.isNotEmpty() && System.currentTimeMillis() < jasUntil - 60_000) return jasToken to ""
        val ts = System.currentTimeMillis(); val nonce = JasKey.nonce()
        val sig = try { JasKey.sign(Jas.message(jasDevice, ts, nonce)) } catch (e: Exception) { return null to "안경의 JASYNQ 키를 쓸 수 없습니다 · 다시 이어 주세요" }
        val (st, body) = jasHttp("POST", "/api/device-auth/session", Jas.sessionBody(jasDevice, ts, nonce, sig))
        val t = Jas.token(body) ?: return null to Jas.why(st, body).also { if (Jas.gone(st, body)) ui.post { jasForget(false) } }
        jasToken = t; jasUntil = System.currentTimeMillis() + 14 * 60_000
        return t to ""
    }

    /** 요약을 읽어 옵니다. [show] 면 다 읽은 뒤 JASYNQ 화면을 그립니다. */
    private fun jasLoad(show: Boolean = false) {
        if (!Edition.MINE || jasDevice.isEmpty() || jasBusy) return
        jasBusy = true
        Thread({
            var err = ""; var sum: Jas.Summary? = null
            for (attempt in 0..1) {
                val (t, e) = jasSession()
                if (t == null) { err = e; break }
                val (st, body) = jasHttp("GET", "/api/device/summary", token = t)
                sum = Jas.summary(body)
                if (sum != null) { err = ""; break }
                err = Jas.why(st, body)
                if (st == 401) { jasToken = ""; continue }
                break
            }
            ui.post {
                jasBusy = false
                if (sum != null) { jasSum = sum; jasLoadedAt = System.currentTimeMillis() }
                jasErr = err
                if (err.isNotEmpty()) note("error", "JASYNQ: $err")
                if (show || stage == Stage.JAS || stage == Stage.HOME) draw()
            }
        }, "room-jasynq").start()
    }

    /** 휴대폰에서 넣은 연결 코드로 이 안경을 JASYNQ 기기로 등록합니다. 키는 새로 만듭니다. */
    private fun jasPair(code: String) {
        if (!Edition.MINE) return
        stage = Stage.JAS; jasErr = ""; jasSum = null; why = "JASYNQ 에 이 안경을 등록하는 중…"; draw()
        Thread({
            val (st, body) = try {
                JasKey.drop()
                jasHttp("POST", "/api/device-auth/exchange", Jas.exchangeBody(code, "Rokid 안경 (이음)", JasKey.publicKey()))
            } catch (e: Exception) { -1 to null }
            val id = Jas.deviceId(body)
            ui.post {
                why = ""
                if (id == null) { jasErr = Jas.why(st, body); cue.oops(); note("error", "JASYNQ 등록 실패 status=$st · $jasErr"); draw(); return@post }
                jasDevice = id; keep.edit().putString("jasDev", id).apply()
                jasToken = ""; cue.ok(); draw(); jasLoad(true)
            }
        }, "room-jasynq-pair").start()
    }

    private fun jasForget(drawNow: Boolean = true) {
        jasDevice = ""; jasToken = ""; jasSum = null; keep.edit().remove("jasDev").apply(); JasKey.drop()
        if (drawNow) draw()
    }

    private fun openJas() {
        hushEars(); voice.hush(); turn++
        stage = Stage.JAS; jasOpen = false; jasAt = 0; why = ""; draw()
        jasLoad(true)
    }

    /** 휴대폰 이음에 JASYNQ 코드가 들어왔으면 받아 가서 등록합니다(5분 안, 한 번만). */
    private fun jasClaim() {
        if (!Edition.MINE || jasBusy) return
        jasBusy = true
        Thread({
            val (st, body) = http("POST", "$base/agent/jasynq", "{}", auth() + mapOf("Content-Type" to "application/json"))
            val c = Jas.code(Json.obj(body)?.let { Json.str(it, "code") })
            ui.post { jasBusy = false; if (st == 200 && c != null) jasPair(c) }
        }, "room-jasynq-claim").start()
    }

    // ---- 공개판: 내 서버 주소 넣기 ----

    private var serve: Serve? = null
    private var qrFor = ""
    private var serveUrl = ""

    /**
     * 공개판을 처음 열면: 안경 안에 작은 웹 페이지를 열고 렌즈에 QR 을 띄웁니다. 같은 와이파이(또는 휴대폰 핫스팟)의
     * 휴대폰으로 찍어 내 서버 주소를 넣으면, 그 서버로 짝짓기를 이어 갑니다. 열쇠 없이는 그 페이지가 열리지 않습니다.
     */
    private fun setup() {
        stage = Stage.SETUP; code = ""; why = ""
        if (serve == null) {
            val k = Serve.key(8)
            val s = Serve(8765, k) { req -> setupPage(req, k) }
            if (s.start()) serve = s
        }
        serveUrl = serve?.url().orEmpty()
        draw()
        if (serveUrl.isEmpty()) later(5000) { if (stage == Stage.SETUP) setup() }
    }

    private fun setupPage(req: Serve.Req, k: String): Serve.Reply {
        val css = "body{font:17px/1.6 system-ui,sans-serif;max-width:520px;margin:0 auto;padding:24px;background:#06110b;color:#d8ffe6}" +
            "h1{font-size:22px;color:#6ef7a0}input{width:100%;font:17px system-ui;padding:12px;border-radius:10px;border:1px solid #2b6b47;background:#0b1d13;color:#fff;box-sizing:border-box}" +
            "button{margin-top:12px;width:100%;height:50px;border:0;border-radius:10px;background:#6ef7a0;color:#04210f;font:600 17px system-ui}a{color:#6ef7a0}.n{color:#8fbfa2;font-size:15px}"
        fun page(body: String) = Serve.Reply(200, "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>이음 시작하기</title><style>$css</style>$body")
        if (req.method == "POST") {
            val u = Talk.base(req.form["u"])
                ?: return page("<h1>주소가 맞지 않습니다</h1><p>https:// 로 시작하는 내 이음 서버 주소를 넣어 주세요.</p><p><a href='/?k=$k'>다시 넣기</a></p>")
            ui.post {
                base = u; keep.edit().putString("base", u).apply()
                serve?.stop(); serve = null
                pairFails = 0; pair()
            }
            return page("<h1>저장했습니다</h1><p>이제 안경을 보세요. 여섯 자리 숫자가 뜨면, 내 서버(<b>${Serve.esc(u)}</b>)를 휴대폰으로 열어 '이 안경과 잇기'를 누르면 끝입니다.</p>")
        }
        return page("<h1>이음 시작하기</h1><p>안경이 쓸 <b>내 이음 서버 주소</b>를 넣어 주세요.</p>" +
            "<form method=post action='/?k=$k'><input name=u inputmode=url autocomplete=url placeholder='https://glim-rooms.내이름.workers.dev' required><button>저장하고 잇기</button></form>" +
            "<p class=n>서버가 아직 없으면 <a href='https://glim.oddunit.co.kr/ieum/'>glim.oddunit.co.kr/ieum</a> 에서 Cloudflare 무료 계정으로 몇 분이면 만들 수 있습니다. 대화와 기록은 내 서버에만 남습니다.</p>")
    }

    // ---- 짝짓기 ----

    /** 이 안경을 알아보는 값(앱 서명 키마다 다른 ANDROID_ID 의 해시). 앱을 지웠다 다시 깔아도 같아서, 휴대폰에 '예전 안경'으로 뜹니다. */
    private fun devHash(): String = try {
        val id = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ANDROID_ID).orEmpty()
        if (id.isEmpty()) "" else java.security.MessageDigest.getInstance("SHA-256").digest(("glim:" + id).toByteArray()).joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { "" }

    private var pairFails = 0
    private var netLines: List<String> = emptyList()
    /** 지금 렌즈에 띄운 숫자. 메뉴를 열었다 닫아도 같은 숫자로 이어 기다립니다(휴대폰에서 누르는 중일 수 있어서). */
    private var curPair: Talk.Pair? = null
    private var curFrom = 0L
    private var curUntil = 0L
    private var retryAt = 0L
    private var pollMiss = 0
    private var pairSt = 0
    private var showQr = false

    private fun pair() {
        if (base.isEmpty()) { setup(); return }
        stage = Stage.PAIR; code = ""; curPair = null; retryAt = 0L; why = if (pairFails == 0) "숫자를 받는 중…" else why; draw()
        val mine = ++turn
        Thread({
            val (st, body) = http("POST", "$base/pair/start", Talk.devBody(devHash()), mapOf("Content-Type" to "application/json"))
            val p = Talk.pairStart(body)
            // 숫자를 못 받았으면 왜 그런지 바로 진단해서 보여 줍니다(렌즈에 "휴대폰에서 누르세요"만 남지 않게).
            val rows = if (p == null && st <= 0) netRows() else emptyList()
            val err = netErr
            ui.post {
                if (mine != turn) return@post
                if (p == null) {
                    pairFails++
                    pairSt = st
                    netLines = rows
                    why = if (st > 0) (Json.obj(body)?.let { Json.str(it, "error") }?.takeIf { it.isNotEmpty() } ?: "서버가 숫자를 주지 않았습니다 (응답 $st)") else "서버에 닿지 못했습니다 · $err"
                    if (pairFails == 1 || pairFails % 10 == 0) note("error", "짝짓기 숫자 실패 status=$st · $err\n" + rows.joinToString("\n"))
                    val wait = if (pairFails < 5) 6000L else 15000L
                    retryAt = System.currentTimeMillis() + wait
                    draw()
                    later(wait) { if (mine == turn) pair() }
                    return@post
                }
                pairFails = 0; netLines = emptyList(); pollMiss = 0
                code = p.code; why = "휴대폰에서 눌러 주기를 기다리는 중…"
                curPair = p; curFrom = System.currentTimeMillis(); curUntil = curFrom + p.minutes * 60_000L
                qr.setImageBitmap(qrBitmap(Talk.pairLink(base, p.code))); qrFor = ""; draw()
                poll(p, curUntil, mine)
            }
        }, "room-pair").start()
    }

    private fun poll(p: Talk.Pair, until: Long, mine: Int) {
        Thread({
            val (st, body) = http("GET", "$base/pair/poll?id=${p.id}", headers = mapOf("x-pair" to p.poll))
            val got = Talk.pairPoll(body)
            ui.post {
                if (mine != turn) return@post
                // 잠깐 끊겨도 숫자는 그대로 두고 다시 물어봅니다. 세 번 이어 끊기면 렌즈에 알립니다.
                if (st <= 0) { pollMiss++; if (pollMiss == 3) { why = "서버와 잠깐 끊겼습니다 · 숫자는 그대로, 다시 잇는 중…"; draw() } }
                else if (pollMiss > 0) { pollMiss = 0; why = "휴대폰에서 눌러 주기를 기다리는 중…"; draw() }
                when {
                    got == null || System.currentTimeMillis() > until -> pair()
                    got.isEmpty() -> later(if (pollMiss > 0) 4000L else 2000L) { if (mine == turn) poll(p, until, mine) }
                    else -> linked(got, p)
                }
            }
        }, "room-poll").start()
    }

    /** 메뉴에서 돌아오면 같은 숫자로 이어 기다립니다. 숫자가 없거나 시간이 지났으면 새로 받습니다. */
    private fun resumePair() {
        val p = curPair
        if (base.isEmpty()) { setup(); return }
        if (p == null || code.isEmpty() || System.currentTimeMillis() > curUntil - 5000) { pairFails = 0; pair(); return }
        stage = Stage.PAIR; why = "휴대폰에서 눌러 주기를 기다리는 중…"; draw()
        poll(p, curUntil, ++turn)
    }

    /**
     * 열쇠를 받았습니다: 저장하고, 서버에 잘 받았다고 알리고(그래야 휴대폰에 '이어졌습니다'가 뜹니다),
     * 그 열쇠로 실제로 들어가지는지 한 번 확인합니다. 렌즈에는 잠깐 '이어졌습니다'를 보여 준 뒤 처음 화면으로.
     */
    private fun linked(got: String, p: Talk.Pair) {
        key = got; keep.edit().putString("key", got).apply()
        curPair = null; code = ""; showQr = false
        stage = Stage.LINKED; why = ""; online = true; cue.ok(); draw()
        val mine = turn
        Thread({
            http("POST", "$base/pair/done?id=${p.id}", "", mapOf("x-pair" to p.poll))
            val (st, _) = http("GET", "$base/agent/recent?${userQ()}", headers = auth())
            ui.post {
                if (st == 401) { why = "열쇠가 맞지 않습니다 · 다시 잇습니다"; forget(); return@post }
                online = st in 200..299
                if (st <= 0) note("error", "이은 뒤 확인 실패 · $netErr")
                if (stage == Stage.LINKED && mine == turn) draw()
            }
        }, "room-linked").start()
        later(2600) { if (stage == Stage.LINKED) goHomeLinked() }
        // 이은 뒤부터 부탁 받기와 문제 기록을 곧바로 시작합니다(앱을 다시 열지 않아도).
        ui.removeCallbacks(boxPoll); ui.postDelayed(boxPoll, 1500)
        later(2000) { firstRunNote(); sendNotes() }
    }

    private fun goHomeLinked() {
        stage = Stage.HOME; why = if (online == false) "이어졌지만 지금은 서버에 닿지 않습니다" else "이어졌습니다! 톡 하고 말해 보세요"
        draw(); refresh()
    }

    // ---- 듣고 묻기 ----

    /**
     * @param quiet 답을 띄운 채로 조용히 더 듣습니다(이어 묻기). 말이 들리면 그때 듣는 화면으로 넘어가고,
     *              아무 말이 없으면 답 화면 그대로 조용히 멈춥니다.
     */
    private fun listen(quiet: Boolean = false) {
        // 답이 아직 흘러오는 중에 다시 말하면, 그 답은 버립니다(듣는 동안 읽어 주거나 화면을 덮지 않게).
        if (!quiet) { voice.hush(); if (stage == Stage.THINK || stage == Stage.ANSWER) turn++ }
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { if (!quiet) fail("마이크 권한이 있어야 말할 수 있습니다"); return@need }
            if (!ears.available) { if (!quiet) fail("이 안경에서는 받아 적기를 쓸 수 없습니다"); return@need }
            ears.stop()
            val mine = ++lt
            if (quiet) following = true else { following = false; stage = Stage.HEAR; heard = ""; why = "" }
            draw()
            // '띵' 소리가 끝난 뒤에 마이크를 엽니다(알림음이 녹음에 섞이지 않게).
            if (!quiet && cue.on) { cue.listen(); later(cue.listenMs) { if (mine == lt) hear(mine) } } else hear(mine)
        }
    }

    private fun hear(mine: Int) {
            ears.once("ko-KR", object : Ears.To {
                override fun level(v: Float) { if (mine == lt) face.level = v }
                override fun note(s: String) { if (mine == lt && !following) note("info", "듣기: $s") }
                override fun hearing(said: String) {
                    if (mine != lt) return
                    if (following) { following = false; voice.hush(); stage = Stage.HEAR; heard = ""; why = "" }
                    when (said) { "…" -> {}; "받아 적는 중…" -> why = said; else -> heard = said }
                    if (!busy) draw()
                }
                override fun heard(said: String) {
                    if (mine != lt) return
                    val was = following; following = false
                    val img = look; look = null
                    val ctx = earCtx; earCtx = null
                    when {
                        ctx != null -> { cue.got(); ask(ctx.replace("{Q}", said.trim().ifEmpty { Talk.EAR_DEFAULT })) }
                        said.isNotBlank() -> { cue.got(); ask(said.trim(), img) }
                        img != null -> { cue.got(); ask(Talk.LOOK_DEFAULT, img) }
                        was -> draw()
                        else -> { cue.oops(); stage = Stage.HOME; why = "들린 말이 없습니다. 톡 두드리고 다시 말해 주세요"; draw(); showBox() }
                    }
                }
                override fun failed(reason: String) {
                    if (mine != lt) return
                    val was = following; following = false; look = null; earCtx = null
                    note("error", "듣기 실패: $reason")
                    if (was) { draw(); return }
                    cue.oops(); stage = Stage.HOME; why = reason.ifBlank { "잘 듣지 못했습니다" } + " · 톡: 다시"; draw()
                }
            })
    }

    /** 듣기를 조용히 접습니다. */
    private fun hushEars() { lt++; following = false; ears.stop() }

    /** 보고 묻기: 눈앞을 한 장 찍고, 무엇이 궁금한지 듣습니다. 말이 없으면 "이게 뭐야"로 묻습니다. */
    // ---- 보면서 번역: 고개가 멈추면 한 장 찍어 서버가 글자를 읽어 옮깁니다 ----

    private fun lookRead() {
        hushEars(); voice.hush(); turn++
        val mine = ++readTurn
        stage = Stage.READ; readLines = emptyList(); readAt = 0; readMs = 0
        pace.paused = false; pace.done(); pace.again()
        why = if (camOk) "" else "카메라 켜는 중…"; draw()
        withCam(fail = { err -> if (mine == readTurn && stage == Stage.READ) { why = err; draw() } }) {
            if (mine != readTurn || stage != Stage.READ) return@withCam
            why = ""; draw()
            eye.watch { f ->
                if (mine != readTurn) return@watch
                if (pace.frame(f.sig, System.currentTimeMillis())) ui.post { readShot(mine) }
            }
        }
    }

    private fun readShot(mine: Int) {
        if (mine != readTurn || stage != Stage.READ) { pace.done(); return }
        if (why.startsWith("다시 읽는")) why = ""
        draw()
        eye.shot(ok = { jpeg ->
            if (mine != readTurn || stage != Stage.READ) { pace.done(); return@shot }
            val img = "data:image/jpeg;base64," + Base64.encodeToString(small(jpeg, 1024, 75), Base64.NO_WRAP)
            val t0 = System.currentTimeMillis()
            Thread({
                val (st, body) = http("POST", "$base/agent/read", Json.write(mapOf("image" to img, "to" to "ko")), auth() + mapOf("Content-Type" to "application/json"))
                val got = if (st == 200) Look.lines(body) else null
                ui.post {
                    pace.done()
                    if (mine != readTurn || stage != Stage.READ) return@post
                    if (st == 401) { forget(); return@post }
                    readMs = System.currentTimeMillis() - t0
                    if (got != null) {
                        readAt = System.currentTimeMillis(); why = ""
                        if (got.isNotEmpty()) { readLines = got; cue.got() } else if (readLines.isEmpty()) readLines = emptyList()
                    } else {
                        why = Talk.hearFail(st, body).replace("받아 적", "읽")
                        later(2500) { if (mine == readTurn && stage == Stage.READ && why.isNotEmpty()) { why = ""; draw() } }
                    }
                    draw()
                }
            }, "room-read").start()
        }, fail = { err -> pace.done(); if (mine == readTurn && stage == Stage.READ) { why = err; draw() } })
    }

    private fun stopRead() { readTurn++; eye.watch(null); pace.done(); camLater() }

    // ---- 휴대폰 소리 자막: 휴대폰 앱이 보낸 소리를 서버가 옮겨 두면 여기서 받아 봅니다 ----

    private fun openLive() {
        hushEars(); voice.hush(); turn++
        val mine = ++liveTurn
        stage = Stage.LIVE; why = ""; draw()
        fun poll() {
            if (mine != liveTurn || stage != Stage.LIVE) return
            val since = liveLines.lastOrNull()?.n ?: 0
            Thread({
                val (st, body) = http("GET", "$base/agent/live?since=$since", headers = auth())
                val lv = if (st == 200) Look.live(body) else null
                ui.post {
                    if (mine != liveTurn || stage != Stage.LIVE) return@post
                    if (st == 401) { forget(); return@post }
                    if (lv != null) {
                        val more = lv.lines.isNotEmpty()
                        liveOn = lv.on; liveFresh = lv.fresh
                        liveLines = Look.keep(liveLines, lv.lines)
                        if (more && aloud) voice.say(liveLines.last().to)
                        draw()
                    }
                    later(if (liveFresh) 1500 else 4000) { poll() }
                }
            }, "room-live").start()
        }
        poll()
    }

    override fun micTuned(summary: String) { note("info", "마이크 맞추기 · " + summary.take(400)) }

    private fun lookAsk() {
        hushEars(); voice.hush(); turn++
        stage = Stage.SHOT; heard = ""; why = if (camOk) "" else "카메라 켜는 중…"; look = null; draw()
        val mine = turn
        withCam {
            if (mine != turn || stage != Stage.SHOT) return@withCam
            why = ""; draw()
            eye.shot(ok = { jpeg -> if (mine == turn && stage == Stage.SHOT) { cue.shutter(); look = dataUrl(jpeg); listen() } }, fail = { camFail(it) })
        }
    }

    private fun dataUrl(jpeg: ByteArray) = "data:image/jpeg;base64," + Base64.encodeToString(small(jpeg), Base64.NO_WRAP)

    /** 큰 사진은 줄여 보냅니다. 눕혀 찍힌 사진은 바로 세웁니다. */
    private fun small(jpeg: ByteArray, side: Int = Talk.PHOTO_SIDE, quality: Int = 80, force: Boolean = false): ByteArray = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        val n = Talk.sample(o.outWidth, o.outHeight, side)
        if (!force && n <= 1 && jpeg.size < 1_000_000) jpeg else {
            var bm = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = n })
            val deg = when (ExifInterface(ByteArrayInputStream(jpeg)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
            }
            if (deg != 0f) { val r = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, Matrix().apply { postRotate(deg) }, true); if (r !== bm) bm.recycle(); bm = r }
            val out = ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.JPEG, quality, out); bm.recycle(); out.toByteArray()
        }
    } catch (e: Exception) { jpeg }

    // ---- 밖의 부탁 (Claude 등이 커넥터로 보낸 사진 부탁·글) ----

    private fun fetchBox() {
        if (boxBusy) return
        boxBusy = true
        Thread({
            try {
                val (st, body) = http("GET", "$base/agent/inbox", headers = auth() + mapOf("x-app" to appVer))
                val items = if (st == 200) Talk.inbox(body) else null
                val lat = if (st == 200) Talk.latestOf(body) else ""
                if (lat.isNotEmpty()) ui.post { val mine = appVer.substringBefore(' '); update = if (Talk.newer(lat, mine)) lat else "" }
                if (items != null) ui.post { items.filter { boxSeen.add(it.id) }.forEach { boxQ.addLast(it) }; showBox() }
                // 휴대폰 이음에 JASYNQ 연결 코드가 들어와 있으면 받아 갑니다.
                if (st == 200 && Edition.MINE && Json.obj(body)?.let { Json.at(it, "jasynq") } == true) ui.post { jasClaim() }
                if (st == 200) { val lv = Json.obj(body)?.let { Json.at(it, "live") } == true; ui.post { if (lv != liveOn) { liveOn = lv; if (lv && idle()) { why = "휴대폰 소리 자막이 켜졌습니다 · 길게 › 휴대폰 소리 자막"; draw() } } } }
            } finally { boxBusy = false }
        }, "room-box").start()
    }

    private fun idle() = (stage == Stage.HOME || stage == Stage.FAIL || (stage == Stage.ANSWER && why.isEmpty())) && !voice.speaking

    private fun showBox() {
        if (box != null || boxQ.isEmpty() || !idle()) return
        hushEars()
        val b = boxQ.removeFirst()
        box = b; stage = Stage.BOX; page = 0; why = ""
        cue.ok()
        if (b.kind == "photo" || b.kind == "video") withCam(fail = {}) {}
        if (aloud) voice.say(when (b.kind) { "photo" -> "${Talk.fromName(b)}에서 사진을 부탁했어요. ${b.why}"; "video" -> "${Talk.fromName(b)}에서 ${b.seconds}초 영상을 부탁했어요. ${b.why}"; else -> b.text })
        draw()
    }

    private fun closeBox(state: String, say: String = "") {
        val b = box ?: return
        box = null; voice.hush()
        Thread({ http("POST", "$base/agent/inbox/${b.id}?do=$state", "", auth()) }, "room-box-close").start()
        stage = Stage.HOME; why = say; draw()
        later(300) { showBox() }
    }

    /** 영상 부탁: 톡 하면 [Talk.Box.seconds] 초 동안 1초마다 한 장 찍고, 그동안 한 말을 녹음합니다. 톡 하면 일찍 끝냅니다. */
    private fun startRec() {
        val b = box ?: return
        if (!camOk) { why = "카메라 켜는 중…"; draw(); withCam(fail = { why = "$it · 톡: 다시"; draw() }) { if (box?.id == b.id && stage == Stage.BOX) startRec() }; return }
        voice.hush(); hushEars(); cue.listen()
        val mine = ++recTok
        recFrames = ArrayList(); recLeft = b.seconds.coerceIn(3, 15); recN = 0
        stage = Stage.REC; why = ""; draw()
        // 말: 마이크를 쓸 수 있으면 같이 녹음합니다(없어도 사진은 찍습니다).
        if (has(Manifest.permission.RECORD_AUDIO)) {
            recPcm = ShortArray(16000 * 17)
            val m = Mic(); recMic = m
            val pcm = recPcm
            m.start { buf, rate -> if (mine == recTok) { recRate = rate; val n = minOf(buf.size, pcm.size - recN); if (n > 0) { System.arraycopy(buf, 0, pcm, recN, n); recN += n } } }
        }
        recShot(mine)
    }

    private fun recShot(mine: Int) {
        if (mine != recTok || stage != Stage.REC) return
        val t0 = System.currentTimeMillis()
        eye.shot(ok = { jpeg ->
            if (mine == recTok && stage == Stage.REC) {
                recFrames.add(Base64.encodeToString(small(jpeg, Talk.FRAME_SIDE, 70, force = true), Base64.NO_WRAP))
                recLeft--; draw()
                if (recLeft <= 0 || recFrames.size >= Talk.FRAMES_MAX) stopRec(send = true)
                else later((1000 - (System.currentTimeMillis() - t0)).coerceIn(0, 1000)) { recShot(mine) }
            }
        }, fail = { err ->
            if (mine == recTok && stage == Stage.REC) {
                if (recFrames.isEmpty()) { stopRec(send = false); stage = Stage.BOX; why = "$err · 톡: 다시"; draw() } else stopRec(send = true)
            }
        })
    }

    private fun stopRec(send: Boolean) {
        val b = box
        recTok++
        try { recMic?.stop() } catch (e: Exception) {}
        recMic = null
        if (!send || b == null || recFrames.isEmpty()) { recFrames = ArrayList(); return }
        cue.got()
        val frames = recFrames; recFrames = ArrayList()
        val wav = if (recN > 8000) Clip.wav(recPcm, recN, recRate) else null
        stage = Stage.SHOT; why = "보내는 중… (${frames.size}장)"; draw()
        Thread({
            var said = ""
            if (wav != null) {
                val (hs, hb) = http("POST", "$base/agent/hear", null, auth() + mapOf("Content-Type" to "audio/wav", "x-lang" to "ko-KR"), wav)
                if (hs == 200) said = Talk.heard(hb).orEmpty()
            }
            val body = Talk.videoBody(frames, said, 1.0)
            var st = 0; var rb: String? = null
            for (attempt in 0..2) {
                val r = http("POST", "$base/agent/inbox/${b.id}?do=video", body, auth() + mapOf("Content-Type" to "application/json"))
                st = r.first; rb = r.second
                if (st == 200 || st in 400..499) break
                Thread.sleep(1500L * (attempt + 1))
            }
            ui.post {
                if (box?.id != b.id) return@post
                if (st == 200 || st == 410) { if (st == 200) cue.ok(); box = null; stage = Stage.HOME; why = if (st == 200) "보냈습니다 · ${frames.size}장${if (said.isNotEmpty()) " + 말" else ""}" else "이미 지난 부탁입니다"; draw(); later(300) { showBox() } }
                else { cue.oops(); note("error", "영상 올리기 실패 status=$st frames=${frames.size}"); stage = Stage.BOX; why = Talk.hearFail(st, rb).replace("받아 적", "보내") + " · 톡: 다시 찍기"; draw() }
            }
        }, "room-box-video").start()
    }

    private fun shootBox() {
        val b = box ?: return
        if (!camOk) { why = "카메라 켜는 중…"; draw(); withCam(fail = { why = "$it · 톡: 다시"; draw() }) { if (box?.id == b.id && stage == Stage.BOX) shootBox() }; return }
        voice.hush(); stage = Stage.SHOT; why = ""; draw()
        eye.shot(ok = { jpeg ->
            cue.shutter(); why = "보내는 중…"; draw()
            val img = small(jpeg)
            Thread({
                var st = 0; var body: String? = null
                for (attempt in 0..2) {
                    val r = http("POST", "$base/agent/inbox/${b.id}?do=photo", null, auth() + mapOf("Content-Type" to "image/jpeg"), img)
                    st = r.first; body = r.second
                    if (st == 200 || st in 400..499) break
                    Thread.sleep(1500L * (attempt + 1))
                }
                ui.post {
                    if (box?.id != b.id) return@post
                    if (st == 200 || st == 410) { if (st == 200) cue.ok(); box = null; stage = Stage.HOME; why = if (st == 200) "보냈습니다 · ${Talk.fromName(b)}이 받아 갑니다" else "이미 지난 부탁입니다"; draw(); later(300) { showBox() } }
                    else { cue.oops(); note("error", "사진 올리기 실패 status=$st"); stage = Stage.BOX; why = Talk.hearFail(st, body).replace("받아 적", "보내") + " · 톡: 다시 찍기"; draw() }
                }
            }, "room-box-photo").start()
        }, fail = { stage = Stage.BOX; why = "$it · 톡: 다시 찍기"; draw() })
    }

    /** @param id 같은 물음을 다시 보낼 때는 같은 번호를 씁니다. */
    private fun ask(text: String, image: String? = null, id: String = System.currentTimeMillis().toString(), attempt: Int = 0, frames: List<String> = emptyList()) {
        heard = text; if (attempt == 0) { answer = ""; page = 0; paged = false }
        spoken = 0
        stage = Stage.THINK; why = if (attempt > 0) "다시 보내는 중… (${attempt + 1}번째)" else ""; draw()
        val mine = ++turn
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date())
        val body = Talk.ask(id, device, text, image, now, frames)
        Thread({
            val reply = Talk.Reply()
            var status = 0
            try {
                val c = URL("$base/agent/sse").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.connectTimeout = 10_000; c.readTimeout = 45_000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Authorization", "Bearer $key")
                c.setRequestProperty("x-glim-client", "aiui")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                status = c.responseCode
                if (status == 200) c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (l in lines) {
                        if (mine != turn) break
                        if (reply.feed(l)) {
                            val t = reply.text.toString()
                            ui.post { if (mine == turn) { answer = t; why = ""; if (stage == Stage.THINK) stage = Stage.ANSWER; speakSome(t); if (!busy) draw() } }
                        }
                        if (reply.done) break
                    }
                }
                c.disconnect()
            } catch (e: Exception) { if (status == 0 || status == 200) status = -1 }
            ui.post {
                if (mine != turn) return@post
                online = status > 0
                val got = reply.text.isNotEmpty()
                when {
                    status == 401 -> forget()
                    reply.photo && image == null -> shoot(text, id)
                    reply.done && got -> done(reply)
                    else -> {
                        val wait = Talk.retryAfter(attempt, status, got)
                        if (wait != null) { why = "연결이 불안정합니다. 다시 보내는 중…"; draw(); later(wait) { if (mine == turn) ask(text, image, id, attempt + 1, frames) } }
                        else if (got) { answer = reply.text.toString() + " …(끊김)"; pending = Triple(id, text, image); pendFrames = frames; stage = Stage.ANSWER; why = "답이 끊겼습니다 · 톡: 다시 받기"; draw() }
                        else { cue.oops(); pending = Triple(id, text, image); pendFrames = frames; note("error", "물음 실패 status=$status attempt=$attempt"); fail(Talk.failSay(status) + " · 톡: 다시 보내기 · 길게: 연결 점검") }
                    }
                }
            }
        }, "room-ask").start()
    }

    /** 지금 읽기 시작한 글이 있는 쪽으로 넘깁니다. */
    private fun follow(piece: String) {
        if (stage != Stage.ANSWER || paged || busy) return
        val probe = piece.trim().take(14)
        if (probe.length < 4) return
        val ps = pages()
        val at = ps.indexOfFirst { it.contains(probe) }.takeIf { it >= 0 }
            ?: ps.indexOfFirst { p -> probe.take(8).let { p.contains(it) } }
        if (at >= 0 && at != page) { page = at; draw() }
    }

    /** 글을 문장으로 나눠 차례로 읽게 맡깁니다(쪽을 따라 넘기고, 서버 목소리는 미리 받아 둡니다). */
    private fun sayAll(text: String, cut: Boolean, done: (() -> Unit)?) {
        val parts = Talk.sentences(text)
        if (parts.isEmpty()) { done?.invoke(); return }
        parts.forEachIndexed { i, p -> voice.say(p, cut = cut && i == 0, done = if (i == parts.size - 1) done else null) }
    }

    /** 답이 흘러오는 동안 끝난 문장부터 읽어 줍니다. 다 기다리지 않아도 됩니다. */
    private fun speakSome(t: String) {
        if (!aloud || spoken > t.length) return
        val end = Talk.sentenceEnd(t, spoken)
        if (end > spoken) {
            val first = spoken == 0
            Talk.sentences(t.substring(spoken, end), min = 1).forEachIndexed { i, p -> voice.say(p, cut = first && i == 0) }
            spoken = end
        }
    }

    private fun done(reply: Talk.Reply) {
        pending = null
        answer = reply.text.toString(); stage = Stage.ANSWER; page = 0; why = ""
        lastLine = answer; keep.edit().putString("last", answer).apply()
        if (reply.room.isNotEmpty()) { room = reply.room; keep.edit().putString("room", room).apply() }
        rooms = null; recent = null
        val mine = turn
        // 다 읽고 나면: 그사이 온 부탁이 있으면 그것부터, 없으면 조용히 이어 듣기.
        val next = {
            if (mine == turn && stage == Stage.ANSWER && resumedNow) {
                if (boxQ.isNotEmpty()) showBox() else if (follow && pending == null) listen(quiet = true)
            }
        }
        if (aloud) {
            val rest = if (spoken in 1..answer.length) answer.substring(spoken).trim() else answer
            spoken = answer.length + 1  // 다 읽었음
            if (rest.isNotEmpty()) sayAll(rest, cut = rest == answer, done = { ui.post { next() } })
            else voice.then { ui.post { next() } }
        } else later(700) { next() }
        draw()
    }

    /** 서버가 사진을 부탁하면 한 장 찍어 같은 물음과 함께 다시 보냅니다. 사진은 남기지 않습니다. */
    private fun shoot(text: String, id: String) {
        stage = Stage.SHOT; why = if (camOk) "" else "카메라 켜는 중…"; draw()
        val mine = turn
        withCam {
            if (mine != turn || stage != Stage.SHOT) return@withCam
            why = ""; draw()
            eye.shot(ok = { jpeg -> if (mine == turn) { cue.shutter(); ask(text, dataUrl(jpeg), id + "p") } }, fail = { camFail(it) })
        }
    }

    private fun fail(reason: String) { stage = Stage.FAIL; why = reason; draw() }

    /** 카메라가 실패했을 때도 기록합니다. */
    private fun camFail(reason: String) { note("error", "카메라: $reason"); fail(reason) }

    // ---- 방 목록 · 지난 대화 ----

    private fun openRooms() {
        stage = Stage.ROOMS; rooms = null; why = "방 목록을 받는 중…"; draw()
        val mine = ++turn
        Thread({
            val (st, body) = http("GET", "$base/agent/rooms?${userQ()}", headers = auth())
            val r = Talk.rooms(body)
            ui.post {
                if (mine != turn) return@post
                if (st == 401) { forget(); return@post }
                if (r == null) { fail(Talk.failSay(st)); return@post }
                rooms = r; why = ""
                pick = r.list.indexOfFirst { it.id == r.current }.coerceAtLeast(0)
                draw()
            }
        }, "room-rooms").start()
    }

    private fun openRecent() {
        stage = Stage.RECENT; why = "지난 대화를 받는 중…"; draw()
        val mine = ++turn
        Thread({
            val (st, body) = http("GET", "$base/agent/recent?${userQ()}", headers = auth())
            val r = Talk.recent(body)
            ui.post {
                if (mine != turn) return@post
                if (st == 401) { forget(); return@post }
                if (r == null) { fail(Talk.failSay(st)); return@post }
                recent = r; why = ""; recentAt = (r.lines.size - 1).coerceAtLeast(0); draw()
            }
        }, "room-recent").start()
    }

    // ---- 손짓 ----

    // 실제 안경이 손짓을 어떤 신호로 보내는지 서버 기록에 남깁니다(터치패드 쓸기가 안 먹힐 때 까닭을 보려고).
    private val rawLines = ArrayList<String>()
    private val rawSend = Runnable {
        if (rawLines.isNotEmpty()) { note("info", "손짓 신호 · " + rawLines.joinToString(" | ")); rawLines.clear() }
    }
    override fun rawInput(desc: String) {
        rawLines.add(SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date()) + " " + desc)
        ui.removeCallbacks(rawSend); ui.postDelayed(rawSend, if (rawLines.size >= 12) 0L else 4000L)
    }

    override fun tap() {
        when (stage) {
            Stage.INTRO -> nextIntro()
            Stage.PAIR -> if (code.isEmpty() && pairFails > 0) { why = "다시 해 보는 중…"; pair() }
            Stage.LINKED -> goHomeLinked()
            // 듣는 중에 톡 = "다 말했어요": 지금까지 들은 것을 바로 보냅니다(그만두기는 뒤로).
            Stage.HEAR -> { ears.finish(); why = "받아 적는 중…"; draw() }
            Stage.READ -> { pace.paused = !pace.paused; if (!pace.paused) pace.again(); cue.ok(); draw() }
            Stage.LIVE -> { liveLines = emptyList(); draw() }
            Stage.THINK, Stage.SHOT -> { turn++; look = null; if (box != null) { stage = Stage.BOX; why = "" } else { stage = Stage.HOME; why = "그만두었습니다" }; draw() }
            Stage.BOX -> box?.let { when (it.kind) { "photo" -> shootBox(); "video" -> startRec(); else -> closeBox("seen") } }
            Stage.REC -> stopRec(send = true)
            Stage.CHECK -> check()
            Stage.MENU -> menu.getOrNull(menuAt)?.run?.invoke()
            Stage.JAS -> { if (jasSum?.items?.isNotEmpty() == true) { jasOpen = !jasOpen; draw() } else jasLoad(true) }
            Stage.ROOMS -> rooms?.list?.getOrNull(pick)?.let { ask(Talk.switchTo(it.title)) }
            Stage.FAIL -> pending?.let { (id, t, img) -> ask(t, img, id, frames = pendFrames) } ?: run { stage = Stage.HOME; why = ""; listen() }
            Stage.ANSWER -> { val p = pending; if (p != null && why.isNotEmpty()) ask(p.second, p.third, p.first, frames = pendFrames) else listen() }
            Stage.CLIP -> stopClip(send = true)
            Stage.EAR -> stopEar(send = true)
            Stage.GUIDE -> { val n = split(guideText, guideLike()).size; if (page < n - 1) { page++; draw() } else openGuide() }
            else -> listen()
        }
    }

    private fun nextIntro() {
        intro++
        if (intro < Talk.INTRO.size) { draw(); return }
        keep.edit().putBoolean("intro", true).apply()
        if (key.isEmpty()) pair() else { stage = Stage.HOME; draw(); refresh() }
    }

    /** 렌즈는 초록 한 색이라 QR 도 초록과 검정으로 그립니다. */
    private fun qrBitmap(text: String): Bitmap {
        val m = try { Qr.make(text) } catch (e: Exception) { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
        val n = m.size; val quiet = 2; val side = n + quiet * 2; val scale = 5
        val px = IntArray(side * scale * side * scale)
        val on = Color.rgb(0x6e, 0xf7, 0xa0)
        for (y in 0 until side * scale) { val my = y / scale - quiet
            for (x in 0 until side * scale) { val mx = x / scale - quiet
                px[y * side * scale + x] = if (my in 0 until n && mx in 0 until n && m[my][mx]) on else Color.BLACK } }
        return Bitmap.createBitmap(px, side * scale, side * scale, Bitmap.Config.ARGB_8888)
    }

    /** 답 화면의 꼴(쪽을 나눌 때 씁니다). */
    private fun answerLike() = Face.Scene(lead = heard, foot = "› 다음 쪽 · 톡 또 묻기")

    /** 긴 글을 렌즈에 맞는 쪽으로 나눕니다. 화면 크기를 아직 모르면 글자 수로 나눕니다. */
    private fun split(text: String, like: Face.Scene): List<String> =
        face.pages(text, like) ?: Lens.pages(Lens.wrap(text), Lens.LINES - 2).map { it.joinToString("\n") }.ifEmpty { listOf("") }

    private fun pages(): List<String> = split(answer, answerLike())
    private fun boxPages(): List<String> = split(box?.text.orEmpty(), Face.Scene(foot = "› 다음 · 톡 확인"))

    override fun next() {
        when (stage) {
            Stage.INTRO -> nextIntro()
            Stage.HOME -> lookAsk()
            Stage.READ -> { pace.paused = false; pace.again(); why = "다시 읽는 중…"; draw() }
            Stage.ANSWER -> { val last = pages().size - 1; if (page >= last) lookAsk() else { page++; paged = true; draw() } }
            Stage.BOX -> { val n = boxPages().size; page = (page + 1).coerceAtMost(n - 1); draw() }
            Stage.MENU -> if (menu.isNotEmpty()) { menuAt = (menuAt + 1) % menu.size; why = ""; draw() }
            Stage.JAS -> jasSum?.items?.let { if (it.isNotEmpty()) { jasAt = (jasAt + 1) % it.size; draw() } }
            Stage.ROOMS -> rooms?.let { if (it.list.isNotEmpty()) { pick = (pick + 1) % it.list.size; draw() } }
            Stage.RECENT -> recent?.let { recentAt = (recentAt + 1).coerceAtMost((it.lines.size - 1).coerceAtLeast(0)); draw() }
            Stage.GUIDE -> { val n = split(guideText, guideLike()).size; page = (page + 1).coerceAtMost(n - 1); draw() }
            else -> {}
        }
    }

    override fun prev() {
        when (stage) {
            Stage.INTRO -> { intro = (intro - 1).coerceAtLeast(0); draw() }
            // 로키드 패드는 길게 누르기가 안경 비서로 가서 앱에 오지 않습니다. 메뉴는 뒤로 쓸기로도 엽니다.
            Stage.HOME, Stage.HEAR, Stage.FAIL -> { hushEars(); turn++; mainMenu(if (stage == Stage.FAIL) "연결 점검" else "") }
            Stage.ANSWER -> if (page <= 0) mainMenu("") else { page--; paged = true; draw() }
            Stage.BOX -> { page = (page - 1).coerceAtLeast(0); draw() }
            Stage.MENU -> if (menu.isNotEmpty()) { menuAt = (menuAt - 1 + menu.size) % menu.size; why = ""; draw() }
            Stage.JAS -> jasSum?.items?.let { if (it.isNotEmpty()) { jasAt = (jasAt - 1 + it.size) % it.size; draw() } }
            Stage.ROOMS -> rooms?.let { if (it.list.isNotEmpty()) { pick = (pick - 1 + it.list.size) % it.list.size; draw() } }
            Stage.RECENT -> { recentAt = (recentAt - 1).coerceAtLeast(0); draw() }
            Stage.GUIDE -> if (page > 0) { page--; draw() } else openGuide()
            else -> {}
        }
    }

    override fun back(): Boolean = when (stage) {
        Stage.ROOMS, Stage.RECENT, Stage.FAIL, Stage.ANSWER -> { turn++; hushEars(); voice.hush(); stage = Stage.HOME; why = ""; draw(); showBox(); true }
        Stage.READ -> { stopRead(); stage = Stage.HOME; why = ""; draw(); showBox(); true }
        Stage.CLIP -> { stopClip(send = false); stage = Stage.HOME; why = "그만 찍었습니다"; draw(); true }
        Stage.EAR -> { stopEar(send = false); stage = Stage.HOME; why = "그만 들었습니다"; draw(); true }
        Stage.GUIDE -> { openGuide(); true }
        Stage.LIVE -> { liveTurn++; stage = Stage.HOME; why = ""; draw(); showBox(); true }
        Stage.HEAR, Stage.SHOT -> { hushEars(); turn++; look = null; earCtx = null; stage = if (box != null) Stage.BOX else Stage.HOME; draw(); true }
        Stage.BOX -> { box?.let { if (it.kind == "note") closeBox("seen") else closeBox("skip", "부탁을 넘겼습니다") }; true }
        Stage.REC -> { stopRec(send = false); stage = Stage.BOX; why = "그만 찍었습니다"; draw(); true }
        Stage.CHECK -> { turn++; voice.hush(); stage = Stage.HOME; why = ""; draw(); true }
        Stage.JAS -> { if (jasOpen) { jasOpen = false; draw() } else { stage = Stage.HOME; why = ""; draw(); showBox() }; true }
        Stage.SETUP -> false
        Stage.LINKED -> { goHomeLinked(); true }
        Stage.MENU -> { val up = menuUp; if (up != null) up() else { stage = Stage.HOME; why = ""; draw(); showBox() }; true }
        else -> false
    }

    override fun hold() {
        hushEars()
        when (stage) {
            Stage.MENU -> { stage = Stage.HOME; why = ""; draw() }
            Stage.PAIR, Stage.SETUP -> openMenu(Edition.NAME, listOfNotNull(
                Pick("와이파이 설정 열기") { wifi() },
                if (stage == Stage.PAIR && code.isNotEmpty()) Pick(if (showQr) "QR 숨기기" else "QR 띄우기", { "휴대폰 카메라로 찍기" }) { showQr = !showQr; resumePair() } else null,
                if (base.isNotEmpty()) Pick("숫자 새로 받기") { pairFails = 0; pair() } else null,
                if (!Edition.MINE && base.isNotEmpty()) Pick("서버 주소 바꾸기", { base.removePrefix("https://").take(24) }) { base = ""; keep.edit().remove("base").apply(); setup() } else null,
                Pick("손짓 확인") { learn() },
            ), up = { resumePair() })
            Stage.INTRO -> {}
            else -> mainMenu(if (stage == Stage.FAIL) "연결 점검" else "")
        }
    }

    // ---- 렌즈 메뉴 ----

    private fun openMenu(title: String, items: List<Pick>, at: Int = 0, up: (() -> Unit)? = null) {
        if (stage == Stage.READ) stopRead()
        if (stage == Stage.LIVE) liveTurn++
        voice.hush(); turn++
        menuTitle = title; menu = items; menuAt = at.coerceIn(0, (items.size - 1).coerceAtLeast(0)); menuUp = up
        stage = Stage.MENU; why = ""; draw()
    }

    private fun onOff(v: Boolean) = if (v) "켜짐" else "꺼짐"

    private fun mainMenu(at: String = "") { val items = mainItems(); openMenu("메뉴", items, items.indexOfFirst { it.label == at }.coerceAtLeast(0)) }

    private fun mainItems(): List<Pick> = listOfNotNull(
        if (lastLine.isNotEmpty()) Pick("지난 답 다시 듣기") { replay() } else null,
        Pick("보고 묻기", { "사진 한 장" }) { lookAsk() },
        Pick("영상으로 묻기", { "${Talk.CLIP_SECS}초 찍으며 묻기" }) { startClip() },
        Pick("들은 것 묻기", { "주변 소리 듣고 묻기" }) { startEar() },
        Pick("보면서 번역", { "보이는 글자 → 한국어" }) { lookRead() },
        Pick("휴대폰 소리 자막", { if (liveOn) "켜짐" else "휴대폰에서 켜기" }) { openLive() },
        if (Edition.MINE) Pick("JASYNQ 오늘", { jasSum?.let { Jas.line(it) } ?: if (jasDevice.isEmpty()) "연결 전" else "" }) { openJas() } else null,
        Pick("대화방", { room.take(8) }) { roomsMenu() },
        Pick("설명서", { "쓰는 법" }) { openGuide() },
        Pick("설정") { settings() },
        Pick("점검", { "연결·마이크·손짓" }) { checks() },
    )

    private fun roomsMenu() = openMenu("대화방", listOf(
        Pick("방 목록", { room.take(8) }) { openRooms() },
        Pick("이 방의 지난 대화") { openRecent() },
        Pick("새 방 열기") { ask("새 방") },
    ), up = { mainMenu("대화방") })

    private fun checks() = openMenu("점검", listOf(
        Pick("연결 점검", { "서버·모델" }) { check(false) },
        Pick("전체 점검", { "마이크·스피커·카메라" }) { check(true) },
        Pick("손짓 확인") { learn() },
    ), up = { mainMenu("점검") })

    // ---- 설명서: 렌즈에서 읽습니다 ----

    private fun guideLike() = Face.Scene(foot = "› 다음 쪽 · 뒤로")

    private fun openGuide(at: String = guideTitle) {
        val items = Talk.GUIDE.map { (t, body) -> Pick(t) { guideTitle = t; guideText = body; page = 0; stage = Stage.GUIDE; why = ""; draw() } }
        openMenu("설명서", items, Talk.GUIDE.indexOfFirst { it.first == at }.coerceAtLeast(0), up = { mainMenu("설명서") })
    }

    // ---- 영상으로 묻기: 몇 초 동안 1초마다 한 장 찍고, 그동안 한 말을 물음으로 ----

    private fun startClip() {
        need(Manifest.permission.CAMERA) { okCam ->
            if (!okCam) { fail("카메라 권한이 있어야 찍을 수 있습니다"); return@need }
            hushEars(); voice.hush(); turn++
            stage = Stage.CLIP; clipFrames = ArrayList(); clipLeft = Talk.CLIP_SECS; clipN = 0
            why = if (camOk) "" else "카메라 켜는 중…"; draw()
            val mine = ++clipTok
            withCam(fail = { err -> if (mine == clipTok && stage == Stage.CLIP) { stage = Stage.HOME; why = err; draw() } }) {
                if (mine != clipTok || stage != Stage.CLIP) return@withCam
                why = ""; cue.listen()
                if (has(Manifest.permission.RECORD_AUDIO)) {
                    clipPcm = ShortArray(16000 * (Talk.CLIP_SECS + 2))
                    val m = Mic(); clipMic = m
                    val pcm = clipPcm
                    val got = { buf: ShortArray, rate: Int -> if (mine == clipTok) { clipRate = rate; val n = minOf(buf.size, pcm.size - clipN); if (n > 0) { System.arraycopy(buf, 0, pcm, clipN, n); clipN += n } } }
                    val tuned = MicTune.saved(this)
                    if (tuned != null) m.startWay(tuned, got) else m.start(got = got)
                }
                draw(); clipShot(mine)
            }
        }
    }

    private fun clipShot(mine: Int) {
        if (mine != clipTok || stage != Stage.CLIP) return
        val t0 = System.currentTimeMillis()
        eye.shot(ok = { jpeg ->
            if (mine == clipTok && stage == Stage.CLIP) {
                clipFrames.add("data:image/jpeg;base64," + Base64.encodeToString(small(jpeg, Talk.CLIP_SIDE, 70, force = true), Base64.NO_WRAP))
                clipLeft--; draw()
                if (clipLeft <= 0 || clipFrames.size >= Talk.CLIP_MAX) stopClip(send = true)
                else later((1000 - (System.currentTimeMillis() - t0)).coerceIn(0, 1000)) { clipShot(mine) }
            }
        }, fail = { err ->
            if (mine == clipTok && stage == Stage.CLIP) {
                if (clipFrames.isEmpty()) { stopClip(send = false); stage = Stage.HOME; why = err; draw() } else stopClip(send = true)
            }
        })
    }

    private fun stopClip(send: Boolean) {
        clipTok++
        try { clipMic?.stop() } catch (_: Exception) {}
        clipMic = null
        val frames = clipFrames; clipFrames = ArrayList()
        if (!send || frames.isEmpty()) return
        cue.got()
        val wav = if (clipN > 8000) Clip.wav(clipPcm, clipN, clipRate) else null
        stage = Stage.THINK; heard = "🎬 ${frames.size}초 영상"; why = if (wav != null) "말을 받아 적는 중…" else ""; draw()
        val mine = turn
        Thread({
            var said = ""
            if (wav != null) {
                val (hs, hb) = http("POST", "$base/agent/hear", null, auth() + mapOf("Content-Type" to "audio/wav", "x-lang" to "ko-KR"), wav)
                if (hs == 200) said = Talk.heard(hb).orEmpty()
            }
            ui.post { if (mine == turn && stage == Stage.THINK) ask(Talk.clipAsk(frames.size, said), frames = frames).also { heard = "🎬 " + said.ifEmpty { Talk.CLIP_DEFAULT } } }
        }, "room-clip").start()
    }

    // ---- 들은 것 묻기: 주변 소리를 받아 적어 두고, 이어서 묻는 말에 붙입니다 ----

    private fun startEar() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { fail("마이크 권한이 있어야 들을 수 있습니다"); return@need }
            hushEars(); voice.hush(); turn++
            val mine = ++earTok
            earPcm = ShortArray(16000 * (Talk.EAR_SECS + 1)); earN = 0; earAt = System.currentTimeMillis(); earCtx = null
            stage = Stage.EAR; why = ""; draw()
            // 스피커 소리를 지우는 처리(통화용 마이크)는 틀어 둔 소리까지 지우므로 기본 마이크로 그대로 듣습니다.
            val m = Mic(); earMic = m
            val pcm = earPcm
            val okOpen = m.startWay(Mic.Way(android.media.MediaRecorder.AudioSource.MIC)) { buf, rate ->
                if (mine == earTok) { earRate = rate; val n = minOf(buf.size, pcm.size - earN); if (n > 0) { System.arraycopy(buf, 0, pcm, earN, n); earN += n } }
            }
            if (!okOpen) { stopEar(false); stage = Stage.HOME; why = "마이크를 열지 못했습니다"; draw(); return@need }
            fun tick() { if (mine != earTok || stage != Stage.EAR) return; if (System.currentTimeMillis() - earAt >= Talk.EAR_SECS * 1000L) stopEar(true) else { draw(); later(500) { tick() } } }
            tick()
        }
    }

    private fun stopEar(send: Boolean) {
        earTok++
        try { earMic?.stop() } catch (_: Exception) {}
        earMic = null
        if (!send) return
        earSecs = ((System.currentTimeMillis() - earAt) / 1000).toInt().coerceIn(1, Talk.EAR_SECS)
        if (earN < 8000) { stage = Stage.HOME; why = "들은 소리가 너무 짧습니다 · 메뉴 › 들은 것 묻기"; draw(); return }
        // 작게 들어온 소리는 키워서 보냅니다(멀리서 나는 소리).
        var peak = 1
        for (i in 0 until earN) { val v = kotlin.math.abs(earPcm[i].toInt()); if (v > peak) peak = v }
        val gain = (14000f / peak).coerceIn(1f, 20f)
        if (gain > 1.05f) for (i in 0 until earN) earPcm[i] = (earPcm[i] * gain).toInt().coerceIn(-32767, 32767).toShort()
        val wav = Clip.wav(earPcm, earN, earRate)
        cue.got()
        stage = Stage.THINK; heard = "👂 ${earSecs}초 들음"; why = "받아 적는 중…"; draw()
        val mine = turn
        Thread({
            // 들리는 말을 모르므로 언어를 정하지 않고 받아 적습니다.
            val (hs, hb) = http("POST", "$base/agent/hear", null, auth() + mapOf("Content-Type" to "audio/wav", "x-lang" to "auto"), wav)
            val text = if (hs == 200) Talk.heard(hb).orEmpty() else ""
            val live = if (liveOn) { val (ls, lb) = http("GET", "$base/agent/live?since=0", headers = auth()); if (ls == 200) Look.live(lb)?.lines?.map { it.src + " → " + it.to }.orEmpty() else emptyList() } else emptyList()
            ui.post {
                if (mine != turn) return@post
                if (hs == 401) { forget(); return@post }
                earCtx = Talk.earAsk(earSecs, text, live, "{Q}")
                note("info", "들은 것 묻기: ${earSecs}초 · 받아 적음 ${text.length}자 · peak=$peak 키움×${"%.1f".format(gain)}")
                why = if (text.isNotBlank()) "들은 말: " + text.take(60) else "말소리는 못 알아들었습니다 · 그래도 물을 수 있어요"
                listen()
            }
        }, "room-ear").start()
    }

    /** 지난 답을 렌즈에 다시 띄우고 처음부터 읽어 줍니다. */
    private fun replay() {
        if (answer.isEmpty()) answer = lastLine
        stage = Stage.ANSWER; page = 0; paged = false; why = ""; draw()
        sayAll(answer, cut = true, done = null)
    }

    /** 설정: 고르면 바로 바뀌고 메뉴는 그대로 둡니다. */
    private fun settings(at: Int = 0) {
        fun toggle(k: String, v: Boolean, set: (Boolean) -> Unit, after: (Boolean) -> Unit = {}) { set(!v); keep.edit().putBoolean(k, !v).apply(); after(!v); draw() }
        openMenu("설정", listOfNotNull(
            Pick("소리로 읽기", { onOff(aloud) }) { toggle("aloud", aloud, { aloud = it }) { if (!it) voice.hush() } },
            Pick("목소리", { if (voice.preferCloud) "서버" else if (voice.where == "서버") "서버(안경에 없음)" else "안경" }) {
                toggle("cloudVoice", voice.preferCloud, { voice.preferCloud = it }) { if (aloud) voice.say("이 목소리로 읽어 드릴게요.") }
            },
            Pick("마이크 맞추기", { MicTune.saved(this)?.name ?: "자동" }) { tuneMic() },
            Pick("알림음", { onOff(cue.on) }) { toggle("cue", cue.on, { cue.on = it }) { if (it) cue.ok() } },
            Pick("글자 크기", { if (face.scale > 1.05f) "크게" else "보통" }) {
                face.scale = if (face.scale > 1.05f) 1f else 1.2f; keep.edit().putFloat("scale", face.scale).apply(); page = 0; draw()
            },
            Pick("열면 바로 듣기", { onOff(autoOpen) }) { toggle("auto", autoOpen, { autoOpen = it }) },
            Pick("답 뒤에 이어 듣기", { onOff(follow) }) { toggle("follow", follow, { follow = it }) { if (!it) hushEars() } },
            Pick("닫아도 부탁 기다리기", { onOff(waitBg) }) {
                if (!waitBg && android.os.Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) {
                    need(Manifest.permission.POST_NOTIFICATIONS) { ok ->
                        if (ok) toggle("waitBg", waitBg, { waitBg = it })
                        else { why = "알림을 허용해야 닫혀 있을 때 부탁을 알릴 수 있습니다"; draw() }
                    }
                } else toggle("waitBg", waitBg, { waitBg = it }) { if (!it) Wait.stop(this) }
            },
            Pick("쓰는 법 다시 보기") { intro = 0; stage = Stage.INTRO; draw() },
            if (!Edition.MINE) Pick("서버 주소 바꾸기", { base.removePrefix("https://").take(24) }, tone = 2) {
                openMenu("서버 주소 바꾸기", listOf(
                    Pick("아니요, 그대로 둡니다") { settings() },
                    Pick("예, 새 서버 주소를 넣습니다", tone = 2) { key = ""; base = ""; keep.edit().remove("key").remove("base").apply(); setup() },
                ), up = { settings() })
            } else null,
            Pick("다시 짝짓기", tone = 2) {
                openMenu("다시 짝짓기", listOf(
                    Pick("아니요, 그대로 둡니다") { settings(8) },
                    Pick("예, 이 안경을 다시 잇습니다", tone = 2) { forget() },
                ), up = { settings(8) })
            },
            if (Edition.MINE && jasDevice.isNotEmpty()) Pick("JASYNQ 연결 끊기", tone = 2) {
                openMenu("JASYNQ 연결 끊기", listOf(
                    Pick("아니요, 그대로 둡니다") { settings() },
                    Pick("예, 이 안경의 연결을 끊습니다", tone = 2) { jasForget(false); settings(); why = "끊었습니다 · JASYNQ 연결 화면에서도 철회해 주세요"; draw() },
                ), up = { settings() })
            } else null,
            Pick("앱 판", { appVer.substringBefore(' ') + if (update.isNotEmpty()) " → $update" else "" }, tone = 3) {},
        ), at, up = { mainMenu("설정") })
    }

    // ---- 렌즈 ----

    private fun head(extra: String = ""): String {
        val dot = when (online) { true -> "●"; false -> "○"; null -> "·" }
        return "$dot ${room.ifEmpty { "이음" }}$extra${if (following) " · 🎙 더 들어요" else ""}"
    }

    /** 렌즈에 한 장면을 올립니다. 단계에 맞춰 움직임(듣는 막대, 생각하는 점)을 고릅니다. */
    private fun show(head: String, title: String = "", body: String = "", foot: String = "", big: String = "", hot: Boolean = false,
                     lead: String = "", flow: Boolean = false, list: List<Face.Item> = emptyList(), at: Int = 0, of: Int = 0, key: String = stage.name,
                     link: Face.Link? = null) {
        // 로키드는 길게 누르기가 앱에 오지 않아 두 번 톡으로 대신합니다. 안내도 그렇게 씁니다.
        val foot = Keys.holdWords(foot)
        val mode = when {
            stage == Stage.HEAR || following -> Face.Mode.LISTEN
            stage == Stage.THINK || stage == Stage.SHOT -> Face.Mode.THINK
            hot -> Face.Mode.ALERT
            else -> Face.Mode.IDLE
        }
        // 아래 단추는 짧게: "앞으로 쓸기: 보고 묻기" → "› 보고 묻기"
        val pills = foot.replace("앞으로 쓸기: ", "› ").replace("뒤로 쓸기: ", "‹ ").replace("길게 누르기: ", "길게 ")
            .replace("길게: ", "길게 ").replace("톡: ", "톡 ").replace("뒤로: ", "뒤로 ").replace("쓸기: ", "쓸기 ")
        val clean = title.substringBefore(" · 톡:").substringBefore(" · 길게:")
        face.scene = Face.Scene(head, clean, body, pills, big, hot, mode, narrow = qr.visibility == View.VISIBLE,
            lead = lead, flow = flow, list = list, at = at, of = of, key = key, link = link,
            orb = stage == Stage.HEAR || stage == Stage.THINK || stage == Stage.SHOT || stage == Stage.HOME)
    }

    override fun draw() {
        qr.visibility = if (((stage == Stage.PAIR && code.isNotEmpty() && showQr) || (stage == Stage.SETUP && serveUrl.isNotEmpty())) && !busy) View.VISIBLE else View.GONE
        if (stage == Stage.SETUP && serveUrl.isNotEmpty() && qrFor != serveUrl) { qr.setImageBitmap(qrBitmap(serveUrl)); qrFor = serveUrl }
        when (stage) {
            Stage.INTRO -> { val (t, b, f) = Talk.INTRO[intro.coerceIn(0, Talk.INTRO.size - 1)]
                show("쓰는 법", t, b, f, at = intro, of = Talk.INTRO.size, key = "INTRO$intro") }
            Stage.SETUP -> if (serveUrl.isEmpty())
                show("이음 시작하기", "와이파이에 이어 주세요", "안경이 와이파이(또는 휴대폰 핫스팟)에 이어지면 QR이 뜹니다.\n휴대폰도 같은 와이파이에 있어야 합니다.", "길게 누르기: 와이파이 설정", hot = true,
                    link = Face.Link(SETUP_STEPS, 0, bad = 0))
            else show("이음 시작하기", "휴대폰으로 QR을 찍어 서버 주소를 넣으세요",
                "같은 와이파이의 휴대폰으로\n" + serveUrl.removePrefix("http://") + "\n서버가 없으면 glim.oddunit.co.kr/ieum", "휴대폰에서 넣기를 기다리는 중…",
                link = Face.Link(SETUP_STEPS, 1))
            Stage.PAIR -> if (code.isEmpty() && pairFails > 0) {
                val netDown = netLines.any { it.startsWith("✗ 인터넷") || it.startsWith("✗ 네트워크") }
                show("휴대폰과 잇기 · 연결 안 됨", why.substringBefore(" · "),
                    (netLines.ifEmpty { listOf(if (pairSt > 0) "· 서버에는 닿았습니다. 위의 까닭을 보세요." else "· 연결을 살펴보는 중…") }).joinToString("\n"),
                    "톡: 지금 다시 · 길게 누르기: 와이파이 설정", hot = true, key = "PAIRFAIL",
                    link = Face.Link(LINK_STEPS, if (netDown) 0 else 1, bad = if (netDown) 0 else 1, retryAt = retryAt))
            }
            else if (code.isEmpty()) show("휴대폰과 잇기", "숫자를 받는 중…", "서버 ${hostName()} 에 숫자를 청하고 있습니다.", "잠시만요",
                link = Face.Link(LINK_STEPS, 1))
            else show("휴대폰과 잇기", "휴대폰 이음에서 '이 안경과 잇기'",
                Talk.PAIR_HOW + "\n서버 · " + hostName(), why, big = Talk.spaced(code),
                link = Face.Link(LINK_STEPS, 2, from = curFrom, until = curUntil))
            Stage.LINKED -> show("휴대폰과 잇기", "이어졌습니다",
                "서버 · " + hostName() + "\n" + if (online == false) "지금은 서버 확인이 늦습니다. 곧 다시 해 봅니다" else "휴대폰 이음과 같은 방을 씁니다",
                "톡: 시작하기", key = "LINKED", link = Face.Link(LINK_STEPS, LINK_STEPS.size))
            Stage.HOME -> {
                val jas = if (Edition.MINE && jasSum != null) "◆ JASYNQ · " + Jas.line(jasSum!!) + "\n" else ""
                val body = jas + if (lastLine.isNotEmpty()) "지난번: " + lastLine.take(160) else "예: \"제주 3월 날씨 어때?\"\n\"새 방 제주 여행\" · \"기억해 둬 …\""
                show(head(if (online == false) " · 연결 안 됨" else ""), why.ifEmpty { "톡 하고 말하세요" }, body,
                    if (update.isNotEmpty()) "새 판 $update 있음 · 휴대폰 이음 › 설정에서 받기" else "톡: 말하기 · 앞으로 쓸기: 보고 묻기 · 뒤로 쓸기·톡톡: 메뉴",
                    hot = online == false, flow = true)
            }
            Stage.HEAR -> if (earCtx != null) show(head(" · 들은 것 묻기"), heard.ifEmpty { "무엇이 궁금한가요?" }, why.ifEmpty { "예: \"방금 뭐라고 했어?\" \"이 노래 뭐야?\"" }, "말이 없으면 '무엇인지 알려 줘'로 묻습니다 · 다 말했으면 톡", hot = true, flow = true)
            else if (look != null) show(head(" · 보고 묻기"), heard.ifEmpty { "찍었습니다. 무엇이 궁금한가요?" }, why.ifEmpty { "예: \"이거 뭐야?\" \"영어로 읽어 줘\" \"얼마쯤 해?\"" }, "말이 없으면 '이게 뭐야'로 묻습니다 · 다 말했으면 톡", hot = true, flow = true)
                else show(head(" · 듣는 중"), heard.ifEmpty { "말씀하세요" }, why, "다 말했으면 톡 · 뒤로 쓸기: 메뉴 · 뒤로: 그만", hot = true, flow = true)
            Stage.THINK -> show(head(), "", why.ifEmpty { "생각하는 중…" }, "톡: 그만두기", lead = heard, flow = true)
            Stage.SHOT -> show(head(), if (box != null) "부탁받은 사진" else "보고 묻기", why.ifEmpty { "눈앞을 한 장 찍는 중…" }, if (box != null) "찍은 사진은 부탁한 곳에만 갑니다" else "사진은 안경에 남기지 않습니다", lead = if (box == null) heard else "", flow = true)
            Stage.JAS -> {
                val sum = jasSum
                when {
                    jasDevice.isEmpty() -> show("JASYNQ", if (jasErr.isNotEmpty()) jasErr else why.ifEmpty { "아직 이어지지 않았습니다" },
                        "1. JASYNQ › 연결 › 휴대폰 앱 › 연결 코드 만들기\n2. 휴대폰 이음 › 안경 › JASYNQ 연결에 그 코드 넣기\n3. 안경이 저절로 받아 등록합니다(읽기만)",
                        "뒤로: 닫기", hot = jasErr.isNotEmpty())
                    sum == null -> show("JASYNQ", jasErr.ifEmpty { "읽는 중…" }, if (jasErr.isNotEmpty()) "톡 하면 다시 읽습니다." else "", "톡: 다시 · 뒤로: 닫기", hot = jasErr.isNotEmpty(), flow = true)
                    sum.items.isEmpty() -> show("JASYNQ · 오늘", "기다리는 것이 없습니다", Jas.unreadLine(sum), "톡: 새로 읽기 · 뒤로: 닫기", flow = true)
                    jasOpen -> { val it = sum.items[jasAt.coerceIn(0, sum.items.size - 1)]
                        show("JASYNQ · ${Jas.kindName(it.kind)} ${jasAt + 1}/${sum.items.size}", it.title, it.summary + if (it.kind == "approval") "\n\n승인은 JASYNQ 앱의 승인센터에서 합니다." else "",
                            "쓸기: 앞뒤 · 톡: 목록 · 뒤로", hot = it.urgent, flow = true, key = "JASOPEN$jasAt") }
                    else -> show("JASYNQ · ${Jas.line(sum)}", "", list = sum.items.mapIndexed { i, it -> Face.Item(it.title, Jas.kindName(it.kind), i == jasAt, if (it.urgent) 2 else 0) },
                        foot = Jas.unreadLine(sum).ifEmpty { "쓸기: 옮기기 · 톡: 자세히 · 뒤로" }, hot = jasErr.isNotEmpty(), key = "JAS")
                }
            }
            Stage.CHECK -> show("연결 점검", "", checkRows.take(Lens.LINES + 2).joinToString("\n"), "톡: 다시 점검 · 뒤로: 닫기", hot = checkRows.any { it.startsWith("✗") })
            Stage.MENU -> show(menuTitle, "", list = menu.mapIndexed { i, m -> Face.Item(m.label, m.right(), i == menuAt, m.tone) },
                foot = why.ifEmpty { "쓸기: 옮기기 · 톡: 고르기 · 뒤로" }, hot = why.isNotEmpty(), key = "MENU$menuTitle")
            Stage.CLIP -> show("● 영상 찍는 중 ${Talk.CLIP_SECS - clipLeft}/${Talk.CLIP_SECS}초", why.ifEmpty { "보여 주면서 물어보세요" },
                "예: \"지금 뭐 하는 거야?\" \"이거 어떻게 써?\"\n말이 없으면 무슨 장면인지 알려 줍니다.", "톡: 여기서 끝내고 묻기 · 뒤로: 그만", hot = true, at = Talk.CLIP_SECS - clipLeft - 1, of = 0)
            Stage.EAR -> { val sec = ((System.currentTimeMillis() - earAt) / 1000).toInt().coerceIn(0, Talk.EAR_SECS)
                show("● 듣는 중 $sec/${Talk.EAR_SECS}초", why.ifEmpty { "궁금한 소리를 들려주세요" },
                    "틀어 둔 영상·노래, 안내 방송, 옆 사람 말을 안경 마이크로 듣습니다.\n다 들었으면 톡 하고 물어보세요.", "톡: 다 들음 · 뒤로: 그만", hot = true, at = sec - 1, of = 0) }
            Stage.GUIDE -> { val ps = split(guideText, guideLike()); val at = page.coerceIn(0, ps.size - 1)
                show("설명서 · $guideTitle", "", ps[at], if (at < ps.size - 1) "앞으로 쓸기: 다음 쪽 · 뒤로: 목차" else "톡·뒤로: 목차", flow = true, at = at, of = ps.size, key = "GUIDE$guideTitle$at") }
            Stage.REC -> { val b = box; val total = (b?.seconds ?: 8).coerceIn(3, 15)
                show("● 찍는 중 ${total - recLeft}/${total}초", Lens.clip(b?.why.orEmpty()), "천천히 보여 주며 설명해도 됩니다.\n말도 함께 보냅니다.", "톡: 여기서 끝내고 보내기 · 뒤로: 그만", hot = true, at = total - recLeft - 1, of = 0) }
            Stage.BOX -> {
                val b = box ?: return
                if (b.kind == "video") show("🎬 ${Talk.fromName(b)}의 영상 부탁 · ${b.seconds}초", b.why.ifEmpty { "눈앞을 찍어 주세요" },
                    "보여 줄 것을 바라본 뒤 톡 하세요. 1초마다 한 장씩 찍고, 그동안 하는 말도 함께 보냅니다.", why.ifEmpty { "톡: 찍기 시작 · 뒤로: 넘기기" }, hot = true, flow = true)
                else if (b.kind == "photo") show("📷 ${Talk.fromName(b)}의 사진 부탁", b.why.ifEmpty { "눈앞을 찍어 주세요" },
                    "보여 줄 것을 바라본 뒤 톡 하세요. 한 장 찍어 ${Talk.fromName(b)}에 보냅니다.", why.ifEmpty { "톡: 찍어 보내기 · 뒤로: 넘기기" }, hot = true, flow = true)
                else { val ps = boxPages(); val at = page.coerceIn(0, ps.size - 1)
                    show("✉ ${Talk.fromName(b)}에서 온 글", "", ps[at], if (at < ps.size - 1) "앞으로 쓸기: 다음 · 톡: 확인" else "톡: 확인", hot = true, flow = true, at = at, of = ps.size, key = "BOX${b.id}-$at") }
            }
            Stage.ANSWER -> {
                val ps = pages()
                val at = page.coerceIn(0, ps.size - 1)
                val foot = when {
                    why.isNotEmpty() -> why
                    ps.size > 1 && at < ps.size - 1 -> "앞으로 쓸기: 다음 쪽 · 톡: 또 묻기"
                    following -> "그냥 말하면 이어서 묻습니다"
                    else -> "톡: 또 묻기 · 앞으로 쓸기: 보고 묻기"
                }
                show(head(), "", ps[at], foot, hot = why.isNotEmpty(), lead = heard, flow = true, at = at, of = ps.size, key = "ANSWER$at")
            }
            Stage.ROOMS -> {
                val r = rooms
                if (r == null) { show("방 목록", why, "", "뒤로: 닫기"); return }
                if (r.list.isEmpty()) { show("방 목록", "아직 방이 없습니다", "말을 걸면 첫 방이 생깁니다", "뒤로: 닫기"); return }
                show("방 목록 · ${pick + 1}/${r.list.size}", "", list = r.list.mapIndexed { i, x ->
                    Face.Item((if (x.pinned) "● " else "") + x.title, if (x.id == r.current) "지금 · ${x.n}" else "${x.n}", i == pick)
                }, foot = "쓸기: 고르기 · 톡: 이 방으로 · 뒤로", hot = false)
            }
            Stage.RECENT -> {
                val r = recent
                if (r == null) { show("지난 대화", why, "", "뒤로: 닫기"); return }
                if (r.lines.isEmpty()) { show(r.title.ifEmpty { "지난 대화" }, "아직 나눈 말이 없습니다", "", "뒤로: 닫기"); return }
                val i = recentAt.coerceIn(0, r.lines.size - 1)
                val l = r.lines[i]
                show("${r.title} · ${i + 1}/${r.lines.size}", if (l.me) "나" else "답", l.text, "쓸기: 앞뒤로 · 뒤로: 닫기", flow = true, key = "RECENT$i")
            }
            Stage.READ -> {
                val title = when {
                    why.isNotEmpty() -> why
                    pace.paused -> "멈춤 · 톡 하면 이어서"
                    pace.busy && readLines.isEmpty() -> "읽는 중…"
                    readLines.isEmpty() -> if (readAt == 0L) "글자 쪽을 잠깐 바라보세요" else "보이는 글자가 없습니다"
                    else -> Look.show(readLines[0]).first
                }
                val rest = if (why.isEmpty() && !pace.paused && readLines.isNotEmpty()) readLines else emptyList()
                show("보면서 번역" + (if (pace.busy) " · 읽는 중" else "") + (if (readMs > 0) " · ${"%.1f".format(readMs / 1000.0)}초" else ""), title,
                    if (rest.isEmpty()) "고개를 멈추면 읽습니다. 바뀐 글자만 다시 읽습니다." else "",
                    if (pace.paused) "톡: 이어서 · 뒤로: 닫기" else "톡: 멈춤 · 쓸기: 다시 읽기 · 뒤로",
                    list = rest.drop(1).take(5).map { val (a, b) = Look.show(it); Face.Item(a, b.take(14)) }, key = "READ$readTurn")
            }
            Stage.LIVE -> {
                val ls = liveLines
                if (ls.isEmpty()) show("휴대폰 소리 자막", if (liveOn) "소리를 기다리는 중…" else "휴대폰에서 켜 주세요",
                    if (liveOn) "휴대폰에서 영상을 틀면 몇 초 뒤 여기에 자막이 뜹니다.\n안 뜨면 휴대폰 HUD 커넥터 › 소리 번역 화면을 보세요." else "휴대폰에서:\n1) 이음 웹사이트 › 안경(첫 화면 위 한 줄)\n2) 휴대폰 소리 번역 켜기\n3) HUD 커넥터에서 마이크 허용 → 전체 화면 → 시작\n4) 영상 틀기 (자세히: 메뉴 › 설명서)",
                    "뒤로: 닫기", key = "LIVE")
                else {
                    val last = ls.last()
                    show("휴대폰 소리 자막" + if (liveFresh) " · 듣는 중" else " · 쉬는 중", last.to, last.src,
                        "톡: 지우기 · 뒤로: 닫기", list = ls.dropLast(1).takeLast(3).reversed().map { Face.Item(it.to) }, flow = true, key = "LIVE${last.n}")
                }
            }
            Stage.FAIL -> show("▲ " + room.ifEmpty { "이음" }, why, if (pending != null) "물음: ${pending!!.second}" else "", "톡: ${if (pending != null) "다시 보내기" else "다시"} · 뒤로 쓸기: 메뉴", hot = true, flow = true)
        }
    }
}
