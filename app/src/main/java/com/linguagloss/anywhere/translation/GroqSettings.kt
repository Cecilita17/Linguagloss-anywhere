package com.linguagloss.anywhere.translation

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.linguagloss.anywhere.core.ChatApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.time.LocalDate
import java.time.YearMonth
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class GroqModel(val id: String, val inputMicros: Double, val outputMicros: Double) {
    OSS_20B("openai/gpt-oss-20b", 0.17, 0.36),
    OSS_120B("openai/gpt-oss-120b", 0.33, 0.71);

    fun price(input: Long, output: Long) = kotlin.math.ceil(
        input * inputMicros + output * outputMicros
    ).toLong()
}

data class GroqOptions(
    val enabled: Boolean = false,
    val whatsapp: Boolean = false,
    val wechat: Boolean = false,
    val context: Boolean = false,
    val fallback: Boolean = true,
    val model: GroqModel = GroqModel.OSS_20B,
    val budgetMicros: Long = 1_000_000,
    val hasKey: Boolean = false,
    val credentialRevision: Long = 0,
) {
    fun active(app: ChatApp?) = enabled && when (app) {
        ChatApp.WHATSAPP -> whatsapp
        ChatApp.WECHAT -> wechat
        null -> false
    }
}

data class GroqUsage(
    val today: Long = 0,
    val month: Long = 0,
    val input: Long = 0,
    val output: Long = 0,
    val costMicros: Long = 0,
)

class GroqSettings(context: Context) {
    private val prefs = context.getSharedPreferences("groq_settings", Context.MODE_PRIVATE)
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val alias = "linguagloss-groq-key"
    private val options = MutableStateFlow(
        GroqOptions(prefs.getBoolean("enabled", false), prefs.getBoolean("whatsapp", false),
            prefs.getBoolean("wechat", false), prefs.getBoolean("context", false), prefs.getBoolean("fallback", true),
            GroqModel.entries.firstOrNull { it.id == prefs.getString("model", null) } ?: GroqModel.OSS_20B,
            prefs.getLong("budget", 1_000_000), prefs.contains("ciphertext"))
    )
    val state = options.asStateFlow()
    private val totals = MutableStateFlow(readUsage())
    val usage = totals.asStateFlow()

    @Synchronized fun update(change: (GroqOptions) -> GroqOptions) {
        val next = change(options.value)
        prefs.edit().putBoolean("enabled", next.enabled).putBoolean("whatsapp", next.whatsapp)
            .putBoolean("wechat", next.wechat).putBoolean("context", next.context)
            .putBoolean("fallback", next.fallback).putString("model", next.model.id)
            .putLong("budget", next.budgetMicros).apply()
        options.value = next
    }

    @Synchronized fun saveKey(value: String) {
        val key = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
        check(prefs.edit().putString("ciphertext", encoded).commit())
        update { it.copy(hasKey = true, credentialRevision = it.credentialRevision + 1) }
    }

    @Synchronized fun deleteKey() {
        store.deleteEntry(alias)
        check(prefs.edit().remove("ciphertext").commit())
        update { it.copy(hasKey = false, credentialRevision = it.credentialRevision + 1) }
    }

    @Synchronized internal fun readKey(): String? {
        val stored = prefs.getString("ciphertext", null) ?: return null
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val key = store.getKey(alias, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).decodeToString()
    }

    private fun readUsage() = GroqUsage(
        today = count("day", LocalDate.now().toString(), "today"),
        month = count("period", YearMonth.now().toString(), "month"),
        input = count("period", YearMonth.now().toString(), "input"),
        output = count("period", YearMonth.now().toString(), "output"),
        costMicros = count("period", YearMonth.now().toString(), "cost"),
    )

    private fun count(period: String, current: String, name: String) =
        if (prefs.getString(period, null) == current) prefs.getLong(name, 0) else 0

    @Synchronized internal fun reserve(cost: Long, expected: GroqOptions, app: ChatApp?): String {
        val current = options.value
        val allowed = if (app == null) current.enabled && current.copy(model = expected.model) == expected
            else current == expected && expected.active(app)
        if (!allowed) throw GroqRejected(GroqError.DISABLED)
        val key = runCatching { readKey() }.getOrNull() ?: throw GroqRejected(GroqError.KEY)
        val usage = readUsage()
        if (cost > current.budgetMicros - usage.costMicros) throw GroqRejected(GroqError.BUDGET)
        saveUsage(usage.copy(today = usage.today + 1, month = usage.month + 1, costMicros = usage.costMicros + cost))
        return key
    }

    @Synchronized internal fun settle(period: YearMonth, reserved: Long, cost: Long, input: Long, output: Long) {
        if (period != YearMonth.now()) return
        val usage = readUsage()
        saveUsage(usage.copy(input = usage.input + input, output = usage.output + output,
            costMicros = (usage.costMicros - reserved + cost).coerceAtLeast(0)))
    }

    @Synchronized fun refreshUsage() { totals.value = readUsage() }

    private fun saveUsage(usage: GroqUsage) {
        check(prefs.edit().putString("day", LocalDate.now().toString()).putString("period", YearMonth.now().toString())
            .putLong("today", usage.today).putLong("month", usage.month).putLong("input", usage.input)
            .putLong("output", usage.output).putLong("cost", usage.costMicros).commit())
        totals.value = usage
    }
}
