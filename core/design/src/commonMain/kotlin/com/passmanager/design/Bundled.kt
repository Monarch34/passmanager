package com.passmanager.design

/**
 * The files both apps carry their own copy of. A test in each app hashes its copy against these pins, so replacing a
 * file means replacing both copies and the hash.
 *
 * The type is Inter 4.1, cut down by `tools/fonts/subset-inter.sh`; the hashes are of the cut files.
 */
public object Bundled {

    /** [android] is the `R.font` name; [desktop] is the file under `fonts/` on the class path. */
    public class Face(
        public val weight: Int,
        public val desktop: String,
        public val android: String,
        public val sha256: String,
    )

    public val REGULAR: Face = Face(
        weight = 400,
        desktop = "Inter-Regular.ttf",
        android = "inter_regular",
        sha256 = "49eac8d8c6bf79382facb5664a01523a15721aa83e6861c8749154474f08476f",
    )

    public val MEDIUM: Face = Face(
        weight = 500,
        desktop = "Inter-Medium.ttf",
        android = "inter_medium",
        sha256 = "90c3c8e8d17daa86110dde066850dd152566450f981a7cd60e8c7535402c9541",
    )

    public val SEMI_BOLD: Face = Face(
        weight = 600,
        desktop = "Inter-SemiBold.ttf",
        android = "inter_semibold",
        sha256 = "2ff9b33b065297296060d49523fc4b660ba15f1a1bc7ffdb9254bc48d548b972",
    )

    /** Needed even where nothing asks for it: Android's "Bold text" setting adds 300 to every weight. */
    public val BOLD: Face = Face(
        weight = 700,
        desktop = "Inter-Bold.ttf",
        android = "inter_bold",
        sha256 = "edbae82cfea11eb58fab98c178495f0402f5b826ae3e0857859b5e7906b773b3",
    )

    /** Light to heavy. */
    public val faces: List<Face> = listOf(REGULAR, MEDIUM, SEMI_BOLD, BOLD)

    /** Both works require their licence text to be distributed with them, so it ships in each package. */
    public class Licence(
        public val work: String,
        public val holder: String,
        public val name: String,
        public val desktop: String,
        public val android: String,
        public val sha256: String,
    )

    public val INTER_LICENCE: Licence = Licence(
        work = "Inter",
        holder = "The Inter Project Authors",
        name = "SIL Open Font License 1.1",
        desktop = "licences/OFL-1.1.txt",
        android = "ofl_1_1",
        sha256 = "262481e844521b326f5ecd053e59b98c8b2da78c8ee1bdbb6e8174305e54935a",
    )

    /** For the outlines in [GlyphPaths], traced from the Material Filled set. */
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
