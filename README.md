# ExamLock — Browser Ujian Aman (rewrite dari "Exam Browser ZYACBT")

Proyek Android Studio (Kotlin). Kompatibel dengan server **ZAYCBT**: alur sama
(input IP/domain → WebView), dan akhiran User-Agent ` ZYACBT` dipertahankan.

## Cara build
1. Buka folder ini di **Android Studio (Koala atau lebih baru)** → tunggu Gradle sync
   (wrapper jar dibuat otomatis oleh Android Studio).
2. `Build > Generate Signed App Bundle / APK` dengan keystore **Anda sendiri**.
3. Penting: jangan memakai ulang `DEMO` certificate dari APK lama.

## Fitur keamanan
| Fitur | Cara kerja |
|---|---|
| Anti screenshot / rekam layar | `FLAG_SECURE` (juga menyembunyikan preview Recent Apps) |
| Kunci aplikasi | `startLockTask()` (screen pinning); kiosk penuh bila Device Owner |
| Anti overlay / tapjacking | `setHideOverlayWindows` (Android 12+), `filterTouchesWhenObscured` |
| Anti split-screen / PiP | `resizeableActivity=false` + deteksi mode jendela |
| Deteksi keluar aplikasi | `onPause`, kehilangan fokus jendela (notifikasi, dsb.) → peringatan → **kunci layar** setelah N pelanggaran (default 3) |
| Kunci / keluar | Kunci sementara otomatis berakhir; keluar hanya dari halaman login |
| Navigasi terkunci | Hanya host server ujian (+ host tambahan opsional); skema lain diblokir |
| Anti salin | Seleksi teks & menu klik-lama dimatikan; clipboard dibersihkan |
| Hapus jejak | Cookie, cache, storage, history, clipboard dibersihkan saat selesai |
| WebView hardening | akses file dimatikan, debugging WebView mati, SSL error ditolak, popup/unduhan/kamera/mikrofon diblokir |
| Deteksi perangkat | Root & debugger = ujian ditolak; ADB / opsi pengembang / emulator = dicatat |

## Kode pengawas yang berganti-ganti (TOTP)
Pengawas memakai **kode 6 digit yang berubah tiap 30 detik** untuk membuka kunci lebih cepat
atau mengeluarkan siswa dari ujian. Siswa tidak bisa menebaknya karena tidak ada daftar PIN tetap.

1. Ganti `TOTP_SECRET` di `ExamConfig.kt` dengan rahasia Anda sendiri (A-Z dan 2-7, min. 16 karakter).
2. Pengawas melihat kodenya lewat **salah satu**:
   - Aplikasi **Google Authenticator / Microsoft Authenticator**: Tambah akun > *Masukkan kunci setelan* > isi rahasia, jenis *berbasis waktu*.
   - File **kode-pengawas.html** (buka di HP/laptop pengawas, masukkan rahasia sekali). Bisa offline.
3. Build ulang APK setiap rahasia diganti.

Semua pengaturan lain juga di `ExamConfig.kt` (alamat server, host tambahan, batas pelanggaran, lama kunci, kata kunci halaman login).

- Pelanggaran -> peringatan -> **kunci sementara** (60 dtk, lalu 120, 180, ...), soal disembunyikan.
- Kode pengawas membuka kunci seketika.
- **Wajib tersemat** (`REQUIRE_PINNING = true`): soal baru dimuat setelah layar tersemat; sebelum itu layar "Sematkan layar dulu" tampil (tombol Back = batal).
- **Izin wajib** (`REQUIRE_PERMISSIONS`): kamera, lokasi (+ layanan lokasi menyala), dan "tampil di atas aplikasi lain". Selama belum lengkap, *Mulai Ujian* menampilkan daftar izin yang kurang dan memandu satu per satu; ujian tidak dimulai.
- **Tahan "tutup lalu buka lagi"**: status sesi disimpan (`sessionOpen`). Jika aplikasi ditutup paksa di tengah ujian, saat dibuka lagi siswa tidak bisa mulai tanpa **kode pengawas**; bila prosesnya masih hidup, layar langsung terkunci minta kode. Status hanya dihapus saat keluar resmi.
- **Lapisan cadangan** (`BRING_BACK_ENABLED`): bila aplikasi ditinggalkan (Home / tombol terbang / aplikasi lain), ditarik kembali ke depan tiap 0,1 dtk. Butuh izin "Tampil di atas aplikasi lain" (diminta sekali, boleh dilewati) dan jendela transparan 1x1 piksel.
- **Kamera depan** (`CAMERA_ENABLED`): pratinjau selalu terlihat di pojok kanan-bawah; foto tiap `CAMERA_INTERVAL_SEC` detik, saat pelanggaran, dan saat penyematan dilepas. Disimpan di perangkat: Galeri > Pictures/ExamLock (Android 9 ke bawah: Android/data/app.examlock/files/Pictures/ExamLock). Tidak dikirim ke mana pun. Beri tahu siswa/orang tua dan ikuti kebijakan sekolah soal data foto siswa.
- **Alarm keras** (`ALARM_ON_UNPIN`): saat penyematan dilepas, sirene lewat aliran ALARM, volume dipaksa maksimum tiap 300 ms, berbunyi sampai kode pengawas dimasukkan. Tidak terdengar bila mode Jangan Ganggu senyap total atau suara dialihkan ke headset.
- **Nama Wi-Fi** tampil di layar awal dan sebagai label kecil di pojok kiri-bawah layar ujian (butuh izin lokasi dari Android hanya untuk membaca nama Wi-Fi).
- **Penyematan dilepas** (mis. tahan Kembali + Recent): dalam ~0,2 detik layar ujian ditutup dan hanya **kode pengawas** yang membukanya; setelah benar, aplikasi meminta sematan ulang (harus aktif dalam 15 dtk, kalau tidak terkunci lagi).
- Keluar dari halaman soal wajib kode pengawas; dari halaman login atau "server tidak terjangkau" cukup konfirmasi.

## Kiosk penuh (opsional, sangat disarankan untuk perangkat sekolah)
Tanpa Device Owner, Android akan menampilkan dialog konfirmasi screen pinning,
dan siswa yang tahu caranya bisa melepasnya (tahan Back+Recent). Pada perangkat
yang baru di-reset (belum ada akun Google):

    adb shell dpm set-device-owner app.examlock/.ExamAdminReceiver

Setelah itu pinning berjalan tanpa dialog, tombol Home/Recent/notifikasi mati.

## Batasan yang jujur
- Belum dikompilasi/diuji di perangkat nyata oleh pembuatnya (lingkungan tanpa Android SDK). Lakukan uji coba di beberapa HP sebelum dipakai ujian sungguhan.
- Semua deteksi sisi-klien bisa dilewati pada perangkat root/ROM modifikasi. Untuk jaminan lebih kuat tambahkan verifikasi sisi-server (mis. Play Integrity).
- Upload file/kamera dari halaman ujian tidak didukung (sengaja diblokir).
