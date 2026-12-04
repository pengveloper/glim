package com.glim.web

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.concurrent.thread

/**
 * 받아 둔 문서 하나를 열어 읽기 엔진이 쓸 글감으로 바꿉니다.
 *
 * 세 가지를 엽니다:
 *
 *   PDF   쪽마다 글자를 뽑아 [Paper.fromPages] 로 되흘립니다. 그림으로만 된 PDF 는
 *         뽑을 글자가 없어 그렇다고 알려 줍니다
 *   HTML  웹에서 쪽을 받을 때와 똑같이 WebView 에 올려 [Page] 가 본문을 고릅니다.
 *         받아 둔 쪽이든 인터넷의 쪽이든 읽히는 모양이 같아야 하므로 길을 나누지 않습니다
 *   글     `.txt` · `.md` 는 그대로 읽어 되흘립니다
 *
 * 다른 앱이 건네준 문서(`content://`)는 먼저 앱 안쪽으로 한 벌 옮깁니다. 건네받은 권한은
 * 금방 풀리는데 PDF 는 읽는 데 시간이 걸려, 읽는 중에 문이 닫히면 반쪽만 열립니다.
 */
object Open {

    /** 열 수 있는 문서 한 벌. [file] 은 앱이 직접 읽을 수 있는 자리에 있습니다. */
    data class Src(val name: String, val kind: Files.Kind, val file: File)

    interface Watcher {
        fun got(doc: Reader.Doc)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun failed(reason: String)
    }

    private val ui = Handler(Looper.getMainLooper())
    private var fonts = false

    /** PDFBox 는 글꼴 자료를 한 번 풀어 두어야 합니다. 두 번 불러도 괜찮습니다. */
    private fun ready(ctx: Context) {
        if (fonts) return
        try { PDFBoxResourceLoader.init(ctx.applicationContext); fonts = true } catch (e: Throwable) {}
    }

    // ---- 문서 찾기 ----

    /** 안경 안의 경로로 엽니다. */
    fun of(path: String): Src? {
        val f = File(path)
        if (!f.isFile || !f.canRead()) return null
        val k = Files.kindOf(f.name) ?: return null
        return Src(f.name, k, f)
    }

