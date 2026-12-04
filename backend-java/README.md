# Backend Java

Backend Spring Boot do Oferta Games.

## Arquitetura

- Java 21 + Spring Boot 3.
- Dois bancos PostgreSQL: dados de usuario no Supabase (`DATABASE_URL`) e catalogo num Postgres proprio na VM (`CATALOG_DATABASE_URL`).
- Supabase Auth para autenticar.
- ITAD como fonte principal de ofertas.
- Steam usado para complementar capa e classificar DLC quando existe oferta da loja Steam.
- Frontend Angular com SSR no container `oferta-games-frontend` da mesma VM Oracle (desde 10/11/2026; a Vercel esta pausada e nao publica mais).
- Deploy do backend na VM Oracle via Docker Compose + Caddy, disparado pelo GitHub Actions depois da CI (ver `deploy/oracle/` e `doc.md`). O mesmo workflow publica o frontend, compilado no runner, nao na VM.

## Padrao de codigo

Use portugues nos nomes do codigo Java:

- `ControladorJogos`
- `RepositorioJogos`
- `ServicoCatalogo`
- `ServicoAutenticacao`
- `ConfiguracaoBancoDados`

Termos externos ou marcas podem permanecer como no original, por exemplo `ITAD`, `Steam`, `Spring`, `Bearer` e nomes dos campos JSON que o frontend ja consome.

## Variaveis de ambiente

A lista completa e atual, com a explicacao de cada uma, esta no [`README.md` da raiz](../README.md#variáveis-de-ambiente-do-backend) e em [`deploy/oracle/.env.example`](../deploy/oracle/.env.example).

`DATABASE_URL` pode continuar no formato do Supabase pooler. A aplicacao converte internamente para JDBC e usa `sslmode=require` quando a URL nao trouxer query string.

## Endpoints

A referencia dos endpoints fica no [`doc.md`](../doc.md), secao "API HTTP". Health: `GET /actuator/health`; prontidao (bancos e schema): `GET /actuator/readiness`.

## Coletas agendadas

Rodam dentro do proprio backend quando `APP_SYNC_SCHEDULER_ENABLED=true` (nao ha workflow de sync no GitHub Actions): precos ITAD a cada 10 minutos, metadados e detalhes da Steam, conquistas, descoberta de jogos, ranking diario e Instant Gaming. Uma trava no banco garante uma coleta por vez. Intervalos no `application.yml`; regras no [`doc.md`](../doc.md), secao "Coletas e Atualizacao de Catalogo".

`POST /api/sync?page=0` continua disponivel para diagnostico e exige o cabecalho `X-Sync-Key`.

## Rodando localmente

Este projeto usa Java 21 e Maven.

```bash
cd backend-java
mvn spring-boot:run
```

## Deploy

O backend roda na VM Oracle (`deploy/oracle/compose.yml`: backend em blue/green, Postgres do
catalogo, o SSR do Angular no container `frontend`, Umami e Caddy com HTTPS). Todo push em `master`
que passa na CI dispara `.github/workflows/deploy-oracle.yml`. O script do backend so reconstroi o
container quando algo em `backend-java/` ou no `compose.yml` mudou; o mesmo workflow sempre publica
o frontend compilado no runner. A Vercel nao faz deploy.

As variaveis ficam em `deploy/oracle/.env` na VM; a lista completa, com a explicacao de cada uma,
esta em [`deploy/oracle/.env.example`](../deploy/oracle/.env.example). Backup e restauracao:
[`deploy/oracle/README-catalogo-db.md`](../deploy/oracle/README-catalogo-db.md).
