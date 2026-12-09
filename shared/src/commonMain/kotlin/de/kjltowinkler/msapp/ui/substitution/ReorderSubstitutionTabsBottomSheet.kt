package de.kjltowinkler.msapp.ui.substitution

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import de.kjltowinkler.msapp.ui.components.ReorderTabsBottomSheet
import de.kjltowinkler.msapp.ui.components.loadEnumTabOrder
import de.kjltowinkler.msapp.ui.components.saveEnumTabOrder

private const val KEY_SUBSTITUTION_TAB_ORDER = "substitution_tab_order"

fun loadSubstitutionTabOrder(): List<SubstitutionFilter> =
    loadEnumTabOrder(KEY_SUBSTITUTION_TAB_ORDER, SubstitutionFilter.entries)

fun saveSubstitutionTabOrder(order: List<SubstitutionFilter>) =
    saveEnumTabOrder(KEY_SUBSTITUTION_TAB_ORDER, order)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReorderSubstitutionTabsBottomSheet(
    currentOrder: List<SubstitutionFilter>,
    onOrderChanged: (List<SubstitutionFilter>) -> Unit,
    onDismissRequest: () -> Unit,
    onSelectTab: (SubstitutionFilter) -> Unit,
    useMaterialYou: Boolean = true,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    ReorderTabsBottomSheet(
        currentOrder = currentOrder,
        tabKey = { it.name },
        tabLabel = { it.label },
        tabHasStar = { it.hasStar },
        onOrderChanged = {
            saveSubstitutionTabOrder(it)
            onOrderChanged(it)
        },
        onDismissRequest = onDismissRequest,
        onSelectTab = onSelectTab,
        useMaterialYou = useMaterialYou,
        sheetState = sheetState
    )
}
