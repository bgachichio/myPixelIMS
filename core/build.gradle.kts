// Pure Kotlin: the allowlist, the 11 controls, the presets, the broker contract and the
// safety-net rules. No Android types, so every rule is unit tested on the JVM (T5, T16, T36).
plugins { alias(libs.plugins.kotlin.jvm) }
kotlin { jvmToolchain(17) }
dependencies { testImplementation(libs.junit) }
