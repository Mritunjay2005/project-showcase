package `in`.ac.soet.connect.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
 * Non-editable developer credit section rendered inside the native Settings screen.
 *
 * Credits are rendered by the app's Compose shell, never injected into or affected by the
 * website loaded in the WebView. The support email opens an Android email intent and shows a
 * message when no email application is available.
 */
@Composable
fun DeveloperCreditsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val emailActionLabel = stringResource(R.string.developer_credits_email_action)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.developer_credits_created_by),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = DeveloperCredits.DEVELOPER_NAME,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.developer_credits_support),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = DeveloperCredits.SUPPORT_EMAIL,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier
                    .clickable(
                        onClickLabel = emailActionLabel,
                        role = Role.Button,
                        onClick = { sendSupportEmail(context) },
                    )
                    .padding(vertical = 4.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(
                    R.string.developer_credits_special_thanks,
                    DeveloperCredits.SPECIAL_THANKS_NAME,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
