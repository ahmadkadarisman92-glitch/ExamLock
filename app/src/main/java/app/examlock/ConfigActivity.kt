package app.examlock

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class ConfigActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var urlLayout: TextInputLayout
    private lateinit var urlInput: TextInputEditText
    private lateinit var infoText: TextView
    private lateinit var wifiText: TextView
    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshWifi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_config)
        prefs = Prefs(this)

        urlLayout = findViewById(R.id.urlLayout)
        urlInput = findViewById(R.id.urlInput)
        infoText = findViewById(R.id.infoText)
        wifiText = findViewById(R.id.wifiText)
        val camText = findViewById<TextView>(R.id.camText)
        if (ExamConfig.CAMERA_ENABLED) {
            camText.text = "Kamera depan aktif selama ujian dan terlihat di pojok layar. Foto diambil berkala dan saat " +
                "pelanggaran, disimpan di perangkat ini (Galeri > ExamLock)."
        } else {
            camText.visibility = android.view.View.GONE
        }
        val needed = mutableListOf<String>()
        if (!WifiUtil.hasPermission(this)) needed += android.Manifest.permission.ACCESS_FINE_LOCATION
        if (ExamConfig.CAMERA_ENABLED &&
            checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            needed += android.Manifest.permission.CAMERA
        }
        if (needed.isNotEmpty()) locationPermission.launch(needed.toTypedArray())

        if (ExamConfig.SERVER_URL.isNotBlank()) {
            urlInput.setText(ExamConfig.SERVER_URL)
            urlInput.isEnabled = false
            infoText.text = "Alamat server sudah ditentukan."
        } else {
            urlInput.setText(prefs.lastUrl)
            infoText.text = "Contoh: 192.168.1.10 atau ujian.sekolah.sch.id"
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startExam() }
        urlInput.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO) { startExam(); true } else false
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                AlertDialog.Builder(this@ConfigActivity)
                    .setTitle("Keluar")
                    .setMessage("Yakin keluar dari aplikasi?")
                    .setPositiveButton("Ya") { _, _ -> finishAffinity() }
                    .setNegativeButton("Tidak", null)
                    .show()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        refreshWifi()
        if (prefs.sessionOpen) {
            infoText.text = "Sesi ujian sebelumnya belum diakhiri. Kode pengawas diperlukan untuk memulai lagi."
            infoText.setTextColor(0xFFB71C1C.toInt())
        }
    }

    private fun refreshWifi() {
        var t = "Wi-Fi: ${WifiUtil.currentSsid(this)}"
        if (!WifiUtil.hasPermission(this)) {
            t += "\n(Android mewajibkan izin lokasi hanya untuk membaca nama Wi-Fi; lokasi tidak disimpan atau dikirim.)"
        }
        wifiText.text = t
    }

    private var overlayAsked = false
    private var wrongCodes = 0
    private var codeBlockedUntil = 0L

    private fun startExam() {
        val raw = if (ExamConfig.SERVER_URL.isNotBlank()) ExamConfig.SERVER_URL
                  else urlInput.text?.toString().orEmpty()
        if (raw.isBlank()) { urlLayout.error = "IP address/Domain tidak boleh kosong"; return }
        val url = UrlUtil.normalize(raw)
        if (url == null) { urlLayout.error = "Alamat server tidak valid"; return }
        urlLayout.error = null

        if (!isOnline()) {
            AlertDialog.Builder(this).setTitle("Peringatan").setMessage("Tidak ada koneksi jaringan.")
                .setPositiveButton("Tutup", null).show()
            return
        }
        if (ExamConfig.SERVER_URL.isBlank()) prefs.lastUrl = raw.trim()
        val launch = { checkOverlay { launchExam(url) } }
        if (prefs.sessionOpen) askSupervisor(launch) else launch()
    }

    private fun launchExam(url: String) {
        startActivity(
            Intent(this, ExamActivity::class.java)
                .putExtra(ExamActivity.EXTRA_URL, url)
                .putExtra(ExamActivity.EXTRA_FRESH, true)
        )
    }

    /** Izin "Tampil di atas aplikasi lain" untuk lapisan cadangan pengunci (boleh dilewati). */
    private fun checkOverlay(go: () -> Unit) {
        if (!ExamConfig.BRING_BACK_ENABLED || android.provider.Settings.canDrawOverlays(this) || overlayAsked) {
            go(); return
        }
        overlayAsked = true
        AlertDialog.Builder(this)
            .setTitle("Izin cadangan pengunci")
            .setMessage("Aktifkan \"Tampil di atas aplikasi lain\" untuk ExamLock agar aplikasi bisa kembali ke depan " +
                "bila ditinggalkan saat ujian. Setelah mengaktifkan, kembali ke sini dan ketuk Mulai Ujian lagi.")
            .setPositiveButton("Buka Pengaturan") { _, _ ->
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:$packageName")
                    )
                )
            }
            .setNegativeButton("Lewati") { _, _ -> go() }
            .show()
    }

    /** Sesi sebelumnya tidak diakhiri resmi (aplikasi ditutup paksa): wajib kode pengawas. */
    private fun askSupervisor(onOk: () -> Unit) {
        val input = android.widget.EditText(this).apply {
            hint = "Kode pengawas (6 digit)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        }
        AlertDialog.Builder(this)
            .setTitle("Sesi sebelumnya belum diakhiri")
            .setMessage("Masukkan kode pengawas untuk memulai lagi.")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val now = android.os.SystemClock.elapsedRealtime()
                if (now < codeBlockedUntil) {
                    android.widget.Toast.makeText(this, "Terlalu banyak salah. Tunggu sebentar.", android.widget.Toast.LENGTH_SHORT).show()
                } else if (Totp.verify(ExamConfig.TOTP_SECRET, input.text.toString())) {
                    wrongCodes = 0
                    onOk()
                } else {
                    wrongCodes++
                    if (wrongCodes >= 5) { wrongCodes = 0; codeBlockedUntil = now + 30_000 }
                    android.widget.Toast.makeText(this, "Kode salah", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
