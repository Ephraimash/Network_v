package com.network.app

import android.graphics.Color.BLACK
import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
            stickyHeader {
                Surface(color = cs.background, modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.statusBarsPadding()) {
                        Text(
                            "Feed",
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Default),
                            fontWeight = FontWeight.Bold
                        )
                    }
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
    commentingOn?.let { id -> CommentSheet(id, imageLoader, onDismiss = { commentingOn = null }) }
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
    val commentCount = p.optJSONArray("comments")?.length() ?: 0
    val reposted = Net.reposted(p); val rc = Net.repostCount(p)
    val pid = p.getString("id")
    val bookmarked = Net.bookmarked(pid)
    val ctx = LocalContext.current
    val image = Net.postImageFile(p)
    var menuOpen by remember { mutableStateOf(false) }
    val plainFont = FontFamily.Default

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.getString("byName"), 44.dp, near); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (by == Net.myId) "You" else p.getString("byName"),
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = plainFont,
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(ago(p.getLong("t")), style = MaterialTheme.typography.bodySmall.copy(fontFamily = plainFont), color = cs.onSurfaceVariant)
            }
            if (by != Net.myId && !Net.friends.containsKey(by)) IconButton({ Net.addFriend(by, p.getString("byName")) }) {
                Icon(Icons.Filled.PersonAdd, "Add friend", tint = cs.onSurfaceVariant)
            }
            if (by == Net.myId) Box {
                IconButton({ menuOpen = true }) { Icon(Icons.Filled.MoreVert, "More", tint = cs.onSurfaceVariant) }
                DropdownMenu(menuOpen, { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Delete", fontFamily = plainFont) }, onClick = { menuOpen = false; Net.deletePost(pid) })
                }
            }
        }

        if (p.optString("text").isNotBlank()) Text(
            p.getString("text"),
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = plainFont)
        )

        if (image != null) AsyncImage(
            model = image, imageLoader = imageLoader, contentDescription = "Post image",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(max = 420.dp)
                .clip(RoundedCornerShape(16.dp)).background(cs.surfaceVariant)
                .clickable { onOpenImage(image) }
        ) else if (p.optString("image").isNotEmpty()) {
            Text("Image is still arriving", Modifier.padding(top = 10.dp), color = cs.onSurfaceVariant, fontFamily = plainFont)
        }

        // Twitter's real layout: Comment / Repost / Like clustered left, Bookmark + Share on the right.
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionSlot(Icons.Outlined.ChatBubbleOutline, "Comment", count = commentCount, active = false, activeColor = cs.primary, onClick = onComment)
            Spacer(Modifier.width(28.dp))
            ActionSlot(Icons.Outlined.Repeat, "Repost", count = rc, active = reposted, activeColor = Color(0xFF00BA7C)) {
                Net.toggleRepost(pid)
            }
            Spacer(Modifier.width(28.dp))
            ActionSlot(
                if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, "Like", count = lc, active = liked,
                activeColor = Color(0xFFE11D48)
            ) { Net.toggleLike(pid) }

            Spacer(Modifier.weight(1f))

            ActionSlot(
                if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, "Bookmark", count = 0, active = bookmarked,
                activeColor = cs.primary
            ) { Net.toggleBookmark(pid) }
            Spacer(Modifier.width(18.dp))
            if (image != null) IconButton(
                onClick = { shareImage(ctx, image, p.optString("text")) },
                modifier = Modifier.size(32.dp)
            ) { Icon(Icons.Outlined.Share, "Share", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
        }
    }
}

/** Twitter-style compact action button: small tight icon, optional count, color-on-active. */
@Composable private fun ActionSlot(
    icon: ImageVector,
    label: String?,
    count: Int,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick, Modifier.size(32.dp)) {
            Icon(icon, label, tint = if (active) activeColor else cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        if (count > 0) Text(
            "$count",
            color = if (active) activeColor else cs.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Default
        )
    }
}

