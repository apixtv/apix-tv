// Admin-only guard for dashboard edge functions.
//
// Accepts either:
//   • the service-role key (internal function-to-function calls), or
//   • the signed-in dashboard user's JWT, when that user is listed in public.admin_users.
// Everything else (the public anon key shipped inside the apps, no key, random users who
// signed up) is rejected, so nobody can read or overwrite VIP accounts, the gate code,
// channels or settings by calling these functions directly.
import { createClient } from 'https://esm.sh/@supabase/supabase-js@2.45.0';

export async function requireAdmin(req: Request, corsHeaders: Record<string, string>): Promise<Response | null> {
  const deny = (status: number, error: string) =>
    new Response(JSON.stringify({ success: false, error }), {
      status,
      headers: { ...corsHeaders, 'Content-Type': 'application/json' },
    });

  const SUPABASE_URL = Deno.env.get('SUPABASE_URL')!;
  const SERVICE_ROLE = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!;
  const token = (req.headers.get('Authorization') ?? '').replace(/^Bearer\s+/i, '').trim();
  if (!token) return deny(401, 'unauthorized');
  if (token === SERVICE_ROLE) return null;

  const sb = createClient(SUPABASE_URL, SERVICE_ROLE, { auth: { persistSession: false } });
  const { data, error } = await sb.auth.getUser(token);
  const user = data?.user;
  if (error || !user) return deny(401, 'unauthorized');

  const { data: row, error: roleErr } = await sb
    .from('admin_users')
    .select('user_id')
    .eq('user_id', user.id)
    .maybeSingle();
  if (roleErr || !row) return deny(403, 'forbidden');
  return null;
}
