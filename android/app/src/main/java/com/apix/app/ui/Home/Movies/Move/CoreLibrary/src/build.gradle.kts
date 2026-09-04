plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.lagradost.api"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = 23
        buildConfigField("String", "MDL_API_KEY", "\"${System.getenv("MDL_KEY") ?: ""}\"")
        buildConfigField("String", "TRAKT_CLIENT_ID", "\"${System.getenv("TRAKT_CLIENT_ID") ?: ""}\"")
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("androidMain/AndroidManifest.xml")
            java.srcDirs(
                "commonMain/kotlin",
                "jvmCommonMain/kotlin",
                "androidMain/kotlin"
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        // Some engine dependencies (NiceHttp / OkHttp 5.x) publish Kotlin 2.2+
        // metadata. The host toolchain is Kotlin 1.9.x, so allow reading them.
        freeCompilerArgs += listOf("-Xmulti-platform", "-Xskip-metadata-version-check")
    }

}

dependencies {
    implementation(libs.annotation)
    implementation(libs.jackson.module.kotlin)
    implementation(libs.jsoup)
    implementation(libs.kotlinx.atomicfu)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ksoup)
    implementation(libs.ktor.http)
    implementation(libs.newpipeextractor)
    implementation(libs.nicehttp)
    implementation(libs.rhino)
    implementation(libs.tmdb.java)
    // Keep the 0.3.1 API used by the imported extractors, but select its
    // concrete JVM/Android provider; provider-optimal starts at 0.5.0.
    implementation(libs.cryptography.core)
    implementation("dev.whyoleg.cryptography:cryptography-provider-jdk:0.3.1")
    implementation("me.xdrop:fuzzywuzzy:1.4.0")
}
