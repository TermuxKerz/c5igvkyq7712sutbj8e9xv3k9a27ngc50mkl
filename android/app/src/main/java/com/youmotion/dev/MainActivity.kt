package com.youmotion.dev

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.datastore.preferences.core.edit
import androidx.media3.common.*
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import androidx.room.Room
import coil3.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.*

private val Green = Color(0xFF1C6C3F); private val GreenDark = Color(0xFF0D4A2A); private val Mint = Color(0xFFA8F5BC)
private val LightColors = lightColorScheme(primary = Green, onPrimary = Color.White, primaryContainer = Mint, onPrimaryContainer = Color(0xFF00210F),
    secondaryContainer = Color(0xFFD3E8D4), onSecondaryContainer = Color(0xFF0E1F12), surface = Color(0xFFF6FBF3),
    surfaceVariant = Color(0xFFEAEFE7), onSurface = Color(0xFF181D18), onSurfaceVariant = Color(0xFF414942), outline = Color(0xFF717971))
private val DarkColors = darkColorScheme(primary = Color(0xFF8CD99F), onPrimary = Color(0xFF00391C), primaryContainer = Color(0xFF00522B),
    onPrimaryContainer = Mint, surface = Color(0xFF101510), surfaceVariant = Color(0xFF262B26), onSurface = Color(0xFFE0E4DC), onSurfaceVariant = Color(0xFFC1C9BF))

enum class Tab(val label: String) { Home("Home"), Finder("Finder"), ForYou("For You"), Preset("Preset"), About("About") }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleCacheClean(this)
        val deepLink = parseShareLink(intent?.data)
        setContent { App(deepLink) }
    }
}

@Composable
fun App(deepLink: Pair<String, String>? = null) {
    val ctx = LocalContext.current
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val themeMode = prefs?.get(Prefs.theme) ?: "system"
    val dark = when (themeMode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            if (prefs == null) LoadingScreen()
            else if (prefs?.get(Prefs.started) != true) Welcome { }
            else MainShell(deepLink)
        }
    }
}

@Composable
fun LoadingScreen() {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B100C), GreenDark))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), "YouMotion", Modifier.size(132.dp).clip(RoundedCornerShape(32.dp)))
            Spacer(Modifier.height(20.dp)); CircularProgressIndicator(color = Mint)
            Spacer(Modifier.height(12.dp)); Text("Menyiapkan YouMotion…", color = Color.White)
        }
    }
}

@Composable
fun Welcome(onDone: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(650); ready = true }
    val logoScale by animateFloatAsState(if (ready) 1f else .82f, spring(dampingRatio = .72f, stiffness = Spring.StiffnessMediumLow), label = "logo")
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B100C), GreenDark, Green))).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 360.dp)) {
            Box(contentAlignment = Alignment.Center) {
                repeat(3) { i ->
                    val pulse = rememberInfiniteTransition(label = "ring$i")
                    val s by pulse.animateFloat(1f + i * .16f, 1.22f + i * .16f, infiniteRepeatable(tween(1600 + i * 250), RepeatMode.Reverse), label = "s")
                    Box(Modifier.size(168.dp).scale(s).border(1.dp, Mint.copy(alpha = .22f), CircleShape))
                }
                Image(painterResource(R.drawable.logo), "YouMotion", Modifier.size(150.dp).scale(logoScale).clip(RoundedCornerShape(36.dp)))
            }
            Spacer(Modifier.height(28.dp))
            Text("YouMotion", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Pemutar preset Alight Motion. Import, pilih timeline, tambah audio, render.", color = Color(0xFFE3FBE9), modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(26.dp))
            LinearProgressIndicator(progress = { if (ready) 1f else .45f }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)), color = Mint, trackColor = Color.White.copy(.18f))
            Text(if (ready) "Siap. Ketuk Mulai untuk masuk." else "Menyiapkan YouMotion untuk HP ini…", color = Color.White.copy(.82f), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(18.dp))
            Button(onClick = { scope.launch { ctx.dataStore.edit { it[Prefs.started] = true }; onDone() } }, enabled = ready,
                modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF00210F))) {
                Text(if (ready) "Mulai Sekarang" else "Memuat…", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
        }
    }
}

