package fr.roadly.core.model

enum class TrafficLevel(val label: String, val color: String) {
    FREE("Fluide", "#17C994"),
    HEAVY("Dense", "#FF9829"),
    CONGESTED("Bouchon", "#FF394F"),
    BLOCKED("Circulation impossible", "#BB2362"),
}

data class TrafficSpan(
    val startM: Double,
    val endM: Double,
    val road: String,
    val level: TrafficLevel,
    val measuredAtMs: Long,
)
