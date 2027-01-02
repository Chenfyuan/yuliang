package app.yuanque.data

/**
 * 用户自己排的顺序。[order] 里写的是 [key]，没排过的跟在后面，照原来的先后。
 * 首页、小组件、时间轴和桌边画面都用同一个顺序，眼睛不用每处重新找。
 */
object Order {
    fun <T> of(items: List<T>, order: List<String>, id: (T) -> String): List<T> {
        if (order.isEmpty()) return items
        val at = order.withIndex().associate { it.value to it.index }
        return items.sortedBy { at[id(it)] ?: Int.MAX_VALUE }
    }
}
