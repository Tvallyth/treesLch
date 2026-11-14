package com.treelaunch.zalith

import android.app.Application
import androidx.recyclerview.widget.RecyclerView
import com.treelaunch.zalith.feature.skin.SkinLibrary
import com.treelaunch.zalith.ui.subassembly.skin.SkinAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests for the list that shows the skins of the library.
 *
 * The important behaviour is that a row really refreshes when something about it changes. A
 * list that silently keeps the old name after a rename looks broken to the user even though
 * the file on disk is correct, so this is worth a test of its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SkinAdapterTest {

    private fun entry(id: String, name: String, applied: List<String> = emptyList()) =
        SkinLibrary.Entry(
            id = id,
            name = name,
            fileName = "$id.png",
            addedAt = 1L,
            appliedAccounts = applied.toMutableList()
        )

    /** Counts how many rows the adapter asked the list to redraw. */
    private class Recorder : RecyclerView.AdapterDataObserver() {
        var changed = 0
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) { changed += itemCount }
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) { changed += itemCount }
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) { changed += itemCount }
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) { changed += itemCount }
        override fun onChanged() { changed++ }
    }

    @Test
    fun renamedRowIsRedrawn() {
        val items = mutableListOf(entry("a", "Old name"))
        val adapter = SkinAdapter(items, {}, {})
        adapter.submit(items.toList())

        val recorder = Recorder()
        adapter.registerAdapterDataObserver(recorder)

        // The library renames the entry in place, which is what the screen does too.
        items[0].name = "New name"
        adapter.submit(items.toList())

        assertTrue(
            "the row was not redrawn after a rename, so the list still shows the old name",
            recorder.changed > 0
        )
    }

    @Test
    fun applyingASkinRedrawsTheRow() {
        val items = mutableListOf(entry("b", "Skin"))
        val adapter = SkinAdapter(items, {}, {})
        adapter.submit(items.toList())

        val recorder = Recorder()
        adapter.registerAdapterDataObserver(recorder)

        items[0].appliedAccounts = mutableListOf("uuid-1")
        adapter.submit(items.toList())

        assertTrue("the row was not redrawn after the skin was applied", recorder.changed > 0)
    }

    @Test
    fun unchangedListDoesNotRedraw() {
        val items = mutableListOf(entry("c", "Same"))
        val adapter = SkinAdapter(items, {}, {})
        adapter.submit(items.toList())

        val recorder = Recorder()
        adapter.registerAdapterDataObserver(recorder)

        adapter.submit(items.toList())

        assertEquals("an unchanged list should not redraw anything", 0, recorder.changed)
    }
}
