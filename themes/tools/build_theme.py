#!/usr/bin/env python3
"""Packs a theme source folder into an APiX theme ZIP (schema v1).

  python3 themes/tools/build_theme.py themes/src/<name> themes/dist/<name>.zip [--sign key.pem --key-id <id>]

Writes integrity/checksums.json (sha256 of every other file), fills asset byte sizes and image
dimensions into manifest.json, and optionally signs checksums.json with an Ed25519 private key.
Never commit private keys; keep them offline or in CI secrets.
"""
import argparse, hashlib, json, os, struct, sys, zipfile, base64

def png_size(b):
    if b[:8] == b'\x89PNG\r\n\x1a\n': return struct.unpack('>II', b[16:24])
    return None

def jpeg_size(b):
    i = 2
    while i < len(b):
        if b[i] != 0xFF: return None
        m = b[i + 1]
        if m in (0xC0, 0xC1, 0xC2):
            h, w = struct.unpack('>HH', b[i + 5:i + 9]); return (w, h)
        i += 2 + struct.unpack('>H', b[i + 2:i + 4])[0]
    return None

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('src'); ap.add_argument('out')
    ap.add_argument('--sign'); ap.add_argument('--key-id')
    a = ap.parse_args()
    src = a.src.rstrip('/')
    man_path = os.path.join(src, 'manifest.json')
    man = json.load(open(man_path, encoding='utf-8'))
    for asset in man.get('assets', []):
        b = open(os.path.join(src, asset['path']), 'rb').read()
        asset['bytes'] = len(b)
        if asset['type'] != 'font':
            wh = png_size(b) or jpeg_size(b)
            if not wh: sys.exit(f"cannot read image size: {asset['path']}")
            asset['width'], asset['height'] = wh
    man.setdefault('integrity', {})['checksums'] = 'integrity/checksums.json'
    if a.sign:
        man['integrity']['signature'] = 'integrity/signature.ed25519'
        man['integrity']['publisherKeyId'] = a.key_id
        man['integrity']['algorithm'] = 'ed25519'
    else:
        for k in ('signature', 'publisherKeyId', 'algorithm'): man['integrity'].pop(k, None)
    files = {}
    for root, _, names in os.walk(src):
        for n in sorted(names):
            p = os.path.join(root, n); rel = os.path.relpath(p, src).replace(os.sep, '/')
            if rel.startswith('integrity/') or n.startswith('.'): continue
            files[rel] = open(p, 'rb').read()
    files['manifest.json'] = (json.dumps(man, ensure_ascii=False, indent=2) + '\n').encode()
    sums = {'algorithm': 'sha256', 'files': {k: hashlib.sha256(v).hexdigest() for k, v in sorted(files.items())}}
    if a.sign: sums['publisherKeyId'] = a.key_id
    sums_bytes = (json.dumps(sums, indent=2, sort_keys=True) + '\n').encode()
    files['integrity/checksums.json'] = sums_bytes
    if a.sign:
        from cryptography.hazmat.primitives import serialization
        key = serialization.load_pem_private_key(open(a.sign, 'rb').read(), None)
        files['integrity/signature.ed25519'] = base64.b64encode(key.sign(sums_bytes)) + b'\n'
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    with zipfile.ZipFile(a.out, 'w', zipfile.ZIP_DEFLATED) as z:
        for k in sorted(files):
            zi = zipfile.ZipInfo(k, date_time=(2026, 1, 1, 0, 0, 0)); zi.compress_type = zipfile.ZIP_DEFLATED
            zi.external_attr = 0o644 << 16
            z.writestr(zi, files[k])
    print(f"{a.out}: {len(files)} files, {os.path.getsize(a.out)} bytes")

if __name__ == '__main__': main()
