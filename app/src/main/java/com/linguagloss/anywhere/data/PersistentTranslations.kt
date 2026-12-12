package com.linguagloss.anywhere.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.Translated
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class CachePolicy(val enabled: Boolean = false, val days: Int = 30, val limitMiB: Int = 32)
data class CacheStats(val messages: Long = 0, val bytes: Long = 0, val hits: Long = 0,
    val groqAvoided: Long = 0, val savedMicros: Long = 0)

internal data class CacheAddress(val namespace: String, val fields: List<String>)

internal interface TranslationBacking {
    val enabled: Boolean
    val revision: Long
    fun readAll(addresses: List<CacheAddress>): Map<CacheAddress, JSONObject>
    fun write(address: CacheAddress, value: JSONObject, expected: Long = revision)
}

internal class PersistentTranslations(context: Context) : TranslationBacking {
    private val prefs = context.getSharedPreferences("linguistic_cache", Context.MODE_PRIVATE)
    private val db = object : SQLiteOpenHelper(context, "linguistic_cache.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE entries (id TEXT PRIMARY KEY, kind TEXT NOT NULL, created INTEGER NOT NULL, payload BLOB NOT NULL)")
            db.execSQL("CREATE INDEX entries_age ON entries(created)")
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = error("Unexpected cache version")
    }
    private val policyState = MutableStateFlow(CachePolicy(prefs.getBoolean("enabled", false),
        prefs.getInt("days", 30), prefs.getInt("mib", 32)))
    val policy = policyState.asStateFlow()
    private val statsState = MutableStateFlow(CacheStats())
    val stats = statsState.asStateFlow()
    override val enabled get() = policyState.value.enabled
    @Volatile override var revision = 0L
        private set
    private var encryptionKey: SecretKey? = null
    private var indexKey: SecretKey? = null

    @Synchronized fun configure(next: CachePolicy) {
        val previous = policyState.value
        if (next.enabled != previous.enabled) revision++
        check(prefs.edit().putBoolean("enabled", next.enabled).putInt("days", next.days)
            .putInt("mib", next.limitMiB).commit())
        policyState.value = next
        if (next.enabled) refresh()
    }

    @Synchronized fun clear() {
        revision++
        db.writableDatabase.delete("entries", null, null)
        db.writableDatabase.execSQL("VACUUM")
        statsState.value = CacheStats()
    }

    @Synchronized fun refresh() {
        if (!policyState.value.enabled) return
        runCatching {
            val connection = db.writableDatabase
            prune(connection)
            updateStats(connection)
        }
    }

    private fun prune(connection: SQLiteDatabase) {
        val policy = policyState.value
        if (policy.days > 0) connection.delete("entries", "created < ?",
            arrayOf((System.currentTimeMillis() - policy.days * 86_400_000L).toString()))
        val limit = policy.limitMiB * 1024L * 1024
        if (limit == 0L) return
        var excess = totals(connection).second - limit
        while (excess > 0) {
            val oldest = mutableListOf<String>()
            connection.rawQuery("SELECT id,length(payload) FROM entries ORDER BY created LIMIT 64", null).use {
                while (excess > 0 && it.moveToNext()) { oldest += it.getString(0); excess -= it.getLong(1) }
            }
            if (oldest.isEmpty()) break
            connection.delete("entries", "id IN (${oldest.joinToString(",") { "?" }})", oldest.toTypedArray())
        }
    }

    private fun totals(connection: SQLiteDatabase): Pair<Long, Long> =
        connection.rawQuery("SELECT count(CASE WHEN kind IN ('ml','groq') THEN 1 END),coalesce(sum(length(payload)),0) FROM entries", null)
            .use { it.moveToFirst(); it.getLong(0) to it.getLong(1) }

    private fun updateStats(connection: SQLiteDatabase) {
        val (count, bytes) = totals(connection)
        statsState.value = statsState.value.copy(messages = count, bytes = bytes)
    }

    private fun key(alias: String, algorithm: String): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = if (algorithm == KeyProperties.KEY_ALGORITHM_AES) {
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        } else KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
        return KeyGenerator.getInstance(algorithm, "AndroidKeyStore").apply { init(spec.build()) }.generateKey()
    }

    private fun id(address: CacheAddress): String {
        val secret = indexKey ?: key("linguagloss-cache-index-v1", KeyProperties.KEY_ALGORITHM_HMAC_SHA256)
            .also { indexKey = it }
        val mac = Mac.getInstance("HmacSHA256").apply { init(secret) }
        val fields = JSONArray(listOf("1", address.namespace) + address.fields)
        return Base64.encodeToString(mac.doFinal(fields.toString().encodeToByteArray()), Base64.NO_WRAP)
    }

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")
    private fun aes() = encryptionKey ?: key("linguagloss-cache-data-v1", KeyProperties.KEY_ALGORITHM_AES)
        .also { encryptionKey = it }

    internal fun read(address: CacheAddress): JSONObject? = readAll(listOf(address))[address]

    @Synchronized override fun readAll(addresses: List<CacheAddress>): Map<CacheAddress, JSONObject> {
        if (!policyState.value.enabled || addresses.isEmpty() || Looper.myLooper() == Looper.getMainLooper()) return emptyMap()
        return runCatching {
            val found = mutableMapOf<CacheAddress, JSONObject>()
            val connection = db.readableDatabase
            val days = policyState.value.days
            val cutoff = if (days == 0) 0L else System.currentTimeMillis() - days * 86_400_000L
            val byId = addresses.associateBy(::id)
            for (group in byId.keys.chunked(200)) {
                connection.query("entries", arrayOf("id", "payload"),
                    "created >= ? AND id IN (${group.joinToString(",") { "?" }})",
                    (listOf(cutoff.toString()) + group).toTypedArray(), null, null, null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val digest = cursor.getString(0)
                        val encrypted = cursor.getBlob(1)
                        runCatching {
                            val decrypted = cipher().apply {
                                init(Cipher.DECRYPT_MODE, aes(), GCMParameterSpec(128, encrypted.copyOfRange(0, 12)))
                                updateAAD(digest.encodeToByteArray())
                            }.doFinal(encrypted, 12, encrypted.size - 12)
                            found[byId.getValue(digest)] = JSONObject(decrypted.decodeToString())
                        }
                    }
                }
            }
            val translations = found.filterKeys { it.namespace == "ml" || it.namespace == "groq" }
            val groq = translations.filterKeys { it.namespace == "groq" }
            statsState.value = statsState.value.let { it.copy(hits = it.hits + translations.size,
                groqAvoided = it.groqAvoided + groq.size,
                savedMicros = it.savedMicros + groq.values.sumOf { row -> row.optLong("estimatedMicros") }) }
            found
        }.getOrDefault(emptyMap())
    }

    @Synchronized override fun write(address: CacheAddress, value: JSONObject, expected: Long) {
        if (!policyState.value.enabled || revision != expected || Looper.myLooper() == Looper.getMainLooper()) return
        runCatching {
            val digest = id(address)
            val c = cipher().apply {
                init(Cipher.ENCRYPT_MODE, aes())
                updateAAD(digest.encodeToByteArray())
            }
            val payload = c.iv + c.doFinal(value.toString().encodeToByteArray())
            val connection = db.writableDatabase
            connection.insertWithOnConflict("entries", null, ContentValues().apply {
                put("id", digest); put("kind", address.namespace)
                put("created", System.currentTimeMillis()); put("payload", payload)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            prune(connection)
            updateStats(connection)
        }
    }
}

internal fun Translated.cacheJson(estimatedMicros: Long = 0, original: String? = null) = JSONObject()
    .put("target", if (target == original) JSONObject.NULL else target)
    .put("spanishOriginal", spanish != null && spanish == original)
    .put("spanish", if (spanish == original) JSONObject.NULL else spanish ?: JSONObject.NULL)
    .put("source", detected?.code ?: JSONObject.NULL).put("spanishDone", spanishDone)
    .put("model", model).put("estimatedMicros", estimatedMicros)

internal fun JSONObject.cachedTranslation(original: String? = null): Translated? = runCatching {
    val target = nullableString("target") ?: checkNotNull(original)
    val spanish = if (optBoolean("spanishOriginal")) checkNotNull(original) else nullableString("spanish")
    Translated(target, spanish, Lang.fromCode(nullableString("source")), getBoolean("spanishDone"), getString("model"))
}.getOrNull()

internal fun JSONObject.nullableString(name: String): String? = if (isNull(name)) null else getString(name)
