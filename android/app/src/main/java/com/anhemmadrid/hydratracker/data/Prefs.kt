package com.anhemmadrid.hydratracker.data

import android.content.Context
import androidx.core.content.edit

/** Small settings (spec "Cài đặt người dùng"). Entries live in Room. */
data class Settings(
    val cup: Int = 200,
    val goalMl: Int = 1500,
    val voice: Boolean = true,
    val reminderTime: String = "",
    val celebratedDay: String = "",
    /** Goal saved locally but not yet confirmed by the server (null = in sync). */
    val pendingGoalMl: Int? = null,
    /** Last goal confirmed by the server; sent as `expected` so a family member's change is not silently overwritten. */
    val serverGoalMl: Int? = null,
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("hydra", Context.MODE_PRIVATE)
    // Separate file, excluded from backup (res/xml/backup_rules.xml): a restored session on a new phone would be rejected.
    private val auth = context.getSharedPreferences("hydra_auth", Context.MODE_PRIVATE)

    fun load() = Settings(
        cup = sp.getInt("cup", 200),
        goalMl = sp.getInt("goalMl", 1500),
        voice = sp.getBoolean("voice", true),
        reminderTime = sp.getString("reminderTime", "") ?: "",
        celebratedDay = sp.getString("celebratedDay", "") ?: "",
        pendingGoalMl = sp.getInt("pendingGoalMl", 0).takeIf { it > 0 },
        serverGoalMl = sp.getInt("serverGoalMl", 0).takeIf { it > 0 },
    )

    fun save(s: Settings) = sp.edit {
        putInt("cup", s.cup)
        putInt("goalMl", s.goalMl)
        putBoolean("voice", s.voice)
        putString("reminderTime", s.reminderTime)
        putString("celebratedDay", s.celebratedDay)
        putInt("pendingGoalMl", s.pendingGoalMl ?: 0)
        putInt("serverGoalMl", s.serverGoalMl ?: 0)
    }

    var accessToken: String?
        get() = auth.getString("accessToken", null)
        set(v) = auth.edit { putString("accessToken", v) }
    var refreshToken: String?
        get() = auth.getString("refreshToken", null)
        set(v) = auth.edit { putString("refreshToken", v) }
}
