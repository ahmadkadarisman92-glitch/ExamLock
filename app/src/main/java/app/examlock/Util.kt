package app.examlock

import android.content.Context
import android.net.Uri
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object UrlUtil {
    private val ipv4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** Mengubah input siswa menjadi URL valid, atau null bila tidak valid. */
    fun normalize(input: String?): String? {
        var s = input?.trim().orEmpty()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        if (!s.contains("://")) {
            val host = s.substringBefore('/').substringBefore(':')
            val local = host.matches(ipv4) || host == "localhost" || !host.contains('.') ||
                host.endsWith(".local") || host.endsWith(".lan")
            s = (if (local) "http://" else "https://") + s
        }
        val u = try { Uri.parse(s) } catch (e: Exception) { return null }
        val scheme = u.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || u.host.isNullOrBlank()) return null
        return s
    }

    fun host(url: String): String = Uri.parse(url).host?.lowercase().orEmpty()
}

/** Log kejadian/pelanggaran lokal agar pengawas bisa meninjau setelah ujian. */
object ViolationLog {
    private fun file(c: Context) = File(c.filesDir, "exam_log.txt")

    fun add(c: Context, msg: String) {
        try {
            val t = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            file(c).appendText("$t  $msg\n")
        } catch (_: Exception) { }
    }

    fun read(c: Context, maxLines: Int = 60): String {
        val f = file(c)
        if (!f.exists()) return "(log kosong)"
        return f.readLines().takeLast(maxLines).joinToString("\n").ifBlank { "(log kosong)" }
    }

    fun clear(c: Context) { file(c).delete() }
}
