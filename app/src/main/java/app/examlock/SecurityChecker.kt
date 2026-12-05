package app.examlock

import android.content.Context
import android.os.Build
import android.os.Debug
import android.provider.Settings
import java.io.File

/**
 * Pemeriksaan sisi-klien. Ini deteksi dasar (bisa dikelabui di perangkat root),
 * bukan pengganti verifikasi sisi-server / Play Integrity.
 */
object SecurityChecker {
    class Result(val blockers: List<String>, val warnings: List<String>)

    fun assess(c: Context): Result {
        val blockers = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (Debug.isDebuggerConnected()) blockers += "Debugger terdeteksi"
        if (hasSuBinary()) blockers += "Perangkat terindikasi root"

        if (Settings.Global.getInt(c.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1)
            warnings += "USB debugging aktif"
        if (Settings.Global.getInt(c.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1)
            warnings += "Opsi pengembang aktif"
        if (Build.TAGS?.contains("test-keys") == true) warnings += "Build ROM test-keys"
        if (isEmulator()) warnings += "Berjalan di emulator"
        return Result(blockers, warnings)
    }

    private fun hasSuBinary(): Boolean = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
        "/system/app/Superuser.apk", "/data/local/xbin/su", "/data/local/bin/su"
    ).any { File(it).exists() }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.startsWith("generic") || Build.FINGERPRINT.contains("emulator") ||
            Build.MODEL.contains("Emulator") || Build.MODEL.contains("Android SDK built for") ||
            Build.MANUFACTURER.contains("Genymotion") || Build.HARDWARE.contains("goldfish") ||
            Build.HARDWARE.contains("ranchu")
}
