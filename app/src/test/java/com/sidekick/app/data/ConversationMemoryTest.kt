package com.sidekick.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationMemoryTest {

    @Test
    fun retainsOnlyLastFiveTurns() {
        val memory = ConversationMemory(maxTurns = 5)
        for (i in 1..7) {
            memory.addTurn(ConversationTurn("Q$i", "A$i"))
        }
        val turns = memory.getTurns()
        assertEquals(5, turns.size)
        assertEquals("Q3", turns.first().userMessage)
        assertEquals("Q7", turns.last().userMessage)
    }

    @Test
    fun clearRemovesAllTurns() {
        val memory = ConversationMemory()
        memory.addTurn(ConversationTurn("Why?", "Because..."))
        memory.clear()
        assertTrue(memory.isEmpty())
        assertEquals(0, memory.size())
    }
}
