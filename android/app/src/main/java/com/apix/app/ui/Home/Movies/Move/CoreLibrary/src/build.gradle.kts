import com.codingfeline.buildkonfig.compiler.FieldSpec
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // Kotlin Gradle plugin 1.9.22 is already supplied by the APiX host
    // buildscript classpath. Do not request a second version through the
    // version-catalog alias; Gradle cannot compare a plugin already on the
    // classpath with the requested version and reports an unknown version.
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    alias(libs.plugins.buildkonfig)
}

kotlin {
    androidTarget {
        compilations.all {
            compilerOptions.configure {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }
        publishLibraryVariants("debug", "release")
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        all {
            languageSettings {
                optIn("com.lagradost.cloudstream3.InternalAPI")
                optIn("com.lagradost.cloudstream3.Prerelease")
            }
        }
        commonMain.dependencies {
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
        val jvmCommonMain by creating {
            dependsOn(commonMain.get())
            dependencies { implementation(libs.newpipeextractor) }
        }
        androidMain { dependsOn(jvmCommonMain) }
        jvmMain { dependsOn(jvmCommonMain) }
    }
}

android {
    namespace = "com.lagradost.api"
    compileSdk = 34
    defaultConfig {
        minSdk = 24
        targetSdk = 34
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
