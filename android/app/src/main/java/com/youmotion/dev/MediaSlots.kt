package com.youmotion.dev

import java.io.File

/*
 * MediaSlots — daftar slot ganti foto/video utama preset.
 *
 * Perbaikan dari pengumpulan slot lama di UI:
 *  - Rekursif masuk embedScene (media di dalam grup/mask dulu tidak
 *    pernah muncul sebagai slot, jadi tidak bisa diganti).
 *  - Layer ber-src sama digabung satu slot (Foto 1 dipakai banyak layer
 *    = satu unit ganti, sesuai perilaku web), layerIds membawa semuanya.
 *  - Jenis slot dari ekstensi file media terpetakan, bukan hanya tag:
 *    shape fillType=media berisi .mp4 adalah Video, bukan Foto.
 *  - Layer teks/drawing ber-isi media ikut terhitung; layer media tanpa
 *    src tidak dibuatkan slot palsu.
 */

data class MediaSlotInfo(
    /** Kunci stabil slot: src media (atau id layer bila src kosong unik). */
    val key: String,
    /** "Foto 1", "Video 1", ... urutan kemunculan pertama. */
    val label: String,
    val kind: MediaKind,
    val src: String,
    /** Semua layer yang memakai media ini (termasuk nested). */
    val layerIds: List<String>,
    /** Nama file paket bila terpetakan dari <media uri filename>. */
    val packageFileName: String?
)

object MediaSlots {

    fun collect(scene: Scene): List<MediaSlotInfo> {
        val order = mutableListOf<String>()
        val byKey = LinkedHashMap<String, MutableList<Layer>>()
        val kindByKey = HashMap<String, MediaKind>()
        val fileByKey = HashMap<String, String?>()

        fun kindOf(layer: Layer, media: Map<String, String>): MediaKind {
            if (layer.tag == "video") return MediaKind.VIDEO
            val fileName = media[layer.src]
            val byFile = fileName?.let { MediaMath.detectKind(it) }
            if (byFile != null && byFile != MediaKind.UNKNOWN) return byFile
            val bySrc = MediaMath.detectKind(layer.src)
            if (bySrc != MediaKind.UNKNOWN) return bySrc
            val byLabel = MediaMath.detectKind(layer.label)
            if (byLabel != MediaKind.UNKNOWN) return byLabel
            return MediaKind.IMAGE
        }

        fun walk(sc: Scene, inherited: Map<String, String>) {
            val media = inherited + sc.media
            for (layer in sc.layers) {
                val isMedia = layer.fillType == "media" ||
                    layer.tag == "image" || layer.tag == "video"
                if (isMedia && layer.src.isNotBlank() && layer.tag != "audio") {
                    val key = layer.src
                    if (!byKey.containsKey(key)) {
                        order += key
                        byKey[key] = mutableListOf()
                        kindByKey[key] = kindOf(layer, media)
                        fileByKey[key] = media[layer.src]?.let { File(it).name }
                    }
                    byKey[key]!!.add(layer)
                }
                layer.nested?.let { walk(it, media) }
            }
        }
        walk(scene, emptyMap())

        var foto = 0
        var video = 0
        return order.map { key ->
            val kind = kindByKey[key] ?: MediaKind.IMAGE
            val label = if (kind == MediaKind.VIDEO) "Video ${++video}" else "Foto ${++foto}"
            MediaSlotInfo(
                key = key,
                label = label,
                kind = kind,
                src = key,
                layerIds = byKey[key]!!.map { it.id }.filter { it.isNotBlank() }.distinct(),
                packageFileName = fileByKey[key]
            )
        }
    }

    /** Layer media yang file paketnya tidak ada: untuk peringatan jujur UI. */
    fun missingSlots(scene: Scene, mediaDir: File?, engine: MediaEngine): List<MediaSlotInfo> =
        collect(scene).filter { engine.resolveFile(it.src, mediaDir, scene.media) == null }
}
