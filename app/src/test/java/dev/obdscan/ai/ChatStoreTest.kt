package dev.obdscan.ai

import dev.obdscan.ui.ChatMsg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val msgs = listOf(
        ChatMsg(true, "Why is my engine light on?", attachedData = true),
        ChatMsg(false, "Code **P0171** means the engine runs lean.\nCheck for vacuum leaks."),
        ChatMsg(true, "Is it safe to drive?"),
        ChatMsg(false, "Short trips are fine."),
    )

    @Test fun save_list_load_rename_delete() {
        val store = ChatStore(tmp.root)
        store.save(StoredChat("a", "Old", 1, 100, msgs.take(2)))
        store.save(StoredChat("b", "New", 2, 200, msgs))
        val list = store.list()
        assertEquals(listOf("b", "a"), list.map { it.id })            // newest first
        assertEquals(4, list[0].count)
        assertEquals("Short trips are fine.", list[0].preview)
        assertEquals("Code P0171 means the engine runs lean. Check for vacuum leaks.", list[1].preview)

        val b = store.load("b")!!
        assertEquals(msgs, b.messages)                                 // attachedData survives, streaming doesn't exist on disk
        assertTrue(b.messages[0].attachedData)

        store.rename("b", "  Engine light  ")
        assertEquals("Engine light", store.load("b")!!.title)
        store.delete("a")
        assertNull(store.load("a"))
        assertEquals(1, store.list().size)
    }

    @Test fun broken_file_is_skipped() {
        val store = ChatStore(tmp.root)
        tmp.newFile("junk.json").writeText("{not json")
        store.save(StoredChat("ok", "Fine", 1, 1, msgs))
        assertEquals(listOf("ok"), store.list().map { it.id })
    }

    @Test fun titles() {
        assertEquals("Why is my engine light on?", ChatStore.titleFrom("  Why is my\n engine light on?  "))
        val long = ChatStore.titleFrom("Analyse this vehicle data: summary, most likely causes ranked, checks to do next")
        assertTrue(long, long.length <= 48 && long.endsWith("…"))
        assertEquals("New chat", ChatStore.titleFrom("   "))
    }

    @Test fun recap_keeps_newest_turns_within_budget() {
        val full = ChatStore.recap(msgs)
        assertTrue(full.startsWith("User: Why is my engine light on?"))
        assertTrue(full.endsWith("Assistant: Short trips are fine."))
        assertFalse(full.contains("**"))
        val small = ChatStore.recap(msgs, maxChars = 60)
        assertEquals("User: Is it safe to drive?\nAssistant: Short trips are fine.", small)
    }
}
