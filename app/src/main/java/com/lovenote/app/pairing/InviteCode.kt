package com.lovenote.app.pairing

import java.security.SecureRandom
import java.util.Locale

object InviteCode {
    // Excludes I, L, O, 0, 1 so codes are easy to read aloud and retype.
    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    const val LENGTH = 6
    private val random = SecureRandom()

    fun generate(): String =
        (1..LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    fun normalize(input: String): String = input.trim().uppercase(Locale.ROOT)

    fun isValid(code: String): Boolean =
        code.length == LENGTH && code.all { it in ALPHABET }
}
