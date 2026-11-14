package com.treelaunch.zalith

import com.treelaunch.zalith.feature.skin.CapeLibrary
import com.treelaunch.zalith.feature.skin.SkinLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests the read-only view of the accounts a library entry is applied to.
 *
 * The screen and the list adapter only read this, and they run on the user interface thread.
 * Reading through [SkinLibrary.Entry.accounts] would fill in a missing field as a side effect,
 * which mutates an entry while the library may be writing it, so the read path must not change
 * anything.
 */
class SkinEntryTest {

    @Test
    fun anEntryWithoutAccountsReadsAsEmpty() {
        val entry = SkinLibrary.Entry(id = "a", name = "Skin", fileName = "a.png")
        assertEquals(emptyList<String>(), entry.appliedTo())
    }

    @Test
    fun readingDoesNotCreateTheList() {
        val entry = SkinLibrary.Entry(id = "a", name = "Skin", fileName = "a.png")
        entry.appliedTo()
        assertEquals(
            "reading the applied accounts must not allocate the backing list",
            null,
            entry.appliedAccounts
        )
    }

    @Test
    fun theAppliedAccountsAreVisible() {
        val entry = SkinLibrary.Entry(
            id = "a", name = "Skin", fileName = "a.png",
            appliedAccounts = mutableListOf("uuid-1", "uuid-2")
        )
        assertEquals(listOf("uuid-1", "uuid-2"), entry.appliedTo())
    }

    /** The returned list is a copy, so a caller cannot change the library by accident. */
    @Test
    fun theReturnedListIsACopy() {
        val backing = mutableListOf("uuid-1")
        val entry = SkinLibrary.Entry(
            id = "a", name = "Skin", fileName = "a.png", appliedAccounts = backing
        )

        val read = entry.appliedTo()

        // A read-only list refuses the write instead of silently changing the library.
        assertTrue(
            "the list handed to the screen must not be writable",
            runCatching { (read as MutableList<String>).add("uuid-2") }.isFailure
        )
        assertEquals(listOf("uuid-1"), backing)
        assertTrue("uuid-2" !in backing)
    }

    @Test
    fun aCapeEntryBehavesTheSameWay() {
        val entry = CapeLibrary.Entry(id = "c", name = "Cape", fileName = "c.png")
        assertEquals(emptyList<String>(), entry.appliedTo())
        assertEquals(null, entry.appliedAccounts)
    }
}
