package sapienz.allison.disclab

import sapienz.allison.disclab.saves.SaveStore
import sapienz.allison.disclab.saves.StoredSave
import java.io.IOException

/**
 * Mock [SaveStore] in memory that holds [saves] by throw ID, [initial] at first, and adds each kept
 * save to [puts]. Every put throws [IOException] while [failWrites] is true.
 */
class FakeSaveStore(initial: List<StoredSave> = emptyList(), var failWrites: Boolean = false) : SaveStore {
    /** The kept saves by throw ID. */
    val saves = LinkedHashMap<String, StoredSave>().apply { initial.forEach { put(it.throwId, it) } }

    /** The saves kept so far, in order. */
    val puts = mutableListOf<StoredSave>()

    override fun all() = saves.values.sortedBy { it.queuedAtMs }

    override fun put(save: StoredSave) {
        if (failWrites) throw IOException("disk full")
        puts += save
        saves[save.throwId] = save
    }

    override fun remove(throwId: String) {
        saves.remove(throwId)
    }
}
