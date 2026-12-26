package com.example.gymmanagement.models

import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class Status(val label: String) { ACTIVE("Active"), UPCOMING("Upcoming"), EXPIRED("Expired"), NONE("No membership") }

object Rules {
    const val MAX_MONEY = 99_999_999_999L
    val methods = listOf("Cash", "UPI", "Bank Transfer", "Other")
    val categories = listOf("Rent", "Electricity", "Staff salaries", "Equipment maintenance", "Cleaning", "Internet", "Water", "Miscellaneous")
    fun status(start: LocalDate, end: LocalDate, today: LocalDate) = when {
        today < start -> Status.UPCOMING
        today > end -> Status.EXPIRED
        else -> Status.ACTIVE
    }
    fun renewalStart(selected: LocalDate, latestEnd: LocalDate?, today: LocalDate): LocalDate =
        if (latestEnd != null && latestEnd >= today) latestEnd.plusDays(1) else selected
    fun end(start: LocalDate, months: Int) = start.plusMonths(months.toLong()).minusDays(1)
    fun date(raw: String): LocalDate = try {
        LocalDate.parse(raw.trim()).also { require(it.year in 1900..9998) { "Choose a date between 1900 and 9998." } }
    } catch (_: DateTimeParseException) { throw IllegalArgumentException("Choose a valid date.") }
    fun optionalDate(raw: String) = if (raw.isBlank()) "" else date(raw).toString()
    fun amount(raw: String): Long {
        val text = raw.trim()
        require(text.matches(Regex("[0-9]{1,9}(\\.[0-9]{1,2})?"))) { "Enter an amount with up to two decimal places." }
        return BigDecimal(text).movePointRight(2).longValueExact().also { require(it in 0..MAX_MONEY) }
    }
    fun decimal(value: Long): String = BigDecimal.valueOf(value, 2).toPlainString()
    fun balance(fee: Long, paid: Long) = (fee - paid).coerceAtLeast(0)
    fun payment(amount: Long, balance: Long) {
        require(amount > 0) { "Enter a payment greater than zero." }
        require(amount <= balance) { "Payment exceeds the pending balance." }
    }
    fun name(raw: String, label: String = "Name") = raw.trim().also {
        require(it.isNotBlank() && it.length <= 100) { "$label must be 1 to 100 characters." }
    }
    fun phone(raw: String): String {
        val value = raw.trim().replace(Regex("[ ()-]"), "")
        require(value.matches(Regex("\\+?[0-9]{7,15}"))) { "Enter a valid phone number (7 to 15 digits)." }
        return value.removePrefix("+")
    }
    fun email(raw: String, optional: Boolean = false) = raw.trim().lowercase(java.util.Locale.ROOT).also {
        require((optional && it.isEmpty()) || (it.length <= 254 && it.matches(Regex("[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+")))) { "Enter a valid email address." }
    }
}

object Passwords {
    private const val rounds = 1_300_000
    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val key = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(key).encoded }
        finally { key.clearPassword() }
    }
    private fun ByteArray.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    private fun String.bytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    fun hash(password: String): String {
        require(password.length in 8..128) { "Use a password between 8 and 128 characters." }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return "$rounds:${salt.hex()}:${derive(password, salt, rounds).hex()}"
    }
    fun verify(password: String, encoded: String): Boolean = runCatching {
        val parts = encoded.split(':')
        if (password.length > 128 || parts.size != 3 || parts[0].toInt() != rounds || parts[1].length != 32 || parts[2].length != 64) false
        else MessageDigest.isEqual(parts[2].bytes(), derive(password, parts[1].bytes(), parts[0].toInt()))
    }.getOrDefault(false)
}

data class Row(val fields: Map<String, Any?>) {
    operator fun get(key: String): String = fields[key]?.toString().orEmpty()
    fun number(key: String): Long = (fields[key] as? Number)?.toLong() ?: get(key).toLongOrNull() ?: 0
    val id get() = number("id")
    fun flag(key: String) = number(key) == 1L
}

data class MemberDraft(val name: String, val phone: String, val email: String, val gender: String,
    val birth: String, val emergency: String, val address: String, val joined: String, val photo: String)
