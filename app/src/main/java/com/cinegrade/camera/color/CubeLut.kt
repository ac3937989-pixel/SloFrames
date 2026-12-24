package com.cinegrade.camera.color

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.roundToInt

data class CubeLut3D(
    val id: String,
    val name: String,
    val size: Int,
    val domainMin: Vec3,
    val domainMax: Vec3,
    /** Packed RGB floats in .cube order (R fastest, then G, then B): length = size * size * size * 3 */
    val data: FloatArray,
    val bestFor: String = "Imported 3D LUT"
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CubeLut3D) return false
        return id == other.id && size == other.size
    }

    override fun hashCode(): Int = id.hashCode() * 31 + size
}

object CubeLutParser {

    fun parse(inputStream: InputStream, id: String, fallbackName: String): CubeLut3D {
        val reader = BufferedReader(InputStreamReader(inputStream))
        var title = fallbackName
        var size = 0
        var minVec = Vec3(0f, 0f, 0f)
        var maxVec = Vec3(1f, 1f, 1f)
        val values = ArrayList<Float>(33 * 33 * 33 * 3)

        reader.forEachLine { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine

            when {
                line.startsWith("TITLE", ignoreCase = true) -> {
                    val parsed = line.substringAfter(' ').trim().trim('"')
                    if (parsed.isNotEmpty()) title = parsed
                }
                line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                    size = line.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: 0
                }
                line.startsWith("DOMAIN_MIN", ignoreCase = true) -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 4) {
                        minVec = Vec3(
                            parts[1].toFloatOrNull() ?: 0f,
                            parts[2].toFloatOrNull() ?: 0f,
                            parts[3].toFloatOrNull() ?: 0f
                        )
                    }
                }
                line.startsWith("DOMAIN_MAX", ignoreCase = true) -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 4) {
                        maxVec = Vec3(
                            parts[1].toFloatOrNull() ?: 1f,
                            parts[2].toFloatOrNull() ?: 1f,
                            parts[3].toFloatOrNull() ?: 1f
                        )
                    }
                }
                line.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
                    throw IllegalArgumentException("1D .cube LUTs are not supported; please import a 3D .cube LUT.")
                }
                else -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 3) {
                        val r = parts[0].toFloatOrNull()
                        val g = parts[1].toFloatOrNull()
                        val b = parts[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            values.add(r.coerceIn(0f, 1f))
                            values.add(g.coerceIn(0f, 1f))
                            values.add(b.coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }

        val expectedCount = size * size * size * 3
        if (size < 2 || values.size < expectedCount) {
            throw IllegalArgumentException("Invalid .cube file (expected $expectedCount values for size $size, got ${values.size}).")
        }

        val arr = FloatArray(expectedCount) { idx -> values[idx] }
        return CubeLut3D(
            id = id,
            name = title.take(20),
            size = size,
            domainMin = minVec,
            domainMax = maxVec,
            data = arr
        )
    }

    /**
     * Converts a 3D LUT into a packed RGBA byte array of dimensions (size * size) x size
     * for OpenGL ES 2.0 2D texture sampling.
     */
    fun toRgba2DTileBytes(lut: CubeLut3D): ByteArray {
        val n = lut.size
        val texW = n * n
        val out = ByteArray(texW * n * 4)
        for (g in 0 until n) {
            for (b in 0 until n) {
                for (r in 0 until n) {
                    val srcIdx = ((b * n + g) * n + r) * 3
                    val dstX = b * n + r
                    val dstIdx = (g * texW + dstX) * 4
                    out[dstIdx] = (lut.data[srcIdx] * 255f).roundToInt().coerceIn(0, 255).toByte()
                    out[dstIdx + 1] = (lut.data[srcIdx + 1] * 255f).roundToInt().coerceIn(0, 255).toByte()
                    out[dstIdx + 2] = (lut.data[srcIdx + 2] * 255f).roundToInt().coerceIn(0, 255).toByte()
                    out[dstIdx + 3] = 255.toByte()
                }
            }
        }
        return out
    }
}

object LutRepository {

    private const val DIR_NAME = "imported_luts"

