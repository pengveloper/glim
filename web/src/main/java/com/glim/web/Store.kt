package com.glim.web

import android.content.Context
import java.io.File

/**
 * 읽기 대기열을 안경 안에 둡니다. 본문만 글로 적어 두므로 한 편에 몇십 KB 입니다.
 * 파일은 사람이 열어 봐도 읽히는 줄글이고, 모양은 [Queue] 가 정합니다.
 */
class Store(ctx: Context) {

    private val dir = File(ctx.filesDir, "queue").apply { mkdirs() }

    fun save(doc: Reader.Doc, pages: Int): Boolean = try {
        File(dir, Queue.nameOf(doc.url)).writeText(Queue.write(doc), Charsets.UTF_8)
        prune()
        true
    } catch (e: Exception) {
        false
    }

    fun list(): List<Queue.Item> = try {
        (dir.listFiles() ?: emptyArray()).filter { it.isFile && it.name.endsWith(".glim") }
            .mapNotNull { f ->
                val head = try { f.useLines { it.take(3).toList() } } catch (e: Exception) { return@mapNotNull null }
                val url = head.firstOrNull { it.startsWith("#u ") }?.removePrefix("#u ").orEmpty()
                val title = head.firstOrNull { it.startsWith("#t ") }?.removePrefix("#t ").orEmpty()
                if (url.isEmpty()) null else Queue.Item(url, title.ifEmpty { url }, 0, f.lastModified())
            }
            .sortedByDescending { it.at }
    } catch (e: Exception) {
        emptyList()
    }

    fun open(url: String): Reader.Doc? = try {
        val f = File(dir, Queue.nameOf(url))
        if (f.isFile) Queue.read(f.readText(Charsets.UTF_8)) else null
    } catch (e: Exception) {
        null
    }

    fun has(url: String): Boolean = File(dir, Queue.nameOf(url)).isFile

    fun drop(url: String): Boolean = try { File(dir, Queue.nameOf(url)).delete() } catch (e: Exception) { false }

    /** 오래된 것부터 버려 정해진 수 안으로 맞춥니다. */
    private fun prune() {
        val files = (dir.listFiles() ?: return).filter { it.isFile }
        if (files.size <= Queue.MAX) return
        files.sortedBy { it.lastModified() }.take(files.size - Queue.MAX).forEach { it.delete() }
    }
}
