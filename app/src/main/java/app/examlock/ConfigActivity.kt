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
    private lateinit var reqText: TextView
    private lateinit var btnPerm: Button
    private var gateActive = false          // pengguna sedang melengkapi izin wajib
    private var awaitingSettings = false    // sedang di layar Pengaturan sistem
    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            refreshStatus()
            val permanentlyDenied = result.filter { !it.value }.keys.any { !shouldShowRequestPermissionRationale(it) }
            if (gateActive && permanentlyDenied) {
                // Ditolak permanen: izin hanya bisa diaktifkan manual di Pengaturan aplikasi
                android.widget.Toast.makeText(
                    this, "Aktifkan izin yang diperlukan di Pengaturan: Izin / Permissions.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                awaitingSettings = true
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")
                    )
                )
            } else if (gateActive && Requirements.missing(this).isNotEmpty()) {
                showRequirements()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_config)
        prefs = Prefs(this)

        urlLayout = findViewById(R.id.urlLayout)
        urlInput = findViewById(R.id.urlInput)
        infoText = findViewById(R.id.infoText)
        wifiText = findViewById(R.id.wifiText)
        reqText = findViewById(R.id.reqText)
        btnPerm = findViewById(R.id.btnPerm)
        btnPerm.setOnClickListener { showRequirements() }
        val camText = findViewById<TextView>(R.id.camText)
        if (ExamConfig.CAMERA_ENABLED) {
            camText.text = "Kamera depan aktif selama ujian dan terlihat di pojok layar. Foto diambil berkala dan saat " +
                "pelanggaran, disimpan di perangkat ini (Galeri > ExamLock)."
        } else {
            camText.visibility = android.view.View.GONE
        }
        val needed = Requirements.missingRuntime(this)
        if (needed.isNotEmpty()) permLauncher.launch(needed.toTypedArray())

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
        refreshStatus()
        if (awaitingSettings) {
            awaitingSettings = false
            if (gateActive) showRequirements()
        }
        if (prefs.sessionOpen) {
            infoText.text = "Sesi ujian sebelumnya belum diakhiri. Kode pengawas diperlukan untuk memulai lagi."
            infoText.setTextColor(0xFFB71C1C.toInt())
        }
    }

    private fun refreshStatus() {
        refreshWifi()
        val items = Requirements.items(this)
        val allOk = items.all { it.ok }
        reqText.text = "Izin wajib:\n" + items.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name }
        reqText.setTextColor(if (allOk) 0xFF2E7D32.toInt() else 0xFFB71C1C.toInt())
        reqText.visibility = if (ExamConfig.REQUIRE_PERMISSIONS) android.view.View.VISIBLE else android.view.View.GONE
        btnPerm.visibility =
            if (ExamConfig.REQUIRE_PERMISSIONS && !allOk) android.view.View.VISIBLE else android.view.View.GONE
    }

    /** Dialog daftar izin yang belum lengkap; ujian tidak bisa dimulai sebelum semuanya diberikan. */
    private fun showRequirements() {
        val miss = Requirements.missing(this)
        if (miss.isEmpty()) {
            gateActive = false
            refreshStatus()
            android.widget.Toast.makeText(this, "Semua izin lengkap. Ketuk Mulai Ujian.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        gateActive = true
        AlertDialog.Builder(this)
            .setTitle("Izin wajib belum lengkap")
            .setMessage(
                "Ujian TIDAK dapat dimulai sebelum semua izin berikut diberikan:\n\n" +
                    miss.joinToString("\n") { "✗ ${it.name}" } +
                    "\n\nKetuk \"Berikan izin\", lalu setujui pada layar yang muncul."
            )
            .setCancelable(false)
            .setPositiveButton("Berikan izin") { _, _ -> requestNext() }
            .setNegativeButton("Batal") { _, _ -> gateActive = false }
            .show()
    }

    private fun requestNext() {
        val runtime = Requirements.missingRuntime(this)
        when {
            runtime.isNotEmpty() -> permLauncher.launch(runtime.toTypedArray())
            ExamConfig.BRING_BACK_ENABLED && !android.provider.Settings.canDrawOverlays(this) -> {
                awaitingSettings = true
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:$packageName")
                    )
                )
            }
            !Requirements.locationServiceOn(this) -> {
                awaitingSettings = true
                startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            else -> showRequirements()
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

        if (ExamConfig.REQUIRE_PERMISSIONS && Requirements.missing(this).isNotEmpty()) {
            showRequirements()
            return
        }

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
