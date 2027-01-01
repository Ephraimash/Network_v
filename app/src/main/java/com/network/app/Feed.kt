package com.network.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.compose.ui.window.Dialog
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import java.io.File

/** Twitter-style feed, image/GIF posts only. */
@OptIn(ExperimentalFoundationApi::class)
@Composable fun ImageFeedTab(dm: (String) -> Unit) {
    val feedVersion = rv()
    val posts = remember(feedVersion) { Net.posts.values.sortedByDescending { it.getLong("t") } }
    val cs = MaterialTheme.colorScheme
    val imageLoader = rememberFeedImageLoader()
    var composerOpen by remember { mutableStateOf(false) }
    var commentingOn by remember { mutableStateOf<String?>(null) }
    var fullscreenImage by remember { mutableStateOf<File?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 90.dp)) {
            // Sticky header — stays pinned while the feed scrolls underneath it.
            stickyHeader {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                    Text("Feed", Modifier.padding(horizontal = 16.dp, vertical = 18.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
            if (posts.isEmpty()) item { Empty(Icons.Filled.Image, "Nothing here yet", "Image posts from people you meet show up here.") }
            items(posts, key = { it.getString("id") }) { p ->
                ImagePostRow(
                    p, dm, imageLoader,
                    onComment = { commentingOn = p.getString("id") },
                    onOpenImage = { f -> fullscreenImage = f }
                )
                HorizontalDivider(color = cs.outlineVariant)
            }
        }

        SmallFloatingActionButton(
            onClick = { composerOpen = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        ) { Icon(Icons.Filled.Add, "New post") }
    }

    if (composerOpen) ImageComposerSheet(imageLoader, onDismiss = { composerOpen = false })
    commentingOn?.let { id -> CommentSheet(id, onDismiss = { commentingOn = null }) }
    fullscreenImage?.let { f -> FullscreenImageDialog(f, imageLoader, onDismiss = { fullscreenImage = null }) }
}

@Composable private fun rememberFeedImageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember(context) { ImageLoader.Builder(context).components { add(GifDecoder.Factory()) }.build() }
}

/** Twitter look: no card, no border — just content and a thin divider under it. */
@Composable private fun ImagePostRow(
    p: org.json.JSONObject, dm: (String) -> Unit, imageLoader: ImageLoader,
    onComment: () -> Unit, onOpenImage: (File) -> Unit
) {
    rv(); val cs = MaterialTheme.colorScheme
    val by = p.getString("by"); val near = Net.online(by)
    val liked = Net.liked(p); val lc = Net.likeCount(p)
    val reposted = Net.reposted(p); val rc = Net.repostCount(p)
    val ctx = LocalContext.current
    val image = Net.postImageFile(p)
    var menuOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.getString("byName"), 40.dp, near); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (by == Net.myId) "You" else p.getString("byName"), fontWeight = FontWeight.SemiBold)
                Small(ago(p.getLong("t")))
            }
            if (by != Net.myId && !Net.friends.containsKey(by)) IconButton({ Net.addFriend(by, p.getString("byName")) }) {
                Icon(Icons.Filled.PersonAdd, "Add friend", tint = cs.onSurfaceVariant)
            }
            // Delete (own posts only), via a three-dot overflow menu like Twitter's.
            if (by == Net.myId) Box {
                IconButton({ menuOpen = true }) { Icon(Icons.Filled.MoreVert, "More", tint = cs.onSurfaceVariant) }
                DropdownMenu(menuOpen, { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menuOpen = false; Net.deletePost(p.getString("id")) })
                }
            }
        }

        // Caption above the image (matches how it looks while composing).
        if (p.optString("text").isNotBlank()) Text(p.getString("text"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)

        if (image != null) AsyncImage(
            model = image, imageLoader = imageLoader, contentDescription = "Post image",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(max = 420.dp).clickable { onOpenImage(image) }
        ) else if (p.optString("image").isNotEmpty()) {
            Text("Image is still arriving", Modifier.padding(top = 10.dp), color = cs.onSurfaceVariant)
        }

        // Equal-width slots so a growing like count never pushes the next icon.
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ Net.toggleLike(p.getString("id")) }) {
                    Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Like", tint = if (liked) Color(0xFFE11D48) else cs.onSurfaceVariant)
                }
                if (lc > 0) Text("$lc", color = cs.onSurfaceVariant)
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onComment) { Icon(Icons.Filled.ChatBubbleOutline, "Comment", tint = cs.onSurfaceVariant) }
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ Net.toggleRepost(p.getString("id")) }) {
                    Icon(Icons.Filled.Repeat, "Repost", tint = if (reposted) cs.primary else cs.onSurfaceVariant)
                }
                if (rc > 0) Text("$rc", color = cs.onSurfaceVariant)
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (image != null) IconButton({ shareImage(ctx, image, p.optString("text")) }) {
                    Icon(Icons.Filled.Share, "Share", tint = cs.onSurfaceVariant)
                }
            }
            if (by != Net.myId) TextButton({ dm(by) }) { Text("Message") }
        }
    }
}

