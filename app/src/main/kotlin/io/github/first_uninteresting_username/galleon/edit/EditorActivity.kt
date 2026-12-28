package io.github.first_uninteresting_username.galleon.edit

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.core.content.IntentCompat
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.editor.EditorMode
import io.github.first_uninteresting_username.galleon.editor.EditorScreen
import io.github.first_uninteresting_username.galleon.editor.SaveOptions
import io.github.first_uninteresting_username.galleon.media.ImageFiles
import io.github.first_uninteresting_username.galleon.ui.GalleonTheme
import kotlinx.coroutines.launch

/** Opens the editor from the gallery. Returns the MediaStore ID of the saved image, if any. */
class EditImage : ActivityResultContract<Uri, Long?>() {
    override fun createIntent(context: Context, input: Uri): Intent =
        Intent(Intent.ACTION_EDIT, input, context, EditorActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): Long? =
        intent?.data?.let(ImageFiles::mediaId)
}

/** The editor, opened by the gallery, by a screenshot's edit button or by sharing an image. */
class EditorActivity : ComponentActivity() {
    private val viewModel by viewModels<EditorViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        viewModel.open(
            if (intent.action == Intent.ACTION_SEND) {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.data
            },
            // Sent by newer Android versions, but not documented.
            startMode = if (intent.getStringExtra("edit_source") == "screenshot") {
                EditorMode.Markup
            } else {
                EditorMode.Adjust
            },
        )
        setContent {
            GalleonTheme(dark = true) { Editor() }
        }
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun Editor() {
        val error = viewModel.error
        LaunchedEffect(error) {
            if (error != null) {
                showMessage(error)
                viewModel.error = null
                if (viewModel.couldNotOpen) finish()
            }
        }
        val result = viewModel.result
        LaunchedEffect(result) { result?.let { (kind, saved) -> finishWith(kind, saved) } }

        val save = rememberSave()
        val session = viewModel.session
        val editor = viewModel.editor
        if (session == null || editor == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ComposeColor.Black),
                contentAlignment = Alignment.Center,
            ) { LoadingIndicator() }
        } else {
            EditorScreen(
                state = editor,
                saved = session.document,
                options = SaveOptions(
                    canOverwrite = session.overwriteFormat != null,
                    canRevert = session.canRevert,
                ),
                isSaving = viewModel.isSaving,
                onSaveCopy = { save(SaveKind.Copy) },
                onOverwrite = { save(SaveKind.Overwrite) },
                onRevert = { save(SaveKind.Revert) },
                onClose = ::finish,
            )
        }
    }

    /** Saves after asking for whatever that needs. */
    @Composable
    private fun rememberSave(): (SaveKind) -> Unit {
        var pending by rememberSaveable { mutableStateOf<SaveKind?>(null) }
        val scope = rememberCoroutineScope()
        val writeAccess = rememberLauncherForActivityResult(StartIntentSenderForResult()) {
            if (it.resultCode == RESULT_OK) pending?.let(viewModel::save)
            pending = null
        }
        fun afterLocation(kind: SaveKind) {
            if (kind == SaveKind.Copy) {
                viewModel.save(kind)
                return
            }
            scope.launch {
                val request = viewModel.writeRequest()
                if (request == null) {
                    viewModel.save(kind)
                } else {
                    pending = kind
                    writeAccess.launch(IntentSenderRequest.Builder(request).build())
                }
            }
        }
        // Saving works without the location, so the answer doesn't matter here.
        val location = rememberLauncherForActivityResult(RequestPermission()) {
            pending?.let(::afterLocation)
        }
        return { kind ->
            if (kind != SaveKind.Revert && viewModel.shouldRequestLocation()) {
                pending = kind
                location.launch(ACCESS_MEDIA_LOCATION)
            } else {
                afterLocation(kind)
            }
        }
    }

    private fun finishWith(kind: SaveKind, saved: SavedEdit) {
        showMessage(
            when {
                saved.lostHdr -> R.string.saved_without_hdr
                saved.mayLackLocation -> R.string.saved_without_location
                kind == SaveKind.Copy -> R.string.copy_saved
                kind == SaveKind.Overwrite -> R.string.changes_saved
                else -> R.string.original_restored
            },
        )
        val data = Intent().setData(saved.uri)
        // Only a new copy is Galleon's to pass on.
        if (kind == SaveKind.Copy) data.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        setResult(RESULT_OK, data)
        finish()
    }

    private fun showMessage(message: Int) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
