package com.example.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class TelegramApiCredentials(
    val apiId: Int,
    val apiHash: String,
)

/**
 * Encrypts sensitive user credentials (api_id, api_hash, TDLib DB key, and Protected Mode PIN hash)
 * using an Android Keystore AES-256-GCM master key.
 */
class SecureVaultStore(private val context: Context) {

    private val keyAlias = "mycloud_vault_master_key_v1"
    private val vaultFile = File(context.filesDir, "mycloud_secure_vault.enc")

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encryptText(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptText(cipherBase64: String): String {
        val combined = Base64.decode(cipherBase64, Base64.NO_WRAP)
        val ivSize = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivSize)
        val encrypted = combined.copyOfRange(1 + ivSize, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
        val plainBytes = cipher.doFinal(encrypted)
        return String(plainBytes, Charsets.UTF_8)
    }

    private fun readVaultJson(): JSONObject {
        if (!vaultFile.exists()) return JSONObject()
        return runCatching {
            val raw = vaultFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) JSONObject() else JSONObject(decryptText(raw))
        }.getOrElse { JSONObject() }
    }

    private fun writeVaultJson(json: JSONObject) {
        val encrypted = encryptText(json.toString())
        vaultFile.writeText(encrypted, Charsets.UTF_8)
    }

    suspend fun saveApiCredentials(apiId: Int, apiHash: String) = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        json.put("api_id", apiId)
        json.put("api_hash", apiHash.trim())
        writeVaultJson(json)
    }

    suspend fun loadApiCredentials(): TelegramApiCredentials? = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        val apiId = json.optInt("api_id", 0)
        val apiHash = json.optString("api_hash", "")
        if (apiId > 0 && apiHash.isNotBlank()) TelegramApiCredentials(apiId, apiHash) else null
    }

    suspend fun clearApiCredentials() = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        json.remove("api_id")
        json.remove("api_hash")
        writeVaultJson(json)
    }

    /**
     * Returns a persistent 32-byte encryption key for TDLib's encrypted SQLite session database.
     */
    suspend fun getOrCreateTdlibDbKey(): ByteArray = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        val existing = json.optString("tdlib_db_key", "")
        if (existing.isNotBlank()) {
            return@withContext Base64.decode(existing, Base64.NO_WRAP)
        }
        val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        json.put("tdlib_db_key", Base64.encodeToString(keyBytes, Base64.NO_WRAP))
        writeVaultJson(json)
        keyBytes
    }

    suspend fun setPin(pin: String) = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val hash = hashPin(pin, salt)
        json.put("pin_salt", saltB64)
        json.put("pin_hash", hash)
        writeVaultJson(json)
    }

    suspend fun verifyPin(pin: String): Boolean = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        val saltB64 = json.optString("pin_salt", "")
        val expected = json.optString("pin_hash", "")
        if (saltB64.isBlank() || expected.isBlank()) return@withContext false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        hashPin(pin, salt) == expected
    }

    suspend fun hasPin(): Boolean = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        json.optString("pin_hash", "").isNotBlank()
    }

    suspend fun clearPin() = withContext(Dispatchers.IO) {
        val json = readVaultJson()
        json.remove("pin_salt")
        json.remove("pin_hash")
        writeVaultJson(json)
    }

    private fun hashPin(pin: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest.digest(), Base64.NO_WRAP)
    }
}
