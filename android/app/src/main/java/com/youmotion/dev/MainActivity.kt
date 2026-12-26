package com.youmotion.dev

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.datastore.preferences.core.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.core.content.FileProvider
import androidx.room.Room
import coil3.compose.AsyncImage
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val YmGreen = Color(0xFF1C6C3F)
private val YmGreenDark = Color(0xFF0D4A2A)
private val YmMint = Color(0xFFA8F5BC)
private val YmLightColors = lightColorScheme(
    primary = YmGreen, onPrimary = Color.White, primaryContainer = YmMint, onPrimaryContainer = Color(0xFF00210F),
    secondaryContainer = Color(0xFFD3E8D4), onSecondaryContainer = Color(0xFF0E1F12), surface = Color(0xFFF6FBF3),
    surfaceVariant = Color(0xFFEAEFE7), onSurface = Color(0xFF181D18), onSurfaceVariant = Color(0xFF414942), outline = Color(0xFF717971)
)
private val YmDarkColors = darkColorScheme(
    primary = Color(0xFF8CD99F), onPrimary = Color(0xFF00391C), primaryContainer = Color(0xFF00522B),
    onPrimaryContainer = YmMint, surface = Color(0xFF101510), surfaceVariant = Color(0xFF262B26),
    onSurface = Color(0xFFE0E4DC), onSurfaceVariant = Color(0xFFC1C9BF)
)

enum class YmTab(val label: String) { Home("Home"), Finder("Finder"), ForYou("For You"), Preset("Preset"), About("About") }

enum class YmLogCat(val label: String) {
    Route("Route"), Api("API"), Import("Import"), Parser("Parser"), Effect("Efek"), Gl("GL"),
    Media("Media"), Audio("Audio"), Font("Font"), Export("Export"), Crash("Crash"), Perf("Performa"), Ui("UI"), Auth("Auth")
}

data class YmLogEntry(
    val atMs: Long, val cat: YmLogCat, val stage: String, val subject: String,
    val status: String, val durMs: Long?, val detail: String, val cause: String, val next: String
) {
    fun human(): String {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(atMs))
        val dur = durMs?.let { " · ${it}ms" } ?: ""
        val base = "$time · ${cat.label} · $stage · ${subject.ifBlank { "-" }} · $status$dur"
        val extra = listOf(
            detail.takeIf { it.isNotBlank() }?.let { "Detail: $it" },
            cause.takeIf { it.isNotBlank() }?.let { "Sebab: $it" },
            next.takeIf { it.isNotBlank() }?.let { "Berikutnya: $it" }
        ).filterNotNull().joinToString("\n  ")
        return if (extra.isBlank()) base else "$base\n  $extra"
    }
}

object YmLog {
    val entries: SnapshotStateList<YmLogEntry> = mutableStateListOf()
    private const val MAX_DEBUG = 600
    private const val MAX_RELEASE = 40

    fun sanitize(raw: String): String {
        var s = raw
        s = s.replace(Regex("https?://\\S+"), "[url]")
        s = s.replace(Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+"), "$1[redacted]")
        s = s.replace(Regex("(?i)((?:token|password|passwd|secret|api[_-]?key|authorization|cookie|session)\\s*[:=]\\s*)\\S+"), "$1[redacted]")
        s = s.replace(Regex("\\?[A-Za-z0-9_=&%+.-]+"), "?[query]")
        // Token/kode acak panjang (campuran huruf+angka) disensor, tapi kata
        // judul preset yang panjang tanpa angka tetap terbaca manusia.
        s = s.replace(Regex("\\b(?=[A-Za-z0-9_-]*\\d)[A-Za-z0-9_-]{28,}\\b"), "[redacted]")
        return s.take(500)
    }

    fun add(cat: YmLogCat, stage: String, subject: String = "", status: String = "OK",
            durMs: Long? = null, detail: String = "", cause: String = "", next: String = "") {
        val isError = status.startsWith("Gagal") || status.startsWith("Error") || cat == YmLogCat.Crash
        if (!BuildConfig.DEBUG && !isError) return
        val entry = YmLogEntry(
            System.currentTimeMillis(), cat, sanitize(stage), sanitize(subject), sanitize(status), durMs,
            if (BuildConfig.DEBUG) sanitize(detail) else "",
            if (BuildConfig.DEBUG) sanitize(cause) else "",
            if (BuildConfig.DEBUG) sanitize(next) else ""
        )
        synchronized(entries) {
            entries.add(entry)
            val cap = if (BuildConfig.DEBUG) MAX_DEBUG else MAX_RELEASE
            while (entries.size > cap) entries.removeAt(0)
        }
        runCatching {
            val coreCat = when (cat) {
                YmLogCat.Route -> LogCat.ROUTE; YmLogCat.Api -> LogCat.API
                YmLogCat.Import -> LogCat.IMPORT; YmLogCat.Parser -> LogCat.PARSER
                YmLogCat.Effect -> LogCat.EFFECT; YmLogCat.Gl -> LogCat.GL
                YmLogCat.Media -> LogCat.MEDIA; YmLogCat.Audio -> LogCat.AUDIO
                YmLogCat.Font -> LogCat.FONT; YmLogCat.Export -> LogCat.EXPORT
                YmLogCat.Crash -> LogCat.CRASH; YmLogCat.Perf -> LogCat.PERF
                YmLogCat.Ui -> LogCat.ROUTE; YmLogCat.Auth -> LogCat.AUTH
            }
            val level = when {
                status.startsWith("Gagal") -> LogLevel.ERROR
                status == "Peringatan" -> LogLevel.WARN
                status == "OK" -> LogLevel.OK
                else -> LogLevel.INFO
            }
            DebugLog.log(coreCat, level,
                stage + if (subject.isNotBlank()) " — $subject" else "",
                detail, durMs, cause = cause, next = next)
        }
    }

    fun error(cat: YmLogCat, stage: String, subject: String, e: Throwable, next: String) {
        add(cat, stage, subject, "Gagal", null, e.javaClass.simpleName,
            e.message?.let { sanitize(it) } ?: "tidak ada pesan error", next)
    }

    fun exportText(): String = buildString {
        appendLine("YouMotion Debug Log")
        appendLine("Waktu ekspor: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        appendLine("Perangkat: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Build: ${if (BuildConfig.DEBUG) "debug" else "release"} · ${entries.size} catatan · sudah tersanitasi")
        appendLine("---")
        entries.forEach { appendLine(it.human()) }
    }

    fun clear() { synchronized(entries) { entries.clear() } }
}

suspend fun <T> ymTimed(cat: YmLogCat, stage: String, subject: String, nextOnError: String, block: suspend () -> T): T {
    val start = System.currentTimeMillis()
    return try {
        val result = block()
        YmLog.add(cat, stage, subject, "OK", System.currentTimeMillis() - start)
        result
    } catch (e: Exception) {
        YmLog.add(cat, stage, subject, "Gagal", System.currentTimeMillis() - start,
            e.javaClass.simpleName, e.message ?: "tidak ada pesan error", nextOnError)
        throw e
    }
}

/* ------------------------------------------------------------------ */
/* Logika murni UI/export — di-unit-test di JVM tanpa perangkat.       */
/* ------------------------------------------------------------------ */

/**
 * Dimensi export dari pilihan resolusi. Angka pilihan = sisi pendek target
 * (360/540/720/1080), aspek scene dipertahankan, tidak pernah upscale
 * melebihi ukuran asli (itu resolusi palsu), hasil selalu genap untuk
 * H.264. UI menampilkan dimensi hasil ini persis sebelum export jalan,
 * jadi penyesuaian genap/tidak-upscale tidak pernah diam-diam.
 */
fun ymExportDimensions(sceneW: Int, sceneH: Int, resolution: String): Pair<Int, Int> {
    val w = sceneW.coerceAtLeast(16)
    val h = sceneH.coerceAtLeast(16)
    val shortSide = min(w, h)
    val targetShort = resolution.toIntOrNull()?.coerceAtLeast(16) ?: shortSide
    val scale = min(1f, targetShort.toFloat() / shortSide)
    fun even(v: Float): Int {
        val r = v.roundToInt().coerceAtLeast(16)
        return if (r % 2 == 0) r else (r - 1).coerceAtLeast(16)
    }
    return even(w * scale) to even(h * scale)
}

/** Estimasi byte export (video+audio) — sama dengan hitungan ExportEngine. */
fun ymExportEstimateBytes(durationMs: Long, videoMbps: Int, hasAudio: Boolean): Long =
    ExportMath.estimateBytes(durationMs, videoMbps * 1_000_000, if (hasAudio) 160_000 else 0)

/** True bila estimasi melewati cap dan UI wajib minta konfirmasi dulu. */
fun ymNeedsCapConfirmation(estimateBytes: Long, capBytes: Long = ExportMath.DEFAULT_MAX_BYTES): Boolean =
    capBytes > 0 && estimateBytes > capBytes

/**
 * Bitrate video terbesar (Mbps, bulat) yang estimasinya muat di cap.
 * 0 bila bahkan 1 Mbps tidak muat (durasi sangat panjang).
 */
fun ymBitrateFittingCap(durationMs: Long, hasAudio: Boolean,
                        capBytes: Long = ExportMath.DEFAULT_MAX_BYTES): Int {
    for (mbps in 40 downTo 1) {
        if (!ymNeedsCapConfirmation(ymExportEstimateBytes(durationMs, mbps, hasAudio), capBytes)) return mbps
    }
    return 0
}

/** Nama file export aman untuk MediaStore/filesystem. */
fun ymExportFileName(title: String, atMs: Long): String {
    val clean = title.trim().replace(Regex("[^A-Za-z0-9 _-]"), "")
        .replace(Regex("\\s+"), "-").trim('-').take(48).ifBlank { "preset" }
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(atMs))
    return "YouMotion-$clean-$stamp.mp4"
}

/** Fraksi posisi timeline 0..1, aman untuk total 0/negatif. */
fun ymTimelineFraction(timeMs: Long, totalMs: Long): Float =
    if (totalMs <= 0) 0f else (timeMs.toFloat() / totalMs).coerceIn(0f, 1f)

/** Langkah satu frame dalam ms (fps tidak bulat membagi 1000). */
fun ymFrameStepMs(fps: Int): Long =
    if (fps <= 0) 16L else max(1L, (1000f / fps).roundToInt().toLong())

/** Nomor frame pada posisi ms. */
fun ymFrameIndex(timeMs: Long, fps: Int): Long =
    if (fps <= 0 || timeMs <= 0) 0L else (timeMs * fps / 1000f).roundToInt().toLong()

/**
 * Rect crop murni: [x, y, w, h] di dalam bitmap sumber. Rasio target
 * dipertahankan, zoom memperkecil area, offset -1..1 menggeser.
 */
fun ymCropRect(srcW: Int, srcH: Int, ratio: Float?, zoom: Float,
               offsetX: Float, offsetY: Float): IntArray {
    val w = srcW.coerceAtLeast(1)
    val h = srcH.coerceAtLeast(1)
    var targetW = w
    var targetH = h
    if (ratio != null && ratio > 0f && ratio.isFinite()) {
        if (w.toFloat() / h > ratio) targetW = (h * ratio).roundToInt()
        else targetH = (w / ratio).roundToInt()
    }
    val z = if (zoom.isFinite()) zoom.coerceAtLeast(1f) else 1f
    targetW = (targetW / z).roundToInt().coerceIn(1, w)
    targetH = (targetH / z).roundToInt().coerceIn(1, h)
    val maxX = w - targetW
    val maxY = h - targetH
    val ox = if (offsetX.isFinite()) offsetX.coerceIn(-1f, 1f) else 0f
    val oy = if (offsetY.isFinite()) offsetY.coerceIn(-1f, 1f) else 0f
    val x = ((maxX / 2f) + ox * (maxX / 2f)).roundToInt().coerceIn(0, maxX)
    val y = ((maxY / 2f) + oy * (maxY / 2f)).roundToInt().coerceIn(0, maxY)
    return intArrayOf(x, y, targetW, targetH)
}

/**
 * Slot ganti foto/video utama. Memakai MediaSlots: rekursif embedScene,
 * media ber-src sama digabung satu unit (Foto 1 dipakai banyak layer
 * diganti sekali), jenis dari file media. Bila preset tidak punya media,
 * satu slot Foto 1 tetap ditawarkan (bitmap diterapkan ke layer media
 * pertama yang muncul — bila tidak ada, UI jujur bahwa belum tampil).
 */
fun ymMediaSlots(scene: Scene?): List<YmMediaSlot> {
    if (scene == null) return listOf(YmMediaSlot("utama", "Foto 1", "image", ""))
    val infos = MediaSlots.collect(scene)
    if (infos.isEmpty()) return listOf(YmMediaSlot("utama", "Foto 1", "image", ""))
    // Petakan src -> instance layer (termasuk nested) untuk apply per-layer.
    val layersBySrc = LinkedHashMap<String, MutableList<Layer>>()
    fun walk(sc: Scene) {
        for (layer in sc.layers) {
            val isMedia = layer.fillType == "media" || layer.tag == "image" || layer.tag == "video"
            if (isMedia && layer.src.isNotBlank() && layer.tag != "audio") {
                layersBySrc.getOrPut(layer.src) { mutableListOf() } += layer
            }
            layer.nested?.let { walk(it) }
        }
    }
    walk(scene)
    return infos.map { info ->
        val layers = layersBySrc[info.src].orEmpty()
        val first = layers.firstOrNull()
        val size = first?.let { vec(it.props["size"]?.value, 0f, 0f) }
        val ratio = if (size != null && size.first > 0f && size.second > 0f)
            kotlin.math.abs(size.first / size.second) else null
        YmMediaSlot(
            layerId = info.layerIds.firstOrNull() ?: info.key,
            label = info.label,
            kind = if (info.kind == MediaKind.VIDEO) "video" else "image",
            src = info.src,
            layer = first,
            ratio = ratio,
            layers = layers,
            key = info.key
        )
    }
}

/** Kunci stabil slot di state UI (id layer bisa kosong/dobel). */
fun ymSlotKey(slot: YmMediaSlot, index: Int): String =
    slot.key.ifBlank { "$index|${slot.layerId}|${slot.label}" }

class MainActivity : ComponentActivity() {
    // Nonce ikut disertakan: mengetuk link/file yang sama untuk kedua kali
    // harus tetap diproses, bukan ditelan karena nilainya sama persis.
    private val ymDeepLinkState = mutableStateOf<Pair<Pair<String, String>, Int>?>(null)
    private val ymSharedUriState = mutableStateOf<Pair<Uri, Int>?>(null)
    private var ymIntentNonce = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleCacheClean(this)
        ymDeepLinkState.value = parseShareLink(intent?.data)?.let { it to ++ymIntentNonce }
        ymSharedUriState.value = ymSharedUriFrom(intent)?.let { it to ++ymIntentNonce }
        YmLog.add(YmLogCat.Route, "Aplikasi dibuka", "MainActivity", "OK", null,
            "deepLink=${ymDeepLinkState.value != null}, fileBersama=${ymSharedUriState.value != null}")
        setContent { YmApp(ymDeepLinkState.value, ymSharedUriState.value) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseShareLink(intent.data)?.let { ymDeepLinkState.value = it to ++ymIntentNonce }
        ymSharedUriFrom(intent)?.let { ymSharedUriState.value = it to ++ymIntentNonce }
        YmLog.add(YmLogCat.Route, "Intent baru diterima", "MainActivity", "OK")
    }

