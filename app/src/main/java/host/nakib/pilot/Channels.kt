package host.nakib.pilot

import kotlinx.coroutines.CancellationException

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Telegram + webhook alert channels (restored from the web companion).
 * Secrets live Keystore-encrypted in Store, are masked in UI, and are
 * never logged or included in error messages. Defaults OFF.
 */
object Channels {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Blocking send. Call from IO. Error text never contains the token. */
    fun sendTelegram(token: String, chatId: String, text: String): Result<Unit> {
        if (!Logic.isValidTelegramToken(token)) {
            return Result.failure(Exception("Invalid bot token"))
        }
        if (!Logic.isValidTelegramChatId(chatId)) {
            return Result.failure(Exception("Invalid chat ID"))
        }
        val body = JSONObject()
        val numericChat = chatId.trim().toLongOrNull()
        if (numericChat != null) body.put("chat_id", numericChat)
        else body.put("chat_id", chatId.trim())
        body.put("text", text)
        val request = Request.Builder()
            .url("https://api.telegram.org/bot$token/sendMessage")
            .header("User-Agent", "Pilot/0.1.3")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                val raw = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Result.success(Unit)
                } else {
                    val description = try {
                        JSONObject(raw).optString("description", "")
                    } catch (e: Exception) { "" }
                    Result.failure(
                        Exception(
                            ("Telegram HTTP ${resp.code}" +
                                if (description.isNotBlank()) " · $description" else "")
                                .replace(token, "***")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Result.failure(Exception((Logic.cleanError(e) ?: "Telegram send failed").replace(token, "***")))
        }
    }

    /** Blocking send. Call from IO. */
    fun sendWebhook(
        url: String, event: String, machine: String, message: String,
        timestampMs: Long = System.currentTimeMillis(),
    ): Result<Unit> {
        if (!Logic.isValidHttpsUrl(url)) {
            return Result.failure(Exception("Invalid webhook URL · https required"))
        }
        val request = Request.Builder()
            .url(url.trim())
            .header("User-Agent", "Pilot/0.1.3")
            .header("X-Pilot-Event", event)
            .post(Logic.webhookJson(event, machine, message, timestampMs).toRequestBody(jsonMedia))
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                resp.body?.string()
                if (resp.isSuccessful) Result.success(Unit)
                else Result.failure(Exception("Webhook HTTP ${resp.code}"))
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Result.failure(Exception(Logic.cleanError(e) ?: "Webhook send failed"))
        }
    }

    /**
     * Send to every enabled+configured channel. Returns failure lines for
     * Activity (never silent). Blocking: call from IO.
     */
    fun dispatch(store: Store, event: String, machine: String, message: String): List<String> {
        val failures = mutableListOf<String>()
        if (store.telegramOn) {
            val token = store.telegramToken
            val chatId = store.telegramChatId
            if (token.isNotBlank() && chatId.isNotBlank()) {
                sendTelegram(token, chatId, Logic.telegramText(machine, message))
                    .onFailure { failures += "Telegram failed · ${it.message}" }
            }
        }
        if (store.webhookOn) {
            val url = store.webhookUrl
            if (url.isNotBlank()) {
                sendWebhook(url, event, machine, message)
                    .onFailure { failures += "Webhook failed · ${it.message}" }
            }
        }
        return failures
    }

    /** Fire-and-forget dispatch; failures land in Activity. */
    fun dispatchAsync(context: Context, event: String, machine: String, message: String) {
        val appContext = context.applicationContext
        scope.launch {
            val store = Store(appContext)
            dispatch(store, event, machine, message).forEach { store.addActivity(it) }
        }
    }
}