@Composable
fun MainShell(deepLink: Pair<String, String>? = null) {
    val ctx = LocalContext.current
    val api = remember { Api() }
    val db = remember { Room.databaseBuilder(ctx, AppDb::class.java, "youmotion.db").build() }
    var tab by rememberSaveableState(Tab.Home)
    var playerPreset by remember { mutableStateOf<PresetEntity?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun showToast(msg: String) { toast = msg; scope.launch { delay(3200); if (toast == msg) toast = null } }

    BackHandler(enabled = playerPreset != null) { playerPreset = null }
    var showDeepLink by remember { mutableStateOf(deepLink != null) }
    if (showDeepLink && deepLink != null) {
        AlertDialog(onDismissRequest = { showDeepLink = false }, title = { Text("Preset dari @${deepLink.first}") },
            text = { Text("Link preset diterima. Import share preset akan aktif setelah API share + login siap; preset private tidak dibuka tanpa validasi server.") },
            confirmButton = { Button(onClick = { showDeepLink = false }) { Text("Mengerti") } })
    }
    Scaffold(bottomBar = {
        if (playerPreset == null) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
            Tab.entries.forEach { t ->
                val selected = tab == t
                NavigationBarItem(selected = selected, onClick = { tab = t }, label = { Text(t.label, fontSize = 11.sp) },
                    icon = {
                        val icon = when (t) { Tab.Home -> Icons.Filled.Home; Tab.Finder -> Icons.Filled.Search; Tab.ForYou -> Icons.Filled.PlayArrow; Tab.Preset -> Icons.Filled.Folder; Tab.About -> Icons.Filled.Info }
                        Icon(icon, t.label, Modifier.scale(if (selected) 1.12f else 1f))
                    },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = Green, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant))
            }
        }
    }, snackbarHost = {
        AnimatedVisibility(toast != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
            Snackbar(Modifier.padding(16.dp)) { Text(toast.orEmpty()) }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AnimatedContent(playerPreset, transitionSpec = { fadeIn(tween(220)) + scaleIn(initialScale = .98f) togetherWith fadeOut(tween(160)) }, label = "player") { preset ->
                if (preset != null) PlayerScreen(preset, onBack = { playerPreset = null }, toast = ::showToast)
                else AnimatedContent(tab, transitionSpec = { fadeIn(tween(200)) + slideInHorizontally { it / 12 } togetherWith fadeOut(tween(150)) }, label = "tab") { current ->
                    when (current) {
                        Tab.Home -> HomeScreen(api, db, go = { tab = it }, open = { playerPreset = it }, toast = ::showToast)
                        Tab.Finder -> FinderScreen(api, db, open = { playerPreset = it }, toast = ::showToast)
                        Tab.ForYou -> ForYouScreen(api, db, open = { playerPreset = it }, toast = ::showToast)
                        Tab.Preset -> PresetScreen(api, db, open = { playerPreset = it }, toast = ::showToast)
                        Tab.About -> AboutScreen(api)
                    }
                }
            }
        }
    }
}

@Composable
fun <T> rememberSaveableState(initial: T): MutableState<T> = remember { mutableStateOf(initial) }

@Composable
fun TopBar(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(10.dp)); Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); action()
    }
}

