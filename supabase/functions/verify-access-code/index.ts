// supabase/functions/verify-access-code/index.ts
// Server-authoritative VIP Subscription and Device Fingerprint Enforcement
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.0";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

interface VerifyRequest {
  code?: string;
  device_id?: string;
  model?: string;
}

function normalize(v: unknown): string {
  return typeof v === "string" ? v.trim() : "";
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  try {
    const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
    const SERVICE_ROLE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const sb = createClient(SUPABASE_URL, SERVICE_ROLE, { auth: { persistSession: false } });

    const body = (await req.json().catch(() => ({}))) as VerifyRequest;
    const code = normalize(body.code);
    const deviceId = normalize(body.device_id).toLowerCase();
    const model = normalize(body.model) || "Android Device";

    if (!code) {
      return new Response(
        JSON.stringify({ success: false, error: "MISSING_CODE", message: "كود الدخول مطلوب" }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    // 1. Fetch gateConfig to get master bypassCode and telegramUrl
    const { data: gateRow } = await sb
      .from("system_settings")
      .select("value")
      .eq("key", "gateConfig")
      .maybeSingle();

    const gateCfg = (gateRow?.value as any) ?? {};
    const masterCode = normalize(gateCfg.bypassCode);
    const telegramUrl = normalize(gateCfg.telegramUrl) || "https://t.me/apix_tv";

    // Master code bypass check
    if (masterCode && code === masterCode) {
      return new Response(
        JSON.stringify({
          success: true,
          is_master: true,
          message: "تم التحقق من كود المشرف العام",
          telegram: telegramUrl,
        }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    // 2. Fetch VIP accounts list
    const { data: accRow } = await sb
      .from("system_settings")
      .select("id, value")
      .eq("key", "vip_access_accounts")
      .maybeSingle();

    const accVal = (accRow?.value as any) ?? {};
    const accounts: any[] = Array.isArray(accVal.accounts) ? accVal.accounts : [];

    const acc = accounts.find((a: any) => normalize(a.code).toLowerCase() === code.toLowerCase());
    if (!acc) {
      return new Response(
        JSON.stringify({ success: false, error: "INVALID_CODE", message: "كود الدخول أو الاشتراك غير صحيح" }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    if (!acc.active) {
      return new Response(
        JSON.stringify({
          success: false,
          error: "ACCOUNT_DISABLED",
          message: "هذا الحساب معطل حالياً من قِبل إدارة السيرفر",
          telegram: telegramUrl,
        }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const expTime = new Date(acc.expires_at).getTime();
    if (!isNaN(expTime) && expTime < Date.now()) {
      return new Response(
        JSON.stringify({
          success: false,
          error: "EXPIRED",
          message: `انتهت صلاحية هذا الاشتراك بتاريخ ${new Date(acc.expires_at).toLocaleDateString("ar")}. يرجى التجديد للمتابعة.`,
          telegram: telegramUrl,
        }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    // 3. Device verification & registration
    acc.linked_devices = Array.isArray(acc.linked_devices) ? acc.linked_devices : [];
    const existingIndex = acc.linked_devices.findIndex(
      (d: any) => normalize(d.device_id).toLowerCase() === deviceId
    );

    const maxDevices = Math.max(1, Number(acc.max_devices) || 1);

    if (existingIndex >= 0) {
      const existing = acc.linked_devices[existingIndex];
      if (existing.banned) {
        return new Response(
          JSON.stringify({
            success: false,
            error: "DEVICE_BANNED",
            message: "تم حظر هذا الجهاز بشكل منفرد من قِبل إدارة السيرفر. باقي أجهزة الاشتراك تعمل بشكل طبيعي.",
            telegram: telegramUrl,
          }),
          { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
        );
      }

      // Update last seen and model
      existing.last_seen_at = new Date().toISOString();
      if (model) existing.model = model;
      acc.linked_devices[existingIndex] = existing;

      // Persist update
      if (accRow?.id) {
        await sb.from("system_settings").update({ value: { accounts } }).eq("id", accRow.id);
      }

      return new Response(
        JSON.stringify({
          success: true,
          username: acc.username,
          expires_at: acc.expires_at,
          device_count: acc.linked_devices.length,
          max_devices: maxDevices,
          message: "تم الاتصال بالسيرفر بنجاح",
          telegram: telegramUrl,
        }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    // New device: check if max limit reached
    const activeDevices = acc.linked_devices.filter((d: any) => !d.banned);
    if (activeDevices.length >= maxDevices) {
      return new Response(
        JSON.stringify({
          success: false,
          error: "MAX_DEVICES_REACHED",
          message: `لقد وصلت إلى عدد الأجهزة المسموح بها لهذا الاشتراك (${activeDevices.length} / ${maxDevices}). لا يمكنك الاتصال بالسيرفر بهذا الجهاز.\nعليك التواصل مع المدير لحذف أحد الأجهزة.`,
          device_count: activeDevices.length,
          max_devices: maxDevices,
          telegram: telegramUrl,
        }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    // Register new device
    acc.linked_devices.push({
      device_id: deviceId,
      added_at: new Date().toISOString(),
      last_seen_at: new Date().toISOString(),
      model: model,
      banned: false,
    });

    if (accRow?.id) {
      await sb.from("system_settings").update({ value: { accounts } }).eq("id", accRow.id);
    }

    return new Response(
      JSON.stringify({
        success: true,
        username: acc.username,
        expires_at: acc.expires_at,
        device_count: acc.linked_devices.length,
        max_devices: maxDevices,
        message: `تم تسجيل هذا الجهاز وتفعيل الاشتراك بنجاح (${acc.linked_devices.length} / ${maxDevices})`,
        telegram: telegramUrl,
      }),
      { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  } catch (err: any) {
    return new Response(
      JSON.stringify({ success: false, error: "SERVER_ERROR", message: err?.message || "خطأ في السيرفر" }),
      { status: 500, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  }
});
