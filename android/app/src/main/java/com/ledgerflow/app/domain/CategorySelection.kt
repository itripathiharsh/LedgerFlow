package com.ledgerflow.app.domain

/** A record can be filed under several categories: a main one plus the list they all belong to. */
object CategorySelection {
    /**
     * The list to save after editing a record. It is kept while the main category and the record's
     * type stay as they were; choosing something else replaces it.
     */
    fun listAfterEdit(originalMain: String?, originalList: String, chosenMain: String?, sameType: Boolean): String =
        if (sameType && chosenMain != null && chosenMain == originalMain && originalList.isNotBlank()) {
            originalList
        } else {
            chosenMain.orEmpty()
        }

    /** The categories in [list] besides the main one. */
    fun others(list: String, main: String?): List<String> =
        list.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != main }
}
