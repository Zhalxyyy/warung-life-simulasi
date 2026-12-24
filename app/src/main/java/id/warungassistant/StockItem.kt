
package id.warungassistant

data class StockItem(
    val name: String,
    val current: Int,
    val minimum: Int,
    val target: Int
) {
    val needsRestock: Boolean get() = current <= minimum
    val amountToAdd: Int get() = (target - current).coerceAtLeast(0)
}
