plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.lagradost.cloudstream3"

    sourceSets {
        getByName("main") {
            // Player subtree is intentionally deleted; the unified APiX player
            // (com.apix.app.PlayerActivity) handles playback through
            // ApixUnifiedPlayback.
            java.srcDirs(
                "../Plugs",
                "../ui",
                "../Core/Shared",
                "../Core/CoreLibraryCompat/src/main/java"
            )
        }
    }

    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("long", "BUILD_DATE", "${System.currentTimeMillis()}L")
        buildConfigField("String", "SIMKL_CLIENT_ID", "\"${System.getenv("SIMKL_CLIENT_ID") ?: ""}\"")
        buildConfigField("String", "SIMKL_CLIENT_SECRET", "\"${System.getenv("SIMKL_CLIENT_SECRET") ?: ""}\"")
        buildConfigField("String", "MAL_KEY", "\"${System.getenv("MAL_KEY") ?: ""}\"")
        buildConfigField("String", "ANILIST_KEY", "\"${System.getenv("ANILIST_KEY") ?: ""}\"")
        buildConfigField("String", "APIX_WORKER_URL", "\"${System.getenv("APIX_WORKER_URL") ?: ""}\"")
        buildConfigField("String", "APIX_ENCRYPTION_KEY", "\"${System.getenv("APIX_ENCRYPTION_KEY") ?: ""}\"")
        buildConfigField("String", "APIX_HMAC_SECRET", "\"${System.getenv("APIX_HMAC_SECRET") ?: ""}\"")
        buildConfigField("String", "APIX_KEY_SALT", "\"${System.getenv("APIX_KEY_SALT") ?: ""}\"")
        buildConfigField("String", "APIX_TMDB_TOKEN", "\"${System.getenv("APIX_TMDB_TOKEN") ?: ""}\"")
        buildConfigField("String", "APPLICATION_ID", "\"com.apix.app\"")
        buildConfigField("String", "VERSION_NAME", "\"4.7.0\"")
        buildConfigField("String", "FLAVOR", "\"stable\"")
        buildConfigField("int", "VERSION_CODE", "68")
    }
    buildFeatures {
        buildConfig = true
        // Movies UI is pure Compose; legacy XML layouts reference the deleted old player.
        viewBinding = false
        compose = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.addAll(
            "com.lagradost.cloudstream3.InternalAPI",
            "com.lagradost.cloudstream3.Prerelease",
            "kotlin.uuid.ExperimentalUuidApi",
        )
    }
}

dependencies {
    implementation(project(":movies-library"))
    implementation(platform(libs.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.activity.ktx)
    implementation(libs.annotation)
    implementation(libs.appcompat)
    implementation(libs.fragment.ktx)
    implementation(libs.bundles.lifecycle)
    implementation(libs.bundles.navigation)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.preference.ktx)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    // Coil 3.x: the engine image loader (ImageModuleCoil) uses the coil3 API.
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation(libs.coil.compose)
    implementation(libs.bundles.media3)
    implementation(libs.video)
    implementation(libs.anime.db)
    implementation(libs.colorpicker)
    implementation(libs.newpipeextractor)
    implementation(libs.juniversalchardet)
    implementation(libs.shimmer)
    implementation(libs.palette.ktx)
    implementation(libs.tvprovider)
    implementation(libs.overlappingpanels)
    implementation(libs.biometric)
    implementation(libs.previewseekbar.media3)
    implementation(libs.qrcode.kotlin)
    implementation(libs.jsoup)
    implementation(libs.ksoup)
    implementation(libs.rhino)
    implementation(libs.safefile)
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    implementation(libs.conscrypt.android)
    implementation(libs.jackson.module.kotlin)
    // zipline dependency removed — no engine source imports app.cash.zipline
    // and it transitively forces Kotlin 2.x / compileSdk 35 metadata.
    implementation("me.xdrop:fuzzywuzzy:1.4.0")
    implementation(libs.torrentserver)
    implementation(libs.work.runtime.ktx)
    implementation(libs.nicehttp)
}
