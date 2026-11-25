-- Foto diaria das primeiras posicoes do ranking de popularidade (Mais Vendidos, 25/11/2026), pra
-- mostrar quem subiu e quem caiu. Uma linha por jogo por dia; o backend grava junto com a
-- atualizacao do ranking e apaga fotos com mais de 30 dias. Nao e dado de usuario.
--
-- APLICAR no banco do CATALOGO antes (ou depois) do deploy: sem a tabela o backend segue funcionando,
-- so sem as setas de movimento. Idempotente.
--   docker exec -i oferta-games-catalogo-db psql -U catalogo -d catalogo -v ON_ERROR_STOP=1 < 007_rank_diario.sql
CREATE TABLE IF NOT EXISTS public.rank_diario (
  dia date NOT NULL,
  game_id bigint NOT NULL REFERENCES public.games(id) ON DELETE CASCADE,
  posicao integer NOT NULL CHECK (posicao > 0),
  PRIMARY KEY (dia, game_id)
);
