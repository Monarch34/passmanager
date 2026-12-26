package com.passmanager.items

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
import com.passmanager.design.CardFaces
import com.passmanager.design.brandMark
import com.passmanager.design.brandsFor
import com.passmanager.design.siteName
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import com.passmanager.ui.components.BrandMark
import com.passmanager.ui.components.CardLook
import com.passmanager.ui.components.MastercardMark

/**
 * The logos of the open vault's entries. Never written anywhere, and cleared when the vault locks: they say
 * which services the owner has accounts with (R-ICON-08).
 */
class BrandMarks(private val bundle: () -> String) {

    /** [banks] has the bank entries and the cards they list; [networks] is by the network's name. */
    class Found(val byId: Map<ItemId, BrandMark>, val banks: Map<ItemId, BrandMark>, val networks: Map<String, ImageVector?>)

    private var found by mutableStateOf(None)

    /** Compose state, so that only the tiles redraw when the logos arrive. A card's is its bank's. */
    fun of(id: ItemId): BrandMark? = found.byId[id]

    /** The bank that entry [id] is for, or that card [id] is listed in; null when no brand is known for it. */
    fun bankOf(id: ItemId): BrandMark? = found.banks[id]

    /** [digits] may be those of a closed card. */
    fun look(colour: Int, digits: String, bank: BrandMark?): CardLook {
        val network = CardNumber.network(digits)
        val mark = found.networks[network]
        // An Amex from American Express carries its mark once.
        val emblem = bank?.vector?.takeUnless { it.name == mark?.name }
        return CardLook(Color(CardFaces.of(colour, bank?.own)), emblem, network, mark)
    }

    /** Reads and parses, so never on the main thread. */
    fun match(items: List<VaultItem>): Found {
        val brands = brandsFor(bundle(), items.map { it.brandQuery() } + Networks.map { BrandQuery("", it) })
        val marks = HashMap<String, BrandMark>()
        val drawn = brands.map { brand -> brand?.let { marks.getOrPut(it.slug) { markOf(it) } } }
        val byId = HashMap<ItemId, BrandMark>()
        val banks = HashMap<ItemId, BrandMark>()
        items.forEachIndexed { i, item ->
            val mark = drawn[i]
            if (mark != null && (item.payload !is ItemPayload.Card || brands[i].isBank())) byId[item.id] = mark
        }
        // The first bank entry that lists a card says more than the card's own name (R-CARD-06).
        items.forEachIndexed { i, item ->
            val mark = drawn[i]
            val bank = item.payload as? ItemPayload.Bank
            if (bank != null && mark != null && brands[i].isBank()) (bank.cardIds + item.id).forEach { banks.getOrPut(it) { mark } }
        }
        return Found(byId + banks, banks, Networks.zip(drawn.drop(items.size).map { it?.vector }).toMap() + ("MASTERCARD" to MastercardMark))
    }

    /** The bank a card named [title] is from. Never on the main thread. */
    fun bankNamed(title: String): BrandMark? =
        brandsFor(bundle(), listOf(BrandQuery("", title))).single()?.takeIf { it.isBank() }?.let(::markOf)

    /** Never on the main thread. */
    fun siteName(address: String): String? = siteName(bundle(), address)

    fun show(marks: Found) {
        found = marks
    }

    fun clear() {
        found = None
    }

    private companion object {
        val None = Found(emptyMap(), emptyMap(), emptyMap())
    }
}

/** A card called Visa is not from a bank of that name. */
private fun Brand?.isBank(): Boolean = this != null && slug != "visa" && slug != "mastercard"

/** The networks drawn with the bundle's mark, as [CardNumber.network] calls them. */
private val Networks = listOf("VISA", "AMEX")

/** Only a login's address is a web address: an identity's is where somebody lives. */
internal fun VaultItem.brandQuery(): BrandQuery = when (val p = payload) {
    is ItemPayload.Login -> BrandQuery(p.address, p.title)
    is ItemPayload.Bank -> BrandQuery("", p.bankName.ifBlank { p.title })
    is ItemPayload.Card, is ItemPayload.Note, is ItemPayload.Identity -> BrandQuery("", p.title)
}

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
    own = brand.colour,
)

private const val LogoSize = 24
