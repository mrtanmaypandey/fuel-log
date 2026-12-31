package app.fuellog.ui.common

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.fuellog.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Take or choose one photo. [onPhoto] gets the new file name (already copied into the photos folder),
 * or null when removed. Needs no permission: the camera app and the system photo picker do the asking.
 */
@Composable
fun PhotoField(photo: String?, label: String, onPhoto: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pair<java.io.File, Uri>?>(null) }
    var viewing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun importUri(uri: Uri, after: () -> Unit = {}) {
        busy = true
        scope.launch {
            val name = withContext(Dispatchers.IO) { Photos.import(context, uri) }
            after()
            busy = false
            if (name != null) onPhoto(name)
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val p = pending
        pending = null
        if (ok && p != null) importUri(p.second) { p.first.delete() } else p?.first?.delete()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) importUri(uri)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (photo != null) {
            val bmp by produceState<android.graphics.Bitmap?>(null, photo) {
                value = withContext(Dispatchers.IO) { Photos.thumbnail(context, photo) }
            }
            val b = bmp
            if (b != null) {
                Image(
                    b.asImageBitmap(), contentDescription = stringResource(R.string.photo_view),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)).clickable { viewing = true },
                )
            } else if (!Photos.exists(context, photo)) {
                // Synced from the other phone: the record knows a photo exists, the picture stayed there.
                Text(stringResource(R.string.photo_on_other_device), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            app.fuellog.ui.theme.GlassButton(
                enabled = !busy,
                onClick = {
                    val t = Photos.cameraTarget(context)
                    pending = t
                    runCatching { camera.launch(t.second) }.onFailure { pending = null }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.photo_take))
            }
            app.fuellog.ui.theme.GlassButton(
                enabled = !busy,
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(AppIcons.Photo, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.photo_choose))
            }
        }
        if (photo != null) {
            TextButton(onClick = { onPhoto(null) }, modifier = Modifier.height(48.dp)) {
                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.photo_remove))
            }
        }
        Text(stringResource(R.string.photo_private_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (viewing && photo != null) {
        Dialog(onDismissRequest = { viewing = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val big by produceState<android.graphics.Bitmap?>(null, photo) {
                value = withContext(Dispatchers.IO) { Photos.thumbnail(context, photo, side = 1600) }
            }
            big?.let {
                Image(
                    it.asImageBitmap(), contentDescription = stringResource(R.string.photo_view),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().clickable { viewing = false },
                )
            }
        }
    }
}
