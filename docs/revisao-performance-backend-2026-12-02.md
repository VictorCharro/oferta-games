# Revisao de performance do backend (02/12/2026)

Metodo: plugin `backend-performance-review`, revisao completa de `backend-java`, **so leitura**. Nada foi executado em producao nesta revisao; os numeros de producao citados foram medidos em 01 e 02/12 nas conferencias do site.

> **Situação (04/12/2026):** PERF-001, 002 e 003 foram implementados em 02/12 (#91 a #93). PERF-004 segue aberto (#94) e PERF-005 não será mexido. O texto abaixo é o retrato do dia da revisão.

## Resumo

**O backend esta saudavel para a carga atual.** VM com carga ~0,3, nenhum erro em 24h, paginas SSR com mediana 0,76 s e p95 1,13 s (medido em 01/12). Nao ha achado P0 nem P1. Ha um desperdicio real de escrita no banco e uma cegueira de diagnostico.

**Ate 3 acoes**
1. Ligar `pg_stat_statements` e o log de consulta lenta (PERF-002): sem isso o resto e leitura de codigo.
2. Trocar o "apaga tudo e reinsere" das ofertas por gravacao so do que mudou (PERF-001).
3. Dar aos "jogos parecidos" um cache proprio (PERF-003, mudanca pequena).

**O que mudaria a decisao**
- Quanto tempo do banco vai para a gravacao de precos (hoje desconhecido).
- Taxa de acerto dos caches (nao ha metrica).
- Se `CATALOG_DATABASE_URL` ja define `statement_timeout` (a URL e segredo, nao foi lida).

**Ate 3 comandos de validacao** (na VM, dentro de `docker exec oferta-games-catalogo-db psql -U catalogo -d catalogo`)

| Comando | Para que | Producao |
|---|---|---|
| `SELECT n_tup_ins, n_tup_del, n_tup_upd, n_tup_hot_upd, n_dead_tup, last_autovacuum FROM pg_stat_user_tables WHERE relname='offers';` | tamanho do churn das ofertas | safe-on-production (so leitura) |
| `SELECT indexrelname, pg_size_pretty(pg_relation_size(indexrelid)) FROM pg_stat_user_indexes WHERE relname='offers';` | inchaco dos indices (comparar no tempo) | safe-on-production |
| `SHOW statement_timeout; SHOW log_min_duration_statement;` | confirmar PERF-002 e PERF-004 | safe-on-production |

## Carga e escopo

- Java 21, Spring Boot, `JdbcClient`/`JdbcTemplate`, dois pools Hikari (catalogo 20, Supabase 5), Caffeine, jobs `@Scheduled`; Postgres 17 na mesma VM de 1 vCPU. Backup/rede/infra fora do foco.
- Catalogo (01/12): ~114 mil jogos, ~349 mil ofertas, ~1,05 milhao de linhas em `price_history`; 1,5 GB.
- Trafego (01 e 02/12): quase todo de robos em paginas de jogo (dezenas de milhares por dia); catalogo ~100 pedidos/dia.
- Observabilidade no repositorio: nenhuma (sem Micrometer, sem benchmark, sem teste de carga). Por isso nenhum achado e "Confirmed".

## Achados

### PERF-001 - Cada rodada de precos apaga e reinsere todas as ofertas dos jogos
- Severity: Medium | Confidence: High | Priority: P2 | Category: data-access
- Location: `jogos/RepositorioJogos.java:1092` (`substituirOfertasItadEmLote`; mesma logica em `substituirOfertasItad`)
- Problem: `DELETE FROM offers WHERE source='itad' AND ... game_id IN (...)` seguido de INSERT de tudo, mude o preco ou nao. O `ON CONFLICT` nunca aproveita a linha antiga, porque ela acabou de ser apagada.
- Principle: gravar so o que mudou.
- Evidence: o codigo; logs de 01/12 com rodadas de 4.789 a 4.959 jogos e 5.816 a 8.455 ofertas, a cada ~10-11 min. Derivacao (nao medida): ~6.000 ofertas x ~135 rodadas/dia = ~800 mil linhas apagadas e ~800 mil inseridas por dia, numa tabela de ~349 mil.
- Impact: assincrono, alta frequencia, cresce com o numero de jogos por rodada; gasta WAL, autovacuum, tres indices e CPU no unico vCPU, que e o mesmo das paginas.
- Conditions: carga atual (rodada a cada 10 min). Pesa mais se aumentarem regioes, lojas ou jogos por rodada.
- Counter-evidence: autovacuum aparentemente acompanha (sem erro nem disco crescendo: 26%). Procurei leitura de `offers.updated_at`/`offers.id` como referencia externa: nenhuma FK para `offers` nos SQL e nenhuma leitura de `updated_at` das ofertas no Java.
- Why this might not matter: o site esta rapido e a VM folgada; o ganho pode ser invisivel para o visitante.
- Recommendation: upsert com `DO UPDATE ... WHERE (offers.price, offers.regular_price, offers.url, offers.voucher_code, offers.currency) IS DISTINCT FROM (EXCLUDED...)`, e apagar apenas as ofertas ITAD dos jogos do lote que **nao** vieram na resposta. Manter `registrarHistoricoDePrecos` e as notificacoes de queda.
- Alternatives: so reduzir a frequencia (perde atualidade); `fillfactor` menor (nao resolve o delete/insert). Preferida: upsert condicional.
- Trade-offs: SQL mais delicado; `updated_at` passa a significar "mudou em" e nao "conferido em"; oferta que sumiu precisa continuar sendo removida (testar).
- Validation: medir `n_tup_ins/n_tup_del` antes e depois (safe-on-production); teste de repositorio com Postgres cobrindo oferta igual, alterada, removida e regiao intocada (not-safe-on-production, local/CI).

### PERF-002 - Nao ha como saber quais consultas custam tempo
- Severity: Medium | Confidence: High | Priority: P2 | Category: observability
- Location: `configuracao/ConfiguracaoBancoDados.java:99`; `deploy/oracle/compose.yml` (servico `catalogo-db`)
- Problem: sem `pg_stat_statements`, sem `log_min_duration_statement` configurado no repositorio, sem metricas na aplicacao.
- Principle: nao se otimiza o que nao se mede.
- Evidence: nenhuma ocorrencia no repositorio; em 01/12 o banco so tinha a extensao `plpgsql`.
- Impact: toda decisao de performance vira suposicao; regressao so aparece quando o site fica lento.
- Conditions: sempre.
- Counter-evidence: ha log de pool com vazamento (20 s) e aviso de consulta pesada recusada.
- Why this might not matter: o site e pequeno e hoje nao ha queixa de lentidao.
- Recommendation: `shared_preload_libraries=pg_stat_statements` + `log_min_duration_statement=500ms` no `catalogo-db`; `CREATE EXTENSION pg_stat_statements`.
- Alternatives: Micrometer/Prometheus (mais memoria e manutencao, desnecessario agora).
- Trade-offs: exige reiniciar o Postgres (segundos fora); pouca memoria extra; o log de consulta lenta pode guardar parametros (revisar retencao).
- Validation: `SELECT calls, total_exec_time, query FROM pg_stat_statements ORDER BY total_exec_time DESC LIMIT 15;` depois de 24h (safe-on-production).

### PERF-003 - "Jogos parecidos" disputa o mesmo cache do catalogo
- Severity: Medium | Confidence: Medium | Priority: P2 | Category: memory | Tags: quick-win, needs-measurement
- Location: `comum/ConfiguracaoCache.java:51`; `jogos/RepositorioJogos.java:430`
- Problem: `catalogoJogos` (500 entradas, 15 min) guarda listagens do catalogo (caras), o total do sitemap e uma entrada por jogo/regiao de parecidos.
- Principle: itens de custo e reuso muito diferentes nao devem competir pela mesma capacidade.
- Evidence: o codigo; robos pedem dezenas de milhares de paginas de jogo diferentes por dia (log de 01 e 02/12).
- Impact: caminho critico; pode expulsar listagens caras, que passam pelo limite de 2 consultas simultaneas.
- Conditions: rastreamento de muitos jogos distintos dentro de 15 min.
- Counter-evidence: o Caffeine usa admissao por frequencia, que protege as chaves populares; o catalogo recebe pouco trafego.
- Why this might not matter: a admissao por frequencia pode ja resolver na pratica.
- Recommendation: cache proprio para parecidos (com teto e TTL maiores), registrado no `CaffeineCacheManager` (e no aquecimento, se couber).
- Alternatives: aumentar `maximumSize` (mais memoria, mesma disputa).
- Trade-offs: mais um cache para invalidar; memoria um pouco maior. Atencao ao erro de "Recursive update" ja visto neste projeto.
- Validation: teste unitario; ligar `recordStats()` e comparar acertos (not-safe-on-production sem deploy).

### PERF-004 - Consulta presa nao tem teto no banco
- Severity: Medium | Confidence: Medium | Priority: P2 | Category: data-access
- Location: `configuracao/ConfiguracaoBancoDados.java:99`
- Problem: o codigo nao define `statement_timeout` nem `socketTimeout` nos pools.
- Principle: todo recurso compartilhado precisa de prazo.
- Evidence: o `HikariConfig` so define tamanho, minimo ocioso e deteccao de vazamento.
- Impact: o SSR desiste, mas o Postgres continua gastando o unico vCPU.
- Conditions: consulta patologica (busca incomum, plano ruim apos mudanca de dados). A URL do banco (nao lida) pode ja definir o prazo.
- Counter-evidence: o `LimiteConsultasPesadas` limita a 2 as consultas pesadas ao mesmo tempo.
- Why this might not matter: nenhum caso observado.
- Recommendation: `statement_timeout` na conexao do pool de leitura (ex.: 20-30 s), com folga ou excecao para os jobs de coleta.
- Alternatives: `ALTER ROLE ... SET statement_timeout` (pega tambem os jobs e o backup se usarem o mesmo usuario).
- Trade-offs: um job longo pode ser cortado se o prazo for global.
- Validation: `SHOW statement_timeout` (safe-on-production); teste local com `pg_sleep`.

### PERF-005 - Todos os jobs dividem uma unica thread
- Severity: Low | Confidence: High | Priority: P3 | Category: concurrency
- Location: `sincronizacao/AgendadorColetas.java`; `sincronizacao/ServicoSincronizacao.java:230`
- Problem: sem pool de agendamento configurado, o Spring usa uma thread (`scheduling-1` nos logs); as novas tentativas dormem 10 s nela.
- Conditions: quando uma coleta demora ou uma loja bloqueia (30/11 para 01/12: ~26 min de lotes com 403).
- Counter-evidence: a trava unica de coleta ja serializa a maioria dos jobs; os horarios sao escalonados.
- Recommendation: nao mexer agora. Se um job independente da trava atrasar, `spring.task.scheduling.pool.size: 2`.
- Validation: comparar horarios de conclusao nos logs.

## Olhei e nao reporto
- Pagina do jogo faz varias consultas por pedido (ofertas, DLCs, jogo base), mas em numero fixo: nao e N+1, e usa indices.
- Pool de 20 conexoes para 1 vCPU e generoso, mas as consultas pesadas ja sao limitadas a 2.
- Listagem do catalogo agrega antes do LIMIT (custo conhecido, documentado no codigo), com cache de 15 min e limite de concorrencia.
- `price_history` so grava em mudanca de preco.
- Chamadas HTTP externas tem prazo de conexao (5 s) e de resposta (20 s).

## Fora do escopo de performance
**SEC-001** (Kind: security | Confidence: High para o comportamento | Risk: Low): `steam/ServicoSteam.java:66` usa `followRedirects(ALWAYS)` (segue inclusive de https para http) numa URL vinda da ITAD, sem lista de hosts. Confirma a parte "segue redirecionamento" da issue #85. Sugestao: `Redirect.NORMAL` e recusar IP privado. Avaliar numa revisao de seguranca (o scan do Claude Security precisa de workflows habilitados).

## Dados para comparacao (JSON)

```json
{"date":"2026-12-02","scope":"backend-java","assessment":"healthy-for-current-load","findings":[
{"id":"PERF-001","stable_id":"0289a6119f90f802","severity":"Medium","confidence":"High","priority":"P2","category":"data-access"},
{"id":"PERF-002","stable_id":"c9e5fdc53498cfa4","severity":"Medium","confidence":"High","priority":"P2","category":"observability"},
{"id":"PERF-003","stable_id":"b450cae8c2b4ded4","severity":"Medium","confidence":"Medium","priority":"P2","category":"memory"},
{"id":"PERF-004","stable_id":"bb08cbd32cd360f5","severity":"Medium","confidence":"Medium","priority":"P2","category":"data-access"},
{"id":"PERF-005","stable_id":"3b536e9e9a3935af","severity":"Low","confidence":"High","priority":"P3","category":"concurrency"}]}
```
