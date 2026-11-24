package com.libre.metabolic.data.local

import android.content.Context
import com.libre.metabolic.data.local.db.TacoChunkEntity
import com.libre.metabolic.data.local.db.TacoDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TacoKnowledgeBase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tacoDao: TacoDao
) {
    private val indexMutex = Mutex()
    @Volatile
    private var isIndexed = false

    private suspend fun ensureIndexed() {
        if (isIndexed) return
        indexMutex.withLock {
            if (isIndexed) return
            if (tacoDao.countChunks() > 0) {
                isIndexed = true
                return
            }

            withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open("knowledge_base.txt").bufferedReader().use { reader ->
                        val buffer = StringBuilder()
                        val batch = mutableListOf<TacoChunkEntity>()

                        while (true) {
                            val line = reader.readLine() ?: break
                            val clean = line.trim()
                            if (clean.isNotEmpty()) {
                                buffer.append(clean).append(' ')
                                if (buffer.length >= 450) {
                                    batch += TacoChunkEntity(content = buffer.toString().trim())
                                    buffer.clear()
                                    if (batch.size >= 200) {
                                        tacoDao.insertChunks(batch.toList())
                                        batch.clear()
                                    }
                                }
                            }
                        }
                        if (buffer.isNotEmpty()) {
                            batch += TacoChunkEntity(content = buffer.toString().trim())
                        }
                        if (batch.isNotEmpty()) {
                            tacoDao.insertChunks(batch)
                        }
                    }
                }.onSuccess {
                    isIndexed = true
                }
            }
        }
    }

    suspend fun search(query: String): String = withContext(Dispatchers.IO) {
        ensureIndexed()
        val tokens = query.lowercase()
            .replace(Regex("[^a-z0-9áéíóúâêôãõç\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 3 }
            .distinct()
            .take(3)

        if (tokens.isEmpty()) return@withContext ""

        val ftsQuery = tokens.joinToString(" OR ") { "${it}*" }
        val matches = runCatching { tacoDao.searchFts(ftsQuery) }.getOrDefault(emptyList())
        if (matches.isEmpty()) "" else "Tabela TACO:\n" + matches.joinToString("\n") { "[...$it...]" }
    }
}
