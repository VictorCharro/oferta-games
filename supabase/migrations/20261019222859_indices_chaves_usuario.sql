-- Supabase. Revisao em 19/10/2026: tabelas entre 24 e 112 KiB; nenhum indice tem estes prefixos.
-- Timestamp alinhado a migration aplicada pelo MCP em 19/10/2026.
-- lock_timeout curto faz falhar/repetir em vez de enfileirar escrita atras de um bloqueio longo.
SET LOCAL lock_timeout = '2s';
CREATE INDEX idx_game_review_votes_user ON public.game_review_votes(user_id);
CREATE INDEX idx_game_reviews_user ON public.game_reviews(user_id);
CREATE INDEX idx_profile_collection_items_user_app ON public.profile_collection_items(user_id, app_id);
CREATE INDEX idx_profile_reports_reported_user ON public.profile_reports(reported_user_id);
