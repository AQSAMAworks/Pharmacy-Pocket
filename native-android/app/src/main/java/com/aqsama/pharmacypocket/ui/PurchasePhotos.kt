package com.aqsama.pharmacypocket.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.aqsama.pharmacypocket.data.MAX_PHOTOS
import com.aqsama.pharmacypocket.data.PurchasePhoto
import java.io.File

internal class PhotoSource(val camera: () -> Unit, val gallery: () -> Unit)

/** Camera and gallery for invoices. Gallery picks keep the order they were tapped in: the agent numbers them the same way. */
@Composable
internal fun rememberPhotoSource(onPhotos: (List<Uri>) -> Unit): PhotoSource {
    val context = LocalContext.current
    val current by rememberUpdatedState(onPhotos)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = pending?.let(::File); pending = null
        if (taken && file != null && file.length() > 0) current(listOf(Uri.fromFile(file))) else file?.delete()
    }
    fun take() {
        val file = PocketShare.cameraFile(context); pending = file.path
        runCatching { camera.launch(PocketShare.uri(context, file)) }.onFailure { pending = null; Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show() }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) take() else Toast.makeText(context, "Allow the camera in Android settings, or choose from the gallery.", Toast.LENGTH_LONG).show()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { uris -> if (uris.isNotEmpty()) current(uris) }
    return PhotoSource(camera = {
        // The app declares the camera itself, so Android wants the permission even for the system camera.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) take() else permission.launch(Manifest.permission.CAMERA)
    }, gallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
}

@Composable
internal fun InvoicePicture(model: PurchasesModel, photo: PurchasePhoto, size: Int, description: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val bitmap by produceState<Bitmap?>(model.cached(photo, size), photo, size) { value = model.picture(photo, size) }
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        bitmap?.let { Image(it.asImageBitmap(), description, Modifier.fillMaxSize(), contentScale = scale) }
            ?: Box(contentAlignment = Alignment.Center) { AppIcon(AppSymbol.RECEIPT, description, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun PhotoStrip(model: PurchasesModel, photos: List<PurchasePhoto>, onOpen: (Int) -> Unit, onAdd: () -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(photos, key = { _, photo -> photo.id }) { index, photo ->
            Surface(onClick = { onOpen(index) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.animateItem()) {
                Box {
                    InvoicePicture(model, photo, 400, "Invoice photo ${index + 1}", Modifier.size(84.dp, 108.dp))
                    Surface(Modifier.align(Alignment.BottomStart).padding(5.dp), shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.62f), contentColor = Color.White) {
                        Text("${index + 1}", Modifier.padding(horizontal = 7.dp, vertical = 1.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        item(key = "add") {
            Surface(onClick = onAdd, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.primary) {
                Column(Modifier.size(84.dp, 108.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                    AppIcon(AppSymbol.PHOTO); Text("Add photo", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** Two fingers zoom, a double tap jumps in and out, one finger moves a zoomed page and otherwise turns to the next. */
@Composable
internal fun PhotoViewer(model: PurchasesModel, photos: List<PurchasePhoto>, start: Int, title: String, onRotate: (PurchasePhoto) -> Unit, onRemove: (PurchasePhoto) -> Unit, onDismiss: () -> Unit) {
    if (photos.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    var removing by remember { mutableStateOf<PurchasePhoto?>(null) }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pager = rememberPagerState(start.coerceIn(photos.indices)) { photos.size }
        var zoomed by remember { mutableStateOf(false) }
        Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
            Box {
                HorizontalPager(pager, userScrollEnabled = !zoomed, key = { photos.getOrNull(it)?.id ?: it }) { page ->
                    val photo = photos.getOrNull(page) ?: return@HorizontalPager
                    val bitmap by produceState<Bitmap?>(model.cached(photo, 400), photo) { value = model.picture(photo, 2400) }
                    var scale by remember(photo) { mutableFloatStateOf(1f) }
                    var offset by remember(photo) { mutableStateOf(Offset.Zero) }
                    if (page == pager.currentPage) SideEffect { zoomed = scale > 1.02f }
                    Box(Modifier.fillMaxSize().pointerInput(photo) {
                        detectTapGestures(onDoubleTap = { point ->
                            if (scale > 1.02f) { scale = 1f; offset = Offset.Zero }
                            else { scale = 2.8f; offset = (Offset(size.width / 2f, size.height / 2f) - point) * 1.8f }
                        })
                    }.pointerInput(photo) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val fingers = event.changes.count { it.pressed }
                                if (fingers > 1 || scale > 1.02f && fingers == 1) {
                                    val next = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val focus = if (fingers > 1) event.calculateCentroid() - center else Offset.Zero
                                    val moved = (offset - focus) * (next / scale) + focus + event.calculatePan()
                                    val limit = Offset(size.width * (next - 1) / 2, size.height * (next - 1) / 2)
                                    scale = next; offset = Offset(moved.x.coerceIn(-limit.x, limit.x), moved.y.coerceIn(-limit.y, limit.y))
                                    event.changes.forEach { if (it.pressed && it.previousPressed) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }, contentAlignment = Alignment.Center) {
                        bitmap?.let { Image(it.asImageBitmap(), "Invoice photo ${page + 1} of ${photos.size}", Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                        }, contentScale = ContentScale.Fit) } ?: CircularProgressIndicator(color = Color.White)
                    }
                }
                val photo = photos.getOrNull(pager.currentPage)
                Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = Color.Black.copy(alpha = 0.7f), contentColor = Color.White) {
                    Row(Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { AppIcon(AppSymbol.CLOSE, "Close photos") }
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(title, maxLines = 1, style = MaterialTheme.typography.titleSmall)
                            Text("Photo ${pager.currentPage + 1} of ${photos.size}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
                        }
                        IconButton(onClick = { photo?.let(onRotate) }) { AppIcon(AppSymbol.ROTATE, "Turn photo") }
                        IconButton(onClick = { removing = photo }) { AppIcon(AppSymbol.TRASH, "Remove photo") }
                    }
                }
            }
        }
        removing?.let { target ->
            PocketDialog(onDismissRequest = { removing = null }, title = { Text("Remove this photo?") }, text = { Text("The original stays in your gallery only if it came from there.") },
                dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
                confirmButton = { TextButton(onClick = { removing = null; onRemove(target) }) { Text("Remove", color = MaterialTheme.colorScheme.error) } })
        }
    }
}
