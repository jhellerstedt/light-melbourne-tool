package com.jhellerstedt.melbourne.ui

fun bestGuesses(items: List<PickerItem>, query: String): List<PickerItem> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return items
    return items
        .mapNotNull { item ->
            val label = item.label.lowercase()
            val rank = when {
                label.startsWith(needle) -> 0
                label.split(Regex("\\s+|/")).any { it.startsWith(needle) } -> 1
                needle in label -> 2
                else -> null
            }
            rank?.let { it to item }
        }
        .sortedWith(compareBy({ it.first }, { it.second.label.lowercase() }))
        .map { it.second }
}
