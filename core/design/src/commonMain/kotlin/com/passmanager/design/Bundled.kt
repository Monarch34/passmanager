package com.passmanager.design

/**
 * The files every application carries a copy of, and the bytes each copy must have.
 *
 * Two applications cannot share a resource directory — Android compiles `res/`, the desktop
 * reads the class path — so the files are duplicated on purpose, once per package. What is not
 * duplicated is the decision about which files they are: this table is the single statement of
 * it, and a host test in each application hashes its own copy against the pin below. A face
 * replaced in one application and forgotten in the other stops a build instead of shipping two
 * products that no longer look alike.
 *
 * The type is Inter 4.1, cut down by `tools/fonts/subset-inter.sh` to the scripts the product
 * shows; the hashes below are of those cut files, not of the release.
 */
public object Bundled {

    /**
     * One face of the product's type.
     *
     * [android] is the resource name, without an extension, because that is what `R.font.*` is
     * called; [desktop] is the file on the class path, under `fonts/`.
     */
    public class Face(
        public val weight: Int,
        public val desktop: String,
        public val android: String,
        public val sha256: String,
    )

    /** Body text, values, everything that is not asking to be noticed. */
    public val REGULAR: Face = Face(
        weight = 400,
        desktop = "Inter-Regular.ttf",
        android = "inter_regular",
        sha256 = "49eac8d8c6bf79382facb5664a01523a15721aa83e6861c8749154474f08476f",
    )

    /** Labels on buttons and chips, row titles. */
    public val MEDIUM: Face = Face(
        weight = 500,
        desktop = "Inter-Medium.ttf",
        android = "inter_medium",
        sha256 = "90c3c8e8d17daa86110dde066850dd152566450f981a7cd60e8c7535402c9541",
    )

    /** Section and screen titles. */
    public val SEMI_BOLD: Face = Face(
        weight = 600,
        desktop = "Inter-SemiBold.ttf",
        android = "inter_semibold",
        sha256 = "2ff9b33b065297296060d49523fc4b660ba15f1a1bc7ffdb9254bc48d548b972",
    )

    /**
     * The largest headline, and the reason the file cannot be dropped even if nothing were set
     * in it: Android's 'Bold text' accessibility setting adds 300 to every requested weight, so
     * a phone in that mode asks for 700 everywhere. Without this face the whole screen falls
     * back to the heaviest one present and the hierarchy disappears.
     */
    public val BOLD: Face = Face(
        weight = 700,
        desktop = "Inter-Bold.ttf",
        android = "inter_bold",
        sha256 = "edbae82cfea11eb58fab98c178495f0402f5b826ae3e0857859b5e7906b773b3",
    )

    /** Light to heavy, which is also the order a resolver should be offered them. */
    public val faces: List<Face> = listOf(REGULAR, MEDIUM, SEMI_BOLD, BOLD)

    /**
     * A licence that travels with the thing it covers.
     *
     * Both bundled works require their text to be distributed with them, so both texts are in
     * the package rather than in this repository only, and the About screen names them.
     */
    public class Licence(
        public val work: String,
        public val holder: String,
        public val name: String,
        public val desktop: String,
        public val android: String,
        public val sha256: String,
    )

    /** The type above. */
    public val INTER_LICENCE: Licence = Licence(
        work = "Inter",
        holder = "The Inter Project Authors",
        name = "SIL Open Font License 1.1",
        desktop = "licences/OFL-1.1.txt",
        android = "ofl_1_1",
        sha256 = "262481e844521b326f5ecd053e59b98c8b2da78c8ee1bdbb6e8174305e54935a",
    )

    /**
     * The glyph outlines in [GlyphPaths], traced once at build time from the Material Filled
     * set. No icon library is shipped — only the paths — but the paths are the work.
     */
    public val MATERIAL_ICONS_LICENCE: Licence = Licence(
        work = "Material Icons (Filled)",
        holder = "Google LLC",
        name = "Apache License 2.0",
        desktop = "licences/apache-2.0.txt",
        android = "apache_2_0",
        sha256 = "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30",
    )

    public val licences: List<Licence> = listOf(INTER_LICENCE, MATERIAL_ICONS_LICENCE)
}
