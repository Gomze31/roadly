package fr.roadly.core.model

enum class BodyPaint(val label: String, val rgb: Int?) {
    ROUTE("Comme le tracé", null), BLUE("Bleu océan", 0xff1879cd.toInt()), WHITE("Blanc glacier", 0xffe6edf3.toInt()),
    RED("Rouge rubis", 0xffac2141.toInt()), SILVER("Gris acier", 0xff8996a9.toInt()),
    BLACK("Noir profond", 0xff283344.toInt()), ORANGE("Orange cuivre", 0xffe46922.toInt())
}

enum class SuvTrim(val label: String) { CLASSIC("Classique"), TITANIUM("Titanium"), SPORT("ST-Line") }

data class Garage(val paint: BodyPaint = BodyPaint.ROUTE, val rails: Boolean = true,
                  val tinted: Boolean = true, val darkRims: Boolean = false, val plate: String = "",
                  val trim: SuvTrim = SuvTrim.CLASSIC, val spare: Boolean = false, val contrastRoof: Boolean = false) {
    fun encode() = listOf(paint.name, rails, tinted, darkRims, clean(plate), trim.name, spare, contrastRoof).joinToString("|")
    companion object {
        fun clean(s: String) = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '-' }.take(9)
        fun decode(s: String?): Garage {
            val a = s?.split('|') ?: return Garage()
            if (a.size != 5 && a.size != 8) return Garage()
            return Garage(BodyPaint.entries.firstOrNull { it.name == a[0] } ?: BodyPaint.ROUTE,
                a[1] != "false", a[2] != "false", a[3] == "true", clean(a[4]),
                SuvTrim.entries.firstOrNull { it.name == a.getOrNull(5) } ?: SuvTrim.CLASSIC,
                a.getOrNull(6) == "true", a.getOrNull(7) == "true")
        }
    }
}
