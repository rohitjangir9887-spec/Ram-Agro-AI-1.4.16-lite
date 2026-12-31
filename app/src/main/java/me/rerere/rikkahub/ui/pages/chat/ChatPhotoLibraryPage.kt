package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.repository.ChatAttachmentRepository
import me.rerere.rikkahub.data.repository.ChatLibraryPhoto
import me.rerere.rikkahub.data.repository.ChatLibraryChat
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

private sealed interface LibraryState {
    data object Loading : LibraryState
    data object Failed : LibraryState
    data class Ready(val photos: List<ChatLibraryPhoto>, val chats: List<ChatLibraryChat>) : LibraryState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatPhotoLibraryPage(
    onBack: () -> Unit,
    onOpenChat: (Uuid) -> Unit,
    repository: ChatAttachmentRepository = koinInject(),
) {
    var photosTab by rememberSaveable { mutableStateOf(true) }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val flow = remember(repository, retry) {
        combine(repository.observeSavedChatLibraryPhotos(), repository.observeSavedChatLibraryChats()) { photos, chats ->
            LibraryState.Ready(photos, chats) as LibraryState
        }.catch { e ->
            if (e is CancellationException) throw e
            emit(LibraryState.Failed)
        }
    }
    val state by flow.collectAsStateWithLifecycle(initialValue = LibraryState.Loading)
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val unavailable = stringResource(R.string.chat_library_unavailable)
    val untitled = stringResource(R.string.chat_library_untitled)
    fun openChat(chatId: Uuid, photo: ChatLibraryPhoto? = null) {
        scope.launch {
            val available = try {
                if (photo == null) repository.canOpenChatLibraryChat(chatId)
                else repository.canOpenChatLibraryPhoto(photo)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
            if (available) { selectedKey = null; onOpenChat(chatId) }
            else { selectedKey = null; snack.showSnackbar(unavailable) }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_library_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.chat_library_back))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp).testTag("chat_photo_library")) {
            Text(stringResource(R.string.chat_library_local_only),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = photosTab, onClick = { photosTab = true; query = "" },
                    label = { Text(stringResource(R.string.chat_library_photos)) },
                    modifier = Modifier.testTag("chat_library_photos_tab"))
                FilterChip(selected = !photosTab, onClick = { photosTab = false; query = "" },
                    label = { Text(stringResource(R.string.chat_library_chats)) },
                    modifier = Modifier.testTag("chat_library_chats_tab"))
            }
            OutlinedTextField(query, { query = it.take(100) }, singleLine = true,
                label = { Text(stringResource(R.string.chat_library_search)) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (val result = state) {
                    LibraryState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    LibraryState.Failed -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.chat_library_error))
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.chat_library_retry)) }
                    }
                    is LibraryState.Ready -> {
                        val photos = result.photos.filter { query.isBlank() || it.chatTitle.contains(query.trim(), ignoreCase = true) }
                        val chats = result.chats.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
                        if (photosTab) {
                            if (photos.isEmpty()) LibraryEmpty(Modifier.align(Alignment.Center), true)
                            else LazyVerticalGrid(columns = GridCells.Adaptive(132.dp),
                                contentPadding = PaddingValues(bottom = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(photos, key = { it.stableKey }) { photo ->
                                    Card(onClick = { selectedKey = photo.stableKey },
                                        modifier = Modifier.fillMaxWidth()) {
                                        LocalPhoto(photo, Modifier.fillMaxWidth().aspectRatio(1f), ContentScale.Crop)
                                        Text(photo.chatTitle.ifBlank { untitled }, modifier = Modifier.padding(8.dp),
                                            style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        } else {
                            if (chats.isEmpty()) LibraryEmpty(Modifier.align(Alignment.Center), false)
                            else LazyColumn(contentPadding = PaddingValues(bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(chats, key = { it.id.toString() }) { chat ->
                                    Card(onClick = { openChat(chat.id) }, modifier = Modifier.fillMaxWidth()) {
                                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Icon(Icons.Rounded.Chat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text(chat.title.ifBlank { untitled }, modifier = Modifier.weight(1f),
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        // Dialog derives from the current live join: a deleted row immediately vanishes.
                        result.photos.firstOrNull { it.stableKey == selectedKey }?.let { photo ->
                            AlertDialog(
                                onDismissRequest = { selectedKey = null },
                                title = { Text(photo.chatTitle.ifBlank { untitled }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                text = { LocalPhoto(photo, Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 340.dp), ContentScale.Fit) },
                                confirmButton = {
                                    TextButton(onClick = { openChat(photo.chatId, photo) }) {
                                        Text(stringResource(R.string.chat_library_open_chat))
                                    }
                                },
                                dismissButton = { TextButton(onClick = { selectedKey = null }) { Text(stringResource(R.string.chat_library_close)) } }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryEmpty(modifier: Modifier, photos: Boolean) {
    Column(modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (photos) Icons.Rounded.Image else Icons.Rounded.Chat, contentDescription = null,
            modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(if (photos) R.string.chat_library_no_photos else R.string.chat_library_no_chats),
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LocalPhoto(photo: ChatLibraryPhoto, modifier: Modifier, scale: ContentScale) {
    val context = LocalContext.current
    // A File model only; no HTTP/content URI fallback and no retained thumbnail when a photo is deleted.
    val request = remember(context, photo.file) {
        ImageRequest.Builder(context)
            .data(photo.file)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .networkCachePolicy(CachePolicy.DISABLED)
            .build()
    }
    AsyncImage(model = request, contentDescription = stringResource(R.string.chat_library_photo),
        modifier = modifier.clip(RoundedCornerShape(10.dp)), contentScale = scale)
}
