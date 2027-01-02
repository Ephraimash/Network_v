package com.network.app

import android.graphics.Color.BLACK
import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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

/** Twitter-style feed, image/GIF posts only (captions may stand alone, with no image). */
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
            if (posts.isEmpty()) item { Empty(Icons.Filled.Image, "Nothing here yet", "Posts from people you meet show up here.") }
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

    if (composerOpen) ComposerScreen(imageLoader, onDismiss = { composerOpen = false })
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

        // Caption stands alone now — a post no longer requires an image.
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
        )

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

@Composable private fun ActionSlot(
    icon: ImageVector, label: String?, count: Int, active: Boolean, activeColor: Color, onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick, Modifier.size(32.dp)) {
            Icon(icon, label, tint = if (active) activeColor else cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        if (count > 0) Text(
            "$count", color = if (active) activeColor else cs.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Default
        )
    }
}

/**
 * Comment thread: each reply shows its author's name, and can itself be replied to — tapping "Reply"
 * on a comment tags that reply with who it's addressed to, shown as a small "Replying to @name" line.
 */
@Composable private fun CommentSheet(postId: String, imageLoader: ImageLoader, onDismiss: () -> Unit) {
    rv(); val cs = MaterialTheme.colorScheme
    val post = Net.posts[postId]
    val comments = post?.optJSONArray("comments")
    val postImage = post?.let { Net.postImageFile(it) }
    var draft by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<Pair<String, String>?>(null) }   // commentId, name

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = cs.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                            val rname = comment.optString("rname")
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                if (rname.isNotEmpty()) Text(
                                    "Replying to @$rname", style = MaterialTheme.typography.bodySmall, color = cs.primary,
                                    modifier = Modifier.padding(start = 46.dp, bottom = 2.dp)
                                )
                                Row(verticalAlignment = Alignment.Top) {
                                    Avatar(comment.optString("name"), 36.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(comment.optString("name"), fontWeight = FontWeight.SemiBold)
                                            Spacer(Modifier.width(6.dp))
                                            Text(ago(comment.optLong("t")), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                        }
                                        Text(comment.optString("text"), Modifier.padding(top = 3.dp))
                                        TextButton(
                                            onClick = { replyingTo = comment.getString("id") to comment.optString("name") },
                                            contentPadding = PaddingValues(0.dp),
                                            modifier = Modifier.padding(top = 2.dp)
                                        ) { Text("Reply", style = MaterialTheme.typography.bodySmall) }
                                    }
                                }
                            }
                            HorizontalDivider(color = cs.outlineVariant)
                        }
                    }
                }

                // Reply composer: shows who you're replying to (if anyone), rounded pill input, filled send button.
                Column(Modifier.navigationBarsPadding()) {
                    replyingTo?.let { (_, name) ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Replying to @$name", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                            IconButton({ replyingTo = null }, Modifier.size(20.dp)) { Icon(Icons.Filled.Close, "Cancel reply", tint = cs.onSurfaceVariant) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                        Avatar(Net.myName, 34.dp)
                        Spacer(Modifier.width(8.dp))
                        TextField(
                            draft, { draft = it }, Modifier.weight(1f).clip(RoundedCornerShape(20.dp)),
                            placeholder = { Text(replyingTo?.let { "Reply to @${it.second}" } ?: "Post your reply") },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = cs.surfaceVariant, unfocusedContainerColor = cs.surfaceVariant,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                            ),
                            maxLines = 4
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            enabled = draft.isNotBlank(),
                            onClick = {
                                Net.comment(postId, draft.trim(), replyingTo?.first, replyingTo?.second)
                                draft = ""; replyingTo = null
                            },
                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                .background(if (draft.isNotBlank()) cs.primary else cs.surfaceVariant)
                        ) {
                            Icon(Icons.Filled.Send, "Send", tint = if (draft.isNotBlank()) cs.onPrimary else cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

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

/**
 * Fullscreen composer (no longer a bottom sheet): a proper top bar with Cancel / Post, then the
 * caption, optional image preview with a remove button, and Gallery/Camera pinned above the keyboard.
 * A post may be text-only, image-only, or both — only at least one of the two is required.
 */
@Composable private fun ComposerScreen(imageLoader: ImageLoader, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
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
        } catch (_: Exception) { cameraError = true }
    }
    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else cameraError = true
    }

    val canPost = (uri != null || caption.trim().isNotBlank()) && !posting

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = cs.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                // Top bar: Cancel on the left, Post pill on the right — no more pop-up sheet.
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onDismiss) { Icon(Icons.Filled.Close, "Cancel") }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            posting = true; postError = false
                            val text = caption.trim()
                            val selected = uri
                            if (selected != null) {
                                Net.postImage(selected, text) { ok -> posting = false; if (ok) onDismiss() else postError = true }
                            } else {
                                Net.post(text); posting = false; onDismiss()
                            }
                        },
                        enabled = canPost,
                        shape = RoundedCornerShape(20.dp)
                    ) { Text(if (posting) "Posting…" else "Post") }
                }
                HorizontalDivider(color = cs.outlineVariant)

                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth().padding(16.dp)) {
                        Avatar(Net.myName, 44.dp)
                        Spacer(Modifier.width(10.dp))
                        TextField(
                            caption, { caption = it },
                            Modifier.weight(1f),
                            placeholder = { Text("What's happening?") },
                            minLines = 3,
                            colors = TextFieldDefaults.colors(
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent
                            )
                        )
                    }

                    if (uri != null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        AsyncImage(
                            model = uri, imageLoader = imageLoader, contentDescription = "Selected image", contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)
                                .clip(RoundedCornerShape(16.dp)).background(cs.surfaceVariant)
                        )
                        IconButton(
                            onClick = { uri = null },
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp)
                                .clip(CircleShape).background(Color.Black.copy(alpha = 0.6f))
                        ) { Icon(Icons.Filled.Close, "Remove image", tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }

                    if (cameraError) Text("Couldn't open the camera. Allow camera access or choose an image from the gallery.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = cs.error)
                    if (postError) Text("Couldn't save that image. Choose it again and retry.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = cs.error)
                }

                HorizontalDivider(color = cs.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton({ pickMedia.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Filled.Image, "Gallery")
                    }
                    IconButton({
                        cameraError = false
                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                        else requestCamera.launch(Manifest.permission.CAMERA)
                    }) { Icon(Icons.Filled.CameraAlt, "Camera") }
                }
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