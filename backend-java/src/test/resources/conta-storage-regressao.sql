-- Somente banco PostgreSQL descartavel LOCAL. Executar com psql -v ON_ERROR_STOP=1 -f este-arquivo.
BEGIN;
CREATE ROLE anon;
CREATE ROLE authenticated;
CREATE SCHEMA auth;
CREATE SCHEMA storage;
CREATE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE AS
  $$ SELECT nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
CREATE TABLE storage.objects (bucket_id text, name text, owner_id text);
ALTER TABLE storage.objects ENABLE ROW LEVEL SECURITY;
GRANT USAGE ON SCHEMA public, auth, storage TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON storage.objects TO authenticated;
CREATE POLICY titular ON storage.objects TO authenticated
  USING (owner_id = auth.uid()::text)
  WITH CHECK (owner_id = auth.uid()::text AND starts_with(name, auth.uid()::text || '/'));

\ir ../../../../supabase/migrations/20261018201521_exclusao_conta_storage.sql

SET LOCAL ROLE authenticated;
SET LOCAL request.jwt.claim.sub = '00000000-0000-0000-0000-000000000001';
INSERT INTO storage.objects VALUES ('avatars', '00000000-0000-0000-0000-000000000001/a.png', auth.uid()::text);
RESET ROLE;
INSERT INTO public.account_deletions(user_id) VALUES ('00000000-0000-0000-0000-000000000001');
INSERT INTO public.account_deletions(user_id) VALUES ('00000000-0000-0000-0000-000000000002');
SET LOCAL ROLE authenticated;
DO $$
BEGIN
  IF (SELECT count(*) FROM public.account_deletions) <> 1 THEN RAISE EXCEPTION 'RLS vazou marcadores'; END IF;
  IF public.avatar_upload_allowed() THEN RAISE EXCEPTION 'Upload liberado apos marcador'; END IF;
  BEGIN
    INSERT INTO storage.objects VALUES ('avatars', '00000000-0000-0000-0000-000000000001/novo.png', auth.uid()::text);
    RAISE EXCEPTION 'Upload deveria falhar';
  EXCEPTION WHEN insufficient_privilege THEN NULL;
  END;
  UPDATE storage.objects SET name = '00000000-0000-0000-0000-000000000001/alterado.png';
  IF EXISTS (SELECT 1 FROM storage.objects WHERE name LIKE '%alterado.png') THEN RAISE EXCEPTION 'UPDATE deveria ser negado'; END IF;
  BEGIN
    DELETE FROM public.account_deletions;
    RAISE EXCEPTION 'Titular nao pode remover marcador';
  EXCEPTION WHEN insufficient_privilege THEN NULL;
  END;
END $$;
-- SELECT/DELETE continuam autorizados para a limpeza pela API Storage.
DELETE FROM storage.objects WHERE bucket_id = 'avatars';
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM storage.objects) THEN RAISE EXCEPTION 'Limpeza bloqueada'; END IF;
END $$;
SET LOCAL request.jwt.claim.sub = '00000000-0000-0000-0000-000000000003';
INSERT INTO storage.objects VALUES ('avatars', '00000000-0000-0000-0000-000000000003/a.png', auth.uid()::text);
RESET ROLE;
ROLLBACK;
