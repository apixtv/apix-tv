-- Protect VIP accounts and the gate master code.
--
-- Before: "Public read system_settings" let anyone holding the public anon key (shipped in
-- every app) read vip_access_accounts (all VIP codes + linked devices) and gateConfig
-- (including the master bypass code), plus security_config / cloudflare_config (decryption key,
-- GitHub / Cloudflare tokens), which only the dashboard and edge functions use.
-- After:
--   • anon / normal users can read every setting EXCEPT those four keys;
--   • dashboard admins (public.admin_users) can read everything;
--   • apps get the gate screen settings through get_public_gate_config(), which never returns
--     the master code (only its SHA-256, used to notice when the admin changes the code);
--   • apps re-check a saved VIP code through check_vip_device(), which only answers
--     valid / not valid for that exact code + device;
--   • entering a code is verified server-side by the verify-access-code edge function.

-- 1) Dashboard admins allow-list ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.admin_users (
  user_id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE public.admin_users ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS "admin_users self read" ON public.admin_users;
CREATE POLICY "admin_users self read" ON public.admin_users
  FOR SELECT TO authenticated USING (user_id = auth.uid());

-- The accounts that already exist are the dashboard's admins (the apps never sign in).
INSERT INTO public.admin_users (user_id)
SELECT id FROM auth.users
ON CONFLICT (user_id) DO NOTHING;

CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (SELECT 1 FROM public.admin_users WHERE user_id = auth.uid());
$$;

-- 2) system_settings read policies ---------------------------------------------------------
DROP POLICY IF EXISTS "Public read system_settings" ON public.system_settings;
DROP POLICY IF EXISTS "Public read non-sensitive system_settings" ON public.system_settings;
DROP POLICY IF EXISTS "Admins read all system_settings" ON public.system_settings;

CREATE POLICY "Public read non-sensitive system_settings" ON public.system_settings
  FOR SELECT TO anon, authenticated
  USING (key NOT IN ('vip_access_accounts', 'gateConfig', 'security_config', 'cloudflare_config'));

CREATE POLICY "Admins read all system_settings" ON public.system_settings
  FOR SELECT TO authenticated
  USING (public.is_admin());

-- 3) Gate settings for the apps, without the master code ------------------------------------
CREATE OR REPLACE FUNCTION public.get_public_gate_config()
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT CASE
    WHEN s.value IS NULL THEN NULL
    ELSE (s.value - 'bypassCode') || jsonb_build_object(
      'bypassHash',
      CASE
        WHEN coalesce(s.value->>'bypassCode', '') = '' THEN ''
        ELSE encode(sha256(convert_to(lower(trim(s.value->>'bypassCode')), 'UTF8')), 'hex')
      END
    )
  END
  FROM public.system_settings s
  WHERE s.key = 'gateConfig'
  LIMIT 1;
$$;

-- 4) Re-check a saved VIP code for one device ----------------------------------------------
CREATE OR REPLACE FUNCTION public.check_vip_device(p_code text, p_device_id text)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  acc jsonb;
  dev jsonb;
BEGIN
  IF coalesce(trim(p_code), '') = '' OR coalesce(trim(p_device_id), '') = '' THEN
    RETURN jsonb_build_object('valid', false);
  END IF;

  SELECT a INTO acc
  FROM public.system_settings s,
       jsonb_array_elements(coalesce(s.value->'accounts', '[]'::jsonb)) a
  WHERE s.key = 'vip_access_accounts'
    AND lower(trim(a->>'code')) = lower(trim(p_code))
  LIMIT 1;

  IF acc IS NULL OR coalesce((acc->>'active')::boolean, true) = false THEN
    RETURN jsonb_build_object('valid', false);
  END IF;

  BEGIN
    IF coalesce(acc->>'expires_at', '') <> '' AND (acc->>'expires_at')::timestamptz < now() THEN
      RETURN jsonb_build_object('valid', false, 'expired', true);
    END IF;
  EXCEPTION WHEN others THEN
    NULL; -- unreadable date: treat as no expiry, same as verify-access-code
  END;

  SELECT d INTO dev
  FROM jsonb_array_elements(coalesce(acc->'linked_devices', '[]'::jsonb)) d
  WHERE lower(trim(d->>'device_id')) = lower(trim(p_device_id))
  LIMIT 1;

  IF dev IS NULL OR coalesce((dev->>'banned')::boolean, false) THEN
    RETURN jsonb_build_object('valid', false);
  END IF;

  RETURN jsonb_build_object(
    'valid', true,
    'username', coalesce(acc->>'username', ''),
    'expires_at', coalesce(acc->>'expires_at', '')
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_public_gate_config() FROM PUBLIC;
REVOKE ALL ON FUNCTION public.check_vip_device(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_public_gate_config() TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.check_vip_device(text, text) TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.is_admin() TO authenticated;
