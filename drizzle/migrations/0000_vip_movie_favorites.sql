CREATE TABLE public.vip_movie_favorites (
  account_key text NOT NULL,
  item_id text NOT NULL,
  kind text NOT NULL,
  item jsonb NOT NULL DEFAULT '{}'::jsonb,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (account_key, item_id)
);
GRANT ALL ON public.vip_movie_favorites TO service_role;
ALTER TABLE public.vip_movie_favorites ENABLE ROW LEVEL SECURITY;
COMMENT ON TABLE public.vip_movie_favorites IS 'VIP code-scoped favorites; only service_role after server-side account/device verification. No direct client access.';