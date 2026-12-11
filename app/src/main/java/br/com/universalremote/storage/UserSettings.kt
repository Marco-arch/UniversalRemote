package br.com.universalremote.storage

import android.content.Context
import android.content.SharedPreferences

class UserSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("universal_remote_prefs", Context.MODE_PRIVATE)

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean("vibration_enabled", true)
        set(value) = prefs.edit().putBoolean("vibration_enabled", value).apply()

    var touchpadMode: Boolean
        get() = prefs.getBoolean("touchpad_mode", false)
        set(value) = prefs.edit().putBoolean("touchpad_mode", value).apply()

    var activeIrBrand: String
        get() = prefs.getString("active_ir_brand", "TCL") ?: "TCL"
        set(value) = prefs.edit().putString("active_ir_brand", value).apply()
}
