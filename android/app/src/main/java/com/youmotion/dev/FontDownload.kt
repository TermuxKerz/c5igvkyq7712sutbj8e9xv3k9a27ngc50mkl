package com.youmotion.dev

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/*
 * FontDownload — jalur unduh font preset yang lawful.
 *
 * Aturan:
 *  - googlefonts?... : unduh dari Google Fonts resmi (css2 API ->
 *    fonts.gstatic.com). Font di Google Fonts berlisensi terbuka
 *    (OFL/Apache), jadi unduh otomatis sah.
 *  - imported?... yang namanya keluarga terbuka yang dikenal
 *    (Poppins, Montserrat, dst — lihat OPEN_FAMILIES): dicoba lewat
 *    Google Fonts juga, karena keluarga itu memang diterbitkan terbuka.
 *  - imported lain / komersial yang dikenal (Coolvetica, Helvetica,
 *    BGSPRST, dst): TIDAK diunduh dari situs acak. Hasilnya
 *    ManualRequired — user import file font-nya sendiri / beli di
 *    sumber resmi. Jujur, bukan scrape diam-diam.
 *  - Hanya https ke host Google Fonts; redirect ke host lain ditolak.
 *    Ukuran dibatasi, magic bytes sfnt divalidasi (Android Typeface
 *    tidak bisa membaca woff/woff2, jadi CSS diminta format truetype).
 */

enum class FontLicenseClass {
    /** googlefonts spec: aman unduh otomatis dari Google Fonts. */
    GOOGLE_OPEN,
    /** imported, tapi keluarga terbuka yang dikenal: boleh via Google Fonts. */
    IMPORTED_OPEN_KNOWN,
    /** Komersial yang dikenal: manual saja, jangan unduh otomatis. */
    COMMERCIAL_MANUAL,
    /** imported tidak dikenal: manual (lisensi tidak bisa dipastikan). */
    IMPORTED_UNKNOWN_MANUAL
}

object FontLicense {

    /**
     * Keluarga terbuka yang sering muncul sebagai imported di preset dan
     * memang ada di Google Fonts. Nama ternormalisasi (huruf kecil, tanpa
     * spasi/tanda hubung). Daftar sengaja konservatif: ragu = manual.
     */
    private val openFamilies = mapOf(
        "poppins" to "Poppins", "montserrat" to "Montserrat", "roboto" to "Roboto",
        "robotocondensed" to "Roboto Condensed", "robotomono" to "Roboto Mono",
        "opensans" to "Open Sans", "lato" to "Lato", "inter" to "Inter",
        "oswald" to "Oswald", "raleway" to "Raleway", "nunito" to "Nunito",
        "archivo" to "Archivo", "archivoblack" to "Archivo Black",
        "anton" to "Anton", "bebasneue" to "Bebas Neue", "fjallaone" to "Fjalla One",
        "playfairdisplay" to "Playfair Display", "merriweather" to "Merriweather",
        "lora" to "Lora", "ptsans" to "PT Sans", "ptserif" to "PT Serif",
        "sourcesanspro" to "Source Sans 3", "sourcesans3" to "Source Sans 3",
        "ubuntu" to "Ubuntu", "firasans" to "Fira Sans", "arimo" to "Arimo",
        "notosans" to "Noto Sans", "workssans" to "Work Sans", "worksans" to "Work Sans",
        "manrope" to "Manrope", "plusjakartasans" to "Plus Jakarta Sans",
        "lemonmilk" to null, // bukan Google Fonts; lisensi beda-beda -> manual
        "sniglet" to "Sniglet", "handlee" to "Handlee", "righteous" to "Righteous",
        "permanentmarker" to "Permanent Marker", "patrickhand" to "Patrick Hand",
        "sacramento" to "Sacramento", "leckerlione" to "Leckerli One",
        "modak" to "Modak", "luckiestguy" to "Luckiest Guy",
        "sedgwickavedisplay" to "Sedgwick Ave Display"
    )

    /** Nama yang dikenal komersial/berbayar di korpus preset. */
    private val commercialStems = setOf(
        "coolvetica", "helvetica", "helveticaneue", "helveticarounded",
        "bgsprst", "proximanova", "gotham", "avenir", "futura",
        "bebas" // Bebas (asli) komersial; "Bebas Neue" terbuka, ditangani di atas
    )

    private val styleSuffixes = listOf(
        "extrabolditalic", "semibolditalic", "bolditalic", "extralightitalic",
        "lightitalic", "mediumitalic", "blackitalic", "thinitalic", "italic",
        "oblique", "extrabold", "ultrabold", "semibold", "demibold", "bold",
        "extralight", "ultralight", "light", "medium", "regular", "normal",
        "black", "heavy", "thin", "hairline", "book", "rg", "bd", "lt", "md"
    )

