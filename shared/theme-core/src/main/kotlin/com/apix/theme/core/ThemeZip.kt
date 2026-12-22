package com.apix.theme.core

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Bounded, data-only ZIP extraction for theme packages. Same rules on every platform. */
object ThemeZip {
    class Limits(
        val maxArchiveBytes: Long = 32L * 1024 * 1024,
        val maxEntries: Int = 400,
        val maxEntryBytes: Long = 4L * 1024 * 1024,
        val maxJsonBytes: Long = 512L * 1024,
        val maxTotalBytes: Long = 48L * 1024 * 1024,
        val maxRatio: Long = 120,
    )

    class RejectedException(val code: String, message: String) : Exception(message)

    private val NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*(/[A-Za-z0-9][A-Za-z0-9._-]*){0,3}$")
    private val ALLOWED = listOf(
        Regex("^manifest\\.json$"), Regex("^tokens\\.json$"),
        Regex("^screens/[a-z0-9][a-z0-9.-]{0,60}\\.json$"),
        Regex("^assets/(images|icons|fonts)/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\\.(png|jpg|jpeg|webp|ttf|otf)$"),
        Regex("^previews/[a-z0-9-]{1,40}\\.(png|jpg|webp)$"),
        Regex("^integrity/checksums\\.json$"), Regex("^integrity/signature\\.ed25519$"),
    )

    private class CentralEntry(val name: String, val externalAttrs: Long, val flags: Int, val method: Int)