@Composable
fun HomeScreen(api: Api, db: AppDb, go: (Tab) -> Unit, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var ping by remember { mutableStateOf("Mengecek backend…") }
    val presets by db.presets().all().collectAsState(initial = emptyList())
    LaunchedEffect(Unit) { ping = withContext(Dispatchers.IO) { runCatching { val j = api.ping(); "Backend v${j.optString("version")} · Finder ${if (j.optBoolean("finder")) "nyala" else "mati"} · Resolver ${if (j.optBoolean("resolverMiddleware")) "nyala" else "mati"}" }.getOrElse { "Backend belum terjangkau" } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { TopBar("YouMotion") }
        item {
            Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(30.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
                Box(Modifier.background(Brush.linearGradient(listOf(GreenDark, Green, Color(0xFF2F9E62)))).padding(22.dp)) {
                    Column {
                        Text("PRESET PLAYER", color = Mint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Putar preset Alight Motion dengan fotomu", color = Color.White, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
                        Text(ping, color = Color(0xFFE3FBE9), fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp))
                        OutlinedTextField(link, { link = it }, placeholder = { Text("Tempel link preset / TikTok") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White))
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = {
                            if (link.isBlank()) { toast("Tempel link dulu"); return@Button }
                            busy = true; scope.launch { runCatching { importFromLink(ctx, api, db, link.trim()) }
                                .onSuccess { open(it) }.onFailure { toast(it.message ?: "Import gagal") }; busy = false }
                        }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(99.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF00210F))) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Muat Preset", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item { Text("Mulai dari", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionCard("Preset Finder", "Cari preset baru", Icons.Filled.Search, Modifier.weight(1f)) { go(Tab.Finder) }
                    ActionCard("For You", "Swipe preset video", Icons.Filled.PlayArrow, Modifier.weight(1f)) { go(Tab.ForYou) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionCard("Preset Saya", "Library lokal", Icons.Filled.Folder, Modifier.weight(1f)) { go(Tab.Preset) }
                    ActionCard("Tentang", "Versi 1.0.0", Icons.Filled.Info, Modifier.weight(1f)) { go(Tab.About) }
                }
            }
        }
        item { Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Terakhir dibuka", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { go(Tab.Preset) }) { Text("Lihat semua") }
        } }
        if (presets.isEmpty()) item { Text("Belum ada preset yang dibuka.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp)) }
        else item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(presets.take(10), key = { it.id }) { p -> PresetMiniCard(p) { open(p) } }
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Cara kerja", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    listOf("Cari atau import preset", "Ganti foto/video utama", "Putar, atur timeline, export lokal").forEachIndexed { i, s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(28.dp).background(Green, CircleShape), contentAlignment = Alignment.Center) { Text("${i+1}", color = Color.White, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(10.dp)); Text(s)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ActionCard(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) .96f else 1f, spring(dampingRatio = .65f), label = "press")
    Card(modifier.scale(scale).pointerInput(Unit) { detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false; onClick() }) },
        shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp)) {
            Box(Modifier.size(46.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) { Icon(icon, title, tint = Green) }
            Spacer(Modifier.height(12.dp)); Text(title, fontWeight = FontWeight.Bold); Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun PresetMiniCard(p: PresetEntity, onClick: () -> Unit) {
    Card(Modifier.width(148.dp).clickable { onClick() }, shape = RoundedCornerShape(22.dp)) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(.8f).background(Brush.linearGradient(listOf(GreenDark, Color(0xFF2F9E62)))), contentAlignment = Alignment.Center) {
                if (p.thumb.isNotBlank()) AsyncImage(p.thumb, p.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(42.dp))
            }
            Column(Modifier.padding(12.dp)) {
                Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text("${p.layerCount} layer", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun FinderScreen(api: Api, db: AppDb, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }; var items by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
    var page by remember { mutableStateOf(1) }; var nextPage by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(true) }; var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<FeedItem?>(null) }; var using by remember { mutableStateOf<String?>(null) }
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val favs = prefs?.get(Prefs.favs) ?: emptySet()
    suspend fun load(reset: Boolean) {
        loading = true; error = null
        runCatching { withContext(Dispatchers.IO) { api.feed(query.trim(), if (reset) 1 else page) } }
            .onSuccess { (list, next) -> items = if (reset) list else (items + list).distinctBy { it.id + it.tiktokUrl + it.presetLink }; nextPage = next; page = (next ?: page) }
            .onFailure { error = it.message ?: "Gagal memuat Finder" }
        loading = false
    }
    LaunchedEffect(Unit) { load(true) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Preset Finder") { IconButton(onClick = { scope.launch { load(true) } }) { Icon(Icons.Filled.Refresh, "Refresh") } }
        OutlinedTextField(query, { query = it }, placeholder = { Text("Cari preset, kreator, tag…") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = ""; scope.launch { load(true) } }) { Icon(Icons.Filled.Close, "Hapus") } },
            singleLine = true, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(99.dp),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { scope.launch { load(true) } }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search))
        Spacer(Modifier.height(12.dp))
        when {
            loading && items.isEmpty() -> SkeletonGrid()
            error != null && items.isEmpty() -> ErrorState(error!!) { scope.launch { load(true) } }
            items.isEmpty() -> EmptyState("Preset tidak ditemukan", "Coba kata kunci lain.")
            else -> LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(items, key = { _, it -> it.id + it.tiktokUrl }) { index, item ->
                    FeedCard(item, index, favs.contains(item.id), using == item.id,
                        onPreview = { selected = item },
                        onFav = { scope.launch { ctx.dataStore.edit { p -> val s = (p[Prefs.favs] ?: emptySet()).toMutableSet(); if (!s.add(item.id)) s.remove(item.id); p[Prefs.favs] = s } } },
                        onUse = {
                            using = item.id; scope.launch { runCatching { importFeedItem(ctx, api, db, item) }
                                .onSuccess { open(it) }.onFailure { toast(it.message ?: "Gagal memakai preset") }; using = null }
                        })
                }
                if (nextPage != null) item(span = { GridItemSpan(2) }) {
                    Button(onClick = { scope.launch { load(false) } }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                        Text(if (loading) "Memuat…" else "Muat lagi")
                    }
                }
            }
        }
    }
    selected?.let { item ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(item.title, maxLines = 2) },
            text = { Column { if (item.thumb.isNotBlank()) AsyncImage(item.thumb, item.title, Modifier.fillMaxWidth().aspectRatio(.75f).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Crop)
                Text(item.creator, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp)); Text(item.description, maxLines = 4) } },
            confirmButton = { Button(onClick = { selected = null; using = item.id; scope.launch { runCatching { importFeedItem(ctx, api, db, item) }.onSuccess { open(it) }.onFailure { toast(it.message ?: "Gagal") }; using = null } }) { Text("Gunakan Preset") } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Tutup") } })
    }
}