    /** "Poppins-Bold.ttf" -> "poppins"; "Coolvetica Rg" -> "coolvetica". */
    fun familyStem(name: String): String {
        var s = name.substringBeforeLast('.').lowercase()
            .replace(Regex("[^a-z0-9]"), "")
        // Buang sufiks gaya berulang: "montserratblackitalic" -> "montserrat".
        var changed = true
        while (changed) {
            changed = false
            for (suffix in styleSuffixes) {
                if (s.length > suffix.length && s.endsWith(suffix)) {
                    s = s.dropLast(suffix.length); changed = true; break
                }
            }
            // Sufiks angka weight: "roboto900" -> "roboto".
            val num = Regex("([1-9]00)$").find(s)
            if (num != null && s.length > num.value.length) {
                s = s.dropLast(num.value.length); changed = true
            }
        }
        return s
    }

    fun classify(ref: FontRef): FontLicenseClass {
        if (ref.kind == FontKind.GOOGLE) return FontLicenseClass.GOOGLE_OPEN
        val stem = familyStem(ref.name)
        if (stem in commercialStems || commercialStems.any { stem.startsWith(it) && it.length >= 6 })
            return FontLicenseClass.COMMERCIAL_MANUAL
        if (openFamilies[stem] != null) return FontLicenseClass.IMPORTED_OPEN_KNOWN
        return FontLicenseClass.IMPORTED_UNKNOWN_MANUAL
    }

    /** Nama keluarga Google Fonts untuk ref ini, null bila tidak boleh otomatis. */
    fun googleFamily(ref: FontRef): String? = when (classify(ref)) {
        FontLicenseClass.GOOGLE_OPEN -> ref.name.trim().ifBlank { null }
        FontLicenseClass.IMPORTED_OPEN_KNOWN -> openFamilies[familyStem(ref.name)]
        else -> null
    }

    fun manualReason(ref: FontRef): String = when (classify(ref)) {
        FontLicenseClass.COMMERCIAL_MANUAL ->
            "Font '${ref.name}' komersial: tidak diunduh otomatis. " +
                "Beli/unduh dari sumber resmi lalu import file font-nya."
        FontLicenseClass.IMPORTED_UNKNOWN_MANUAL ->
            "Font '${ref.name}' tidak ada di paket dan lisensinya tidak bisa " +
                "dipastikan terbuka: import file font-nya manual."
        else -> ""
    }
}

/** Hasil percobaan unduh: varian persis, varian dekat, atau manual. */
sealed class FontDownloadOutcome {
    data class Downloaded(val exactVariant: Boolean, val note: String?) : FontDownloadOutcome()
    data class ManualRequired(val reason: String) : FontDownloadOutcome()
    data class Failed(val reason: String) : FontDownloadOutcome()
}

object GoogleFontsCss {
    /** Keluarga display single-weight: hanya 400, jangan probe weight lain. */
    private val single400 = setOf(
        "anton", "fjalla one", "handlee", "leckerli one", "luckiest guy",
        "modak", "patrick hand sc", "permanent marker", "righteous",
        "sacramento", "sedgwick ave display", "archivo black", "bebas neue"
    )

    /** Kandidat varian: yang diminta dulu, lalu 400 normal (jujur tidak persis). */
    fun candidates(ref: FontRef): List<Pair<Boolean, Int>> {
        val family = FontLicense.googleFamily(ref)?.lowercase()
        if (family != null && family in single400) return listOf(false to 400)
        val w = snapWeight(ref.weight)
        val first = ref.italic to w
        val fallback = false to 400
        return if (first == fallback) listOf(first) else listOf(first, fallback)
    }

    fun snapWeight(weight: Int): Int =
        ((weight.coerceIn(100, 900) + 50) / 100 * 100).coerceIn(100, 900)

    fun cssUrl(family: String, italic: Boolean, weight: Int): String {
        val fam = URLEncoder.encode(family.trim(), "UTF-8").replace("+", "%20")
            .replace("%20", "+")
        val axis = if (italic) "ital,wght@1,$weight" else "wght@$weight"
        return "https://fonts.googleapis.com/css2?family=$fam:$axis&display=swap"
    }

    data class Face(val url: String, val unicodeRange: String?)

    /** Parse blok @font-face; hanya URL https fonts.gstatic.com yang diterima. */
    fun parseFaces(css: String): List<Face> {
        val out = mutableListOf<Face>()
        for (block in Regex("@font-face\\s*\\{[^}]+}").findAll(css)) {
            val src = Regex("src:\\s*url\\(([^)]+)\\)").find(block.value) ?: continue
            val url = src.groupValues[1].trim().trim('"', '\'')
            if (!isAllowedFontUrl(url)) continue
            val range = Regex("unicode-range:\\s*([^;]+);").find(block.value)
                ?.groupValues?.get(1)?.trim()
            out += Face(url, range)
        }
        return out
    }

