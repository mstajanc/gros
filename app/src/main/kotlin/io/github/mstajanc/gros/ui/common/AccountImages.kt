package io.github.mstajanc.gros.ui.common

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import io.github.mstajanc.gros.domain.model.AccountImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/** Prevod vybraného obrázka na malý obrázok účtu a späť. Všetko lokálne, v pamäti. */
object AccountImages {

    /** Dlhšia strana uloženého obrázka; najväčší štítok má 56 dp, čo je na bežnom displeji menej. */
    const val MAX_SIDE = 192
    private const val QUALITY = 90

    /** Väčší zdroj (nad 100 megapixelov) by pri dekódovaní mohol minúť pamäť. */
    private const val MAX_SOURCE_PIXELS = 100_000_000L

    /**
     * Zmenší obrázok a znova ho zakóduje, takže sa neuložia ani údaje o fotke (miesto, čas).
     * Pri nečitateľnom alebo nepodporovanom obrázku vyhodí [IOException].
     */
    fun shrink(source: ImageDecoder.Source): AccountImage {
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            if (width.toLong() * height > MAX_SOURCE_PIXELS) throw IOException("priveľký obrázok")
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = MAX_SIDE.toFloat() / max(width, height)
            if (scale < 1f) {
                decoder.setTargetSize(
                    (width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
        val out = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, QUALITY, out)) throw IOException("obrázok sa nedá uložiť")
        return AccountImage(out.toByteArray())
    }

    /**
     * Obrázok na vykreslenie; `null`, ak sa nedá prečítať. Rozmery sa kontrolujú aj tu, lebo obrázok
     * mohol prísť zo zálohy: malý súbor sa vie rozbaliť na bitmapu, na ktorú nestačí pamäť.
     */
    fun decode(image: AccountImage): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(image.bytes))) { _, info, _ ->
            if (max(info.size.width, info.size.height) > MAX_SIDE) throw IOException("priveľký obrázok")
        }
    } catch (_: IOException) {
        null
    }
}
