package com.libre.metabolic.data.local

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TacoKnowledgeBase @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val text: String by lazy {
        runCatching {
            context.assets.open("knowledge_base.txt").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    fun search(query: String, contextSize: Int = 250): String {
        if (text.isBlank()) return ""
        val lowerText = text.lowercase()
        val words = query.lowercase().split(" ").filter { it.length > 3 }
        val results = mutableListOf<String>()

        for (word in words.take(3)) {
            val idx = lowerText.indexOf(word)
            if (idx != -1) {
                val start = (idx - contextSize).coerceAtLeast(0)
                val end = (idx + word.length + contextSize).coerceAtMost(text.length)
                results += "[...${text.substring(start, end).replace("\n", " ")}...]"
            }
        }
        return if (results.isEmpty()) "" else "Tabela TACO:\n" + results.joinToString("\n")
    }
}