@Composable private fun CommentSheet(postId: String, imageLoader: ImageLoader, onDismiss: () -> Unit) {
    rv(); val cs = MaterialTheme.colorScheme
    val post = Net.posts[postId]
    val comments = post?.optJSONArray("comments")
    val postImage = post?.let { Net.postImageFile(it) }
    var draft by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = cs.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Filled.ArrowBack, "Back") }
                    Text("Post", style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Default), fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = cs.outlineVariant)

                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    item {
                        if (post == null) {
                            Text("This post is no longer available", Modifier.padding(16.dp), color = cs.onSurfaceVariant)
                        } else {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Avatar(post.optString("byName"), 40.dp, Net.online(post.optString("by")))
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(if (post.optString("by") == Net.myId) "You" else post.optString("byName"), fontWeight = FontWeight.SemiBold)
                                        Text(ago(post.optLong("t")), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                    }
                                }
                                if (post.optString("text").isNotBlank()) {
                                    Text(post.getString("text"), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
                                }
                                postImage?.let { image ->
                                    AsyncImage(
                                        model = image, imageLoader = imageLoader, contentDescription = "Post image",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(max = 360.dp)
                                            .clip(RoundedCornerShape(16.dp)).background(cs.surfaceVariant)
                                    )
                                }
                            }
                            HorizontalDivider(color = cs.outlineVariant)
                            Text("Replies", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (comments == null || comments.length() == 0) {
                        item { Text("No replies yet", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = cs.onSurfaceVariant) }
                    } else {
                        items(comments.length()) { index ->
                            val comment = comments.getJSONObject(index)
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
                                Avatar(comment.optString("name"), 36.dp)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(comment.optString("name"), fontWeight = FontWeight.SemiBold)
                                    Text(comment.optString("text"), Modifier.padding(top = 3.dp))
                                }
                            }
                            HorizontalDivider(color = cs.outlineVariant)
                        }
                    }
                }

                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Post your reply") })
                    IconButton(enabled = draft.isNotBlank(), onClick = { Net.comment(postId, draft.trim()); draft = "" }) {
                        Icon(Icons.Filled.Send, "Send", tint = cs.primary)
                    }
                }
            }
        }
    }
}

/**
 * Fullscreen, WhatsApp-Status-style image viewer: solid black (not just dimmed), system bars hidden
 * while open, pinch-to-zoom + drag-to-pan + double-tap, dismiss only via the X button or back gesture.
 */
@Composable private fun FullscreenImageDialog(file: File, imageLoader: ImageLoader, onDismiss: () -> Unit) {
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window

        DisposableEffect(Unit) {
            dialogWindow?.let { w ->
                WindowCompat.setDecorFitsSystemWindows(w, false)
                w.statusBarColor = BLACK
                w.navigationBarColor = BLACK
                val controller = WindowInsetsControllerCompat(w, view)
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            onDispose {
                dialogWindow?.let { w -> WindowInsetsControllerCompat(w, view).show(WindowInsetsCompat.Type.systemBars()) }
            }
        }

        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(
                model = file, imageLoader = imageLoader, contentDescription = "Full image",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            offset = if (scale <= 1f) Offset.Zero else offset + pan
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        })
                    }
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)
            ) {
                Icon(Icons.Filled.Close, "Close", tint = Color.White, modifier = Modifier.size(28.dp))
            }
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
    var cameraError by remember { mutableStateOf(false) }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked -> if (picked != null) uri = picked }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success -> if (success) uri = pendingCameraUri }
    fun launchCamera() {
        try {
            val f = File(ctx.cacheDir, "post_${System.currentTimeMillis()}.jpg")
            f.parentFile?.mkdirs()
            if (!f.exists()) f.createNewFile()
            val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            pendingCameraUri = u
            takePicture.launch(u)
        } catch (_: Exception) {
            cameraError = true
        }
    }
    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else cameraError = true
    }

    ModalBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding()) {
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

            if (uri != null) {
                AsyncImage(
                    model = uri, imageLoader = imageLoader, contentDescription = "Selected image", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp).padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }

            if (cameraError) Text("Couldn't open the camera. Allow camera access or choose an image from the gallery.", Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp), color = MaterialTheme.colorScheme.error)
            if (postError) Text("Couldn't save that image. Choose it again and retry.", Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp), color = MaterialTheme.colorScheme.error)

            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ pickMedia.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Filled.Image, "Gallery")
                }
                IconButton({
                    cameraError = false
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                    else requestCamera.launch(Manifest.permission.CAMERA)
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