    fun isAllowedFontUrl(url: String): Boolean {
        val u = runCatching { URL(url) }.getOrNull() ?: return false
        return u.protocol == "https" && u.host == "fonts.gstatic.com"
    }

    fun isAllowedCssUrl(url: String): Boolean {
        val u = runCatching { URL(url) }.getOrNull() ?: return false
        return u.protocol == "https" && u.host == "fonts.googleapis.com"
    }

    /**
     * Pilih face subset latin (U+0000-00FF) bila ada; tanpa unicode-range
     * berarti font utuh. Subset lain (cyrillic/greek) tidak dipilih selama
     * latin tersedia — teks Indonesia/Inggris cukup latin.
     */
    fun pickFace(faces: List<Face>): Face? {
        if (faces.isEmpty()) return null
        return faces.firstOrNull { it.unicodeRange == null }
            ?: faces.firstOrNull { it.unicodeRange!!.contains("U+0000-00FF", ignoreCase = true) }
            ?: faces.first()
    }

    /** Magic sfnt: TTF 0x00010000, OTF 'OTTO', 'true', TTC 'ttcf'. woff ditolak. */
    fun isSfnt(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        if (magic == "OTTO" || magic == "true" || magic == "ttcf" || magic == "typ1") return true
        return bytes[0].toInt() == 0 && bytes[1].toInt() == 1 &&
            bytes[2].toInt() == 0 && bytes[3].toInt() == 0
    }
}

/**
 * Pengunduh Google Fonts. BLOKIR (jaringan) — panggil dari thread latar.
 * Mengembalikan outcome; file hanya ditulis utuh ke dest bila valid.
 */
class GoogleFontDownloader(
    private val timeoutMs: Int = 10_000,
    private val maxBytes: Int = 8 * 1024 * 1024
) : FontDownloader {

    /** Kontrak lama FontDownloader: true hanya bila file utuh terunduh. */
    override fun download(ref: FontRef, dest: File): Boolean =
        downloadDetailed(ref, dest) is FontDownloadOutcome.Downloaded

    fun downloadDetailed(ref: FontRef, dest: File): FontDownloadOutcome {
        val family = FontLicense.googleFamily(ref)
            ?: return FontDownloadOutcome.ManualRequired(FontLicense.manualReason(ref))
        var lastError = "tidak ada varian yang bisa diunduh"
        for ((index, candidate) in GoogleFontsCss.candidates(ref).withIndex()) {
            val (italic, weight) = candidate
            try {
                val css = fetchText(GoogleFontsCss.cssUrl(family, italic, weight))
                if (css == null) { lastError = "CSS Google Fonts kosong/gagal"; continue }
                val face = GoogleFontsCss.pickFace(GoogleFontsCss.parseFaces(css))
                if (face == null) { lastError = "varian $weight${if (italic) " italic" else ""} tidak tersedia"; continue }
                val bytes = fetchBytes(face.url)
                if (bytes == null) { lastError = "file font gagal diunduh"; continue }
                if (!GoogleFontsCss.isSfnt(bytes)) {
                    lastError = "file font bukan TTF/OTF yang bisa dibaca Android"
                    continue
                }
                dest.parentFile?.mkdirs()
                dest.writeBytes(bytes)
                val exact = index == 0
                return FontDownloadOutcome.Downloaded(
                    exactVariant = exact,
                    note = if (exact) null else
                        "Varian ${ref.weight}${if (ref.italic) " italic" else ""} tidak ada di Google Fonts; dipakai 400 normal"
                )
            } catch (e: Exception) {
                // Timeout/offline bukan bukti varian tidak ada: berhenti, jujur.
                return FontDownloadOutcome.Failed(
                    "Unduh font '$family' gagal (${e.javaClass.simpleName}); periksa koneksi"
                )
            }
        }
        return FontDownloadOutcome.Failed("Font '$family': $lastError")
    }

    private fun open(url: String, accept: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.instanceFollowRedirects = false // redirect ke host lain tidak diikuti diam-diam
        conn.setRequestProperty("Accept", accept)
        // UA lama -> Google Fonts menjawab format truetype (bukan woff2).
        // Android Typeface tidak bisa membaca woff/woff2.
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/534.30")
        return conn
    }

    private fun fetchText(url: String): String? {
        if (!GoogleFontsCss.isAllowedCssUrl(url)) return null
        val conn = open(url, "text/css")
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                .takeIf { it.isNotBlank() }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchBytes(url: String): ByteArray? {
        if (!GoogleFontsCss.isAllowedFontUrl(url)) return null
        val conn = open(url, "font/ttf,font/otf,*/*")
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val declared = conn.contentLengthLong
            if (declared > maxBytes) return null
            val bytes = conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            return bytes.takeIf { it.isNotEmpty() }
        } finally {
            conn.disconnect()
        }
    }
}
