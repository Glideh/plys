package fr.plys.tv.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The accounts of this device, encrypted with a key that stays in the Android Keystore. */
class SecureSessionStore(context: Context) : SessionStore {
    private val preferences = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val alias = "plys.tv.refresh"

    override fun server(): String = preferences.getString("server", "") ?: ""

    override fun read(): SavedAccounts = secure {
        val accounts = preferences.getString("accounts", null)
        if (accounts != null) return@secure Json.decodeFromString<SavedAccounts>(decrypt(accounts, "accounts"))
        // Versions up to 1.0.0 kept a single session, bound to its server.
        val token = preferences.getString("refresh", null) ?: return@secure SavedAccounts()
        SavedAccounts(listOf(StoredSession(server(), decrypt(token, server()))), current = 0)
    }

    override fun save(accounts: SavedAccounts) = secure {
        val edit = preferences.edit().putString("accounts", encrypt(Json.encodeToString(accounts), "accounts")).remove("refresh")
        accounts.currentSession?.let { edit.putString("server", it.server) }
        if (!edit.commit()) throw ClientException(Failure.STORAGE)
    }

    override fun clear() {
        if (!preferences.edit().remove("accounts").remove("refresh").commit()) throw ClientException(Failure.STORAGE)
    }

    private fun encrypt(text: String, purpose: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(raw: String, purpose: String): String {
        val parts = raw.split(":")
        if (parts.size != 2) throw ClientException(Failure.STORAGE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keystore.getKey(alias, null)
        if (existing is SecretKey) return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    private fun <T> secure(action: () -> T): T = try {
        action()
    } catch (error: GeneralSecurityException) {
        throw ClientException(Failure.STORAGE, cause = error)
    } catch (error: IOException) {
        throw ClientException(Failure.STORAGE, cause = error)
    } catch (error: IllegalArgumentException) {
        throw ClientException(Failure.STORAGE, cause = error)
    }
}
