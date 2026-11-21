const SUPABASE_URL = Deno.env.get("SUPABASE_URL") || "";
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";

/** Validate the caller's Supabase access token before allowing GitHub build operations. */
export async function requireSignedInUser(req: Request): Promise<{ id: string; email?: string }> {
  const authorization = req.headers.get("Authorization") || "";
  if (!/^Bearer\s+\S+$/i.test(authorization) || !SUPABASE_URL || !SERVICE_KEY) {
    throw new Error("Unauthorized");
  }
  const response = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: SERVICE_KEY, Authorization: authorization },
  });
  if (!response.ok) throw new Error("Unauthorized");
  const user = await response.json();
  if (!user?.id) throw new Error("Unauthorized");
  return { id: String(user.id), email: typeof user.email === "string" ? user.email : undefined };
}
