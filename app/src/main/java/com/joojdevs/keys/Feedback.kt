package com.joojdevs.keys

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Vibração e som das teclas, com intensidade própria. Roda fora da thread principal para nunca atrasar a digitação. */
class Feedback(ctx: Context) {
    @Volatile var haptic = true
    @Volatile var hapticPct = 50
    @Volatile var sound = true
    @Volatile var soundPct = 50

    private val app = ctx.applicationContext
    private val thread = HandlerThread("joojkeys-feedback", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val h = Handler(thread.looper)
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") (app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
    val canVibrate get() = vibrator?.hasVibrator() == true
    private val hasAmplitude = vibrator?.hasAmplitudeControl() == true

    private val pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
    private val click = pool.load(app, R.raw.clique, 1)

    fun load(p: Prefs) {
        haptic = p.haptic; hapticPct = p.hapticPct.coerceIn(1, 100)
        sound = p.keySound; soundPct = p.soundPct.coerceIn(1, 100)
    }

    /** Tecla apertada: vibra e clica. */
    fun key() { if (haptic || sound) h.post { if (haptic) buzz(); if (sound) play() } }

    /** Só um toque leve (cursor andando, acento escolhido). */
    fun tick() { if (haptic) h.post { buzz() } }

    fun click() { h.post { play() } }

    private fun buzz() {
        val v = vibrator ?: return
        val k = hapticPct / 100f
        try {
            // Com controle de força, muda a força; motor simples só liga/desliga, então a força vem da duração.
            val e = if (hasAmplitude) VibrationEffect.createOneShot((10 + 18 * k).toLong(), (30 + 225 * k).toInt().coerceIn(1, 255))
                else VibrationEffect.createOneShot((12 + 38 * k).toLong(), VibrationEffect.DEFAULT_AMPLITUDE)
            v.vibrate(e)
        } catch (_: Exception) { }
    }

    private fun play() {
        // celular no silencioso ou só vibrando: nada de clique
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val k = soundPct / 100f
        val vol = k * k                       // o ouvido percebe volume em curva, não em linha reta
        pool.play(click, vol, vol, 1, 0, 1f)
    }

    fun release() { h.post { pool.release(); thread.quitSafely() } }
}
