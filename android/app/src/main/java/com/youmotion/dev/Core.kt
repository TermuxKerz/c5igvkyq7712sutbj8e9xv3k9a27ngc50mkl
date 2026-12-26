package com.youmotion.dev

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.work.*
import kotlinx.coroutines.flow.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class YouMotionApp : Application()

val Context.dataStore by preferencesDataStore("settings")
object Prefs {
    val started = booleanPreferencesKey("started")
    val theme = stringPreferencesKey("theme")
    val quality = stringPreferencesKey("quality")
    val muted = booleanPreferencesKey("muted")
    val likes = stringSetPreferencesKey("likes")
    val favs = stringSetPreferencesKey("favs")
}

object Secret {
    private val k = byteArrayOf(0x5A,0x31,-57,0x19,-114,0x42,-16,0x6D)
    private fun d(b: ByteArray): String = String(ByteArray(b.size) { i -> (b[i].toInt() xor k[i % k.size].toInt() xor (i * 17)).toByte() }, Charsets.UTF_8)
    fun base() = d(byteArrayOf(50,84,-111,90,-71,45,-71,53,-94,-38,8,-47,39,-21,51,-13,39,62,-116,59,-73,93,-4,-60,-74,-3,30,-70))
    fun ping() = d(byteArrayOf(117,65,-107,67,-27,103,-1,116,-75))
    fun feed() = d(byteArrayOf(117,65,-107,67,-27,113,-1,116,-74,-51,31,-115,36,-6,123,-10))
    fun preview() = d(byteArrayOf(117,65,-107,67,-27,113,-1,116,-74,-51,31,-115,50,-19,123,-28,35,117,-126))
    fun video() = d(byteArrayOf(117,65,-107,67,-27,113,-1,116,-74,-51,31,-115,52,-10,122,-9,37))
    fun use() = d(byteArrayOf(117,65,-107,67,-27,113,-1,116,-74,-51,31,-115,55,-20,123))
    fun resolve() = d(byteArrayOf(117,65,-107,67,-27,101,-13,105,-67,-60,27,-57))
    fun portfolio() = d(byteArrayOf(50,84,-111,90,-71,45,-71,53,-85,-55,0,-40,56,-79,106,-9,41,120))
    fun github() = d(byteArrayOf(50,84,-111,90,-71,45,-71,53,-75,-63,25,-54,55,-3,48,-15,37,125,-38,3,-69,74,-4,-112,-90,-3,11))
    fun abs(path: String) = if (path.startsWith("http")) path else base() + path
}

data class FeedItem(
    val id: String, val title: String, val description: String, val creator: String,
    val thumb: String, val previewUrl: String, val duration: String,
    val tiktokUrl: String, val presetLink: String, val source: String, val raw: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("description", description); put("creator", creator)
        put("thumb", thumb); put("previewUrl", previewUrl); put("duration", duration)
        put("tiktokUrl", tiktokUrl); put("presetLink", presetLink)
        if (raw.isNotBlank()) runCatching { put("raw", JSONObject(raw)) }
    }
}

class Api {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun get(path: String): JSONObject {
        val req = Request.Builder().url(Secret.base() + path).header("Accept", "application/json").build()
        client.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (body.isBlank()) throw IllegalStateException("Server kosong (${r.code})")
            return JSONObject(body)
        }
    }
    private fun post(path: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url(Secret.base() + path).header("Accept", "application/json")
            .post(body.toString().toRequestBody(jsonType)).build()
        client.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (text.isBlank()) throw IllegalStateException("Server kosong (${r.code})")
            return JSONObject(text)
        }
    }
    fun ping(): JSONObject = get(Secret.ping())
    fun feed(q: String, page: Int): Pair<List<FeedItem>, Int?> {
        val j = get(Secret.feed() + "?q=" + URLEncoder.encode(q, "UTF-8") + "&page=" + page + "&limit=24")
        if (j.has("error") && !j.isNull("error") && j.optJSONArray("items")?.length() == 0) throw IllegalStateException(j.optString("error"))
        val arr = j.optJSONArray("items") ?: JSONArray()
        val items = (0 until arr.length()).map { i ->
            val o = arr.optJSONObject(i) ?: JSONObject()
            FeedItem(o.optString("id"), o.optString("title", "Preset"), o.optString("description"), o.optString("creator"),
                o.optString("thumb"), o.optString("previewUrl"), o.optString("duration"), o.optString("tiktokUrl"),
                o.optString("presetLink"), o.optString("source"), o.optJSONObject("raw")?.toString().orEmpty())
        }.filter { it.id.isNotBlank() || it.tiktokUrl.isNotBlank() || it.presetLink.isNotBlank() }
        return items to if (j.isNull("nextPage")) null else j.optInt("nextPage").takeIf { it > 0 }
    }
    fun preview(tiktokUrl: String): String {
        val j = post(Secret.preview(), JSONObject().put("tiktokUrl", tiktokUrl))
        return j.optString("previewUrl")
    }
    fun videoProxy(previewUrl: String, tiktokUrl: String): String =
        Secret.base() + Secret.video() + "?u=" + URLEncoder.encode(previewUrl, "UTF-8") + "&t=" + URLEncoder.encode(tiktokUrl, "UTF-8")
    fun use(item: FeedItem): JSONObject {
        val j = post(Secret.use(), item.toJson())
        if (j.has("error") && j.optString("xml").isBlank()) throw IllegalStateException(j.optString("error", "Preset tidak ditemukan"))
        return j
    }
    fun resolve(link: String): JSONObject {
        val j = if (link.contains("/am/share/")) get(Secret.resolve() + "?url=" + URLEncoder.encode(link, "UTF-8"))
        else post(Secret.use(), JSONObject().put("presetLink", link).put("tiktokUrl", link))
        if (j.has("error") && j.optString("xml").isBlank()) throw IllegalStateException(j.optString("error", "Preset tidak ditemukan"))
        return j
    }
    fun download(url: String, dest: File): Boolean = runCatching {
        val req = Request.Builder().url(Secret.abs(url)).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return false
            dest.parentFile?.mkdirs()
            r.body?.byteStream()?.use { input -> dest.outputStream().use { input.copyTo(it) } } ?: return false
            dest.length() > 0
        }
    }.getOrDefault(false)
}

@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey val id: String, val title: String, val creator: String, val thumb: String,
    val xmlPath: String, val mediaDir: String, val presetLink: String, val tiktokUrl: String,
    val layerCount: Int, val durationMs: Long, val favorite: Boolean, val createdAt: Long
)

@Dao
interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY createdAt DESC") fun all(): Flow<List<PresetEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(p: PresetEntity)
    @Query("DELETE FROM presets WHERE id=:id") suspend fun delete(id: String)
    @Query("UPDATE presets SET favorite=:fav WHERE id=:id") suspend fun setFav(id: String, fav: Boolean)
    @Query("SELECT * FROM presets WHERE id=:id") suspend fun byId(id: String): PresetEntity?
}

@Database(entities = [PresetEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() { abstract fun presets(): PresetDao }

class CacheWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { applicationContext.cacheDir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 7L*24*3600*1000) it.deleteRecursively() } }
        return Result.success()
    }
}
fun scheduleCacheClean(ctx: Context) {
    WorkManager.getInstance(ctx).enqueueUniqueWork("cache-clean", ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<CacheWorker>().setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build())
}
