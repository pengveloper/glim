package com.glim.ask

/**
 * 보고 묻기의 흐름. 화면과 떼어 놓아서 단위 시험으로 순서를 다 밟아 볼 수 있습니다.
 *
 *   설정 없음 ──QR──▶ 대기 ──탭──▶ 찍음 ──탭──▶ 듣는 중 ──말 끝──▶ 받는 중 ──끝──▶ 답
 *                      ▲                 │                                   │
 *                      └── 뒤로 쓸기 ────┴──────── 뒤로 쓸기 ─────────────────┘
 *
 * 답에서 탭하면 같은 사진을 그대로 두고 다시 듣습니다(이어 묻기). 사진을 다시 찍지 않습니다.
 */
object Flow {

    enum class Stage { NEED_SETUP, IDLE, SHOT, LISTEN, STREAM, DONE, FAILED, BUSY }

    enum class Act { TAP, DTAP, HOLD, SWIPE_F, SWIPE_B }

    data class State(
        val stage: Stage = Stage.NEED_SETUP,
        /** 지금 들고 있는 사진. 보낸 뒤에도 이어 묻기 때문에 남겨 둡니다. */
        val hasShot: Boolean = false,
        /** 이번 사진으로 몇 번째 질문인지. 1부터. */
        val turn: Int = 0,
        val question: String = "",
        val answer: String = "",
        val reason: String = "",
        val conf: Setup.Conf? = null,
    ) {
        /** 이 화면에서 받는 조작. 화면 아래 안내와 시험이 같은 곳을 봅니다. */
        fun accepts(): Set<Act> = when (stage) {
            Stage.NEED_SETUP -> setOf(Act.HOLD)                       // 길게: 입력 배우기
            Stage.IDLE -> setOf(Act.TAP, Act.HOLD)
            Stage.SHOT -> setOf(Act.TAP, Act.SWIPE_B)
            Stage.LISTEN -> setOf(Act.TAP, Act.SWIPE_B)
            Stage.STREAM -> setOf(Act.SWIPE_B)
            Stage.DONE -> setOf(Act.TAP, Act.SWIPE_B)
            Stage.FAILED -> setOf(Act.TAP, Act.SWIPE_B)
            Stage.BUSY -> emptySet()
        }
    }

    /** 화면 바깥(카메라·마이크·네트워크)에 시킬 일. 액티비티가 받아 실제로 실행합니다. */
    sealed interface Do {
        data object Nothing : Do
        data object Capture : Do
        data object Listen : Do
        data object Send : Do
        data object DropShot : Do
        data object LearnInput : Do
        data object Cancel : Do
    }

    data class Step(val state: State, val todo: Do)

    // ---- 사람이 만지는 것 ----

    fun act(s: State, a: Act): Step = when (s.stage) {
        Stage.NEED_SETUP -> when (a) {
            Act.HOLD -> Step(s, Do.LearnInput)
            else -> Step(s, Do.Nothing)
        }
        Stage.IDLE -> when (a) {
            Act.TAP -> Step(s.copy(stage = Stage.BUSY), Do.Capture)
            Act.HOLD -> Step(s, Do.LearnInput)
            else -> Step(s, Do.Nothing)
        }
        Stage.SHOT -> when (a) {
            Act.TAP -> Step(s.copy(stage = Stage.LISTEN, question = ""), Do.Listen)
            Act.SWIPE_B -> Step(State(stage = Stage.IDLE, conf = s.conf), Do.DropShot)
            else -> Step(s, Do.Nothing)
        }
        Stage.LISTEN -> when (a) {
            Act.TAP -> Step(s.copy(stage = Stage.BUSY), Do.Send)   // 다 말했으니 바로 보내기
            Act.SWIPE_B -> Step(s.copy(stage = Stage.SHOT, question = ""), Do.Cancel)
            else -> Step(s, Do.Nothing)
        }
        Stage.STREAM -> when (a) {
            Act.SWIPE_B -> Step(s.copy(stage = Stage.SHOT, answer = ""), Do.Cancel)
            else -> Step(s, Do.Nothing)
        }
        Stage.DONE, Stage.FAILED -> when (a) {
            Act.TAP -> Step(s.copy(stage = Stage.LISTEN, question = "", answer = "", reason = ""), Do.Listen)
            Act.SWIPE_B -> Step(State(stage = Stage.IDLE, conf = s.conf), Do.DropShot)
            else -> Step(s, Do.Nothing)
        }
        Stage.BUSY -> Step(s, Do.Nothing)
    }

    // ---- 바깥에서 들어오는 것 ----

    fun onConf(s: State, c: Setup.Conf): State =
        s.copy(stage = if (s.stage == Stage.NEED_SETUP) Stage.IDLE else s.stage, conf = c)

    fun onShot(s: State): State = s.copy(stage = Stage.SHOT, hasShot = true, turn = 0, answer = "", reason = "")

    /** 말하는 중간 결과. 아직 보내지 않습니다. */
    fun onHearing(s: State, partial: String): State =
        if (s.stage == Stage.LISTEN) s.copy(question = partial) else s

    /** 말이 끝났습니다. 비어 있으면 기본 질문으로 갑니다. */
    fun onHeard(s: State, text: String, fallback: String): Step {
        if (s.stage != Stage.LISTEN) return Step(s, Do.Nothing)
        val q = text.trim().ifEmpty { fallback }
        return Step(s.copy(stage = Stage.BUSY, question = q), Do.Send)
    }

    fun onSending(s: State): State = s.copy(stage = Stage.STREAM, answer = "", turn = s.turn + 1)

    fun onPiece(s: State, whole: String): State =
        if (s.stage == Stage.STREAM) s.copy(answer = whole) else s

    fun onFinished(s: State, whole: String): State =
        if (whole.isBlank()) s.copy(stage = Stage.FAILED, reason = "모델이 빈 답을 냈습니다")
        else s.copy(stage = Stage.DONE, answer = whole)

    fun onFailed(s: State, reason: String): State = s.copy(stage = Stage.FAILED, reason = reason)

    /** 카메라가 안 되면 사진 없이 설 자리가 없으므로 대기로 돌아갑니다. */
    fun onShotFailed(s: State, reason: String): State =
        State(stage = Stage.FAILED, conf = s.conf, hasShot = false, reason = reason)
}
