@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.css.FontStyle
import org.readium.r2.navigator.epub.css.FontWeight
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.shared.ExperimentalReadiumApi

/** One font file in `assets/fonts`. [weights] is a range for variable fonts. */
data class BundledFontFace(val path: String, val italic: Boolean, val weights: IntRange)

/** Reading fonts shipped with the app (SIL Open Font License, licences next to the files). All cover Cyrillic. */
enum class BundledFont(val family: FontFamily, val faces: List<BundledFontFace>) {
    LITERATA(
        FontFamily("Literata"),
        listOf(
            BundledFontFace("fonts/literata/Literata-Variable.ttf", italic = false, weights = 200..900),
            BundledFontFace("fonts/literata/Literata-Italic-Variable.ttf", italic = true, weights = 200..900),
        ),
    ),
    PT_SERIF(FontFamily("PT Serif"), staticFaces("fonts/pt-serif/PTSerif")),
    CHARIS_SIL(FontFamily("Charis SIL"), staticFaces("fonts/charis-sil/CharisSIL")),
    PT_SANS(FontFamily("PT Sans"), staticFaces("fonts/pt-sans/PTSans"));

    /** File used to preview the font in the settings panel. */
    val previewPath: String get() = faces.first { !it.italic }.path

    companion object {
        fun of(family: FontFamily?): BundledFont? = entries.firstOrNull { it.family == family }
    }
}

private fun staticFaces(prefix: String) = listOf(
    BundledFontFace("$prefix-Regular.ttf", italic = false, weights = 400..400),
    BundledFontFace("$prefix-Italic.ttf", italic = true, weights = 400..400),
    BundledFontFace("$prefix-Bold.ttf", italic = false, weights = 700..700),
    BundledFontFace("$prefix-BoldItalic.ttf", italic = true, weights = 700..700),
)

/** Serves the bundled fonts to EPUB resources and declares them to Readium CSS. */
fun EpubNavigatorFragment.Configuration.addBundledFonts() {
    servedAssets += "fonts/.*"
    for (font in BundledFont.entries) {
        addFontFamilyDeclaration(font.family) {
            for (face in font.faces) {
                addFontFace {
                    addSource(face.path)
                    setFontStyle(if (face.italic) FontStyle.ITALIC else FontStyle.NORMAL)
                    if (face.weights.first == face.weights.last) {
                        setFontWeight(FontWeight.entries.first { it.value == face.weights.first })
                    } else {
                        setFontWeight(face.weights)
                    }
                }
            }
        }
    }
}
