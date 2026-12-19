package de.powerizzle.plan3room.model

data class Preset(val name: String, val width: Float, val depth: Float, val height: Float, val color: Int)

object Presets {
    val colors = listOf(
        0xFF8D6E63.toInt(), 0xFF5C8DB8.toInt(), 0xFF6AA56B.toInt(), 0xFFC9A227.toInt(),
        0xFF9C6BB0.toInt(), 0xFFD9735B.toInt(), 0xFF78909C.toInt(), 0xFF4DB6AC.toInt(),
    )
    private val wood = colors[0]
    private val blue = colors[1]
    private val green = colors[2]
    private val yellow = colors[3]
    private val grey = colors[6]
    private val teal = colors[7]

    /** Typical European sizes in cm. Everything can be changed after placing. */
    val all = listOf(
        "Bedroom" to listOf(
            Preset("Single bed", 90f, 200f, 45f, blue),
            Preset("Double bed", 160f, 200f, 45f, blue),
            Preset("King bed", 180f, 200f, 45f, blue),
            Preset("Nightstand", 45f, 40f, 55f, wood),
            Preset("Wardrobe", 150f, 60f, 220f, wood),
            Preset("Dresser", 100f, 50f, 80f, wood),
        ),
        "Living" to listOf(
            Preset("Sofa 3-seat", 210f, 90f, 85f, green),
            Preset("Sofa 2-seat", 160f, 90f, 85f, green),
            Preset("Armchair", 80f, 85f, 90f, green),
            Preset("Coffee table", 110f, 60f, 45f, wood),
            Preset("TV board", 160f, 40f, 50f, wood),
            Preset("Bookshelf", 80f, 30f, 200f, wood),
        ),
        "Dining & work" to listOf(
            Preset("Dining table", 160f, 90f, 75f, wood),
            Preset("Round table Ø100", 100f, 100f, 75f, wood),
            Preset("Chair", 45f, 50f, 90f, yellow),
            Preset("Desk", 140f, 70f, 75f, wood),
            Preset("Office chair", 60f, 60f, 110f, yellow),
        ),
        "Kitchen & bath" to listOf(
            Preset("Counter 60 cm", 60f, 60f, 90f, grey),
            Preset("Fridge", 60f, 65f, 180f, grey),
            Preset("Washing machine", 60f, 60f, 85f, grey),
            Preset("Bathtub", 170f, 75f, 60f, teal),
            Preset("Shower", 90f, 90f, 200f, teal),
            Preset("Toilet", 40f, 65f, 40f, teal),
            Preset("Sink", 60f, 45f, 85f, teal),
        ),
    )
}
