package com.jombaplay

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

const val PREFS_NAME = "jombaplay_prefs"
const val KEY_ACCENT = "accent_color"
const val KEY_BG = "bg_color"
const val KEY_WALLPAPER = "wallpaper_uri"
const val KEY_DIM = "wallpaper_dim"
const val KEY_LAST_TITLE = "last_title"

data class AudioTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val uri: Uri,
    val durationMs: Long
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            JombaPlayApp()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JombaPlayApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    var accentArgb by remember { mutableIntStateOf(prefs.getInt(KEY_ACCENT, 0xFF00E676.toInt())) }
    var bgArgb by remember { mutableIntStateOf(prefs.getInt(KEY_BG, 0xFF000000.toInt())) }
    var wallpaperUriStr by remember { mutableStateOf(prefs.getString(KEY_WALLPAPER, null)) }
    var wallpaperDim by remember { mutableFloatStateOf(prefs.getFloat(KEY_DIM, 0.55f)) }
    var showThemeSheet by remember { mutableStateOf(false) }

    val accentColor = Color(accentArgb)
    val bgColor = Color(bgArgb)

    var wallpaperBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(wallpaperUriStr) {
        wallpaperBitmap = if (wallpaperUriStr != null) {
            withContext(Dispatchers.IO) {
                loadScaledBitmap(context, Uri.parse(wallpaperUriStr!!))
            }
        } else {
            null
        }
    }

    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            val uriString = uri.toString()
            wallpaperUriStr = uriString
            prefs.edit().putString(KEY_WALLPAPER, uriString).apply()
        }
    }

    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    var tracks by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    currentIndex = currentMediaItemIndex
                }
            })
        }
    }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            tracks = loadLocalTracks(context)
            player.setMediaItems(tracks.map { MediaItem.fromUri(it.uri) })
            player.prepare()
        } else {
            permissionLauncher.launch(permission)
        }
    }

    LaunchedEffect(currentIndex, tracks) {
        if (currentIndex in tracks.indices) {
            prefs.edit().putString(KEY_LAST_TITLE, tracks[currentIndex].title).apply()
            JombaWidgetProvider.refreshAll(context)
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.coerceAtLeast(1L)
            delay(250)
        }
    }

    val darkColors = darkColorScheme(
        primary = accentColor,
        background = bgColor,
        surface = Color(0xFF141414),
        onBackground = Color.White,
        onSurface = Color.White
    )

    MaterialTheme(colorScheme = darkColors) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgColor)
        ) {
            if (wallpaperBitmap != null) {
                Image(
                    bitmap = wallpaperBitmap!!,
                    contentDescription = "Обои",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = wallpaperDim))
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "jombaplay",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                        Text(
                            text = "${tracks.size} треков",
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                    }
                    Row {
                        IconButton(onClick = { showThemeSheet = true }) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = "Кастомизация",
                                tint = accentColor
                            )
                        }
                        IconButton(onClick = {
                            if (hasPermission) {
                                tracks = loadLocalTracks(context)
                                player.setMediaItems(tracks.map { MediaItem.fromUri(it.uri) })
                                player.prepare()
                            } else {
                                permissionLauncher.launch(permission)
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Обновить",
                                tint = Color.White
                            )
                        }
                    }
                }

                if (!hasPermission) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Button(onClick = { permissionLauncher.launch(permission) }) {
                            Text("Разрешить доступ к музыке")
                        }
                    }
                } else if (tracks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Треки не найдены", color = Color.LightGray)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                            val isCurrent = index == currentIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        currentIndex = index
                                        player.seekTo(index, 0L)
                                        player.play()
                                    }
                                    .background(
                                        if (isCurrent) accentColor.copy(alpha = 0.22f)
                                        else Color.Transparent
                                    )
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        color = if (isCurrent) accentColor else Color.White,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        color = Color.LightGray,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = formatTime(track.durationMs),
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                if (currentIndex in tracks.indices) {
                    val current = tracks[currentIndex]
                    Surface(
                        color = Color(0xCC111111),
                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = current.title,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Slider(
                                value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                                onValueChange = {
                                    player.seekTo(it.toLong())
                                    positionMs = it.toLong()
                                },
                                valueRange = 0f..durationMs.toFloat()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { player.seekToPreviousMediaItem() }) {
                                    Icon(
                                        imageVector = Icons.Default.SkipPrevious,
                                        contentDescription = "Назад",
                                        tint = Color.White
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                FilledIconButton(
                                    onClick = { if (player.isPlaying) player.pause() else player.play() },
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = accentColor
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Пауза / Плей",
                                        tint = Color.Black
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                IconButton(onClick = { player.seekToNextMediaItem() }) {
                                    Icon(
                                        imageVector = Icons.Default.SkipNext,
                                        contentDescription = "Вперёд",
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showThemeSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showThemeSheet = false },
                    containerColor = Color(0xFF151515)
                ) {
                    val accentPresets = listOf(
                        0xFF00E676.toInt(),
                        0xFF2979FF.toInt(),
                        0xFFFF1744.toInt(),
                        0xFFD500F9.toInt(),
                        0xFFFF9100.toInt(),
                        0xFF00E5FF.toInt(),
                        0xFFFFEA00.toInt()
                    )
                    val bgPresets = listOf(
                        0xFF000000.toInt(),
                        0xFF0D1117.toInt(),
                        0xFF14101A.toInt(),
                        0xFF0A1914.toInt(),
                        0xFF1A1010.toInt()
                    )

                    var r by remember(accentArgb) { mutableFloatStateOf(((accentArgb shr 16) and 0xFF).toFloat()) }
                    var g by remember(accentArgb) { mutableFloatStateOf(((accentArgb shr 8) and 0xFF).toFloat()) }
                    var b by remember(accentArgb) { mutableFloatStateOf((accentArgb and 0xFF).toFloat()) }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 28.dp)
                    ) {
                        Text(
                            text = "Кастомизация",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(14.dp))

                        Text("Цвет акцента", color = Color.LightGray, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(accentPresets) { c ->
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(Color(c))
                                        .border(
                                            width = if (c == accentArgb) 3.dp else 1.dp,
                                            color = if (c == accentArgb) Color.White else Color.DarkGray,
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            accentArgb = c
                                            prefs.edit().putInt(KEY_ACCENT, c).apply()
                                            JombaWidgetProvider.refreshAll(context)
                                        }
                                )
                            }
                        }

                        Spacer(Modifier.hei
