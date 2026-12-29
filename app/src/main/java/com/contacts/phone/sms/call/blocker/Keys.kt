package com.contacts.phone.sms.call.blocker

object Keys {
    /** Reverses `hexMask` in app/build.gradle.kts: hex pairs, each byte XOR 0x5A. */
    fun unmask(hex: String) = String(ByteArray(hex.length / 2) { (hex.substring(it * 2, it * 2 + 2).toInt(16) xor 0x5A).toByte() })
}
