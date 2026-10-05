plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    alias(libs.plugins.kotlin.serialization)
}

android {
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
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

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=com.lagradost.cloudstream3.Prerelease",
            "-opt-in=com.lagradost.cloudstream3.InternalAPI",
            "-opt-in=com.lagradost.cloudstream3.UnsafeSSL",
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=kotlin.ExperimentalStdlibApi",
            "-opt-in=kotlin.io.encoding.ExperimentalEncodingApi",
            "-opt-in=kotlin.uuid.ExperimentalUuidApi",
            "-opt-in=kotlin.time.ExperimentalTime",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
            "-opt-in=dev.whyoleg.cryptography.DelicateCryptographyApi"
        )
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
    implementation(libs.cryptography.core)
    implementation(libs.cryptography.provider.optimal)
    implementation("me.xdrop:fuzzywuzzy:1.4.0")
}
