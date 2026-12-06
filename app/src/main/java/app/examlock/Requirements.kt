package app.examlock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings

/** Daftar syarat yang harus terpenuhi sebelum ujian boleh dimulai. */
object Requirements {
    class Item(val name: String, val ok: Boolean)

    fun items(c: Context): List<Item> {
        val list = mutableListOf<Item>()
        if (ExamConfig.CAMERA_ENABLED) list += Item("Izin Kamera", granted(c, Manifest.permission.CAMERA))
        list += Item("Izin Lokasi (untuk nama Wi-Fi)", granted(c, Manifest.permission.ACCESS_FINE_LOCATION))
        list += Item("Layanan Lokasi menyala", locationServiceOn(c))
        if (ExamConfig.BRING_BACK_ENABLED) list += Item("Tampil di atas aplikasi lain", Settings.canDrawOverlays(c))
        return list
    }

    fun missing(c: Context): List<Item> = items(c).filter { !it.ok }

    /** Izin runtime yang belum diberikan (bisa diminta lewat dialog sistem). */
    fun missingRuntime(c: Context): List<String> {
        val l = mutableListOf<String>()
        if (ExamConfig.CAMERA_ENABLED && !granted(c, Manifest.permission.CAMERA)) l += Manifest.permission.CAMERA
        if (!granted(c, Manifest.permission.ACCESS_FINE_LOCATION)) l += Manifest.permission.ACCESS_FINE_LOCATION
        return l
    }

    fun locationServiceOn(c: Context): Boolean {
        return try {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
            else @Suppress("DEPRECATION") (Settings.Secure.getInt(c.contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0)
        } catch (e: Exception) {
            true
        }
    }

    private fun granted(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
}
