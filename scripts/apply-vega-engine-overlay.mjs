import { execFileSync } from "node:child_process";
import { existsSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { gunzipSync } from "node:zlib";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const partsDirectory = join(root, "android", "vega-engine-overlay.parts");
const marker = join(root, "android", ".vega-engine-overlay-applied");

if (existsSync(marker)) {
  console.log("APiX Vega overlay already applied in this workspace.");
  process.exit(0);
}

const parts = readdirSync(partsDirectory)
  .filter((name) => /^\d{2}\.b64$/.test(name))
  .sort();

if (parts.length !== 15) {
  throw new Error("Expected 15 Vega overlay parts, found " + parts.length + ": " + parts.join(", "));
}

const encoded = parts.map((name) => readFileSync(join(partsDirectory, name), "utf8").trim()).join("");
const patch = gunzipSync(Buffer.from(encoded, "base64"));
const patchText = patch.toString("utf8");
const changedPaths = patchText.split("\n").filter((line) => line.startsWith("diff --git "));
console.log("Vega overlay files (" + changedPaths.length + "): " + changedPaths.join(" | "));
if (patch.length < 100000 || !patchText.startsWith("diff --git ")) {
  throw new Error("Vega overlay payload is incomplete or invalid.");
}

const patchPath = join(tmpdir(), "apix-vega-engine-" + process.pid + ".patch");
writeFileSync(patchPath, patch);

try {
  execFileSync("git", ["apply", "--verbose", "--exclude=android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/UniversalExtractor.kt", "--check", patchPath], { cwd: root, stdio: "inherit" });
  execFileSync("git", ["apply", "--whitespace=nowarn", "--exclude=android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/UniversalExtractor.kt", patchPath], { cwd: root, stdio: "inherit" });
} catch (error) {
  throw new Error("Vega overlay could not be applied cleanly to this checkout. See git apply output.", { cause: error });
}

// The overlay originally referenced a Cronet coordinate that is not published
// as cronet-bundled. The Google Maven repository publishes the bundled artifact
// at 500.1.0; fail fast if the overlay unexpectedly changes its dependency.
const appGradlePath = join(root, "android", "app", "build.gradle");
let appGradle = readFileSync(appGradlePath, "utf8");
const unavailableCronet = "org.chromium.net:cronet-bundled:143.7445.0";
const publishedCronet = "org.chromium.net:cronet-bundled:500.1.0";
if (appGradle.includes(unavailableCronet)) {
  appGradle = appGradle.replace(unavailableCronet, publishedCronet);
  writeFileSync(appGradlePath, appGradle);
  console.log("Corrected Cronet dependency to published Google Maven version 500.1.0.");
} else if (!appGradle.includes(publishedCronet)) {
  throw new Error("Vega overlay does not contain the expected published Cronet dependency.");
}


function replaceExactly(relativePath, before, after, label) {
  const path = join(root, relativePath);
  let source = readFileSync(path, "utf8");
  if (source.includes(after)) {
    console.log("Compile fix already present: " + label);
    return;
  }
  if (!source.includes(before)) {
    throw new Error("Expected source fragment not found while applying compile fix: " + label);
  }
  source = source.replace(before, after);
  writeFileSync(path, source);
  console.log("Applied Kotlin compile fix: " + label);
}

// Kotlin/OkHttp compatibility fixes discovered by the first real Android compile.
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/CronetProviderTransport.kt",
  'import okhttp3.Cookie\n',
  'import okhttp3.Cookie\nimport okhttp3.HttpUrl.Companion.toHttpUrlOrNull\n',
  "OkHttp URL parsing extension import"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/CronetProviderTransport.kt",
  "Cookie.parseAll(currentUrl, setCookies)",
  'Cookie.parseAll(currentUrl, okhttp3.Headers.Builder().apply { setCookies.forEach { add("Set-Cookie", it) } }.build())',
  "Cookie.parseAll Headers argument"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/CronetProviderTransport.kt",
  "okhttp3.HttpUrl.parse(BuildConfig.WORKER_URL)",
  "BuildConfig.WORKER_URL.toHttpUrlOrNull()",
  "OkHttp HttpUrl parser"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRuntime.kt",
  "import kotlin.coroutines.CancellableContinuation",
  "import kotlinx.coroutines.CancellableContinuation",
  "CancellableContinuation package"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  '    // Surface Vega intro/recap/ending markers in the actual native player. The selected\n    // quality owns its intervals, so switching servers never applies another stream\'s markers.\n',
  '    var resolvedConfig by remember { mutableStateOf(config) }\n\n    // Surface Vega intro/recap/ending markers in the actual native player. The selected\n    // quality owns its intervals, so switching servers never applies another stream\'s markers.\n',
  "Declare resolved player config before skip-marker state"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "val downloaded = withContext(Dispatchers.IO) {",
  "val downloaded: ByteArray = withContext(Dispatchers.IO) {",
  "Declare downloaded Widevine certificate as ByteArray using the block result"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "downloaded.toString(Charsets.US_ASCII)",
  "String(downloaded, Charsets.US_ASCII)",
  "Convert Widevine certificate bytes to ASCII text"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "var redirects = 0\n        while (true) {",
  "var redirects = 0\n        var downloadedBytes: ByteArray? = null\n        while (downloadedBytes == null) {",
  "Make certificate download loop return a concrete ByteArray"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "return@withContext bytes",
  "downloadedBytes = bytes",
  "Store successful Widevine response bytes before leaving the loop"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "            }\n        }\n    }\n    val certificate = if (drm.base64Certificate) {",
  "            }\n        }\n        downloadedBytes ?: throw java.io.IOException(\"Widevine certificate response did not produce bytes\")\n    }\n    val certificate = if (drm.base64Certificate) {",
  "Return downloaded certificate bytes as withContext result"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderManifest.kt",
  `        require(entries.size <= MAX_MANIFEST_ENTRIES) { "Vega manifest exceeds the supported entry limit" }
        return entries.asSequence()`,
  `        require(entries.size <= MAX_MANIFEST_ENTRIES) { "Vega manifest exceeds the supported entry limit" }
        require(entries.filter { includeDisabled || !it.disabled }.all { it.value.matches(validId) }) { "Vega provider identifier contains unsafe characters" }
        return entries.asSequence()`,
  "Reject unsafe enabled provider identifiers instead of silently dropping them"
);
// The skip-marker block needs resolvedConfig before its first use. The original
// declaration remains later in PlayerScreen, so keep only the first declaration.
{
  const playerPath = join(root, "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt");
  let playerSource = readFileSync(playerPath, "utf8");

  const declarationLine = "    var resolvedConfig by remember { mutableStateOf(config) }";
  const sourceLines = playerSource.split(/\r?\n/);
  const normalizedLines = [];
  let keptFirst = false;
  let removedDuplicates = 0;
  for (const line of sourceLines) {
    if (line === declarationLine) {
      if (keptFirst) {
        removedDuplicates += 1;
        continue;
      }
      keptFirst = true;
    }
    normalizedLines.push(line);
  }
  if (!keptFirst) {
    throw new Error("PlayerScreen resolvedConfig declaration missing after Vega integration.");
  }
  if (removedDuplicates > 0) {
    playerSource = normalizedLines.join("\n");
    writeFileSync(playerPath, playerSource);
    console.log("Removed " + removedDuplicates + " duplicate resolvedConfig declarations; kept the early declaration.");
  } else {
    console.log("PlayerScreen resolvedConfig declaration count is valid.");
  }
}

for (const relativePath of [
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRepository.kt",
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRuntime.kt",
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderSettingsRepository.kt",
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/ui/settings/VegaProviderSettingsScreen.kt",
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/player/ApixUnifiedPlayback.kt",
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/data/PlaybackModels.kt",
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/data/ApixViewModel.kt",
  "android/app/src/main/java/com/apix/app/ApixApplication.kt"
]) {
  const inspectedPath = join(root, relativePath);
  if (existsSync(inspectedPath)) {
    console.log("===== APiX_VEGA_DIAGNOSTIC_BEGIN " + relativePath + " =====");
    console.log(readFileSync(inspectedPath, "utf8"));
    console.log("===== APiX_VEGA_DIAGNOSTIC_END " + relativePath + " =====");
  }
}

writeFileSync(marker, new Date().toISOString() + "\n");
console.log("Applied APiX Vega integration overlay (" + patch.length + " bytes, " + parts.length + " parts).");