    /** Reads the raw central directory so duplicates and symlink bits are visible (ZipFile hides both). */
    private fun centralDirectory(file: File, limits: Limits): List<CentralEntry> {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            val tail = minOf(len, 65_557L).toInt()
            val buf = ByteArray(tail); raf.seek(len - tail); raf.readFully(buf)
            var eocd = -1
            for (i in tail - 22 downTo 0) if (buf[i] == 0x50.toByte() && buf[i + 1] == 0x4b.toByte() && buf[i + 2] == 5.toByte() && buf[i + 3] == 6.toByte()) { eocd = i; break }
            if (eocd < 0) throw RejectedException("ZIP_FORMAT", "Not a ZIP archive")
            fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
            fun u32(b: ByteArray, o: Int) = (u16(b, o).toLong()) or (u16(b, o + 2).toLong() shl 16)
            val count = u16(buf, eocd + 10)
            val cdSize = u32(buf, eocd + 12); val cdOff = u32(buf, eocd + 16)
            if (count == 0xffff || cdOff == 0xffffffffL) throw RejectedException("ZIP64", "ZIP64 archives are not accepted")
            if (count > limits.maxEntries) throw RejectedException("ZIP_ENTRIES", "Too many entries ($count)")
            if (cdOff + cdSize > len || cdSize > 4L * 1024 * 1024) throw RejectedException("ZIP_FORMAT", "Corrupt central directory")
            val cd = ByteArray(cdSize.toInt()); raf.seek(cdOff); raf.readFully(cd)
            val out = mutableListOf<CentralEntry>(); var p = 0
            repeat(count) {
                if (p + 46 > cd.size || u32(cd, p) != 0x02014b50L) throw RejectedException("ZIP_FORMAT", "Corrupt central directory entry")
                val flags = u16(cd, p + 8); val method = u16(cd, p + 10)
                val nLen = u16(cd, p + 28); val xLen = u16(cd, p + 30); val cLen = u16(cd, p + 32)
                val ext = u32(cd, p + 38)
                val nameBytes = cd.copyOfRange(p + 46, p + 46 + nLen)
                out += CentralEntry(String(nameBytes, Charsets.UTF_8), ext, flags, method)
                p += 46 + nLen + xLen + cLen
            }
            return out
        }
    }

    private fun isAllowed(name: String) = ALLOWED.any { it.matches(name) }

    /** Signature sniffing — the extension is never trusted on its own. */
    fun sniff(name: String, head: ByteArray): String? {
        fun starts(vararg b: Int) = head.size >= b.size && b.indices.all { head[it] == b[it].toByte() }
        // Executable / archive / code formats anywhere in the package are rejected outright.
        if (starts(0x4d, 0x5a)) return "Windows executable (MZ)"
        if (starts(0x7f, 0x45, 0x4c, 0x46)) return "ELF native binary"
        if (starts(0x64, 0x65, 0x78, 0x0a)) return "Android DEX bytecode"
        if (starts(0xca, 0xfe, 0xba, 0xbe)) return "Java class / Mach-O fat binary"
        if (starts(0xcf, 0xfa, 0xed, 0xfe) || starts(0xce, 0xfa, 0xed, 0xfe)) return "Mach-O binary"
        if (starts(0x50, 0x4b, 0x03, 0x04)) return "nested archive (ZIP/JAR/APK/AAB)"
        if (starts(0x00, 0x61, 0x73, 0x6d)) return "WebAssembly module"
        if (starts(0x23, 0x21)) return "script (shebang)"
        val ext = name.substringAfterLast('.').lowercase()
        return when (ext) {
            "json" -> {
                var i = 0
                if (starts(0xef, 0xbb, 0xbf)) i = 3
                while (i < head.size && head[i].toInt().toChar().isWhitespace()) i++
                if (i < head.size && head[i] == '{'.code.toByte() && head.none { it == 0.toByte() }) null else "not a JSON object"
            }
            "png" -> if (starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) null else "not a PNG image"
            "jpg", "jpeg" -> if (starts(0xff, 0xd8, 0xff)) null else "not a JPEG image"
            "webp" -> if (head.size >= 12 && starts(0x52, 0x49, 0x46, 0x46) && String(head, 8, 4, Charsets.US_ASCII) == "WEBP") null else "not a WebP image"
            "ttf" -> if (starts(0x00, 0x01, 0x00, 0x00) || starts(0x74, 0x72, 0x75, 0x65)) null else "not a TrueType font"
            "otf" -> if (starts(0x4f, 0x54, 0x54, 0x4f)) null else "not an OpenType font"
            "ed25519" -> if (head.all { it in 0x20..0x7e || it == 0x0a.toByte() || it == 0x0d.toByte() }) null else "signature must be base64 text"
            else -> "file type not allowed"
        }
    }

    /**
     * Extracts [zip] into [dest] (must be empty/new) after full validation.
     * Returns the SHA-256 of every extracted file, keyed by its package path.
     */
    fun extract(zip: File, dest: File, limits: Limits = Limits()): Map<String, String> {
        if (zip.length() > limits.maxArchiveBytes) throw RejectedException("ZIP_SIZE", "Archive larger than ${limits.maxArchiveBytes / 1024 / 1024} MB")
        val central = centralDirectory(zip, limits)
        val seen = HashSet<String>()
        for (e in central) {
            val n = e.name
            if (n.endsWith("/")) continue
            if (n.startsWith("/") || n.contains('\\') || n.contains(':') || n.split('/').any { it == ".." || it == "." || it.isEmpty() })
                throw RejectedException("ZIP_PATH", "Unsafe path in archive: $n")
            if (n.any { it.code < 0x20 || it.code == 0x7f }) throw RejectedException("ZIP_PATH", "Control characters in entry name")
            if (!NAME.matches(n)) throw RejectedException("ZIP_PATH", "Invalid entry name: $n")
            if (!seen.add(n.lowercase())) throw RejectedException("ZIP_DUPLICATE", "Duplicate or case-colliding entry: $n")
            val unixMode = (e.externalAttrs ushr 16) and 0xF000
            if (unixMode == 0xA000L) throw RejectedException("ZIP_SYMLINK", "Symbolic links are not allowed: $n")
            if (unixMode != 0L && unixMode != 0x8000L) throw RejectedException("ZIP_SPECIAL", "Special file in archive: $n")
            if ((e.flags and 1) != 0) throw RejectedException("ZIP_ENCRYPTED", "Encrypted entries are not allowed")
            if (e.method != 0 && e.method != 8) throw RejectedException("ZIP_METHOD", "Unsupported compression method")
            if (!isAllowed(n)) throw RejectedException("ZIP_FILE_NOT_ALLOWED", "File not allowed in a theme package: $n")
        }
        if ("manifest.json" !in seen) throw RejectedException("ZIP_MANIFEST", "manifest.json missing")
        dest.mkdirs()
        val destCanon = dest.canonicalFile
        var total = 0L
        val hashes = LinkedHashMap<String, String>()
        ZipFile(zip).use { zf ->
            val entries = zf.entries().toList().filter { !it.isDirectory }
            if (entries.size != central.count { !it.name.endsWith("/") }) throw RejectedException("ZIP_FORMAT", "Central directory mismatch")
            for (entry in entries) {
                val name = entry.name
                val out = File(destCanon, name).canonicalFile
                if (!out.path.startsWith(destCanon.path + File.separator)) throw RejectedException("ZIP_SLIP", "Path escapes the package: $name")
                val cap = if (name.endsWith(".json")) limits.maxJsonBytes else limits.maxEntryBytes
                out.parentFile.mkdirs()
                val md = MessageDigest.getInstance("SHA-256")
                var written = 0L
                val head = ByteArray(16); var headLen = 0
                zf.getInputStream(entry).use { ins ->
                    out.outputStream().use { os ->
                        val b = ByteArray(16 * 1024)
                        while (true) {
                            val r = ins.read(b); if (r < 0) break
                            if (headLen < 16) { val c = minOf(16 - headLen, r); System.arraycopy(b, 0, head, headLen, c); headLen += c }
                            written += r; total += r
                            if (written > cap) throw RejectedException("ZIP_ENTRY_SIZE", "Entry too large: $name")
                            if (total > limits.maxTotalBytes) throw RejectedException("ZIP_TOTAL_SIZE", "Expanded package too large")
                            val csize = maxOf(entry.compressedSize, 1L)
                            if (written > 64 * 1024 && written / csize > limits.maxRatio) throw RejectedException("ZIP_BOMB", "Compression ratio too high: $name")
                            md.update(b, 0, r); os.write(b, 0, r)
                        }
                    }
                }
                if (written == 0L) throw RejectedException("ZIP_EMPTY_FILE", "Empty file: $name")
                sniff(name, head.copyOf(headLen))?.let { throw RejectedException("ZIP_CONTENT", "$name: $it") }
                hashes[name] = md.digest().joinToString("") { "%02x".format(it) }
            }
        }
        return hashes
    }
}

