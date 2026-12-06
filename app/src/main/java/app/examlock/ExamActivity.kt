package app.examlock

import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

/**
 * Layar ujian (mode kiosk):
 *  - FLAG_SECURE: blokir screenshot / screen recording / preview Recent Apps
 *  - Screen pinning (startLockTask) + immersive; kiosk penuh bila Device Owner
 *  - Navigasi dikunci ke host server ujian (whitelist)
 *  - Deteksi keluar-aplikasi / kehilangan fokus / split-screen -> peringatan -> kunci dengan PIN
 *  - Keluar hanya dengan PIN pengawas; bersihkan cookie, cache, clipboard saat selesai
 */
class ExamActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_FRESH = "fresh"   // true hanya bila dimulai dari layar awal
        const val PIN_CHECK_MS = 200L      // seberapa cepat pelepasan penyematan terdeteksi
        const val BRING_BACK_MS = 100L     // jarak percobaan menarik aplikasi kembali ke depan
    }

    private lateinit var web: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progress: ProgressBar
    private lateinit var banner: TextView
    private lateinit var lockOverlay: View
    private lateinit var lockInfo: TextView
    private lateinit var lockCode: EditText
    private lateinit var pinOverlay: View
    private lateinit var camPreview: androidx.camera.view.PreviewView
    private var examCamera: ExamCamera? = null
    private var firstShot = true
    private lateinit var wifiChip: TextView

    private val ui = Handler(Looper.getMainLooper())

    private var startUrl = ""
    private var allowedHosts: Set<String> = emptySet()
    private var violations = 0
    private var locked = false
    private var dialogOpen = false
    private var exiting = false
    private var blocked = false
    private var lockCount = 0
    private val prefs by lazy { Prefs(this) }
    private var resumedFlag = false
    private var continuing = false        // dibuka ulang di tengah sesi (bukan dari layar awal)
    private var awaitingPin = false       // menunggu layar tersemat sebelum ujian dimulai
    private var wasPinned = false          // pernah tersemat selama sesi ini
    private var unpinLocked = false        // terkunci karena penyematan dilepas (wajib kode pengawas)
    private var expectPinBy = 0L           // batas waktu menunggu penyematan ulang (elapsedRealtime)
    private var pinGraceUntil = 0L         // abaikan pelanggaran saat dialog sistem penyematan tampil
    private var wrongCodes = 0
    private var codeBlockedUntil = 0L
    private var showingOffline = false
    private var lockTimer: android.os.CountDownTimer? = null
    private var lastViolationAt = 0L

    private val pinWatch = object : Runnable {
        override fun run() {
            checkPinState()
            ui.postDelayed(this, PIN_CHECK_MS)
        }
    }

    /** Lapisan cadangan: selama aplikasi tidak di depan, buka lagi tiap BRING_BACK_MS (0,1 detik). */
    private val bringBack = object : Runnable {
        override fun run() {
            if (resumedFlag || exiting || blocked || awaitingPin || isFinishing) return
            val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (!keyguard.isKeyguardLocked && !dialogOpen && SystemClock.elapsedRealtime() >= pinGraceUntil) {
                try {
                    val i = android.content.Intent(applicationContext, ExamActivity::class.java)
                        .putExtra(EXTRA_URL, startUrl)
                        .addFlags(
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    applicationContext.startActivity(i)
                } catch (_: Exception) { }
            }
            ui.postDelayed(this, BRING_BACK_MS)
        }
    }

    private val camTick = object : Runnable {
        override fun run() {
            if (!awaitingPin && !exiting) {
                examCamera?.snapshot(if (firstShot) "mulai" else "berkala")
                firstShot = false
            }
            ui.postDelayed(this, ExamConfig.CAMERA_INTERVAL_SEC * 1000L)
        }
    }

    private val wifiTick = object : Runnable {
        override fun run() {
            wifiChip.text = "Wi-Fi: ${WifiUtil.currentSsid(this@ExamActivity)}"
            ui.postDelayed(this, 5000)
        }
    }

    private val focusCheck = Runnable {
        if (!hasWindowFocus() && !dialogOpen && !exiting) {
            recordViolation("Jendela kehilangan fokus (notifikasi / aplikasi lain)")
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        if (Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)

        setContentView(R.layout.activity_exam)
        web = findViewById(R.id.web)
        swipe = findViewById(R.id.swipe)
        progress = findViewById(R.id.progress)
        banner = findViewById(R.id.banner)
        lockOverlay = findViewById(R.id.lockOverlay)
        lockInfo = findViewById(R.id.lockInfo)
        lockCode = findViewById(R.id.lockCode)
        pinOverlay = findViewById(R.id.pinOverlay)
        camPreview = findViewById(R.id.camPreview)
        wifiChip = findViewById(R.id.wifiChip)
        findViewById<Button>(R.id.btnPin).setOnClickListener { enterKiosk() }
        findViewById<Button>(R.id.btnPinBack).setOnClickListener { exitExam() }
        findViewById<Button>(R.id.btnUnlock).setOnClickListener { tryUnlock() }
        // Abaikan sentuhan bila ada jendela lain yang menutupi (anti tapjacking)
        findViewById<View>(R.id.root).filterTouchesWhenObscured = true

        val url = UrlUtil.normalize(intent.getStringExtra(EXTRA_URL))
        if (url == null) {
            Toast.makeText(this, "Alamat Server tidak valid", Toast.LENGTH_LONG).show()
            finish(); return
        }
        startUrl = url
        allowedHosts = setOf(UrlUtil.host(url)) + ExamConfig.EXTRA_HOSTS.map { it.lowercase() }

        val check = SecurityChecker.assess(this)
        check.warnings.forEach { ViolationLog.add(this, "INFO: $it") }
        if (check.blockers.isNotEmpty()) {
            blocked = true
            ViolationLog.add(this, "DIBLOKIR: ${check.blockers.joinToString()}")
            AlertDialog.Builder(this)
                .setTitle("Ujian tidak dapat dimulai")
                .setMessage(check.blockers.joinToString("\n") { "• $it" })
                .setCancelable(false)
                .setPositiveButton("OK") { _, _ -> finish() }
                .show()
            return
        }

        val fresh = intent.getBooleanExtra(EXTRA_FRESH, false)
        if (!fresh && !prefs.sessionOpen) { finish(); return }   // sisa intent lama, tidak ada sesi
        if (fresh && ExamConfig.REQUIRE_PERMISSIONS && Requirements.missing(this).isNotEmpty()) {
            Toast.makeText(this, "Izin wajib belum lengkap. Ujian tidak dapat dimulai.", Toast.LENGTH_LONG).show()
            finish(); return
        }
        continuing = !fresh
        if (fresh) prefs.sessionOpen = true
        OverlayAnchor.add(this)

        clearClipboard()
        setupWebView()
        swipe.setColorSchemeColors(getColor(R.color.brand))
        swipe.setOnChildScrollUpCallback { _, _ -> web.scrollY > 0 }
        swipe.setOnRefreshListener { web.reload() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = onBackAttempt()
        })

        ViolationLog.add(this, "Ujian dimulai: $startUrl")
        if (continuing) {
            // Aplikasi dibuka ulang di tengah ujian (mis. ditutup lalu dibuka lagi): wajib kode pengawas
            web.visibility = View.INVISIBLE
            ui.post { onUnpinned("Aplikasi dibuka ulang di tengah ujian") }
        } else if (ExamConfig.REQUIRE_PINNING) {
            awaitingPin = true                       // soal baru dimuat setelah layar tersemat
            web.visibility = View.INVISIBLE
            pinOverlay.visibility = View.VISIBLE
        } else {
            web.loadUrl(startUrl)
        }
        ui.postDelayed(pinWatch, PIN_CHECK_MS)
        ui.post(wifiTick)
        examCamera = ExamCamera(this, camPreview).also { it.start() }
        ui.postDelayed(camTick, 5000)
    }

    override fun onResume() {
        super.onResume()
        resumedFlag = true
        ui.removeCallbacks(bringBack)
        if (blocked) return
        hideSystemBars()
        enterKiosk()
        checkMultiWindow()
    }

    override fun onPause() {
        super.onPause()
        resumedFlag = false
        if (ExamConfig.BRING_BACK_ENABLED && !blocked && !exiting && !awaitingPin && !isFinishing) {
            ui.removeCallbacks(bringBack)
            ui.postDelayed(bringBack, BRING_BACK_MS)
        }
        if (!blocked && !exiting && !dialogOpen && !isFinishing) {
            recordViolation("Aplikasi ditinggalkan (Home / Recent / aplikasi lain)")
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            ui.removeCallbacks(focusCheck)
            hideSystemBars()
        } else if (!exiting && !blocked) {
            ui.postDelayed(focusCheck, 500)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        checkMultiWindow()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        ExamAlarm.stop()
        lockTimer?.cancel()
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- kiosk

    private fun hideSystemBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun enterKiosk() {
        try {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (dpm.isDeviceOwnerApp(packageName)) {
                val admin = ComponentName(this, ExamAdminReceiver::class.java)
                dpm.setLockTaskPackages(admin, arrayOf(packageName))
                if (Build.VERSION.SDK_INT >= 28) {
                    dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
                }
            }
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            if (!unpinLocked && am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) {
                pinGraceUntil = SystemClock.elapsedRealtime() + 8000 // dialog sistem "Sematkan layar" tampil
                startLockTask()
            }
        } catch (_: Exception) { /* perangkat menolak; tetap jalan tanpa pinning */ }
    }

    private fun isPinned(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    }

    /** Dipanggil tiap detik: mendeteksi penyematan dilepas (mis. tahan Kembali + Recent). */
    private fun checkPinState() {
        if (blocked || exiting) return
        if (awaitingPin) {
            if (isPinned()) {
                awaitingPin = false
                wasPinned = true
                pinOverlay.visibility = View.GONE
                web.visibility = View.VISIBLE
                ViolationLog.add(this, "Layar tersemat; ujian dimulai")
                web.loadUrl(startUrl)
            }
            return
        }
        if (unpinLocked) return
        if (isPinned()) {
            wasPinned = true
            expectPinBy = 0L
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (wasPinned) {
            wasPinned = false
            onUnpinned("Penyematan layar dilepas")
        } else if (expectPinBy != 0L && now > expectPinBy) {
            expectPinBy = 0L
            onUnpinned("Penyematan layar belum aktif kembali")
        }
    }

    /** Layar penuh (bukan popup kecil) agar soal tidak terlihat; hanya kode pengawas yang membukanya. */
    private fun onUnpinned(reason: String) {
        ViolationLog.add(this, "PENYEMATAN DILEPAS: $reason")
        examCamera?.snapshot("sematan")
        if (ExamConfig.ALARM_ON_UNPIN) ExamAlarm.start(this)
        unpinLocked = true
        locked = true
        lockTimer?.cancel()
        banner.visibility = View.GONE
        web.visibility = View.INVISIBLE
        lockInfo.text = "$reason.\n\nMasukkan kode pengawas untuk melanjutkan ujian."
        lockCode.text.clear()
        lockOverlay.visibility = View.VISIBLE
    }

    private fun checkMultiWindow() {
        if (blocked) return
        if (isInMultiWindowMode || isInPictureInPictureMode) {
            recordViolation("Mode layar terbagi / Picture-in-Picture")
        }
    }

    // ---------------------------------------------------------------- violations

    private fun recordViolation(reason: String) {
        val now = SystemClock.elapsedRealtime()
        if (locked || exiting || awaitingPin || now < pinGraceUntil || now - lastViolationAt < 2000) return
        lastViolationAt = now
        violations++
        ViolationLog.add(this, "PELANGGARAN $violations: $reason")
        examCamera?.snapshot("pelanggaran")
        val max = ExamConfig.MAX_VIOLATIONS
        if (violations >= max) lockExam(reason) else showBanner("⚠ Peringatan $violations/$max: $reason")
    }

    private fun showBanner(text: String) {
        banner.text = text
        banner.visibility = View.VISIBLE
        ui.removeCallbacks(hideBanner)
        ui.postDelayed(hideBanner, 5000)
    }

    private val hideBanner = Runnable { banner.visibility = View.GONE }

    private fun lockExam(reason: String) {
        locked = true
        lockCount++
        val seconds = ExamConfig.LOCK_SECONDS * lockCount
        web.visibility = View.INVISIBLE // soal disembunyikan selama terkunci
        lockCode.text.clear()
        lockOverlay.visibility = View.VISIBLE
        banner.visibility = View.GONE
        lockTimer?.cancel()
        lockTimer = object : android.os.CountDownTimer(seconds * 1000L, 1000L) {
            override fun onTick(ms: Long) {
                lockInfo.text = "Terlalu banyak pelanggaran ($violations).\nTerakhir: $reason\n\n" +
                    "Ujian dilanjutkan otomatis dalam ${(ms + 999) / 1000} detik.\n" +
                    "Pelanggaran berikutnya akan dikunci lebih lama.\n" +
                    "Atau minta kode pengawas untuk membuka sekarang."
            }
            override fun onFinish() = unlock()
        }.start()
    }

    /** Memeriksa kode pengawas; 5x salah berturut-turut = diblokir 30 detik. */
    private fun checkCode(input: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now < codeBlockedUntil) {
            toast("Terlalu banyak salah. Coba lagi ${(codeBlockedUntil - now + 999) / 1000} detik.")
            return false
        }
        val ok = Totp.verify(ExamConfig.TOTP_SECRET, input)
        if (ok) { wrongCodes = 0; return true }
        wrongCodes++
        ViolationLog.add(this, "Kode pengawas salah ($wrongCodes)")
        if (wrongCodes >= 5) { wrongCodes = 0; codeBlockedUntil = now + 30_000 }
        toast("Kode salah")
        return false
    }

    private fun tryUnlock() {
        if (!checkCode(lockCode.text.toString())) { lockCode.text.clear(); return }
        lockTimer?.cancel()
        ExamAlarm.stop()
        ViolationLog.add(this, "Kunci dibuka dengan kode pengawas")
        lockCount = 0
        unlock()
        continuing = false
        if (web.url == null) web.loadUrl(startUrl)   // sesi dibuka ulang: soal baru dimuat setelah kode benar
        violations = 0
        if (unpinLocked) {
            unpinLocked = false
            enterKiosk()                                             // minta sematkan lagi
            expectPinBy = SystemClock.elapsedRealtime() + 15000      // belum tersemat dalam 15 dtk -> kunci lagi
        }
    }

    private fun askCode(title: String, onOk: () -> Unit) {
        val input = EditText(this).apply {
            hint = "Kode pengawas (6 digit)"
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        }
        dialogOpen = true
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("OK") { _, _ -> if (checkCode(input.text.toString())) onOk() }
            .setNegativeButton("Batal", null)
            .setOnDismissListener { dialogOpen = false; hideSystemBars() }
            .show()
    }

    private fun unlock() {
        ViolationLog.add(this, "Kunci otomatis selesai (kunci ke-$lockCount)")
        locked = false
        violations = ExamConfig.MAX_VIOLATIONS - 1 // pelanggaran berikutnya langsung mengunci lagi
        lastViolationAt = SystemClock.elapsedRealtime()
        lockOverlay.visibility = View.GONE
        web.visibility = View.VISIBLE
        clearClipboard()
        hideSystemBars()
    }

    // ---------------------------------------------------------------- exit

    private fun onBackAttempt() {
        if (awaitingPin) { exitExam(); return }
        if (locked) return
        val kw = ExamConfig.EXIT_KEYWORD
        val atLogin = kw.isNotBlank() && web.title.orEmpty().contains(kw, ignoreCase = true)
        if (atLogin || showingOffline) {
            dialogOpen = true
            AlertDialog.Builder(this)
                .setTitle("Keluar")
                .setMessage("Yakin keluar dari aplikasi ujian?")
                .setPositiveButton("Ya") { _, _ -> exitExam() }
                .setNegativeButton("Tidak", null)
                .setOnDismissListener { dialogOpen = false; hideSystemBars() }
                .show()
        } else {
            askCode("Keluar dari ujian (kode pengawas)") { exitExam() }
        }
    }

    private fun exitExam() {
        exiting = true
        prefs.sessionOpen = false
        OverlayAnchor.remove(this)
        ui.removeCallbacksAndMessages(null)
        lockTimer?.cancel()
        ExamAlarm.stop()
        ViolationLog.add(this, "Ujian diakhiri (pelanggaran tercatat: $violations)")
        wipeWebData()
        clearClipboard()
        try { stopLockTask() } catch (_: Exception) { }
        finish()
    }

    private fun wipeWebData() {
        web.stopLoading()
        web.clearHistory()
        web.clearCache(true)
        web.clearFormData()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }

    private fun clearClipboard() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip()
            else cm.setPrimaryClip(ClipData.newPlainText("", ""))
        } catch (_: Exception) { }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- WebView

    private fun setupWebView() {
        WebView.setWebContentsDebuggingEnabled(false)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION") allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Server ZAYCBT mengenali klien lewat akhiran User-Agent
            userAgentString = "$userAgentString ZYACBT"
        }
        web.isLongClickable = false
        web.setOnLongClickListener { true }
        web.isHapticFeedbackEnabled = false
        web.setDownloadListener { _, _, _, _, _ ->
            toast("Unduhan tidak diizinkan saat ujian")
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
            override fun onCreateWindow(v: WebView?, d: Boolean, u: Boolean, m: android.os.Message?) = false
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) = request.deny()
        }
        web.webViewClient = ExamClient()
    }

    private inner class ExamClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (u.scheme == "retry") { showingOffline = false; view.loadUrl(startUrl); return true }
            val scheme = u.scheme?.lowercase()
            val allowed = (scheme == "http" || scheme == "https") && u.host?.lowercase() in allowedHosts
            if (!allowed) {
                toast("Halaman di luar server ujian diblokir")
                ViolationLog.add(this@ExamActivity, "Navigasi diblokir: $u")
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            progress.visibility = View.VISIBLE
        }

        override fun onPageFinished(view: WebView, url: String?) {
            swipe.isRefreshing = false
            progress.visibility = View.GONE
            view.evaluateJavascript(
                """(function(){
                    var s=document.createElement('style');
                    s.innerHTML='*:not(input):not(textarea){-webkit-user-select:none;user-select:none;-webkit-touch-callout:none}';
                    document.head.appendChild(s);
                    ['contextmenu','copy','cut'].forEach(function(t){
                        document.addEventListener(t,function(e){e.preventDefault();});
                    });
                })();""".trimIndent(), null
            )
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            swipe.isRefreshing = false
            progress.visibility = View.GONE
            showOfflinePage(view, "Server tidak terjangkau")
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel() // jangan pernah menerima sertifikat tidak valid
            ViolationLog.add(this@ExamActivity, "SSL error: ${error.primaryError}")
            showOfflinePage(view, "Sertifikat server tidak tepercaya")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            ViolationLog.add(this@ExamActivity, "Render process WebView berhenti; memuat ulang")
            recreate()
            return true
        }
    }

    private fun showOfflinePage(view: WebView, message: String) {
        showingOffline = true
        val html = """<html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
            <body style="font-family:sans-serif;text-align:center;padding:48px 24px">
            <h2>$message</h2><p>Periksa koneksi Wi-Fi dan alamat server, lalu coba lagi.</p>
            <p><a href="retry://now" style="display:inline-block;padding:12px 28px;background:#1E5AA8;color:#fff;border-radius:8px;text-decoration:none">Coba lagi</a></p>
            </body></html>"""
        view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }
}
