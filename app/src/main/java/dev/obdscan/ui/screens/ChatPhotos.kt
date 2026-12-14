package dev.obdscan.ui.screens

import android.content.ActivityNotFoundException
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.obdscan.ui.theme.TextDim
import dev.obdscan.ui.theme.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Composer photo button: "Take photo" opens the phone's camera app (no camera permission needed –
 * the camera app takes the picture), "Choose from gallery" the system photo picker (no storage permission).
 * [onPicked] gets the image and, for camera shots, the temporary file to delete after import.
 */
@Composable
fun PhotoButton(enabled: Boolean, onPicked: (Uri, File?) -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    // Survives the activity being recreated while the camera app is in front.
    var shotPath by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = shotPath?.let(::File) ?: return@rememberLauncherForActivityResult
        shotPath = null
        if (ok && f.length() > 0) onPicked(Uri.fromFile(f), f) else f.delete()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPicked(uri, null)
    }
    Box {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled) { menu = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.AddAPhoto, "Attach a photo", tint = TextDim, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Take photo") }, leadingIcon = { Icon(Icons.Filled.PhotoCamera, null) }, onClick = {
                menu = false
                val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
                val f = File(dir, "shot-${System.currentTimeMillis()}.jpg")
                shotPath = f.path
                try {
                    camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f))
                } catch (e: ActivityNotFoundException) {
                    shotPath = null
                    Toast.makeText(ctx, "No camera app found", Toast.LENGTH_SHORT).show()
                }
            })
            DropdownMenuItem(text = { Text("Choose from gallery") }, leadingIcon = { Icon(Icons.Filled.PhotoLibrary, null) }, onClick = {
                menu = false
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
        }
    }
}

/** Thumbnails of the photos waiting to be sent, each with a remove button. */
@Composable
fun PendingPhotos(names: List<String>, file: (String) -> File, onRemove: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 6.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { name ->
            Box {
                ChatPhoto(file(name), Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)), 192)
                Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(22.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f)).clickable { onRemove(name) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, "Remove photo", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

/** Photos above a sent message; tap one to see it full screen. */
@Composable
fun MessagePhotos(names: List<String>, file: (String) -> File, size: Dp = 140.dp) {
    var open by remember { mutableStateOf<String?>(null) }
    Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEach { name ->
            ChatPhoto(file(name), Modifier.size(if (names.size == 1) size + 60.dp else size).clip(RoundedCornerShape(18.dp))
                .clickable { open = name }, 512)
        }
    }
    open?.let { name ->
        Dialog({ open = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { open = null }, contentAlignment = Alignment.Center) {
                ChatPhoto(file(name), Modifier.fillMaxWidth(), 2048, ContentScale.Fit)
            }
        }
    }
}

/** Decodes the photo off the main thread at about [maxPx] on the long side. */
@Composable
fun ChatPhoto(file: File, modifier: Modifier, maxPx: Int, scale: ContentScale = ContentScale.Crop) {
    val bmp by produceState<ImageBitmap?>(null, file.path, maxPx) {
        value = withContext(Dispatchers.IO) { decode(file, maxPx) }
    }
    val b = bmp
    if (b != null) Image(b, "Photo", modifier, contentScale = scale)
    else Box(modifier.glass(RoundedCornerShape(14.dp)))
}

private fun decode(file: File, maxPx: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var s = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (s * 2) >= maxPx) s *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
}.getOrNull()
