package com.lancall.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lancall.R

/**
 * Keeps the process, camera, and microphone alive when the user leaves the app
 * during a room or a call. Hosting uses the special-use type because this is a
 * local socket server, not a connected-device profile.
 */
class LanCallService : Service() {
  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_HOST
    val room = intent?.getStringExtra(EXTRA_ROOM).orEmpty()
    val notification = notification(mode, room)
    try {
      promote(notification, mode)
    } catch (error: RuntimeException) {
      Log.e(TAG, "foreground type rejected, using a plain notification", error)
      startForeground(NOTIFICATION_ID, notification)
    }
    return START_STICKY
  }

  private fun notification(mode: String, room: String): Notification {
    ensureChannel()
    val title: String
    val text: String
    when (mode) {
      MODE_CALL -> {
        title = "LanCall in progress"
        text = "Audio and video stay on this Wi-Fi"
      }
      MODE_CONNECTED -> {
        title = "Connected to a LanCall room"
        text = if (room.isBlank()) "Waiting on the local network" else "Room $room"
      }
      else -> {
        title = if (room.isBlank()) "Hosting a LanCall room" else "Hosting $room"
        text = "Other devices on this Wi-Fi can join"
      }
    }
    return NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_call)
        .setContentTitle(title)
        .setContentText(text)
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()
  }

  private fun promote(notification: Notification, mode: String) {
    if (Build.VERSION.SDK_INT >= 34) {
      val type =
          if (mode == MODE_CALL) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
          } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
          }
      startForeground(NOTIFICATION_ID, notification, type)
    } else if (Build.VERSION.SDK_INT >= 30 && mode == MODE_CALL) {
      startForeground(
          NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
              ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT < 26) return
    val manager = getSystemService(NotificationManager::class.java)
    val channel =
        NotificationChannel(
            CHANNEL_ID,
            "LanCall sessions",
            NotificationManager.IMPORTANCE_LOW,
        )
    channel.description = "Keeps a local room or call running in the background"
    manager.createNotificationChannel(channel)
  }

  companion object {
    const val MODE_HOST = "host"
    const val MODE_CONNECTED = "connected"
    const val MODE_CALL = "call"
    private const val EXTRA_MODE = "mode"
    private const val EXTRA_ROOM = "room"
    private const val CHANNEL_ID = "lancall"
    private const val NOTIFICATION_ID = 4108
    private const val TAG = "LanCall"

    fun start(context: Context, mode: String, roomId: String) {
      val intent =
          Intent(context, LanCallService::class.java)
              .putExtra(EXTRA_MODE, mode)
              .putExtra(EXTRA_ROOM, roomId)
      ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, LanCallService::class.java))
    }
  }
}
