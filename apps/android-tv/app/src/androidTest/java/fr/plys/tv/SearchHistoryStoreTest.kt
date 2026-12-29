package fr.plys.tv

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import fr.plys.tv.data.Account
import fr.plys.tv.ui.SearchHistoryStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** In preferences of their own: the app's history is left alone. */
class SearchHistoryStoreTest {
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("test-$name", mode)
    }
    private val preferences = context.getSharedPreferences("search", Context.MODE_PRIVATE)
    private val store = SearchHistoryStore(context)

    private fun account(server: String, id: String) = Account(server, id, id, avatarUrl = null, current = true)
    private val ana = account("https://plys.example/", "ana")
    private val bob = account("https://plys.example/", "bob")

    @Before fun start() { preferences.edit().clear().commit() }
    @After fun finish() { preferences.edit().clear().commit() }

    @Test fun accountsDoNotShareTheirHistory() {
        store.save(ana, listOf("alien"))
        store.save(bob, listOf("dune"))
        assertEquals(listOf("alien"), store.read(ana))
        assertEquals(listOf("dune"), store.read(bob))
        assertEquals(emptyList<String>(), store.read(account("https://other.example/", "ana")))
    }

    @Test fun theHistoryOfAnOlderVersionGoesToTheFirstAccountOnly() {
        preferences.edit().putString("history", "alien\ndune").commit()
        assertEquals(listOf("alien", "dune"), store.read(ana))
        assertEquals(emptyList<String>(), store.read(bob))
        assertEquals(listOf("alien", "dune"), store.read(ana))
    }
}
