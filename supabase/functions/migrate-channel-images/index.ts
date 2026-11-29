import { serve } from "https://deno.land/std@0.168.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, GET, OPTIONS",
};

serve(async (req) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  try {
    const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
    const SERVICE_ROLE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const supabase = createClient(SUPABASE_URL, SERVICE_ROLE);

    // Read cloudflare_config
    const { data: cfData } = await supabase
      .from("system_settings")
      .select("value")
      .eq("key", "cloudflare_config")
      .maybeSingle();

    const workerUrl = ((cfData?.value as any)?.workerUrl || "").trim().replace(/\/+$/, "");

    // Fetch channels and sub_channels
    const [{ data: channels }, { data: subs }] = await Promise.all([
      supabase.from("channels").select("id, name, image_url"),
      supabase.from("sub_channels").select("id, name, image_url"),
    ]);

    const isInternal = (url: string | null) => {
      if (!url) return true;
      const u = url.trim().toLowerCase();
      if (workerUrl && u.startsWith(workerUrl.toLowerCase())) return true;
      if (u.includes("/storage/v1/object/public/app-builds")) return true;
      return false;
    };

    const extChannels = (channels || []).filter((c: any) => c.image_url && !isInternal(c.image_url));
    const extSubs = (subs || []).filter((s: any) => s.image_url && !isInternal(s.image_url));

    const uniqueUrls = Array.from(new Set([
      ...extChannels.map((c: any) => c.image_url.trim()),
      ...extSubs.map((s: any) => s.image_url.trim()),
    ]));

    if (req.method === "GET") {
      return new Response(
        JSON.stringify({
          success: true,
          totalChannels: channels?.length || 0,
          extChannels: extChannels.length,
          totalSubs: subs?.length || 0,
          extSubs: extSubs.length,
          uniqueUrls: uniqueUrls.length,
          workerUrl,
        }),
        { headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    // POST: Execute migration
    const urlMap: Record<string, string> = {};
    let uploadedCount = 0;

    for (const rawUrl of uniqueUrls) {
      try {
        const resp = await fetch(rawUrl);
        if (!resp.ok) continue;
        const arrayBuf = await resp.arrayBuffer();
        const contentType = resp.headers.get("content-type") || "image/png";

        let ext = "png";
        if (contentType.includes("jpeg") || contentType.includes("jpg")) ext = "jpg";
        else if (contentType.includes("webp")) ext = "webp";
        else if (contentType.includes("svg")) ext = "svg";
        else {
          const uExt = rawUrl.split("?")[0].split(".").pop()?.toLowerCase();
          if (uExt && ["png", "jpg", "jpeg", "webp", "svg"].includes(uExt)) ext = uExt;
        }

        const cleanPart = rawUrl.split("?")[0].split("/").pop()?.replace(/\.[^/.]+$/, "").replace(/[^a-zA-Z0-9_-]/g, "_") || "img";
        const fileName = `${cleanPart}_${Date.now().toString(36)}.${ext}`;
        const storagePath = `channel-icons/${fileName}`;

        const { error: upErr } = await supabase.storage
          .from("app-builds")
          .upload(storagePath, arrayBuf, {
            upsert: true,
            contentType,
            cacheControl: "31536000",
          });

        if (upErr) {
          console.error("Storage upload error:", upErr);
          continue;
        }

        let targetUrl = "";
        if (workerUrl) {
          targetUrl = `${workerUrl}/cdn/channel-icons/${fileName}`;
        } else {
          const { data: pub } = supabase.storage.from("app-builds").getPublicUrl(storagePath);
          targetUrl = pub.publicUrl;
        }

        urlMap[rawUrl] = targetUrl;
        uploadedCount++;
      } catch (e) {
        console.error("Error migrating url:", rawUrl, e);
      }
    }

    // Update channels
    let updatedCh = 0;
    for (const ch of extChannels) {
      const oldUrl = ch.image_url?.trim();
      if (oldUrl && urlMap[oldUrl]) {
        await supabase.from("channels").update({ image_url: urlMap[oldUrl] }).eq("id", ch.id);
        updatedCh++;
      }
    }

    // Update sub_channels
    let updatedSubs = 0;
    for (const s of extSubs) {
      const oldUrl = s.image_url?.trim();
      if (oldUrl && urlMap[oldUrl]) {
        await supabase.from("sub_channels").update({ image_url: urlMap[oldUrl] }).eq("id", s.id);
        updatedSubs++;
      }
    }

    // Invoke auto-encrypt-push
    try {
      await fetch(`${SUPABASE_URL}/functions/v1/auto-encrypt-push`, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${SERVICE_ROLE}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({}),
      });
    } catch (_) {}

    return new Response(
      JSON.stringify({
        success: true,
        uploadedCount,
        updatedChannels: updatedCh,
        updatedSubChannels: updatedSubs,
      }),
      { headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  } catch (err: any) {
    return new Response(
      JSON.stringify({ success: false, error: err?.message || "Unknown error" }),
      { status: 500, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  }
});
