package `in`.ac.soet.connect.ads

/** Maximum time the first-open Library full-screen ad overlay may remain visible. */
const val LIBRARY_AD_MAX_DURATION_SECONDS = 5

/**
 * In-memory, process/session-scoped guard for the first-open Library full-screen ad.
 *
 * Nothing is persisted to disk, so a new app launch resets the session and the overlay can show
 * again once. Within the same session only the first call returns true; switching tabs or
 * recomposing must not re-trigger the overlay.
 */
class LibraryAdSession {

    private var consumed = false

    val hasShown: Boolean
        get() = consumed

    fun consumeFirstOpen(): Boolean {
        if (consumed) return false
        consumed = true
        return true
    }
}
