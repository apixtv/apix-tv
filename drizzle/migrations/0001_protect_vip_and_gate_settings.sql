CREATE TABLE IF NOT EXISTS public.admin_users (
  user_id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now()
);
GRANT SELECT ON public.admin_users TO authenticated;
GRANT ALL ON public.admin_users TO service_role;
ALTER TABLE public.admin_users ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS "admin_users self read" ON public.admin_users;
CREATE POLICY "admin_users self read" ON public.admin_users
  FOR SELECT TO authenticated USING (user_id = auth.uid());
INSERT INTO public.admin_users (user_id) SELECT id FROM auth.users ON CONFLICT (user_id) DO NOTHING;

CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$ SELECT EXISTS (SELECT 1 FROM public.admin_users WHERE user_id = auth.uid()); $$;

DROP POLICY IF EXISTS "Public read system_settings" ON public.system_settings;
DROP POLICY IF EXISTS "Public read non-sensitive system_settings" ON public.system_settings;
DROP POLICY IF EXISTS "Admins read all system_settings" ON public.system_settings;
CREATE POLICY "Public read non-sensitive system_settings" ON public.system_settings
  FOR SELECT TO anon, authenticated
  USING (key NOT IN ('vip_access_accounts', 'gateConfig', 'security_config', 'cloudflare_config'));
CREATE POLICY "Admins read all system_settings" ON public.system_settings
  FOR SELECT TO authenticated USING (public.is_admin());

CREATE OR REPLACE FUNCTION public.get_public_gate_config()
RETURNS jsonb LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$
  SELECT CASE WHEN s.value IS NULL THEN NULL
    ELSE (s.value - 'bypassCode') || jsonb_build_object('bypassHash',
      CASE WHEN coalesce(s.value->>'bypassCode', '') = '' THEN ''
        ELSE encode(sha256(convert_to(lower(trim(s.value->>'bypassCode')), 'UTF8')), 'hex') END)
  END
  FROM public.system_settings s WHERE s.key = 'gateConfig' LIMIT 1;
$$;

CREATE OR REPLACE FUNCTION public.check_vip_device(p_code text, p_device_id text)
RETURNS jsonb LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = public
AS $$
DECLARE acc jsonb; dev jsonb;
BEGIN
  IF coalesce(trim(p_code), '') = '' OR coalesce(trim(p_device_id), '') = '' THEN
    RETURN jsonb_build_object('valid', false);
  END IF;
  SELECT a INTO acc FROM public.system_settings s,
       jsonb_array_elements(coalesce(s.value->'accounts', '[]'::jsonb)) a
  WHERE s.key = 'vip_access_accounts' AND lower(trim(a->>'code')) = lower(trim(p_code)) LIMIT 1;
  IF acc IS NULL OR coalesce((acc->>'active')::boolean, true) = false THEN
    RETURN jsonb_build_object('valid', false);
  END IF;
  BEGIN
    IF coalesce(acc->>'expires_at', '') <> '' AND (acc->>'expires_at')::timestamptz < now() THEN
      RETURN jsonb_build_object('valid', false, 'expired', true);
    END IF;
  EXCEPTION WHEN others THEN NULL;
  END;
  SELECT d INTO dev FROM jsonb_array_elements(coalesce(acc->'linked_devices', '[]'::jsonb)) d
  WHERE lower(trim(d->>'device_id')) = lower(trim(p_device_id)) LIMIT 1;
  IF dev IS NULL OR coalesce((dev->>'banned')::boolean, false) THEN
    RETURN jsonb_build_object('valid', false);
  END IF;
  RETURN jsonb_build_object('valid', true, 'username', coalesce(acc->>'username', ''),
    'expires_at', coalesce(acc->>'expires_at', ''));
END;
$$;

REVOKE ALL ON FUNCTION public.get_public_gate_config() FROM PUBLIC;
REVOKE ALL ON FUNCTION public.check_vip_device(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_public_gate_config() TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.check_vip_device(text, text) TO anon, authenticated;
REVOKE ALL ON FUNCTION public.is_admin() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_admin() TO authenticated, service_role;