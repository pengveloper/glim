package com.glim.web

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * 안경 안에서 읽을 수 있는 문서를 긁어모읍니다.
 *
 * 폴더를 타고 들어가게 하지 않습니다. 시야 25도에 서른여섯 칸인 렌즈에서 경로를 짚어
 * 들어가는 것은 할 만한 일이 아닙니다. 문서가 놓일 만한 자리 몇 곳만 보고, 거기서 찾은
 * 것을 최근 것부터 한 줄에 하나씩 늘어놓습니다([Files]).
 *
 * 보는 자리:
 *
 *   앱 자리   `Android/data/com.glim.web/files/문서` — 권한이 필요 없습니다.
 *             Hi Rokid 로 넣든 안경 조작으로 올리든 여기에 두면 늘 보입니다
 *   받은 자리 `Download` · `Documents` — 안드로이드 12 까지는 읽기 권한으로 보입니다
 *
 * 권한이 없으면 앱 자리만 봅니다. 그래도 다른 앱이 건네주는 문서는 그대로 열립니다.
 */
object Shelf {

    /** 앱 자리의 폴더 이름. 사람이 보고 알 수 있게 한글로 둡니다. */
    const val MINE = "문서"

    /** 한 자리에서 들어가 볼 깊이. 받은 폴더 밑에 한 겹 정도는 흔합니다. */
    private const val DEEP = 2

    /** 한 번에 훑어볼 파일 수의 한계. 받은 폴더에 수천 개가 쌓여 있어도 멈추지 않게 합니다. */
    private const val LOOK = 4000

    /** 앱 자리. 권한 없이 쓰며, 없으면 만듭니다. */
    fun mine(ctx: Context): File? {
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val d = File(base, MINE)
        if (!d.isDirectory) d.mkdirs()
        return if (d.isDirectory) d else null
    }

    /** 볼 자리들. 앞에 있는 것이 먼저 긁힙니다. */
    private fun spots(ctx: Context, granted: Boolean): List<File> {
        val out = ArrayList<File>(4)
        mine(ctx)?.let { out.add(it) }
        ctx.getExternalFilesDir(null)?.let { out.add(it) }
        if (granted) {
            for (name in listOf(Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DOCUMENTS)) {
                @Suppress("DEPRECATION")
                val d = Environment.getExternalStoragePublicDirectory(name)
                if (d != null && d.isDirectory) out.add(d)
            }
        }
        return out
    }

    /** 긁어서 줄 세운 목록. 딴 가닥에서 부르세요. 디스크를 읽습니다. */
    fun scan(ctx: Context, granted: Boolean): List<Files.Item> {
        val found = ArrayList<Files.Item>(64)
        var seen = 0
        for (spot in spots(ctx, granted)) {
            seen += walk(spot, 0, found, LOOK - seen)
            if (seen >= LOOK) break
        }
        return Files.tidy(found)
    }

    /** @return 들여다본 파일 수. */
    private fun walk(dir: File, depth: Int, out: MutableList<Files.Item>, budget: Int): Int {
        if (budget <= 0 || depth > DEEP) return 0
        val kids = try { dir.listFiles() } catch (e: Exception) { null } ?: return 0
        var seen = 0
        for (f in kids) {
            if (seen >= budget) break
            if (f.isDirectory) {
                if (f.name.startsWith('.')) continue
                seen += walk(f, depth + 1, out, budget - seen)
                continue
            }
            seen++
            val kind = Files.kindOf(f.name) ?: continue
            out.add(Files.Item(f.name, f.path, kind, f.length(), f.lastModified()))
        }
        return seen
    }
}
