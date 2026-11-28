package com.sidekick.app.data

/**
 * In-memory conversation history storing the last [maxTurns] user/assistant exchanges
 * so the user can ask follow-ups like "why?" or "what next?" without taking a new screenshot.
 */
data class ConversationTurn(
    val userMessage: String,
    val assistantReply: String,
    val headline: String? = null,
    val steps: List<String> = emptyList(),
    val positionHint: String? = null,
    val answeredByBackupModel: String? = null,
    val contextLabel: String? = null,
    val skillId: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

class ConversationMemory(
    private val maxTurns: Int = DEFAULT_MAX_TURNS
) {
    private val turns = ArrayDeque<ConversationTurn>()

    @Synchronized
    fun addTurn(turn: ConversationTurn) {
        turns.addLast(turn)
        while (turns.size > maxTurns) {
            turns.removeFirst()
        }
    }

    @Synchronized
    fun getTurns(): List<ConversationTurn> = turns.toList()

    @Synchronized
    fun isEmpty(): Boolean = turns.isEmpty()

    @Synchronized
    fun size(): Int = turns.size

    @Synchronized
    fun clear() {
        turns.clear()
    }

    companion object {
        const val DEFAULT_MAX_TURNS = 5
    }
}
