package dev.abeta.kmp.push

private const val BYTE_MASK = 0xFF
private const val HIGH_NIBBLE_SHIFT = 4
private const val LOW_NIBBLE_MASK = 0x0F
private const val LOWER_HEX_DIGITS = "0123456789abcdef"

/**
 * Apple APNs token & payload utilities shared across iOS, macOS, and watchOS targets.
 */
object ApplePushTokenFormatter {
    /** Encodes raw APNs `NSData` device token bytes into lowercase hexadecimal string expected by APNs/BFF. */
    fun hexEncodeDeviceToken(bytes: ByteArray): String =
        buildString(bytes.size * 2) {
            bytes.forEach { byte ->
                val unsigned = byte.toInt() and BYTE_MASK
                append(LOWER_HEX_DIGITS[unsigned ushr HIGH_NIBBLE_SHIFT])
                append(LOWER_HEX_DIGITS[unsigned and LOW_NIBBLE_MASK])
            }
        }

    /**
     * Maps [PushPriority] to Apple `UNNotificationInterruptionLevel` raw values
     * (`passive`, `active`, `time-sensitive`).
     */
    fun apnsInterruptionLevel(priority: PushPriority): String =
        when (priority) {
            PushPriority.LOW -> "passive"
            PushPriority.NORMAL -> "active"
            PushPriority.HIGH -> "time-sensitive"
        }
}
