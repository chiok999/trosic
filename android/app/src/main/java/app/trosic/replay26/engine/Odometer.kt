package app.trosic.replay26.engine

/** Time at which digit [index] of a [length] character odometer stops, in seconds after it starts. */
fun odometerSettleTime(index: Int, length: Int, duration: Double) = duration * (.55 + .45 * (index + 1) / length)

/** Position of a rolling digit: the integer part (mod 10) is on top, the fraction is the scroll. */
fun odometerRoll(elapsed: Double, index: Int, length: Int, duration: Double, digit: Int): Double {
    val settle = clamp(elapsed / odometerSettleTime(index, length, duration))
    return (1 - easeOut(settle)) * (7 + index * 2) + digit
}
