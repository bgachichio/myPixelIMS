// Compile-time stand-ins for 6 hidden framework types (build sheet M10). Consumers use
// compileOnly, so nothing here is packaged: at run time the real framework classes are used.
// Replaces upstream's patched android.jar.
plugins { alias(libs.plugins.android.library) }
android {
    namespace = "org.gachichio.pixelims.stubs"
    compileSdk = 37
    defaultConfig { minSdk = 34 }
}
