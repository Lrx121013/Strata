package com.example.ui.screens.terminal

/**
 * Pure Kotlin state & history cursor controller mirroring MCSManager's `useCommandHistory`.
 * Supports Enter submit, DirectionUp / DirectionDown cycling, and recent-10 suggestions.
 */
class CommandInputState(
    initialHistory: List<String> = emptyList()
) {
    private var history: List<String> = initialHistory.distinct()
    private var cursorIndex: Int = -1
    private var draftBeforeHistory: String = ""

    var text: String = ""
        private set

    fun updateHistory(newHistory: List<String>) {
        history = newHistory.distinct()
        if (cursorIndex >= history.size) {
            cursorIndex = -1
        }
    }

    fun onValueChange(newValue: String) {
        text = newValue
        if (cursorIndex == -1) {
            draftBeforeHistory = newValue
        } else {
            cursorIndex = -1
        }
    }

    fun navigateUp(): String {
        if (history.isEmpty()) return text
        if (cursorIndex == -1) {
            draftBeforeHistory = text
            cursorIndex = 0
        } else if (cursorIndex < history.lastIndex) {
            cursorIndex++
        }
        text = history[cursorIndex]
        return text
    }

    fun navigateDown(): String {
        if (cursorIndex == -1) return text
        if (cursorIndex > 0) {
            cursorIndex--
            text = history[cursorIndex]
        } else {
            cursorIndex = -1
            text = draftBeforeHistory
        }
        return text
    }

    fun selectSuggestion(cmd: String): String {
        cursorIndex = -1
        text = cmd
        return text
    }

    fun consumeForSubmit(): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        text = ""
        draftBeforeHistory = ""
        cursorIndex = -1
        return trimmed
    }

    fun recentTen(): List<String> = history.take(10)
}