@Composable
fun FeedCard(item: FeedItem, index: Int, fav: Boolean, busy: Boolean, onPreview: () -> Unit, onFav: () -> Unit, onUse: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay((index % 8) * 40L); visible = true }
    AnimatedVisibility(visible, enter = fadeIn() + slideInVertically { it / 5 }) {
        Card(shape = RoundedCornerShape(22.dp)) {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(.8f).clickable { onPreview() }.background(Brush.linearGradient(listOf(GreenDark, Color(0xFF2F9E62)))), contentAlignment = Alignment.Center) {
                    if (item.thumb.isNotBlank()) {
                        AsyncImage(item.thumb, null, Modifier.fillMaxSize().blur(18.dp), contentScale = ContentScale.Crop)
                        AsyncImage(item.thumb, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else Text(item.creator.take(1).uppercase().ifBlank { "Y" }, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Icon(Icons.Filled.PlayArrow, "Preview", tint = Color.White, modifier = Modifier.size(42.dp).background(Color.Black.copy(.35f), CircleShape).padding(8.dp))
                    if (item.duration.isNotBlank()) Text(item.duration, color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color.Black.copy(.55f), RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Column(Modifier.padding(12.dp)) {
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(item.creator, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = onUse, enabled = !busy, modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp)) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White) else Text("Gunakan")
                        }
                        IconButton(onClick = onFav) { Icon(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, "Favorit", tint = if (fav) Color(0xFFFFC400) else MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
fun SkeletonGrid() {
    val transition = rememberInfiniteTransition(label = "skel")
    val alpha by transition.animateFloat(.35f, .75f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(6) { Box(Modifier.aspectRatio(.62f).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha))) }
    }
}
@Composable fun ErrorState(msg: String, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Filled.CloudOff, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.error)
        Text(msg, modifier = Modifier.padding(vertical = 14.dp)); Button(onClick = retry) { Text("Coba Lagi") }
    }
}
@Composable fun EmptyState(title: String, sub: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Filled.FolderOpen, null, Modifier.size(52.dp), tint = Green)
        Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp)); Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ForYouScreen(api: Api, db: AppDb, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<FeedItem>>(emptyList()) }; var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }; var using by remember { mutableStateOf(false) }
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val muted = prefs?.get(Prefs.muted) ?: false; val likes = prefs?.get(Prefs.likes) ?: emptySet(); val favs = prefs?.get(Prefs.favs) ?: emptySet()
    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { api.feed("", 1).first.filter { it.previewUrl.isNotBlank() || it.tiktokUrl.isNotBlank() } } }
            .onSuccess { items = it }.onFailure { error = it.message }
        loading = false
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF050806))) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mint) }
            error != null -> ErrorState(error!!) { }
            items.isEmpty() -> EmptyState("For You kosong", "Coba buka Finder dulu.")
            else -> {
                val pager = rememberPagerState(pageCount = { items.size })
                VerticalPager(pager, Modifier.fillMaxSize()) { page ->
                    val item = items[page]; val active = pager.currentPage == page
                    ForYouPage(api, item, active, muted, likes.contains(item.id), favs.contains(item.id),
                        onMute = { scope.launch { ctx.dataStore.edit { it[Prefs.muted] = !muted } } },
                        onLike = { scope.launch { ctx.dataStore.edit { p -> val s = (p[Prefs.likes] ?: emptySet()).toMutableSet(); if (!s.add(item.id)) s.remove(item.id); p[Prefs.likes] = s } } },
                        onFav = { scope.launch { ctx.dataStore.edit { p -> val s = (p[Prefs.favs] ?: emptySet()).toMutableSet(); if (!s.add(item.id)) s.remove(item.id); p[Prefs.favs] = s } } },
                        onShare = { shareText(ctx, item.tiktokUrl.ifBlank { item.presetLink }) },
                        onUse = { using = true; scope.launch { runCatching { importFeedItem(ctx, api, db, item) }.onSuccess { open(it) }.onFailure { toast(it.message ?: "Gagal") }; using = false } })
                }
                Row(Modifier.align(Alignment.TopStart).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("For You", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    if (using) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), color = Mint, strokeWidth = 2.dp)
                }
            }
        }
    }
}

