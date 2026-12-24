package app.fuellog.domain

/** What a merge did to one kind of record. */
data class MergeCount(val added: Int = 0, val updated: Int = 0, val removed: Int = 0) {
    operator fun plus(o: MergeCount) = MergeCount(added + o.added, updated + o.updated, removed + o.removed)
    val changed get() = added + updated + removed
}

data class MergePlan<T>(val toWrite: List<T>, val count: MergeCount)

object Merge {
    /**
     * Last writer wins, per record: an incoming record is written if this device doesn't have it,
     * or has an older version (smaller updatedAt). Deletions travel as records with deletedAt set.
     */
    fun <T> plan(
        local: List<T>,
        incoming: List<T>,
        id: (T) -> String,
        updatedAt: (T) -> Long,
        deletedAt: (T) -> Long?,
    ): MergePlan<T> {
        val localById = local.associateBy(id)
        var added = 0; var updated = 0; var removed = 0
        val write = incoming.filter { inc ->
            val l = localById[id(inc)]
            when {
                l == null -> { if (deletedAt(inc) == null) added++; true }
                updatedAt(inc) > updatedAt(l) -> {
                    when {
                        deletedAt(inc) != null && deletedAt(l) == null -> removed++
                        deletedAt(inc) == null && deletedAt(l) != null -> added++
                        deletedAt(inc) == null -> updated++
                    }
                    true
                }
                else -> false
            }
        }
        return MergePlan(write, MergeCount(added, updated, removed))
    }
}
