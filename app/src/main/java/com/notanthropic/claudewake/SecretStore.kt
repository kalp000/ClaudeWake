package com.notanthropic.claudewake

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the lock-screen PIN / pattern encrypted with a non-exportable Android Keystore key.
 * Values never leave this device and are never logged.
 */
object SecretStore {
    private const val ALIAS = "claudewake_pin_key"
    private const val PIN = "pin"

    private fun sp(c: Context) = c.getSharedPreferences("claudewake_secret", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return kg.generateKey()
    }

    private fun put(c: Context, name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = cipher.doFinal(value.toByteArray())
        sp(c).edit()
            .putString(name + "_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(name, Base64.encodeToString(enc, Base64.NO_WRAP))
            .remove("iv")
            .apply()
    }

    private fun get(c: Context, name: String): String? {
        return try {
            // "iv" is the un-suffixed key used by the first release; read it for migration.
            val ivStr = sp(c).getString(name + "_iv", null) ?: sp(c).getString("iv", null) ?: return null
            val encStr = sp(c).getString(name, null) ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(ivStr, Base64.NO_WRAP)))
            }
            String(cipher.doFinal(Base64.decode(encStr, Base64.NO_WRAP)))
        } catch (_: Exception) {
            null
        }
    }

    // ---------- PIN ----------
    fun savePin(c: Context, pin: String) = put(c, PIN, pin)
    fun loadPin(c: Context): String? = get(c, PIN)
    fun hasPin(c: Context): Boolean = loadPin(c) != null

    // ---------- Pattern: the swipe the user actually performed on the lock screen ----------
    private const val STROKE = "pstroke"

    fun saveStroke(c: Context, stroke: Stroke) = put(c, STROKE, stroke.serialize())

    fun loadStroke(c: Context): Stroke? = Stroke.parse(get(c, STROKE))

    fun hasPattern(c: Context): Boolean = loadStroke(c) != null

    fun clear(c: Context) = sp(c).edit().clear().apply()
}