@Composable
fun ForYouPage(api: Api, item: FeedItem, active: Boolean, muted: Boolean, liked: Boolean, fav: Boolean,
               onMute: () -> Unit, onLike: () -> Unit, onFav: () -> Unit, onShare: () -> Unit, onUse: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember(item.id) { mutableStateOf(if (item.previewUrl.isNotBlank()) api.videoProxy(item.previewUrl, item.tiktokUrl) else "") }
    LaunchedEffect(active, item.id) {
        if (active && url.isBlank() && item.tiktokUrl.isNotBlank()) {
            val fresh = withContext(Dispatchers.IO) { runCatching { api.preview(item.tiktokUrl) }.getOrDefault("") }
            if (fresh.isNotBlank()) url = api.videoProxy(fresh, item.tiktokUrl)
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (item.thumb.isNotBlank()) AsyncImage(item.thumb, null, Modifier.fillMaxSize().blur(28.dp), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(.42f)))
        if (url.isNotBlank()) {
            val player = remember(item.id) {
                val ds = OkHttpDataSource.Factory(api.client)
                ExoPlayer.Builder(ctx).build().apply {
                    setMediaSource(ProgressiveMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(url)))
                    repeatMode = Player.REPEAT_MODE_ONE; prepare()
                }
            }
            DisposableEffect(item.id) { onDispose { player.release() } }
            LaunchedEffect(active, muted, url) {
                if (player.currentMediaItem?.localConfiguration?.uri?.toString() != url) {
                    val ds = OkHttpDataSource.Factory(api.client)
                    player.setMediaSource(ProgressiveMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(url))); player.prepare()
                }
                player.volume = if (muted) 0f else 1f
                if (active) player.play() else player.pause()
            }
            AndroidView(factory = { PlayerView(it).apply { this.player = player; useController = false; resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT } },
                modifier = Modifier.fillMaxSize().padding(bottom = 92.dp, top = 54.dp).clip(RoundedCornerShape(18.dp)))
            var pos by remember(item.id) { mutableFloatStateOf(0f) }
            LaunchedEffect(active) { while (active) { val d = player.duration; if (d > 0) pos = player.currentPosition.toFloat() / d; delay(250) } }
            LinearProgressIndicator(progress = { pos.coerceIn(0f, 1f) }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp, start = 16.dp, end = 16.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp)),
                color = Color(0xFF8CD99F), trackColor = Color.White.copy(.25f))
        } else if (item.thumb.isNotBlank()) AsyncImage(item.thumb, item.title, Modifier.fillMaxSize().padding(bottom = 92.dp, top = 54.dp), contentScale = ContentScale.Fit)
        Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 84.dp, bottom = 96.dp)) {
            Text(item.creator, color = Color.White, fontWeight = FontWeight.Bold)
            Text(item.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.description.isNotBlank()) Text(item.description, color = Color.White.copy(.82f), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 104.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            RailButton(if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "Suara", Color.White, onMute)
            RailButton(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Suka", if (liked) Color(0xFFFF4D6D) else Color.White, onLike)
            RailButton(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, "Favorit", if (fav) Color(0xFFFFD740) else Color.White, onFav)
            RailButton(Icons.Filled.Share, "Bagikan", Color.White, onShare)
        }
        Button(onClick = onUse, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth().height(54.dp), shape = RoundedCornerShape(99.dp)) {
            Text("Gunakan Preset", fontWeight = FontWeight.Bold)
        }
    }
}
@Composable fun RailButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick, Modifier.size(50.dp).background(Color.Black.copy(.45f), CircleShape)) { Icon(icon, label, tint = tint) }
        Text(label, color = Color.White, fontSize = 11.sp)
    }
}

