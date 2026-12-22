package top.colter.dynamic.util

/** 长度预算按 UTF-16 计算，截断点不能落在代理对中间。 */
internal fun String.truncateForDisplay(maxChars: Int, suffix: String = "…"): String {
    require(maxChars >= suffix.length)
    if (length <= maxChars) return this
    var end = maxChars - suffix.length
    if (end > 0 && this[end - 1].isHighSurrogate()) end--
    return take(end) + suffix
}