/** Twitter-style reply sheet: existing comments, then a bar to add one, instead of a one-shot dialog. */
@Composable private fun CommentSheet(postId: String, onDismiss: () -> Unit) {
    rv(); val cs = MaterialTheme.colorScheme
    val post = Net.posts[postId]
    var draft by remember { mutableStateOf("") }
    ModalBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Text("Comments", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val comments = post?.optJSONArray("comments")
            if (comments == null || comments.length() == 0) {
                Text("No comments yet", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = cs.onSurfaceVariant)
            } else {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    for (i in 0 until comments.length()) {
                        val c = comments.getJSONObject(i)
                        Row(Modifier.padding(vertical = 6.dp)) {
                            Text(c.getString("name"), fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Text(c.getString("text"))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Post your reply") })
                IconButton({ if (draft.isNotBlank()) { Net.comment(postId, draft.trim()); draft = "" } }) {
                    Icon(Icons.Filled.Send, "Send", tint = cs.primary)
                }
            }
        }
    }
}

@Composable private fun FullscreenImageDialog(file: File, imageLoader: ImageLoader, onDismiss: () -> Unit) {
    Dialog(onDismiss) {
        Box(Modifier.fillMaxSize().clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
            AsyncImage(model = file, imageLoader = imageLoader, contentDescription = "Full image", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Caption on top, icon row pinned just above the keyboard, image preview (uncropped) beneath. */
@Composable private fun ImageComposerSheet(imageLoader: ImageLoader, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var caption by remember { mutableStateOf("") }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var posting by remember { mutableStateOf(false) }
    var postError by remember { mutableStateOf(false) }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked -> if (picked != null) uri = picked }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success -> if (success) uri = pendingCameraUri }

    ModalBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            // Caption — plain, no outline/indicator line, like Twitter's compose box.
            TextField(
                caption, { caption = it },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Add a caption") },
                minLines = 2,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent
                )
            )

            // Full, uncropped preview — letterboxed rather than cropped, so nothing is hidden.
            if (uri != null) {
                AsyncImage(
                    model = uri, imageLoader = imageLoader, contentDescription = "Selected image", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp).padding(horizontal = 16.dp)
                )
            }

            if (postError) Text("Couldn't save that image. Choose it again and retry.", Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp), color = MaterialTheme.colorScheme.error)

            // Icon row pinned to the bottom, rising above the keyboard via imePadding on the parent column.
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ pickMedia.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Filled.Image, "Gallery")
                }
                IconButton({
                    val f = File(ctx.cacheDir, "post_${System.currentTimeMillis()}.jpg")
                    val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                    pendingCameraUri = u; takePicture.launch(u)
                }) { Icon(Icons.Filled.CameraAlt, "Camera") }

                Spacer(Modifier.weight(1f))

                Button({
                    uri?.let { selected ->
                        posting = true; postError = false
                        Net.postImage(selected, caption.trim()) { ok ->
                            posting = false
                            if (ok) onDismiss() else postError = true
                        }
                    }
                }, enabled = uri != null && !posting) { Text(if (posting) "Posting…" else "Post") }
            }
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