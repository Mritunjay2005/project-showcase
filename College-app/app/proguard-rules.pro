# Project-specific ProGuard / R8 rules.
# Release minification is currently disabled (isMinifyEnabled = false), so no shrinking rules are
# active yet. Room, OkHttp, WorkManager, Compose and Google Mobile Ads ship consumer rules; if
# minification is enabled later, build/test a release artifact and add only the keep rules needed
# for this app's reflective/entry-point classes.
