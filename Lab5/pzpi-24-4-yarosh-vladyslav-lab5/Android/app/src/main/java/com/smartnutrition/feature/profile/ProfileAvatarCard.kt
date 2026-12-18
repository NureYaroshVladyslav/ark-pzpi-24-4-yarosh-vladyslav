package com.smartnutrition.feature.profile

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartnutrition.data.remote.AvatarRequestException
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Private avatar: memory-only bitmap, account-scoped API, explicit server refresh. */
@Composable
internal fun ProfileAvatarCard(currentUser: ServerUser, onBusyChange: (Boolean) -> Unit) {
    val ownerId = currentUser.id
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var user by remember(ownerId) { mutableStateOf(currentUser) }
    var bitmap by remember(ownerId) { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember(ownerId) { mutableStateOf(true) }
    var picking by remember(ownerId) { mutableStateOf(false) }
    var pendingUri by remember(ownerId) { mutableStateOf<Uri?>(null) }
    var message by remember(ownerId) { mutableStateOf<String?>(null) }
    var error by remember(ownerId) { mutableStateOf(false) }
    var confirmDelete by remember(ownerId) { mutableStateOf(false) }
    var showActions by remember(ownerId) { mutableStateOf(false) }
    val locked = busy || picking || pendingUri != null
    SideEffect { onBusyChange(locked) }
    val latestBusyCallback by rememberUpdatedState(onBusyChange)
    DisposableEffect(ownerId) { onDispose { latestBusyCallback(false) } }

    suspend fun loadImage() {
        bitmap = null
        val bytes = NutritionApi.getAvatar(ownerId)
        if (bytes == null) {
            user = user.copy(avatarVersion = null)
            return
        }
        bitmap = withContext(Dispatchers.Default) {
            // Backend serves a normalized 512×512 JPEG. Bound decoded dimensions too.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..1024 || bounds.outHeight !in 1..1024) {
                throw IOException("Invalid avatar dimensions")
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                ?: throw IOException("Cannot decode avatar")
        }
    }

    suspend fun refresh() {
        busy = true
        message = null
        error = false
        try {
            user = NutritionApi.getAvatarProfile(ownerId)
            loadImage()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = "Не вдалося оновити фото. Перевірте підключення."
            error = true
        } finally {
            busy = false
        }
    }

    fun upload(uri: Uri) {
        if (busy) return
        busy = true
        message = null
        error = false
        scope.launch {
            try {
                user = NutritionApi.uploadAvatar(context, ownerId, uri)
                try {
                    loadImage()
                    message = "Фото профілю збережено."
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = "Фото збережено на сервері. Натисніть «Оновити», щоб переглянути його."
                    error = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = true
                message = when {
                    e is AvatarRequestException -> e.message
                    e is NutritionApi.HttpStatusException -> when (e.statusCode) {
                        413 -> "Фото завелике (до 5 МіБ та 16 Мп)."
                        415 -> "Підтримуються JPEG, PNG та WebP."
                        422 -> "Не вдалося прочитати фото. Виберіть інше зображення."
                        409 -> "Фото змінено одночасно. Оновіть профіль та повторіть спробу."
                        else -> "Не вдалося зберегти фото. Оновіть профіль та повторіть спробу."
                    }
                    else -> "Не вдалося підтвердити збереження фото. Оновіть профіль."
                }
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        picking = false
        if (uri != null) pendingUri = uri
    }
    LaunchedEffect(ownerId) { refresh() }
    LaunchedEffect(busy, pendingUri) {
        val uri = pendingUri
        if (!busy && uri != null) {
            pendingUri = null
            upload(uri)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Видалити фото профілю?") },
            text = { Text("Фото буде видалено з сервера для Web та Android.") },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Скасувати") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    if (!locked) {
                        busy = true
                        message = null
                        error = false
                        scope.launch {
                            try {
                                NutritionApi.deleteAvatar(ownerId)
                                user = user.copy(avatarVersion = null)
                                bitmap = null
                                message = "Фото профілю видалено."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                message = "Не вдалося підтвердити видалення. Оновіть профіль."
                                error = true
                            } finally { busy = false }
                        }
                    }
                }) { Text("Видалити", color = colors.error) }
            }
        )
    }

    ProfilePanel {
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .clickable(enabled = !locked, onClickLabel = "Дії з фото профілю") { showActions = true }
                .padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(Modifier.size(64.dp), shape = CircleShape,
                    color = colors.primary.copy(alpha = 0.14f)) {
                    Box(contentAlignment = Alignment.Center) {
                        val image = bitmap
                        if (image != null) {
                            Image(image, contentDescription = "Фото профілю", contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape))
                        } else {
                            val initials = user.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                                .take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" }
                            Text(initials, style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold, color = colors.primary)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(user.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(user.email, style = MaterialTheme.typography.bodySmall, color = colors.secondary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Обліковий запис", style = MaterialTheme.typography.bodySmall, color = colors.primary)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null,
                    tint = colors.secondary, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = showActions && !locked, onDismissRequest = { showActions = false }) {
                DropdownMenuItem(
                    text = { Text(if (user.avatarVersion != null || bitmap != null) "Змінити фото" else "Завантажити фото") },
                    leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) },
                    onClick = {
                        showActions = false
                        picking = true
                        try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        catch (e: Exception) {
                            picking = false
                            error = true
                            message = "Не вдалося відкрити вибір фото."
                        }
                    }
                )
                DropdownMenuItem(text = { Text("Оновити") },
                    leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                    onClick = { showActions = false; scope.launch { refresh() } })
                if (user.avatarVersion != null || bitmap != null) {
                    DropdownMenuItem(text = { Text("Видалити фото", color = colors.error) },
                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = colors.error) },
                        onClick = { showActions = false; confirmDelete = true })
                }
                HorizontalDivider()
                Text("JPEG, PNG, WebP · до 5 МіБ", modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.labelSmall, color = colors.secondary)
            }
        }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = if (error) colors.error else colors.primary) }
    }
}