    /**
     * 다른 앱이 건네준 문서를 엽니다. 이름과 종류를 물어본 뒤 앱 안쪽으로 한 벌 옮깁니다.
     * 옮긴 벌은 [clean] 이 치웁니다.
     */
    fun of(ctx: Context, uri: Uri): Src? {
        if (uri.scheme == "file") return uri.path?.let { of(it) }
        val cr = ctx.contentResolver
        var name = ""
        try {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) name = c.getString(0).orEmpty()
            }
        } catch (e: Exception) {}
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        val mime = try { cr.getType(uri) } catch (e: Exception) { null }
        val kind = Files.kindOf(name, mime) ?: return null
        if (name.isBlank()) name = "문서." + when (kind) {
            Files.Kind.PDF -> "pdf"; Files.Kind.HTML -> "html"; Files.Kind.TEXT -> "txt"
        }

        val dir = File(ctx.cacheDir, "open").apply { mkdirs() }
        val out = File(dir, safe(name))
        return try {
            cr.openInputStream(uri)?.use { into -> out.outputStream().use { into.copyTo(it) } }
                ?: return null
            if (out.length() == 0L) null else Src(name, kind, out)
        } catch (e: Exception) {
            null
        }
    }

    /** 옮겨 둔 벌을 치웁니다. 앱을 켤 때 한 번 부릅니다. */
    fun clean(ctx: Context) {
        try { File(ctx.cacheDir, "open").listFiles()?.forEach { it.delete() } } catch (e: Exception) {}
    }

    /** 파일 이름에서 경로가 될 만한 글자를 뺍니다. */
    internal fun safe(name: String): String {
        val s = name.map { if (it == '/' || it == '\\' || it == '\u0000') '_' else it }.joinToString("")
        return if (s.length <= 80) s else s.takeLast(80)
    }

    // ---- 열기 ----

    /**
     * 엽니다. PDF 와 글은 딴 가닥에서 읽고, HTML 은 [Page] 에 넘깁니다.
     * 답은 늘 주 가닥에서 돌려줍니다.
     */
    fun open(ctx: Context, src: Src, page: Page, w: Watcher) {
        if (src.kind == Files.Kind.HTML) {
            page.load(Uri.fromFile(src.file).toString(), object : Page.Watcher {
                override fun got(doc: Reader.Doc) {
                    w.got(doc.copy(
                        title = doc.title.ifBlank { Paper.titleOf(src.name) },
                        site = src.name,
                    ))
                }
                override fun failed(reason: String) = w.failed(reason)
            })
            return
        }

        thread(name = "glim-open") {
            val doc = try {
                when (src.kind) {
                    Files.Kind.PDF -> {
                        ready(ctx)
                        val pages = pdf(src.file)
                        if (pages.isEmpty() || pages.all { it.isBlank() }) {
                            ui.post { w.failed("이 PDF 에는 뽑을 글자가 없습니다. 그림으로만 된 쪽인 듯합니다") }
                            return@thread
                        }
                        Paper.fromPages(pages, Paper.titleOf(src.name), src.file.path)
                    }
                    Files.Kind.TEXT ->
                        Paper.fromText(text(src.file), Paper.titleOf(src.name), src.file.path)
                    Files.Kind.HTML -> return@thread   // 위에서 처리했습니다
                }
            } catch (e: OutOfMemoryError) {
                ui.post { w.failed("문서가 너무 큽니다") }; return@thread
            } catch (e: Throwable) {
                ui.post { w.failed(why(e)) }; return@thread
            }

            val filled = doc.copy(site = src.name)
            ui.post {
                if (filled.blocks.isEmpty()) w.failed("이 문서에서 읽을 글을 찾지 못했습니다")
                else w.got(filled)
            }
        }
    }

    /** 쪽마다 따로 뽑습니다. 쪽 경계를 알아야 머리글·꼬리글을 가려낼 수 있습니다. */
    private fun pdf(file: File): List<String> {
        val doc = PDDocument.load(file)
        try {
            val n = doc.numberOfPages
            if (n <= 0) return emptyList()
            val out = ArrayList<String>(n)
            val strip = PDFTextStripper().apply {
                sortByPosition = true
                lineSeparator = "\n"
                paragraphStart = ""
            }
            for (i in 1..n) {
                strip.startPage = i
                strip.endPage = i
                // 쪽 하나가 깨져도 나머지는 읽습니다. 긴 문서에서 한 쪽 때문에
                // 전부 못 읽는 것이 가장 나쁩니다.
                out.add(try { strip.getText(doc) } catch (e: Exception) { "" })
            }
            return out
        } finally {
            try { doc.close() } catch (e: Exception) {}
        }
    }

    /**
     * 글 파일을 읽습니다. UTF-8 로 읽어 보고 깨지면 CP949 로 다시 읽습니다.
     * 예전에 윈도에서 만든 한국어 글이 아직 CP949 입니다.
     */
    internal fun text(file: File): String {
        val bytes = file.readBytes()
        strict(bytes, Charsets.UTF_8)?.let { return bom(it) }
        strict(bytes, Charset.forName("windows-949"))?.let { return bom(it) }
        return bom(String(bytes, Charsets.UTF_8))
    }

    private fun strict(bytes: ByteArray, cs: Charset): String? = try {
        cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: Exception) {
        null
    }

    private fun bom(s: String) = if (s.startsWith('﻿')) s.substring(1) else s

    private fun why(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("password", true) || m.contains("encrypt", true) ->
                "잠긴 PDF 입니다. 잠금을 풀어 다시 넣으세요"
            e is java.io.FileNotFoundException -> "문서를 찾지 못했습니다"
            else -> "문서를 열지 못했습니다"
        }
    }
}
