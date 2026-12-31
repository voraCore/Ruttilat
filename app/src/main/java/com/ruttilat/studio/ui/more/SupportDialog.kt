package com.ruttilat.studio.ui.more


import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppSupport
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Line
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatMark
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.TextButton

@Composable
internal fun SupportDialog(onDismiss: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    var copyMessage by rememberSaveable { mutableStateOf<String?>(null) }
    RuttilatSheet(onDismiss, title = say(R.string.support_development_ruttilat)) {
        SupportDialogContent(scrollState, "support-ruttilat-dialog", copyMessage) {
            Text(say(R.string.support_is_optional), Modifier.padding(horizontal = 4.dp).padding(bottom = 8.dp).testTag("support-optional"), style = MaterialTheme.typography.bodyMedium, color = Muted)
            SupportRow(say(R.string.buy_me_coffee), SupportIcons.Coffee, "support-buy-me-a-coffee") {
                SupportActions.open(context, AppSupport.BUY_ME_A_COFFEE)
                    .onFailure { onMessage(say(R.string.buy_me_coffee_could_not_opened)) }
            }
            if (AppSupport.BINANCE_ID.isNotBlank()) SupportRow("Binance", SupportIcons.Binance, "support-binance",
                subtitle = say(R.string.copy_id, AppSupport.BINANCE_ID),
                trailing = { Icon(Icons.Outlined.ContentCopy, null) }) {
                SupportActions.copyText(context, "Binance ID", AppSupport.BINANCE_ID)
                    .onSuccess {
                        onDismiss()
                        onMessage(say(R.string.binance_id_copied))
                    }
                    .onFailure { onMessage(say(R.string.binance_id_could_not_copied)) }
            }
            if (AppSupport.REDOTPAY_ID.isNotBlank()) SupportRow("RedotPay", Icons.Outlined.ContentCopy, "support-redotpay", subtitle = say(R.string.copy_id, AppSupport.REDOTPAY_ID)) {
                copyMessage = SupportActions.copyText(context, "RedotPay ID", AppSupport.REDOTPAY_ID).fold(
                    onSuccess = { say(R.string.redotpay_id_copied) },
                    onFailure = { say(R.string.redotpay_id_could_not_copied) },
                )
            }
            if (AppSupport.PAYMENT_EMAIL.isNotBlank()) SupportRow("PayPal", Icons.Outlined.ContentCopy, "support-payment-email", subtitle = say(R.string.copy_email_address, AppSupport.PAYMENT_EMAIL)) {
                copyMessage = SupportActions.copyText(context, "PayPal", AppSupport.PAYMENT_EMAIL).fold(
                    onSuccess = { say(R.string.email_address_copied) },
                    onFailure = { say(R.string.email_address_could_not_copied) },
                )
            }
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 8.dp))
                Text(say(R.string.bank_donation), Modifier.padding(horizontal = 4.dp).testTag("support-bank-contact"), style = MaterialTheme.typography.bodyMedium, color = Ink)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { SupportActions.open(context, AppSupport.INSTAGRAM)
                            .onFailure { onMessage(say(R.string.instagram_could_not_opened)) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("support-other-instagram"),
                    ) { Text(say(R.string.developers_account_instagram)) }
                    TextButton(
                        onClick = { SupportActions.open(context, AppSupport.DISCORD)
                            .onFailure { onMessage(say(R.string.discord_could_not_opened)) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("support-other-discord"),
                    ) { Text("Discord") }
                }
            }
        }
    }
}

@Composable
private fun SupportDialogContent(
    scrollState: ScrollState,
    tag: String,
    copyMessage: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(scrollState).testTag(tag), content = content)
        copyMessage?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = Ink,
                modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** The logo, drawn when the page opens. */
@Composable
internal fun AboutRuttilatIcon(size: androidx.compose.ui.unit.Dp = 88.dp) = RuttilatMark(Modifier.size(size).testTag("about-ruttilat-icon"))

@Composable
private fun SupportRow(title: String, icon: ImageVector, tag: String, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).testTag(tag).heightIn(min = 60.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconSeat(icon, size = 40.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) }
        }
        trailing?.invoke()
    }
}
