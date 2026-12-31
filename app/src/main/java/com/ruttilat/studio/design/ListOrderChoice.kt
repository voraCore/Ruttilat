package com.ruttilat.studio.design

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ruttilat.studio.R
import com.ruttilat.studio.data.ListOrder
import com.ruttilat.studio.data.say

/** The order of one list, remembered on the device after it is chosen. */
@Composable
internal fun rememberListOrder(list: String, offered: List<ListOrder>): MutableState<ListOrder> {
    val context = LocalContext.current
    return remember(list) { mutableStateOf(ListOrder.of(context, list, offered)) }
}

/** The present order by its name, and the others under it. */
@Composable
internal fun ListOrderChoice(list: String, offered: List<ListOrder>, order: ListOrder, onOrder: (ListOrder) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val described = say(R.string.order_of_list, order.label)
    Box(modifier) {
        FilterWord(order.label, false, { open = true }, Modifier.testTag("order-$list").semantics { contentDescription = described }, Icons.AutoMirrored.Outlined.Sort, trailing = Icons.Outlined.ArrowDropDown)
        OptionMenu(open, offered.map { it to it.label }, order, "order", { open = false }, name = { it.name.lowercase() }) { one -> ListOrder.keep(context, list, one); onOrder(one) }
    }
}
