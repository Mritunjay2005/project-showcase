package `in`.ac.soet.connect.settings

/**
 * Locally stored student profile details. Every field is optional and lives only on this device;
 * nothing here is sent to the college website, a backend, or any external service.
 */
data class StudentProfile(
    val fullName: String = "",
    val registrationNumber: String = "",
    val phoneNumber: String = "",
    val branch: String = "",
    val semesterYear: String = "",
    val email: String = "",
) {
    /** Returns a copy with surrounding whitespace removed from every field. */
    fun normalized(): StudentProfile = copy(
        fullName = fullName.trim(),
        registrationNumber = registrationNumber.trim(),
        phoneNumber = phoneNumber.trim(),
        branch = branch.trim(),
        semesterYear = semesterYear.trim(),
        email = email.trim(),
    )

    val isEmpty: Boolean
        get() = normalized() == StudentProfile()
}

/** Gentle validation outcomes for the optional contact number field. */
enum class PhoneValidation {
    EMPTY,
    VALID,
    INVALID_CHARACTERS,
    INVALID_LENGTH;

    val isError: Boolean
        get() = this == INVALID_CHARACTERS || this == INVALID_LENGTH
}

object StudentProfileValidation {

    private const val MIN_DIGITS = 7
    private const val MAX_DIGITS = 15
    private val allowedCharacters = Regex("""^[0-9+()\-\s.]+$""")

    /**
     * Accepts blank input and common Indian/global formats such as `9876543210`,
     * `98765 43210`, `+91 98765 43210`, `+91-98765-43210`, `09876543210`, and
     * `(0731) 234-5678`. Only clearly malformed input is rejected.
     */
    fun validatePhone(raw: String): PhoneValidation {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return PhoneValidation.EMPTY
        if (!allowedCharacters.matches(trimmed)) return PhoneValidation.INVALID_CHARACTERS

        val plusCount = trimmed.count { it == '+' }
        if (plusCount > 1 || (plusCount == 1 && !trimmed.startsWith("+"))) {
            return PhoneValidation.INVALID_CHARACTERS
        }

        val digitCount = trimmed.count(Char::isDigit)
        if (digitCount !in MIN_DIGITS..MAX_DIGITS) return PhoneValidation.INVALID_LENGTH
        return PhoneValidation.VALID
    }
}
