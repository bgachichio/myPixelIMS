// The app: Compose UI, the safety net, jobs and receivers. Never references rikka.shizuku
// directly (scripts/checks.sh T25); every privileged call goes through :privileged.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "org.gachichio.pixelims"
    compileSdk = 37
    defaultConfig {
        applicationId = "org.gachichio.pixelims"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Unsigned on purpose: scripts/sign-and-publish.sh signs on the Lenovo with the offline key.
            signingConfig = null
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.excludes += setOf("META-INF/*.version", "META-INF/*.kotlin_module", "kotlin/**", "DebugProbesKt.bin") }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    androidResources { localeFilters += listOf("en", "sw") }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        // Style-only suggestions; the explicit SharedPreferences calls read clearer in Store.kt.
        disable += "UseKtx"
    }
}
// Lock what ships, so osv-scanner checks the APK's own dependencies (app/gradle.lockfile).
configurations.matching { it.name == "releaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}
dependencies {
    implementation(project(":privileged"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
}
