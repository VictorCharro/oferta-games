-- Segunda metade dos precos por regiao (17/10/2026, ver 003_regiao_precos.sql).
--
-- APLICAR DEPOIS do deploy do backend que grava region. Remove a chave unica antiga
-- (game_id, source, store_name): com ela, a oferta da Steam nos EUA bate na da Steam no Brasil e
-- nao pode ser gravada. Enquanto esta migration nao roda, o backend novo coleta so o Brasil (a
-- parte dos EUA falha isolada, sem afetar o Brasil, e aparece no log como aviso).
--
-- O indice antigo do historico (sem regiao) fica redundante com o novo e sai tambem.
-- Idempotente. Rodar com psql sem transacao unica (DROP INDEX CONCURRENTLY, igual a 003):
--   docker exec -i oferta-games-catalogo-db psql -U catalogo -d catalogo -v ON_ERROR_STOP=1 < 004_regiao_precos_chave_antiga.sql

ALTER TABLE public.offers DROP CONSTRAINT IF EXISTS offers_game_id_source_store_name_key;
DROP INDEX CONCURRENTLY IF EXISTS public.idx_price_history_game_captured;
