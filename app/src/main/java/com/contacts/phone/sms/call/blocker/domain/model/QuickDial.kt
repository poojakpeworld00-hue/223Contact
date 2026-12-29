package com.contacts.phone.sms.call.blocker.domain.model

/** Keypad keys 2-9 → the number a long press calls. */
object QuickDial {
    val KEYS = 2..9

    /** [number] on [key], replacing what was there; [same] finds the person's other numbers, so nobody holds two keys. */
    fun put(map: Map<Int, String>, key: Int, number: String, same: (String) -> Boolean): Map<Int, String> =
        map.filterValues { !same(it) } + (key to number)

    fun encode(map: Map<Int, String>) = map.entries.joinToString("\n") { "${it.key}=${it.value}" }

    fun decode(s: String): Map<Int, String> = s.split('\n').mapNotNull { line ->
        val key = line.substringBefore('=').toIntOrNull()?.takeIf { it in KEYS } ?: return@mapNotNull null
        line.substringAfter('=', "").takeIf { it.isNotBlank() }?.let { key to it }
    }.toMap()
}

/** A used key; [name] is null when the number is no longer a saved contact. */
data class QuickSlot(val key: Int, val number: String, val name: String?, val photo: String? = null) {
    /** The first word with a letter in it (names may start with emoji), for the small labels. */
    val short: String get() = name?.split(' ')?.firstOrNull { it.any(Char::isLetter) } ?: name ?: number
}
