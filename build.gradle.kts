plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    // Not applied: puts KGP on the classpath so AGP 9 built-in Kotlin matches the Compose plugin.
    alias(libs.plugins.kotlin.android) apply false
}
