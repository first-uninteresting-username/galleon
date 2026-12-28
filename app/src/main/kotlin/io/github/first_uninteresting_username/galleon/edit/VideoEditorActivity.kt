package io.github.first_uninteresting_username.galleon.edit

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.editor.video.VideoEditorScreen
import io.github.first_uninteresting_username.galleon.editor.video.VideoOutput
import io.github.first_uninteresting_username.galleon.media.VideoLibrary
import io.github.first_uninteresting_username.galleon.ui.GalleonTheme

/** Edits one video or joins several. Returns the MediaStore ID of the saved video or GIF, if any. */
class EditVideos : ActivityResultContract<List<Uri>, Long?>() {
    override fun createIntent(context: Context, input: List<Uri>): Intent =
        Intent(Intent.ACTION_SEND_MULTIPLE, null, context, VideoEditorActivity::class.java)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(input))

    override fun parseResult(resultCode: Int, intent: Intent?): Long? =
        intent?.data?.let(VideoLibrary::idOf)

    companion object {
        /** Far more than anyone joins on a phone, but few enough to keep in memory. */
        const val MAX = 100
    }
}

/** The video editor, opened by the gallery, by another app's edit button or by sharing videos. */
class VideoEditorActivity : ComponentActivity() {
    private val viewModel by viewModels<VideoEditorViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        viewModel.open(videosIn(intent).take(EditVideos.MAX))
        setContent {
            GalleonTheme(dark = true) { Editor() }
        }
    }

    private fun videosIn(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND ->
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> listOfNotNull(intent.data)
    }

    override fun onStart() {
        super.onStart()
        viewModel.setWatching(true)
    }

    override fun onStop() {
        viewModel.setWatching(false)
        super.onStop()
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
        val saving by viewModel.save.collectAsStateWithLifecycle(null)
        LaunchedEffect(saving is VideoSave.Running, saving == null) { react(saving) }

        val editor = viewModel.editor
        val opened = viewModel.opened
        if (editor == null || opened == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ComposeColor.Black),
                contentAlignment = Alignment.Center,
            ) { LoadingIndicator() }
            return
        }
        val addVideos = rememberLauncherForActivityResult(PickMultipleVisualMedia(maxItems = MAX_ADDED)) {
            if (it.isNotEmpty()) viewModel.addVideos(it)
        }
        val addMusic = rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null) viewModel.addMusic(uri)
        }
        VideoEditorScreen(
            state = editor,
            opened = opened,
            exporter = viewModel.exporter,
            savingProgress = (saving as? VideoSave.Running)?.progress,
            onSave = rememberSave(),
            onCancelSaving = viewModel::cancelSaving,
            onAddVideos = { addVideos.launch(PickVisualMediaRequest(VideoOnly)) },
            // Some apps list music under a type of its own.
            onAddMusic = { addMusic.launch(arrayOf("audio/*", "application/ogg")) },
            onClose = ::finish,
        )
    }

    /** Saves after asking for the location and for showing progress outside the app. */
    @Composable
    private fun rememberSave(): (VideoOutput) -> Unit {
        var pending by remember { mutableStateOf<VideoOutput?>(null) }
        // Saving works without either, so the answers don't matter here.
        val permissions = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
            pending?.let(viewModel::save)
            pending = null
        }
        return { output ->
            val missing = listOfNotNull(
                ACCESS_MEDIA_LOCATION.takeIf { viewModel.shouldRequestLocation() },
                POST_NOTIFICATIONS.takeIf { checkSelfPermission(it) != PERMISSION_GRANTED },
            )
            if (missing.isEmpty()) {
                viewModel.save(output)
            } else {
                pending = output
                permissions.launch(missing.toTypedArray())
            }
        }
    }

    private fun react(status: VideoSave.Status?) {
        when (status) {
            is VideoSave.Done -> {
                showMessage(if (status.lacksLocation) R.string.saved_without_location else R.string.copy_saved)
                setResult(
                    RESULT_OK,
                    Intent().setDataAndType(status.uri, status.mimeType)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
                viewModel.forgetSave()
                finish()
            }
            is VideoSave.Failed -> {
                showMessage(if (status.needsSpace) R.string.not_enough_space else R.string.cannot_save_video)
                viewModel.forgetSave()
            }
            VideoSave.Cancelled -> viewModel.forgetSave()
            is VideoSave.Running, null -> {}
        }
    }

    private fun showMessage(message: Int) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val MAX_ADDED = 50
    }
}
