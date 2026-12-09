-- "Jogos parecidos" pre-calculado (08/12/2026). Era a consulta mais pesada do catalogo na VM
-- (~40 h acumuladas, 0,5-0,8 s por chamada). Uma linha por jogo por regiao com os ids escolhidos, na
-- ordem; o backend recalcula depois da atualizacao diaria do ranking. Dado derivado, nao e dado de
-- usuario: pode ser apagado e recalculado.
--
-- APLICAR no banco do CATALOGO, de preferencia antes do deploy: sem a tabela o backend segue
-- funcionando com a consulta antiga. Aplicada depois do deploy, ela so e preenchida na proxima rodada
-- de ranking (24 h) ou no proximo reinicio do backend. Idempotente.
--   docker exec -i oferta-games-catalogo-db psql -U catalogo -d catalogo -v ON_ERROR_STOP=1 < 009_jogos_parecidos.sql
CREATE TABLE IF NOT EXISTS public.game_similar (
  game_id bigint NOT NULL REFERENCES public.games(id) ON DELETE CASCADE,
  region text NOT NULL,
  similar_ids bigint[] NOT NULL,
  computed_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (game_id, region)
);
