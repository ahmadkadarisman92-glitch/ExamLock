package app.examlock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager

object WifiUtil {
    fun hasPermission(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Nama Wi-Fi yang sedang dipakai, atau keterangan mengapa tidak terbaca. */
    fun currentSsid(c: Context): String {
        return try {
            val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null -> "tidak ada jaringan"
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "tidak memakai Wi-Fi"
                !hasPermission(c) -> "izin lokasi diperlukan"
                else -> {
                    val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    @Suppress("DEPRECATION")
                    val ssid = wm.connectionInfo?.ssid?.trim('"')
                    if (ssid.isNullOrBlank() || ssid == "<unknown ssid>") "tidak terbaca (nyalakan Lokasi)" else ssid
                }
            }
        } catch (e: Exception) {
            "tidak terbaca"
        }
    }
}
