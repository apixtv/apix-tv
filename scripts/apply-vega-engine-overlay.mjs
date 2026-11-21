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

writeFileSync(marker, new Date().toISOString() + "\n");
console.log("Applied APiX Vega integration overlay (" + patch.length + " bytes, " + parts.length + " parts).");