    private fun ymSharedUriFrom(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        @Suppress("DEPRECATION")
        return intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
    }
}

@Composable
fun YmApp(deepLink: Pair<Pair<String, String>, Int>? = null, sharedUri: Pair<Uri, Int>? = null) {
    val ctx = LocalContext.current
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val themeMode = prefs?.get(Prefs.theme) ?: "system"
    val dark = when (themeMode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    var entered by rememberSaveable { mutableStateOf(false) }
    MaterialTheme(colorScheme = if (dark) YmDarkColors else YmLightColors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            when {
                prefs == null -> YmLoadingScreen()
                prefs?.get(Prefs.started) != true && !entered -> YmWelcome { entered = true }
                else -> YmMainShell(deepLink, sharedUri)
            }
        }
    }
}

@Composable
fun YmLoadingScreen() {
    val pulse = rememberInfiniteTransition(label = "splash")
    val scale by pulse.animateFloat(0.94f, 1.04f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "logoScale")
    Box(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B100C), YmGreenDark))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), "YouMotion", Modifier.size(132.dp).scale(scale).clip(RoundedCornerShape(32.dp)))
            Spacer(Modifier.height(20.dp))
            CircularProgressIndicator(color = YmMint)
            Spacer(Modifier.height(12.dp))
            Text("Menyiapkan YouMotion…", color = Color.White)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YmWelcome(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        YmLog.add(YmLogCat.Route, "Splash/Welcome ditampilkan", "Welcome", "OK", null,
            if (BuildConfig.DEBUG) "build debug, login bisa dilewati" else "build release")
        delay(650); ready = true
        YmLog.add(YmLogCat.Perf, "Splash siap", "Welcome", "OK", System.currentTimeMillis() - start)
    }
    val logoScale by animateFloatAsState(
        if (ready) 1f else 0.82f,
        spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "logo"
    )
    Box(
        Modifier.fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF0B100C), YmGreenDark, YmGreen)))
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 380.dp)) {
            Box(contentAlignment = Alignment.Center) {
                repeat(3) { i ->
                    val ring = rememberInfiniteTransition(label = "ring$i")
                    val s by ring.animateFloat(
                        1f + i * 0.16f, 1.22f + i * 0.16f,
                        infiniteRepeatable(tween(1600 + i * 250), RepeatMode.Reverse), label = "s"
                    )
                    Box(Modifier.size(168.dp).scale(s).border(1.dp, YmMint.copy(alpha = 0.22f), CircleShape))
                }
                Image(painterResource(R.drawable.logo), "YouMotion", Modifier.size(150.dp).scale(logoScale).clip(RoundedCornerShape(36.dp)))
            }
            Spacer(Modifier.height(28.dp))
            Text("YouMotion", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(
                "Pemutar preset Alight Motion. Import, ganti foto, atur timeline, putar.",
                color = Color(0xFFE3FBE9), modifier = Modifier.padding(top = 8.dp)
            )
            Spacer(Modifier.height(16.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                        if (BuildConfig.DEBUG_LOGIN_BYPASS) "Debug: login bisa dilewati"
                        else if (BuildConfig.AUTH_BACKEND_LIVE) "Wajib daftar"
                        else "Akun opsional",
                        "Preset lokal", "Finder + For You"
                    ).forEach { chip ->
                    Text(
                        chip, color = Color(0xFF00210F), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(YmMint, RoundedCornerShape(99.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            LinearProgressIndicator(
                progress = { if (ready) 1f else 0.45f },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                color = YmMint, trackColor = Color.White.copy(0.18f)
            )
            Text(
                if (ready) "Siap. Ketuk Mulai untuk masuk." else "Menyiapkan YouMotion untuk HP ini…",
                color = Color.White.copy(0.82f), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    if (saving) return@Button
                    saving = true
                    scope.launch {
                        runCatching { ctx.dataStore.edit { it[Prefs.started] = true } }
                            .onFailure { YmLog.error(YmLogCat.Ui, "Simpan status mulai", "Welcome", it, "Tetap masuk; status dicoba lagi saat aplikasi dibuka") }
                        YmLog.add(YmLogCat.Route, "Masuk dari Welcome", "Home", "OK")
                        onDone()
                    }
                },
                enabled = ready && !saving,
                modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(containerColor = YmMint, contentColor = Color(0xFF00210F))
            ) {
                Text(if (ready) "Mulai Sekarang" else "Memuat…", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
            if (BuildConfig.DEBUG_LOGIN_BYPASS) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        if (saving) return@OutlinedButton
                        saving = true
                        scope.launch {
                            runCatching {
                                ctx.dataStore.edit {
                                    it[Prefs.started] = true
                                    it[Prefs.debugSession] = true
                                }
                            }.onFailure {
                                YmLog.error(YmLogCat.Auth, "Simpan sesi debug lokal", "Welcome", it,
                                    "Tetap masuk untuk sesi ini; coba lagi dari About bila perlu")
                            }
                            YmLog.add(YmLogCat.Auth, "Login dilewati (Debug)", "Sesi debug lokal", "OK", null,
                                "Tidak ada token server; fitur akun/share tetap butuh login asli",
                                "", "Akhiri sesi debug dari About bila ingin tes login")
                            onDone()
                        }
                    },
                    enabled = ready && !saving,
                    modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) { Text("Lewati (Debug)", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
fun ymRememberOnline(): Boolean {
    val ctx = LocalContext.current
    var online by remember { mutableStateOf(true) }
    DisposableEffect(ctx) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        fun refresh() {
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        refresh()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { refresh() }
            override fun onLost(network: Network) { refresh() }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { refresh() }
        }
        runCatching { cm?.registerNetworkCallback(NetworkRequest.Builder().build(), callback) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(callback) } }
    }
    LaunchedEffect(online) {
        YmLog.add(YmLogCat.Api, "Status jaringan", if (online) "Online" else "Offline",
            if (online) "OK" else "Peringatan", null, "",
            if (online) "" else "Tidak ada koneksi internet aktif",
            if (online) "" else "Preset lokal tetap bisa dibuka; Finder/For You menunggu koneksi")
    }
    return online
}

@Composable
fun YmMainShell(deepLink: Pair<Pair<String, String>, Int>? = null, sharedUri: Pair<Uri, Int>? = null) {
    val ctx = LocalContext.current
    val api = remember { Api() }
    val db = remember { Room.databaseBuilder(ctx, AppDb::class.java, "youmotion.db").addMigrations(MIGRATION_1_2).build() }
    var tabName by rememberSaveable { mutableStateOf(YmTab.Home.name) }
    val tab = YmTab.entries.firstOrNull { it.name == tabName } ?: YmTab.Home
    var playerPreset by remember { mutableStateOf<PresetEntity?>(null) }
    // Id preset editor disimpan: setelah proses mati/rotasi paksa editor
    // dibuka lagi dari library, bukan jatuh ke Home tanpa penjelasan.
    var playerPresetId by rememberSaveable { mutableStateOf<String?>(null) }
    var showDebug by rememberSaveable { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastSeq by remember { mutableIntStateOf(0) }
    var deepLinkHandled by rememberSaveable { mutableStateOf<String?>(null) }
    var sharedHandled by rememberSaveable { mutableStateOf<String?>(null) }
    val online = ymRememberOnline()
    val scope = rememberCoroutineScope()
    val saveableHolder = rememberSaveableStateHolder()

    fun showToast(msg: String) {
        toast = msg
        val seq = ++toastSeq
        scope.launch { delay(3400); if (toastSeq == seq) toast = null }
    }
    fun closePreset() {
        playerPreset = null
        playerPresetId = null
    }
    fun goTab(t: YmTab) {
        if (tab != t) YmLog.add(YmLogCat.Route, "Pindah tab", t.label, "OK")
        tabName = t.name
    }
    fun openPreset(p: PresetEntity) {
        YmLog.add(YmLogCat.Route, "Buka editor", p.title, "OK", null, "${p.layerCount} layer")
        playerPreset = p
        playerPresetId = p.id
    }

    LaunchedEffect(playerPresetId) {
        val id = playerPresetId ?: return@LaunchedEffect
        if (playerPreset?.id == id) return@LaunchedEffect
        val restored = withContext(Dispatchers.IO) { runCatching { db.presets().byId(id) }.getOrNull() }
        if (restored != null) {
            playerPreset = restored
            YmLog.add(YmLogCat.Route, "Editor dipulihkan", restored.title, "OK", null,
                "state editor kembali setelah aplikasi dibuat ulang")
        } else {
            playerPresetId = null
            showToast("Preset yang terakhir dibuka sudah tidak ada di library")
        }
    }

    LaunchedEffect(deepLink) {
        val (link, nonce) = deepLink ?: return@LaunchedEffect
        val key = "${link.first}/${link.second}#$nonce"
        if (deepLinkHandled == key) return@LaunchedEffect
        deepLinkHandled = key
        showToast("Membuka preset dari @${link.first}…")
        runCatching {
            ymTimed(YmLogCat.Import, "Import deep link share", "@${link.first}",
                "Coba buka link yang sama di YouMotion web, atau import file XML/ZIP presetnya") {
                saveResolved(ctx, api, db,
                    withContext(Dispatchers.IO) { api.getShare(link.first, link.second) },
                    "", link.first, "", "", "")
            }
        }.onSuccess { openPreset(it) }
            .onFailure { showToast("Preset share belum bisa dibuka: ${it.message ?: "gagal"}") }
    }
    LaunchedEffect(sharedUri) {
        val (uri, nonce) = sharedUri ?: return@LaunchedEffect
        val key = "$uri#$nonce"
        if (sharedHandled == key) return@LaunchedEffect
        sharedHandled = key
        showToast("Mengimport file preset…")
        runCatching {
            ymTimed(YmLogCat.Import, "Import file dari aplikasi lain", "XML/ZIP",
                "Pastikan file adalah preset Alight Motion (.xml/.zip)") { importFile(ctx, db, uri) }
        }.onSuccess { openPreset(it) }
            .onFailure { showToast(it.message ?: "Import file gagal") }
    }

    BackHandler(enabled = showDebug && BuildConfig.DEBUG) { showDebug = false }
    BackHandler(enabled = !showDebug && playerPreset != null) { closePreset() }
    BackHandler(enabled = !showDebug && playerPreset == null && tab != YmTab.Home) { goTab(YmTab.Home) }

    Scaffold(
        bottomBar = {
            if (playerPreset == null && !(showDebug && BuildConfig.DEBUG)) NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp
            ) {
                YmTab.entries.forEach { t ->
                    val selected = tab == t
                    val iconScale by animateFloatAsState(if (selected) 1.14f else 1f, spring(dampingRatio = 0.6f), label = "navIcon")
                    NavigationBarItem(
                        selected = selected, onClick = { goTab(t) },
                        label = { Text(t.label, fontSize = 11.sp) },
                        icon = {
                            val icon = when (t) {
                                YmTab.Home -> Icons.Filled.Home
                                YmTab.Finder -> Icons.Filled.Search
                                YmTab.ForYou -> Icons.Filled.PlayArrow
                                YmTab.Preset -> Icons.Filled.Folder
                                YmTab.About -> Icons.Filled.Info
                            }
                            Icon(icon, t.label, Modifier.scale(iconScale))
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White, selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = YmGreen, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        },
        snackbarHost = {
            AnimatedVisibility(toast != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
                Snackbar(
                        Modifier.padding(16.dp),
                        action = { TextButton(onClick = { toast = null }) { Text("Tutup") } }
                    ) { Text(toast.orEmpty()) }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            AnimatedVisibility(!online && playerPreset == null) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFFFFF3E0)).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.WifiOff, null, tint = Color(0xFF8D5A00), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Offline — preset lokal tetap bisa dibuka, Finder/For You menunggu koneksi.",
                        color = Color(0xFF5D3D00), fontSize = 12.sp
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    showDebug && BuildConfig.DEBUG -> YmDebugLogScreen(onBack = { showDebug = false }, toast = ::showToast)
                    else -> AnimatedContent(
                        playerPreset, transitionSpec = {
                            fadeIn(tween(220)) + scaleIn(initialScale = 0.98f) togetherWith fadeOut(tween(160))
                        }, label = "player"
                    ) { preset ->
                        if (preset != null) saveableHolder.SaveableStateProvider("player-${preset.id}") {
                            YmPlayerScreen(
                                preset, onBack = { closePreset() }, toast = ::showToast,
                                onDebug = { showDebug = true }
                            )
                        } else AnimatedContent(
                            tab, transitionSpec = {
                                fadeIn(tween(200)) + slideInHorizontally { it / 12 } togetherWith fadeOut(tween(150))
                            }, label = "tab"
                        ) { current ->
                            saveableHolder.SaveableStateProvider("tab-${current.name}") {
                            when (current) {
                                YmTab.Home -> YmHomeScreen(api, db, online, go = ::goTab, open = ::openPreset, toast = ::showToast)
                                YmTab.Finder -> YmFinderScreen(api, db, online, open = ::openPreset, toast = ::showToast)
                                YmTab.ForYou -> YmForYouScreen(api, db, online, open = ::openPreset, toast = ::showToast)
                                YmTab.Preset -> YmPresetScreen(api, db, open = ::openPreset, toast = ::showToast)
                                YmTab.About -> YmAboutScreen(api, toast = ::showToast, onDebug = { showDebug = true })
                            }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun YmTopBar(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(10.dp))
        Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        action()
    }
}

@Composable
fun YmStagger(index: Int, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay((index % 8) * 45L); visible = true }
    AnimatedVisibility(visible, enter = fadeIn(tween(260)) + slideInVertically(spring(dampingRatio = 0.8f)) { it / 6 }) {
        content()
    }
}

@Composable
fun YmHomeScreen(api: Api, db: AppDb, online: Boolean, go: (YmTab) -> Unit, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var busyStage by remember { mutableStateOf("") }
    var pingGen by remember { mutableIntStateOf(0) }
    var ping by remember { mutableStateOf("Mengecek backend…") }
    var pingOk by remember { mutableStateOf<Boolean?>(null) }
    val presetsState by db.presets().all().collectAsState(initial = null)
    val presets = presetsState.orEmpty()
    val presetsLoaded = presetsState != null

    suspend fun checkPing() {
        val gen = ++pingGen
        ping = "Mengecek backend…"; pingOk = null
        runCatching {
            ymTimed(YmLogCat.Api, "Ping backend", "Home", "Periksa koneksi, lalu ketuk ikon refresh") {
                withContext(Dispatchers.IO) { api.ping() }
            }
        }.onSuccess { j ->
            if (gen != pingGen) return@onSuccess
            pingOk = true
            ping = "Backend v${j.optString("version")} · Finder ${if (j.optBoolean("finder")) "nyala" else "mati"} · Resolver ${if (j.optBoolean("resolverMiddleware")) "nyala" else "mati"}"
        }.onFailure {
            if (gen != pingGen) return@onFailure
            pingOk = false
            ping = if (online) "Backend belum terjangkau" else "Offline — backend tidak dicek"
        }
    }
    LaunchedEffect(online) { checkPing() }

    fun doImport() {
        val clean = link.trim()
        if (busy) return
        if (clean.isBlank()) { toast("Tempel link dulu"); return }
        if (!clean.startsWith("https://") && !clean.startsWith("http://")) {
            toast("Link harus diawali http/https"); return
        }
        busy = true; busyStage = "Menghubungi server preset…"
        scope.launch {
            runCatching {
                ymTimed(YmLogCat.Import, "Import dari link", "Home",
                    "Periksa link masih aktif, atau coba import file XML/ZIP") {
                    importFromLink(ctx, api, db, clean)
                }
            }.onSuccess { busyStage = "Preset siap"; open(it) }
                .onFailure { toast(it.message ?: "Import gagal") }
            busy = false; busyStage = ""
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { YmTopBar("YouMotion") }
        item {
            YmStagger(0) {
                Card(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(30.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Box(Modifier.background(Brush.linearGradient(listOf(YmGreenDark, YmGreen, Color(0xFF2F9E62)))).padding(22.dp)) {
                        Column {
                            Text("PRESET PLAYER", color = YmMint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text("Putar preset Alight Motion dengan fotomu", color = Color.White, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                                Box(
                                    Modifier.size(9.dp).background(
                                        when (pingOk) { true -> YmMint; false -> Color(0xFFFFB74D); null -> Color.White.copy(0.6f) },
                                        CircleShape
                                    )
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(ping, color = Color(0xFFE3FBE9), fontSize = 13.sp, modifier = Modifier.weight(1f))
                                IconButton(onClick = { scope.launch { checkPing() } }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Filled.Refresh, "Cek ulang backend", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                            OutlinedTextField(
                                link, { link = it }, placeholder = { Text("Tempel link preset / TikTok") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), enabled = !busy,
                                trailingIcon = {
                                    if (link.isNotEmpty()) IconButton(onClick = { link = "" }) { Icon(Icons.Filled.Close, "Hapus link") }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { doImport() }),
                                
                                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White)
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                        if (pasted.isBlank()) toast("Clipboard kosong") else link = pasted
                                    },
                                    enabled = !busy, shape = RoundedCornerShape(99.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                                ) { Text("Tempel") }
                                Button(
                                    onClick = { doImport() },
                                    enabled = !busy, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(99.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = YmMint, contentColor = Color(0xFF00210F))
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp)); Text(busyStage, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    } else Text("Muat Preset", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Text("Mulai dari", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    YmActionCard("Preset Finder", "Cari preset baru", Icons.Filled.Search, Modifier.weight(1f), 1) { go(YmTab.Finder) }
                    YmActionCard("For You", "Swipe preset video", Icons.Filled.PlayArrow, Modifier.weight(1f), 2) { go(YmTab.ForYou) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    YmActionCard("Preset Saya", "Library lokal", Icons.Filled.Folder, Modifier.weight(1f), 3) { go(YmTab.Preset) }
                    YmActionCard("Tentang", "Versi 1.0.0", Icons.Filled.Info, Modifier.weight(1f), 4) { go(YmTab.About) }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Terakhir dibuka", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { go(YmTab.Preset) }) { Text("Lihat semua") }
            }
        }
        when {
            !presetsLoaded -> item { YmSkeletonRow() }
            presets.isEmpty() -> item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Belum ada preset yang dibuka.", fontWeight = FontWeight.SemiBold)
                        Text("Cari di Finder atau import link di atas, preset akan tersimpan di sini.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Button(onClick = { go(YmTab.Finder) }, shape = RoundedCornerShape(99.dp)) { Text("Buka Finder") }
                    }
                }
            }
            else -> item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(presets.take(10), key = { it.id }) { p -> YmPresetMiniCard(p) { open(p) } }
                }
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Cara kerja", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    listOf("Cari atau import preset", "Ganti foto/video utama", "Putar, atur timeline, export lokal").forEachIndexed { i, s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(28.dp).background(YmGreen, CircleShape), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(10.dp)); Text(s)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun YmActionCard(title: String, sub: String, icon: ImageVector, modifier: Modifier, index: Int, onClick: () -> Unit) {
    YmStagger(index) {
        Card(
            modifier.semantics { contentDescription = "$title. $sub"; role = Role.Button }
                .clickable { onClick() },
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(Modifier.padding(16.dp)) {
                Box(
                    Modifier.size(46.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(15.dp)),
                    contentAlignment = Alignment.Center
                ) { Icon(icon, title, tint = YmGreen) }
                Spacer(Modifier.height(12.dp))
                Text(title, fontWeight = FontWeight.Bold)
                Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun YmPresetMiniCard(p: PresetEntity, onClick: () -> Unit) {
    Card(
        Modifier.width(148.dp)
            .semantics { contentDescription = "Buka preset ${p.title}, ${p.layerCount} layer"; role = Role.Button }
            .clickable { onClick() },
        shape = RoundedCornerShape(22.dp)
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.8f)
                    .background(Brush.linearGradient(listOf(YmGreenDark, Color(0xFF2F9E62)))),
                contentAlignment = Alignment.Center
            ) {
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
fun YmSkeletonRow() {
    val transition = rememberInfiniteTransition(label = "skelRow")
    val alpha by transition.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(3) {
            Box(Modifier.width(148.dp).aspectRatio(0.62f).clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)))
        }
    }
}

@Composable
fun YmFinderScreen(api: Api, db: AppDb, online: Boolean, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var items by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
    var nextPage by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<FeedItem?>(null) }
    var using by remember { mutableStateOf<String?>(null) }
    // Generasi muat: respons pencarian lama tidak boleh menimpa yang baru,
    // dan halaman berikutnya tidak boleh nyangkut ke query yang sudah ganti.
    var loadGen by remember { mutableIntStateOf(0) }
    var firstLoad by remember { mutableStateOf(true) }
    val gridState = rememberLazyGridState()
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val favs = prefs?.get(Prefs.favs) ?: emptySet()

    suspend fun load(reset: Boolean) {
        if (!reset && (loadingMore || loading || nextPage == null)) return
        val gen = if (reset) ++loadGen else loadGen
        val querySnapshot = query.trim()
        if (reset) { loading = true; error = null } else loadingMore = true
        val pageToLoad = if (reset) 1 else (nextPage ?: 1)
        runCatching {
            ymTimed(YmLogCat.Api, "Muat Finder", "halaman $pageToLoad${if (querySnapshot.isBlank()) "" else ", cari"}",
                "Periksa koneksi lalu ketuk Coba Lagi") {
                withContext(Dispatchers.IO) { api.feed(querySnapshot, pageToLoad) }
            }
        }.onSuccess { (list, next) ->
            if (gen != loadGen) return@onSuccess
            items = if (reset) list else (items + list).distinctBy { it.stableKey }
            nextPage = next
            YmLog.add(YmLogCat.Api, "Hasil Finder", "halaman $pageToLoad", "OK", null,
                "${list.size} preset, halaman berikutnya=${next ?: "tidak ada"}")
        }.onFailure {
            if (gen != loadGen || it is CancellationException) return@onFailure
            if (items.isEmpty() || reset) error = it.message ?: "Gagal memuat Finder"
            else toast("Gagal memuat lagi: ${it.message ?: "coba lagi"}")
        }
        if (gen == loadGen) { loading = false; loadingMore = false }
    }

    fun useItem(item: FeedItem, stage: String) {
        if (using != null) { toast("Tunggu import preset sebelumnya selesai"); return }
        using = item.stableKey
        scope.launch {
            runCatching {
                ymTimed(YmLogCat.Import, stage, item.title,
                    "Coba preset lain, atau import link presetnya langsung") {
                    importFeedItem(ctx, api, db, item)
                }
            }.onSuccess { open(it) }
                .onFailure { toast(it.message ?: "Gagal memakai preset") }
            using = null
        }
    }

    LaunchedEffect(query) {
        if (firstLoad) {
            firstLoad = false
            load(true)
        } else {
            delay(450)
            load(true)
        }
    }

    Column(Modifier.fillMaxSize()) {
        YmTopBar("Preset Finder") {
            IconButton(onClick = { scope.launch { load(true) } }, enabled = !loading) {
                Icon(Icons.Filled.Refresh, "Refresh Finder")
            }
        }
        OutlinedTextField(
            query, { query = it }, placeholder = { Text("Cari preset, kreator, tag…") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Filled.Close, "Hapus pencarian")
                }
            },
            singleLine = true, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(99.dp),
            keyboardActions = KeyboardActions(onSearch = { scope.launch { load(true) } }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
        )
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && items.isEmpty() -> YmSkeletonGrid()
                error != null && items.isEmpty() -> YmErrorState(
                    if (!online) "Offline. Finder butuh koneksi internet." else error!!,
                    retryLabel = "Coba Lagi"
                ) { scope.launch { load(true) } }
                items.isEmpty() && !loading -> YmEmptyState("Preset tidak ditemukan", "Coba kata kunci lain atau hapus pencarian.")
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(minSize = 158.dp), state = gridState,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(items, key = { _, it -> it.stableKey }) { index, item ->
                        YmFeedCard(
                            item, index, favs.contains(item.id), using == item.stableKey,
                            useEnabled = using == null,
                            onPreview = { selected = item },
                            onFav = {
                                scope.launch {
                                    runCatching {
                                        ctx.dataStore.edit { p ->
                                            val set = (p[Prefs.favs] ?: emptySet()).toMutableSet()
                                            if (!set.add(item.id)) set.remove(item.id)
                                            p[Prefs.favs] = set
                                        }
                                    }.onFailure { toast("Favorit gagal disimpan") }
                                }
                            },
                            onUse = { useItem(item, "Pakai preset Finder") }
                        )
                    }
                    if (nextPage != null) item(span = { GridItemSpan(maxLineSpan) }) {
                        Button(
                            onClick = { scope.launch { load(false) } }, enabled = !loadingMore,
                            modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(99.dp)
                        ) {
                            if (loadingMore) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            else Text("Muat lagi")
                        }
                    }
                }
            }
            selected?.let { item ->
                YmFeedPreviewSheet(
                    item = item,
                    busy = using == item.stableKey,
                    onClose = { selected = null },
                    onUse = {
                        selected = null
                        useItem(item, "Pakai preset dari preview")
                    }
                )
            }
        }
    }
}

@Composable
fun YmFeedPreviewSheet(item: FeedItem, busy: Boolean, onClose: () -> Unit, onUse: () -> Unit) {
    BackHandler { onClose() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(0.45f))
            .semantics { contentDescription = "Tutup preview" }
            .clickable { onClose() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Card(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(12.dp).clickable { },
            shape = RoundedCornerShape(28.dp)
        ) {
            Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.width(44.dp).height(5.dp).clip(RoundedCornerShape(99.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(item.creator, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Tutup preview") }
                }
                if (item.thumb.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().aspectRatio(0.9f).clip(RoundedCornerShape(20.dp)).background(Color.Black)) {
                        AsyncImage(item.thumb, null, Modifier.fillMaxSize().blur(22.dp), contentScale = ContentScale.Crop)
                        AsyncImage(item.thumb, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(item.description, maxLines = 4, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(99.dp)) { Text("Tutup") }
                    Button(onClick = onUse, enabled = !busy, modifier = Modifier.weight(1.4f).height(52.dp), shape = RoundedCornerShape(99.dp)) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text("Gunakan Preset", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun YmFeedCard(item: FeedItem, index: Int, fav: Boolean, busy: Boolean, useEnabled: Boolean = true, onPreview: () -> Unit, onFav: () -> Unit, onUse: () -> Unit) {
    YmStagger(index) {
        Card(shape = RoundedCornerShape(22.dp)) {
            Column {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(0.8f)
                        .semantics {
                            contentDescription = "Preview preset ${item.title} dari ${item.creator}"
                            role = Role.Button
                        }
                        .clickable { onPreview() }
                        .background(Brush.linearGradient(listOf(YmGreenDark, Color(0xFF2F9E62)))),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.thumb.isNotBlank()) {
                        AsyncImage(item.thumb, null, Modifier.fillMaxSize().blur(18.dp), contentScale = ContentScale.Crop)
                        AsyncImage(item.thumb, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else Text(item.creator.take(1).uppercase().ifBlank { "Y" }, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Icon(
                        Icons.Filled.PlayArrow, null, tint = Color.White,
                        modifier = Modifier.size(42.dp).background(Color.Black.copy(0.35f), CircleShape).padding(8.dp)
                    )
                    if (item.duration.isNotBlank()) Text(
                        item.duration, color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                            .background(Color.Black.copy(0.55f), RoundedCornerShape(99.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Column(Modifier.padding(12.dp)) {
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(item.creator, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = onUse, enabled = useEnabled && !busy, modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp)) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            else Text("Gunakan")
                        }
                        IconButton(onClick = onFav) {
                            Icon(
                                if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                                if (fav) "Hapus dari favorit" else "Tambah ke favorit",
                                tint = if (fav) Color(0xFFFFC400) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun YmSkeletonGrid() {
    val transition = rememberInfiniteTransition(label = "skel")
    val alpha by transition.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    LazyVerticalGrid(
        GridCells.Adaptive(minSize = 158.dp), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(6) {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(0.8f).height(14.dp).clip(RoundedCornerShape(99.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)))
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(0.5f).height(12.dp).clip(RoundedCornerShape(99.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)))
            }
        }
    }
}

@Composable
fun YmErrorState(msg: String, retryLabel: String = "Coba Lagi", retry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.CloudOff, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.error)
        Text(msg, modifier = Modifier.padding(vertical = 14.dp))
        Button(onClick = retry, shape = RoundedCornerShape(99.dp)) { Text(retryLabel) }
    }
}

@Composable
fun YmEmptyState(title: String, sub: String) {
    Column(
        Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.FolderOpen, null, Modifier.size(52.dp), tint = YmGreen)
        Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun YmForYouScreen(api: Api, db: AppDb, online: Boolean, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var using by remember { mutableStateOf(false) }
    var savedPage by rememberSaveable { mutableIntStateOf(0) }
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val muted = prefs?.get(Prefs.muted) ?: false
    val likes = prefs?.get(Prefs.likes) ?: emptySet()
    val favs = prefs?.get(Prefs.favs) ?: emptySet()

    suspend fun load() {
        loading = true; error = null
        runCatching {
            ymTimed(YmLogCat.Api, "Muat For You", "feed video", "Periksa koneksi lalu ketuk Coba Lagi") {
                withContext(Dispatchers.IO) {
                    api.feed("", 1).first.filter { it.previewUrl.isNotBlank() || it.tiktokUrl.isNotBlank() }
                }
            }
        }.onSuccess { items = it }.onFailure { error = it.message ?: "Gagal memuat For You" }
        loading = false
    }
    LaunchedEffect(Unit) { load() }

    Box(Modifier.fillMaxSize().background(Color(0xFF050806))) {
        when {
            loading -> Column(
                Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(color = YmMint)
                Spacer(Modifier.height(12.dp))
                Text("Menyiapkan For You…", color = Color.White)
            }
            error != null && items.isEmpty() -> YmErrorState(
                if (!online) "Offline. For You butuh koneksi internet." else error!!
            ) { scope.launch { load() } }
            items.isEmpty() -> YmEmptyState("For You kosong", "Coba buka Finder dulu, lalu kembali ke sini.")
            else -> {
                val pager = rememberPagerState(
                    initialPage = savedPage.coerceIn(0, items.lastIndex),
                    pageCount = { items.size }
                )
                LaunchedEffect(pager.settledPage) { savedPage = pager.settledPage }
                VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                    val item = items[page]
                    val active = pager.currentPage == page
                    YmForYouPage(
                        api, item, active, muted, likes.contains(item.id), favs.contains(item.id),
                        onMute = { scope.launch { ctx.dataStore.edit { it[Prefs.muted] = !muted } } },
                        onLike = {
                            scope.launch {
                                ctx.dataStore.edit { p ->
                                    val s = (p[Prefs.likes] ?: emptySet()).toMutableSet()
                                    if (!s.add(item.id)) s.remove(item.id)
                                    p[Prefs.likes] = s
                                }
                            }
                        },
                        onFav = {
                            scope.launch {
                                ctx.dataStore.edit { p ->
                                    val s = (p[Prefs.favs] ?: emptySet()).toMutableSet()
                                    if (!s.add(item.id)) s.remove(item.id)
                                    p[Prefs.favs] = s
                                }
                            }
                        },
                        onShare = {
                            val link = item.tiktokUrl.ifBlank { item.presetLink }
                            if (link.isBlank()) toast("Preset ini tidak punya link untuk dibagikan")
                            else shareText(ctx, link)
                        },
                        useEnabled = !using,
                        onUse = {
                            if (!using) {
                                using = true
                                scope.launch {
                                    runCatching {
                                        ymTimed(YmLogCat.Import, "Pakai preset For You", item.title,
                                            "Swipe ke preset lain, atau import dari Finder") {
                                            importFeedItem(ctx, api, db, item)
                                        }
                                    }.onSuccess { open(it) }
                                        .onFailure { toast(it.message ?: "Gagal memakai preset") }
                                    using = false
                                }
                            }
                        }
                    )
                }
                Row(Modifier.align(Alignment.TopStart).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("For You", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    if (using) {
                        CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), color = YmMint, strokeWidth = 2.dp)
                        Text("Mengimport preset…", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun YmForYouPage(
    api: Api, item: FeedItem, active: Boolean, muted: Boolean, liked: Boolean, fav: Boolean,
    onMute: () -> Unit, onLike: () -> Unit, onFav: () -> Unit, onShare: () -> Unit, onUse: () -> Unit,
    useEnabled: Boolean = true
) {
    val ctx = LocalContext.current
    var url by remember(item.id) {
        mutableStateOf(if (item.previewUrl.isNotBlank()) api.videoProxy(item.previewUrl, item.tiktokUrl) else "")
    }
    var resolving by remember(item.id) { mutableStateOf(false) }
    var resolveFailed by remember(item.id) { mutableStateOf(false) }
    var playerError by remember(item.id) { mutableStateOf<String?>(null) }
    var buffering by remember(item.id) { mutableStateOf(false) }
    var retryKey by remember(item.id) { mutableIntStateOf(0) }
    var userPaused by remember(item.id) { mutableStateOf(false) }
    var heartPulse by remember(item.id) { mutableIntStateOf(0) }
    LaunchedEffect(active, item.id) {
        if (active && url.isBlank() && item.tiktokUrl.isNotBlank() && !resolving) {
            resolving = true
            val fresh = runCatching {
                ymTimed(YmLogCat.Media, "Cari preview video", item.title,
                    "Swipe ke preset berikutnya; thumbnail tetap ditampilkan") {
                    withContext(Dispatchers.IO) { api.preview(item.tiktokUrl) }
                }
            }.getOrDefault("")
            if (fresh.isNotBlank()) url = api.videoProxy(fresh, item.tiktokUrl)
            else resolveFailed = true
            resolving = false
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (item.thumb.isNotBlank()) AsyncImage(item.thumb, null, Modifier.fillMaxSize().blur(28.dp), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(0.42f)))
        if (url.isNotBlank() && active) {
            val player = remember(item.id, url, retryKey) {
                val ds = OkHttpDataSource.Factory(api.client)
                ExoPlayer.Builder(ctx).build().apply {
                    setMediaSource(
                        androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(ds)
                            .createMediaSource(MediaItem.fromUri(url))
                    )
                    repeatMode = Player.REPEAT_MODE_ONE
                    prepare()
                }
            }
            DisposableEffect(player) {
                val listener = object : Player.Listener {
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        playerError = "Video preview gagal diputar (${error.errorCodeName})"
                        buffering = false
                        YmLog.add(YmLogCat.Media, "Preview video gagal", item.title, "Gagal", null,
                            error.errorCodeName, "Stream preview ditolak/putus",
                            "Ketuk Coba Lagi, atau swipe ke preset berikutnya")
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        buffering = state == Player.STATE_BUFFERING
                        if (state == Player.STATE_READY) playerError = null
                    }
                }
                player.addListener(listener)
                onDispose {
                    player.removeListener(listener)
                    YmLog.add(YmLogCat.Media, "Preview video ditutup", item.title, "OK")
                    player.release()
                }
            }
            LaunchedEffect(active, muted, userPaused) {
                player.volume = if (muted) 0f else 1f
                if (active && !userPaused) player.play() else player.pause()
            }
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        this.player = player; useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize().padding(bottom = 92.dp, top = 54.dp).clip(RoundedCornerShape(18.dp))
            )
            if (buffering && playerError == null) CircularProgressIndicator(
                Modifier.align(Alignment.Center), color = YmMint
            )
            if (playerError != null) Column(
                Modifier.align(Alignment.Center).padding(24.dp)
                    .background(Color.Black.copy(0.72f), RoundedCornerShape(20.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(playerError!!, color = Color.White)
                Button(onClick = { playerError = null; retryKey++ }, shape = RoundedCornerShape(99.dp)) {
                    Text("Coba Lagi")
                }
            }
            var pos by remember(item.id) { mutableFloatStateOf(0f) }
            var scrubbing by remember(item.id) { mutableStateOf(false) }
            LaunchedEffect(active, scrubbing) {
                while (active && !scrubbing) {
                    val d = player.duration
                    if (d > 0) pos = (player.currentPosition.toFloat() / d).coerceIn(0f, 1f)
                    delay(200)
                }
            }
            Slider(
                value = pos,
                onValueChange = { scrubbing = true; pos = it },
                onValueChangeFinished = {
                    val d = player.duration
                    if (d > 0) player.seekTo((pos * d).toLong())
                    scrubbing = false
                },
                valueRange = 0f..1f,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 78.dp, start = 16.dp, end = 16.dp).fillMaxWidth()
                    .semantics {
                        contentDescription = "Posisi video preview"
                        stateDescription = "${(pos * 100).roundToInt()} persen"
                    },
                colors = SliderDefaults.colors(thumbColor = Color(0xFF8CD99F), activeTrackColor = Color(0xFF8CD99F))
            )
            if (userPaused) Icon(
                Icons.Filled.PlayArrow, "Putar", tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(76.dp)
                    .background(Color.Black.copy(0.45f), CircleShape).padding(16.dp)
            )
        } else if (item.thumb.isNotBlank()) {
            AsyncImage(item.thumb, item.title, Modifier.fillMaxSize().padding(bottom = 92.dp, top = 54.dp), contentScale = ContentScale.Fit)
            if (resolving) CircularProgressIndicator(
                Modifier.align(Alignment.Center), color = YmMint
            )
            if (resolveFailed && !resolving) Text(
                "Preview video tidak tersedia — thumbnail saja. Preset tetap bisa digunakan.",
                color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    .background(Color.Black.copy(0.72f), RoundedCornerShape(16.dp)).padding(14.dp)
            )
        }
        Box(
            Modifier.fillMaxSize().padding(bottom = 140.dp, top = 54.dp, end = 84.dp)
                .semantics {
                    contentDescription = if (userPaused) "Video dijeda. Ketuk untuk putar" else "Video diputar. Ketuk untuk jeda, ketuk dua kali untuk suka"
                    role = Role.Button
                }
                .pointerInput(item.id) {
                    detectTapGestures(
                        onTap = { userPaused = !userPaused },
                        onDoubleTap = { heartPulse++; if (!liked) onLike() }
                    )
                }
        )
        if (heartPulse > 0) {
            var heartTarget by remember(heartPulse) { mutableFloatStateOf(0.5f) }
            LaunchedEffect(heartPulse) { heartTarget = 1.15f }
            val heartScale by animateFloatAsState(heartTarget, spring(dampingRatio = 0.45f), label = "heart")
            Icon(
                Icons.Filled.Favorite, null, tint = Color(0xFFFF4D6D),
                modifier = Modifier.align(Alignment.Center).size(92.dp).scale(heartScale)
            )
            LaunchedEffect(heartPulse) { delay(650); heartPulse = 0 }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 84.dp, bottom = 112.dp)) {
            Text(item.creator, color = Color.White, fontWeight = FontWeight.Bold)
            Text(item.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.description.isNotBlank()) Text(
                item.description, color = Color.White.copy(0.82f), maxLines = 2,
                overflow = TextOverflow.Ellipsis, fontSize = 13.sp
            )
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 112.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            YmRailButton(if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "Suara", Color.White, onMute, if (muted) "Suara mati, ketuk untuk menyalakan" else "Suara nyala, ketuk untuk mematikan")
            YmRailButton(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Suka", if (liked) Color(0xFFFF4D6D) else Color.White, onLike, if (liked) "Sudah disukai, ketuk untuk batal" else "Suka preset ini")
            YmRailButton(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, "Favorit", if (fav) Color(0xFFFFD740) else Color.White, onFav, if (fav) "Sudah favorit, ketuk untuk hapus" else "Jadikan favorit")
            YmRailButton(Icons.Filled.Share, "Bagikan", Color.White, onShare)
        }
        Button(
            onClick = onUse, enabled = useEnabled,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(99.dp)
        ) { Text(if (useEnabled) "Gunakan Preset" else "Mengimport…", fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun YmRailButton(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit, description: String = label) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick, Modifier.size(50.dp).background(Color.Black.copy(0.45f), CircleShape)) {
            Icon(icon, description, tint = tint)
        }
        Text(label, color = Color.White, fontSize = 11.sp)
    }
}

@Composable
fun YmPresetScreen(api: Api, db: AppDb, open: (PresetEntity) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val presetsState by db.presets().all().collectAsState(initial = null)
    val presets = presetsState.orEmpty()
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val finderFavs = prefs?.get(Prefs.favs) ?: emptySet()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var link by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    val gridState = rememberLazyGridState()
    var busy by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<PresetEntity?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                runCatching {
                    ymTimed(YmLogCat.Import, "Import file preset", "XML/ZIP",
                        "Pastikan file adalah preset Alight Motion (.xml/.zip)") { importFile(ctx, db, uri) }
                }.onSuccess { open(it) }.onFailure { toast(it.message ?: "Import gagal") }
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        YmTopBar("Preset Saya") {
            FilledTonalIconButton(
                onClick = { picker.launch(arrayOf("application/xml", "text/xml", "application/zip", "*/*")) },
                enabled = !busy
            ) { Icon(Icons.Filled.Add, "Import preset dari file") }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Library (${presets.size})", "Favorit (${presets.count { it.favorite }})").forEachIndexed { i, s ->
                FilterChip(tab == i, { tab = i }, label = { Text(s) })
            }
        }
        Card(Modifier.padding(16.dp), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Import dari link", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    link, { link = it }, placeholder = { Text("Link preset / TikTok") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), shape = RoundedCornerShape(16.dp),
                    enabled = !busy,
                    trailingIcon = {
                        if (link.isNotEmpty()) IconButton(onClick = { link = "" }) { Icon(Icons.Filled.Close, "Hapus link") }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            busy = true
                            scope.launch {
                                runCatching {
                                    ymTimed(YmLogCat.Import, "Import dari link", "Preset Saya",
                                        "Periksa link masih aktif, atau import file XML/ZIP") {
                                        importFromLink(ctx, api, db, link.trim())
                                    }
                                }.onSuccess { open(it) }.onFailure { toast(it.message ?: "Import gagal") }
                                busy = false
                            }
                        },
                        enabled = !busy && link.isNotBlank(), modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text("Import Link")
                    }
                    OutlinedButton(
                        onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy,
                        modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(99.dp)
                    ) { Text("Import File") }
                }
            }
        }
        OutlinedTextField(
            search, { search = it }, placeholder = { Text("Cari di library…") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Filled.Close, "Hapus pencarian") }
            },
            singleLine = true, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(99.dp)
        )
        Spacer(Modifier.height(8.dp))
        val shown = presets
            .filter { tab == 0 || it.favorite }
            .filter { search.isBlank() || it.title.contains(search, true) || it.creator.contains(search, true) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                presetsState == null -> YmSkeletonGrid()
                shown.isEmpty() && search.isNotBlank() ->
                    YmEmptyState("Tidak ketemu di library", "Coba kata lain atau hapus pencarian.")
                shown.isEmpty() && tab == 1 ->
                    YmEmptyState("Belum ada favorit", "Ketuk bintang pada preset untuk menyimpannya di sini. Favorit Finder: ${finderFavs.size} item.")
                shown.isEmpty() ->
                    YmEmptyState("Belum ada preset", "Import dulu untuk memulai.")
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(minSize = 158.dp), state = gridState,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(shown, key = { it.id }) { p ->
                        Card(shape = RoundedCornerShape(22.dp)) {
                            Column {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(0.8f)
                                        .semantics {
                                            contentDescription = "Buka preset ${p.title}"
                                            role = Role.Button
                                        }
                                        .clickable { open(p) }
                                        .background(Brush.linearGradient(listOf(YmGreenDark, Color(0xFF2F9E62)))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (p.thumb.isNotBlank()) AsyncImage(p.thumb, p.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    else Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(42.dp))
                                }
                                Column(Modifier.padding(12.dp)) {
                                    Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${p.layerCount} layer · ${p.creator.ifBlank { "lokal" }}",
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
                                    )
                                    Row {
                                        IconButton(onClick = {
                                            scope.launch {
                                                runCatching { db.presets().setFav(p.id, !p.favorite) }
                                                    .onFailure { toast("Favorit gagal diubah") }
                                            }
                                        }) {
                                            Icon(
                                                if (p.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                                                if (p.favorite) "Hapus dari favorit" else "Tambah ke favorit",
                                                tint = if (p.favorite) Color(0xFFFFC400) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { pendingDelete = p }) { Icon(Icons.Filled.Delete, "Hapus preset ${p.title}") }
                                        Spacer(Modifier.weight(1f))
                                        TextButton(onClick = { open(p) }) { Text("Buka") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            pendingDelete?.let { p ->
                BackHandler { pendingDelete = null }
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(0.45f)).clickable { pendingDelete = null },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Card(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(12.dp).clickable { }, shape = RoundedCornerShape(28.dp)) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Hapus preset ini?", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                "\"${p.title}\" dan file medianya dihapus dari HP. Tindakan ini tidak bisa dibatalkan.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { pendingDelete = null }, modifier = Modifier.weight(1f).height(52.dp),
                                    shape = RoundedCornerShape(99.dp)
                                ) { Text("Batal") }
                                Button(
                                    onClick = {
                                        pendingDelete = null
                                        scope.launch {
                                            val ok = runCatching {
                                                withContext(Dispatchers.IO) {
                                                    db.presets().delete(p.id)
                                                    // Hanya hapus folder di dalam files/presets
                                                    // milik aplikasi; path rusak/asing tidak
                                                    // boleh menghapus folder lain.
                                                    val root = File(ctx.filesDir, "presets").canonicalFile
                                                    val dir = File(p.xmlPath).parentFile?.canonicalFile
                                                    if (dir != null && dir != root &&
                                                        dir.path.startsWith(root.path + File.separator)
                                                    ) dir.deleteRecursively()
                                                }
                                            }.isSuccess
                                            if (ok) {
                                                YmLog.add(YmLogCat.Ui, "Preset dihapus", p.title, "OK")
                                                toast("Preset dihapus")
                                            } else {
                                                YmLog.add(YmLogCat.Ui, "Hapus preset", p.title, "Gagal", null,
                                                    "", "Database/file preset tidak bisa dihapus",
                                                    "Tutup aplikasi lalu coba lagi")
                                                toast("Preset gagal dihapus")
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(99.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                ) { Text("Hapus", fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ymFxSupported(short: String): Boolean = FxCatalog.resolve(short) != null || FxCatalog.resolve("com.alightcreative.effects." + short) != null || FxCatalog.resolve("com.alightcreative." + short) != null

enum class YmEditorPanel(val label: String) {
    None(""), Layers("Layer"), Effects("Efek"), Media("Foto/Video"), Audio("Audio"), Export("Export"), Warnings("Peringatan")
}

data class YmMediaSlot(
    val layerId: String, val label: String, val kind: String, val src: String,
    val layer: Layer? = null, val ratio: Float? = null,
    val layers: List<Layer> = emptyList(), val key: String = ""
)

fun ymCropBitmap(src: Bitmap, ratio: Float?, zoom: Float, offsetX: Float, offsetY: Float): Bitmap {
    val r = ymCropRect(src.width, src.height, ratio, zoom, offsetX, offsetY)
    return runCatching { Bitmap.createBitmap(src, r[0], r[1], r[2], r[3]) }.getOrDefault(src)
}

fun ymDecodeBitmap(ctx: Context, uri: Uri): Bitmap? {
    // MediaEngine menangani EXIF rotation + batas piksel; decode manual
    // lama membuat foto portrait HP tampil miring di slot.
    val decoded = MediaEngine(ctx).decodeImage(uri, 2048, 2048)
    return if (decoded.isPlaceholder) null else decoded.bitmap
}

fun ymVideoPoster(ctx: Context, uri: Uri): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(ctx, uri)
        retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (e: Exception) {
        YmLog.error(YmLogCat.Media, "Ambil poster video", "video pilihan", e,
            "Coba video MP4 lain; poster dipakai sebagai gambar diam di preview")
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * Terapkan bitmap slot ke semua layer pemakai media itu (per instance
 * layer, termasuk nested). Mengembalikan keterangan jujur untuk UI/log.
 */
fun ymApplySlotBitmap(glView: GlPlayerView, slot: YmMediaSlot, bmp: Bitmap): String {
    if (slot.layers.isEmpty()) {
        glView.replacedBitmap = bmp
        return "tersimpan, preset tidak punya layer media untuk ditampilkan"
    }
    slot.layers.forEach { glView.setReplacedBitmapForLayer(it, bmp) }
    glView.requestRender()
    return if (slot.layers.size == 1) "diterapkan ke 1 layer"
    else "diterapkan ke ${slot.layers.size} layer pemakai media yang sama"
}

fun ymClearSlotBitmap(glView: GlPlayerView, slot: YmMediaSlot) {
    slot.layers.forEach { glView.clearReplacedBitmapForLayer(it) }
    if (slot.layers.isEmpty()) glView.replacedBitmap = null
    glView.requestRender()
}

/** Salin hasil export ke Movies/YouMotion (MediaStore, Android 10+). */
fun ymPublishExport(ctx: Context, file: File): Uri? {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/YouMotion")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    return try {
        resolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
        } ?: throw IllegalStateException("MediaStore tidak memberi stream")
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        uri
    } catch (e: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        YmLog.error(YmLogCat.Export, "Simpan hasil export ke galeri", file.name, e,
            "File tetap ada di penyimpanan aplikasi; bagikan dari panel Export")
        null
    }
}

@Composable
fun YmPlayerScreen(preset: PresetEntity, onBack: () -> Unit, toast: (String) -> Unit, onDebug: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var scene by remember(preset.id) { mutableStateOf<Scene?>(null) }
    var error by remember(preset.id) { mutableStateOf<String?>(null) }
    var reloadKey by remember(preset.id) { mutableIntStateOf(0) }
    var playing by remember(preset.id) { mutableStateOf(false) }
    var scrubbing by remember(preset.id) { mutableStateOf(false) }
    // State editor yang dipulihkan setelah rotasi paksa/proses mati.
    var timeMs by rememberSaveable(preset.id) { mutableLongStateOf(0) }
    var speed by rememberSaveable(preset.id) { mutableFloatStateOf(1f) }
    var loop by rememberSaveable(preset.id) { mutableStateOf(true) }
    var panelName by rememberSaveable(preset.id) { mutableStateOf(YmEditorPanel.None.name) }
    val panel = YmEditorPanel.entries.firstOrNull { it.name == panelName } ?: YmEditorPanel.None
    fun setPanel(next: YmEditorPanel) { panelName = next.name }
    var selectedLayerId by rememberSaveable(preset.id) { mutableStateOf<String?>(null) }
    var hiddenIds by rememberSaveable(preset.id) { mutableStateOf<List<String>>(emptyList()) }
    var hiddenInit by rememberSaveable(preset.id) { mutableStateOf(false) }
    var fpsLabel by remember(preset.id) { mutableStateOf("-") }
    val glView = remember(preset.id) { GlPlayerView(ctx) }
    val mediaEngine = remember(preset.id) { MediaEngine(ctx) }
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    LaunchedEffect(prefs?.get(Prefs.quality)) {
        glView.previewMaxDim = when (prefs?.get(Prefs.quality)) {
            "360" -> 720; "540" -> 1080; "720" -> 1440; else -> 2160
        }
        glView.requestRender()
    }

    val slots = remember(scene) { ymMediaSlots(scene) }
    var slotOriginals by remember(preset.id) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var slotApplied by remember(preset.id) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var slotStatus by remember(preset.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var cropSlotKey by remember(preset.id) { mutableStateOf<String?>(null) }
    var pickerSlot by remember(preset.id) { mutableStateOf<Pair<YmMediaSlot, String>?>(null) }

    var audioName by remember(preset.id) { mutableStateOf("") }
    var audioFile by remember(preset.id) { mutableStateOf<File?>(null) }
    var audioDurationMs by remember(preset.id) { mutableLongStateOf(0) }
    var audioVolume by rememberSaveable(preset.id) { mutableFloatStateOf(1f) }
    var audioMuted by rememberSaveable(preset.id) { mutableStateOf(false) }
    val audioPlayer = remember(preset.id) { MediaPlayer() }
    val presetAudio = remember(preset.id) { AudioEngine(ctx) }
    var presetAudioCount by remember(preset.id) { mutableIntStateOf(0) }
    var presetAudioMissing by remember(preset.id) { mutableStateOf<List<String>>(emptyList()) }

    // --- State export (dihoist: pindah panel tidak membatalkan export) ---
    var exportResolution by rememberSaveable(preset.id) { mutableStateOf("720") }
    var exportFps by rememberSaveable(preset.id) { mutableIntStateOf(0) } // 0 = fps scene
    var exportBitrate by rememberSaveable(preset.id) { mutableIntStateOf(12) }
    var exporting by remember(preset.id) { mutableStateOf(false) }
    var exportPercent by remember(preset.id) { mutableIntStateOf(0) }
    var exportPhase by remember(preset.id) { mutableStateOf("") }
    var exportError by remember(preset.id) { mutableStateOf<String?>(null) }
    var exportSummary by remember(preset.id) { mutableStateOf<String?>(null) }
    var exportResultFile by remember(preset.id) { mutableStateOf<File?>(null) }
    var exportResultUri by remember(preset.id) { mutableStateOf<Uri?>(null) }
    var confirmCapBytes by remember(preset.id) { mutableStateOf<Long?>(null) }
    var confirmExitExport by remember(preset.id) { mutableStateOf(false) }
    var exportHandle by remember(preset.id) { mutableStateOf<ExportHandle?>(null) }

    DisposableEffect(preset.id) {
        onDispose {
            exportHandle?.cancel()
            runCatching { glView.setExportMode(false) }
            runCatching { audioPlayer.stop() }
            runCatching { audioPlayer.release() }
            presetAudio.releaseAll()
            glView.onPause()
            glView.release()
            YmLog.add(YmLogCat.Gl, "Editor ditutup", preset.title, "OK")
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val picked = pickerSlot
        if (uri != null && picked != null) {
            val (slot, key) = picked
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    if (slot.kind == "video") ymVideoPoster(ctx, uri) ?: ymDecodeBitmap(ctx, uri)
                    else ymDecodeBitmap(ctx, uri)
                }
                if (bmp == null) {
                    YmLog.add(YmLogCat.Media, "Ganti ${slot.label}", preset.title, "Gagal", null, "",
                        "File tidak bisa dibaca sebagai gambar/poster video",
                        "Pilih JPG/PNG, atau MP4 untuk slot video")
                    toast("${slot.label} tidak bisa dibaca")
                } else {
                    slotOriginals = slotOriginals + (key to bmp)
                    cropSlotKey = key
                    setPanel(YmEditorPanel.Media)
                    YmLog.add(YmLogCat.Media, "Pilih ${slot.label}", preset.title, "OK", null,
                        "${bmp.width}x${bmp.height}px, menunggu crop/diterapkan")
                    toast("${slot.label} dipilih — atur crop lalu Terapkan")
                }
            }
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                // Salin ke file aplikasi: URI picker tidak awet dan export
                // MediaCodec butuh file nyata, bukan URI sesaat.
                val copied = withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = File(ctx.cacheDir, "editor-audio").apply { mkdirs() }
                        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.take(8)
                            ?.filter { it.isLetterOrDigit() }?.ifBlank { "audio" } ?: "audio"
                        val dest = File(dir, "${preset.id}-${System.currentTimeMillis()}.$ext")
                        val input = ctx.contentResolver.openInputStream(uri)
                            ?: throw IllegalStateException("File audio tidak bisa dibaca")
                        input.use { stream ->
                            dest.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    val n = stream.read(buf)
                                    if (n <= 0) break
                                    total += n
                                    if (total > 64L * 1024 * 1024) {
                                        dest.delete()
                                        throw IllegalStateException("Audio terlalu besar (maks 64MB)")
                                    }
                                    out.write(buf, 0, n)
                                }
                            }
                        }
                        dest
                    }.getOrNull()
                }
                val ok = copied != null && runCatching {
                    withContext(Dispatchers.IO) {
                        audioPlayer.reset()
                        audioPlayer.setDataSource(copied.absolutePath)
                        audioPlayer.prepare()
                    }
                    true
                }.getOrElse {
                    YmLog.error(YmLogCat.Audio, "Muat audio", preset.title, it,
                        "Pilih file MP3/M4A/WAV lain")
                    false
                }
                if (ok && copied != null) {
                    audioFile = copied
                    audioName = uri.lastPathSegment?.substringAfterLast('/') ?: "audio"
                    audioDurationMs = runCatching { audioPlayer.duration.toLong() }.getOrDefault(0)
                    val v = if (audioMuted) 0f else audioVolume
                    runCatching { audioPlayer.setVolume(v, v) }
                    YmLog.add(YmLogCat.Audio, "Audio dimuat", preset.title, "OK", null,
                        "durasi ${formatMs(audioDurationMs)}, ikut preview dan export")
                    toast("Audio ditambahkan")
                } else toast("Audio tidak bisa dimuat")
            }
        }
    }

    LaunchedEffect(preset.id, reloadKey) {
        scene = null; error = null
        runCatching {
            ymTimed(YmLogCat.Parser, "Parse XML preset", preset.title,
                "Import ulang preset; XML mungkin rusak atau tidak lengkap") {
                withContext(Dispatchers.IO) { PresetParser.parse(File(preset.xmlPath).readText()) }
            }
        }.onSuccess { parsed ->
            scene = parsed
            glView.scene = parsed
            glView.mediaDir = File(preset.mediaDir)
            // Posisi dipulihkan (bukan selalu 0) kecuali melebihi durasi.
            timeMs = timeMs.coerceIn(0, parsed.totalMs)
            glView.timeMs = timeMs
            if (!hiddenInit) {
                val hidden = mutableListOf<String>()
                fun collectHidden(layers: List<Layer>) {
                    for (layer in layers) {
                        if (layer.hidden && layer.id.isNotBlank()) hidden += layer.id
                        layer.nested?.let { collectHidden(it.layers) }
                    }
                }
                collectHidden(parsed.layers)
                hiddenIds = hidden.distinct()
                hiddenInit = true
            }
            glView.setHiddenLayerIds(hiddenIds.toSet())
            // Audio bawaan preset: siapkan untuk preview + export.
            val specs = MediaBridge.audioSpecs(parsed, File(preset.mediaDir), mediaEngine)
            presetAudioCount = specs.size
            presetAudioMissing = specs.filter { it.file == null }.map { it.label }
            presetAudio.prepareAllAsync(specs.filter { it.file != null }) { failures ->
                if (failures.isNotEmpty()) {
                    YmLog.add(YmLogCat.Audio, "Audio preset gagal disiapkan", preset.title,
                        "Peringatan", null, failures.values.joinToString(" | "),
                        "Sebagian track audio preset tidak bisa diputar",
                        "Preview visual tetap jalan; export akan berhenti jujur bila track itu wajib")
                }
            }
            val effects = mutableListOf<String>()
            var textLayers = 0
            val fontProps = mutableSetOf<String>()
            fun collectFx(layers: List<Layer>) {
                for (layer in layers) {
                    effects += layer.effects
                    if (layer.tag == "text") textLayers++
                    fontProps += layer.props.keys.filter { it.contains("font", true) }
                    layer.nested?.let { collectFx(it.layers) }
                }
            }
            collectFx(parsed.layers)
            val unsupported = effects.filter { !ymFxSupported(it) }.distinct()
            DebugLog.memory(ctx, "scene preset siap")
            YmLog.add(YmLogCat.Parser, "Scene siap", parsed.title, "OK", null,
                "${parsed.w}x${parsed.h}, ${parsed.fps}fps, ${formatMs(parsed.totalMs)}, ${parsed.layers.size} layer, ${parsed.media.size} media, ${specs.size} track audio")
            YmLog.add(YmLogCat.Effect, "Inventaris efek", parsed.title,
                if (unsupported.isEmpty()) "OK" else "Peringatan", null,
                "${effects.size} efek, ${effects.count { ymFxSupported(it) }} didukung, belum: ${unsupported.joinToString().ifBlank { "-" }}",
                if (unsupported.isEmpty()) "" else "Efek di luar daftar native dilewati engine",
                if (unsupported.isEmpty()) "" else "Lihat panel Efek; hasil preview bisa berbeda dari Alight Motion")
            YmLog.add(YmLogCat.Font, "Inventaris teks/font", parsed.title, "OK", null,
                "$textLayers layer teks, properti font: ${fontProps.joinToString().ifBlank { "tidak ada" }}")
            if (parsed.warnings.isNotEmpty()) {
                YmLog.add(YmLogCat.Parser, "Peringatan preset", parsed.title, "Peringatan", null,
                    parsed.warnings.take(5).joinToString(" | "),
                    "Ada efek/media yang belum didukung native",
                    "Ketuk ikon peringatan; canvas tetap terlihat di panel bawah")
            }
        }.onFailure { error = it.message ?: "Preset tidak bisa dibaca" }
    }

    fun syncAudio() {
        presetAudio.muted = audioMuted
        presetAudio.masterVolume = audioVolume
        presetAudio.syncTo(timeMs, playing && !exporting && !scrubbing, transportRate = speed)
        if (audioFile != null) {
            val v = if (audioMuted) 0f else audioVolume
            runCatching { audioPlayer.setVolume(v, v) }
        }
    }


    val total = scene?.totalMs ?: preset.durationMs.coerceAtLeast(1)
    val frameMs = ymFrameStepMs(scene?.fps ?: 60)

    fun seekTo(ms: Long, syncAudioNow: Boolean = true) {
        timeMs = ms.coerceIn(0, total)
        glView.timeMs = timeMs
        glView.requestRender()
        if (syncAudioNow) {
            syncAudio()
            if (audioFile != null && audioDurationMs > 0) {
                runCatching {
                    audioPlayer.seekTo((timeMs % audioDurationMs).toInt())
                }
            }
        }
    }

    fun setPlaying(next: Boolean) {
        if (exporting && next) {
            toast("Export sedang jalan — preview dijeda sampai selesai")
            return
        }
        if (next && timeMs >= total) seekTo(0)
        playing = next
        if (audioFile != null) runCatching {
            if (next) {
                audioPlayer.playbackParams = PlaybackParams().setSpeed(speed)
                audioPlayer.start()
            } else audioPlayer.pause()
        }
        syncAudio()
    }

    // Transport preview: jam dinding * speed, audio disinkron berkala.
    LaunchedEffect(playing, scrubbing, exporting, speed, scene) {
        if (!playing || scrubbing || exporting || scene == null) return@LaunchedEffect
        var last = System.nanoTime()
        var frames = 0
        var fpsWindowStart = last
        var sinceSync = 0L
        while (true) {
            withFrameNanos { }
            val now = System.nanoTime()
            val dtMs = ((now - last) / 1_000_000f * speed).toLong()
            last = now
            frames++
            if (now - fpsWindowStart >= 500_000_000L) {
                val fps = frames * 2.0
                fpsLabel = fps.toInt().toString()
                if (BuildConfig.DEBUG && frames > 0) {
                    DebugLog.glFps(fps, 1000.0 / fps, preset.title, "${scene?.w ?: 0}x${scene?.h ?: 0}")
                }
                frames = 0
                fpsWindowStart = now
            }
            if (dtMs <= 0) continue
            var next = timeMs + dtMs
            if (next >= total) {
                if (loop) {
                    next %= total.coerceAtLeast(1)
                    seekTo(next)
                    continue
                }
                seekTo(total)
                setPlaying(false)
                break
            }
            timeMs = next
            glView.timeMs = next
            sinceSync += dtMs
            if (sinceSync >= 250) {
                sinceSync = 0
                syncAudio()
            }
        }
    }

    fun startExport(allowOverCap: Boolean) {
        val parsed = scene
        if (parsed == null) {
            exportError = "Preset belum selesai dibaca, tunggu sebentar lalu coba lagi."
            return
        }
        if (exporting) return
        // Kumpulkan audio persis seperti preview: bawaan preset + tambahan.
        val specs = MediaBridge.audioSpecs(parsed, File(preset.mediaDir), mediaEngine)
        val missing = specs.filter { it.file == null }.map { it.label }
        val rated = specs.filter { kotlin.math.abs(it.rate - 1f) > 0.001f }.map { it.label }
        if (missing.isNotEmpty() || rated.isNotEmpty()) {
            exportError = buildString {
                if (missing.isNotEmpty()) append(
                    "File audio preset hilang: ${missing.joinToString()}. " +
                        "Export dibatalkan supaya hasilnya tidak bisu diam-diam. " +
                        "Import ulang preset saat koneksi stabil.")
                if (rated.isNotEmpty()) append(
                    " Audio di dalam embedScene berkecepatan bukan 1x (${rated.joinToString()}) " +
                        "belum bisa diexport persis; export dibatalkan, bukan diubah diam-diam.")
            }
            YmLog.add(YmLogCat.Export, "Export dibatalkan sebelum mulai", preset.title,
                "Gagal", null, exportError ?: "", "Audio tidak lengkap/persis",
                "Import ulang preset atau hapus audio embed berkecepatan khusus")
            return
        }
        val tracks = mutableListOf<ExportAudioTrack>()
        specs.forEach { spec ->
            tracks += ExportAudioTrack(
                file = spec.file!!,
                sceneStartMs = spec.layerStartMs,
                inTimeMs = spec.inTimeMs,
                outTimeMs = spec.outTimeMs,
                gain = spec.gain,
                label = spec.label
            )
        }
        audioFile?.let { file ->
            tracks += ExportAudioTrack(
                file = file, sceneStartMs = 0,
                gain = if (audioMuted) 0f else audioVolume,
                label = audioName.ifBlank { "Audio tambahan" }
            )
        }
        val (outW, outH) = ymExportDimensions(parsed.w, parsed.h, exportResolution)
        val outFps = if (exportFps > 0) exportFps else parsed.fps
        val outDir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(outDir, ymExportFileName(parsed.title, System.currentTimeMillis()))
        val settings = ExportSettings(
            outputFile = outFile,
            width = outW, height = outH, fps = outFps,
            durationMs = parsed.totalMs,
            videoBitrate = exportBitrate * 1_000_000,
            audioTracks = tracks,
            maxBytes = ExportMath.DEFAULT_MAX_BYTES,
            allowOverCap = allowOverCap
        )
        val resumeMs = timeMs
        setPlaying(false)
        presetAudio.pauseAll()
        runCatching { audioPlayer.pause() }
        exporting = true
        exportPercent = 0
        exportPhase = "Menyiapkan encoder…"
        exportError = null
        exportSummary = null
        DebugLog.memory(ctx, "export dimulai")
        YmLog.add(YmLogCat.Export, "Export dimulai", preset.title, "OK", null,
            "${outW}x$outH ${outFps}fps ${exportBitrate}Mbps, ${tracks.size} track audio, " +
                "estimasi ${ymFormatBytes(ymExportEstimateBytes(parsed.totalMs, exportBitrate, tracks.isNotEmpty()))}")
        glView.setExportMode(true)
        val handle = ExportEngine().exportAsync(
            settings,
            ExportFrameSource { ms, target -> glView.renderFrameOffscreen(ms, target) },
            object : ExportListener {
                override fun onProgress(phase: ExportPhase, framesDone: Long, framesTotal: Long, percent: Int) {
                    scope.launch {
                        exportPercent = percent
                        exportPhase = when (phase) {
                            ExportPhase.PREPARING_AUDIO -> "Menyiapkan audio…"
                            ExportPhase.ENCODING ->
                                "Mengencode frame $framesDone/$framesTotal"
                            ExportPhase.FINALIZING -> "Menyelesaikan file MP4…"
                        }
                    }
                }
            }
        )
        exportHandle = handle
        scope.launch {
            val result = withContext(Dispatchers.IO) { handle.await() }
            exporting = false
            exportHandle = null
            glView.setExportMode(false)
            seekTo(resumeMs)
            when (result) {
                is ExportResult.Success -> {
                    exportPercent = 100
                    exportPhase = "Selesai"
                    exportResultFile = result.file
                    val uri = withContext(Dispatchers.IO) { ymPublishExport(ctx, result.file) }
                    exportResultUri = uri
                    exportSummary = "Selesai: ${result.file.name} · ${ymFormatBytes(result.bytes)} · " +
                        "${result.framesWritten} frame · ${formatMs(result.durationMs)}" +
                        (if (result.hasAudio) " · dengan audio" else " · tanpa audio") +
                        " · ${result.elapsedMs / 1000} detik" +
                        if (uri != null) " · tersimpan di galeri Movies/YouMotion"
                        else " · belum masuk galeri, bagikan dari panel ini"
                    YmLog.add(YmLogCat.Export, "Export selesai", preset.title, "OK",
                        result.elapsedMs, exportSummary ?: "")
                    toast("Export selesai — ${ymFormatBytes(result.bytes)}")
                }
                is ExportResult.NeedsConfirmation -> {
                    exportPhase = ""
                    confirmCapBytes = result.estimatedBytes
                }
                is ExportResult.Error -> {
                    exportPhase = ""
                    exportError = result.message
                    YmLog.add(YmLogCat.Export, "Export gagal", preset.title, "Gagal",
                        null, result.message, "Encoder/frame-source berhenti",
                        "Coba resolusi/FPS lebih rendah secara manual, atau lihat Debug Log")
                    toast("Export gagal — lihat panel Export")
                }
                ExportResult.Cancelled -> {
                    exportPhase = ""
                    exportError = "Export dibatalkan. File parsial sudah dihapus."
                    YmLog.add(YmLogCat.Export, "Export dibatalkan", preset.title, "Peringatan")
                }
            }
        }
    }

    // Konfirmasi cap 50MB: setting tidak pernah diturunkan diam-diam.
    confirmCapBytes?.let { estimate ->
        val parsed = scene
        val fitBitrate = if (parsed != null) ymBitrateFittingCap(
            parsed.totalMs, presetAudioCount > 0 || audioFile != null) else 0
        AlertDialog(
            onDismissRequest = { confirmCapBytes = null },
            title = { Text("Hasil diperkirakan ${ymFormatBytes(estimate)}") },
            text = {
                Text(
                    "Estimasi melewati batas 50 MB pada setting sekarang " +
                        "(${exportResolution} · ${if (exportFps > 0) exportFps else parsed?.fps ?: 60}fps · " +
                        "${exportBitrate} Mbps). Setting tidak akan diturunkan diam-diam. " +
                        "Tetap export dengan ukuran itu, atau pakai bitrate yang diperkirakan muat."
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmCapBytes = null
                    startExport(allowOverCap = true)
                }) { Text("Tetap Export") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (fitBitrate in 1 until exportBitrate) {
                        OutlinedButton(onClick = {
                            exportBitrate = fitBitrate
                            confirmCapBytes = null
                            startExport(allowOverCap = false)
                        }) { Text("Pakai $fitBitrate Mbps") }
                    }
                    OutlinedButton(onClick = { confirmCapBytes = null }) { Text("Batal") }
                }
            }
        )
    }
    if (confirmExitExport) {
        AlertDialog(
            onDismissRequest = { confirmExitExport = false },
            title = { Text("Export masih jalan ${exportPercent}%") },
            text = {
                Text("Keluar sekarang membatalkan export dan menghapus file parsial. " +
                    "Tetap di sini untuk menunggu sampai selesai.")
            },
            confirmButton = {
                Button(onClick = { confirmExitExport = false }) { Text("Tetap di Sini") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    confirmExitExport = false
                    exportHandle?.cancel()
                    onBack()
                }) { Text("Batalkan & Keluar") }
            }
        )
    }

    @Composable
    fun CanvasArea(modifier: Modifier) {
        Box(
            modifier.clip(RoundedCornerShape(22.dp)).background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            when {
                error != null -> Column(
                    Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Filled.Warning, null, tint = Color(0xFFFFD740), modifier = Modifier.size(44.dp))
                    Text("Preset tidak bisa dibuka", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(error!!, color = Color.White.copy(0.8f), fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onBack, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text("Kembali") }
                        Button(onClick = { reloadKey++ }) { Text("Coba Lagi") }
                    }
                }
                scene == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = YmMint)
                    Spacer(Modifier.height(12.dp))
                    Text("Membaca layer & efek preset…", color = Color.White, fontSize = 13.sp)
                }
                else -> AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize())
            }
            if (scene != null) Text(
                "${scene!!.w}×${scene!!.h} · ${scene!!.fps}fps · FPS $fpsLabel",
                color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                    .background(Color.Black.copy(0.5f), RoundedCornerShape(99.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }

    @Composable
    fun Transport() {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Slider(
                value = timeMs.toFloat(),
                onValueChange = { scrubbing = true; seekTo(it.toLong(), syncAudioNow = false) },
                onValueChangeFinished = {
                    scrubbing = false
                    seekTo(timeMs)
                },
                valueRange = 0f..total.toFloat().coerceAtLeast(1f),
                enabled = scene != null && !exporting,
                modifier = Modifier.semantics {
                    contentDescription = "Timeline preset"
                    stateDescription = "${formatMs(timeMs)} dari ${formatMs(total)}"
                },
                colors = SliderDefaults.colors(thumbColor = YmMint, activeTrackColor = YmMint)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${formatMs(timeMs)} / ${formatMs(total)}", color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { setPlaying(false); seekTo(timeMs - frameMs) }, enabled = !exporting) {
                    Icon(Icons.Filled.SkipPrevious, "Frame sebelumnya", tint = Color.White)
                }
                FilledIconButton(onClick = { setPlaying(!playing) }, Modifier.size(56.dp), enabled = scene != null && !exporting) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play")
                }
                IconButton(onClick = { setPlaying(false); seekTo(timeMs + frameMs) }, enabled = !exporting) {
                    Icon(Icons.Filled.SkipNext, "Frame berikutnya", tint = Color.White)
                }
                IconButton(onClick = { loop = !loop }) {
                    Icon(
                        Icons.Filled.Repeat,
                        if (loop) "Ulangi nyala, ketuk untuk mematikan" else "Ulangi mati, ketuk untuk menyalakan",
                        tint = if (loop) YmMint else Color.White.copy(0.55f)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text("f${ymFrameIndex(timeMs, scene?.fps ?: 60)}", color = Color.White.copy(0.75f), fontSize = 12.sp)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(0.5f, 1f, 1.5f, 2f).forEach { s ->
                    FilterChip(speed == s, { speed = s }, label = { Text("${s}x") })
                }
                Spacer(Modifier.width(4.dp))
                listOf(
                    YmEditorPanel.Layers to Icons.Filled.Layers,
                    YmEditorPanel.Effects to Icons.Filled.AutoFixHigh,
                    YmEditorPanel.Media to Icons.Filled.Image,
                    YmEditorPanel.Audio to Icons.Filled.MusicNote
                ).forEach { (p, icon) ->
                    FilterChip(
                        panel == p,
                        { setPanel(if (panel == p) YmEditorPanel.None else p) },
                        label = { Text(p.label) },
                        leadingIcon = { Icon(icon, null, Modifier.size(16.dp)) }
                    )
                }
            }
            if (exporting) Text(
                "Export jalan ${exportPercent}% — preview dijeda supaya frame export persis.",
                color = YmMint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
            )
        }
    }

    @Composable
    fun EditorPanel(modifier: Modifier) {
        if (panel == YmEditorPanel.None) return
        Card(
            modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF16211A))
        ) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(panel.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { setPanel(YmEditorPanel.None) }) {
                        Icon(Icons.Filled.Close, "Tutup panel", tint = Color.White)
                    }
                }
                when (panel) {
                    YmEditorPanel.Layers -> YmLayerPanel(
                        scene = scene, total = total, timeMs = timeMs,
                        selectedLayerId = selectedLayerId, hiddenIds = hiddenIds.toSet(),
                        onSelect = { layer ->
                            selectedLayerId = layer.id
                            seekTo(layer.startMs)
                            YmLog.add(YmLogCat.Ui, "Pilih layer", layer.label.ifBlank { layer.tag }, "OK", null,
                                "${layer.tag}, ${formatMs(layer.startMs)}-${formatMs(min(layer.endMs, total))}, ${layer.effects.size} efek")
                        },
                        onToggleHidden = { layer ->
                            if (layer.id.isBlank()) {
                                toast("Layer ini tidak punya id, visibilitasnya tidak bisa diubah per-layer")
                            } else {
                                hiddenIds = if (layer.id in hiddenIds) hiddenIds - layer.id else hiddenIds + layer.id
                                glView.setHiddenLayerIds(hiddenIds.toSet())
                                glView.requestRender()
                                YmLog.add(YmLogCat.Ui, "Visibilitas layer", layer.label.ifBlank { layer.tag },
                                    "OK", null,
                                    if (layer.id in hiddenIds) "disembunyikan" else "ditampilkan")
                            }
                        },
                        onSeek = { seekTo(it) }
                    )
                    YmEditorPanel.Effects -> YmEffectPanel(scene)
                    YmEditorPanel.Media -> YmMediaPanel(
                        slots = slots, originals = slotOriginals, applied = slotApplied, status = slotStatus,
                        cropSlotKey = cropSlotKey,
                        onPick = { slot, key ->
                            pickerSlot = slot to key
                            mediaPicker.launch(if (slot.kind == "video") "video/*" else "image/*")
                        },
                        onCrop = { cropSlotKey = it },
                        onApply = { slot, key, bmp ->
                            val where = ymApplySlotBitmap(glView, slot, bmp)
                            slotApplied = slotApplied + (key to bmp)
                            slotStatus = slotStatus + (key to where)
                            YmLog.add(YmLogCat.Media, "Terapkan ${slot.label}", preset.title,
                                if (where.startsWith("tersimpan")) "Peringatan" else "OK", null,
                                "${bmp.width}x${bmp.height}px, $where")
                            toast("${slot.label} $where")
                        },
                        onReset = { slot, key ->
                            slotOriginals = slotOriginals - key
                            slotApplied = slotApplied - key
                            slotStatus = slotStatus - key
                            ymClearSlotBitmap(glView, slot)
                            if (cropSlotKey == key) cropSlotKey = null
                            YmLog.add(YmLogCat.Media, "Reset ${slot.label}", preset.title, "OK")
                            toast("${slot.label} dikembalikan ke media bawaan preset")
                        }
                    )
                    YmEditorPanel.Audio -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            when {
                                presetAudioCount > 0 ->
                                    "Audio bawaan preset: $presetAudioCount track" +
                                        if (presetAudioMissing.isNotEmpty())
                                            " (${presetAudioMissing.size} file hilang: ${presetAudioMissing.joinToString()})"
                                        else " — ikut preview dan export."
                                else -> "Preset ini tidak punya track audio bawaan."
                            },
                            color = Color.White.copy(0.85f), fontSize = 13.sp
                        )
                        Text(
                            if (audioFile == null) "Belum ada audio tambahan. Audio sinkron dengan play/pause/seek timeline dan ikut export."
                            else "Audio tambahan: $audioName · ${formatMs(audioDurationMs)}",
                            color = Color.White.copy(0.85f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { audioPicker.launch("audio/*") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp)) {
                                Icon(Icons.Filled.MusicNote, null); Spacer(Modifier.width(6.dp))
                                Text(if (audioFile == null) "Tambah Audio" else "Ganti Audio")
                            }
                            if (audioFile != null) OutlinedButton(
                                onClick = {
                                    runCatching { audioPlayer.stop(); audioPlayer.reset() }
                                    audioFile = null; audioName = ""; audioDurationMs = 0
                                    YmLog.add(YmLogCat.Audio, "Audio tambahan dihapus", preset.title, "OK")
                                },
                                modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                            ) { Text("Hapus") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                audioMuted = !audioMuted
                                syncAudio()
                            }) {
                                Icon(
                                    if (audioMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                    if (audioMuted) "Suara mati, ketuk untuk menyalakan" else "Suara nyala, ketuk untuk mematikan",
                                    tint = Color.White
                                )
                            }
                            Slider(
                                value = audioVolume,
                                onValueChange = {
                                    audioVolume = it
                                    syncAudio()
                                },
                                valueRange = 0f..1f, modifier = Modifier.weight(1f)
                                    .semantics {
                                        contentDescription = "Volume audio"
                                        stateDescription = "${(audioVolume * 100).roundToInt()} persen"
                                    },
                                colors = SliderDefaults.colors(thumbColor = YmMint, activeTrackColor = YmMint)
                            )
                            Text("${(audioVolume * 100).roundToInt()}%", color = Color.White, fontSize = 12.sp)
                        }
                        if (speed != 1f) Text(
                            "Kecepatan preview ${speed}x: audio mengikuti kecepatan timeline.",
                            color = Color.White.copy(0.65f), fontSize = 12.sp
                        )
                    }
                    YmEditorPanel.Export -> YmExportPanel(
                        scene = scene, preset = preset,
                        resolution = exportResolution, onResolution = { exportResolution = it },
                        fps = if (exportFps > 0) exportFps else (scene?.fps ?: 60),
                        onFps = { exportFps = it },
                        bitrate = exportBitrate, onBitrate = { exportBitrate = it },
                        audioTrackCount = presetAudioCount + if (audioFile != null) 1 else 0,
                        audioMissing = presetAudioMissing,
                        exporting = exporting, percent = exportPercent, phase = exportPhase,
                        error = exportError, summary = exportSummary,
                        resultFile = exportResultFile, resultUri = exportResultUri,
                        onExport = {
                            val parsed = scene
                            val estimate = if (parsed != null) ymExportEstimateBytes(
                                parsed.totalMs, exportBitrate,
                                presetAudioCount > 0 || audioFile != null) else 0L
                            if (ymNeedsCapConfirmation(estimate)) confirmCapBytes = estimate
                            else startExport(allowOverCap = false)
                        },
                        onCancel = { exportHandle?.cancel() },
                        toast = toast
                    )
                    YmEditorPanel.Warnings -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val warnings = scene?.warnings.orEmpty()
                        if (warnings.isEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Check, null, tint = YmMint)
                                Spacer(Modifier.width(8.dp))
                                Text("Tidak ada peringatan. Semua efek/media terbaca native.", color = Color.White)
                            }
                        } else {
                            Text(
                                "${warnings.size} hal belum didukung penuh. Canvas di atas tetap terlihat; preview bisa berbeda dari Alight Motion.",
                                color = Color(0xFFFFE9C9), fontSize = 13.sp
                            )
                            warnings.forEach { w ->
                                Row {
                                    Icon(Icons.Filled.Warning, null, tint = Color(0xFFFFD740), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(w, color = Color.White, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                    YmEditorPanel.None -> Unit
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0B100C))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (exporting) confirmExitExport = true else onBack()
            }) { Icon(Icons.Filled.ArrowBack, "Kembali", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(scene?.title ?: preset.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${scene?.layers?.size ?: preset.layerCount} layer · OpenGL ES 3 · ${formatMs(total)}" +
                        if (exporting) " · export ${exportPercent}%" else "",
                    color = YmMint, fontSize = 12.sp
                )
            }
            if (BuildConfig.DEBUG) IconButton(onClick = onDebug) {
                Icon(Icons.Filled.BugReport, "Debug Log", tint = YmMint)
            }
            IconButton(onClick = {
                setPanel(if (panel == YmEditorPanel.Warnings) YmEditorPanel.None else YmEditorPanel.Warnings)
            }) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Icon(Icons.Filled.Warning, "Peringatan preset", tint = Color(0xFFFFD740))
                    val count = scene?.warnings?.size ?: 0
                    if (count > 0) Text(
                        "$count", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.offset(x = 8.dp, y = (-6).dp)
                            .background(Color(0xFFFFD740), CircleShape).padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Button(
                onClick = {
                    setPanel(if (panel == YmEditorPanel.Export) YmEditorPanel.None else YmEditorPanel.Export)
                },
                shape = RoundedCornerShape(99.dp)
            ) { Text(if (exporting) "Export ${exportPercent}%" else "Export") }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val boxW = maxWidth
            val boxH = maxHeight
            if (boxW > boxH && boxW > 640.dp) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        CanvasArea(Modifier.weight(1f).fillMaxWidth())
                        Transport()
                    }
                    if (panel != YmEditorPanel.None) {
                        val panelWidth = min(380f, boxW.value * 0.42f).dp
                        EditorPanel(Modifier.width(panelWidth).fillMaxHeight())
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    CanvasArea(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp))
                    Transport()
                    if (panel != YmEditorPanel.None) {
                        EditorPanel(Modifier.heightIn(max = boxH * 0.46f))
                    }
                }
            }
        }
    }
}

@Composable
fun YmLayerPanel(
    scene: Scene?, total: Long, timeMs: Long, selectedLayerId: String?, hiddenIds: Set<String>,
    onSelect: (Layer) -> Unit, onToggleHidden: (Layer) -> Unit, onSeek: (Long) -> Unit
) {
    if (scene == null) {
        Text("Layer belum terbaca.", color = Color.White.copy(0.8f))
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var showCount by rememberSaveable { mutableIntStateOf(60) }
    val filtered = scene.layers.withIndex().filter { (_, layer) ->
        query.isBlank() || layer.label.contains(query, true) ||
            layer.tag.contains(query, true) || layer.content.contains(query, true)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "${scene.layers.size} layer · ketuk layer untuk lompat ke awalnya · ketuk bar timeline untuk seek",
            color = Color.White.copy(0.75f), fontSize = 12.sp
        )
        BoxWithConstraints(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Color.Black.copy(0.35f))
                .semantics {
                    contentDescription = "Bar timeline layer. Posisi ${formatMs(timeMs)} dari ${formatMs(total)}. " +
                        "Gunakan slider timeline di atas untuk seek yang presisi."
                }
                .pointerInput(total) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width).coerceIn(0f, 1f)
                        onSeek((frac * total).toLong())
                    }
                }
                .padding(10.dp)
        ) {
            val innerWidth = (maxWidth - 20.dp).coerceAtLeast(1.dp)
            Column(
                Modifier.clearAndSetSemantics { },
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                scene.layers.take(10).forEach { layer ->
                    val startFrac = ymTimelineFraction(layer.startMs, total)
                    val endFrac = ymTimelineFraction(min(layer.endMs, total), total)
                        .coerceAtLeast(startFrac)
                    Box(Modifier.fillMaxWidth().height(12.dp)) {
                        Box(
                            Modifier.offset(x = innerWidth * startFrac)
                                .width((innerWidth * (endFrac - startFrac)).coerceAtLeast(6.dp))
                                .height(12.dp).clip(RoundedCornerShape(99.dp))
                                .background(
                                    when {
                                        layer.id in hiddenIds -> Color.White.copy(0.25f)
                                        layer.id == selectedLayerId -> YmMint
                                        layer.tag == "text" -> Color(0xFFFFD740)
                                        layer.tag == "video" -> Color(0xFF64B5F6)
                                        else -> YmGreen
                                    }
                                )
                        )
                    }
                }
                if (scene.layers.size > 10) Text(
                    "+${scene.layers.size - 10} layer lain di daftar bawah",
                    color = Color.White.copy(0.6f), fontSize = 11.sp
                )
            }
            val playheadFrac = ymTimelineFraction(timeMs, total)
            Box(
                Modifier.offset(x = innerWidth * playheadFrac).width(2.dp)
                    .height((min(scene.layers.size, 10) * 16 + 6).dp)
                    .background(Color.White)
                    .clearAndSetSemantics { }
            )
        }
        if (scene.layers.size > 12) {
            OutlinedTextField(
                query, { query = it; showCount = 60 },
                placeholder = { Text("Cari layer…", color = Color.White.copy(0.5f)) },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Color.White) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, "Hapus pencarian layer", tint = Color.White)
                    }
                },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(99.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = YmMint, unfocusedBorderColor = Color.White.copy(0.4f)
                )
            )
        }
        if (filtered.isEmpty()) Text(
            "Tidak ada layer cocok dengan \"$query\".",
            color = Color.White.copy(0.75f), fontSize = 13.sp
        )
        filtered.take(showCount).forEach { (index, layer) ->
            val isHidden = layer.id in hiddenIds
            val activeNow = timeMs >= layer.startMs && timeMs < min(layer.endMs, total)
            Card(
                Modifier.fillMaxWidth()
                    .semantics {
                        contentDescription = "Layer ${layer.label.ifBlank { "${layer.tag} ${index + 1}" }}, " +
                            "${layer.tag}, ${formatMs(layer.startMs)} sampai ${formatMs(min(layer.endMs, total))}" +
                            if (isHidden) ", disembunyikan" else ""
                        role = Role.Button
                    }
                    .clickable { onSelect(layer) },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (layer.id == selectedLayerId && layer.id.isNotBlank())
                        Color(0xFF23402E) else Color(0xFF1D2A20)
                )
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(10.dp).background(
                            if (activeNow && !isHidden) YmMint else Color.White.copy(0.3f), CircleShape
                        )
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            layer.label.ifBlank { "${layer.tag} ${index + 1}" },
                            color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${layer.tag} · ${formatMs(layer.startMs)}–${formatMs(min(layer.endMs, total))}" +
                                (if (layer.effects.isNotEmpty()) " · ${layer.effects.size} efek" else "") +
                                (if (layer.nested != null) " · embed ${layer.nested.layers.size} layer" else "") +
                                (if (layer.content.isNotBlank()) " · \"${layer.content.take(28)}\"" else ""),
                            color = Color.White.copy(0.65f), fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onToggleHidden(layer) }) {
                        Icon(
                            if (isHidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            if (isHidden) "Tampilkan layer ${layer.label}" else "Sembunyikan layer ${layer.label}",
                            tint = Color.White
                        )
                    }
                }
            }
        }
        if (filtered.size > showCount) {
            OutlinedButton(
                onClick = { showCount += 60 },
                modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) { Text("Tampilkan lagi (${filtered.size - showCount} layer tersisa)") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YmEffectPanel(scene: Scene?) {
    if (scene == null) {
        Text("Efek belum terbaca.", color = Color.White.copy(0.8f))
        return
    }
    // Stack efek termasuk di dalam embedScene, urutan = urutan render.
    data class FxRow(val layerLabel: String, val effects: List<FxEffect>)
    val rows = remember(scene) {
        val out = mutableListOf<FxRow>()
        fun walk(layers: List<Layer>, prefix: String) {
            for (layer in layers) {
                if (layer.fxEffects.isNotEmpty()) {
                    out += FxRow(prefix + layer.label.ifBlank { layer.tag }, layer.fxEffects)
                }
                layer.nested?.let { walk(it.layers, prefix + "embed › ") }
            }
        }
        walk(scene.layers, "")
        out
    }
    val all = rows.flatMap { it.effects }
    val unsupported = all.filter { !it.hidden && !ymFxSupported(it.short) }
        .map { it.short }.distinct()
    var showCount by rememberSaveable { mutableIntStateOf(40) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "${all.size} efek", color = Color(0xFF00210F), fontWeight = FontWeight.Bold, fontSize = 12.sp,
                modifier = Modifier.background(YmMint, RoundedCornerShape(99.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
            )
            Text(
                "${all.count { ymFxSupported(it.short) }} didukung", color = Color.White, fontSize = 12.sp,
                modifier = Modifier.background(YmGreen, RoundedCornerShape(99.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
            )
            if (unsupported.isNotEmpty()) Text(
                "${unsupported.size} belum", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                modifier = Modifier.background(Color(0xFFFFD740), RoundedCornerShape(99.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
            )
            val hiddenCount = all.count { it.hidden }
            if (hiddenCount > 0) Text(
                "$hiddenCount nonaktif di preset", color = Color.White, fontSize = 12.sp,
                modifier = Modifier.background(Color(0xFF37474F), RoundedCornerShape(99.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        if (rows.isEmpty()) Text("Preset ini tidak memakai efek.", color = Color.White.copy(0.8f))
        rows.take(showCount).forEach { row ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.layerLabel, color = Color.White, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    row.effects.forEachIndexed { i, effect ->
                        val supported = ymFxSupported(effect.short)
                        Row(
                            Modifier.background(
                                when {
                                    effect.hidden -> Color(0xFF37474F)
                                    supported -> YmGreen
                                    else -> Color(0xFF5D4037)
                                }, RoundedCornerShape(99.dp)
                            ).padding(horizontal = 10.dp, vertical = 5.dp)
                                .semantics {
                                    contentDescription = "Efek ${i + 1}: ${effect.short}" +
                                        when {
                                            effect.hidden -> ", nonaktif di preset"
                                            supported -> ", didukung"
                                            else -> ", belum didukung native"
                                        }
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                when {
                                    effect.hidden -> Icons.Filled.VisibilityOff
                                    supported -> Icons.Filled.Check
                                    else -> Icons.Filled.Warning
                                }, null,
                                tint = if (supported && !effect.hidden) Color.White else Color(0xFFFFD740),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("${i + 1}. ${effect.short}", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        if (rows.size > showCount) {
            OutlinedButton(
                onClick = { showCount += 40 },
                modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) { Text("Tampilkan lagi (${rows.size - showCount} layer berefek tersisa)") }
        }
        if (unsupported.isNotEmpty()) Text(
            "Efek bertanda kuning dilewati engine native; layer-nya tetap tampil tanpa efek itu. " +
                "Nomor menunjukkan urutan stack dari bawah ke atas.",
            color = Color(0xFFFFE9C9), fontSize = 12.sp
        )
    }
}

@Composable
fun YmMediaPanel(
    slots: List<YmMediaSlot>, originals: Map<String, Bitmap>, applied: Map<String, Bitmap>,
    status: Map<String, String>, cropSlotKey: String?,
    onPick: (YmMediaSlot, String) -> Unit, onCrop: (String) -> Unit,
    onApply: (YmMediaSlot, String, Bitmap) -> Unit, onReset: (YmMediaSlot, String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Foto/video utama diganti per slot; media yang sama dipakai banyak layer diganti sekali sebagai satu unit. " +
                "Video pilihan memakai poster frame pertamanya di preview native.",
            color = Color.White.copy(0.75f), fontSize = 12.sp
        )
        slots.forEachIndexed { index, slot ->
            val key = ymSlotKey(slot, index)
            val original = originals[key]
            val appliedBmp = applied[key]
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1D2A20))
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        val thumb = appliedBmp ?: original
                        if (thumb != null && !thumb.isRecycled) Image(
                            thumb.asImageBitmap(), slot.label, Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        else Icon(
                            if (slot.kind == "video") Icons.Filled.Movie else Icons.Filled.Image,
                            null, tint = YmMint
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            slot.label + if (slot.layers.size > 1) " · ${slot.layers.size} layer" else "",
                            color = Color.White, fontWeight = FontWeight.Bold
                        )
                        Text(
                            when {
                                appliedBmp != null -> "Diterapkan ${appliedBmp.width}×${appliedBmp.height} · ${status[key] ?: ""}"
                                original != null -> "Dipilih ${original.width}×${original.height} · belum diterapkan"
                                slot.src.isNotBlank() -> "Media bawaan preset"
                                else -> "Belum diganti (preset tidak punya layer media)"
                            },
                            color = Color.White.copy(0.65f), fontSize = 12.sp
                        )
                    }
                }
                Row(
                    Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onPick(slot, key) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(99.dp)
                    ) { Text(if (original == null) "Ganti ${slot.label}" else "Ganti Lagi") }
                    if (original != null) OutlinedButton(
                        onClick = { onCrop(key) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Icon(Icons.Filled.Crop, null, Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text("Crop")
                    }
                    if (original != null) IconButton(onClick = { onReset(slot, key) }) {
                        Icon(Icons.Filled.Refresh, "Reset ${slot.label} ke media bawaan", tint = Color.White)
                    }
                }
            }
            if (cropSlotKey == key && original != null) {
                YmCropEditor(slot, original) { cropped -> onApply(slot, key, cropped) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YmCropEditor(slot: YmMediaSlot, original: Bitmap, onApply: (Bitmap) -> Unit) {
    var ratioLabel by remember(slot.key, slot.layerId, original) {
        mutableStateOf(if (slot.ratio != null) "Layer" else "Asli")
    }
    var zoom by remember(slot.key, slot.layerId, original) { mutableFloatStateOf(1f) }
    var offsetX by remember(slot.key, slot.layerId, original) { mutableFloatStateOf(0f) }
    var offsetY by remember(slot.key, slot.layerId, original) { mutableFloatStateOf(0f) }
    val ratio = when (ratioLabel) {
        "Layer" -> slot.ratio
        "9:16" -> 9f / 16f; "4:5" -> 4f / 5f; "1:1" -> 1f; "16:9" -> 16f / 9f
        else -> null
    }
    val preview = remember(original, ratio, zoom, offsetX, offsetY) {
        ymCropBitmap(original, ratio, zoom, offsetX, offsetY)
    }
    DisposableEffect(preview) {
        onDispose { if (preview !== original && !preview.isRecycled) preview.recycle() }
    }
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF101A12))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Crop ${slot.label}", color = Color.White, fontWeight = FontWeight.Bold)
            Box(
                Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (!preview.isRecycled) Image(
                    preview.asImageBitmap(), "Pratinjau crop ${slot.label}",
                    Modifier.fillMaxWidth().aspectRatio(
                        (preview.width.toFloat() / preview.height.coerceAtLeast(1)).coerceIn(0.3f, 3f)
                    ),
                    contentScale = ContentScale.Crop
                )
            }
            Text(
                "Hasil ${preview.width}×${preview.height}px · rasio $ratioLabel" +
                    (slot.ratio?.let { " (layer ${"%.2f".format(it)})" } ?: "") +
                    " · zoom ${"%.1f".format(zoom)}x",
                color = Color.White.copy(0.7f), fontSize = 12.sp
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val labels = if (slot.ratio != null)
                    listOf("Layer", "Asli", "9:16", "4:5", "1:1", "16:9")
                else listOf("Asli", "9:16", "4:5", "1:1", "16:9")
                labels.forEach { label ->
                    FilterChip(ratioLabel == label, { ratioLabel = label }, label = { Text(label) })
                }
            }
            Text("Zoom", color = Color.White, fontSize = 12.sp)
            Slider(
                zoom, { zoom = it }, valueRange = 1f..3f,
                modifier = Modifier.semantics {
                    contentDescription = "Zoom crop"
                    stateDescription = "${"%.1f".format(zoom)} kali"
                },
                colors = SliderDefaults.colors(thumbColor = YmMint, activeTrackColor = YmMint)
            )
            Text("Geser kiri–kanan", color = Color.White, fontSize = 12.sp)
            Slider(
                offsetX, { offsetX = it }, valueRange = -1f..1f,
                modifier = Modifier.semantics { contentDescription = "Geser crop kiri kanan" },
                colors = SliderDefaults.colors(thumbColor = YmMint, activeTrackColor = YmMint)
            )
            Text("Geser atas–bawah", color = Color.White, fontSize = 12.sp)
            Slider(
                offsetY, { offsetY = it }, valueRange = -1f..1f,
                modifier = Modifier.semantics { contentDescription = "Geser crop atas bawah" },
                colors = SliderDefaults.colors(thumbColor = YmMint, activeTrackColor = YmMint)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        ratioLabel = if (slot.ratio != null) "Layer" else "Asli"
                        zoom = 1f; offsetX = 0f; offsetY = 0f
                    },
                    modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) { Text("Reset Crop") }
                Button(
                    onClick = {
                        YmLog.add(YmLogCat.Media, "Crop ${slot.label}", "editor", "OK", null,
                            "rasio $ratioLabel, zoom ${"%.1f".format(zoom)}x, hasil ${preview.width}x${preview.height}px")
                        // Salin: preview editor di-recycle saat slider berubah,
                        // bitmap yang diterapkan harus tetap hidup.
                        val applied = runCatching {
                            preview.copy(Bitmap.Config.ARGB_8888, false)
                        }.getOrDefault(preview)
                        onApply(applied)
                    },
                    modifier = Modifier.weight(1.3f).height(50.dp), shape = RoundedCornerShape(99.dp)
                ) { Text("Terapkan", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YmExportPanel(
    scene: Scene?, preset: PresetEntity,
    resolution: String, onResolution: (String) -> Unit,
    fps: Int, onFps: (Int) -> Unit,
    bitrate: Int, onBitrate: (Int) -> Unit,
    audioTrackCount: Int, audioMissing: List<String>,
    exporting: Boolean, percent: Int, phase: String,
    error: String?, summary: String?,
    resultFile: File?, resultUri: Uri?,
    onExport: () -> Unit, onCancel: () -> Unit,
    toast: (String) -> Unit
) {
    val ctx = LocalContext.current
    val parsed = scene
    val dims = if (parsed != null) ymExportDimensions(parsed.w, parsed.h, resolution) else 0 to 0
    val hasAudio = audioTrackCount > 0
    val estimate = if (parsed != null)
        ymExportEstimateBytes(parsed.totalMs, bitrate, hasAudio) else 0L
    val overCap = ymNeedsCapConfirmation(estimate)
    var support by remember { mutableStateOf<ExportSupport?>(null) }
    LaunchedEffect(dims, fps, bitrate, hasAudio, parsed?.totalMs) {
        support = null
        if (parsed == null) return@LaunchedEffect
        support = withContext(Dispatchers.IO) {
            runCatching {
                ExportEngine().checkSupport(
                    ExportSettings(
                        outputFile = File(ctx.cacheDir, "exports/preflight.mp4"),
                        width = dims.first, height = dims.second, fps = fps,
                        durationMs = parsed.totalMs,
                        videoBitrate = bitrate * 1_000_000,
                        audioTracks = if (hasAudio) listOf(
                            ExportAudioTrack(File(ctx.cacheDir, "preflight.mp3"))
                        ) else emptyList()
                    )
                )
            }.getOrNull()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Export MP4 lokal", color = Color.White, fontWeight = FontWeight.Bold)
        if (parsed == null) {
            Text("Preset belum terbaca, export belum bisa jalan.", color = Color.White.copy(0.8f))
            return@Column
        }
        Text(
            "Hasil persis setting di bawah: H.264 + ${if (hasAudio) "AAC" else "tanpa audio"}, " +
                "dirender lokal dari scene yang sama dengan preview. Tidak ada penurunan diam-diam.",
            color = Color.White.copy(0.75f), fontSize = 12.sp
        )
        Text("Resolusi (sisi pendek)", color = Color.White.copy(0.75f), fontSize = 12.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("360", "540", "720", "1080", "Asli").forEach { r ->
                FilterChip(
                    resolution == r, { onResolution(r) },
                    enabled = !exporting, label = { Text(r) }
                )
            }
        }
        Text(
            "Ukuran hasil: ${dims.first}×${dims.second} (asli scene ${parsed.w}×${parsed.h}" +
                if (dims.first >= parsed.w && dims.second >= parsed.h) ")" else ", tidak di-upscale)",
            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
        )
        Text("FPS", color = Color.White.copy(0.75f), fontSize = 12.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(24, 30, 60, parsed.fps).distinct().sorted().forEach { f ->
                FilterChip(
                    fps == f, { onFps(f) }, enabled = !exporting,
                    label = { Text(if (f == parsed.fps) "$f (scene)" else "$f") }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bitrate video", color = Color.White.copy(0.75f), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("$bitrate Mbps", color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = bitrate.toFloat(), onValueChange = { onBitrate(it.roundToInt()) },
            valueRange = 4f..40f, steps = 35, enabled = !exporting,
            modifier = Modifier.semantics {
                contentDescription = "Bitrate video export"
                stateDescription = "$bitrate Mbps"
            },
            colors = SliderDefaults.colors(thumbColor = YmMint, activeTrackColor = YmMint)
        )
        Text(
            "Perkiraan ukuran ±${ymFormatBytes(estimate)} untuk ${formatMs(parsed.totalMs)}" +
                (if (hasAudio) " termasuk $audioTrackCount track audio" else ", tanpa audio") +
                if (overCap) " — di atas batas 50MB, akan ditanya dulu sebelum jalan." else ".",
            color = if (overCap) Color(0xFFFFB74D) else Color.White.copy(0.75f), fontSize = 12.sp
        )
        if (audioMissing.isNotEmpty()) Text(
            "Audio preset hilang: ${audioMissing.joinToString()}. Export akan dibatalkan " +
                "supaya hasil tidak bisu diam-diam — import ulang presetnya.",
            color = Color(0xFFFFB74D), fontSize = 12.sp
        )
        HorizontalDivider(color = Color.White.copy(0.15f))
        when {
            support == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = YmMint, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Memeriksa encoder HP ini…", color = Color.White.copy(0.85f), fontSize = 13.sp)
            }
            support!!.supported -> Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Check, null, tint = YmMint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Encoder ${support!!.encoderName ?: "H.264"} mendukung ${dims.first}×${dims.second} " +
                        "${fps}fps ${bitrate}Mbps persis seperti dipilih.",
                    color = Color.White.copy(0.88f), fontSize = 13.sp
                )
            }
            else -> Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Warning, null, tint = Color(0xFFFFD740), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Setting ini tidak didukung encoder HP dan tidak akan diturunkan diam-diam:\n" +
                        support!!.problems.joinToString("\n") { "• $it" } +
                        "\nPilih resolusi/fps/bitrate lain.",
                    color = Color(0xFFFFE9C9), fontSize = 13.sp
                )
            }
        }
        if (exporting) {
            LinearProgressIndicator(
                progress = { percent / 100f },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp))
                    .semantics {
                        contentDescription = "Kemajuan export"
                        stateDescription = "$percent persen, $phase"
                    },
                color = YmMint, trackColor = Color.White.copy(0.18f)
            )
            Text("$phase · $percent%", color = Color.White, fontSize = 13.sp)
            Text(
                "Jangan tutup aplikasi selama export; preview dijeda supaya frame persis.",
                color = Color.White.copy(0.65f), fontSize = 12.sp
            )
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) { Text("Batalkan Export") }
        } else {
            Button(
                onClick = onExport,
                enabled = support?.supported == true && audioMissing.isEmpty(),
                modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(99.dp)
            ) { Text("Export MP4", fontWeight = FontWeight.Bold) }
        }
        if (error != null) Text(
            error, color = Color(0xFFFFB74D), fontSize = 13.sp,
            modifier = Modifier.background(Color(0xFF3E2723), RoundedCornerShape(14.dp)).padding(12.dp)
        )
        if (summary != null && resultFile != null) {
            Column(
                Modifier.background(Color(0xFF1B3320), RoundedCornerShape(16.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Filled.Check, null, tint = YmMint, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(summary, color = Color.White, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val uri = resultUri ?: runCatching {
                                FileProvider.getUriForFile(
                                    ctx, ctx.packageName + ".fileprovider", resultFile)
                            }.getOrNull()
                            if (uri == null) {
                                toast("File hasil tidak bisa dibagikan dari sini")
                            } else {
                                runCatching {
                                    ctx.startActivity(Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "video/mp4"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }, "Bagikan video"
                                    ))
                                }.onFailure { toast("Tidak ada aplikasi untuk membagikan video") }
                            }
                        },
                        modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(99.dp)
                    ) {
                        Icon(Icons.Filled.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Bagikan")
                    }
                    OutlinedButton(
                        onClick = {
                            val uri = resultUri ?: runCatching {
                                FileProvider.getUriForFile(
                                    ctx, ctx.packageName + ".fileprovider", resultFile)
                            }.getOrNull()
                            if (uri == null) toast("File hasil tidak bisa dibuka dari sini")
                            else runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                })
                            }.onFailure { toast("Tidak ada pemutar video di HP ini") }
                        },
                        modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) { Text("Buka Video") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YmAboutScreen(api: Api, toast: (String) -> Unit, onDebug: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    var ping by remember { mutableStateOf("Mengecek…") }
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    suspend fun refreshCache() {
        cacheBytes = withContext(Dispatchers.IO) {
            ctx.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }
    LaunchedEffect(Unit) {
        ping = runCatching {
            ymTimed(YmLogCat.Api, "Ping backend", "About", "Periksa koneksi lalu buka ulang About") {
                withContext(Dispatchers.IO) { api.ping() }
            }.let { "Backend v${it.optString("version")} nyala" }
        }.getOrElse { "Backend belum terjangkau" }
        refreshCache()
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { YmTopBar("About") }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.logo), "YouMotion", Modifier.size(150.dp).clip(RoundedCornerShape(38.dp)))
                Text("YouMotion", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
                Text("Versi 1.0.0 · Native Kotlin", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(ping, color = YmGreen, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                if (BuildConfig.DEBUG) Text(
                    "Build debug — Debug Log aktif", color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Dibuat oleh Yamzzdev", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Button(onClick = { openUrl(ctx, Secret.portfolio()) }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(99.dp)) {
                        Text("Portofolio Yamzzdev")
                    }
                    OutlinedButton(onClick = { openUrl(ctx, Secret.github()) }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(99.dp)) {
                        Text("GitHub Yamzzdev")
                    }
                }
            }
        }
        item { YmAccountCard(api, toast) }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Pengaturan", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("Tema", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("system" to "Sistem", "light" to "Terang", "dark" to "Gelap").forEach { (v, label) ->
                            FilterChip(
                                (prefs?.get(Prefs.theme) ?: "system") == v,
                                {
                                    scope.launch { ctx.dataStore.edit { it[Prefs.theme] = v } }
                                    YmLog.add(YmLogCat.Ui, "Tema diganti", label, "OK")
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                    Text("Kualitas preview", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("360", "540", "720", "Asli").forEach { q ->
                            FilterChip(
                                (prefs?.get(Prefs.quality) ?: "540") == q,
                                {
                                    scope.launch { ctx.dataStore.edit { it[Prefs.quality] = q } }
                                    YmLog.add(YmLogCat.Ui, "Kualitas preview diganti", q, "OK", null,
                                        "Cap resolusi render preview editor diubah; export tidak terpengaruh")
                                },
                                label = { Text(q) }
                            )
                        }
                    }
                    Text(
                        "Kualitas mengatur resolusi render preview editor (360 paling ringan, Asli paling tajam). " +
                            "Export selalu memakai setting panel Export, tidak terpengaruh pilihan ini.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Suara For You", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (prefs?.get(Prefs.muted) == true) "Mute" else "Nyala",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                            )
                        }
                        FilterChip(
                            prefs?.get(Prefs.muted) != true,
                            { scope.launch { ctx.dataStore.edit { it[Prefs.muted] = false } } },
                            label = { Text("Nyala") }
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            prefs?.get(Prefs.muted) == true,
                            { scope.launch { ctx.dataStore.edit { it[Prefs.muted] = true } } },
                            label = { Text("Mute") }
                        )
                    }
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Cache aplikasi", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (cacheBytes < 0) "Menghitung…" else ymFormatBytes(cacheBytes),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { confirmClearCache = true }, enabled = !clearing,
                            shape = RoundedCornerShape(99.dp)
                        ) { Text(if (clearing) "Membersihkan…" else "Bersihkan") }
                    }
                    if (confirmClearCache) {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "Hapus cache ${if (cacheBytes >= 0) ymFormatBytes(cacheBytes) else ""}? Preset di library dan hasil export yang sudah masuk galeri tidak ikut terhapus.",
                                    fontSize = 13.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(
                                        onClick = { confirmClearCache = false },
                                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp)
                                    ) { Text("Batal") }
                                    Button(
                                        onClick = {
                                            confirmClearCache = false; clearing = true
                                            scope.launch {
                                                val before = cacheBytes
                                                withContext(Dispatchers.IO) {
                                                    ctx.cacheDir.listFiles()
                                                        ?.filter { it.name != "exports" }
                                                        ?.forEach { it.deleteRecursively() }
                                                }
                                                refreshCache(); clearing = false
                                                YmLog.add(YmLogCat.Perf, "Cache dibersihkan", "About", "OK", null,
                                                    "sebelum ${ymFormatBytes(before.coerceAtLeast(0))}, sesudah ${ymFormatBytes(cacheBytes.coerceAtLeast(0))}")
                                                toast("Cache dibersihkan")
                                            }
                                        },
                                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(99.dp)
                                    ) { Text("Hapus Cache") }
                                }
                            }
                        }
                    }
                    Text(
                        "Package com.youmotion.dev · OpenGL ES 3 · Media3 · Room",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (BuildConfig.DEBUG) item {
            Card(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                    .semantics { contentDescription = "Buka Debug Log"; role = Role.Button }
                    .clickable { onDebug() },
                shape = RoundedCornerShape(24.dp)
            ) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(46.dp).background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(15.dp)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.BugReport, null, tint = MaterialTheme.colorScheme.error) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Debug Log", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "${YmLog.entries.size} catatan · route, API, import, parser, efek, GL, media, audio, export, crash",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, "Buka Debug Log")
                }
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Yang bisa dilakukan", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    listOf(
                        "Finder dan For You dari backend YouMotion",
                        "Import link, XML, dan ZIP preset",
                        "Player native OpenGL dengan timeline, layer, dan panel efek",
                        "Library lokal, favorit, ganti foto/video per slot, crop, audio, export MP4 lokal"
                    ).forEach { Text("• $it") }
                }
            }
        }
    }
}

@Composable
fun YmAccountCard(api: Api, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf("login") }
    var identifier by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    // Password sengaja tidak saveable: tidak ditulis ke saved-state.
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf<AuthUser?>(null) }
    var checked by remember { mutableStateOf(false) }
    val prefs by ctx.dataStore.data.collectAsState(initial = null)
    val debugSession = BuildConfig.DEBUG_LOGIN_BYPASS && prefs?.get(Prefs.debugSession) == true

    LaunchedEffect(Unit) {
        user = withContext(Dispatchers.IO) {
            if (api.loadSession(ctx) == null) null
            else runCatching { api.me(ctx) }.getOrNull()
        }
        checked = true
    }

    Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Akun YouMotion", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            when {
                !checked -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Mengecek sesi…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                debugSession && user == null -> {
                    Text("Sesi debug lokal aktif", fontWeight = FontWeight.Bold)
                    Text(
                        "Login dilewati hanya di build debug. Tidak ada token server; share preset dan fitur akun tetap butuh login asli.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp
                    )
                    OutlinedButton(
                        onClick = {
                            busy = true
                            scope.launch {
                                runCatching { ctx.dataStore.edit { it[Prefs.debugSession] = false } }
                                YmLog.add(YmLogCat.Auth, "Sesi debug lokal diakhiri", "About", "OK")
                                busy = false
                                toast("Sesi debug diakhiri")
                            }
                        },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(99.dp)
                    ) { Text("Akhiri Sesi Debug") }
                }
                user != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(48.dp).background(YmGreen, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                user!!.displayName.ifBlank { user!!.username }.take(1).uppercase(),
                                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(user!!.displayName.ifBlank { user!!.username }, fontWeight = FontWeight.Bold)
                            Text(
                                "@${user!!.username}" + if (user!!.emailVerified) " · email terverifikasi" else " · email belum terverifikasi",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            busy = true
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { api.logout(ctx) } }
                                user = null; busy = false
                                YmLog.add(YmLogCat.Route, "Logout", "About", "OK")
                                toast("Sudah logout")
                            }
                        },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(99.dp)
                    ) { Text("Logout") }
                }
                else -> {
                    Text(
                        if (BuildConfig.AUTH_BACKEND_LIVE)
                            "Register/login wajib untuk memakai YouMotion."
                        else
                            "Akun opsional — preset lokal dan Finder tetap bisa dipakai tanpa login. Akun dipakai untuk link share preset.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp
                    )
                    if (BuildConfig.DEBUG_LOGIN_BYPASS) {
                        OutlinedButton(
                            onClick = {
                                busy = true
                                scope.launch {
                                    runCatching { ctx.dataStore.edit { it[Prefs.debugSession] = true } }
                                        .onFailure {
                                            YmLog.error(YmLogCat.Auth, "Simpan sesi debug lokal", "About", it,
                                                "Coba lagi; login asli tetap tersedia")
                                        }
                                    YmLog.add(YmLogCat.Auth, "Login dilewati (Debug)", "Sesi debug lokal", "OK", null,
                                        "Tidak ada token server; fitur akun/share tetap butuh login asli")
                                    busy = false
                                    toast("Sesi debug lokal aktif")
                                }
                            },
                            enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(99.dp)
                        ) { Text("Lewati (Debug)", fontWeight = FontWeight.Bold) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(mode == "login", { mode = "login" }, label = { Text("Masuk") })
                        FilterChip(mode == "register", { mode = "register" }, label = { Text("Daftar") })
                    }
                    if (mode == "login") {
                        OutlinedTextField(
                            identifier, { identifier = it }, label = { Text("Email atau username") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                        )
                    } else {
                        OutlinedTextField(
                            email, { email = it }, label = { Text("Email") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                        )
                        OutlinedTextField(
                            username, { username = it }, label = { Text("Username") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                        )
                        OutlinedTextField(
                            displayName, { displayName = it }, label = { Text("Nama tampilan (opsional)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                        )
                    }
                    OutlinedTextField(
                        password, { password = it }, label = { Text("Password") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        visualTransformation = if (showPassword)
                            androidx.compose.ui.text.input.VisualTransformation.None
                        else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    if (showPassword) "Sembunyikan password" else "Lihat password"
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
                    )
                    Button(
                        onClick = {
                            if (password.isBlank() || (mode == "login" && identifier.isBlank()) ||
                                (mode == "register" && (email.isBlank() || username.isBlank()))
                            ) {
                                toast("Lengkapi semua kolom dulu")
                                return@Button
                            }
                            busy = true
                            scope.launch {
                                if (mode == "login") {
                                    runCatching {
                                        ymTimed(YmLogCat.Route, "Login", "About",
                                            "Periksa email/username dan password, lalu coba lagi") {
                                            withContext(Dispatchers.IO) { api.login(ctx, identifier, password) }
                                        }
                                    }.onSuccess { session ->
                                        user = session.user ?: withContext(Dispatchers.IO) {
                                            runCatching { api.me(ctx) }.getOrNull()
                                        }
                                        password = ""
                                        toast("Selamat datang${user?.let { ", @${it.username}" } ?: ""}")
                                    }.onFailure { toast(it.message ?: "Login gagal") }
                                } else {
                                    runCatching {
                                        ymTimed(YmLogCat.Route, "Register", "About",
                                            "Periksa email/username belum dipakai, lalu coba lagi") {
                                            withContext(Dispatchers.IO) {
                                                api.register(email.trim(), username.trim(), password, displayName.trim())
                                            }
                                        }
                                    }.onSuccess {
                                        password = ""
                                        mode = "login"
                                        identifier = username
                                        toast("Akun dibuat. Cek email untuk verifikasi, lalu masuk.")
                                    }.onFailure { toast(it.message ?: "Register gagal") }
                                }
                                busy = false
                            }
                        },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text(if (mode == "login") "Masuk" else "Buat Akun", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun YmDebugLogScreen(onBack: () -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = YmLogCat.entries.firstOrNull { it.name == filterName }
    var search by rememberSaveable { mutableStateOf("") }
    var onlyErrors by rememberSaveable { mutableStateOf(false) }
    var allLanes by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var rawLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var rawRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(allLanes, rawRefresh, YmLog.entries.size) {
        if (allLanes) rawLines = withContext(Dispatchers.IO) {
            runCatching {
                DebugLog.exportText(ctx).substringAfter("----").lines()
                    .map { it.trim() }.filter { it.isNotBlank() }.asReversed()
            }.getOrDefault(emptyList())
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Bersihkan Debug Log?") },
            text = { Text("Semua catatan sesi ini dihapus dari layar dan file log. " +
                "Salin/bagikan dulu bila masih dibutuhkan untuk laporan.") },
            confirmButton = {
                Button(onClick = {
                    confirmClear = false
                    YmLog.clear(); DebugLog.clear(); rawLines = emptyList()
                    toast("Log dibersihkan")
                }) { Text("Bersihkan") }
            },
            dismissButton = {
                OutlinedButton(onClick = { confirmClear = false }) { Text("Batal") }
            }
        )
    }
    var lastCrash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        lastCrash = withContext(Dispatchers.IO) {
            runCatching {
                File(ctx.filesDir, "debug/ym-debug.log").takeIf { it.exists() }
                    ?.readLines()?.lastOrNull { it.contains("[CRASH]") }
            }.getOrNull()
        }
        YmLog.add(YmLogCat.Route, "Debug Log dibuka", "debug", "OK", null, "${YmLog.entries.size} catatan")
    }
    val shown = YmLog.entries.asReversed().filter { entry ->
        (filter == null || entry.cat == filter) &&
            (!onlyErrors || entry.status.startsWith("Gagal") || entry.status == "Peringatan") &&
            (search.isBlank() || entry.human().contains(search, true))
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Kembali") }
            Column(Modifier.weight(1f)) {
                Text("Debug Log", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${YmLog.entries.size} catatan · tersanitasi",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(DebugLog.exportText(ctx)))
                toast("Log tersalin (tersanitasi)")
            }) { Icon(Icons.Filled.ContentCopy, "Salin log") }
            IconButton(onClick = { shareText(ctx, DebugLog.exportText(ctx)) }) {
                Icon(Icons.Filled.Share, "Bagikan log")
            }
            IconButton(onClick = { rawRefresh++ }) {
                Icon(Icons.Filled.Refresh, "Muat ulang log")
            }
            IconButton(onClick = { confirmClear = true }) {
                Icon(Icons.Filled.Delete, "Bersihkan log")
            }
        }
        OutlinedTextField(
            search, { search = it }, placeholder = { Text("Cari tahap, preset, layer, efek, error…") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Filled.Close, "Hapus pencarian") }
            },
            singleLine = true, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(99.dp)
        )
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(!allLanes, { allLanes = false }, label = { Text("UI/Editor") })
            FilterChip(allLanes, { allLanes = true }, label = { Text("Semua lane") })
            FilterChip(filter == null, { filterName = null }, label = { Text("Semua kategori") })
            FilterChip(onlyErrors, { onlyErrors = !onlyErrors }, label = { Text("Error saja") })
            YmLogCat.entries.forEach { cat ->
                val count = YmLog.entries.count { it.cat == cat }
                FilterChip(
                    filter == cat,
                    { filterName = if (filter == cat) null else cat.name },
                    label = { Text("${cat.label} $count") }
                )
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (lastCrash != null) item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.BugReport, null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp))
                            Text("Crash terakhir", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(YmLog.sanitize(lastCrash!!)))
                                toast("Crash tersalin")
                            }) { Text("Salin") }
                        }
                        Text(lastCrash!!, fontSize = 12.sp)
                    }
                }
            }
            if (allLanes) {
                val rawShown = rawLines.filter { line ->
                    (search.isBlank() || line.contains(search, true)) &&
                        (filter == null || line.contains(filter.label, true)) &&
                        (!onlyErrors || line.contains("Gagal", true) ||
                            line.contains("Peringatan", true) || line.contains("ERROR", true) ||
                            line.contains("CRASH", true))
                }
                if (rawShown.isEmpty()) item {
                    YmEmptyState("Timeline kosong", "Lakukan aksi dulu, lalu buka lagi Debug Log.")
                }
                items(rawShown) { line ->
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Text(line, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                    }
                }
            } else if (shown.isEmpty()) item {
                YmEmptyState("Tidak ada catatan", "Ubah filter, atau lakukan aksi dulu (buka preset, import, play).")
            }
            if (!allLanes) items(shown) { entry ->
                val isError = entry.status.startsWith("Gagal")
                val isWarn = entry.status == "Peringatan"
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                entry.cat.label, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.background(
                                    when { isError -> MaterialTheme.colorScheme.error; isWarn -> Color(0xFFEF6C00); else -> YmGreen },
                                    RoundedCornerShape(99.dp)
                                ).padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(entry.atMs)),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                entry.status + (entry.durMs?.let { " · ${it}ms" } ?: ""),
                                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                color = when { isError -> MaterialTheme.colorScheme.error; isWarn -> Color(0xFFEF6C00); else -> YmGreen }
                            )
                        }
                        Text(
                            entry.stage + if (entry.subject.isNotBlank()) " — ${entry.subject}" else "",
                            fontWeight = FontWeight.SemiBold
                        )
                        if (entry.detail.isNotBlank()) Text("Detail: ${entry.detail}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (entry.cause.isNotBlank()) Text("Sebab: ${entry.cause}", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                        if (entry.next.isNotBlank()) Text("Berikutnya: ${entry.next}", fontSize = 12.sp, color = YmGreen)
                    }
                }
            }
        }
        Row(
            Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(DebugLog.exportText(ctx)))
                    toast("Log tersalin (tersanitasi)")
                },
                modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(99.dp)
            ) {
                Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Salin Log")
            }
            Button(
                onClick = { shareText(ctx, DebugLog.exportText(ctx)) },
                modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(99.dp)
            ) {
                Icon(Icons.Filled.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Bagikan Log")
            }
        }
    }
}

fun ymFormatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024f)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024f * 1024f))
    else -> "%.2f GB".format(bytes / (1024f * 1024f * 1024f))
}

fun formatMs(ms: Long): String {
    val safe = ms.coerceAtLeast(0)
    val s = safe / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { YmLog.error(YmLogCat.Ui, "Buka tautan", "browser", it, "Salin tautan dari About lalu buka manual") }
}

fun shareText(ctx: Context, text: String) {
    if (text.isBlank()) return
    runCatching {
        ctx.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }, "Bagikan"
            )
        )
    }.onFailure { YmLog.error(YmLogCat.Ui, "Bagikan teks", "share sheet", it, "Salin manual lalu tempel ke aplikasi tujuan") }
}

suspend fun importFeedItem(ctx: Context, api: Api, db: AppDb, item: FeedItem): PresetEntity =
    saveResolved(ctx, api, db, withContext(Dispatchers.IO) { api.use(item) }, item.title, item.creator, item.thumb, item.presetLink, item.tiktokUrl)

suspend fun importFromLink(ctx: Context, api: Api, db: AppDb, link: String): PresetEntity =
    saveResolved(ctx, api, db, withContext(Dispatchers.IO) { api.resolve(link) }, "", "", "", link, if (link.contains("tiktok")) link else "")

suspend fun saveResolved(
    ctx: Context, api: Api, db: AppDb, j: JSONObject, title: String, creator: String,
    thumb: String, presetLink: String, tiktokUrl: String
): PresetEntity {
    val xml = j.optString("xml")
    if (xml.isBlank()) throw IllegalStateException(j.optString("error", "XML preset kosong"))
    val parseStart = System.currentTimeMillis()
    val scene = withContext(Dispatchers.Default) { PresetParser.parse(xml) }
    YmLog.add(YmLogCat.Parser, "Parse XML hasil import", scene.title, "OK",
        System.currentTimeMillis() - parseStart, "${scene.layers.size} layer, ${scene.warnings.size} peringatan")
    val id = UUID.randomUUID().toString()
    val dir = File(ctx.filesDir, "presets/$id").apply { mkdirs() }
    val xmlFile = File(dir, "scene.xml"); xmlFile.writeText(xml)
    val mediaDir = File(dir, "media").apply { mkdirs() }
    val media = j.optJSONObject("media")
    if (media != null) withContext(Dispatchers.IO) {
        var ok = 0; var failed = 0
        val usedNames = mutableSetOf<String>()
        media.keys().forEach { key ->
            val path = media.optString(key)
            if (path.isNotBlank()) {
                var fileName = File(key).name.ifBlank { key.hashCode().toString() }
                if (!usedNames.add(fileName.lowercase())) {
                    // Dua media bernama sama dari folder berbeda tidak boleh
                    // saling menimpa; beri akhiran hash kunci asalnya.
                    val dot = fileName.lastIndexOf('.')
                    fileName = if (dot > 0) fileName.substring(0, dot) +
                        "-" + key.hashCode().toUInt().toString(16) + fileName.substring(dot)
                    else fileName + "-" + key.hashCode().toUInt().toString(16)
                    usedNames += fileName.lowercase()
                }
                val saved = api.download(path, File(mediaDir, fileName))
                if (saved) ok++ else failed++
            }
        }
        YmLog.add(YmLogCat.Media, "Unduh media preset", scene.title,
            if (failed == 0) "OK" else "Peringatan", null, "$ok berhasil, $failed gagal",
            if (failed == 0) "" else "Sebagian media tidak terunduh",
            if (failed == 0) "" else "Import ulang saat koneksi stabil; layer tanpa media tampil polos")
    }
    val entity = PresetEntity(
        id, title.ifBlank { scene.title }, creator, thumb, xmlFile.absolutePath, mediaDir.absolutePath,
        j.optString("presetLink").ifBlank { presetLink }, tiktokUrl, scene.layers.size, scene.totalMs,
        false, System.currentTimeMillis()
    )
    val existing = Library.findExisting(
        db, entity.presetLink, entity.tiktokUrl)
    val saved = try {
        Library.insertPreserving(db, entity)
    } catch (e: Exception) {
        dir.deleteRecursively()
        throw e
    }
    if (existing != null) {
        val oldDir = File(existing.xmlPath).parentFile
        if (oldDir != null && oldDir.absolutePath != dir.absolutePath) {
            withContext(Dispatchers.IO) { oldDir.deleteRecursively() }
        }
    }
    YmLog.add(YmLogCat.Import, "Preset tersimpan", saved.title, "OK", null, "${saved.layerCount} layer")
    return saved
}

suspend fun importFile(ctx: Context, db: AppDb, uri: Uri): PresetEntity = withContext(Dispatchers.IO) {
    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "preset"
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
            if (out.size() > 64 * 1024 * 1024)
                throw IllegalStateException("File terlalu besar (maks 64MB)")
        }
        out.toByteArray()
    } ?: throw IllegalStateException("File tidak bisa dibaca")
    val id = UUID.randomUUID().toString()
    val dir = File(ctx.filesDir, "presets/$id").apply { mkdirs() }
    val mediaDir = File(dir, "media").apply { mkdirs() }
    var xml: String? = null
    var mediaCount = 0
    if (name.endsWith(".zip", true) || name.endsWith(".alightmotion", true) ||
        bytes.take(2).toByteArray().contentEquals(byteArrayOf(0x50, 0x4B))
    ) {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry; var count = 0
            while (entry != null && count < 1000) {
                count++
                val safe = File(entry.name).name
                if (!entry.isDirectory && safe.isNotBlank()) {
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var truncated = false
                    while (true) {
                        val n = zip.read(buf); if (n <= 0) break
                        out.write(buf, 0, n)
                        if (out.size() > 32 * 1024 * 1024) { truncated = true; break }
                    }
                    if (truncated) {
                        // Entry raksasa tidak ditulis terpotong diam-diam.
                        YmLog.add(YmLogCat.Import, "Entry ZIP terlalu besar dilewati", safe,
                            "Peringatan", null, "di atas 32MB",
                            "Entry melebihi batas aman import",
                            "Preset tetap diimport tanpa file ini")
                    } else {
                        val data = out.toByteArray()
                        if (safe.endsWith(".xml", true) &&
                            (xml == null || safe.contains("scene", true) || safe.contains("project", true))
                        ) xml = data.toString(Charsets.UTF_8)
                        else {
                            var dest = File(mediaDir, safe)
                            if (dest.exists()) {
                                val dot = safe.lastIndexOf('.')
                                val renamed = if (dot > 0) safe.substring(0, dot) +
                                    "-" + entry.name.hashCode().toUInt().toString(16) + safe.substring(dot)
                                else safe + "-" + entry.name.hashCode().toUInt().toString(16)
                                dest = File(mediaDir, renamed)
                            }
                            dest.writeBytes(data); mediaCount++
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
    } else xml = bytes.toString(Charsets.UTF_8)
    val sceneXml = xml ?: run {
        dir.deleteRecursively()
        throw IllegalStateException("XML preset tidak ditemukan di file")
    }
    val parseStart = System.currentTimeMillis()
    val scene = PresetParser.parse(sceneXml)
    YmLog.add(YmLogCat.Parser, "Parse XML file", scene.title, "OK",
        System.currentTimeMillis() - parseStart,
        "${scene.layers.size} layer, $mediaCount file media, ${scene.warnings.size} peringatan")
    val xmlFile = File(dir, "scene.xml"); xmlFile.writeText(sceneXml)
    val entity = PresetEntity(
        id, scene.title.ifBlank { name }, "", "", xmlFile.absolutePath, mediaDir.absolutePath,
        "", "", scene.layers.size, scene.totalMs, false, System.currentTimeMillis()
    )
    try {
        Library.insertPreserving(db, entity)
    } catch (e: Exception) {
        dir.deleteRecursively()
        throw e
    }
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
