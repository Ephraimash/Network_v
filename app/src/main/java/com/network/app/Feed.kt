package com.network.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import java.io.File

/** Twitter-style feed, image/GIF posts only. Replaces the old text-based FeedTab. */
@Composable fun ImageFeedTab(dm: (String) -> Unit) {
    rv(); val cs = MaterialTheme.colorScheme
    val imageLoader = rememberFeedImageLoader()
    var composerOpen by remember { mutableStateOf(false) }
    var commentingOn by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 0.dp, end = 16.dp, bottom = 90.dp)) {
            item { Box(Modifier.offset(x = (-16).dp)) { TabTitle("Feed") } }
            if (Net.posts.isEmpty()) item { Empty(Icons.Filled.Image, "Nothing here yet", "Image posts from people you meet show up here.") }
            items(Net.posts.values.sortedByDescending { it.getLong("t") }, key = { it.getString("id") }) { p ->
                ImagePostCard(p, dm, imageLoader, onComment = { commentingOn = p.getString("id") })
            }
        }

        FloatingActionButton(
            onClick = { composerOpen = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
        ) { Icon(Icons.Filled.Add, "New post") }
    }

    if (composerOpen) ImageComposerSheet(imageLoader, onDismiss = { composerOpen = false })
    commentingOn?.let { id -> Ask("Comment", { Net.comment(id, it) }, { commentingOn = null }, ok = "Send") }
}

@Composable private fun rememberFeedImageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember(context) { ImageLoader.Builder(context).components { add(GifDecoder.Factory()) }.build() }
}

@Composable private fun ImagePostCard(p: org.json.JSONObject, dm: (String) -> Unit, imageLoader: ImageLoader, onComment: () -> Unit) {
    rv(); val cs = MaterialTheme.colorScheme
    val by = p.getString("by"); val near = Net.online(by)
    val liked = Net.liked(p); val lc = Net.likeCount(p)
    val reposted = Net.reposted(p); val rc = Net.repostCount(p)
    val ctx = LocalContext.current
    val image = Net.postImageFile(p)

    Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(p.getString("byName"), 40.dp, near); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (by == Net.myId) "You" else p.getString("byName"), fontWeight = FontWeight.SemiBold)
                    Small(ago(p.getLong("t")))
                }
                if (by != Net.myId && !Net.friends.containsKey(by)) IconButton({ Net.addFriend(by, p.getString("byName")) }) {
                    Icon(Icons.Filled.PersonAdd, "Add friend", tint = cs.onSurfaceVariant)
                }
            }

            // The image/GIF itself — the only kind of attachment a post can have.
            if (image != null) AsyncImage(
                model = image,
                imageLoader = imageLoader,
                contentDescription = "Post image",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).heightIn(max = 420.dp)
            ) else if (p.optString("image").isNotEmpty()) {
                Text("Image is still arriving", Modifier.padding(top = 10.dp), color = cs.onSurfaceVariant)
            }

            if (p.optString("text").isNotBlank()) Text(p.getString("text"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)

            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ Net.toggleLike(p.getString("id")) }) {
                    Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Like", tint = if (liked) Color(0xFFE11D48) else cs.onSurfaceVariant)
                }
                if (lc > 0) Text("$lc", fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant)

                IconButton(onComment) { Icon(Icons.Filled.ChatBubbleOutline, "Comment", tint = cs.onSurfaceVariant) }

                IconButton({ Net.toggleRepost(p.getString("id")) }) {
                    Icon(Icons.Filled.Repeat, "Repost", tint = if (reposted) cs.primary else cs.onSurfaceVariant)
                }
                if (rc > 0) Text("$rc", fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant)

                if (image != null) IconButton({ shareImage(ctx, image, p.optString("text")) }) {
                    Icon(Icons.Filled.Share, "Share", tint = cs.onSurfaceVariant)
                }

                Spacer(Modifier.weight(1f))
                if (by != Net.myId) TextButton({ dm(by) }) { Text("Message") }
            }
        }
    }
}

/** Bottom sheet: pick from gallery (images/GIFs only) or take a photo, add an optional caption, post. */
@Composable private fun ImageComposerSheet(imageLoader: ImageLoader, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var caption by remember { mutableStateOf("") }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var posting by remember { mutableStateOf(false) }
    var postError by remember { mutableStateOf(false) }

    // Gallery — restricted at the OS level to images (GIFs included, everything else excluded).
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked -> if (picked != null) uri = picked }

    // Camera — writes straight to a file we control, via FileProvider.
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success -> if (success) uri = pendingCameraUri }

    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(20.dp)) {
            Text("New post", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

            if (uri != null) {
                AsyncImage(model = uri, imageLoader = imageLoader, contentDescription = "Selected image", contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(260.dp).clip(RoundedCornerShape(14.dp)))
            }

            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ pickMedia.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Filled.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Gallery")
                }
                OutlinedButton({
                    val f = File(ctx.cacheDir, "post_${System.currentTimeMillis()}.jpg")
                    val u = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                    pendingCameraUri = u; takePicture.launch(u)
                }) {
                    Icon(Icons.Filled.CameraAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Camera")
                }
            }

            TextField(caption, { caption = it }, Modifier.fillMaxWidth().padding(top = 14.dp),
                placeholder = { Text("Add a caption (optional)") })

            if (postError) Text("Couldn't save that image. Choose it again and retry.", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
            Button({
                uri?.let { selected ->
                    posting = true; postError = false
                    Net.postImage(selected, caption.trim()) { ok ->
                        posting = false
                        if (ok) onDismiss() else postError = true
                    }
                }
            }, Modifier.fillMaxWidth().padding(top = 16.dp), enabled = uri != null && !posting) { Text(if (posting) "Posting…" else "Post") }
        }
    }
}

private fun shareImage(ctx: android.content.Context, image: File, caption: String) {
    try {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", image)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = Net.mime(image.name.substringAfter('_', image.name)); putExtra(android.content.Intent.EXTRA_STREAM, uri)
            if (caption.isNotBlank()) putExtra(android.content.Intent.EXTRA_TEXT, caption)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(android.content.Intent.createChooser(intent, "Share post"))
    } catch (_: Exception) {}
}