@Composable
fun PresetScreen(api: Api, db: AppDb, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val presets by db.presets().all().collectAsState(initial = emptyList())
    var tab by remember { mutableStateOf(0) }; var link by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { busy = true; scope.launch { runCatching { importFile(ctx, db, uri) }.onSuccess { open(it) }.onFailure { toast(it.message ?: "Import gagal") }; busy = false } }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Preset Saya") { FilledTonalIconButton(onClick = { picker.launch(arrayOf("application/xml", "text/xml", "application/zip", "*/*")) }) { Icon(Icons.Filled.Add, "Import") } }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Library", "Favorit").forEachIndexed { i, s -> FilterChip(tab == i, { tab = i }, label = { Text(s) }) }
        }
        Card(Modifier.padding(16.dp), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Import dari link", fontWeight = FontWeight.Bold)
                OutlinedTextField(link, { link = it }, placeholder = { Text("Link preset / TikTok") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), shape = RoundedCornerShape(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { busy = true; scope.launch { runCatching { importFromLink(ctx, api, db, link.trim()) }.onSuccess { open(it) }.onFailure { toast(it.message ?: "Import gagal") }; busy = false } },
                        enabled = !busy && link.isNotBlank(), modifier = Modifier.weight(1f)) { Text(if (busy) "Memproses…" else "Import Link") }
                    OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Import File") }
                }
            }
        }
        val shown = if (tab == 1) presets.filter { it.favorite } else presets
        if (shown.isEmpty()) EmptyState("Belum ada preset", "Import dulu untuk memulai.")
        else LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(shown, key = { it.id }) { p ->
                Card(shape = RoundedCornerShape(22.dp)) {
                    Column {
                        Box(Modifier.fillMaxWidth().aspectRatio(.8f).clickable { open(p) }.background(Brush.linearGradient(listOf(GreenDark, Color(0xFF2F9E62)))), contentAlignment = Alignment.Center) {
                            if (p.thumb.isNotBlank()) AsyncImage(p.thumb, p.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(42.dp))
                        }
                        Column(Modifier.padding(12.dp)) {
                            Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text("${p.layerCount} layer · ${p.creator}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            Row {
                                IconButton(onClick = { scope.launch { db.presets().setFav(p.id, !p.favorite) } }) { Icon(if (p.favorite) Icons.Filled.Star else Icons.Filled.StarBorder, "Favorit", tint = if (p.favorite) Color(0xFFFFC400) else MaterialTheme.colorScheme.onSurfaceVariant) }
                                IconButton(onClick = { scope.launch { db.presets().delete(p.id); File(p.xmlPath).parentFile?.deleteRecursively(); toast("Preset dihapus") } }) { Icon(Icons.Filled.Delete, "Hapus") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlayerScreen(preset: PresetEntity, onBack: () -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var scene by remember(preset.id) { mutableStateOf<Scene?>(null) }; var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }; var timeMs by remember { mutableLongStateOf(0) }
    var replaced by remember { mutableStateOf<android.graphics.Bitmap?>(null) }; var cropScale by remember { mutableFloatStateOf(1f) }
    var showWarnings by remember { mutableStateOf(false) }; var showExport by remember { mutableStateOf(false) }
    val glView = remember(preset.id) { GlPlayerView(ctx) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val bmp = runCatching { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            withContext(Dispatchers.Main) { replaced = bmp; glView.replacedBitmap = bmp; if (bmp == null) toast("Foto/video tidak bisa dibaca sebagai gambar") }
        }
    }
    LaunchedEffect(preset.id) {
        runCatching { withContext(Dispatchers.IO) { PresetParser.parse(File(preset.xmlPath).readText()) } }
            .onSuccess { scene = it; glView.scene = it; glView.mediaDir = File(preset.mediaDir) }
            .onFailure { error = it.message }
    }
    LaunchedEffect(playing, scene) {
        var last = System.currentTimeMillis()
        while (playing && scene != null) {
            delay(16); val now = System.currentTimeMillis(); timeMs += now - last; last = now
            if (timeMs >= scene!!.totalMs) { timeMs = scene!!.totalMs; playing = false }
            glView.timeMs = timeMs
        }
    }
    DisposableEffect(preset.id) { onDispose { glView.onPause(); glView.release() } }
    Column(Modifier.fillMaxSize().background(Color(0xFF0B100C))) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Kembali", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(scene?.title ?: preset.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${scene?.layers?.size ?: preset.layerCount} layer · OpenGL ES 3", color = Mint, fontSize = 12.sp)
            }
            IconButton(onClick = { showWarnings = true }) { Icon(Icons.Filled.Warning, "Peringatan", tint = Color(0xFFFFD740)) }
            Button(onClick = { showExport = true }, shape = RoundedCornerShape(99.dp)) { Text("Export") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(22.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            if (error != null) Text(error!!, color = Color.White, modifier = Modifier.padding(20.dp))
            else AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize().scale(cropScale))
        }
        Column(Modifier.padding(16.dp)) {
            val total = scene?.totalMs ?: preset.durationMs.coerceAtLeast(1)
            Slider(value = timeMs.toFloat(), onValueChange = { timeMs = it.toLong(); glView.timeMs = timeMs }, valueRange = 0f..total.toFloat(),
                colors = SliderDefaults.colors(thumbColor = Mint, activeTrackColor = Mint))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatMs(timeMs), color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { timeMs = 0; glView.timeMs = 0 }) { Icon(Icons.Filled.SkipPrevious, "Awal", tint = Color.White) }
                FilledIconButton(onClick = { if (timeMs >= total) timeMs = 0; playing = !playing }, Modifier.size(56.dp)) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play")
                }
                IconButton(onClick = { timeMs = total; glView.timeMs = total }) { Icon(Icons.Filled.SkipNext, "Akhir", tint = Color.White) }
                Spacer(Modifier.weight(1f)); Text(formatMs(total), color = Color.White, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = { picker.launch("image/*") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp)) { Icon(Icons.Filled.Image, null); Spacer(Modifier.width(6.dp)); Text("Ganti Foto") }
                OutlinedButton(onClick = { cropScale = if (cropScale >= 1.6f) 1f else cropScale + .2f }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Icon(Icons.Filled.Crop, null); Spacer(Modifier.width(6.dp)); Text("Crop ${"%.1f".format(cropScale)}x") }
            }
            if (scene?.warnings?.isNotEmpty() == true) Text("${scene!!.warnings.size} peringatan efek/media — ketuk ikon kuning untuk detail.", color = Color(0xFFFFE9C9), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
    if (showWarnings) AlertDialog(onDismissRequest = { showWarnings = false }, title = { Text("Peringatan preset") },
        text = { LazyColumn(Modifier.heightIn(max = 360.dp)) { items(scene?.warnings ?: listOf("Tidak ada peringatan.")) { Text("• $it", modifier = Modifier.padding(vertical = 4.dp)) } } },
        confirmButton = { Button(onClick = { showWarnings = false }) { Text("Tutup") } })
    if (showExport) AlertDialog(onDismissRequest = { showExport = false }, title = { Text("Export native") },
        text = { Text("Export MP4 MediaCodec belum diaktifkan di native v1.0.0 karena belum terverifikasi di HP. Tidak ada file palsu atau downgrade diam-diam. Untuk export persis setting, pakai YouMotion web dulu.") },
        confirmButton = { Button(onClick = { showExport = false }) { Text("Mengerti") } })
}

@Composable
fun AboutScreen(api: Api) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    var ping by remember { mutableStateOf("Mengecek…") }
    LaunchedEffect(Unit) { ping = withContext(Dispatchers.IO) { runCatching { val j = api.ping(); "Backend v${j.optString("version")} nyala" }.getOrElse { "Backend belum terjangkau" } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { TopBar("About") }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.logo), "YouMotion", Modifier.size(150.dp).clip(RoundedCornerShape(38.dp)))
                Text("YouMotion", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
                Text("Versi 1.0.0 · Native Kotlin", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(ping, color = Green, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Dibuat oleh Yamzzdev", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Button(onClick = { openUrl(ctx, Secret.portfolio()) }, Modifier.fillMaxWidth()) { Text("Portofolio Yamzzdev") }
                    OutlinedButton(onClick = { openUrl(ctx, Secret.github()) }, Modifier.fillMaxWidth()) { Text("GitHub Yamzzdev") }
                }
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Pengaturan", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("Tema", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("system" to "Sistem", "light" to "Terang", "dark" to "Gelap").forEach { (v, label) ->
                            FilterChip((prefs?.get(Prefs.theme) ?: "system") == v, { scope.launch { ctx.dataStore.edit { it[Prefs.theme] = v } } }, label = { Text(label) })
                        }
                    }
                    Text("Kualitas preview", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("360", "540", "720", "Asli").forEach { q ->
                            FilterChip((prefs?.get(Prefs.quality) ?: "540") == q, { scope.launch { ctx.dataStore.edit { it[Prefs.quality] = q } } }, label = { Text(q) })
                        }
                    }
                    OutlinedButton(onClick = { scope.launch(Dispatchers.IO) { ctx.cacheDir.deleteRecursively() } }, Modifier.fillMaxWidth()) { Text("Bersihkan cache") }
                    Text("Package com.youmotion.dev · OpenGL ES 3 · Media3 · Room", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Yang bisa dilakukan", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    listOf("Finder dan For You dari backend YouMotion", "Import link, XML, dan ZIP preset", "Player native OpenGL dengan timeline", "Library lokal, favorit, ganti foto dan crop dasar").forEach { Text("• $it") }
                }
            }
        }
    }
}

fun formatMs(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
fun openUrl(ctx: android.content.Context, url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
fun shareText(ctx: android.content.Context, text: String) {
    if (text.isBlank()) return
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, "Bagikan"))
}

suspend fun importFeedItem(ctx: android.content.Context, api: Api, db: AppDb, item: FeedItem): PresetEntity =
    saveResolved(ctx, api, db, withContext(Dispatchers.IO) { api.use(item) }, item.title, item.creator, item.thumb, item.presetLink, item.tiktokUrl)
suspend fun importFromLink(ctx: android.content.Context, api: Api, db: AppDb, link: String): PresetEntity =
    saveResolved(ctx, api, db, withContext(Dispatchers.IO) { api.resolve(link) }, "", "", "", link, if (link.contains("tiktok")) link else "")

suspend fun saveResolved(ctx: android.content.Context, api: Api, db: AppDb, j: JSONObject, title: String, creator: String, thumb: String, presetLink: String, tiktokUrl: String): PresetEntity {
    val xml = j.optString("xml"); if (xml.isBlank()) throw IllegalStateException(j.optString("error", "XML preset kosong"))
    val scene = withContext(Dispatchers.Default) { PresetParser.parse(xml) }
    val id = UUID.randomUUID().toString()
    val dir = File(ctx.filesDir, "presets/$id").apply { mkdirs() }
    val xmlFile = File(dir, "scene.xml"); xmlFile.writeText(xml)
    val mediaDir = File(dir, "media").apply { mkdirs() }
    val media = j.optJSONObject("media")
    if (media != null) withContext(Dispatchers.IO) {
        media.keys().forEach { key ->
            val path = media.optString(key)
            if (path.isNotBlank()) api.download(path, File(mediaDir, File(key).name.ifBlank { key.hashCode().toString() }))
        }
    }
    val entity = PresetEntity(id, title.ifBlank { scene.title }, creator, thumb, xmlFile.absolutePath, mediaDir.absolutePath,
        j.optString("presetLink").ifBlank { presetLink }, tiktokUrl, scene.layers.size, scene.totalMs, false, System.currentTimeMillis())
    db.presets().insert(entity); return entity
}

suspend fun importFile(ctx: android.content.Context, db: AppDb, uri: Uri): PresetEntity = withContext(Dispatchers.IO) {
    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "preset"
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("File tidak bisa dibaca")
    if (bytes.size > 64 * 1024 * 1024) throw IllegalStateException("File terlalu besar (maks 64MB)")
    val id = UUID.randomUUID().toString(); val dir = File(ctx.filesDir, "presets/$id").apply { mkdirs() }
    val mediaDir = File(dir, "media").apply { mkdirs() }; var xml: String? = null
    if (name.endsWith(".zip", true) || name.endsWith(".alightmotion", true) || bytes.take(2).toByteArray().contentEquals(byteArrayOf(0x50, 0x4B))) {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry; var count = 0
            while (entry != null && count < 1000) {
                count++; val safe = File(entry.name).name
                if (!entry.isDirectory && safe.isNotBlank()) {
                    val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
                    while (true) { val n = zip.read(buf); if (n <= 0) break; out.write(buf, 0, n); if (out.size() > 32 * 1024 * 1024) break }
                    val data = out.toByteArray()
                    if (safe.endsWith(".xml", true) && data.size < 32 * 1024 * 1024 && (xml == null || safe.contains("scene", true) || safe.contains("project", true))) xml = data.toString(Charsets.UTF_8)
                    else if (data.size < 32 * 1024 * 1024) File(mediaDir, safe).writeBytes(data)
                }
                entry = zip.nextEntry
            }
        }
    } else xml = bytes.toString(Charsets.UTF_8)
    val sceneXml = xml ?: throw IllegalStateException("XML preset tidak ditemukan di file")
    val scene = PresetParser.parse(sceneXml)
    val xmlFile = File(dir, "scene.xml"); xmlFile.writeText(sceneXml)
    val entity = PresetEntity(id, scene.title.ifBlank { name }, "", "", xmlFile.absolutePath, mediaDir.absolutePath, "", "", scene.layers.size, scene.totalMs, false, System.currentTimeMillis())
    db.presets().insert(entity); entity
}


fun parseShareLink(uri: Uri?): Pair<String, String>? {
    if (uri == null || uri.scheme != "https" || uri.host != "you-motion.yamzz.tech" || uri.path != "/prst") return null
    val user = uri.getQueryParameter("user") ?: return null
    val parts = user.split("/")
    if (parts.size != 2) return null
    val username = parts[0]; val code = parts[1]
    if (!username.matches(Regex("[A-Za-z0-9_.-]{3,32}"))) return null
    if (!code.matches(Regex("[A-Za-z0-9]{35}"))) return null
    return username to code
}
