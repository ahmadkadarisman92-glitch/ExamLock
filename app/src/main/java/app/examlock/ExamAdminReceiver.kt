package app.examlock

import android.app.admin.DeviceAdminReceiver

/** Hanya diperlukan bila perangkat dijadikan Device Owner untuk kiosk penuh (lihat README). */
class ExamAdminReceiver : DeviceAdminReceiver()
