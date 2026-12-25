package `in`.ac.soet.connect.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.ac.soet.connect.R

/**
 * Minimal in-app progress surface for active downloads on the Website tab.
 * Library and History tabs show the full document and download record details.
 */
@Composable
fun DownloadStatusBanner(
    downloads: List<DownloadItem>,
    modifier: Modifier = Modifier,
) {
    if (downloads.isEmpty()) return
    val single = downloads.singleOrNull()
    val totalKnown = downloads.isNotEmpty() && downloads.all { (it.totalBytes ?: 0L) > 0L }
    val totalBytes = if (totalKnown) downloads.sumOf { it.totalBytes ?: 0L } else null
    val downloadedBytes = downloads.sumOf { it.bytesDownloaded }
    val progress = if (totalBytes != null && totalBytes > 0L) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (single != null) {
                    val name = single.fileName
                    val total = single.totalBytes
                    val label = when {
                        name == null && single.status == DownloadStatus.QUEUED ->
                            stringResource(R.string.download_queued_preparing)
                        name == null -> stringResource(R.string.download_progress_preparing)
                        total != null && total > 0L -> {
                            val percent = ((single.bytesDownloaded * 100L) / total).coerceIn(0L, 100L)
                            stringResource(R.string.download_progress_single, name, percent)
                        }
                        else -> stringResource(R.string.download_progress_unknown, name)
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    val label = if (totalBytes != null && totalBytes > 0L) {
                        val percent = ((downloadedBytes * 100L) / totalBytes).coerceIn(0L, 100L)
                        pluralStringResource(
                            R.plurals.download_progress_multiple_percent,
                            downloads.size,
                            downloads.size,
                            percent,
                        )
                    } else {
                        pluralStringResource(
                            R.plurals.download_progress_multiple,
                            downloads.size,
                            downloads.size,
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
