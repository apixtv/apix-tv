#!/usr/bin/env bash
# Shared by every Apple build job: generate the project and inject secrets/config.
set -euo pipefail
cd "$(dirname "$0")/.."
command -v xcodegen >/dev/null || brew install xcodegen
xcodegen generate

mkdir -p APiXTV/Services
cat > APiXTV/Services/AppSecrets.swift <<SWIFT
import Foundation

enum AppSecrets {
    static let externalKey = "${EXTERNAL_KEY:-}"
    static let internalKey = "${INTERNAL_KEY:-}"
}
SWIFT

PLIST="APiXTV/Info.plist"
set_or_add() {
  local key="$1"; local val="$2"
  if [ -z "$val" ]; then echo "Skipping $key (empty)"; return; fi
  /usr/libexec/PlistBuddy -c "Set :$key $val" "$PLIST" 2>/dev/null \
    || /usr/libexec/PlistBuddy -c "Add :$key string $val" "$PLIST"
  echo "Injected $key"
}
set_or_add APIX_CLOUD_URL "${CLOUD_URL:-}"
set_or_add APIX_CLOUD_ANON_KEY "${CLOUD_ANON_KEY:-}"
set_or_add APIX_WORKER_URL "${WORKER_URL:-}"
