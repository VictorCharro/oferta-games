-- Diagnostico de consultas (issue #91). Idempotente. So coleta com o servidor iniciado com
-- shared_preload_libraries=pg_stat_statements (ver deploy/oracle/compose.yml, servico catalogo-db).
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;
