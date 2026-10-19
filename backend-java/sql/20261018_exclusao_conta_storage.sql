-- Aplicar no Supabase ANTES do backend. Nao executar no banco de catalogo.
-- Gerada pelo CLI; timestamp alinhado a versao aplicada pelo MCP em 18/10/2026.
-- Marcador minimo permanece apos a exclusao: impede uploads com JWTs antigos ainda validos.
CREATE TABLE public.account_deletions (
  user_id uuid PRIMARY KEY,
  requested_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE public.account_deletions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.account_deletions FROM PUBLIC, anon, authenticated;
GRANT SELECT ON public.account_deletions TO authenticated;
CREATE POLICY "Titular consulta bloqueio de uploads" ON public.account_deletions
  FOR SELECT TO authenticated USING (user_id = (SELECT auth.uid()));

-- SECURITY INVOKER: le somente o marcador do titular pela RLS, sem acesso privilegiado.
-- O lock serializa upload/exclusao por usuario. A exclusao primeiro espera uploads ativos,
-- grava o marcador e so entao limpa os arquivos pela API Storage.
CREATE FUNCTION public.avatar_upload_allowed() RETURNS boolean
LANGUAGE plpgsql VOLATILE SECURITY INVOKER SET search_path = '' AS $$
DECLARE usuario uuid := auth.uid();
BEGIN
  IF usuario IS NULL THEN RETURN false; END IF;
  PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(usuario::text, 0));
  RETURN NOT EXISTS (SELECT 1 FROM public.account_deletions WHERE user_id = usuario);
END;
$$;
REVOKE ALL ON FUNCTION public.avatar_upload_allowed() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.avatar_upload_allowed() TO authenticated;

CREATE POLICY "Bloquear upload durante exclusao" ON storage.objects
  AS RESTRICTIVE FOR INSERT TO authenticated
  WITH CHECK (bucket_id <> 'avatars' OR public.avatar_upload_allowed());
CREATE POLICY "Bloquear alteracao durante exclusao" ON storage.objects
  AS RESTRICTIVE FOR UPDATE TO authenticated
  USING (bucket_id <> 'avatars' OR public.avatar_upload_allowed())
  WITH CHECK (bucket_id <> 'avatars' OR public.avatar_upload_allowed());
