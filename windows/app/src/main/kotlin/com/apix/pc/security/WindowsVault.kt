package com.apix.pc.security

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinReg
import java.util.Base64

/** Per-user Windows DPAPI store. VIP codes and IPTV credentials never land in plaintext files. */
object WindowsVault {
    private const val REGISTRY = "Software\\APiXTV\\Vault"

    fun put(name: String, value: String) {
        require(name.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) { "Invalid secret name" }
        if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, REGISTRY)) {
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, REGISTRY)
        }
        val protected = Crypt32Util.cryptProtectData(value.toByteArray(Charsets.UTF_8))
        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, REGISTRY, name,
            Base64.getEncoder().encodeToString(protected))
    }

    fun get(name: String): String? = runCatching {
        if (!Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, REGISTRY, name)) return@runCatching null
        val encoded = Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, REGISTRY, name)
        String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(encoded)), Charsets.UTF_8)
            .takeIf { it.isNotBlank() }
    }.getOrNull()

    fun remove(name: String) {
        runCatching {
            if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, REGISTRY, name)) {
                Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, REGISTRY, name)
            }
        }
    }
}
