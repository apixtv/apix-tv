// Minimal, dependency-free reader for APiX theme ZIP packages (browser only).
// Reads the central directory, then inflates the few entries the panel needs
// (manifest + preview). Full validation (checksums, components, actions,
// security limits) happens in the app's theme engine before anything is applied.

export interface ZipEntry { name: string; method: number; compSize: number; size: number; offset: number }

const MAX_PACKAGE = 64 * 1024 * 1024;
const ALLOWED_ROOTS = ['manifest.json', 'tokens.json', 'screens/', 'assets/', 'previews/', 'integrity/'];

function u16(v: DataView, o: number) { return v.getUint16(o, true); }
function u32(v: DataView, o: number) { return v.getUint32(o, true); }

export function listEntries(buf: ArrayBuffer): ZipEntry[] {
  const v = new DataView(buf);
  let eocd = -1;
  for (let i = buf.byteLength - 22; i >= Math.max(0, buf.byteLength - 65557); i--) {
    if (u32(v, i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) throw new Error('الملف ليس ZIP صالحاً');
  const count = u16(v, eocd + 10);
  let p = u32(v, eocd + 16);
  const dec = new TextDecoder();
  const out: ZipEntry[] = [];
  for (let i = 0; i < count; i++) {
    if (u32(v, p) !== 0x02014b50) throw new Error('فهرس ZIP تالف');
    const method = u16(v, p + 10), compSize = u32(v, p + 20), size = u32(v, p + 24);
    const nl = u16(v, p + 28), el = u16(v, p + 30), cl = u16(v, p + 32), offset = u32(v, p + 42);
    const name = dec.decode(new Uint8Array(buf, p + 46, nl));
    out.push({ name, method, compSize, size, offset });
    p += 46 + nl + el + cl;
  }
  return out;
}

export async function readEntry(buf: ArrayBuffer, e: ZipEntry): Promise<Uint8Array> {
  const v = new DataView(buf);
  if (u32(v, e.offset) !== 0x04034b50) throw new Error('مدخل ZIP تالف');
  const start = e.offset + 30 + u16(v, e.offset + 26) + u16(v, e.offset + 28);
  const raw = new Uint8Array(buf, start, e.compSize);
  if (e.method === 0) return raw.slice();
  if (e.method !== 8) throw new Error('ضغط غير مدعوم');
  const ds = new Blob([raw]).stream().pipeThrough(new DecompressionStream('deflate-raw' as CompressionFormat));
  return new Uint8Array(await new Response(ds).arrayBuffer());
}

export interface ThemeInfo {
  themeId: string; name: string; version: string; author: string; description: string;
  screens: string[]; preview?: Blob; sha256: string; bytes: number;
}

/** Quick structural check so obviously wrong files never reach users. */
export async function inspectTheme(file: File): Promise<ThemeInfo> {
  if (file.size > MAX_PACKAGE) throw new Error('حجم الحزمة أكبر من 64 ميغابايت');
  const buf = await file.arrayBuffer();
  const entries = listEntries(buf);
  for (const e of entries) {
    const n = e.name;
    if (n.startsWith('/') || n.includes('\\') || n.split('/').includes('..')) throw new Error(`مسار غير آمن داخل الحزمة: ${n}`);
    if (!n.endsWith('/') && !ALLOWED_ROOTS.some((r) => (r.endsWith('/') ? n.startsWith(r) : n === r)))
      throw new Error(`ملف غير مسموح داخل الحزمة: ${n}`);
    if (/\.(dex|so|jar|apk|js|mjs|html?|exe|dll|sh|py|class|wasm)$/i.test(n)) throw new Error(`ملف تنفيذي مرفوض: ${n}`);
  }
  const m = entries.find((e) => e.name === 'manifest.json');
  if (!m) throw new Error('الحزمة لا تحتوي manifest.json');
  if (!entries.some((e) => e.name === 'integrity/checksums.json')) throw new Error('الحزمة لا تحتوي integrity/checksums.json');
  let manifest: any;
  try { manifest = JSON.parse(new TextDecoder().decode(await readEntry(buf, m))); } catch { throw new Error('manifest.json غير صالح'); }
  const themeId = String(manifest.themeId ?? '');
  if (!/^[a-z0-9]+(\.[a-z0-9-]+)+$/.test(themeId)) throw new Error('themeId غير صالح في manifest.json');
  if (manifest.schemaVersion !== 1) throw new Error('إصدار المخطط غير مدعوم');
  const screens: string[] = Array.isArray(manifest.screens) ? manifest.screens.map((s: any) => String(s?.id)) : [];
  if (!screens.length) throw new Error('الحزمة لا تعرّف أي شاشة');
  const previewPath = Array.isArray(manifest.previews) ? String(manifest.previews[0] ?? '') : '';
  const pe = entries.find((e) => e.name === previewPath);
  const preview = pe ? new Blob([await readEntry(buf, pe)], { type: previewPath.endsWith('.png') ? 'image/png' : 'image/jpeg' }) : undefined;
  const digest = await crypto.subtle.digest('SHA-256', buf);
  const sha256 = Array.from(new Uint8Array(digest)).map((b) => b.toString(16).padStart(2, '0')).join('');
  return {
    themeId, name: String(manifest.name ?? themeId), version: String(manifest.version ?? '1.0.0'),
    author: String(manifest.author ?? ''), description: String(manifest.description ?? ''),
    screens, preview, sha256, bytes: file.size,
  };
}
