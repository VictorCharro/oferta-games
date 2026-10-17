-- Conquistas em ingles (17/10/2026), pro site em /en. Ver doc.md, "Detalhes da Steam em ingles".
--
-- So nome e descricao: icone, percentual global e ordem continuam so em game_achievements. Nao e
-- copia das ~511 mil linhas: so os jogos que alguem abriu em ingles (pagina do jogo ou conquistas
-- recentes de um perfil), coletados sob demanda. Sem a linha em ingles, o site mostra o portugues.
--
-- Pode aplicar ANTES do deploy (tabela nova, o backend antigo nao a conhece). Idempotente.
--   docker exec -i oferta-games-catalogo-db psql -U catalogo -d catalogo -v ON_ERROR_STOP=1 < 006_conquistas_ingles.sql

CREATE TABLE IF NOT EXISTS public.game_achievements_en (
    game_id bigint NOT NULL,
    api_name text NOT NULL,
    display_name text,
    description text,
    PRIMARY KEY (game_id, api_name)
);
