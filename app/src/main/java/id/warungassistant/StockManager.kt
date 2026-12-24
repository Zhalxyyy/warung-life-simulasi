
package id.warungassistant

class StockManager(initialItems: List<StockItem> = emptyList()) {

    private val items = initialItems.toMutableList()

    fun getAll(): List<StockItem> {
        return items.toList()
    }

    fun addItem(item: StockItem): Boolean {
        if (items.any { it.name.equals(item.name, true) }) {
            return false
        }
        items.add(item)
        return true
    }

    fun updateStock(name: String, current: Int): Boolean {
        if (current < 0) return false

        val index = items.indexOfFirst {
            it.name.equals(name, true)
        }

        if (index == -1) return false

        items[index] = items[index].copy(current = current)
        return true
    }

    fun itemsNeedingRestock(): List<StockItem> {
        return items.filter {
            it.needsRestock && it.amountToAdd > 0
        }
    }

    // Dipanggil setelah pengguna menyetujui restock
    fun confirmRestock(name: String): Boolean {
        val index = items.indexOfFirst {
            it.name.equals(name, true)
        }

        if (index == -1) return false

        val item = items[index]

        if (!item.needsRestock || item.amountToAdd <= 0) {
            return false
        }

        items[index] = item.copy(
            current = item.target
        )

        return true
    }
}
