package com.apix.app.security;

import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Base64;

public final class g3 {

    private static final String[] L = {
        "Y29tLmd1b3NoaS5odHRwY2FuYXJ5",
        "Y29tLmd1b3NoaS5odHRwY2FuYXJ5LnByZW1pdW0=",
        "Y29tLm1pbmh1aS5uZXR3b3JrY2FwdHVyZQ==",
        "anAuY28uYmVjYXVzZS5uZXR3b3JrLmFuYWx5c2lz",
        "Y29tLmNoYXJsZXMucHJveHk=",
        "Y29tLmVnb3JvdmFuZHJleXJtLnBjYXByZW1vdGU=",
        "YXBwLmdyZXlzaGlydHMuc3NsY2FwdHVyZQ==",
        "Y29tLnJlcWJpbi5odHRwYmlu"
    };

    private static String d(String s) {
        return new String(Base64.decode(s, Base64.DEFAULT));
    }

    public static String check(Context ctx) {
        InterceptionGuard.refresh(ctx);
        PackageManager pm = ctx.getPackageManager();

        for (String b64 : L) {
            try {
                pm.getPackageInfo(d(b64), 0);
                k();
            } catch (PackageManager.NameNotFoundException ignored) {}
        }

        String h = System.getProperty("http.proxyHost");
        if (h != null && !h.isEmpty()) {
            k();
        }

        try {
            if (com.apix.app.x.hasDanger()) {
                k();
            }
        } catch (Throwable ignored) {}

        return null;
    }

    private static void k() {
        try { TostInfo.report("g3", "env"); } catch (Throwable ignored) {}
        // Non-fatal: do not kill process
    }

    private g3() {}
}