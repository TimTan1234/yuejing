package com.yuejing.reader.core.data.backup

/** 合并结果：需要插入或更新的记录。调用方据此写库。 */
data class MergePlan<T>(val upserts: List<T>)

object BackupMerge {
    fun <T> mergeById(local: List<T>, incoming: List<T>, id: (T) -> String, updatedAt: (T) -> Long): MergePlan<T> {
        val localById = local.associateBy(id)
        val upserts = LinkedHashMap<String, T>()
        for (record in incoming) {
            val key = id(record)
            val baseline = when {
                key in upserts -> upserts
                key in localById -> localById
                else -> null
            }
            if (baseline == null || updatedAt(record) > updatedAt(baseline.getValue(key))) {
                upserts[key] = record
            }
        }
        return MergePlan(upserts.values.toList())
    }

    fun mergeSessions(local: List<ReadingSessionDto>, incoming: List<ReadingSessionDto>): MergePlan<ReadingSessionDto> {
        val localById = local.associateBy { it.id }
        val upserts = LinkedHashMap<String, ReadingSessionDto>()
        for (record in incoming) {
            val existing = upserts[record.id] ?: localById[record.id]
            val merged = if (existing == null) {
                record
            } else {
                val latest = if (record.updatedAt > existing.updatedAt) record else existing
                latest.copy(durationSeconds = maxOf(existing.durationSeconds, record.durationSeconds))
            }
            if (merged != existing) upserts[record.id] = merged
        }
        return MergePlan(upserts.values.toList())
    }

    /** 书籍按 bookKey 匹配，返回要写入的书籍记录，以及因缺少文件而跳过的 bookKey。 */
    fun mergeBooks(local: List<BookDto>, incoming: List<BookDto>, hasFile: (bookKey: String) -> Boolean): BookMergePlan {
        val localByKey = local.associateBy { it.bookKey }
        val candidates = mergeById(local, incoming, BookDto::bookKey, BookDto::updatedAt).upserts
        val upserts = ArrayList<BookDto>()
        val newBookKeys = LinkedHashSet<String>()
        val skippedNoFile = LinkedHashSet<String>()
        for (record in candidates) {
            val key = record.bookKey
            val existing = localByKey[key]
            when {
                existing != null -> upserts.add(record.copy(id = existing.id))
                hasFile(key) -> {
                    upserts.add(record)
                    newBookKeys.add(key)
                }
                else -> skippedNoFile.add(key)
            }
        }
        return BookMergePlan(upserts, newBookKeys, skippedNoFile)
    }
}

data class BookMergePlan(val upserts: List<BookDto>, val newBookKeys: Set<String>, val skippedNoFile: Set<String>)
