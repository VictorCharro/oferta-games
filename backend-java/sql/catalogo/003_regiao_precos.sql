-- Precos por regiao (17/10/2026): cada oferta e cada ponto do historico passam a ter regiao
-- ('BR' ou 'US'). Ver Regiao.java e doc.md, "Precos por regiao".
--
-- APLICAR ANTES do deploy do backend que le/grava region. Seguro com o backend ANTIGO no ar:
--   * ADD COLUMN com DEFAULT constante e so metadado no Postgres 11+: instantaneo, sem reescrever
--     a tabela, e toda linha existente vira 'BR' (que e o que ela e);
--   * a chave unica antiga (game_id, source, store_name) CONTINUA: o upsert do backend antigo usa
--     ela no ON CONFLICT. Quem a remove e a 004, depois do deploy.
--   * nada aqui trava a coleta enquanto roda: os CHECK entram NOT VALID e sao validados depois
--     (validacao nao bloqueia escrita), e os indices sao criados CONCURRENTLY.
--
-- Rodar com psql SEM transacao unica (sem -1/--single-transaction): CREATE INDEX CONCURRENTLY nao
-- roda dentro de transacao. Idempotente: pode rodar de novo sem efeito. Se um CONCURRENTLY falhar
-- no meio, ele deixa um indice INVALID: DROP INDEX nele e rodar de novo.
--   docker exec -i oferta-games-catalogo-db psql -U catalogo -d catalogo -v ON_ERROR_STOP=1 < 003_regiao_precos.sql

ALTER TABLE public.offers ADD COLUMN IF NOT EXISTS region text NOT NULL DEFAULT 'BR';
ALTER TABLE public.price_history ADD COLUMN IF NOT EXISTS region text NOT NULL DEFAULT 'BR';

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'offers_region_check') THEN
    ALTER TABLE public.offers ADD CONSTRAINT offers_region_check CHECK (region IN ('BR', 'US')) NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'price_history_region_check') THEN
    ALTER TABLE public.price_history ADD CONSTRAINT price_history_region_check CHECK (region IN ('BR', 'US')) NOT VALID;
  END IF;
END $$;

ALTER TABLE public.offers VALIDATE CONSTRAINT offers_region_check;
ALTER TABLE public.price_history VALIDATE CONSTRAINT price_history_region_check;

-- Chave nova, ja com a regiao: e a que o backend novo usa no ON CONFLICT. Indice primeiro (sem
-- travar escrita), depois vira constraint reaproveitando o indice (instantaneo).
CREATE UNIQUE INDEX CONCURRENTLY IF NOT EXISTS offers_game_id_source_store_name_region_key
  ON public.offers USING btree (game_id, source, store_name, region);

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'offers_game_id_source_store_name_region_key') THEN
    ALTER TABLE public.offers ADD CONSTRAINT offers_game_id_source_store_name_region_key
      UNIQUE USING INDEX offers_game_id_source_store_name_region_key;
  END IF;
END $$;

-- Historico e lido por jogo + regiao, do mais novo pro mais antigo.
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_price_history_game_region_captured
  ON public.price_history USING btree (game_id, region, captured_at DESC);