    fun loadSavedLuts(context: Context): List<CubeLut3D> {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.exists()) return emptyList()
        val seenKeys = HashSet<String>()
        return dir.listFiles { f -> f.extension.equals("cube", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.mapNotNull { file ->
                runCatching {
                    file.inputStream().use { stream ->
                        CubeLutParser.parse(
                            inputStream = stream,
                            id = "cube_${file.nameWithoutExtension}",
                            fallbackName = file.nameWithoutExtension
                        )
                    }
                }.getOrNull()
            }
            ?.filter { lut -> seenKeys.add(normalizeKey(lut.name)) }
            ?: emptyList()
    }

    fun normalizeKey(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]"), "")

    fun importCubeFromUri(context: Context, uri: Uri): CubeLut3D {
        val displayName = resolveFileName(context, uri)
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
            .trim()
            .ifEmpty { "Custom LUT" }

        val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
        val safeFileName = "${displayName}_${System.currentTimeMillis() % 10000}.cube"
        val destFile = File(dir, safeFileName)

        context.contentResolver.openInputStream(uri)?.use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Could not open selected file.")

        return runCatching {
            destFile.inputStream().use { stream ->
                CubeLutParser.parse(
                    inputStream = stream,
                    id = "cube_${destFile.nameWithoutExtension}",
                    fallbackName = displayName
                )
            }
        }.getOrElse { err ->
            destFile.delete()
            throw err
        }
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx) ?: "Custom.cube"
                }
            }
        return uri.lastPathSegment ?: "Custom.cube"
    }

    fun downloadCubeFromUrl(context: Context, entryId: String, name: String, rawUrl: String): CubeLut3D {
        val cleanName = name
            .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
            .trim()
            .ifEmpty { "Film LUT" }
        val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
        val destFile = File(dir, "${entryId}.cube")

        val url = java.net.URL(rawUrl)
        val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "CineGradeCamera")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Download failed (HTTP ${conn.responseCode})")
            }
            conn.inputStream.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        } catch (t: Throwable) {
            destFile.delete()
            throw t
        } finally {
            conn.disconnect()
        }

        return runCatching {
            destFile.inputStream().use { stream ->
                CubeLutParser.parse(
                    inputStream = stream,
                    id = "cube_$entryId",
                    fallbackName = cleanName
                ).copy(name = cleanName)
            }
        }.getOrElse { err ->
            destFile.delete()
            throw err
        }
    }
}

data class OnlineCubeLut(
    val id: String,
    val name: String,
    val category: String,
    val rawUrl: String
)

