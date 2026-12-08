package com.xaarlox.keytlin.ui.screens.vault

import com.xaarlox.keytlin.domain.models.VaultEntry

/** [label] is shown in the sort menu and above the list */
enum class VaultSortOrder(val label: String) {
    TITLE("Title (A–Z)"),
    DATE_MODIFIED("Last modified"),
    DATE_CREATED("Date created");

    fun displayedDate(entry: VaultEntry): Long =
        if (this == DATE_MODIFIED) entry.modifiedAt else entry.createdAt
}

data class VaultListUiState(
    val entries: List<VaultEntry> = emptyList(),
    val query: String = "",
    val isSearchActive: Boolean = false,
    val sortOrder: VaultSortOrder = VaultSortOrder.TITLE,
    val isLoading: Boolean = true,
    val errorMessage: String? = null
) {
    val isEmpty: Boolean get() = !isLoading && entries.isEmpty()
}