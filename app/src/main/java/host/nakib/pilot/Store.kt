package host.nakib.pilot

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Settings + cached dashboard values. API key encrypted with Android Keystore. */
class Store(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("pilot", Context.MODE_PRIVATE)

    // ---- Secrets (Keystore AES-GCM, never plaintext, never logged) ----
    private fun getSecret(prefKey: String): String =
        decrypt(prefs.getString(prefKey, null)) ?: ""

    private fun setSecret(prefKey: String, value: String) {
        prefs.edit().putString(prefKey, encrypt(value.trim())).apply()
    }

    var apiKey: String
        get() = getSecret("api_key_enc")
        set(value) = setSecret("api_key_enc", value)

    fun clearApiKey() = prefs.edit().remove("api_key_enc").apply()

    var telegramToken: String
        get() = getSecret("telegram_token_enc")
        set(value) = setSecret("telegram_token_enc", value)
    var telegramChatId: String
        get() = getSecret("telegram_chat_enc")
        set(value) = setSecret("telegram_chat_enc", value)
    var webhookUrl: String
        get() = getSecret("webhook_url_enc")
        set(value) = setSecret("webhook_url_enc", value)

    fun clearChannels() {
        prefs.edit()
            .remove("telegram_token_enc").remove("telegram_chat_enc")
            .remove("webhook_url_enc")
            .putBoolean("telegram_on", false).putBoolean("webhook_on", false)
            .apply()
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String? {
        if (plain.isEmpty()) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(ct, Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    private fun decrypt(stored: String?): String? {
        if (stored.isNullOrEmpty()) return null
        return try {
            val parts = stored.split(":")
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    // ---- Machine ----
    var machineId: String
        get() = prefs.getString("machine_id", "") ?: ""
        set(v) = prefs.edit().putString("machine_id", v).apply()
    var machineName: String
        get() = prefs.getString("machine_name", "") ?: ""
        set(v) = prefs.edit().putString("machine_name", v).apply()

    // ---- Cap protection ----
    var protectionOn: Boolean
        get() = prefs.getBoolean("protection_on", false)
        set(v) = prefs.edit().putBoolean("protection_on", v).apply()
    var protectionThresholdMin: Int
        get() = prefs.getInt("protection_threshold", 100)
        set(v) = prefs.edit().putInt("protection_threshold", v).apply()
    var protectionCycles: Int
        get() = prefs.getInt("protection_cycles", 0)
        set(v) = prefs.edit().putInt("protection_cycles", v).apply()
    var protectionLastCycleMs: Long
        get() = prefs.getLong("protection_last", 0L)
        set(v) = prefs.edit().putLong("protection_last", v).apply()
    var protectionFailed: Boolean
        get() = prefs.getBoolean("protection_failed", false)
        set(v) = prefs.edit().putBoolean("protection_failed", v).apply()
    var cycleInProgressUntilMs: Long
        get() = prefs.getLong("cycle_lock_until", 0L)
        set(v) = prefs.edit().putLong("cycle_lock_until", v).apply()

    // ---- Alerts ----
    var alertsOn: Boolean
        get() = prefs.getBoolean("alerts_on", false)
        set(v) = prefs.edit().putBoolean("alerts_on", v).apply()
    var alertPaused: Boolean
        get() = prefs.getBoolean("alert_paused", true)
        set(v) = prefs.edit().putBoolean("alert_paused", v).apply()
    var alertAwake: Boolean
        get() = prefs.getBoolean("alert_awake", true)
        set(v) = prefs.edit().putBoolean("alert_awake", v).apply()
    var alertCooldown: Boolean
        get() = prefs.getBoolean("alert_cooldown", true)
        set(v) = prefs.edit().putBoolean("alert_cooldown", v).apply()
    var alertDisk: Boolean
        get() = prefs.getBoolean("alert_disk", true)
        set(v) = prefs.edit().putBoolean("alert_disk", v).apply()
    var alertEgress: Boolean
        get() = prefs.getBoolean("alert_egress", true)
        set(v) = prefs.edit().putBoolean("alert_egress", v).apply()
    var alertContainer: Boolean
        get() = prefs.getBoolean("alert_container", true)
        set(v) = prefs.edit().putBoolean("alert_container", v).apply()
    var alertFiredKeys: Set<String>
        get() = prefs.getStringSet("alert_fired", emptySet()) ?: emptySet()
        set(v) = prefs.edit().putStringSet("alert_fired", v).apply()
    var lastKnownState: String
        get() = prefs.getString("last_state", "") ?: ""
        set(v) = prefs.edit().putString("last_state", v).apply()
    var telegramOn: Boolean
        get() = prefs.getBoolean("telegram_on", false)
        set(v) = prefs.edit().putBoolean("telegram_on", v).apply()
    var webhookOn: Boolean
        get() = prefs.getBoolean("webhook_on", false)
        set(v) = prefs.edit().putBoolean("webhook_on", v).apply()
    val anyChannelOn: Boolean get() = telegramOn || webhookOn
    var leaseRenewedMs: Long
        get() = prefs.getLong("lease_renewed_ms", 0L)
        set(v) = prefs.edit().putLong("lease_renewed_ms", v).apply()
    var lastContainerStates: String
        get() = prefs.getString("last_containers", "") ?: ""
        set(v) = prefs.edit().putString("last_containers", v).apply()

    // ---- Keep-awake schedule ----
    var scheduleOn: Boolean
        get() = prefs.getBoolean("schedule_on", false)
        set(v) = prefs.edit().putBoolean("schedule_on", v).apply()
    var scheduleStartMin: Int
        get() = prefs.getInt("schedule_start", 8 * 60)
        set(v) = prefs.edit().putInt("schedule_start", v).apply()
    var scheduleEndMin: Int
        get() = prefs.getInt("schedule_end", 23 * 60)
        set(v) = prefs.edit().putInt("schedule_end", v).apply()
    var scheduleDays: Set<Int>
        get() = (prefs.getStringSet("schedule_days", null)
            ?.mapNotNull { it.toIntOrNull() }?.toSet()) ?: (1..7).toSet()
        set(v) = prefs.edit().putStringSet("schedule_days", v.map { it.toString() }.toSet()).apply()
    var schedulePauseAtEnd: Boolean
        get() = prefs.getBoolean("schedule_pause_end", false)
        set(v) = prefs.edit().putBoolean("schedule_pause_end", v).apply()
    var manualPauseUntilMs: Long
        get() = prefs.getLong("manual_pause_until", 0L)
        set(v) = prefs.edit().putLong("manual_pause_until", v).apply()

    // ---- Background guard (foreground service) ----
    var guardOn: Boolean
        get() = prefs.getBoolean("guard_on", false)
        set(v) = prefs.edit().putBoolean("guard_on", v).apply()

    // ---- Cached dashboard snapshot (instant paint, no loading wheel) ----
    var cacheJson: String
        get() = prefs.getString("cache_json", "") ?: ""
        set(v) = prefs.edit().putString("cache_json", v).apply()

    // ---- Activity log (local, newest first, capped) ----
    fun addActivity(text: String) {
        val now = System.currentTimeMillis()
        val existing = prefs.getString("activity", "") ?: ""
        val lines = (listOf("$now|$text") + existing.split("\n").filter { it.isNotBlank() })
            .take(100)
        prefs.edit().putString("activity", lines.joinToString("\n")).apply()
    }

    fun activity(): List<Pair<Long, String>> =
        (prefs.getString("activity", "") ?: "").split("\n")
            .filter { it.contains("|") }
            .map { it.substringBefore("|").toLongOrNull()?.let { t -> t to it.substringAfter("|") } }
            .filterNotNull()

    companion object {
        private const val KEY_ALIAS = "pilot_api_key"
    }
}
