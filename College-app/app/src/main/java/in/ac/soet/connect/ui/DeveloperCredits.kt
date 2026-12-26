package `in`.ac.soet.connect.ui

/**
 * Permanent, non-editable developer credit identity compiled into the native app. These values
 * are independent of website content and cannot be edited by users.
 */
object DeveloperCredits {
    const val DEVELOPER_NAME = "Mritunjay Tiwari"
    const val SUPPORT_EMAIL = "piyushmritunjay@gmail.com"
    const val SPECIAL_THANKS_NAME = "Ayush Anand"

    /** Plain mailto URI used with ACTION_SENDTO; contains no headers or extra payload. */
    fun supportMailtoUri(): String = "mailto:$SUPPORT_EMAIL"
}
