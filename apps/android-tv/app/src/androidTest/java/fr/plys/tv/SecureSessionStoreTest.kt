package fr.plys.tv

import android.content.Context
import android.content.ContextWrapper
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import fr.plys.tv.data.AccountUser
import fr.plys.tv.data.SavedAccounts
import fr.plys.tv.data.SecureSessionStore
import fr.plys.tv.data.StoredSession
import java.security.KeyStore
import javax.crypto.Cipher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The accounts in the real Android Keystore, in preferences of their own: the app's session is left alone. */
class SecureSessionStoreTest {
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("test-$name", mode)
    }
    private val preferences = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val store = SecureSessionStore(context)
    private val ana = StoredSession("https://plys.example/", "refresh-ana", AccountUser("ana", "Ana", "2026-12-01T10:00:00Z"))
    private val bob = StoredSession("http://192.168.1.10:8080/", "refresh-bob", AccountUser("bob", "Bob"))

    @Before fun start() { preferences.edit().clear().commit() }
    @After fun finish() { preferences.edit().clear().commit() }

    @Test fun accountsAreReadBackAndNeverWrittenInClear() {
        assertEquals(SavedAccounts(), store.read())
        val accounts = SavedAccounts(listOf(ana, bob), 1)
        store.save(accounts)
        assertEquals(accounts, store.read())
        assertEquals(bob.server, store.server())
        assertFalse(preferences.all.values.any { "refresh-" in it.toString() || "Ana" in it.toString() })
        store.clear()
        assertEquals(SavedAccounts(), store.read())
        // The sign-in form still proposes the last server.
        assertEquals(bob.server, store.server())
    }

    @Test fun theSessionOfAnOlderVersionBecomesTheAccountInUse() {
        // Creates the key, then writes what version 1.0.0 did.
        store.save(SavedAccounts(listOf(ana), 0))
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey("plys.tv.refresh", null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key); updateAAD(bob.server.toByteArray()) }
        val token = cipher.doFinal("refresh-old".toByteArray())
        preferences.edit().clear().putString("server", bob.server)
            .putString("refresh", Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(token, Base64.NO_WRAP)).commit()

        assertEquals(SavedAccounts(listOf(StoredSession(bob.server, "refresh-old")), 0), store.read())
        store.save(SavedAccounts(listOf(bob), 0))
        assertNull(preferences.getString("refresh", null))
        assertEquals(bob, store.read().currentSession)
    }
}
