-- Detalhes da Steam em ingles (17/10/2026), pro site em /en. Ver doc.md, "Detalhes da Steam em
-- ingles".
--
-- So os campos que mudam com o idioma: o resto (screenshots, desenvolvedoras, trailer, contagem de
-- reviews, DLCs) continua so em game_details. O resumo das reviews ("Very Positive") ja vem em
-- ingles da Steam e o site traduz pro portugues, entao tambem nao entra aqui.
--
-- Nao e copia dos 88 mil jogos: so os do ranking (job) e os que alguem abriu em ingles (sob
-- demanda). Ler o ingles cai no portugues quando a linha nao existe.
--
-- Pode aplicar ANTES do deploy (tabela nova, o backend antigo nao a conhece). Idempotente.
--   docker exec -i oferta-games-catalogo-db psql -U catalogo -d catalogo -v ON_ERROR_STOP=1 < 005_detalhes_ingles.sql

CREATE TABLE IF NOT EXISTS public.game_details_en (
    game_id bigint PRIMARY KEY,
    short_description text,
    genres text[],
    release_date text,
    about_full text,
    feature_highlights jsonb,
    categories text[],
    requirements_min text,
    requirements_rec text,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);
