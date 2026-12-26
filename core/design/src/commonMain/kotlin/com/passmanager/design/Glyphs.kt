package com.passmanager.design

/**
 * The names of every glyph the product draws.
 *
 * Names only. The geometry lives in `GlyphPaths`, which is generated (see `tools/glyphs`), and
 * the two are kept apart so that this list — the thing a screen refers to — is short enough to
 * read and stable enough to be part of the design contract. iOS maps each name to the SF Symbol
 * of the same meaning; a name with no mapping fails that application's own test.
 *
 * Adding one is a decision, not a convenience: every glyph is bytes in the application and one
 * more thing a person has to learn. Thirty-odd is the whole vocabulary.
 */
public object Glyphs {

    // Kinds of entry.
    public const val KEY: String = "key"
    public const val CREDIT_CARD: String = "credit_card"
    public const val NOTE: String = "note"
    public const val PERSON: String = "person"
    public const val BANK: String = "bank"

    // What an identity holds, each beside its own field, the way a contact is laid out.
    public const val PHONE: String = "phone"
    public const val EMAIL: String = "email"
    public const val PLACE: String = "place"
    public const val BUSINESS: String = "business"

    /** The name an entry goes by in the list, where a form also asks for a person's own name. */
    public const val LABEL: String = "label"

    /** Where a login is used: the site's address. */
    public const val WEB: String = "web"

    /** A date on a form: a card's expiry. */
    public const val CALENDAR: String = "calendar"

    /** A number that names something, like a bank account. */
    public const val NUMBER: String = "number"

    /** The apps and sites a card is kept on file with. */
    public const val APPS: String = "apps"

    // Getting around.
    public const val MENU: String = "menu"
    public const val BACK: String = "back"
    public const val CHEVRON: String = "chevron"
    public const val CLOSE: String = "close"
    public const val EXPAND: String = "expand"
    public const val SEARCH: String = "search"
    public const val SORT: String = "sort"
    public const val SETTINGS: String = "settings"

    // Doing something to an entry.
    public const val ADD: String = "add"
    public const val EDIT: String = "edit"
    public const val DELETE: String = "delete"
    public const val COPY: String = "copy"
    public const val SHOW: String = "show"
    public const val HIDE: String = "hide"
    public const val GENERATE: String = "generate"
    public const val REFRESH: String = "refresh"
    public const val TURN: String = "turn"
    public const val ATTACH: String = "attach"
    public const val IMAGE: String = "image"
    public const val EXPORT: String = "export"
    public const val IMPORT: String = "import"

    // The vault itself.
    public const val LOCK: String = "lock"
    public const val UNLOCK: String = "unlock"
    public const val SHIELD: String = "shield"
    public const val FINGERPRINT: String = "fingerprint"

    // The desktop link.
    public const val DESKTOP: String = "desktop"
    public const val SCAN: String = "scan"
    public const val DISCONNECT: String = "disconnect"

    // Saying how something went.
    public const val DONE: String = "done"
    public const val WARNING: String = "warning"
    public const val INFO: String = "info"
    public const val SEARCH_OFF: String = "search_off"

    /** Every name above, for the tests that prove each has geometry and an SF Symbol. */
    public val all: List<String> = listOf(
        KEY, CREDIT_CARD, NOTE, PERSON, BANK,
        PHONE, EMAIL, PLACE, BUSINESS, LABEL, WEB, CALENDAR, NUMBER, APPS,
        MENU, BACK, CHEVRON, CLOSE, EXPAND, SEARCH, SORT, SETTINGS,
        ADD, EDIT, DELETE, COPY, SHOW, HIDE, GENERATE, REFRESH, TURN, ATTACH, IMAGE, EXPORT, IMPORT,
        LOCK, UNLOCK, SHIELD, FINGERPRINT,
        DESKTOP, SCAN, DISCONNECT,
        DONE, WARNING, INFO, SEARCH_OFF,
    )
}
