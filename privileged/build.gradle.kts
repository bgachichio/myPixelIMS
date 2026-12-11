// The only module that may reference rikka.shizuku or HiddenApiBypass (build sheet M3, M7 row 3).
// No Compose, no AndroidX, no third-party code but Shizuku-API and HiddenApiBypass; scripts/checks.sh enforces it.
plugins { alias(libs.plugins.android.library) }
android {
    namespace = "org.gachichio.pixelims.privileged"
    compileSdk = 37
    defaultConfig { minSdk = 34 }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    api(project(":core"))
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hiddenapibypass)
    compileOnly(project(":hidden-api-stubs"))
}
