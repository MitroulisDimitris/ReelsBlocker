package com.reelsblocker.app.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

/**
 * Turns the screen grayscale while Instagram is in front, using Android's own colour
 * correction (Accessibility → Colour correction → Grayscale).
 *
 * Writing it needs WRITE_SECURE_SETTINGS, which only a computer can grant, once:
 * `adb shell pm grant com.reelsblocker.app android.permission.WRITE_SECURE_SETTINGS`.
 *
 * The user's own colour-correction values are saved before we change them and put back
 * afterwards. A flag records that we changed them, so a crash or reboot while Instagram
 * was grey is repaired the next time the service or the phone starts.
 */
object Grayscale {
    private const val TAG = "RB_Grayscale"
    private const val ENABLED = "accessibility_display_daltonizer_enabled"
    private const val MODE = "accessibility_display_daltonizer"
    /** Daltonizer mode for monochromacy (grayscale). */
    private const val MONOCHROMACY = 0

    private const val PREFS = "rb_grayscale"
    private const val KEY_APPLIED = "applied"
    private const val KEY_SAVED_ENABLED = "saved_enabled"
    private const val KEY_SAVED_MODE = "saved_mode"

    fun canWrite(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    const val GRANT_COMMAND =
        "adb shell pm grant com.reelsblocker.app android.permission.WRITE_SECURE_SETTINGS"

    /** Makes the screen grey, remembering the user's own setting first. */
    fun turnOn(context: Context) {
        if (!canWrite(context)) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_APPLIED, false)) return
        val cr = context.contentResolver
        val savedEnabled = Settings.Secure.getInt(cr, ENABLED, 0)
        val savedMode = Settings.Secure.getInt(cr, MODE, -1)
        // Saved before writing, so a crash in between still restores the right values.
        prefs.edit()
            .putBoolean(KEY_APPLIED, true)
            .putInt(KEY_SAVED_ENABLED, savedEnabled)
            .putInt(KEY_SAVED_MODE, savedMode)
            .commit()
        try {
            Settings.Secure.putInt(cr, MODE, MONOCHROMACY)
            Settings.Secure.putInt(cr, ENABLED, 1)
        } catch (e: SecurityException) {
            Log.w(TAG, "turnOn: not allowed", e)
            prefs.edit().putBoolean(KEY_APPLIED, false).commit()
        }
    }

    /** Puts back what the user had. Does nothing unless we changed it. */
    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_APPLIED, false)) return
        if (!canWrite(context)) return
        val cr = context.contentResolver
        try {
            val mode = prefs.getInt(KEY_SAVED_MODE, -1)
            // Never set before: put it back to unset, so Android's own colour correction
            // doesn't start in grayscale later.
            if (mode >= 0) Settings.Secure.putInt(cr, MODE, mode) else Settings.Secure.putString(cr, MODE, null)
            Settings.Secure.putInt(cr, ENABLED, prefs.getInt(KEY_SAVED_ENABLED, 0))
            prefs.edit().putBoolean(KEY_APPLIED, false).commit()
        } catch (e: SecurityException) {
            Log.w(TAG, "restore: not allowed", e)
        }
    }
}
