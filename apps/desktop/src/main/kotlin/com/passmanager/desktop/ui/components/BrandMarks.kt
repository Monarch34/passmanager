package com.passmanager.desktop.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.passmanager.design.Brand
import com.passmanager.design.BrandCanvas
import com.passmanager.design.BrandQuery
import com.passmanager.design.brandMark
import com.passmanager.design.brandsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * A brand ready to draw: its logo already a vector and its colour already chosen for each theme,
 * both off the drawing thread. [CategoryTile] only draws it. A brand whose logo the bundle does
 * not carry has no [vector] and lends its colour to the entry's own letter.
 */
@Immutable
class BrandMark(val vector: ImageVector?, val light: Color, val dark: Color) {
    fun colour(dark: Boolean): Color = if (dark) this.dark else light
}

/**
 * The logos the entries on screen wear, by entry id, and nothing else. The local safe and the
 * agent each hold one; neither knows the other's.
 *
 * [present] does all the work on [worker] — reading the bundle the application ships, matching,
 * parsing each path into a vector, choosing its colour in both themes — and hands the result to
 * the scope's thread, the only one that writes it. It is redone whenever the entries change
 * rather than kept as a table of every brand: a vault matches a few dozen of six hundred, and
 * the rest would be memory held for logos nobody sees.
 *
 * Nothing here is written anywhere. [clear] runs when the safe locks or the session with the
 * phone ends, and with it go the entries' brands, which say which services the owner has
 * accounts with (R-ICON-08).
 */
class BrandMarks(
    private val scope: CoroutineScope,
    private val worker: CoroutineDispatcher,
    private val bundle: () -> String = ::shippedBundle,
) {

    private var byId by mutableStateOf<Map<String, BrandMark>>(emptyMap())
    private var matching: Job? = null

    /** Compose state, read by a row's tile: only the tiles redraw when the logos arrive. */
    fun of(id: String): BrandMark? = byId[id]

    /** Matches [entries], each an entry's id and what it is recognised by, and shows the result. */
    fun present(entries: List<Pair<String, BrandQuery>>) {
        matching?.cancel()
        if (entries.isEmpty()) {
            byId = emptyMap()
            return
        }
        matching = scope.launch {
            // A bundle that cannot be read costs the logos and nothing else: every tile still
            // has its letter. Cancellation is not a failure and is let through.
            byId = try {
                withContext(worker) { match(entries) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                return@launch
            }
        }
    }

    fun clear() {
        matching?.cancel()
        matching = null
        byId = emptyMap()
    }

    private fun match(entries: List<Pair<String, BrandQuery>>): Map<String, BrandMark> {
        val found = brandsFor(bundle(), entries.map { it.second })
        val marks = HashMap<String, BrandMark>()
        return buildMap {
            entries.zip(found).forEach { (entry, brand) ->
                if (brand != null) put(entry.first, marks.getOrPut(brand.slug) { markOf(brand) })
            }
        }
    }
}

/** The bundle `core/design/brands` puts on the classpath (R-ICON-07). */
private fun shippedBundle(): String =
    (BrandMarks::class.java.getResourceAsStream("/$BundleName") ?: throw IOException("$BundleName is not on the classpath"))
        .use { it.readBytes().decodeToString() }

private fun markOf(brand: Brand) = BrandMark(
    vector = brand.path?.let { path ->
        ImageVector.Builder(
            name = brand.slug,
            defaultWidth = LogoSize.dp,
            defaultHeight = LogoSize.dp,
            viewportWidth = BrandCanvas.toFloat(),
            viewportHeight = BrandCanvas.toFloat(),
        ).addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black)).build()
    },
    light = Color(brandMark(brand.colour, dark = false)),
    dark = Color(brandMark(brand.colour, dark = true)),
)

private const val BundleName = "brands.tsv"

/** A logo's own size, a glyph's; the tile it is on decides the size it is drawn at. */
private const val LogoSize = 24
