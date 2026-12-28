package io.github.first_uninteresting_username.galleon.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.media.MediaChange
import io.github.first_uninteresting_username.galleon.media.MediaItem
import io.github.first_uninteresting_username.galleon.media.MediaRepository

// Android limits how much one intent can carry.
private const val MAX_SHARED = 500

fun share(context: Context, items: List<MediaItem>) {
    if (items.size > MAX_SHARED) {
        val message = context.resources.getQuantityString(R.plurals.share_limit, MAX_SHARED, MAX_SHARED)
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        return
    }
    val uris = ArrayList(items.map(MediaItem::uri))
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    intent.type = when {
        items.size == 1 -> items.single().mimeType
        items.all(MediaItem::isVideo) -> "video/*"
        items.none(MediaItem::isVideo) -> "image/*"
        else -> "*/*"
    }
    intent.clipData = ClipData.newRawUri(null, uris.first()).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}

/** Asks Android to change items, one system dialog after another if there are very many. */
@Composable
fun rememberMediaChanger(
    repository: MediaRepository,
    onChanged: () -> Unit = {},
): (MediaChange, List<MediaItem>) -> Unit {
    var pending by remember { mutableStateOf(emptyList<PendingIntent>()) }
    val launcher = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        pending = if (result.resultCode == Activity.RESULT_OK) {
            pending.drop(1).also { if (it.isEmpty()) onChanged() }
        } else {
            emptyList()
        }
    }
    val next = pending.firstOrNull()
    LaunchedEffect(next) {
        if (next != null) launcher.launch(IntentSenderRequest.Builder(next).build())
    }
    return { change, items -> pending = repository.requests(change, items.map(MediaItem::uri)) }
}

/** The buttons for what can be done with [items]. */
@Composable
fun MediaActionButtons(
    items: List<MediaItem>,
    inTrash: Boolean,
    change: (MediaChange, List<MediaItem>) -> Unit,
) {
    val context = LocalContext.current
    val enabled = items.isNotEmpty()
    if (inTrash) {
        ActionButton(R.drawable.ic_restore, R.string.restore, enabled) {
            change(MediaChange.Restore, items)
        }
        ActionButton(R.drawable.ic_delete, R.string.delete_forever, enabled) {
            change(MediaChange.Delete, items)
        }
    } else {
        val allFavorite = enabled && items.all(MediaItem::isFavorite)
        ActionButton(R.drawable.ic_share, R.string.share, enabled) { share(context, items) }
        ActionButton(
            icon = if (allFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_outline,
            label = if (allFavorite) R.string.remove_favorite else R.string.add_favorite,
            enabled = enabled,
        ) {
            change(if (allFavorite) MediaChange.Unfavorite else MediaChange.Favorite, items)
        }
        ActionButton(R.drawable.ic_trash, R.string.move_to_trash, enabled) {
            change(MediaChange.Trash, items)
        }
    }
}

@Composable
fun ActionButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), stringResource(label))
    }
}
