import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    // Networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // JSON
    implementation("org.json:json:20240303")
    // Same parsing libs as the Android movie engines (shared code in com.apix.app.ui.Home)
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("org.jsoup:jsoup:1.17.2")
    // androidx.lifecycle.ViewModel / viewModelScope for the shared movie ViewModel
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel:2.8.4")

    // Image loading for Compose Desktop
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")

    // JCEF — Chromium Embedded Framework
    implementation("me.friwi:jcefmaven:127.3.1")

    // VLCJ
    implementation("uk.co.caprica:vlcj:4.8.3")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")

    // Windows registry access
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")

    testImplementation(kotlin("test"))
}

// ── Bake white-label config into the packaged app ──────────────────────────
// End users don't have WORKER_URL / CLOUD_* / X_DP_K in their environment, so
// we snapshot them from the CI env into a bundled resource at build time. The
// runtime loader (ApixConfig) still lets a local env var override for testing.
val apixConfigDir = layout.buildDirectory.dir("generated/apixConfig")
// One version number for the installer and the in-app updater (Settings → Windows update in the panel).
// CI can override it with APIX_VERSION; MSI needs MAJOR.MINOR.BUILD digits.
val apixAppVersion: String = (System.getenv("APIX_VERSION")?.takeIf { it.matches(Regex("""\d+\.\d+\.\d+""")) }
    ?: (findProperty("apixVersion") as String?) ?: "1.0.0")
val generateApixConfig by tasks.registering {
    outputs.dir(apixConfigDir)
    inputs.property("appVersion", apixAppVersion)
    outputs.upToDateWhen { false }
    doLast {
        val f = apixConfigDir.get().file("apix_config.properties").asFile
        f.parentFile.mkdirs()
        fun env(k: String) = (System.getenv(k) ?: "").replace("\n", "").trim()
        f.writeText(
            "WORKER_URL=${env("WORKER_URL")}\n" +
            "CLOUD_URL=${env("CLOUD_URL")}\n" +
            "CLOUD_ANON_KEY=${env("CLOUD_ANON_KEY")}\n" +
            "ENCRYPTION_SECRET_KEY=${env("ENCRYPTION_SECRET_KEY")}\n" +
            "X_DP_K=${env("X_DP_K")}\n" +
            "APP_VERSION=$apixAppVersion\n"
        )
    }
}
sourceSets["main"].resources.srcDir(apixConfigDir)
tasks.named("processResources") { dependsOn(generateApixConfig) }

compose.desktop {
    application {
        mainClass = "com.apix.pc.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "APiX TV"
            packageVersion = apixAppVersion
            description = "APiX TV — Official Windows Desktop client for streaming live channels."
            copyright = "© 2026 APiX. All rights reserved."
            vendor = "APiX Media"
            
            // حل مشكلة ملف الترخيص (تجاهله إن لم يوجد)
            val license = project.rootProject.file("LICENSE.txt")
            if (license.exists()) {
                licenseFile.set(license)
            }

            windows {
                menuGroup = "APiX"
                upgradeUuid = "6951EAA2-1264-4A1A-A86D-817E462202C7"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                // Installer, Start-menu shortcut and .exe use the Android launcher icon.
                iconFile.set(project.file("icons/apix.ico"))
            }

            modules("java.sql", "jdk.unsupported", "java.naming", "jdk.httpserver")

            // libVLC (libvlc.dll, libvlccore.dll, plugins/) is downloaded by CI into
            // resources/windows/vlc and shipped inside the installer, so playback never
            // depends on a VLC install on the user's PC.
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
        }

        // استدعاء بصمة التطبيق الممررة من GitHub Secrets
        val appFingerprint = System.getenv("APP_FINGERPRINT")

        // إذا كان السيكرت موجوداً (ليس فارغاً)، سنقوم بتشغيل سكربت التوقيع
        if (!appFingerprint.isNullOrBlank()) {
            afterEvaluate {
                tasks.findByName("packageMsi")?.doLast {
                    val signScript = project.rootProject.file("windows/sign-self.ps1")
                    if (signScript.exists() && System.getProperty("os.name").lowercase().contains("win")) {
                        project.exec {
                            // نمرر الـ appFingerprint كـ Argument لسكربت الباورشيل
                            commandLine("powershell.exe", "-ExecutionPolicy", "Bypass", "-File", signScript.absolutePath, appFingerprint)
                            isIgnoreExitValue = true
                        }
                    }
                }
                // تكرار نفس العملية للـ EXE إذا كان السكربت يوقع الـ EXE أيضاً
                tasks.findByName("packageExe")?.doLast {
                    val signScript = project.rootProject.file("windows/sign-self.ps1")
                    if (signScript.exists() && System.getProperty("os.name").lowercase().contains("win")) {
                        project.exec {
                            commandLine("powershell.exe", "-ExecutionPolicy", "Bypass", "-File", signScript.absolutePath, appFingerprint)
                            isIgnoreExitValue = true
                        }
                    }
                }
            }
        }
    }
}
