package fr.roadly.core.model

enum class BodyPaint(val label: String, val rgb: Int?) {
    ROUTE("Comme le tracé", null), BLUE("Bleu océan", 0xff1879cd.toInt()), WHITE("Blanc glacier", 0xffe6edf3.toInt()),
    RED("Rouge rubis", 0xffac2141.toInt()), SILVER("Gris acier", 0xff8996a9.toInt()),
    BLACK("Noir profond", 0xff283344.toInt()), ORANGE("Orange cuivre", 0xffe46922.toInt())
}

data class Garage(val paint: BodyPaint = BodyPaint.ROUTE, val rails: Boolean = true,
                  val tinted: Boolean = true, val darkRims: Boolean = false, val plate: String = "") {
    fun encode() = listOf(paint.name, rails, tinted, darkRims, clean(plate)).joinToString("|")
    companion object {
        fun clean(s: String) = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '-' }.take(9)
        fun decode(s: String?): Garage {
            val a = s?.split('|') ?: return Garage()
            if (a.size != 5) return Garage()
            return Garage(BodyPaint.entries.firstOrNull { it.name == a[0] } ?: BodyPaint.ROUTE,
                a[1] != "false", a[2] != "false", a[3] == "true", clean(a[4]))
        }
    }
}
