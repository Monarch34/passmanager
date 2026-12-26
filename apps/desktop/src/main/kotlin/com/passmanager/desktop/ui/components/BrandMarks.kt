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

/** [vector] is null when the bundle has only the brand's colour. */
@Immutable
class BrandMark(val vector: ImageVector?, val light: Color, val dark: Color) {
    fun colour(dark: Boolean): Color = if (dark) this.dark else light
}

/**
 * The logos of the entries on screen, by entry id. The local safe and the agent each hold their own.
 *
 * Matching and parsing run on [worker]; only the scope's thread writes the result. [clear] on lock and at the end of a
 * session: the logos say where the owner has accounts.
 */
class BrandMarks(
    private val scope: CoroutineScope,
    private val worker: CoroutineDispatcher,
    private val bundle: () -> String = ::shippedBundle,
) {

    private var byId by mutableStateOf<Map<String, BrandMark>>(emptyMap())
    private var matching: Job? = null

    fun of(id: String): BrandMark? = byId[id]

    fun present(entries: List<Pair<String, BrandQuery>>) {
        matching?.cancel()
        if (entries.isEmpty()) {
            byId = emptyMap()
            return
        }
        matching = scope.launch {
            // Without the bundle there are no logos, and every tile still has its letter.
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

/** The vector's nominal size; the tile decides how large it is drawn. */
private const val LogoSize = 24
