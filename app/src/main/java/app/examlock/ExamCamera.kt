package app.examlock

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kamera depan selama ujian. Pratinjau SELALU terlihat siswa (tidak tersembunyi).
 * Foto disimpan di perangkat: Galeri > Pictures/ExamLock (Android 10+),
 * atau Android/data/app.examlock/files/Pictures/ExamLock (Android 9 ke bawah).
 */
class ExamCamera(private val activity: AppCompatActivity, private val preview: PreviewView) {
    private var capture: ImageCapture? = null

    fun start() {
        val granted = activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (!ExamConfig.CAMERA_ENABLED || !granted) {
            preview.visibility = View.GONE
            if (ExamConfig.CAMERA_ENABLED) ViolationLog.add(activity, "Kamera tidak aktif (izin ditolak)")
            return
        }
        preview.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                val provider = future.get()
                val p = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val ic = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(70)
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(activity, CameraSelector.DEFAULT_FRONT_CAMERA, p, ic)
                capture = ic
                preview.visibility = View.VISIBLE
            } catch (e: Exception) {
                preview.visibility = View.GONE
                ViolationLog.add(activity, "Kamera gagal dibuka: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    fun snapshot(tag: String) {
        val ic = capture ?: return
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "exam_${ts}_$tag.jpg"
        val options = if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ExamLock")
            }
            ImageCapture.OutputFileOptions.Builder(
                activity.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v
            ).build()
        } else {
            val dir = File(activity.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "ExamLock")
            dir.mkdirs()
            ImageCapture.OutputFileOptions.Builder(File(dir, name)).build()
        }
        ic.takePicture(options, ContextCompat.getMainExecutor(activity),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {}
                override fun onError(exception: ImageCaptureException) {
                    ViolationLog.add(activity, "Foto gagal: ${exception.message}")
                }
            })
    }
}
