package `in`.ac.soet.connect.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.ui.DeveloperCredits

/**
 * Compact, permanent native footer with the developer credit and clickable support email.
 *
 * The footer is rendered by the app's Compose shell, never injected into or affected by the
 * website loaded in the WebView. The support email opens an Android email intent and shows a
 * message when no email application is available.
 */
@Composable
fun DeveloperCreditsFooter(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val emailActionLabel = stringResource(R.string.developer_credits_email_action)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                CreditLine(
                    label = stringResource(R.string.developer_credits_created_by),
                    value = DeveloperCredits.DEVELOPER_NAME,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.developer_credits_support),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = DeveloperCredits.SUPPORT_EMAIL,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clickable(
                                onClickLabel = emailActionLabel,
                                role = Role.Button,
                                onClick = { sendSupportEmail(context) },
                            )
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CreditLine(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun sendSupportEmail(context: Context) {
    val intent = Intent(
        Intent.ACTION_SENDTO,
        DeveloperCredits.supportMailtoUri().toUri(),
    ).apply {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        showNoEmailAppMessage(context)
    } catch (_: SecurityException) {
        showNoEmailAppMessage(context)
    }
}

private fun showNoEmailAppMessage(context: Context) {
    Toast.makeText(
        context,
        context.getString(R.string.developer_credits_email_unavailable),
        Toast.LENGTH_SHORT,
    ).show()
}
