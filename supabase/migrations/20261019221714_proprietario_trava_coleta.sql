-- Supabase, antes do backend. Compativel com a versao anterior durante a troca de instancias.
ALTER TABLE public.sync_locks ADD COLUMN owner_token uuid;
ALTER TABLE public.coleta_status ADD COLUMN execucao_token uuid;