/** checksums.json + optional Ed25519 publisher signature. */
object ThemeIntegrity {
    /** keyId → 32-byte Ed25519 public key. Supplied by the host app (trusted publishers). */
    data class TrustStore(val keys: Map<String, ByteArray>, val allowUntrusted: Boolean)

    fun verify(dir: File, hashes: Map<String, String>, trust: TrustStore): ThemeTrust {
        val sumsFile = File(dir, "integrity/checksums.json")
        if (!sumsFile.isFile) throw ThemeZip.RejectedException("INTEGRITY_MISSING", "integrity/checksums.json is required")
        val sums = ThemeJson.parseObject(sumsFile.readText())
        if (sums["algorithm"] != "sha256") throw ThemeZip.RejectedException("INTEGRITY_ALGO", "checksums must use sha256")
        val files = sums["files"].asMap() ?: throw ThemeZip.RejectedException("INTEGRITY_FORMAT", "checksums.files missing")
        val covered = hashes.keys.filter { !it.startsWith("integrity/") }.toSet()
        if (files.keys != covered) {
            val missing = covered - files.keys; val extra = files.keys - covered
            throw ThemeZip.RejectedException("INTEGRITY_COVERAGE", "Checksums do not match package files (unlisted: $missing, absent: $extra)")
        }
        for ((f, h) in files) if ((h as? String)?.lowercase() != hashes[f]) throw ThemeZip.RejectedException("CHECKSUM", "Checksum mismatch: $f")
        val sigFile = File(dir, "integrity/signature.ed25519")
        if (!sigFile.isFile) {
            if (!trust.allowUntrusted) throw ThemeZip.RejectedException("SIGNATURE_REQUIRED", "Only signed themes from trusted publishers are accepted here")
            return ThemeTrust.UNTRUSTED_LOCAL
        }
        val keyId = sums["publisherKeyId"].asStr()
        val sig = runCatching { java.util.Base64.getDecoder().decode(sigFile.readText().trim()) }.getOrNull()
            ?: throw ThemeZip.RejectedException("SIGNATURE_FORMAT", "Signature is not base64")
        val key = keyId?.let { trust.keys[it] }
        if (key == null) {
            if (!trust.allowUntrusted) throw ThemeZip.RejectedException("SIGNATURE_UNKNOWN_KEY", "Theme signed by an unknown publisher")
            return ThemeTrust.UNTRUSTED_LOCAL
        }
        if (!Ed25519.verify(key, sumsFile.readBytes(), sig)) throw ThemeZip.RejectedException("SIGNATURE_INVALID", "Publisher signature is invalid")
        return ThemeTrust.TRUSTED_PUBLISHER
    }

    fun hashDir(dir: File): Map<String, String> {
        val base = dir.canonicalFile
        return base.walkTopDown().filter { it.isFile }.associate { f ->
            val rel = f.canonicalFile.path.removePrefix(base.path + File.separator).replace(File.separatorChar, '/')
            rel to MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        }
    }
}
