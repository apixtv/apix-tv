package com.apix.theme.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ThemeEngineTest {
    private val caps = setOf("input.touch", "input.remote", "player.pip", "player.hdrLayer")

    private fun distDir(): File {
        var d: File? = File("").absoluteFile
        while (d != null) { val f = File(d, "themes/dist"); if (f.isDirectory) return f; d = d.parentFile }
        error("themes/dist not found")
    }
    private fun tmp(): File = kotlin.io.path.createTempDirectory("theme-test").toFile()
    private fun repo(root: File = tmp(), keys: Map<String, ByteArray> = emptyMap(), allowUntrusted: Boolean = true) =
        ThemeRepository(root, ThemePlatform.ANDROID, { caps }, ThemeIntegrity.TrustStore(keys, allowUntrusted))

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Builds a package ZIP from in-memory files, adding a correct checksums.json unless told otherwise. */
    private fun zip(files: Map<String, ByteArray>, withChecksums: Boolean = true, sign: ((ByteArray) -> ByteArray)? = null, keyId: String? = null): File {
        val all = LinkedHashMap(files)
        if (withChecksums) {
            val sums = mutableMapOf<String, Any?>("algorithm" to "sha256", "files" to files.mapValues { sha(it.value) })
            if (keyId != null) sums["publisherKeyId"] = keyId
            val bytes = ThemeJson.write(sums).toByteArray()
            all["integrity/checksums.json"] = bytes
            sign?.let { all["integrity/signature.ed25519"] = java.util.Base64.getEncoder().encode(it(bytes)) }
        }
        val f = File.createTempFile("theme", ".zip")
        ZipOutputStream(f.outputStream()).use { z -> all.forEach { (k, v) -> z.putNextEntry(ZipEntry(k)); z.write(v); z.closeEntry() } }
        return f
    }

    private fun manifest(extra: String = "", screens: String = """[{"id":"app.home","file":"screens/home.json"}]""") = """
        {"schemaVersion":1,"themeId":"tv.test.sample","name":"Sample","version":"1.0.0","author":"t","description":"d",
         "runtimeCompatibility":{"minRuntime":"1.0.0"},"targetPlatforms":["all"],"screens":$screens,
         "requiredComponents":["text"],"requiredActions":[],"capabilityRequirements":{"hard":[],"soft":[]},"assets":[],
         "fallbackBehavior":{"missingScreen":"classic"},"integrity":{"checksums":"integrity/checksums.json"}$extra}""".trimIndent()

    private fun home(root: String) = """{"schemaVersion":1,"screen":"app.home","root":$root}"""
    private fun pkg(root: String, man: String = manifest()) = mapOf(
        "manifest.json" to man.toByteArray(), "tokens.json" to "{}".toByteArray(), "screens/home.json" to home(root).toByteArray())

    private fun rejected(r: ThemeImportResult, code: String? = null, contains: String? = null) {
        assertTrue("expected rejection, got $r", r is ThemeImportResult.Rejected)
        r as ThemeImportResult.Rejected
        if (code != null) assertEquals(r.toString(), code, r.code)
        if (contains != null) assertTrue(r.toString(), r.issues.any { contains in it.code || contains in it.message })
    }

    @Test fun bundledThemesImportAndValidate() {
        val r = repo()
        for (name in listOf("cineglass-night", "titanium-day")) {
            val res = r.importZip(File(distDir(), "$name.zip"))
            assertTrue("$name: $res", res is ThemeImportResult.Installed)
        }
        val ids = r.installed().map { it.themeId }.toSet()
        assertEquals(setOf("tv.apix.cineglass-night", "tv.apix.titanium-day"), ids)
        val a = r.load("tv.apix.cineglass-night")!!; val b = r.load("tv.apix.titanium-day")!!
        assertEquals(setOf("app.home", "player.native"), a.screens.keys)
        // The two themes are structurally different, not recolours.
        assertNotEquals(a.screens["app.home"]!!.root.children.map { it.type }, b.screens["app.home"]!!.root.children.map { it.type })
    }

    @Test fun activateRestoreRollbackAndCrashRecovery() {
        val root = tmp(); val r = repo(root)
        r.importZip(File(distDir(), "cineglass-night.zip")); r.importZip(File(distDir(), "titanium-day.zip"))
        assertNull(r.activeId())
        assertTrue(r.activate("tv.apix.cineglass-night").isSuccess)
        assertTrue(r.activate("tv.apix.titanium-day").isSuccess)
        r.rollback("tv.apix.titanium-day")
        assertEquals("tv.apix.cineglass-night", r.activeId())
        r.beginRender("tv.apix.cineglass-night")
        // Simulated crash: a new repository instance (next app start) recovers.
        val again = repo(root)
        assertEquals("tv.apix.cineglass-night", again.recoverFromCrash())
        assertNull(again.activeId())
        again.activate("tv.apix.titanium-day"); again.restoreClassic(); assertNull(again.activeId())
    }

    @Test fun tamperedInstalledThemeFallsBackToClassic() {
        val root = tmp(); val r = repo(root)
        r.importZip(File(distDir(), "titanium-day.zip")); r.activate("tv.apix.titanium-day")
        File(root, "themes/tv.apix.titanium-day/screens/home.json").appendText(" ")
        val fresh = repo(root)
        assertNull(fresh.activePackage()); assertNull(fresh.activeId())
    }

    @Test fun rejectsPathTraversal() = rejected(repo().importZip(zip(mapOf("../evil.json" to "{}".toByteArray()), withChecksums = false)))
    @Test fun rejectsExecutableAndUnknownFiles() {
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text"}""") + ("classes.dex" to "dex\n035".toByteArray()))))
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text"}""") + ("assets/images/x.png" to "#!/bin/sh\n".toByteArray()))))
    }
    @Test fun rejectsMissingOrWrongChecksums() {
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text"}"""), withChecksums = false)))
        val files = pkg("""{"id":"t","type":"text"}""")
        val bad = files + ("integrity/checksums.json" to ThemeJson.write(mapOf("algorithm" to "sha256", "files" to files.mapValues { "00".repeat(32) })).toByteArray())
        rejected(repo().importZip(zip(bad, withChecksums = false)), "CHECKSUM")
    }
    @Test fun rejectsUnknownComponentPropertyActionAndData() {
        rejected(repo().importZip(zip(pkg("""{"id":"w","type":"webView"}"""))), "VALIDATION", "UNKNOWN_COMPONENT")
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text","props":{"onClickJs":"x"}}"""))), "VALIDATION", "UNKNOWN_PROPERTY")
        rejected(repo().importZip(zip(pkg("""{"id":"b","type":"button","on":{"click":{"action":"system.exec"}}}"""))), "VALIDATION", "UNKNOWN_ACTION")
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text","props":{"text":"{{secrets.token}}"}}"""))), "VALIDATION", "UNKNOWN_DATA")
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text","props":{"text":"{{player.title}}"}}"""))), "VALIDATION", "DATA_SCREEN")
        rejected(repo().importZip(zip(pkg("""{"id":"i","type":"image","props":{"src":"https://tracker.example/x.png"}}"""))), "VALIDATION")
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text","props":{"text":"{{home.time | eval:'1'}}"}}"""))), "VALIDATION", "BINDING")
    }
    @Test fun rejectsDuplicateJsonKeysAndUnknownManifestFields() {
        rejected(repo().importZip(zip(pkg("""{"id":"t","id":"u","type":"text"}"""))))
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text"}""", manifest(""","script":"x"""")))), "VALIDATION", "UNKNOWN_FIELD")
    }
    @Test fun rejectsTooDeepTrees() {
        var n = """{"id":"leaf","type":"text"}"""
        repeat(60) { n = """{"id":"b$it","type":"box","children":[$n]}""" }
        rejected(repo().importZip(zip(pkg(n))))
    }

    @Test fun ed25519Rfc8032Vector() {
        val pk = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val sig = hex("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b")
        assertTrue(Ed25519.verify(pk, ByteArray(0), sig))
        sig[0] = (sig[0].toInt() xor 1).toByte()
        assertFalse(Ed25519.verify(pk, ByteArray(0), sig))
    }

    @Test fun signedPackagesAreVerified() {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val raw = kp.public.encoded.takeLast(32).toByteArray()
        val signer: (ByteArray) -> ByteArray = { b -> Signature.getInstance("Ed25519").run { initSign(kp.private); update(b); sign() } }
        val files = pkg("""{"id":"t","type":"text","props":{"text":"{{home.time}}"}}""")
        val good = repo(keys = mapOf("apix-1" to raw), allowUntrusted = false).importZip(zip(files, sign = signer, keyId = "apix-1"))
        assertTrue("$good", good is ThemeImportResult.Installed && good.theme.trust == ThemeTrust.TRUSTED_PUBLISHER)
        // Same files, signature from another key → invalid, always rejected.
        val other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val bad = zip(files, sign = { b -> Signature.getInstance("Ed25519").run { initSign(other.private); update(b); sign() } }, keyId = "apix-1")
        rejected(repo(keys = mapOf("apix-1" to raw)).importZip(bad), "SIGNATURE_INVALID")
        // Unsigned → refused in "trusted publishers only" mode.
        rejected(repo(keys = mapOf("apix-1" to raw), allowUntrusted = false).importZip(zip(files)), "SIGNATURE_REQUIRED")
    }

    @Test fun bindingsConditionsAndVariants() {
        val data = ThemeDataScope { p -> mapOf("player.position" to 75_000L, "player.title" to "Dune", "player.speed" to 1.25f)[p] }
        assertEquals("01:15", ThemeBinding.resolve("{{player.position | time}}", data))
        assertEquals("▶ Dune", ThemeBinding.resolve("▶ {{player.title}}", data))
        assertEquals("x", ThemeBinding.resolve("{{player.missing | default:'x'}}", data))
        val env = ThemeEnvironment(ThemePlatform.ANDROID, "tv", 960, 540, true, false, true, caps)
        assertTrue(ThemeConditions.eval(mapOf("eq" to listOf("player.speed", 1.25)), env, data) { false })
        assertTrue(ThemeConditions.eval(mapOf("all" to listOf(mapOf("formFactor" to "tv"), mapOf("orientation" to "landscape"))), env, data) { false })
        assertFalse(ThemeConditions.eval(mapOf("action" to "player.openEpisodes"), env, data) { false })
    }

    // ── Runtime 1.3: partial themes ──────────────────────────────────────────────────────
    private val twoScreens = """[{"id":"app.home","file":"screens/home.json"},{"id":"notifications","file":"screens/notifications.json"}]"""
    private fun screenFile(id: String, root: String) = """{"schemaVersion":1,"screen":"$id","root":$root}""".toByteArray()

    @Test fun brokenScreenIsSkippedWhileTheRestOfTheThemeInstalls() {
        val r = repo()
        val files = mapOf(
            "manifest.json" to manifest(screens = twoScreens).toByteArray(), "tokens.json" to "{}".toByteArray(),
            "screens/home.json" to home("""{"id":"t","type":"text","props":{"text":"ok"}}""").toByteArray(),
            "screens/notifications.json" to screenFile("notifications", """{"id":"x","type":"noSuchComponent"}"""),
        )
        val res = r.importZip(zip(files))
        assertTrue("$res", res is ThemeImportResult.Installed)
        val pkg = r.load("tv.test.sample")!!
        assertEquals(setOf("app.home"), pkg.screens.keys)
    }

    @Test fun rejectPolicyStillRejectsABrokenScreen() {
        val man = manifest(screens = twoScreens).replace("\"missingScreen\":\"classic\"", "\"missingScreen\":\"reject\"")
        val files = mapOf(
            "manifest.json" to man.toByteArray(), "tokens.json" to "{}".toByteArray(),
            "screens/home.json" to home("""{"id":"t","type":"text","props":{"text":"ok"}}""").toByteArray(),
            "screens/notifications.json" to screenFile("notifications", """{"id":"x","type":"noSuchComponent"}"""),
        )
        rejected(repo().importZip(zip(files)))
    }

    @Test fun themeWithNoUsableScreenIsRejectedWithTheRealReason() {
        rejected(repo().importZip(zip(pkg("""{"id":"x","type":"noSuchComponent"}"""))))
    }

    @Test fun screenFromANewerRuntimeIsIgnoredNotFatal() {
        val screens = """[{"id":"app.home","file":"screens/home.json"},{"id":"future.screen","file":"screens/future.json"}]"""
        val files = pkg("""{"id":"t","type":"text","props":{"text":"ok"}}""", manifest(screens = screens)) +
            ("screens/future.json" to screenFile("future.screen", """{"id":"t","type":"text"}"""))
        val res = repo().importZip(zip(files))
        assertTrue("$res", res is ThemeImportResult.Installed)
    }

    @Test fun manifestAndSecurityProblemsStayFatalInPartialMode() {
        // Bad manifest field and tampered checksums are never isolated to one screen.
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text"}""", manifest(extra = ""","bogus":1""")))))
        rejected(repo().importZip(zip(pkg("""{"id":"t","type":"text"}"""), withChecksums = false)))
    }

    @Test fun crashInOneScreenDisablesOnlyThatScreen() {
        val root = tmp(); val r = repo(root)
        r.importZip(File(distDir(), "cineglass-night.zip"))
        assertTrue(r.activate("tv.apix.cineglass-night").isSuccess)
        r.beginRender("tv.apix.cineglass-night", "app.home"); r.confirmRender("tv.apix.cineglass-night", "app.home")
        r.beginRender("tv.apix.cineglass-night", "player.native") // never confirmed: the process died
        val again = repo(root)
        assertEquals("tv.apix.cineglass-night", again.recoverFromCrash())
        assertEquals("theme stays active", "tv.apix.cineglass-night", again.activeId())
        assertEquals(setOf("player.native"), again.disabledScreens("tv.apix.cineglass-night"))
        // The last remaining screen crashing too rolls the whole theme back.
        again.beginRender("tv.apix.cineglass-night", "app.home")
        val third = repo(root)
        third.recoverFromCrash()
        assertNull(third.activeId())
        // Activating again gives every screen a new chance.
        assertTrue(third.activate("tv.apix.cineglass-night").isSuccess)
        assertTrue(third.disabledScreens("tv.apix.cineglass-night").isEmpty())
    }
}
