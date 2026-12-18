package com.lancall.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Routes call audio to the speaker and yields when another app takes audio focus
 * (an incoming phone call, for example).
 */
class AudioFocusGuard(
    context: Context,
    private val onInterrupted: () -> Unit,
    private val onResumed: () -> Unit,
) {
  private val app = context.applicationContext
  private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private var request: AudioFocusRequest? = null
  private var held = false
  private var receiverRegistered = false

  private val focusListener =
      AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
          AudioManager.AUDIOFOCUS_LOSS,
          AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
          AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onInterrupted()
          AudioManager.AUDIOFOCUS_GAIN -> onResumed()
        }
      }

  private val noisyReceiver =
      object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
          if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
            audio.isSpeakerphoneOn = true
          }
        }
      }

  fun acquire() {
    audio.mode = AudioManager.MODE_IN_COMMUNICATION
    audio.isSpeakerphoneOn = true
    if (Build.VERSION.SDK_INT >= 26) {
      val built =
          AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
              .setAudioAttributes(
                  AudioAttributes.Builder()
                      .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                      .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                      .build(),
              )
              .setOnAudioFocusChangeListener(focusListener)
              .build()
      request = built
      audio.requestAudioFocus(built)
    } else {
      @Suppress("DEPRECATION")
      audio.requestAudioFocus(
          focusListener,
          AudioManager.STREAM_VOICE_CALL,
          AudioManager.AUDIOFOCUS_GAIN,
      )
    }
    if (!receiverRegistered) {
      val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
      if (Build.VERSION.SDK_INT >= 33) {
        app.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
      } else {
        @Suppress("UnspecifiedRegisterReceiverFlag")
        app.registerReceiver(noisyReceiver, filter)
      }
      receiverRegistered = true
    }
    held = true
  }

  fun release() {
    if (!held && !receiverRegistered) return
    if (Build.VERSION.SDK_INT >= 26) {
      request?.let { audio.abandonAudioFocusRequest(it) }
    } else {
      @Suppress("DEPRECATION")
      audio.abandonAudioFocus(focusListener)
    }
    request = null
    audio.isSpeakerphoneOn = false
    audio.mode = AudioManager.MODE_NORMAL
    if (receiverRegistered) {
      try {
        app.unregisterReceiver(noisyReceiver)
      } catch (_: IllegalArgumentException) {}
      receiverRegistered = false
    }
    held = false
  }
}
