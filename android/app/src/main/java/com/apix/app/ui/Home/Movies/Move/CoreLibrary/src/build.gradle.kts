import com.codingfeline.buildkonfig.compiler.FieldSpec

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    alias(libs.plugins.kotlin.serialization)
    id("com.android.library")
    alias(libs.plugins.buildkonfig)
}

kotlin {
    androidTarget {
        compilations.all {
            kotlinOptions {
                jvmTarget = "17"
                freeCompilerArgs = freeCompilerArgs + "-Xexpect-actual-classes"
            }
        }
        publishLibraryVariants("debug", "release")
    }

    jvm {
        compilations.all {
            kotlinOptions {
                jvmTarget = "17"
                freeCompilerArgs = freeCompilerArgs + "-Xexpect-actual-classes"
            }
        }
    }

    sourceSets {
        all {
            languageSettings {
                optIn("com.lagradost.cloudstream3.InternalAPI")
                optIn("com.lagradost.cloudstream3.Prerelease")
            }
        }

        val commonMain by getting {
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
                implementation(libs.nicehttp)
                implementation(libs.rhino)
                implementation(libs.tmdb.java)
                implementation(libs.bundles.cryptography)
                implementation("me.xdrop:fuzzywuzzy:1.4.0")
            }
        }

        val jvmCommonMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.newpipeextractor)
            }
        }

        val androidMain by getting {
            dependsOn(jvmCommonMain)
        }

        val jvmMain by getting {
            dependsOn(jvmCommonMain)
        }
    }
}

android {
    namespace = "com.lagradost.api"
    compileSdk = 34
    defaultConfig {
        minSdk = 23
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

buildkonfig {
    packageName = "com.lagradost.api"
    exposeObjectWithName = "BuildConfig"
    defaultConfigs {
        buildConfigField(FieldSpec.Type.STRING, "MDL_API_KEY", System.getenv("MDL_KEY") ?: "")
        buildConfigField(FieldSpec.Type.STRING, "TRAKT_CLIENT_ID", System.getenv("TRAKT_CLIENT_ID") ?: "")
    }
}
