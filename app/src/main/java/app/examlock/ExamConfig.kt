package app.examlock

/**
 * SATU-SATUNYA tempat pengaturan. Ubah di sini lalu build ulang APK.
 */
object ExamConfig {
    /** Alamat server ujian. Kosong = siswa mengetik sendiri. Contoh: "192.168.1.10" */
    const val SERVER_URL = ""

    /** Host lain yang boleh dibuka (selain server ujian). Contoh: listOf("fonts.googleapis.com") */
    val EXTRA_HOSTS: List<String> = emptyList()

    /**
     * Rahasia untuk kode pengawas 6 digit yang berganti tiap 30 detik.
     * GANTI dengan rahasia Anda sendiri (huruf A-Z dan angka 2-7, minimal 16 karakter),
     * lalu masukkan rahasia yang sama ke aplikasi Authenticator / halaman kode-pengawas.html.
     */
    const val TOTP_SECRET = "H7DZV5N42D5CNWK3"

    /** true = ujian TIDAK berjalan sebelum layar tersemat (screen pinning aktif). */
    const val REQUIRE_PINNING = true

    /** Kamera depan aktif selama ujian (pratinjau terlihat siswa di pojok layar). */
    const val CAMERA_ENABLED = true

    /** Jarak foto berkala (detik). Foto juga diambil saat pelanggaran dan saat penyematan dilepas. */
    const val CAMERA_INTERVAL_SEC = 60

    /** Bunyikan alarm keras saat penyematan dilepas, sampai kode pengawas dimasukkan. */
    const val ALARM_ON_UNPIN = true

    /**
     * Lapisan cadangan: bila aplikasi ditinggalkan (Home / tombol terbang / aplikasi lain) saat ujian,
     * aplikasi menarik dirinya kembali ke depan tiap 0,1 detik. Butuh izin "Tampil di atas aplikasi lain".
     */
    const val BRING_BACK_ENABLED = true

    /**
     * true = ujian TIDAK bisa dimulai sebelum semua izin wajib diberikan
     * (kamera, lokasi + layanan lokasi menyala, tampil di atas aplikasi lain).
     */
    const val REQUIRE_PERMISSIONS = true

    /** Jumlah pelanggaran sebelum layar dikunci sementara. */
    const val MAX_VIOLATIONS = 3

    /** Lama kunci pertama (detik). Kunci berikutnya makin lama: 1x, 2x, 3x ... */
    const val LOCK_SECONDS = 60

    /** Jika judul halaman memuat kata ini, siswa boleh keluar (halaman login / sudah logout). */
    const val EXIT_KEYWORD = "SELAMAT DATANG"
}
