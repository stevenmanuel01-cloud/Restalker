package com.restalker.mobile.core

/** 1.1.14 (owner, 2026-12-03: "a search bar function for the products list. Something that automatically pulls up a drop down list
 *  as the user is typing. Selecting an item would take you directly to the product page"). Every word typed must be in the
 *  product's name, its set, its year or its Amazon number (any order, upper or lower case, a part of a word is enough); a name that
 *  begins with what was typed comes first, then the watched ones, then by name. Pure: CoreTests. */
object Search {
    fun find(products: List<Product>, typed: String, max: Int = 6): List<Product> {
        val words = typed.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val q = words.joinToString(" ")
        fun hay(p: Product) = (p.label + " " + p.set + " " + p.year + " " + p.asin).lowercase()
        return products.filter { p -> val h = hay(p); words.all { h.contains(it) } }
            .sortedWith(compareBy<Product>({ !it.label.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().startsWith(q) }, { !it.watch }, { it.label.lowercase() }))
            .take(max)
    }
}
