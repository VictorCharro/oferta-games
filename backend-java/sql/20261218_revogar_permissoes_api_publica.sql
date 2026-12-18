-- Defesa extra no Supabase (18/12/2026, auditoria de seguranca antes do repositorio ficar publico).
--
-- Hoje quem barra a API publica (PostgREST, chave anon do bundle) e o RLS: todas as tabelas de
-- public tem RLS ligado e nenhuma policy (ver doc.md, "RLS: a chave do Supabase e publica"). Mas os
-- papeis anon e authenticated ainda tem GRANT de tudo nessas tabelas, inclusive TRUNCATE, que o
-- RLS NAO cobre. Se um dia o RLS de uma tabela for desligado por engano (ou uma tabela nova nascer
-- sem RLS), a tabela fica aberta na hora. Tirando o GRANT, sao duas barreiras em vez de uma.
--
-- Nao afeta o backend: ele conecta como postgres (dono das tabelas). O frontend nao le tabela
-- direto, so usa auth e storage. A unica excecao e account_deletions, que a funcao
-- avatar_upload_allowed() (policy do storage) le como o usuario logado: ela fica com SELECT.
--
-- Aplicar no SQL Editor do Supabase (projeto oferta-games-sp). Reverter: GRANT ALL ON ALL TABLES IN
-- SCHEMA public TO anon, authenticated; (e o mesmo para sequences).

BEGIN;

REVOKE ALL ON ALL TABLES IN SCHEMA public FROM anon, authenticated;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM anon, authenticated;

-- Tabela nova criada pelo postgres nao ganha GRANT automatico pra API publica.
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public REVOKE ALL ON TABLES FROM anon, authenticated;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public REVOKE ALL ON SEQUENCES FROM anon, authenticated;

-- Excecao: policy "Bloquear upload durante exclusao" do bucket avatars.
GRANT SELECT ON public.account_deletions TO authenticated;

COMMIT;

-- Conferencia (deve listar so authenticated / account_deletions / SELECT):
-- SELECT grantee, table_name, privilege_type FROM information_schema.role_table_grants
--  WHERE table_schema = 'public' AND grantee IN ('anon', 'authenticated');
