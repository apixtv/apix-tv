// Settings rows that are safe to ship inside app bundles / exported JSON.
// The apps' bundle key is embedded in the apps, so anything in a bundle is effectively public:
// VIP accounts, the gate master code and the dashboard's tokens must never be in it.
export const PRIVATE_SETTING_KEYS = new Set([
  'vip_access_accounts',
  'security_config',
  'cloudflare_config',
]);

async function sha256Hex(text: string): Promise<string> {
  const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return Array.from(new Uint8Array(buf)).map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** Drops private keys; gateConfig keeps everything except bypassCode, replaced by bypassHash
 *  (SHA-256 of the trimmed, lower-cased code — same as get_public_gate_config()). */
export async function publicSettings<T extends { key?: string; value?: unknown }>(rows: T[]): Promise<T[]> {
  const out: T[] = [];
  for (const row of rows ?? []) {
    const key = String(row?.key ?? '');
    if (PRIVATE_SETTING_KEYS.has(key)) continue;
    if (key === 'gateConfig' && row.value && typeof row.value === 'object') {
      const { bypassCode, ...rest } = row.value as Record<string, unknown>;
      const code = typeof bypassCode === 'string' ? bypassCode.trim().toLowerCase() : '';
      out.push({ ...row, value: { ...rest, bypassHash: code ? await sha256Hex(code) : '' } });
      continue;
    }
    out.push(row);
  }
  return out;
}
