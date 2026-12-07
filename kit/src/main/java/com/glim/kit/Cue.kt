package com.glim.kit

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * 짧은 알림음. 화면을 보지 않아도 지금 무슨 일인지 알 수 있게 합니다.
 *
 *   [listen]  듣기 시작 — 올라가는 두 음
 *   [got]     다 들었음 — 내려가는 두 음
 *   [ok]      보냈음·끝났음 — 맑은 한 음
 *   [oops]    안 됨 — 낮은 두 음
 *   [shutter] 찍었음 — 짧은 딸깍
 *
 * 소리 파일 없이 그때그때 만듭니다. [on] 이 꺼져 있으면 아무 소리도 내지 않습니다.
 */
class Cue {

    var on = true
    var volume = 0.35f

    fun listen() = play(tone(659.0, 70) + gap(25) + tone(988.0, 95))
    fun got() = play(tone(988.0, 60) + gap(20) + tone(740.0, 80))
    fun ok() = play(tone(1319.0, 110, decay = 9.0))
    fun oops() = play(tone(392.0, 110) + gap(40) + tone(311.0, 160))
    fun shutter() = play(click())

    /** 소리가 이어지는 시간(밀리초). 알림음이 마이크에 들어가지 않게 듣기를 이만큼 늦출 때 씁니다. */
    val listenMs = 210L

    companion object { const val RATE = 22050 }

    private fun gap(ms: Int) = ShortArray(RATE * ms / 1000)

    /** 부드럽게 들어오고 사라지는 한 음. */
    private fun tone(hz: Double, ms: Int, decay: Double = 3.0): ShortArray {
        val n = RATE * ms / 1000
        val attack = RATE * 6 / 1000
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val env = min(1.0, i.toDouble() / attack) * exp(-decay * i / n)
            val v = sin(2 * PI * hz * t) * 0.8 + sin(4 * PI * hz * t) * 0.12
            (v * env * Short.MAX_VALUE * 0.9).toInt().toShort()
        }
    }

    private fun click(): ShortArray {
        var seed = 7
        val n = RATE * 28 / 1000
        return ShortArray(n) { i ->
            seed = seed * 1103515245 + 12345
            val noise = ((seed shr 16) and 0x7fff) / 16384.0 - 1.0
            val env = exp(-9.0 * i / n)
            ((noise * 0.6 + sin(2 * PI * 2200.0 * i / RATE) * 0.4) * env * Short.MAX_VALUE * 0.8).toInt().toShort()
        }
    }

    private fun play(pcm: ShortArray) {
        if (!on || pcm.isEmpty()) return
        Thread({
            var t: AudioTrack? = null
            try {
                t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                t.write(pcm, 0, pcm.size)
                t.setVolume(volume.coerceIn(0f, 1f))
                t.play()
                Thread.sleep(pcm.size * 1000L / RATE + 60)
            } catch (e: Exception) {
            } finally { try { t?.stop() } catch (e: Exception) {}; try { t?.release() } catch (e: Exception) {} }
        }, "glim-cue").start()
    }
}

