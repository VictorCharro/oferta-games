-- Supabase, antes do backend. Compativel com a versao anterior durante a troca de instancias.
-- Timestamp alinhado a migration aplicada pelo MCP em 19/10/2026.
ALTER TABLE public.sync_locks ADD COLUMN owner_token uuid;
ALTER TABLE public.coleta_status ADD COLUMN execucao_token uuid;
