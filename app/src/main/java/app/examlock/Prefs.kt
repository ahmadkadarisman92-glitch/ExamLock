package app.examlock

import android.content.Context

/** Hanya menyimpan alamat terakhir yang diketik siswa. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("examlock", Context.MODE_PRIVATE)
    /** true selama ujian berjalan; hanya dihapus saat keluar resmi. Mencegah "tutup lalu buka lagi". */
    var sessionOpen: Boolean
        get() = sp.getBoolean("sessionOpen", false)
        set(v) { sp.edit().putBoolean("sessionOpen", v).commit() }

    var lastUrl: String
        get() = sp.getString("lastUrl", "") ?: ""
        set(v) = sp.edit().putString("lastUrl", v).apply()
}