object OnlineLutCatalog {
    // Curated MIT-licensed open-source .cube LUTs from github.com/YahiaAngelo/Film-Luts
    val ITEMS: List<OnlineCubeLut> = listOf(
        OnlineCubeLut(
            id = "fuji_velvia_50",
            name = "Fuji Velvia 50",
            category = "Color Slide",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/colorslide/fuji_velvia_50.cube"
        ),
        OnlineCubeLut(
            id = "fuji_provia_100f",
            name = "Fuji Provia 100F",
            category = "Color Slide",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/colorslide/fuji_provia_100f.cube"
        ),
        OnlineCubeLut(
            id = "fuji_astia_100f",
            name = "Fuji Astia 100F",
            category = "Color Slide",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/colorslide/fuji_astia_100f.cube"
        ),
        OnlineCubeLut(
            id = "fuji_superia_200_xpro",
            name = "Fuji Superia X-Pro",
            category = "Color Slide",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/colorslide/fuji_superia_200_xpro.cube"
        ),
        OnlineCubeLut(
            id = "kodak_ektachrome_100_vs",
            name = "Kodak Ektachrome VS",
            category = "Color Slide",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/colorslide/kodak_ektachrome_100_vs.cube"
        ),
        OnlineCubeLut(
            id = "agfa_precisa_100",
            name = "Agfa Precisa 100",
            category = "Color Slide",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/colorslide/agfa_precisa_100.cube"
        ),
        OnlineCubeLut(
            id = "fuji_neopan_acros_100",
            name = "Fuji Neopan Acros",
            category = "B&W Film",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/bw/fuji_neopan_acros_100.cube"
        ),
        OnlineCubeLut(
            id = "ilford_hp_5_plus_400",
            name = "Ilford HP5 Plus",
            category = "B&W Film",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/bw/ilford_hp_5_plus_400.cube"
        ),
        OnlineCubeLut(
            id = "kodak_t_max_100",
            name = "Kodak T-Max 100",
            category = "B&W Film",
            rawUrl = "https://raw.githubusercontent.com/YahiaAngelo/Film-Luts/main/luts/bw/kodak_t-max_100.cube"
        )
    ) + listOf(
        "cinema-2383-print",
        "golden-film-400",
        "naturality",
        "cinestill-800t",
        "clean-documentary",
        "midnight-run",
        "studio-glow",
        "nordic-moody",
        "film-look",
        "cinematic-green",
        "hollywood",
        "dark-night",
        "teal-orange-02",
        "crackle-pop",
        "portra-cream-400",
        "breaking-bad",
        "apple-log-cinema-2383",
        "apple-log-to-rec-709",
        "highland-blue",
        "green-ocean",
        "jungles",
        "cyberpunk-neon",
        "copper-slate",
        "vintage-1975",
        "tropical-turquoise",
        "sony-s-log3-to-rec-709",
        "classic-cinematic",
        "kodachrome-64",
        "velvet-romance",
        "35mm-matte-fade",
        "chill-pill",
        "fire-warm",
        "soft-editorial",
        "midnight-carbon",
        "noir-high-contrast",
        "naturale",
        "obsidian-rain",
        "teal-orange-01",
        "autumn",
        "dji-d-log-m-to-rec-709",
        "cinematic-brown",
        "christmas",
        "neon",
        "bright-airy",
        "luxury-interior",
        "cinematic-red",
        "anamorphic-steel",
        "fuji-velvia-pop",
        "kodak-vision3-500t",
        "more-warm",
        "teal-orange-03",
        "alpine-crisp",
        "lighten-up",
        "apple-log-2-to-rec-709",
        "midnight-green",
        "golden-horizon",
        "bridal-ivory",
        "samsung-log-to-rec-709",
        "1989",
        "lover",
        "emerald-forest",
        "skins",
        "chillen",
        "appetite-warm",
        "qt-gamma-compensation",
        "summer-blockbuster",
        "blade-runner-2049",
        "midnight-indigo",
        "iron-gym-grit",
        "tokyo-drift",
        "super-8-nostalgia",
        "esky",
        "valentine",
        "mediterranean-coast",
        "resistance",
        "teal-transfer",
        "action-grit",
        "rec-709-neutral-lut",
        "honey-skin",
        "deep-reef-rescue",
        "blackmagic-gen-5-to-rec-709",
        "soft-pastel-portrait",
        "champagne-toast",
        "gothic-shadow",
        "cooler",
        "clean-minimal",
        "green-peace",
        "editorial-vogue",
        "garden-sage",
        "stormy-slate",
        "fuji-3513",
        "vhs-camcorder-92",
        "fuji-eterna",
        "golden-vows",
        "sony-s-log2-to-rec-709",
        "tri-x-street",
        "matrix-emerald",
        "seventies-sunset",
        "crimson-thriller",
        "pastel-grand-hotel",
        "stadium-punch",
        "canon-c-log3-cinema-2383",
        "polaroid-instant",
        "canon-c-log3-to-rec-709",
        "desert-mirage",
        "sepia-memory",
        "golden-property",
        "synthwave-sunset",
        "vivid-hdr-pop",
        "fujifilm-f-log2-to-rec-709",
        "blue-hd-clean",
        "warm-platinum-b-w",
        "asphalt-drift",
        "selenium-print",
        "nikon-n-log-to-rec-709",
        "silver-matte-b-w",
        "faded-tape-84",
        "joker",
        "infrared-dramatic",
        "dune",
        "sony-s-cinetone",
        "euphoria",
        "qt-gamma-compensation-plus",
        "arri-logc3-to-rec-709",
        "fuji-classic-negative",
        "red-log3g10-to-rec-709",
        "fujifilm-f-log-to-rec-709",
        "blue-hour",
        "day-for-night",
        "bleach-bypass"
    ).map { slug ->
        OnlineCubeLut(
            id = "ct_${slug.replace('-', '_')}",
            name = slug.split('-').joinToString(" ") { part ->
                part.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
            },
            category = "CreateThat Free",
            rawUrl = "https://is660qothk2gbz0s.public.blob.vercel-storage.com/luts/cube/$slug.cube"
        )
    }
}
