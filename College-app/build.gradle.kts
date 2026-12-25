buildscript {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        // AGP 9.5 constrains KSP to its bundled version. Align KSP with Kotlin 2.3.20.
        classpath("com.google.devtools.ksp:symbol-processing-gradle-plugin:2.3.16")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
