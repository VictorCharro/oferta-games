# Oferta Games - Contexto do Projeto

> Este arquivo e a fonte de verdade do projeto. Atualize-o sempre que uma decisao de arquitetura, schema, deploy, contrato de API ou fluxo relevante mudar. Nao registre segredos, tokens ou senhas aqui.

## Produto

O Oferta Games e um comparador de precos de jogos. Ele nao vende jogos: coleta ofertas de lojas parceiras por meio da API IsThereAnyDeal (ITAD), mostra o menor preco (em real, ou em dolar na regiao EUA) e encaminha o usuario para a loja. O site existe em portugues e em ingles (`/en`).

O produto tambem tem contas, Jogos Monitorados para alertas de preco, perfis publicos personalizaveis e conexao Steam e Xbox para biblioteca, horas e conquistas.

## Arquitetura Atual

| Camada | Tecnologia | Hospedagem atual |
|---|---|---|
| Frontend | Angular 21 + TypeScript | VM Oracle (Docker + Caddy) desde 10/11/2026; antes Vercel (ver "Migracao do front da Vercel pra VM Oracle") |
| Backend | Java 21 + Spring Boot 3 | Oracle Always Free via Docker |
| Banco de catalogo | PostgreSQL 17 (self-hosted) | Container Docker na propria VM Oracle |
| Banco de conta/perfil + Auth + Storage | PostgreSQL + Supabase Auth + Storage | Supabase |
| Precos | ITAD API | Consumida pelo backend |
| Perfil gamer | Steam OpenID + Steam Web API; Xbox via OpenXBL | Consumida pelo backend |

URLs de producao atuais:

- Frontend: `https://ofertagames.com` (SSR na VM Oracle desde 10/11/2026; `www.ofertagames.com` responde 301 para o dominio sem www). `https://ofertagames.vercel.app` nao redireciona: a Vercel pausou o projeto e essa URL responde 402.
- API: `https://api.ofertagames.com`
- Health check: `https://api.ofertagames.com/actuator/health`
- O Caddy ainda atende o host antigo `api.163.176.220.243.sslip.io` (ver "Dominio proprio"). Nao e a URL de producao.

**Dois bancos desde 10/09/2026** (ver "Migracao do catalogo pra fora do Supabase" em "Deploy e Operacao"): `DATABASE_URL` continua Supabase (conta, perfis, favoritos, Auth) e usa o transaction pooler dele — a conversao pra JDBC e feita pelo backend, com `prepareThreshold=0`, pois prepared statements persistentes nao sao compativeis com esse modo do Supavisor. `CATALOG_DATABASE_URL` e o Postgres novo, self-hosted na VM (games/game_details/game_achievements/offers/price_history/instant_gaming_catalog) — conexao direta, sem pooler, `sslmode=disable` (rede interna do Docker compose, sem TLS configurado no container).

## Deploy e Operacao

### Melhorias P2/P3 (19/10/2026)

- **Hover dos carrosseis (20/10/2026):** `.deals-row` tem `overflow-x: auto`, que tambem corta no eixo Y; o card subia 4px no hover e perdia o topo. Respiro de 6px em cima compensado por margem negativa (layout igual).

- **SHA de publicacao (#45):** workflow faz fetch e checkout detached do SHA aprovado pela CI; se master ja avancou, ignora a publicacao antiga. Evita publicar um commit nao testado por causa de `git pull master` e impede que uma CI antiga reverta uma versao nova. O checkout da VM fica detached; atualizacoes manuais devem fazer fetch/checkout explicitos ou usar o script de deploy manual que especifica a branch. Medicao isolada de biblioteca (2.000 jogos, 1.000 leituras, Node local): antes 57,29ms, depois 0,73ms; nao e medicao de carregamento completo ou de navegador.

- **Bloqueio de publicacao por auditoria (#44):** o inventario OSV completo tambem integra a CI dos pushes; seu resultado precisa passar para liberar o deploy Oracle. O workflow separado fica com PRs, verificacao semanal e execucao manual, evitando duas auditorias completas em cada push. As excecoes temporarias por ID continuam valendo.

- **Auditoria e atualizacoes (#44):** CI executa npm audit de producao (bloqueia high/critical); workflow separado OSV verifica npm e Maven com transitivas em pushes, compara novas vulnerabilidades em PRs e faz inventario semanal. Desde 20/10/2026 o envio SARIF esta desligado (`upload-sarif: false`): repositorio privado sem Advanced Security nao tem code scanning e o upload derrubava o job. Resultado fica no log; falha de scanner nao e convertida em sucesso. Dependabot abre PRs semanais (Angular agrupado), sem merge/deploy automatico dessas atualizacoes. Desde 19/10/2026 ignora versoes principais novas de npm e Maven (Angular 22, TypeScript 7, Spring Boot 4 etc. quebram o build e sao migracoes manuais); Actions seguem recebendo versoes principais. Alertas de seguranca nao sao afetados pelo filtro. A auditoria inicial motivou Spring Boot `3.5.16`, jsoup `1.23.2` e patches posteriores ao BOM: Tomcat `10.1.61`, PostgreSQL JDBC `42.7.14`, Jackson BOM `2.21.8` e Log4j `2.26.1`. Arvore efetiva final: 49 pacotes de runtime; OSV so aponta dois avisos Spring MVC nao aplicaveis a API JSON (sem SSE/fragmentos ou XsltView). Excecoes por ID em `backend-java/osv-scanner.toml`, justificadas e renovadas em 10/11/2026 com expiracao em 10/12/2026 (Spring 6.2.19 e a ultima da linha 6.2 OSS e a correcao OSS so existe no Spring 7.0.9, migracao maior; o codigo segue sem SSE/WebFlux/XSLT, conferido por busca). Reconferido em 25/11/2026 no Maven Central e no aviso da Spring: nao ha `spring-webmvc` 6.2.20 nem Spring Boot 3.5.17 (3.5.16 continua o ultimo 3.5); 6.2.20 e Enterprise Support Only e o unico fix OSS listado e 7.0.9. Spring Boot 4.0.10 ja traz Framework 7.0.11, mas e major (o Dependabot ignora major de proposito) e nao entrou neste passo. Qualquer introducao de SSE, WebFlux ou XSLT exige revisao imediata. Nao ha exclusao de pacote inteiro ou excecao sem prazo. Npm audit sem vulnerabilidades reportadas. Testes Java e SQL executados com as versoes novas. Em 20/10/2026 o OSV barrou o deploy por avisos novos em `vite` 7.3.6 e `@modelcontextprotocol/sdk` 1.31.0 (dev, fixados exatos pelo `@angular/build`/`@angular/cli` 21.2.27): `overrides` no `package.json` forcam 7.3.7 e 1.32.0. Remover os overrides quando um patch do Angular 21 trouxer versoes iguais ou maiores. Front (`frontend/osv-scanner.toml`): em 10/11/2026 o `undici` foi **corrigido de verdade** (`@angular/build`, `cli` e `ssr` 21.2.29 trazem 7.30.1; as 7 excecoes dele sairam) e restam `glob` 13.0.6 e `minimatch` 10.2.6 (dev, via `@angular/cli > pacote`, correcao so em major), com excecao ate 10/12/2026.

- **Prontidao de deploy (#45):** `ProntidaoBanco` e o contrato de schema esperado pela versao: verifica colunas de ranking/regiao/ingles, chave regional de ofertas, indice de rank valido, schema de travas/exclusao e catalogo nao vazio. Startup falha antes de atender HTTP se o contrato nao for cumprido. `/actuator/readiness` retorna apenas UP/DOWN, verifica os dois bancos com prazo de query de 3s e cache de 5s, e passa pelo rate limit. O deploy testa readiness da cor nova antes de desligar a antiga e confirma a rota publica; Caddy continua usando liveness para nao tirar todo o catalogo do ar por uma falha transitoria do Supabase. Nao ha DDL automatico: aplicar migrations aditivas antes, publicar, e so depois aplicar eventuais remocoes em outra entrega. Rollback de codigo exige schema ainda compativel; nao reverter banco apagando dados. Testados catalogo vazio, coluna ausente e cenarios de troca/falha blue-green.

- **Indices de usuario (#42):** adicionados os quatro indices de suporte a FKs no Supabase apos verificar que os indices existentes nao tinham os prefixos equivalentes. Tabelas de 24 a 112 KiB: criacao em transacao com lock_timeout de 2s. Migration `backend-java/sql/20261019_indices_chaves_usuario.sql` aplicada; todos os indices validos e nenhum aviso de FK sem indice no advisor. O plano de exemplo em colecoes permaneceu no indice anterior, o que e aceitavel com o volume atual; nao ha alegacao de ganho de latencia medido. Avisos de indice ainda nao usado sao esperados e nao justificam apagar indices novos. Migration da trava tambem aplicada, com nome alinhado ao historico remoto.


- **CSP aplicada (#41):** scripts limitados a mesma origem e eventos inline bloqueados (em 20/10/2026 tirado o `withEventReplay()` do `app-module.ts`: ele injetava dois scripts inline no HTML do SSR, bloqueados pela CSP e visiveis como erro no console; so perde a repeticao de clique dado antes da hidratacao, e o HTML do SSR nao tem mais script executavel inline, so os blocos `application/json`); inicializacao dos analytics movida para `public/analytics-init.js`. Conexoes limitadas a API, projeto Supabase, endpoint real dos Speed Insights e CDNs Steam usados pelo HLS; worker blob permitido para video. Estilos inline permanecem para os blocos personalizados/Angular. Validado build, SSR e navegacao hidratada ate a tela de login em navegador local sem erros/avisos de CSP. Login real com provedores, upload e trailer dependem de smoke test com sessao apos deploy.

- **DLCs em USD (#43):** refresh manual consulta EUA em lotes de ate 200 ids, incluindo jogo base e DLCs. Falha regional preserva BR e devolve `regioesPendentes: ["US"]`; a tela informa atualizacao parcial, inclusive se a releitura falhar. Omissao de um jogo na resposta continua preservando suas ofertas; lista explicitamente vazia remove ofertas ITAD daquela regiao. Testados gravacao do DLC em US e erro regional sem falso sucesso completo.

- **Desconto coerente (#40):** catalogo, listas relacionadas, filtros e ordenacao usam o preco original da oferta de menor preco, com desempate por id. Nao combina MIN(price) de uma loja com MAX(regular_price) de outra. Nome/URL seguem a mesma primeira oferta. Preco original ausente/zero nao gera percentual calculado. Validado em PostgreSQL local com BRL/USD, desconto minimo de 80% e caminhos normal/pre-paginado; as listas de descontos ja selecionavam precos da mesma oferta.

- **Biblioteca do perfil (#39):** busca/ordenacao reutilizadas enquanto biblioteca e filtros mantiverem a identidade; resultado visivel tambem reutilizado. Renderizacao inicial limitada a 60 jogos, com botao acessivel para mostrar mais 60; troca de filtro reinicia o limite. Busca continua considerando a biblioteca inteira. Teste com 2.000 jogos e 1.000 leituras confirma reutilizacao do resultado, filtros e paginacao; nao reduz o payload inicial da API.

- **Coletas (#38):** lease de 5 minutos renovado a cada 30s, com UUID por execucao. Renovacao/liberacao e conclusao do status verificam o proprietario. Falha no registro de inicio tambem libera a trava; perda de propriedade solicita interrupcao e impede conclusao com sucesso. Shutdown impede novas coletas e solicita interrupcao, liberando somente no finally do trabalho, sem antecipar para outra instancia. Boot e consulta de status ignoram execucoes cujo lease ja nao esta ativo. Migration `backend-java/sql/20261019_proprietario_trava_coleta.sql` obrigatoria antes do backend. Testes PostgreSQL cobrem expiracao, tomada por novo dono, liberacao tardia e preservacao do status em blue-green. Interrupcao e cooperativa: nao e transacao distribuida/fencing de cada escrita de catalogo.

- **Timeouts (#37):** builders HTTP do Spring limitam conexao a 5s e resposta a 20s. O Storage conserva seus limites especificos de 5s/15s. Resolucao de redirecionamentos Steam tambem tem prazo e preserva interrupcao da thread. Autenticacao distingue 401/403 (credencial invalida) de falha do provedor/rede/429 (503), sem cache negativo ou repeticao automatica de mutacoes. Testados servidor lento seguido de chamada normal e respostas 401/503/sucesso. O teste de timeout usa 500 ms contra servidor de 2 s (com 150 ms falhava de forma intermitente na CI).

### Correcoes P1 (18/10/2026)

- **Exclusao de conta (#36):** backend registra inicio duravel em `account_deletions`, bloqueia INSERT/UPDATE de avatars pela RLS, lista metadados de todas as subpastas em lotes de 1.000 e remove bytes pela API Storage com o bearer do titular. Nao usa chave administrativa nem DELETE SQL de objetos. So apaga `auth.users` depois de verificar ausencia de arquivos. Falha ou falta de progresso devolve 503, preserva a conta e permite repetir DELETE; nao existe processamento automatico em segundo plano. O marcador minimo (UUID/data, sem perfil ou imagens) permanece para negar uploads com JWTs antigos ainda validos. SELECT/DELETE do Storage continuam disponiveis durante a limpeza. Um lock transacional por usuario serializa uploads com o inicio da exclusao; validado com duas conexoes concorrentes em PostgreSQL local. O cache de autenticacao da instancia e invalidado ao concluir; outras instancias conservam o limite preexistente de 60s.
- **Migration P1 aplicada:** `backend-java/sql/20261018_exclusao_conta_storage.sql` (versao `20261018201521` no historico do Supabase) aplicada no Supabase `oferta-games-sp` em 18/10/2026, antes da publicacao do backend. Nao aplicar no catalogo. Criada pelo CLI e alinhada a versao registrada pelo MCP. Verificados RLS, ausencia de escrita pelos clientes e duas policies restritivas. Advisor de seguranca sem novos avisos; continua o aviso anterior de protecao contra senhas vazadas desativada. Teste SQL local reproduzivel: `psql -v ON_ERROR_STOP=1 -f backend-java/src/test/resources/conta-storage-regressao.sql`, exclusivamente em banco descartavel; testes Java de concorrencia habilitados por `TEST_CONTA_JDBC=jdbc:postgresql://127.0.0.1:<porta>/conta_p1?user=postgres`.
- **Migrations do Supabase ficam em `backend-java/sql/`, nunca em `supabase/migrations/`** (19/10/2026; a pasta voltou nas #38/#42 e quebrou o check de novo): a integracao do Supabase com o GitHub (check "Supabase Preview") so roda quando essa pasta existe, e falha se ela nao tiver as 37 versoes ja aplicadas no banco ("Remote migration versions not found in local migrations directory"). O projeto aplica migration pelo MCP/painel, nao por essa pasta.

- **Xbox (#35):** inicio autenticado e tentativa unica por aba, validade de 10 minutos; retorno apenas prepara uma previa. O usuario confirma explicitamente o gamertag antes de `POST /confirmar` salvar o vinculo (confirmacao unica, 5 minutos). A documentacao/SDK oficial OpenXBL consultada nao garante eco de `state` ou PKCE: nao presumir esse suporte. A previa e obrigatoria para impedir vinculo automatico de codigo injetado. Tokens Xbox ficam somente no servidor; caches limitados a 500 entradas. Reinicio/troca de instancia durante o fluxo pode exigir iniciar novamente, falhando de forma segura. Testes cobrem expiracao, troca de conta, retorno sem inicio, replay e ausencia de gravacao antes do consentimento. Validacao real de login Microsoft precisa ser feita apos deploy com uma conta de teste.

- **Isolamento da sessao (#34):** notificacoes e respostas do Fale conosco limpam o estado imediatamente em qualquer troca de identidade; leituras, erros e escritas atrasadas da geracao anterior nao alteram a conta atual. Validado com respostas atrasadas apos logout, troca direta A/B e escrita antiga que nao pode encadear uma chamada na sessao nova.

- **Dependencias (#33):** Angular core/router/compiler/platform-server em `21.2.25`; CLI/build/SSR em `21.2.27`, com versoes diretas fixadas e lockfile regenerado. `npm ci` funciona com npm 10.9.2; a resolucao do novo lockfile usou npm 11.12.0 para contornar falha interna do Arborist do npm antigo. Auditoria completa e de producao sem vulnerabilidades reportadas na data da revisao. Build de producao e testes Angular passaram; permanecem avisos anteriores de tamanho de SCSS e optional chaining no admin.

### Revisao de confiabilidade e performance (20/09/2026)

- **Preparacao do deploy:** o schema completo do catalogo esta em `backend-java/sql/catalogo/000_base.sql`, apenas para banco vazio. Em banco existente, aplicar `001_validade_ranking.sql` antes do backend e `002_busca_titulo.sql` sem transacao externa (indice concorrente). Nao executar esses arquivos no Supabase. Instrucoes, limites e medicao local no README dessa pasta. Esta revisao foi validada localmente; nao implica migrations ou deploy executados em producao.
- **Busca e falhas HTTP:** o autocomplete recupera erros dentro do `switchMap`, mantendo as proximas buscas ativas. O catalogo avanca a pagina apenas apos sucesso; falha em pagina seguinte permite repetir aquela pagina. As secoes secundarias da Home mostram falha e tentativa novamente.
- **Precos consistentes:** favoritos e colecoes do perfil excluem `LojasBloqueadas` ao calcular o menor preco. Ofertas empatadas no catalogo usam `id` como desempate estavel. Refresh manual substitui somente ofertas ITAD do jogo presente na resposta; resposta omitida preserva precos, lista explicitamente vazia remove ofertas dessa fonte. DLCs sao consultados em lotes de ate 200 ids.
- **Alertas:** refresh manual e Instant Gaming tambem comparam o minimo antes/depois. A rodada agendada consulta em lote quais jogos com queda possuem monitoradores antes de buscar seus detalhes e inserir notificacoes. Os dois bancos continuam independentes: nao ha transacao distribuida ou fila duravel de alertas.
- **Monitorados:** POST/DELETE precisam ter sucesso antes de mudar o estado local; falhas ficam visiveis nos controles. Leituras anteriores a uma escrita ou troca de conta sao descartadas; a nova conta recebe uma leitura propria.
- **Privacidade:** horas e contagens de conquistas ocultas passam como `null` tambem nos jogos da biblioteca, favoritos e colecoes. Atividades de conquistas e blocos dependentes dessas permissoes sao filtrados para visitantes. O dono continua vendo seus dados.
- **Historico:** preserva o ultimo preco anterior ao corte de retencao. A leitura apresenta esse valor no inicio da janela, evitando perder a referencia de jogos sem mudanca recente. Remocao de ofertas ITAD registra eventual novo minimo de outra fonte.
- **Home:** a ordem sorteada no SSR e transferida ao navegador por `TransferState`, evitando novo sorteio na hidratacao. O HTML em cache na CDN compartilha a mesma ordem durante sua validade; nao ha promessa de sorteio diferente por visita. Autoplay roda apenas no navegador. O aquecimento apos invalidacao inclui a chave de lancamentos.
- **Perfil:** ordenacoes de horas/platinados sao reutilizadas enquanto a referencia da biblioteca nao mudar; reordenacao manual invalida o calculo. Cards e blocos usam `trackBy` com identidade de jogo/plataforma. Criar um array novo com `slice` por si so nao recria cards quando os objetos mantem a identidade.
- **Validacao:** testes Java de regressao e quatro testes SQL em PostgreSQL 17 local descartavel (historico, ranking, reconciliacao e busca); testes Angular e build de producao. O indice trigrama acelerou termos seletivos, mas a medicao tambem mostrou regressao para um termo amplo; manter o limite de concorrencia e acompanhar planos em producao.

O `Dockerfile` faz o build Maven em imagem Java 21 e inicia o JAR com limite de heap `-Xmx384m`. O Render esta desligado e nao deve receber novos deploys. Nao existe workflow de sincronizacao recorrente no GitHub Actions.

### Variaveis do backend

| Variavel | Obrigatoria | Uso |
|---|---:|---|
| `DATABASE_URL` | sim | PostgreSQL Supabase pelo pooler (conta, perfis, favoritos) |
| `CATALOG_DATABASE_URL` | sim | PostgreSQL self-hosted na VM (catalogo) — `?sslmode=disable`, sem pooler |
| `STATEMENT_TIMEOUT_SEGUNDOS` | nao | Teto de cada consulta nos dois pools, em segundos (padrao 15; ver "Performance do backend") |
| `CATALOGO_DB_PASSWORD` | sim | Senha do usuario `catalogo` no Postgres self-hosted; usada tambem pelo `compose.yml` pra subir o container |
| `SUPABASE_URL` | sim | Validacao de tokens Supabase |
| `SUPABASE_ANON_KEY` | sim | Validacao de tokens Supabase |
| `ITAD_API_KEY` | sim | Coleta e refresh de ofertas |
| `STEAM_WEB_API_KEY` | sim para Steam | Biblioteca, horas e conquistas Steam |
| `XBL_APP_KEY` | sim para Xbox | "Public Key" do "Xbox App" criado no painel OpenXBL (xbl.io), usado no fluxo OAuth de login Xbox |
| `PUBLIC_BACKEND_URL` | sim para Steam | URL publica do backend para retorno OpenID |
| `FRONTEND_URL` | sim | URL do frontend para redirecionamentos (Steam) e pra montar as URLs do `sitemap.xml` (`app.frontend-url`) |
| `CORS_ALLOWED_ORIGINS` | sim | Separar por virgula; incluir `https://ofertagames.com` e `http://localhost:4200` |
| `APP_SYNC_SCHEDULER_ENABLED` | sim | `true` em producao |
| `ADMIN_USER_IDS` | sim para o admin | UIDs do Supabase com acesso a `/api/admin/**` |
| `SSR_API_TOKEN` | sim em producao | Identifica as chamadas do SSR no limite de requisicoes |
| `UMAMI_URL`, `UMAMI_USUARIO`, `UMAMI_SENHA`, `UMAMI_WEBSITE_ID` | nao | Aba "Acessos" do admin; vazio desliga |
| `CONTATO_ANEXOS_DIR` | nao | Pasta dos anexos do Fale conosco (o compose usa um volume) |
| `INDEXNOW_KEY` | nao | Chave publica do IndexNow |
| `APP_SYNC_SCHEDULER_PRICE_DELAY_MS` | nao | Padrao `600000` (10 min); os demais intervalos estao no `application.yml` |
| `APP_SYNC_SCHEDULER_STEAM_DELAY_MS` | nao | Padrao `900000` (15 min) |
| `SYNC_SECRET_KEY` | sim para endpoint legado | Protege `POST /api/sync` |
| `ALERTA_WHATSAPP_TELEFONE` | nao | Numero com DDI que RECEBE o aviso de erro (CallMeBot) — ver "Quando algo cair" |
| `ALERTA_WHATSAPP_APIKEY` | nao | Apikey do CallMeBot pareada com esse numero — ver "Quando algo cair" |
| `GITHUB_ISSUES_TOKEN` | nao | Token fine-grained (so Issues: Read and write no repo) que abre issue `erro` por erro novo; vazio desliga — ver "Quando algo cair" |
| `GITHUB_ISSUES_REPO`, `GITHUB_ISSUES_LABEL`, `GITHUB_ISSUES_ORIGENS` | nao | Padrao `VictorCharro/oferta-games`, `erro` e `servidor` (use `servidor,navegador` pra incluir erros do navegador) |
| `PORT` | nao | Padrao `8080`; o `compose.yml` da VM define `PORT=8080` |

Nunca colocar essas variaveis no Git ou em arquivos do frontend.

### Oracle

A VM Oracle Always Free em Sao Paulo roda Ubuntu 24.04 ARM com `1 OCPU` e cerca de 4 GB de RAM (medido em 04/12/2026), sem swap. Ela atende a producao. O compose da VM fica em `deploy/oracle/compose.yml`, com o arquivo secreto `deploy/oracle/.env` criado somente no servidor (modelo em `.env.example`). Reiniciada em 02/12/2026 (kernel 7.0.0-1017-oracle).

O Caddy e executado no mesmo compose e entrega HTTPS na frente do backend e do SSR, que nao expoem porta fora da rede Docker. A API publica e `https://api.ofertagames.com` (health em `/actuator/health`). O host antigo `api.163.176.220.243.sslip.io` continua no `Caddyfile` so como sobra da troca de 17/10/2026. O frontend deixou o Render e, em 10/11/2026, tambem a Vercel: o SSR roda no container `oferta-games-frontend` da mesma VM (ver "Migracao do front da Vercel pra VM Oracle").

O workflow `.github/workflows/deploy-oracle.yml` publica backend e frontend na VM por SSH depois que a CI de um push na `master` passa (o backend so e reconstruido quando `backend-java/` ou o `compose.yml` mudam); exige os segredos `ORACLE_HOST` e `ORACLE_SSH_PRIVATE_KEY_B64` no GitHub. **Deploy automatico funcionando (06/08/2026)**: o bloqueio de billing (resolvido em ~31/07) foi seguido por outra falha (`Load key "/home/runner/.ssh/id_oracle": error in libcrypto` / `Permission denied (publickey)`) mesmo com uma chave nova gerada e testada via SSH direto — o problema era o secret `ORACLE_SSH_PRIVATE_KEY` (texto puro) se corrompendo na ida/volta pelo GitHub (provavel questao de quebra de linha). Corrigido gerando um par de chaves novo, adicionando a publica em `~/.ssh/authorized_keys` da VM, e guardando a privada em base64 no secret `ORACLE_SSH_PRIVATE_KEY_B64` — o workflow decodifica com `base64 -d` antes de usar. O secret antigo (`ORACLE_SSH_PRIVATE_KEY`) foi removido. O deploy manual continua disponivel como alternativa:

```powershell
.\scripts\deploy-oracle.ps1 -ChaveSsh "<caminho da chave SSH da VM>"
```

O script conecta na VM, atualiza o `master`, roda o mesmo `deploy/oracle/deploy.sh` do workflow com `FORCAR=1` (blue-green, ver abaixo) e valida o health check. A chave da VM usada para baixar o repositorio continua somente leitura.

### Deploy sem derrubar o site (12/09/2026)

Sintoma relatado: depois de publicar, o site demorava muito pra voltar e as vezes nao carregava. **Cinco causas independentes**, todas achadas medindo a VM — e as duas ultimas so apareceram porque o resultado real foi conferido em vez de confiar no "deploy verde".

1. **Todo push recriava o container do backend**, mesmo commit so de frontend (`docker compose up -d --build` recria sempre; provado por `--dry-run`, que mostra `catalogo-db`/`caddy` como `Running` e `backend` como `Recreate`). Como o site e SSR, a Vercel precisa da API pra renderizar: API fora = **pagina em branco**, nao "dado faltando". Agora a VM decide pelo que mudou, e `build` + `up -d` no lugar de `up -d --build`.
2. **A referencia do "ja publicado" era o checkout, nao a imagem.** Um deploy que morre no meio deixa a VM no commit novo com a imagem velha; o proximo comparava HEAD-antes com HEAD-depois, via "backend nao mudou" e pulava. Agora existe o marcador `.deployed-sha`, gravado **so no fim** de um deploy bem sucedido (ignorado no git, vive so na VM).
3. **Trava de coleta orfa.** Deploy no meio de uma coleta deixava `sync_locks` preso ate o lease de 30 min expirar, e **toda** coleta era pulada nesse intervalo (caso real: trava tomada as 20:33:43, container recriado 35s depois, precos/steam/detalhes pulados). `ServicoExecucaoColeta` ganhou `@PreDestroy` que devolve a trava — so se for esta instancia que a tomou, porque liberar a de outro processo permitiria duas coletas simultaneas.
4. **O script do deploy era engolido pelo proprio stdin.** Ele ia pra VM por `bash -s` e o `docker compose exec -T` do reload do Caddy consumiu o resto: o deploy parava ali, nunca publicava o backend e **saia com sucesso**. Agora vai como arquivo pra `/tmp` e roda de la.
5. **`CMD ["sh","-c","java ..."]` deixava o shell como PID 1**, e o shell nao repassa SIGTERM: o Java so morria no SIGKILL. Ou seja, `server.shutdown: graceful`, `stop_grace_period` e o `@PreDestroy` eram **configuracao inerte**. O log denunciava (`INFO 8 ---` = java no PID 8). Com `exec` no CMD o java vira PID 1; confirmado depois: `INFO 1 ---` e "Commencing graceful shutdown" / "Graceful shutdown complete" no log.

**O que o deploy faz hoje** (logica em `deploy/oracle/deploy.sh`, chamada pelo `.github/workflows/deploy-oracle.yml` depois do `git pull` e pelo deploy manual): compara `.deployed-sha` com o commit novo e toma **duas decisoes separadas** — publicar o backend (mudou `backend-java/` ou `compose.yml`, ou `workflow_dispatch`/`FORCAR=1`, ou nenhuma cor de pe) e mexer no Caddy (mudou o `Caddyfile`). Antes o script inteiro ia dentro do YAML e era copiado pra `/tmp`; virou arquivo versionado pra o deploy manual usar a mesma logica e pra ser testavel. No fim, um passo confere a API pela URL publica (ate 100s), validando Caddy + TLS + backend de uma vez; era o que teria pego a causa 4 na hora.

**Caddyfile e recriado, nao recarregado.** Ele entra por bind mount de *arquivo*, que aponta pro inode; `git pull` escreve um arquivo novo e renomeia, entao o container continua vendo o antigo e um `caddy reload` rele o arquivo velho (aconteceu: host com a config nova, container sem). Recriar custa ~1s e so acontece quando o Caddyfile muda; os certificados ficam no volume `caddy_data`.

### Blue-green: deploy sem nenhum segundo fora do ar (16/10/2026)

Antes, publicar o backend parava o container e subia o novo: ~10s em que o Caddy segurava as requisicoes (paragrafo abaixo), o site SSR ficava travado esperando a API e a coleta em andamento morria. Agora:

- **Duas copias do backend** no `compose.yml`: `backend-blue` e `backend-green` (bloco `x-backend` comum), imagens `oferta-games-backend:blue` / `:green`, containers `oferta-games-backend-blue` / `-green`. Normalmente so uma fica ligada. Sem `build:` no compose (quem compila e o deploy) e com `pull_policy: never`.
- **O Caddy conhece as duas** (`reverse_proxy backend-blue:8080 backend-green:8080`, `lb_policy first`) e faz **health check ativo** em `/actuator/health` a cada 2s. Esse endpoint e o `ControladorSaude`, que nao depende de banco: de proposito, senao um Supabase fora tiraria as duas cores da lista e o Caddy devolveria 503 em tudo. O Caddy nao e recriado nos deploys de backend.
- **Sequencia do deploy:** descobre a cor no ar -> `docker build -t oferta-games-backend:<cor parada>` (a ativa segue atendendo) -> sobe a cor parada -> espera ela responder `/actuator/health` (perguntando de dentro do container do Caddy, ate 2 min) -> **se nao responder, desliga a nova, falha o deploy e a antiga segue no ar sem ter sido tocada** -> se responder, desliga a antiga com o shutdown gracioso (`stop -t 30`; o Caddy repete na nova o que for recusado) -> `docker tag` da imagem nova na marca da cor parada (se alguem ligar a parada na mao, sobe o codigo atual) -> grava o marcador.
- **Cor parada pelo deploy fica parada**: `stop` e nao `rm`, e com `restart: unless-stopped` ela nao volta num reboot da VM.
- **Jobs agendados nao rodam em dobro**: a sobreposicao das cores dura menos de 1 min e todo `@Scheduled` tem `initialDelay` de 4 a 11 min, entao a cor nova nunca dispara um job enquanto a antiga vive; as coletas ainda passam pela trava `sync_locks`. Coleta em andamento na cor antiga e interrompida como antes (o `@PreDestroy` devolve a trava) e a nova retoma no proximo horario.
- **Memoria**: a VM tem 3,9 GB e nenhuma swap; com as duas cores juntas por alguns segundos sobra folga (backend usa ~420 MB). A CPU e uma so: durante o boot da nova a antiga fica um pouco mais lenta.
- **Migracao do container unico** (primeiro deploy com este esquema, cor "legado"): sobe `backend-blue`, espera responder, **so entao** recria o Caddy com o Caddyfile novo (que so conhece as cores; recriar antes derrubaria o site ate o build terminar), e por fim para e remove o antigo `oferta-games-backend`. Unico ~1s fora do ar: o da recriacao do Caddy, uma vez.
- **Teste sem VM**: `deploy/oracle/teste-deploy.sh` roda o `deploy.sh` com `docker` e `git` falsos e confere as decisoes (ordem de subir/desligar, falha da nova, migracao, so-frontend, so-Caddyfile, forcado). Roda na CI (job `deploy`), entao o deploy so dispara se ele passar. Foi validado estragando o script de proposito (sem o abort da cor nova; Caddy recriado cedo demais): o teste pegou as duas.
- **Monitoramento** (`monitoramento.yml`) alerta quando **nenhuma** das duas cores esta rodando; uma parada e o normal.
- **Logs**: `docker logs` da cor ativa: `docker ps --filter name=oferta-games-backend` mostra qual esta de pe.

**O proxy segura a requisicao durante o restart.** `lb_try_duration 25s` no `reverse_proxy`: enquanto o backend sobe, o Caddy espera em vez de devolver 502 na hora. So vale pra falha de **conexao**, quando nada foi enviado ainda, entao POST/PUT nao correm risco de rodar duas vezes. Medido num restart controlado: **nenhuma requisicao falhou**, e o pior caso foi uma que levou **11,7s** e respondeu 200 — antes, aquela janela virava 502 e, com SSR, pagina em branco.

**Delays iniciais do scheduler contam a partir do boot**, entao cada deploy reiniciava esse relogio e jogava a coleta de precos (a mais pesada) 60s depois de subir, com a JVM fria, no unico vCPU — load chegou a **10,68**. Escalonados pra 4min (precos), 8min (steam) e 11min (detalhes).

### Migracao do catalogo pra fora do Supabase (10/09/2026)

O banco Supabase free (cota de 500MB) bateu 89% de uso (442MB) mesmo depois da limpeza de 01/09/2026 — as tabelas de catalogo (`games`/`game_details`/`game_achievements`/`offers`/`price_history`/`instant_gaming_catalog`) sao 90%+ do banco e crescem organicamente pelos jobs de sincronizacao (nao e bug, e o catalogo funcionando). Como nao guardam dado de usuario (sem FK com `auth.users`), foram movidas pra um Postgres 17 self-hosted, container `catalogo-db` no mesmo `compose.yml` do backend, na VM Oracle — sem cota, sem porta exposta pro host (so acessivel pela rede interna do Docker compose). Banco caiu pra 15MB no Supabase.

**Auth e tudo ligado a usuario continuam 100% no Supabase** (favoritos, perfis, avaliacoes, notificacoes, conexoes Steam/Xbox) — inclusive o cascade delete de `auth.users` pra esses dados, que so funciona porque estao no mesmo Postgres que o Auth. Ver "Schema Relevante" abaixo pra saber qual tabela mora em qual banco.

`ConfiguracaoBancoDados` sobe dois `DataSource`/`JdbcClient`/`JdbcTemplate`/`PlatformTransactionManager` — o do Supabase e `@Primary` (usado por quem nao pede qualifier), o do catalogo e qualificado `"catalogo"`. Sete repositorios so usam catalogo (`RepositorioJogos`, `RepositorioDescontos`, boa parte de `RepositorioInstantGaming`); cinco fazem JOIN entre tabela de usuario e tabela de catalogo e foram reescritos pra buscar nos dois bancos e juntar em Java (`RepositorioFavoritos`, `RepositorioFavoritosPerfil`, `RepositorioAtividadesPerfil`, `RepositorioColecoesPerfil`, `RepositorioNotificacoes`) — perderam a garantia de integridade referencial entre as duas pontas (ex: nada impede um `favorites.game_id` apontar pra um jogo que nao existe mais no catalogo), mas o app nunca deleta jogos do catalogo (so upsert), entao isso e teorico ate hoje.

**Backup** (reescrito em 13/09/2026, issue #15): **nenhum dos dois bancos tem backup automatico por fora** — o `catalogo-db` e um container, e o Supabase **free** nao inclui backup (a frase antiga "o Supabase faz backup sozinho" estava errada; isso e do plano Pro). `deploy/oracle/backup.sh` roda via cron diario as 4h e faz os dois: `pg_dump` do catalogo e dos schemas `public` + `auth` do Supabase, valida cada dump, mantem 7 diarios + domingos de 5 semanas, e opcionalmente copia pra fora da VM (`BACKUP_RCLONE_REMOTE`) e avisa um heartbeat (`BACKUP_HEARTBEAT_URL`). Configuracao, copia externa na Oracle sem chave no disco e restauracao testada: `deploy/oracle/README-catalogo-db.md`.

O script anterior (`backup-catalogo.sh`) **nunca rodou pelo cron**: a linha redirecionava o log pra `/var/log/backup-catalogo.log`, que o usuario `ubuntu` nao pode criar, e o shell falhava no `>>` antes de executar o script — sem log, sem erro, sem nada. Ficou de 10/09 a 13/09 so com o dump manual da migracao. O log agora vai pra `/opt/backups/backup.log`. Sem catalogo restauravel, um `catalogo-db` novo sobe saudavel mas **vazio**, e toda query de catalogo quebra com "relation games does not exist" sem aviso nenhum antes disso.

**Cinco bugs reais surgiram nas primeiras horas em producao** (nenhum deles apareceu na verificacao manual antes do deploy — so sob trafego/jobs reais):

1. Declarar so o `JdbcClient`/`PlatformTransactionManager` do catalogo (com `@Qualifier`, sem `@Primary`) fez a autoconfiguracao do Spring Boot desistir de criar o bean default do Supabase (`@ConditionalOnMissingBean`) — o unico `JdbcClient` restante no contexto (o do catalogo) foi injetado em todo mundo sem qualifier, inclusive `EstadoColeta` (tentou rodar `UPDATE coleta_status`, tabela que ficou no Supabase, contra o catalogo). Fix: declarar os dois pares explicitamente, nunca depender da autoconfiguracao condicional quando ha mais de um `DataSource`.
2. `pg_restore -t <tabela>` copiou tabela+dados mas nao as sequences de auto-incremento (`games_id_seq`, `offers_id_seq`, `price_history_id_seq`, `game_achievements_id_seq`) nem os `DEFAULT nextval(...)` das colunas `id` — invisivel ate o primeiro INSERT sem id explicito (a sincronizacao de precos agendada), que travava com "null value in column id" e derrubava o backend em loop. Fix: recriar as 4 sequences a partir do `MAX(id)` atual de cada tabela.
3. `catalogo-db` usava o `shm_size` padrao do Docker (64MB) — insuficiente pra queries com hash/sort grande (`/api/deals/top`, `DISTINCT ON` + `LATERAL` no catalogo inteiro) sob varias requisicoes concorrentes, chegando a "could not resize shared memory segment: No space left on device" quando o trafego voltou de uma vez apos o site sair do ar. Fix: `shm_size: '256mb'` no `compose.yml`.
4. `RepositorioInstantGaming` foi movido inteiro pro datasource do catalogo, mas `instant_gaming_scan_cursor` (cursor da varredura) nunca fez parte da migracao — ficou no Supabase. So `buscarUltimoIdEscaneado`/`avancarCursor` usam `jdbc` (Supabase); o resto da classe usa `jdbcCatalogo`.
5. Pool do catalogo com `maximumPoolSize=5` (numero herdado do dimensionamento pro Supabase free/pooler) esgotou sob trafego real (varias queries da Home concorrentes + o job de sincronizacao brigando pelas mesmas 5 conexoes) — `SQLTransientConnectionException: Connection is not available`. Sem teto de plano nesse Postgres, subido pra 20; `leakDetectionThreshold=20000` ligado nos dois pools pra qualquer vazamento futuro logar a stack trace de quem segurou a conexao.

**Limitacao de capacidade conhecida, nao um bug**: a VM Oracle tem so **1 vCPU**. Testar com ~30 requisicoes pesadas simultaneas (fora do padrao real de trafego) derruba o unico nucleo (load average > 8) e faz ate leituras simples darem timeout por alguns minutos, ate a fila esvaziar sozinha. Se o trafego real crescer, isso pode virar gargalo genuino — nao ha acao tomada por enquanto, sem gatilho real ainda.

### Testes e CI (10/08/2026)

Ate 10/08/2026 o projeto nao tinha testes de verdade: o backend nao tinha `src/test` nenhum, e o frontend so tinha o `app.spec.ts` padrao do `ng generate`, nunca adaptado (chegava a checar um texto — "Hello, frontend" — que nem existe mais no app, e quebrava com `NG0304` por `app-sidebar` nao estar declarado no modulo de teste).

- **Backend** (`backend-java/src/test/java`, JUnit 5 + Mockito via `spring-boot-starter-test`, sem contexto Spring pra ficar rapido):
  - `comum/ClassificadorDlcTest`, `ConteudosNaoJogosTest`, `JogosBloqueadosTest`, `LojasBloqueadasTest`, `GeradorSlugTest`: cobrem as classes de classificacao/filtro/slug usadas em quase toda query do catalogo — sao puras (sem I/O), risco alto de regressao silenciosa se alguem mexer no regex sem perceber.
  - `jogos/ServicoCatalogoTest`: cobre `atualizarPrecos` com `RepositorioJogos`/`ClienteItad`/`ServicoInstantGaming` mockados — cooldown de 5min (bloqueia e libera), cascata de preco pras DLCs (soma corretamente, DLC sem preco nao derruba o jogo principal, cooldown so registra no jogo principal), e `JogoSemItadException` quando nao ha nenhuma fonte de preco. Essa e a logica mais nova e mais arriscada do backend (adicionada nesta mesma sessao), entao ganhou o teste mais pesado.
  - Rodar localmente: `cd backend-java && mvn test` (ou `mvn -o test` se os plugins do Maven ja estiverem em cache local, sem precisar de rede).
- **Frontend** (`*.spec.ts` ao lado de cada arquivo, Vitest + jsdom via `@angular/build:unit-test` — **nao e Karma/Jasmine**, entao nao precisa de Chrome/browser real nem em CI):
  - `services/filters.spec.ts`, `services/store-brand.spec.ts`: funcoes puras de classificacao de DLC e de marca/plataforma de loja, usadas em varias paginas (catalogo, home, cards).
  - `components/game-card/game-card.spec.ts`: calculo de desconto e formatacao de preco, instanciando a classe direto (sem `TestBed`) com stubs dos servicos injetados — evita ter que montar `HttpClient`/Supabase por tras de `FavoritesService`/`AuthService` so pra testar um calculo.
  - `pages/game-detail/game-detail.spec.ts`: rotulo do botao de refresh durante o cooldown (`Object.create(GameDetail.prototype)` pra pular o construtor, que tem ~9 dependencias via DI, e testar so o getter `rotuloBotaoRefresh`).
  - `app.spec.ts`: reescrito pra testar de verdade o comportamento de `App` (esconder sidebar/topbar na rota `/login`), com `NO_ERRORS_SCHEMA` pra nao precisar declarar `app-sidebar`/`app-topbar` no modulo de teste.
  - Rodar localmente: `cd frontend && npm test -- --watch=false`.
- **CI** (`.github/workflows/ci.yml`, novo, separado do `deploy-oracle.yml`): roda em todo push (qualquer branch) e em pull requests pra `master`. Dois jobs paralelos e independentes — `backend` (`mvn -B test` com JDK 21 via `actions/setup-java`) e `frontend` (`npm ci` + `npm test -- --watch=false` + `npm run build`, com Node 22 via `actions/setup-node`).
- **Deploy so depois da CI passar (10/08/2026)**: `deploy-oracle.yml` nao dispara mais direto por `push`; agora usa `workflow_run` acionado pela conclusao do workflow `CI` em `master`, com `if: github.event.workflow_run.conclusion == 'success'` — se a CI falhar, o job de deploy nem roda. `workflow_dispatch` continua disponivel pra deploy manual explicito, sem depender da CI. Sempre deploya quando o job roda (sem tentar adivinhar "mudou backend?"): uma primeira versao usava `git diff HEAD^ HEAD` pra pular deploys "irrelevantes", mas isso comparava so o ultimo commit — um push com mudanca real de backend cuja CI falhou, seguido de um push so corrigindo a CI (sem tocar `backend-java/`), fazia o diff do segundo commit sozinho dar "nao relevante" e o deploy real ficava parado sem ninguem notar. `git pull --ff-only` na VM ja e barato/idempotente quando nao ha nada novo, entao sempre deployar nao tem custo real.
- **Dependencias (26/11/2026):** Angular 21.2.26 (build/cli/ssr 21.2.30), supabase-js 2.119.2, hls.js 1.7.4, prettier 3.10.1, tslib 2.9.1, jsoup 1.24.1 e osv-scanner-action 2.7.1. Ao subir o Angular com npm, atualizar os pacotes juntos; se der ERESOLVE, apagar do `package-lock.json` so as entradas `@angular*`/`@schematics` e reinstalar. As 4 excecoes do OSV foram reconferidas e vencem em **10/01/2027** (Spring OSS ainda em 6.2.19; glob/minimatch so corrigem em major que o `pacote` do @angular/cli nao usa). Em 01/12/2026 entrou a 5a, `GHSA-qxr8-q827-836c` (glob 13.0.6, so desenvolvimento, CVSS 6.3, corrigida so no glob 14), tambem ate 10/01/2027; o @angular/cli 22.3 ja existe, entao reavaliar quando migrarmos pro Angular 22. No mesmo dia (avisos publicados em 01/12) vieram mais tres, todos so de desenvolvimento: `cross-spawn` 7.0.6 (CVSS 9.2, so Windows) foi **corrigido de verdade** subindo o lock pra 7.1.2 (`npm update cross-spawn`, mesma major), e `minimatch` (`GHSA-c859-jr93-m5j4`) e `tar` (`GHSA-25mm-r35j-6hgm`) entraram como excecoes ate 10/01/2027, porque so corrigem em major (11 e 8). Em 02/12 sairam mais 19 avisos so do `tar`: o lock subiu pra 7.5.24 (corrige 1) e, por decisao do dono, o pacote `tar` inteiro e ignorado ate 10/01/2027 (`PackageOverrides` no `frontend/osv-scanner.toml`, no lugar da excecao `GHSA-25mm-r35j-6hgm`). **Ate la, aviso novo do `tar` nao aparece.** Vale so porque e dependencia de desenvolvimento; nao usar o mesmo atalho em pacote que vai pra producao. Em 07/12 (aviso publicado em 04/12) o CI barrou o deploy do Caddy por mais um aviso do glob 13.0.6, `GHSA-c6wh-w8c3-cv3g` (CVE-2026-144291, CVSS 6.3, `ignore` absoluto ignorado quando root/cwd tem chaves; correcao so no glob 14.0.6): por decisao do dono entrou como excecao ate 10/01/2027, igual as outras do glob.
- **PR do Dependabot com check vermelho da Vercel** ("Account is blocked"): e a integracao Git da Vercel que continua ligada ao repositorio depois da migracao; desligar no painel da Vercel. Os checks que valem sao os do GitHub Actions.

### SEO (SSR), sitemap e headers de seguranca (10/08/2026)

O site era 100% CSR (client-side rendering): o servidor mandava um HTML quase vazio e o JS montava tudo depois, entao toda pagina indexava com o mesmo `<title>`/meta generico do `index.html`, sem nome/preco do jogo especifico, e links compartilhados (WhatsApp/Discord/Twitter) nao mostravam preview nenhum. Convertido pra SSR de verdade (nao so prerender estatico, ja que preco muda a cada 10min e prerender geraria HTML desatualizado sem um rebuild):

- **`@angular/ssr`** adicionado via `ng add` (teve que instalar `@angular/ssr`/`@angular/platform-server` manualmente com a versao exata ja usada pelo resto do monorepo — `ng add` tentava puxar a versao `latest`, que ficava um patch a frente e quebrava a resolucao de peer deps do npm). Gerou `src/server.ts` (entrypoint Express), `src/main.server.ts`, `src/app/app.module.server.ts`.
- **Render mode por rota** (`src/app/app.routes.server.ts`): a maioria das rotas usa `RenderMode.Server` (renderiza a cada request, nunca fica desatualizado). As paginas que dependem de sessao guardada no browser (Supabase Auth) ou nao tem valor de SEO — `login`, `perfil`, `configuracoes`, `monitorados`, `favoritos`, `admin/coleta` — usam `RenderMode.Client` (SSR nao teria a sessao do usuario mesmo, e renderizar como deslogado antes de hidratar geraria um flash visual sem necessidade).
- **`provideHttpClient(withFetch())`** substituiu `HttpClientModule` em `app-module.ts`: o backend XHR classico do Angular nao existe em Node: precisa do backend baseado em `fetch` (nativo no Node 18+) pra funcionar igual no browser e no servidor.
- **Bugs de SSR encontrados e corrigidos** (globals de browser que nao existem em Node — cada um derrubava a renderizacao inteira com `ReferenceError`, sem fallback silencioso): `services/supabase.ts` (o client do Supabase tentava usar `localStorage` na propria construcao — corrigido com `persistSession: false` quando `typeof window === 'undefined'`), `services/theme.ts` e `services/preferences.ts` (leem `localStorage`/`document` no construtor do servico, guardado atras de `typeof window !== 'undefined'`), `components/deals-carousel/deals-carousel.ts` (`new MutationObserver(...)` em `ngAfterViewInit`, guardado com `typeof MutationObserver === 'undefined'`), `pages/catalog/catalog.ts` (`checkLoadMore` lia `window.innerHeight`/`document.documentElement.scrollHeight` sem guarda, chamado via `setTimeout` incondicional). Regra geral daqui pra frente: qualquer servico/componente que rode durante o carregamento inicial (constructor, `ngOnInit`, `ngAfterViewInit`, ou qualquer coisa agendada sem esperar interacao do usuario) **nao pode** tocar `window`/`localStorage`/`sessionStorage`/`navigator`/`MutationObserver`/`ResizeObserver` sem checar `typeof window !== 'undefined'` antes — `document` e seguro (o Angular fornece um DOM de servidor pra ele).
- **`security.allowedHosts`** em `angular.json` (protecao SSRF nativa do `@angular/ssr` contra header `Host` forjado) precisou ser preenchido — vinha vazio (`[]`) do schematic, o que rejeitava **toda** requisicao com 400, inclusive em producao; setado pra `["ofertagames.vercel.app", "*.vercel.app", "localhost"]`.
- **Imagem de compartilhamento padrao (15/09/2026)**: `frontend/public/og-image.png`, 1200x630 (logo, chamada e lojas), usada pelas paginas sem imagem propria; `og:image:width/height` so vao junto quando e essa arte (capa de jogo e banner de perfil tem outro tamanho).
- **Google Search Console (22/09/2026)**: propriedade de **prefixo de URL** em `https://ofertagames.vercel.app` (a de Dominio exige DNS, que so existe depois do dominio proprio). Verificada pelos **dois** metodos de proposito, pra derrubar um nao desverificar a propriedade: a meta `google-site-verification` no topo do `<head>` do `index.html` e o arquivo `frontend/public/googlee0a14c06e329d458.html`. **Nenhum dos dois e segredo** (toda pagina verificada serve a meta publicamente) e **nenhum pode ser removido** depois de verificado. Ambos valem so pra este dominio: na migracao (#19) a propriedade nova gera outra meta e outro arquivo. O arquivo funciona porque a Vercel resolve o filesystem antes dos rewrites do SSR — a mesma regra que obrigou a apagar o `index.csr.html` no build.
  - **Como o site aparece no resultado do Google (23/09/2026)**: a Home foi indexada em ~1 dia, mas aparecia com o nome "Vercel", icone de globo generico, titulo "Oferta Games: Início" (o Google reescreveu o nosso "Início | Oferta Games") e o texto solto da pagina no lugar da descricao. Tres causas, tres ajustes: (1) **nome do site**: JSON-LD `WebSite` na Home (`SeoService.dadosDoSite`), que e o que o Google usa no lugar do dominio; (2) **icone**: o Google so aceita favicon de lado **multiplo de 48 px** e so existiam 32 e 512, entao adicionei `favicon-48.png`, `favicon-96.png` e `/favicon.ico` (que o crawler de favicon tambem tenta por padrao; era 404); (3) **titulo e descricao**: Home com `tituloCompleto` (sem o sufixo " | Oferta Games") e descricao concreta. O titulo da Home e **so "Oferta Games"** (decisao do dono em 26/09/2026; de 23 a 26/09 foi "Oferta Games: compare preços de jogos e ache promoções"): o que o site faz fica na descricao. **Tudo isso e dica, nao ordem**: o Google decide nome, icone e snippet, e recoleta com atraso (icone costuma levar dias a semanas). Com dominio proprio o nome do site tende a sair certo sem depender disso.
  - **Resultado das paginas de jogo (05/10/2026)**: indexadas, mas apareciam so com o nome ("Digseum"; o Google cortava o " | Oferta Games") e descricao generica ("Compare o preco de X nas melhores lojas..."), as vezes trocada por texto solto da pagina. Agora (`pages/game-detail/seo-jogo.ts`): titulo com preco e desconto ("Digseum a partir de R$ 6,81 (-35%)"; desconto abaixo de 5% nao entra; "X gratis"; sem oferta "X: precos e promocoes") e descricao com loja, preco antigo e o que o site faz a mais ("Digseum por R$ 6,81 na Steam (de R$ 10,49, -35%). Compare 3 lojas, veja o historico de preco e seja avisado quando baixar."). Dados estruturados viraram `["Product", "VideoGame"]`: o trecho de preco do Google so existe pra `Product`, e com `VideoGame` sozinho nenhum resultado mostrava preco. Sem `aggregateRating` de proposito: a nota da Steam e de outro site, e o Google exige nota dada pelos usuarios do proprio site. O Google so mostra o novo quando recolhe cada pagina de novo (dias a semanas).
  - **Home e icone (05/10/2026)**: (1) a Home nao tinha `<h1>` com o nome do site: os unicos h1 eram os nomes dos jogos do banner ("Portal", "Portal 2"...), e o Google usa o h1 da Home como um dos sinais do nome do site. Agora o banner usa `<h2 class="banner-titulo">` e a Home tem `<h1 class="visualmente-oculto">Oferta Games</h1>` (classe global: fora da vista, lido por leitor de tela e buscador). Titulo, h1, `og:site_name` e JSON-LD `WebSite` dizem todos "Oferta Games". (2) Icones com **fundo escuro** (#080D18) em todos os tamanhos: com fundo transparente, o Google desenhava o controle num circulo branco. Links com `?v=2` pra derrubar o cache do navegador. **"Vercel" em cima do resultado**: `vercel.app` esta na Public Suffix List, entao `ofertagames.vercel.app` conta como dominio proprio pro Google e pode ganhar nome de site; os sinais estao todos certos agora, mas a decisao e do Google e demora. Dominio proprio continua sendo o caminho garantido.
  - Por que o site nao aparecia: ate 22/09/2026 ele nunca tinha sido submetido e nao tem nenhum link externo apontando pra ele, entao o Google simplesmente nunca passou. `site:ofertagames.vercel.app` devolvia zero. Nao era `noindex` nem penalidade — o SSR, o canonical e o sitemap ja estavam corretos. **Buscar no Google nao indexa nada**; quem faz isso e o Search Console mais links de fora.
- **Vercel Web Analytics e Speed Insights (15/09/2026)**: scripts direto no `index.html` (`/_vercel/insights/script.js` e `/_vercel/speed-insights/script.js`), no lugar dos pacotes `@vercel/analytics`/`@vercel/speed-insights`, que conflitam com as peer deps do projeto (arrastam SvelteKit/Vite 8). Sem cookie; citados na Politica de Privacidade. Bloqueador de anuncio impede a contagem.
- **`services/seo.ts`** (`SeoService`): wrapper de `Title`/`Meta` do Angular (funcionam identico no server e no browser) com `set({title, description, image, path})` e `reset()`. Monta title com sufixo "| Oferta Games", meta description, e tags Open Graph/Twitter (pra preview de link em redes sociais). Chamado em `ngOnInit`/no callback de carregamento de: `game-detail.ts` (titulo = nome do jogo, descricao com o menor preco, imagem = capa do jogo), `public-profile.ts` (titulo = nome de exibicao, descricao = bio, imagem = avatar), `catalog.ts`/`best-sellers.ts`/`free-games.ts`/`search.ts`/`not-found.ts` (titulo/descricao fixos por pagina), `home.ts` (`reset()`, usa o generico). `game-detail.ts` e `public-profile.ts` tambem chamam `reset()` no `ngOnDestroy` pra o titulo anterior nao "vazar" pra uma pagina que nao define o proprio.
- **Deploy do SSR na Vercel** (10/08/2026, revisto e corrigido em 01/09/2026). Historico completo porque cada tentativa falhou de um jeito diferente e silencioso:

  - **Tentativa 1 — remover o `vercel.json`** e deixar a deteccao automatica assumir: **404 em toda rota**, ate a Home. O projeto tem Framework Preset em branco (`framework: null`, confirmado via API), entao sem hint o `vercel build` tratou a saida como estatica generica.
  - **Tentativa 2 — `{ "framework": "angular" }`**: a Lambda era criada (`type: LAMBDAS` confirmado via API) mas o roteamento da edge **nunca a invocava** — 404 em toda rota, sem nenhum log de runtime. O preset da Vercel nao reconhece a saida do `@angular/build` com `outputMode: server`.
  - **Rollback (commit `ee5c1a4`)**: com o site quebrado no ar, voltou pro `vercel.json` estatico com rewrite `/(.*) -> /index.csr.html`. Correto como decisao emergencial, mas ficou assim por 3 semanas: **o SSR nunca rodou em producao nesse periodo** — toda rota servia a mesma casca CSR de 10 kB, com `<title>` generico e sem Open Graph. Este documento afirmava o contrario ate 01/09/2026.
  - **Solucao atual (01/09/2026)** — nao depender da deteccao automatica. Tres correcoes, cada uma so visivel depois de resolver a anterior:
    1. **Function declarada explicitamente** em `frontend/api/index.mjs`, reexportando o `reqHandler` de `src/server.ts`. `server.mjs` e um bundle autocontido (~818 kB, so importa builtins do Node), entao o `includeFiles: dist/frontend/server/**` do `vercel.json` basta — precisa incluir os `assets-chunks`, carregados dinamicamente pelo manifest e invisiveis pro tracer.
    2. **`trustProxyHeaders: true`** no `AngularNodeAppEngine` (`src/server.ts`). Sem isso o engine ignora os `X-Forwarded-*` da edge, nao monta a URL real da requisicao e **devolve a casca CSR com HTTP 200** — falha silenciosa, cujo unico sinal e o warning `Received "x-forwarded-for" header but "trustProxyHeaders" was not set up to allow it` no log da function. Mesma familia de armadilha do `allowedHosts` vazio: protecao de SSRF que falha fechado sem erro visivel.
    3. **`rm dist/frontend/browser/index.csr.html`** no `buildCommand`. A Vercel resolve `/` para esse arquivo e a **verificacao de filesystem roda antes dos rewrites**, entao nenhum rewrite alcanca a raiz enquanto ele existir (bug conhecido: [angular/angular-cli#30736](https://github.com/angular/angular-cli/issues/30736)). Apagar do output estatico e seguro porque a function tem a propria copia em `server/assets-chunks/index_csr_html.mjs`, que continua servindo as rotas em `RenderMode.Client`.

  **Descartado:** trocar `rewrites` por `routes` com `/` antes do `handle: filesystem` resolve a raiz, mas `routes` assume a tabela de roteamento inteira e quebra a autenticacao dos deploys de preview (todo request vira 302 pro SSO), impedindo validar mudanca antes de producao.

  **Como verificar que o SSR esta mesmo ativo** (o modo quebrado responde HTTP 200, entao status code nao serve): `curl -s https://ofertagames.vercel.app/jogo/hollow-knight | grep '<title>'` tem que trazer o nome do jogo, nao "Oferta Games"; e a resposta passa de 100 kB em vez de 10 kB. Nos headers, resposta vinda da function tem `Content-Type: text/html;charset=UTF-8` (sem espaco) e traz `X-Content-Type-Options: nosniff`; a estatica vem como `text/html; charset=utf-8` e sem os headers de seguranca do Express.

- **O que o servidor nao pode saber, e as tres piscadas que isso causou** (01/09/2026). Tema (removido em 16/10/2026, ver abaixo), sessao e lista de monitorados sao estado do browser do visitante. O servidor renderiza sem eles, a pagina pinta, e so depois a correcao chega — antes do SSR a tela ficava em branco nesse intervalo, entao nada disso aparecia. Regra geral: **se a informacao so existe no browser, o HTML do servidor nao pode se comprometer com nenhuma das respostas.**

  - **Tema (historico; o tema claro foi removido em 16/10/2026)**: o site agora so tem tema escuro (`:root` do `styles.scss`), sem `ThemeService`, sem `data-theme` e sem o script do `<head>`; o `index.html` declara `<meta name="color-scheme" content="dark">` (controles nativos escuros) e `theme-color`. O que segue e por que o `inlineCritical` foi desligado na epoca: **esse motivo nao existe mais**, entao religar e uma otimizacao possivel (testar antes, medindo LCP). Texto original: script inline e sincrono no `<head>` do `index.html` aplicava o `data-theme` do `localStorage` antes do primeiro paint. **`inlineCritical` fica desligado no `angular.json` por causa disto** — nao e preferencia de performance, e requisito de correcao: o beasties monta o CSS critico a partir do HTML renderizado, e como o servidor nao sabe o tema, o HTML sai sem `data-theme` e as regras `[data-theme="light"]` nunca entram no corte, enquanto o `:root` escuro entra. Com a folha completa adiada (`media="print"`), quem usa tema claro via a pagina pintar escura e so depois virar clara. **Religar `inlineCritical` traz a piscada de volta** — e nao ha ajuste que resolva, porque o corte e decidido a partir de um HTML que por construcao desconhece a preferencia de quem le.
  - **Sessao**: `AuthService.sessaoResolvida` distingue "deslogado" de "ainda nao sei" (`isLoggedIn` sozinho nao distingue: `_user` comeca `null` e o `getSession()` e assincrono). Ela **fica `false` para sempre no servidor**, mesmo depois do `getSession()` responder — a sessao mora no browser, entao o "deslogado" que o servidor obtem nao e uma resposta que ele tenha como saber se e verdade. Sem essa guarda o SSR gravava "Entrar / Criar conta" no HTML de todo mundo. Quem montar interface a partir do estado de login precisa checar essa flag antes.
  - **Lista de monitorados**: `FavoritesService.carregado$` existe porque `list$` e um `BehaviorSubject([])` e emite lista vazia no instante da inscricao, antes de qualquer requisicao — usar essa emissao como "terminou de carregar" fazia a tela afirmar "nenhum jogo monitorado" antes de perguntar ao servidor. Em erro de rede o `carregado$` **nao** vira `true`: a tela segue carregando em vez de mentir que a lista esta vazia. Vale pra qualquer `BehaviorSubject` com valor inicial vazio usado pra decidir estado vazio.

  **Meta tags de SEO ficam declaradas no `index.html`**, nao criadas pelo `SeoService`. Ele usa `Meta.updateTag()` quando a tag ja existe e `addTag()` quando nao existe, e `addTag` anexa no **fim** do `<head>` — depois do CSS que o Angular injeta. As tags `og:` caiam por volta do byte 63.000 e o crawler do WhatsApp, que le so o inicio do documento, nunca as alcancava: o preview do link saia sem capa, nome nem preco. Declaradas no `index.html` elas ficam por volta do byte 1.100 e o SeoService as atualiza no lugar. **Nao remover essas tags do `index.html`** achando que o SeoService as recria — ele recria, mas no lugar errado.
- **`sitemap.xml`** fica no dominio do **backend**, nao no frontend (pacote novo `sitemap/`, `ControladorSitemap` + `ServicoSitemap`). Motivo: sitemap referenciado via `Sitemap:` no `robots.txt` aceita dominio cruzado (Google suporta), e gerar no backend evita duplicar a query de jogos/filtros no frontend. Como o catalogo passa de 100k jogos (acima do limite de 50.000 URLs por arquivo do protocolo de sitemap), e um indice: `GET /sitemap.xml` lista `sitemap-estatico.xml` (home, catalogo, mais-vendidos, gratuitos, contato, termos e privacidade) + uma pagina `sitemap-jogos-N.xml` por bloco de 10.000 jogos (`ServicoSitemap.TAMANHO_PAGINA`). `robots.txt` (`frontend/public/robots.txt`, estatico) desautoriza `/login`, `/perfil`, `/configuracoes`, `/monitorados`, `/admin/`. Na epoca apontava `Sitemap: https://api.163.176.220.243.sslip.io/sitemap.xml` (IP temporario da Oracle via sslip.io). Hoje aponta `Sitemap: https://ofertagames.com/sitemap.xml`, e o Caddy faz proxy de `/sitemap*.xml` para o backend. **Dois dominios convivem aqui, e trocar um pelo outro quebra o sitemap inteiro:** os `<loc>` do *indice* apontam pros proprios sub-sitemaps, servidos pelo **backend** (`app.public-backend-url`, a mesma variavel do retorno OpenID da Steam); ja as URLs *dentro* de cada sub-sitemap sao paginas do site e usam o **frontend** (`app.frontend-url`). O indice usava a URL do frontend nos dois casos ate 01/09/2026 — o crawler pegava o indice no backend, era mandado pro frontend e recebia **HTML em vez de XML** (o frontend responde 200 com a pagina do app pra qualquer caminho desconhecido), entao nenhuma pagina do catalogo era descoberta. Coberto por teste de regressao em `ServicoSitemapTest`.
  - **O sitemap nao e o catalogo inteiro (22/09/2026)**: ate aqui listava os ~190 mil jogos ordenados por `id`, ou seja, na ordem de importacao — a `sitemap-jogos-1.xml` comecava com add-on de simulador, bundle e "super detonado", e era justamente ali que o Google gastava o orcamento de rastreamento (que e curto pra site novo). Agora `RepositorioJogos.listarJogosParaSitemap` exige **oferta em loja visivel**, exclui **DLC** e ordena por **rank** (sem rank vai pro fim, nao pra fora). Pagina que sai do sitemap continua acessivel e indexavel; ela so nao ocupa vaga. Como o rank passou a expirar (ver "Ranking de popularidade"), a pagina 1 e sempre o que esta popular hoje.
  - **`<lastmod>` vem do historico de preco, nao de `last_price_sync_at` (22/09/2026)**: a sincronizacao carimba todo jogo a cada volta da fila, mesmo sem nada mudar, entao usa-la faria **toda** URL alegar "mudei hoje" e o Google passaria a ignorar o campo no sitemap inteiro (lastmod so vale enquanto for confiavel). `price_history` so ganha linha quando o menor preco muda de verdade, que e exatamente "quando esta pagina mudou"; sem historico, cai em `games.created_at`; sem nenhuma data, **a tag nao sai** — nunca uma data inventada. Saiu o `changefreq` das paginas de jogo (o Google declarou publicamente que ignora, e so competia com o lastmod); nas paginas fixas ele continua, por nao existir data unica que as represente. Home, catalogo, mais-vendidos e gratuitos usam `daily`; contato, termos e privacidade usam `monthly` (nao mudam com o preco).
  - `contarJogosParaSitemap` e cacheada: e uma contagem do catalogo inteiro com `EXISTS` por linha, numa URL publica sem login, e o controller a chama pra validar o numero da pagina — sem cache, um crawler percorrendo o indice dispararia uma por sub-sitemap.
  - O SQL desses dois metodos e coberto em `CatalogoPostgresTest` (ordem por rank, exclusao de DLC/sem oferta/loja bloqueada, origem do lastmod). **Esse arquivo so roda com `TEST_CATALOGO_JDBC` apontando pra um Postgres local e a CI nao provisiona um**, entao hoje esses testes nao rodam em lugar nenhum automaticamente — rodar na mao ao mexer nas queries.
  - **Servido tambem pelo dominio do frontend, via rewrite da Vercel (22/09/2026)**: `frontend/vercel.json` reescreve `/sitemap.xml`, `/sitemap-estatico.xml` e `/sitemap-jogos-*.xml` pro backend (proxy, nao redirect — a URL na barra do navegador/crawler continua sendo a do frontend). Motivo: o Google Search Console so aceita submeter sitemap dentro do prefixo da propriedade verificada (`https://ofertagames.vercel.app/...`), e a propriedade e de prefixo de URL, nao de dominio — verificar tambem `api.163.176.220.243.sslip.io` exigiria uma segunda propriedade so pra isso. As tres regras do sitemap **precisam vir antes** do catch-all `/(.*) -> /api` no `rewrites`, senao o SSR responde primeiro. `robots.txt` foi atualizado pra apontar `Sitemap: https://ofertagames.vercel.app/sitemap.xml`; o backend continua respondendo nos dois dominios (o `<loc>` interno do indice de sitemap continua sendo o do backend — ver acima — e funciona igual, so o **ponto de entrada** que o Search Console usa mudou). Desde 10/11/2026 quem faz esse proxy e o Caddy (`deploy/oracle/Caddyfile`: `/sitemap.xml`, `/sitemap-estatico.xml` e `/sitemap-jogos-*.xml`), nao a Vercel. `https://ofertagames.vercel.app` esta pausada (HTTP 402) e nao redireciona.
- **Sitemap estatico (25/11/2026)**: alem de home, catalogo, mais-vendidos e gratuitos (`changefreq` daily), `ServicoSitemap.gerarEstatico` inclui `/contato`, `/termos` e `/privacidade`, e o par em `/en`, com `changefreq` monthly. Sao paginas publicas; contato e client-render, termos e privacidade sao SSR.
- **Headers de seguranca** em toda resposta: `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`, `Permissions-Policy` (bloqueia camera/microfone/geolocalizacao), `Strict-Transport-Security` (HSTS, seguro porque o Caddy na Oracle sempre serve por HTTPS). Backend via `FiltroCabecalhosSeguranca` (`OncePerRequestFilter` em `configuracao/`); frontend via middleware Express em `src/server.ts` (so afeta requests que passam pelo servidor SSR — paginas 100% CSR do lado do browser nao tem como adicionar header de resposta HTTP). Sem CSP (Content-Security-Policy) em nenhum dos dois: a API so serve JSON e o frontend usa estilos inline gerados pelo Angular + fontes do Google Fonts, calibrar um CSP direito pra isso sem quebrar nada seria um projeto a parte.

### Quando algo cair (monitoramento, 15/09/2026)

- **Aviso**: o workflow `Monitoramento` (`.github/workflows/monitoramento.yml`) roda a cada 6 horas, as 00:17, 06:17, 12:17 e 18:17 de Brasilia (desde 20/10/2026; antes de hora em hora) e confere site, `/actuator/health`, `/api/deals/top`, disco (>=80%), memoria disponivel (<300 MB), os containers `oferta-games-caddy` e `oferta-games-catalogo-db`, o front (`oferta-games-frontend`: parado, unhealthy ou reiniciado sozinho; ver "Front caindo") e se nenhuma cor do backend esta de pe, e se os dois backups tem arquivo das ultimas 26h. Problema abre uma issue com a label `alerta` (o GitHub avisa por e-mail) e a proxima verificacao ok fecha. Rodar na mao: Actions > Monitoramento > Run workflow. A cada 6 h e nao a cada 5 min por causa da cota gratis do Actions em repo privado (~120 min/mes); monitor de minuto a minuto fica pra UptimeRobot/Better Stack. O cron pede quatro horarios, mas o agendador do GitHub nao garante: entre 04 e 25/11/2026 houve 50 runs em 22 dias (intervalo mediano de cerca de 10,5 h, atraso mediano de cerca de 2 h) e os ticks das 03:17 e 15:17 UTC quase nunca criaram run. Nada no workflow explica o descarte (os runs que existem comecam no instante em que sao criados).
- **Erros**: `/admin/coleta?aba=erros`. Erros nao tratados do navegador (`RelatorErros`, ErrorHandler do Angular) e 500 do backend (`ObservadorExcecoes`) vao pra `app_errors`, agrupados por assinatura com contador; resolvido que acontece de novo reabre. Erro HTTP 4xx, 404 de rota e cliente que desconectou nao entram. Entrada invalida (TypeMismatch, corpo JSON ilegivel, BindException) tambem nao entra (08/12/2026): o Spring responde 400 mas essas excecoes nao sao ErrorResponse, e agora cada erro novo vira issue no GitHub. **Modo de desenvolvimento (`ng serve`) nao relata** (26/09/2026): o localhost aponta pra API de producao, e um NG0100 de teste local apareceu na aba Erros como se fosse de usuario. **Erro lancado por extensao do navegador tambem nao relata** (27/09/2026, `vemDeExtensao` em `relator-erros.ts`): se a primeira URL da pilha e `chrome-extension://` (ou `moz-`, `safari-web-`, `ms-browser-`), o erro e da extensao do visitante, nao do site. Caso real: "Cannot read properties of undefined (reading 'M_ID')" so com linhas de `chrome-extension://`. Se o nosso codigo lancou e a extensao aparece mais abaixo, continua relatando. **Aba aberta de antes de um deploy** (01/10/2026, `configuracao/versao-nova.ts`): os `chunk-XXXX.js` mudam de nome a cada build e a Vercel so serve os da versao atual, entao quem estava com o site aberto e navegava pra uma rota com `loadComponent` (jogo, login, perfil...) recebia "Failed to fetch dynamically imported module" e a navegacao nao acontecia (caso real: Chrome Android, 3x). Agora o `App` pega o `NavigationError` desse tipo e recarrega a pagina inteira ja no destino, que vem com a versao nova. Trava contra loop: no maximo uma recarga por 30s (marca no sessionStorage; com storage bloqueado nao recarrega). O `RelatorErros` nao manda esse erro pra aba Erros, a nao ser que ele volte logo DEPOIS de uma recarga (`recarregouHaPouco`), quando recarregar nao resolveu e e problema de verdade (ex.: deploy quebrado). **Robos sem motor completo sao ignorados (23/11/2026):** o `Lightpanda/1.0` (navegador sem tela de raspagem/IA) gerou ~90 relatos em 29 h ("Error:" do roteador do Angular e "Converting circular structure to JSON", o proprio console dele falhando); o mesmo endereco abre sem erro num Chromium, e como o `RegistroErros` avisa por WhatsApp quando um erro resolvido volta, marcar como resolvido so faria o robo reabrir. `ControladorErros.relatar` responde 202 sem gravar (e sem gastar o teto de relatos por hora) quando o user-agent bate em `RegistroErros.ROBOS_SEM_MOTOR_COMPLETO` (`lightpanda|phantomjs|htmlunit`). Googlebot e Chromium headless ficam de fora de proposito (erro de renderizacao ali pode ser problema real de SEO). Pra incluir outro robo, acrescentar o nome na lista. Os dois registros antigos continuam na aba ate alguem clicar em resolver.
- **Logs do backend**: `ssh -i <chave> ubuntu@163.176.220.243 'docker logs --since 1h oferta-games-backend-blue'` (ou `-green`: blue-green, so uma das cores fica ligada; `docker ps --filter name=oferta-games-backend` mostra qual). Coletas: aba Coleta do admin.
- **Uso e velocidade reais**: Umami, aba "Acessos" do admin e `https://stats.ofertagames.com`. O Web Analytics e o Speed Insights da Vercel sairam com a migracao de 10/11/2026.
- **Backup**: `/opt/backups/backup.log` na VM (ver `deploy/oracle/README-catalogo-db.md`).
- **Aviso por WhatsApp (22/09/2026)**: `alertas.NotificadorWhatsapp` manda mensagem pro dono, via CallMeBot (nao-oficial, gratis, ja usado pelo dono noutro projeto com o mesmo numero), em dois gatilhos:
  - **Falha de qualquer job de coleta** (o mesmo `estado.falhar` que grava `ultimo_erro` em `coleta_status`) — sempre avisa, e um evento raro por natureza.
  - **Erro de runtime**, em `RegistroErros.registrar` — so na **primeira ocorrencia** de uma assinatura nova, ou quando uma ja marcada como resolvida **reabre**. Nunca em toda ocorrencia de um erro ja ativo (isso so incrementa o contador, ja visivel na aba Erros): um bug que afeta muita gente de uma vez geraria uma rajada de mensagens bem na hora que mais importa, e e exatamente esse volume que faz o CallMeBot parar de entregar.
  - Teto proprio de 20 avisos/hora (`LimitePorJanela`, independente do teto de relatos do navegador), acima disso so loga. Desligado por padrao (`ALERTA_WHATSAPP_TELEFONE`/`ALERTA_WHATSAPP_APIKEY` vazios em `deploy/oracle/.env`, ver `.env.example`) — nunca bloqueia nem atrasa quem chama, roda em thread propria.
- **Issue no GitHub por erro (07/12/2026)**: `erros.NotificadorGithub` abre uma issue com a label `erro` pra cada erro novo do backend (origem `servidor`, os mesmos 500 da aba Erros; 4xx, 404 e cliente que desconectou continuam fora, ver `ObservadorExcecoes`). Usa a mesma assinatura da aba Erros: titulo `[ERRO] Tipo: mensagem [12 hex da assinatura]`, e e por esse marcador que a issue e achada de novo (lista as issues da label uma vez por processo e guarda em memoria).
  - Primeira ocorrencia cria a issue. Erro ja aberto nao gera nada por ocorrencia: so conta em memoria e comenta a contagem no maximo 1x a cada 24h. Issue fechada que volta a ocorrer e reaberta com comentario; erro marcado como resolvido no admin que volta comenta na issue aberta.
  - Nunca atrapalha a requisicao: fila de uma thread (100 tarefas, cheia descarta), falha vira log. Freios: 30 chamadas/hora, 10 issues novas/hora e 30/dia, pausa de 30 min depois de 3 falhas seguidas (401 = token vencido, 403/404 = sem permissao ou repo errado, dito no log).
  - Sem dado pessoal: mensagem, pilha (so linhas do projeto) e rota passam por `NotificadorGithub.limpar` (e-mail, IPv4/IPv6, Bearer, JWT, `token=`/`apikey=`/`senha=`..., UUID, SteamID e tokens longos viram marcador) e sao cortadas; sem user-agent, cabecalho ou query string.
  - **Passo manual pra ligar (dono):** 1) criar a label `erro` no repositorio (Issues > Labels > New label, ou `gh label create erro --color B60205 --description "Erro registrado pelo backend"`); sem ela o GitHub descarta a label em silencio e o log avisa. 2) GitHub > Settings > Developer settings > Fine-grained tokens > Generate: Repository access "Only select repositories" = `oferta-games`, Permissions > Repository > Issues = Read and write (Metadata read entra sozinho), validade de ate 1 ano (anotar a data pra renovar). 3) Na VM: `nano /opt/oferta-games/deploy/oracle/.env` (pasta do compose) e adicionar `GITHUB_ISSUES_TOKEN=github_pat_...`. 4) Recriar o backend pra ler o `.env` (o proximo deploy pelo CI ja faz). Desligar = apagar a linha. O token nunca vai pro Git.
- **Front caindo (25/11/2026):** o monitoramento passou a vigiar o container `oferta-games-frontend`: parado, ausente, `unhealthy` ou **reiniciado sozinho nas ultimas 24h** (com a contagem de `heap out of memory` no log). Antes ele so abria o site de fora e, como o Docker religa o container sozinho, o vazamento de memoria passou sem alerta. O agendamento do GitHub atrasa e pula rodadas (na pratica ~2 por dia, ate 14h de intervalo), por isso a janela de 24h. Publicar o front recria o container e zera a contagem.

## Coletas e Atualizacao de Catalogo

### Precos ITAD

O Spring executa a coleta internamente quando `APP_SYNC_SCHEDULER_ENABLED=true`.

- Intervalo padrao: 10 minutos.
- Cada rodada seleciona 5.000 jogos: 200 relevantes (top 2.000 por `rank`) e 4.800 da fila geral.
- A fila e dada por `games.last_price_sync_at`: o item mais antigo e atualizado primeiro e volta naturalmente ao fim da fila.
- A ITAD recebe lotes de ate 200 IDs, em ate 25 chamadas sequenciais por rodada.
- Cada lote e tentado ate tres vezes. Uma falha nao cancela os demais lotes; o jogo permanece prioritario na proxima rodada.
- A coleta atualiza **todas as ofertas retornadas pela ITAD** para cada jogo, como o botao manual `Atualizar precos`. Ofertas ITAD antigas que nao retornam mais sao removidas.
- Antes e depois da troca de ofertas, o backend compara o menor preco para criar notificacoes de queda para quem monitora o jogo.
- `sync_locks` impede jobs simultaneos, inclusive em deploys com duas instancias temporarias.
- `EstadoColeta` (status/contadores mostrados em `/admin/coleta`) e persistido na tabela `coleta_status`, nao em memoria (06/08/2026) — o backend redeploya varias vezes ao dia e um Map em memoria perderia status a cada deploy. No boot, `@PostConstruct` limpa qualquer `em_execucao = true` travado por um restart no meio de uma rodada (nao ha job de fato rodando logo apos o processo subir).
- **Cupons ITAD (05/08/2026)**: `ClienteItad.buscarPrecos` passa `vouchers=true` na chamada `/games/prices/v3` — sem esse parametro a ITAD omite ofertas com cupom aplicado por padrao. Quando existe, o `price`/`cut` da oferta ja vem calculado com o desconto do cupom (nao precisa calcular nada), e o codigo vai pra `offers.voucher_code`. O frontend mostra esse preco como o principal (ja e o menor preco real), com um selo "Cupom XYZ" do lado — no "Melhor preco" do topo e na linha da oferta especifica — indicando que precisa aplicar o codigo no carrinho da loja pra garantir o valor.

O endpoint `POST /api/sync?page=0` e legado: serve para diagnostico/manual e exige `X-Sync-Key`. Nao usar GitHub Actions para processar o catalogo completo.

### Historico de precos (22/08/2026)

Tabela `price_history` (`game_id`, `price`, `captured_at`) guarda a evolucao do menor preco de cada jogo, usada pelo grafico "Historico de preco (90 dias)" na aba Precos da pagina do jogo (`GET /api/games/{slug}/historico-precos?dias=90`, ver "API HTTP").

- **So grava quando o menor preco muda de verdade**, nao a cada sincronizacao: `RepositorioJogos.registrarHistoricoDePrecos` faz um unico `INSERT ... SELECT` comparando o `MIN(price)` atual das ofertas com a ultima linha gravada daquele jogo (`IS DISTINCT FROM`), so inserindo quando e diferente (ou quando ainda nao ha nenhuma linha). Isso mantem o volume da tabela proporcional a mudancas reais de preco, e nao ao ritmo dos jobs agendados (que tocam milhares de jogos a cada 10min mesmo sem nenhum preco ter mudado — gravar em toda sincronizacao geraria da ordem de 1M linhas/dia).
- Chamado a partir de `RepositorioJogos.salvarOfertas` (cobre os tres caminhos que escrevem ofertas da ITAD: refresh manual, `substituirOfertasItad` e o lote agendado `substituirOfertasItadEmLote`) e, separadamente, de dentro de `RepositorioInstantGaming` (`salvarPreco`/`removerOferta`) — duplicado ali de proposito, ja que esse pacote nao depende de `jogos` (ver nota de dependencia circular no topo de `RepositorioInstantGaming.java`).
- **Retencao de 90 dias**: poda diaria via `AgendadorColetas.podarHistoricoDePrecos` → `ServicoSincronizacao.podarHistoricoDePrecos` → `RepositorioJogos.podarHistoricoDePrecos(90)` (preserva a ultima linha anterior ao corte como ancora, alem dos pontos dentro dos 90 dias), mesma trava/mecanismo `ServicoExecucaoColeta` dos outros jobs.
- **Sem dado retroativo**: a tabela comeca vazia em 22/08/2026 — nao ha como recuperar preco historico anterior a essa data. O frontend so mostra o grafico quando ha 2+ pontos (`temHistoricoSuficiente`); com 0 ou 1 ponto mostra uma nota "ainda estamos acompanhando" em vez de um grafico vazio/quebrado.
- Grafico e um SVG simples desenhado a mao em `game-detail.ts`/`.html` (sem biblioteca de charts, pra nao pesar o bundle) — linha+area com gradiente, ultimo ponto destacado e nota do menor preco do periodo.

### Metadados Steam de catalogo

Job separado, em geral a cada 15 minutos:

- Completa capa oficial quando ela esta ausente.
- Ajuda a identificar DLCs quando existe uma oferta Steam correspondente.
- Resolve e persiste `games.steam_app_id` (antes era resolvido a cada execucao e descartado).
- Processa um lote pequeno de jogos pendentes com `games.last_steam_sync_at`.
- Compartilha a mesma trava da coleta de preco.
- **Bug corrigido (31/07/2026)**: `ServicoSteam.APP_ID` (regex que extrai o appId da URL da oferta Steam) nao reconhecia jogos com aviso de conteudo (violencia/nudez), que a Steam redireciona pra `/agecheck/app/<id>/` em vez de `/app/<id>/` direto — esses jogos nunca ganhavam `steam_app_id` e ficavam sem reviews/detalhes/conquistas pra sempre (ex: Shadow of the Tomb Raider - Definitive Edition). O regex agora aceita o prefixo opcional `agecheck/`. Isso liberou o `steam_app_id` de centenas de jogos de uma vez, dobrando o backlog pendente do job de conquistas do catalogo (ver nota abaixo).

### Instant Gaming (preco extra por scraping)

A Instant Gaming nao tem API publica nem esta no ITAD (`isthereanydeal.com/shops/`; contato oficial pedindo API/parceria foi feito e negado). Preco vem por scraping das paginas de produto deles, modulo `instantgaming` (`ClienteInstantGaming`, `ServicoInstantGaming`, `RepositorioInstantGaming`), com tres jobs separados em `ServicoSincronizacao`/`AgendadorColetas`:

- **Varredura** (`escanearInstantGaming`, ~15min, lote de 30): descoberta por **id numerico sequencial de produto** (`instant-gaming.com/en/{id}-x/`, sempre redireciona pra URL canonica). O robots.txt deles bloqueia as paginas de busca (`/en/search/`, `/br/pesquisar/`, etc.) mas nao bloqueia paginas de produto individuais nem categoria — por isso a descoberta nunca usa busca, so varre ids em sequencia. Nao ha protecao anti-bot (Cloudflare/challenge) nas paginas de produto testadas, entao um `RestClient` comum com Jsoup basta, sem browser headless. Preco e nome vem de meta tags schema.org (`itemprop="name"/"price"/"priceCurrency"` dentro de `#product-app`), mais estavel que depender de classes CSS visuais. Grava titulo + titulo normalizado (mesma normalizacao do `GeradorSlug`) + URL em `instant_gaming_catalog`, avancando o cursor em `instant_gaming_scan_cursor` (uma linha so). Pausa de 300ms entre requisicoes dentro do lote pra ser educado com o servidor deles.
- **Casamento** (`casarInstantGaming`, ~20min, lote de 200): pra jogos com `games.instant_gaming_url IS NULL`, prioriza top-2000 por rank (mesmo padrao dos outros jobs), busca o titulo normalizado em `instant_gaming_catalog`. So grava o match quando existe **exatamente um** produto com aquele titulo normalizado — ambiguidade (edicoes/remakes com nome parecido) fica sem match em vez de arriscar linkar o jogo errado.
- **Precos** (`atualizarPrecosInstantGaming`, lote de 100 a cada 30min — ajustado depois que o casamento pegou ~100 jogos em poucas horas com a varredura acelerada): pra jogos ja casados, busca a pagina do produto de novo (pela URL canonica salva) e grava em `offers` com `source = 'instant_gaming'`, `store_name = 'Instant Gaming'`, `regular_price = NULL` (a pagina deles nao expoe preco cheio/desconto de forma confiavel ainda). Preco minimo (`MIN(o.price)`) ja pega isso automaticamente sem mudanca nenhuma no restante do catalogo.
- **Fora de estoque**: quando o produto esta fora de estoque, a pagina deles mantem `itemprop="price"` como `"0.00"` em vez de omitir o campo — sem tratar isso, o produto aparecia como o menor preco do catalogo (de graca, sem nem poder comprar). `ClienteInstantGaming` checa `itemprop="availability"` (rejeita quando contem "outofstock") e tambem rejeita qualquer preco `<= 0` como cinto de seguranca. Se um jogo ja tinha oferta salva e o produto fica fora de estoque depois, `atualizarPrecos`/`atualizarPrecoImediato` removem a oferta antiga em vez de deixar um preco desatualizado parecendo disponivel (`RepositorioInstantGaming.removerOferta`). Descoberta trata produto fora de estoque como "nao encontrado" (nunca entra em `instant_gaming_catalog` naquela varredura); se ele reabastecer depois, so e descoberto numa proxima passada por aquele id, o que hoje nao acontece automaticamente (a varredura so avanca o cursor pra frente).
- **Link de afiliado**: a Instant Gaming aprovou afiliacao em 27/07/2026 (codigo `oferta-games`). `ServicoInstantGaming` adiciona `?igr=oferta-games` (ou `&igr=...` se ja houver query string) na URL salva em `offers.url` — a URL canonica usada internamente pra buscar/casar produtos (`games.instant_gaming_url`, `instant_gaming_catalog.url`) fica sempre limpa, sem o parametro.
- **Refresh manual**: `POST /api/games/{slug}/refresh` atualiza ITAD e Instant Gaming juntos. Pra Instant Gaming, se o jogo ainda nao tiver `instant_gaming_url`, tenta casar na hora com o que ja foi descoberto ate entao (so consulta `instant_gaming_catalog`, sem scraping novo) em vez de esperar o proximo ciclo do job de casamento; o match persiste mesmo que a busca de preco falhe nessa chamada. So falha com `JogoSemItadException` quando o jogo nao tem ITAD **e** o Instant Gaming tambem nao atualizou nada.
- Disparo manual admin: `POST /api/admin/coleta/instant-gaming-escaneamento`, `instant-gaming-casamento` e `instant-gaming-precos`.
- `RepositorioInstantGaming` nao depende do pacote `jogos` (grava direto em `offers`/`games` via SQL propria) pra evitar dependencia circular, ja que `ServicoCatalogo` (em `jogos`) chama `ServicoInstantGaming` no refresh manual.
- Frontend: `store-brand.ts` reconhece `/instant.?gaming/i` e usa `store-logos/instant-gaming.png` (icone de marca oficial deles, PNG quase quadrado 298x300; passou por um monograma "IG" placeholder e um PNG wordmark antes disso).

### Detalhes e conquistas de catalogo (Sobre/Review/Conquistas)

Dois jobs novos em `ServicoSincronizacao`/`AgendadorColetas`, ambos dependem de `games.steam_app_id` ja preenchido pelo job de metadados Steam acima. So processam jogos com oferta Steam; os demais ficam sem esses dados (mesma limitacao pre-existente de capa/DLC).

- **Detalhes** (`coletarDetalhesJogos`, ~15min): reaproveita a mesma chamada `appdetails` do job de metadados Steam, solicitando `l=brazilian&cc=br`, e extrai descricao curta, generos, desenvolvedores, publicadoras, data de lancamento e screenshots; complementa com a API de avaliacoes da Steam (nota, positivas, negativas; ver "Avaliacoes da Steam: API nova"). Grava em `game_details` (1 linha por jogo, upsert). Jogos sem detalhes entram imediatamente na fila; dados existentes com mais de 30 dias sao atualizados novamente.
- **Conquistas de catalogo** (`coletarConquistasCatalogo`, ~3h — schema e % global mudam devagar): `ISteamUserStats/GetSchemaForGame/v2` (precisa de `STEAM_WEB_API_KEY`, chamado com `l=brazilian` desde 19/07/2026 — antes vinha em ingles por faltar esse parametro) mesclado com `ISteamUserStats/GetGlobalAchievementPercentagesForApp/v2` (publico). Grava em `game_achievements` (upsert por `api_name`). Nao tem relacao com `conexoes/AgendadorConquistasSteam`, que sincroniza as conquistas *desbloqueadas por um usuario logado* — este job novo e catalogo-wide, sem usuario.
  - Historico de backlog: em 19/07/2026 `game_achievements` foi zerada em producao pra reprocessar tudo em portugues (fix do `l=brazilian`) e o job foi acelerado ate zerar (concluido, revertido de volta pro ritmo normal). Em 31/07/2026 o fix do regex de `/agecheck/app/` em `ServicoSteam` (ver "Metadados Steam de catalogo" abaixo) liberou `steam_app_id` de centenas de jogos que antes ficavam bloqueados pra sempre, dobrando o backlog pendente de ~769 para ~1724; o job foi acelerado de novo e revertido em 01/08/2026 de volta pro ritmo normal. **Hoje (12/09/2026) esse job so roda pelo botao de admin** — a varredura agendada esta desligada desde 01/09/2026 (ver "Conquistas sao coletadas sob demanda"); os valores atuais sao `LIMITE_CONQUISTAS_CATALOGO = 250` por rodada e `steam-achievements-delay-ms` 30min, usados quando a varredura e disparada manualmente.
  - **Bug corrigido em 09/08/2026**: jogos sem nenhuma conquista real na Steam (`GetSchemaForGame` retorna vazio) nunca geravam linha em `game_achievements`, entao ficavam pendentes pra sempre e eram reconsultados em todo ciclo — como a fila ordena por `id ASC`, esses jogos entupiam o inicio dela e o job (so 15 jogos por rodada, a cada 3h) gastava a rodada inteira reconferindo os mesmos jogos sem nunca sobrar espaco pro resto do backlog, mesmo com milhares de jogos genuinamente pendentes. Adicionada `games.achievements_checked_at`: `ServicoCatalogo.preencherConquistas` marca o jogo como verificado mesmo quando o esquema vem vazio, e `listarPendentesConquistas`/`contarPendentesConquistas` passam a excluir quem ja foi checado. O backlog acumulado ate a correcao (12k+ jogos) ainda precisa ser processado no ritmo normal (ou acelerado manualmente se for preciso drenar mais rapido).
- Endpoints novos, independentes de `/api/games/{slug}` (usado pela aba Precos, que nao mudou): `GET /api/games/{slug}/detalhes` (404 se ainda nao sincronizado) e `GET /api/games/{slug}/conquistas` (lista vazia se nao houver).
- Disparo manual: `POST /api/admin/coleta/detalhes` e `POST /api/admin/coleta/conquistas-catalogo` (mesmo padrao de auth de admin dos demais tipos).
- `game_details` tambem guarda `trailer_url`/`trailer_thumbnail` (primeiro item de `movies` no appdetails), `about_full` + `feature_highlights` (jsonb, parseado via Jsoup dos blocos `<h2 class=bb_tag>` do `about_the_game`), `categories` (badges tipo "Suporte a controle") e `requirements_min`/`requirements_rec` (texto, uma linha por item, extraido do HTML de `pc_requirements`).
- Consumido pela pagina do jogo: abas Sobre/Review/Conquistas em `pages/game-detail/`. Sobre exige destaques ou trailer — descricao/screenshots sozinhos nao bastam, para nao aparecer em trilhas sonoras; Review fica disponivel em todo jogo para permitir a primeira avaliacao; Conquistas exige pelo menos 1 conquista no catalogo.

### Conquistas com progresso pessoal

`GET /api/games/{slug}/conquistas` aceita `Authorization` opcional. Sem login (ou sem Steam conectada, ou sem dado pra esse jogo), devolve a lista do catalogo com tudo bloqueado e 0%. Logado com progresso: cruza `game_achievements.api_name` (catalogo) com `steam_user_achievements` (por usuario e app id, ja existia pra sync de biblioteca) via `ServicoConexoesSteam.conquistasDesbloqueadas` (novo metodo publico — o repositorio de `conexoes` e package-private, entao o modulo `jogos` so acessa por esse service). Calcula `percentualConcluido` e a "proxima conquista" (a nao desbloqueada com maior `global_percent` = a que mais gente ja pegou). Sem pontuacao (decidido nao implementar por ora).

### Reviews (Steam + Oferta Games)

Duas fontes na aba Review, sub-abas no frontend (Oferta Games primeiro):
- **Steam**: o resumo global continua vindo de `game_details` (`notaReviews`/`reviewsPositivas`/`reviewsNegativas`). A pagina tambem consulta `GET /api/games/{slug}/avaliacoes/steam`, que usa a API publica de reviews da Steam, prioriza textos em portugues brasileiro, completa a primeira pagina com outros idiomas quando necessario e enriquece autor/avatar pela Steam Web API. O resultado fica em cache por 10 minutos. A interface segue o painel visual da pagina de reviews, com resumo, recomendacao, lista e destaques objetivos. Carrega 10 reviews por pagina e o botao `Ver mais` consulta a proxima pagina pelo cursor oficial da Steam. O seletor ordena de verdade por recentes, uteis ou atualizadas. Nao inventa distribuicao de estrelas, analise semantica, voto util ou formulario nessa sub-aba.
- **Oferta Games**: sistema de review proprio, modulo `avaliacoesjogo`. Tabelas `game_reviews` (nota 1-5 + comentario, um por usuario por jogo, upsert) e `game_review_votes` (util/nao-util por review, um voto por usuario, pode trocar mas nao remover). "Recomenda" e derivado de `rating >= 4`, sem campo proprio. Nome/avatar de quem avaliou vem de `profiles` (mesma tabela do perfil publico). **Bug corrigido (27/09/2026):** a listagem pra visitante deslogado usava `NULL AS meu_voto`; sem tipo, o Postgres devolve a coluna como text e o `getObject(..., Boolean.class)` quebrava em cada linha, entao todo jogo COM avaliacao dava 500 em `GET /api/games/{slug}/reviews` pra quem nao estava logado. Agora `NULL::boolean` (igual ao `buscarMinha`), coberto por `RepositorioAvaliacoesJogoTest`.
  ```
  GET    /api/games/{slug}/reviews             auth opcional -> resumo (media, distribuicao por nota, % recomenda) + minha review + lista
  POST   /api/games/{slug}/reviews              auth obrigatoria -> { nota, comentario } -> upsert
  DELETE /api/games/{slug}/reviews              auth obrigatoria -> remove a propria review
  POST   /api/games/{slug}/reviews/{id}/voto     auth obrigatoria -> { util: boolean } -> upsert do voto
  ```
  Fora de escopo por ora: "destaques automaticos das reviews" (analise de texto/temas).

## Fonte de Dados e Regras de Catalogo

### ITAD

ITAD e a fonte principal de catalogo e ofertas. O sistema trabalha somente com BRL por enquanto.

- Menor preco e calculado em query com `MIN(price)`, nao armazenado.
- `rank` vem da ITAD: menor rank significa jogo mais relevante.
- A busca consulta o banco primeiro; se nao encontrar, consulta ITAD e persiste os resultados.
- A pagina de detalhe pode atualizar um jogo individualmente via ITAD.
- **Preco 0 da ITAD e sempre confiavel, nao filtrar por "price=0 e regular=0 juntos" (tentado e revertido em 29/07/2026)**: parece dado quebrado (delistado/placeholder) mas as vezes e giveaway real — confirmado com "Amigdala" (`store.steampowered.com/api/appdetails?appids=450110` retorna `is_free:true` de verdade) que tinha Steam a R$0 e Fanatical pago ao mesmo tempo, um caso legitimo de "gratis numa loja, pago em outra". Um filtro que rejeitava price=0/regular=0 quando o jogo tinha outra oferta paga (baseado so nos campos de preco) removeu esse caso real junto com entradas de fato quebradas, sem forma confiavel de distinguir os dois so pelos numeros. Se reaparecer o problema original (muitos jogos pagos comuns aparecendo a R$0,00 sem ser giveaway), investigar caso a caso antes de qualquer filtro automatico — nao ha sinal automatico confiavel encontrado ate agora.
- **Gratuitos: so o que tem preco em alguma loja (16/09/2026, substitui a regra de 29/07 abaixo)**: oferta a `price = 0` so entra em `/api/deals/top` (e portanto em `/gratuitos`, na secao "Gratis da semana" e como 100% off) quando o jogo e **pago em alguma loja** — desconto de 100% com `regular_price` (gratis semanal da Epic) ou de graca numa loja e vendido em outra (For Honor gratis na Ubisoft, R$ 129,99 na Steam). Free-to-play (PUBG, Dota 2, Warframe, Marvel Rivals), que nao tem preco em lugar nenhum, fica fora de toda secao de promocao, mas continua no catalogo e na busca. Motivo: a descoberta de jogos novos importou os grandes F2P da Steam e a pagina Gratuitos encheu deles. Medido na mudanca: 170 jogos sempre gratis sairam, 68 de graca de verdade ficaram.
- *(regra antiga, substituida)* **Gratuitos e ofertas com regular_price 0 (29/07/2026)**: `RepositorioDescontos.listarTopo` (usada por `/api/deals/top` e pela pagina Gratuitos) calculava desconto so quando `regular_price > 0`, entao um jogo permanentemente gratis (giveaway sem "preco normal" registrado, ex: Amigdala na Steam) nunca entrava, mesmo sendo gratuito de verdade. Agora `price = 0` sempre conta como 100% off (`discount_pct` fixo em 100 nesse caso, sem dividir por `regular_price`, que pode ser 0/nulo), independente de outras lojas venderem o mesmo jogo pago.

### Lojas e conteudos bloqueados

As regras ficam no backend em classes de dominio, nao no frontend:

- `LojasBloqueadas.java`: GreenManGaming, AllYouPay/AllYouPlay, PlanetPlay, PlayerLand, JoyBuggy, WinGameStore, MacGameStore e Humble Store/Humble Bundle, porque os links nao abriam corretamente. GamesPlanet US/FR/DE/UK (01/08/2026), porque mostram preco em USD/EUR/GBP em vez de BRL — nao existe uma variante "GamesPlanet BR". GOG (01/08/2026), decisao de produto: pouco usada e os jogos la costumam ficar restritos aquela plataforma (sem sync com biblioteca Steam). Ofertas ja salvas dessas lojas nao sao apagadas, so ficam de fora de toda leitura via `filtroLojaBloqueada`/`LojasBloqueadas.filtroSql` (mesmo padrao das outras lojas bloqueadas). O regex SQL agora e ancorado (`^(...)$`, exige nome normalizado identico) em vez de so "contido", pra nomes curtos como "gog" nao baterem em lojas futuras que so contenham esse trecho.
- `JogosBloqueados.java`: itens especificos com link quebrado, incluindo `tell-me-why-chapter-1` e a URL ITAD `019e8518-404a-709b-ae47-a4ef949552ea`.
- `ConteudosNaoJogos.java`: cursos, bundles educacionais e musicais nao aparecem como jogos. Exemplos de termos filtrados: certification, e-learning, Kali Linux, programming bundle, cybersecurity, phonk e masterclass.

Ao adicionar uma nova loja ou excecao, garantir que ela seja filtrada em catalogo, home, busca, detalhe, favoritos e fila de coleta.

### Plataformas e DLCs

- O catalogo recebe `platform=all|pc|xbox`.
- Como a plataforma ainda nao e persistida diretamente da ITAD, o frontend infere PC/Xbox pelo nome e URL da loja. PlayStation permanece oculto ate haver ofertas confiaveis.
- DLCs sao separados de jogos base por `games.is_dlc` e heuristicas de titulo (`ClassificadorDlc`). O sinal da Steam (`type == "dlc"` no appdetails) e o fallback por titulo sao combinados com OR — a Steam classifica trilhas sonoras como `type: "music"`, entao depender so dela deixava `is_dlc = false` incorretamente pra esses itens (corrigido em 18/07/2026; jogos ja classificados errado precisaram de `UPDATE games SET is_dlc = NULL WHERE ...` manual pra reprocessar, ja que o job so revisita jogos com `is_dlc IS NULL`).
- A home deve manter uma secao de maiores descontos de DLC separada quando houver itens elegiveis.
- Pagina de detalhe do jogo (aba Precos, abaixo da lista de lojas): mostra as DLCs desse jogo, quando existirem no catalogo. A relacao vem do array `dlc` da appdetails da Steam (lista de app ids das DLCs do jogo base), salvo em `game_details.dlc_steam_app_ids` junto com os demais detalhes (`ServicoCatalogo.preencherDetalhesJogos`/`ServicoSteam.buscarDetalhesAplicativo`). `RepositorioJogos.listarDlcsDoJogo` cruza esses app ids com `games.steam_app_id` pra montar os cards — so aparecem DLCs que ja foram descobertas via ITAD (tem entrada propria no catalogo); a secao inteira fica oculta quando a lista vem vazia. Backfill: `listarPendentesDetalhes` reprocessa jogos ja detalhados enquanto `dlc_steam_app_ids IS NULL`, entao o catalogo existente e preenchido aos poucos pelo job de detalhes (60 jogos/15min) sem precisar de um job separado.
- `POST /api/games/{slug}/refresh` no jogo base tambem atualiza o preco de cada DLC listada (`ServicoCatalogo.atualizarPrecosDoJogo`, reaproveitado pro jogo principal e pras DLCs). Diferente do jogo principal, uma DLC sem fonte de preco disponivel e simplesmente ignorada — nao derruba o refresh do jogo base.
- Esse endpoint e publico (sem login) — cooldown de 5min por jogo (10/08/2026): `games.last_manual_refresh_at`, checado no inicio de `atualizarPrecos` antes de qualquer chamada externa. Dentro do cooldown, responde 429 com `{ error, segundosRestantes }` e header `Retry-After`; o botao "Atualizar precos" mostra a contagem regressiva em vez de ficar so desabilitado. O cooldown e so no jogo principal do refresh, nao em cada DLC individualmente.
- `atualizarPrecos` busca as DLCs em lote (`RepositorioJogos.buscarParaAtualizarPorSlugs`) em vez de 1 query por DLC (10/08/2026), e `atualizarPrecosDoJogo` salva as ofertas ITAD de um jogo com `salvarOfertas` (lote) em vez de `salvarOferta` por oferta.
- Caminho inverso (06/08/2026): na pagina de uma DLC, a aba Precos mostra uma secao "Jogo base" com o(s) jogo(s) do qual ela faz parte, dando ida e volta entre as duas paginas. `RepositorioJogos.listarJogosBaseDaDlc` cruza o `steam_app_id` do proprio jogo com o `dlc_steam_app_ids` de todo mundo (`gd.dlc_steam_app_ids @> ARRAY[:steamAppId]`) — so aparece quando o jogo base ja foi detalhado o suficiente pra ter essa relacao salva.

## Schema Relevante

Desde 10/09/2026 (ver "Migracao do catalogo pra fora do Supabase" em "Deploy e Operacao"), **"Catalogo" abaixo mora no Postgres self-hosted da VM** (`CATALOG_DATABASE_URL`); todo o resto continua no Supabase (`DATABASE_URL`), junto do Auth.

### Catalogo (Postgres self-hosted na VM)

```text
games
  id, itad_id, title, slug, cover_url, rank, rank_updated_at, is_dlc, steam_app_id
  last_price_sync_at, last_steam_sync_at, created_at

offers
  id, game_id, source, store_name, price, regular_price
  currency, url, voucher_code, updated_at
  UNIQUE (game_id, source, store_name)
  -- voucher_code: preenchido quando a ITAD (com vouchers=true) devolve um preco ja calculado
  -- com cupom aplicado; price/regular_price ja vem com o desconto do cupom embutido

game_details
  game_id (PK, FK games), short_description, genres[], developers[]
  publishers[], release_date, screenshots[]
  review_score_desc, review_positive, review_negative
  trailer_url, trailer_thumbnail, about_full, feature_highlights (jsonb)
  categories[], requirements_min, requirements_rec, dlc_steam_app_ids[], updated_at

game_achievements
  id, game_id (FK games), api_name, display_name, description
  icon_url, icon_gray_url, global_percent, position
  UNIQUE (game_id, api_name)

price_history
  id, game_id (FK games), price, captured_at
  -- so grava uma linha quando o menor preco do jogo (MIN entre as ofertas) mudou desde a
  -- ultima linha gravada, nao a cada sincronizacao (ver "Historico de precos" abaixo)

instant_gaming_catalog
  product_id (PK), title, normalized_title, url, discovered_at
```

`game_id` em `offers`/`game_details`/`game_achievements`/`price_history` referencia `games(id)` **dentro do proprio Postgres do catalogo** (FK preservada, ja que as duas pontas moraram juntas). Ja `game_id`/`game_reviews.game_id` em tabelas do lado Supabase (abaixo) sao so um `bigint` solto, sem FK de banco pro catalogo — a integridade referencial entre os dois bancos e garantida so pela aplicacao (o app nunca deleta jogo, so upsert).

### Catalogo, mas ficaram no Supabase (tem FK com `auth.users` ou sao operacionais)

```text
game_reviews
  id, game_id (bigint, sem FK — id do catalogo), user_id (FK auth.users), rating (1-5), comentario
  created_at, updated_at
  UNIQUE (game_id, user_id)

game_review_votes
  review_id (FK game_reviews), user_id (FK auth.users), util
  PK (review_id, user_id)

sync_locks
  name, locked_until

coleta_status
  tipo, em_execucao, inicio_atual, ultima_conclusao, ultima_duracao_ms
  jogos_atualizados, ofertas_atualizadas, ultimo_erro
  -- status/contadores dos jobs de coleta (ver "/admin/coleta"); EstadoColeta
  -- ainda escreve aqui (Supabase), mesmo com o catalogo em outro banco
  -- (foi exatamente essa mistura que causou o bug #1 da migracao de 10/09/2026)

instant_gaming_scan_cursor
  id (sempre true), last_scanned_id
  -- unica excecao dentro de RepositorioInstantGaming: nao fez parte da migracao,
  -- ficou no Supabase (ver "Migracao do catalogo pra fora do Supabase")
```

### Conta, monitoramento e notificacoes (Supabase)

```text
favorites
  user_id, game_id, created_at
  -- representa Jogos Monitorados, nunca favoritos pessoais

price_notifications
  user_id, game_id, previous_price, current_price, store_name
  read_at, created_at
```

### Perfis, Steam e Xbox

```text
profiles
  user_id, handle, display_name, bio, avatar_url, is_public
  show_game_hours, show_achievements, show_library
  show_favorite_games, show_recent_activity
  avatar_zoom, avatar_position_x, avatar_position_y
  banner_url, banner_zoom, banner_position_x, banner_position_y
  show_collections
  show_steam_wishlist
  -- toggle proprio da colecao de sistema da wishlist (default true); nao faz parte do
  -- salvar() geral do perfil, tem endpoint dedicado (ver "Colecoes de sistema")

steam_connections
  user_id, steam_id, persona_name, avatar_url
  connected_at, last_library_sync_at, last_achievement_sync_at, last_error

steam_library_games
  user_id, app_id, title, playtime_minutes, icon_hash, last_synced_at

steam_game_achievements
  user_id, app_id, unlocked_count, total_count, last_synced_at

profile_platinum_order
  user_id, app_id, position
  -- ordem manual dos platinados Steam (arrastar no bloco do perfil); so Steam por enquanto

xbox_connections
  user_id, xuid, gamertag, avatar_url, gamerscore, access_token
  connected_at, last_library_sync_at, last_error
  -- access_token: token por usuario devolvido pelo /app/claim da OpenXBL, usado nas chamadas seguintes em nome dele

xbox_library_games
  user_id, title_id, title, cover_url
  achievements_unlocked, achievements_total, gamerscore_unlocked, gamerscore_total
  minutes_played, last_played_at, last_synced_at
  -- upsert-only por title_id: a sincronizacao nunca faz DELETE, so atualiza/adiciona

profile_favorites
  user_id, game_id, created_at, position

profile_steam_favorites
  user_id, app_id, created_at, position
  -- usado para jogos da biblioteca Steam ausentes do catalogo
  -- position: sequencia manual unica por usuario, combinando as duas tabelas

profile_collections
  id, user_id, name, origem, position, created_at
  -- "Minhas Listas": grupos nomeados de jogos, independentes dos favoritos
  -- origem: 'usuario' (padrao, editavel) ou 'steam_wishlist' (colecao de sistema,
  -- travada - ver "Colecoes de sistema" na API HTTP); indice unico parcial
  -- garante no maximo 1 colecao 'steam_wishlist' por usuario

profile_collection_items
  id, collection_id, user_id, game_id, app_id, position, created_at
  -- game_id (catalogo) OU app_id (biblioteca Steam), nunca os dois (CHECK)
  -- N:N: o mesmo jogo pode estar em varias colecoes

profile_activities
  user_id, type, game_id, detail, created_at

profile_blocks
  user_id, block_id, block_type, title, content, position, size
  visible, background_type, background_value, overlay_opacity, text_color
  view_mode
```

`profile_blocks.visible` era gravado como `true` fixo enquanto nenhuma tela expunha o campo. Desde o toggle **Ativo/Oculto** do editor de blocos (11/09/2026) ele grava a escolha do dono — e um controle de layout ("nao quero esse bloco no perfil agora"), nao de privacidade: a privacidade continua sendo do perfil como um todo e dos controles gerais de dados.

`profile_blocks.view_mode` (12/09/2026) guarda a visualizacao escolhida pro bloco, com **vocabulario por tipo** — a coluna responde "como este bloco se mostra", e cada tipo le so o valor dele:

- blocos de jogos: `cards` (capa grande) ou `lista` (linha compacta). Hoje so o bloco de favoritos tem as duas desenhadas, e ele nasce em `lista`.
- bloco de imagem: `proporcao` (mostra a imagem inteira) ou `redimensionar` (recorta pra preencher o bloco). Nasce em `proporcao`.

`NULL` = padrao do tipo. `ServicoPerfis.salvarBlocos` valida o conjunto todo (`cards|lista|proporcao|redimensionar`) em vez de cruzar com o tipo: valor do vocabulario errado e inerte, porque quem le e sempre o tipo correspondente.

## Migrations Supabase

Arquivos em `backend-java/sql/`:

1. `20260711_coleta_agendada.sql`
2. `20260711_conexoes_steam.sql`
3. `20260711_perfis_publicos.sql`
4. `20260712_atividades_perfil.sql`
5. `20260712_atividades_steam_detalhadas.sql`
6. `20260712_atualizacao_publica_perfil.sql`
7. `20260712_avatars_perfil.sql`
8. `20260712_favoritos_pessoais.sql`
9. `20260712_perfis_publicos_por_padrao.sql`
10. `20260712_visibilidade_atividade_perfil.sql`
11. `20260713_editor_de_perfil.sql`
12. `20260713_favoritos_steam_perfil.sql`
13. `20260713_notificacoes_preco.sql`
14. `20260713_cor_texto_blocos_perfil.sql`
15. `20260716_banner_perfil.sql`
16. `20260716_ordem_favoritos_perfil.sql`
17. `20260717_colecoes_perfil.sql`
18. `20260718_detalhes_jogo.sql`
19. `20260718_detalhes_jogo_extra.sql`
20. `20260718_avaliacoes_jogo.sql`
21. `20260718_reprocessar_detalhes_pt_br.sql`
22. `20260718_biblioteca_steam_capas.sql`
23. `20260719_instant_gaming.sql`
24. `20260801_ordem_platinados_perfil.sql`
25. `20260805_voucher_code_offers.sql`
26. `20260806_conexoes_xbox.sql`
27. `20260806_biblioteca_xbox.sql`
28. `20260805_dlc_steam_app_ids.sql`
29. `20260806_coleta_status_persistente.sql`
30. `20260809_achievements_checked_at.sql`
31. `20260810_cooldown_refresh_manual.sql`
32. `20260822_historico_precos.sql`
33. `20260910_colecao_wishlist_steam.sql`
34. `20260911_mostrar_wishlist_steam.sql`
35. `20260912_view_mode_blocos.sql`

As migrations 1 a 35 ja foram aplicadas ao projeto Supabase de producao. A 35 adiciona `profile_blocks.view_mode` (`cards`/`lista`/`NULL`), usada pela opcao "Visualizacao" do editor de blocos; precisa ser aplicada antes do deploy do backend que le/grava essa coluna, senao `GET /api/perfis/{handle}` e `GET /api/perfis/me/blocos` quebram (coluna inexistente). A 33 adiciona `profile_collections.origem` e o indice unico parcial da wishlist (ver "Colecoes de sistema" na API HTTP); precisa ser aplicada antes do deploy do backend que sincroniza a wishlist, senao `GET /api/profile-collections` quebra (coluna `origem` inexistente). A 34 adiciona `profiles.show_steam_wishlist` (default `true`), usada pelo toggle de visibilidade da wishlist; precisa ser aplicada antes do deploy do backend que le/escreve essa coluna. A 28 adiciona `game_details.dlc_steam_app_ids` (ver "Plataformas e DLCs"). A 29 cria `coleta_status`, usada por `EstadoColeta` pra persistir o status dos jobs de coleta entre deploys; precisa ser aplicada antes do deploy do backend que passou a le-la/escreve-la, senao `/admin/coleta` quebra com erro 500. A 30 adiciona `games.achievements_checked_at` (ver "Detalhes e conquistas de catalogo"). A 31 adiciona `games.last_manual_refresh_at`, usada pelo cooldown do refresh manual (ver acima). A 24 cria `profile_platinum_order` para a ordem manual dos platinados Steam (arrastar no bloco do perfil). A 25 adiciona `offers.voucher_code`. A 26 cria `xbox_connections` (fluxo OAuth "Xbox App" da OpenXBL). A 27 cria `xbox_library_games` (upsert-only) e depois adiciona `minutes_played`; precisa ser aplicada antes do deploy do backend que sincroniza biblioteca Xbox. A migration 21 marcou 408 detalhes existentes como antigos em 18/07/2026 para a fila substitui-los gradualmente pelo conteudo pt-BR, sem apagar o texto atual durante o processamento. Em outro ambiente, executar as migrations estruturais em ordem antes de publicar o backend. Em especial, a coluna `profile_activities.detail` e obrigatoria para atividade recente detalhada; se ela estiver ausente, a rota de perfil pode retornar HTTP 500. A migration do banner (15) precisa ser aplicada antes do deploy do backend que a usa: o backend seleciona `banner_url`/`banner_zoom`/`banner_position_x`/`banner_position_y` em toda consulta de perfil, entao sem essas colunas qualquer pagina de perfil (propria ou publica) quebra com erro 500. A migration 16 adiciona `position` aos favoritos e tambem precisa ser aplicada antes do deploy do backend que ordena por essa coluna. A 17 cria as colecoes e adiciona `profiles.show_collections`, lido em toda consulta de perfil: sem ela, qualquer pagina de perfil quebra com 500. A migration 22 adiciona `cover_url`/`cover_synced_at` a `steam_library_games` para guardar a capa real de cada jogo (resolvida via appdetails, ja que a Steam mudou o CDN das capas pra um caminho com hash imprevisivel em `shared.akamai.steamstatic.com`); precisa ser aplicada antes do deploy do backend que preenche/le essas colunas. A migration 23 adiciona `instant_gaming_url`/`last_instant_gaming_sync_at` a `games` e cria `instant_gaming_catalog`/`instant_gaming_scan_cursor` (ver secao "Instant Gaming" acima); precisa ser aplicada antes do deploy do backend que usa essas tabelas/colunas. A migration 32 cria `price_history` (ver "Historico de precos" acima); precisa ser aplicada antes do deploy do backend que grava/le essa tabela.

O bucket publico `avatars` do Supabase Storage guarda avatar, imagens dos blocos e seus fundos. Cada usuario so pode gravar na propria pasta. As politicas RLS de `SELECT`, `INSERT`, `UPDATE` e `DELETE` foram aplicadas ao projeto novo em 15/07/2026; sem elas o Storage retorna HTTP 400 nos uploads. Limite de upload de imagem no frontend: 2 MB, JPG/PNG/WebP. Blocos de imagem e fundos tambem aceitam URL externa `http(s)`.

## API HTTP

### Catalogo

- `GET /api/games?page=&size=&sort=&type=&platform=&minPrice=&maxPrice=&minDiscount=&q=&stores=`
  - `sort`: `rank` (relevancia: destaques com desconto primeiro, depois rank), `popularity` (rank puro, "Mais famosos"), `discount`, `price_asc`, `price_desc`.
  - `type`: `all`, `game`, `dlc`.
  - `stores` (22/08/2026): chaves separadas por virgula (`steam,epic,...`) do filtro "Lojas preferidas" das Configuracoes — ver `LojasCatalogo` em `comum/`. So filtra quando alguma chave e enviada; sem o parametro, mostra ofertas de todas as lojas (comportamento antigo). Filtra tanto quais jogos aparecem quanto o preco minimo/loja exibidos, pra nao mostrar preco de uma loja que o usuario nao quer ver.
  - Retorna a oferta minima, incluindo loja e URL quando disponiveis.
  - `RepositorioJogos.listar` e cacheado em memoria (Caffeine, `comum/ConfiguracaoCache`) por 10min por combinacao de parametros, pra nao repetir a query a cada abertura do catalogo. Expira sozinho; nao ha invalidacao manual quando a sincronizacao de precos roda. A pagina Mais Vendidos usa este mesmo endpoint (`getGames`), entao ja se beneficia do cache.
- `GET /api/games/search?q=nome` — mesma query do catalogo com `q`. **Busca (16/09/2026)**: casa em **inicio de palavra** (`title ~* '\mtermo'`), nao em qualquer posicao (antes "gta" achava "RagTag"); aceita **siglas** de `ApelidosBusca` (gta, cod, re, gow, mk, tlou, rdr, cs, bf, nfs, fifa, pes, dbd, poe, ff, dmc... ~30), que viram tambem o nome por extenso mantendo o complemento ("re 4" -> "resident evil 4"); e ordena por **relevancia** antes do rank: titulo igual ao termo, depois comeca com o nome por extenso da sigla, depois comeca com o termo, depois o resto. Com busca, a ordenacao pre-paginada e desligada. Sigla nova: acrescentar no mapa de `ApelidosBusca` (tem teste).
- `GET /api/games/{slug}` — inclui `dlcs[]` (DLCs desse jogo ja presentes no catalogo) e `jogosBase[]` (caminho inverso: se este jogo e uma DLC, o(s) jogo(s) base dela); ver "Plataformas e DLCs".
- `GET /api/games/{slug}/avaliacoes/steam?cursor=&ordenacao=recent&idioma=brazilian`: pagina de 10 reviews reais da Steam, com texto, recomendacao, tempo jogado, autor e avatar quando disponiveis. Retorna `proximoCursor`, `temMais`, `idiomaConsulta` e `ordenacao`; aceita `recent`, `all` (mais uteis) e `updated`. Resposta publica e cacheada.
- `GET /api/games/{slug}/detalhes` — descricao/generos/devs/publishers/data/screenshots/review, de `game_details`. 404 se o jogo ainda nao foi sincronizado (sem oferta Steam, ou aguardando o job).
- `GET /api/games/{slug}/conquistas` — auth opcional. `{ total, desbloqueadas, percentualConcluido, proxima, conquistas[] }`; cada conquista com `desbloqueada`/`desbloqueadaEm` cruzados com o progresso do visitante logado (ver "Conquistas com progresso pessoal" acima). Sempre 200, mesmo pra jogo inexistente (fica tudo zerado).
- `GET|POST|DELETE /api/games/{slug}/reviews`, `POST /api/games/{slug}/reviews/{id}/voto` — ver "Reviews (Steam + Oferta Games)" acima.
- `POST /api/games/{slug}/refresh`
- `GET /api/games/{slug}/historico-precos?dias=90` — pontos `{ price, capturadoEm }` de `price_history`, ordem cronologica; `dias` limitado a 1-90. 404 se o slug nao existir. Ver "Historico de precos" acima.
- `GET /api/deals/top?size=&sort=discount|rank&type=all|game|dlc` — usado pela Home (rank, discount e discount+type=dlc) e pela pagina Gratuitos (`size=100&sort=discount`, filtrando `discountPct === 100` no front); `RepositorioDescontos.listarTopo` tambem cacheado (Caffeine, `ConfiguracaoCache.CACHE_DESCONTOS`, 15min), pois e uma query com DISTINCT ON + join na tabela `offers` inteira. `ServicoAquecimentoCache` reaquece as combinacoes usadas (100/rank, 200/discount, 100/discount, 50/discount/dlc) logo apos cada rodada de precos, pra nenhuma delas (incluindo Gratuitos) pegar cache frio.
- `GET /api/deals/lancamentos` (18/09/2026) — secao "Lancamentos em alta" da Home: ate 30 jogos com rank <= 3.000, lancados nos ultimos 60 dias ou previstos pros proximos 180, ordenados por rank, com a oferta paga mais barata (com ou sem desconto; `discountPct` 0 quando nao ha). A data vem de `game_details.release_date`, texto da Steam em pt-BR ("24/set./2026") interpretado na propria query; formato fora disso ("Em breve", "2027") fica de fora. Cacheado em `CACHE_DESCONTOS` com a chave `lancamentos`.
  - **Parametros normalizados e topo unico (13/09/2026, issue #16)**: `size`, `sort` e `type` chegavam crus na chave do cache, entao cada variacao (`size=24`, `sort=xyz`) pagava a query inteira — `/api/deals/top?size=24` media **13s** (28s sob carga) contra 0,04s cacheado, e um script variando `size` derrubava o unico vCPU sem login. Agora `ParametrosPublicos` normaliza tudo (valor desconhecido cai no padrao) e `RepositorioDescontos.listarTopo(ordenacao, tipo)` sempre calcula os 200 primeiros, cacheados so por ordenacao/tipo (no maximo 6 chaves); o controller fatia o `size`. O mesmo vale pro `GET /api/games`: `sort`/`type`/`platform` por lista fechada, `size` so 20 ou 40 (o que o frontend usa), `page` ate 200, precos em reais inteiros (min pra baixo, max pra cima), desconto inteiro, busca em minusculas e lojas validas ordenadas. **Mexeu num valor aceito no frontend, mexe em `ParametrosPublicos`** — senao a opcao nova vira o padrao em silencio.
  - **Por que a query era lenta — regex, nao paralelismo**: `EXPLAIN ANALYZE` na VM mostrou 6,8s so no filtro de loja bloqueada sobre as 166 mil ofertas e 3,5s no filtro de "nao e jogo" sobre os 110 mil titulos. O Postgres gasta ~30 µs por linha num regex de alternativas (`!~ '^(gog|humblestore|...)$'`), enquanto `lower()`/`regexp_replace` sozinhos sao rapidos. `LojasBloqueadas`, `ConteudosNaoJogos` e `ClassificadorDlc` passaram a gerar `<> ALL (ARRAY[...])` e `LIKE ANY (ARRAY['%termo%'])` a partir de **uma unica lista** por classe (usada tambem pelo Java, ver `TermosSql`): 4,9s → 148ms e 3,2s → 235ms, com 0 linhas de diferenca contra o regex. `TermosSqlTest` fixa essa equivalencia caso a caso. Paralelismo e JIT foram testados e nao eram a causa (desligar os dois tirava ~20%). Os filtros de plataforma e de lojas preferidas continuam com regex: so entram quando o usuario escolhe o filtro.
  - **LIMIT antes do LATERAL**: a oferta mais barata era buscada pros ~31 mil jogos elegiveis e o LIMIT descartava quase tudo. Como a ordenacao final so usa `discount_pct` e `rank`, o topo e cortado primeiro. Resultado medido: **856ms contra 28,7s**, mesmas 200 linhas (slug, desconto, loja, preco e URL identicos).
  - **Protecao contra rajada**: `@Cacheable(sync = true)` em `listarTopo` e `RepositorioJogos.listar` (requisicoes iguais simultaneas esperam uma execucao so) e `LimiteConsultasPesadas` — no maximo 2 consultas que agregam o catalogo inteiro ao mesmo tempo; o excesso espera ate 15s e recebe 503. Pagina ja cacheada e consulta pre-paginada (~30ms) nao passam pelo limite, entao Home e catalogo seguem no ar durante uma rajada.
  - **Aquecimento no boot**: `ServicoAquecimentoCache.aquecerNoBoot` popula o cache em segundo plano assim que a aplicacao sobe. Antes o primeiro aquecimento so vinha com a primeira rodada de precos (4 min apos o deploy), e todo SSR nesse intervalo pagava a query fria.
  - **`type=dlc` (22/08/2026)**: o carrossel "Maiores descontos em DLCs" da Home derivava as DLCs filtrando (no frontend) o mesmo pool geral de 200 mais descontados — como DLC e uma fatia pequena do catalogo, quase nunca sobrava alguma nesse pool (so 3 em producao, apesar de existirem milhares de DLCs com desconto ativo). Agora o backend filtra DLC diretamente na query (reusa `ClassificadorDlc`, ja usado no catalogo) e a Home pede um pool proprio de 50 (nao 20) porque boa parte das entradas mais "descontadas" sao preco zerado/glitch (100% off), que o frontend descarta — com folga suficiente pra sobrar 20+ com desconto real.
- `POST /api/sync?page=` (legado, exige `X-Sync-Key`)

### Jogos Monitorados e notificacoes

- `GET|POST /api/favorites`
- `DELETE /api/favorites/{slug}`
- `GET /api/notifications`
- `GET /api/notifications/unread-count`
- `PATCH /api/notifications/{id}/read`
- `PATCH /api/notifications/read-all`
- `DELETE /api/notifications/{id}`

### Perfil e favoritos pessoais

- `GET /api/perfis/me`
- `PUT /api/perfis/me`
- `PUT /api/perfis/me/avatar`
- `PUT /api/perfis/me/banner`
- `PUT /api/perfis/me/wishlist-steam` — `{ mostrar: boolean }`, ver "Colecoes de sistema"
- `GET|PUT /api/perfis/me/blocos`
  - o `GET` devolve **todos** os blocos do dono, inclusive os ocultos, e e a fonte da pagina `/perfil/blocos`. Nao trocar por `GET /api/perfis/{handle}`: aquele filtra os ocultos e o "Salvar" (que substitui a lista inteira) apagaria o bloco escondido.
  - o `PUT` valida tipo, tamanho, `tipoFundo`, opacidade (0-85), cores `#RRGGBB` e `visualizacao` (`cards`/`lista`/null), no maximo 20 blocos.
- `GET /api/perfis/{handle}`
- `POST /api/perfis/{handle}/atualizar`
  - qualquer visitante pode pedir atualizacao Steam publica; cada perfil aceita uma solicitacao a cada 10 minutos.
- `GET|POST /api/profile-favorites`
- `DELETE /api/profile-favorites/{slug}`
- `POST /api/profile-favorites/steam`
- `DELETE /api/profile-favorites/steam/{appId}`
- `PUT /api/profile-favorites/ordem`
  - recebe `{ itens: [{ slug?, steamAppId? }] }` na ordem desejada e grava `position` 0,1,2... Novos favoritos entram no fim da fila.

### Colecoes ("Minhas Listas")

- `GET|POST /api/profile-collections`
- `PUT|DELETE /api/profile-collections/{id}`
- `POST /api/profile-collections/{id}/itens` — `{ slug? , steamAppId? }`, exatamente um dos dois
- `DELETE /api/profile-collections/{id}/itens/jogo/{slug}`
- `DELETE /api/profile-collections/{id}/itens/steam/{appId}`

Toda rota exige token e valida que a colecao e do usuario autenticado; colecao de outro usuario responde 404, nunca 403, para nao revelar a existencia dela. Limites: nome de 1 a 40 caracteres, 20 colecoes por usuario e 200 jogos por colecao. As rotas de escrita (`PUT`/`DELETE /{id}`, `POST|DELETE /{id}/itens*`) respondem `400` quando a colecao e de sistema (ver abaixo) — so a colecao normal (`origem = "usuario"`) aceita edicao manual.

#### Colecoes de sistema (10/09/2026)

`profile_collections.origem` (`"usuario"` por padrao, ou `"steam_wishlist"`) marca colecoes geridas automaticamente pelo backend, sem edicao manual do dono. Hoje so existe uma: **"Lista de Desejos (Steam)"**, criada e mantida por `ServicoConexoesSteam.sincronizarWishlist` — roda dentro de `sincronizarBiblioteca` (mesma cadencia da biblioteca: conexao inicial, botao manual, solicitacao publica a cada 10min; nao ha job agendado global so pra wishlist).

- Busca `IWishlistService/GetWishlist/v1` (Steam Web API, sem exigir `key`) e casa cada `appid` com `games.steam_app_id` — so jogos ja descobertos no catalogo entram na colecao; os demais ficam de fora ate serem descobertos, sem erro.
- **Sincronizacao e reconciliacao completa**, nao so adicao: `RepositorioColecoesPerfil.sincronizarItensSistema` faz a colecao ficar exatamente igual a wishlist atual — jogo comprado ou removido da wishlist real desaparece da colecao no proximo sync. E o unico lugar do backend que faz `DELETE` em `profile_collection_items` fora de um pedido explicito do dono; seguro porque e escopado so a colecoes de sistema (nunca a uma colecao criada manualmente).
- Falha ao buscar a wishlist nunca derruba a sincronizacao da biblioteca (que roda antes, no mesmo metodo) — erro isolado, so registrado em `steam_connections.last_error`.
- `GET /api/profile-collections` devolve `origemSistema: boolean` em cada colecao; o frontend usa isso pra esconder Renomear/Excluir/Gerenciar jogos e mostrar um selo "Sincronizada com a Steam" (aba Colecoes do perfil).
- Indice unico parcial `profile_collections_wishlist_unica` garante no maximo 1 colecao de wishlist por usuario.
- **Sempre no topo e recolhida por padrao (11/09/2026)**: `colecoesOrdenadas` (getter em `public-profile.ts`) poe colecoes de sistema antes das do usuario, independente de `position`. Toda colecao (de sistema ou nao) comeca recolhida — clicar no cabecalho (`toggleColecaoExpandida`) expande e mostra a grade de jogos; sem isso uma colecao grande (a wishlist ja passa de 30 itens em alguns testes) deixava a aba "infinita" de scroll.
- **Visibilidade independente do toggle geral de colecoes (11/09/2026)**: `profiles.show_steam_wishlist` (default `true`) controla so a wishlist, separado de `show_collections`. Desmarcado, a colecao some **pra todo mundo, inclusive o dono** — ele ve exatamente o que um visitante veria, decisao explicita do usuario ao revisar a feature ("nao deveria desaparecer pra mim tambem? pra eu ver como todos veem?"). O checkbox continua visivel mesmo com a colecao escondida (senao ninguem reativaria): `PerfilPublico.temColecaoWishlistSteam` (existe uma wishlist, calculado antes do filtro de `mostrarWishlistSteam`) e um campo separado de `mostrarWishlistSteam` (o estado atual do toggle) — o frontend usa o primeiro pra decidir se mostra o checkbox, o segundo pro estado marcado/desmarcado. Checkbox "Mostrar lista de desejos Steam" fica dentro do modo **Organizar** da aba Colecoes (nao em Configuracoes > Privacidade, diferente dos outros `mostrar*`). `PUT /api/perfis/me/wishlist-steam` (`{ mostrar: boolean }`) e um endpoint dedicado, no mesmo padrao de `/me/avatar`/`/me/banner` — nao passa pelo `salvar()` geral do perfil.

### Steam, Xbox e administracao

- `POST /api/conexoes/steam/iniciar`
- `GET /api/conexoes/steam/retorno`
- `GET|DELETE /api/conexoes/steam`
- `GET /api/conexoes/steam/biblioteca` (endpoint do dono; retorna a biblioteca inteira, ate 2000 jogos, para montar colecoes. A previa do perfil publico segue limitada a 100)
- `POST /api/conexoes/steam/sincronizar`
- `PUT /api/conexoes/steam/platinados/ordem` (ordem manual dos platinados; so appIds Steam)
- `GET /api/conexoes/xbox/app-key` (publico, sem auth — "Public Key" da OpenXBL, usada pelo frontend para montar a URL de login)
- `POST /api/conexoes/xbox/concluir` (troca o `code` do retorno OAuth por xuid/gamertag/token, autenticado pelo bearer normal do usuario)
- `GET|DELETE /api/conexoes/xbox`
- `POST /api/conexoes/xbox/sincronizar`
- `GET /api/admin/coleta` — status de todos os 7 jobs (precos, steam, detalhes, conquistas-catalogo, instant-gaming-escaneamento/casamento/precos) e as filas correspondentes (`fila`, `pendentesDetalhes`, `pendentesConquistas`, `filaInstantGaming`).
- `POST /api/admin/coleta/{tipo}` — dispara qualquer um dos 7 tipos manualmente, mesmo padrao de auth de admin (`precos`, `steam`, `detalhes`, `conquistas-catalogo`, `instant-gaming-escaneamento`, `instant-gaming-casamento`, `instant-gaming-precos`).
- `POST /api/admin/jogos/{slug}/preencher-tudo` — botao "Preencher tudo agora": roda os tres passos da Steam pra um jogo so, na hora (metadados **forcados** + detalhes + conquistas). Sobrescreve capa/`steam_app_id` existentes de proposito — serve pra corrigir dado errado. O mesmo `ServicoCatalogo.preencherTudoDoJogo` roda automaticamente quando aparece conquista desbloqueada fora do catalogo (ver "Recoleta de jogo live-service").
- `GET /actuator/health`
- `GET /sitemap.xml`, `GET /sitemap-estatico.xml`, `GET /sitemap-jogos-{pagina}.xml` — publicos, sem auth (ver "SEO (SSR), sitemap e headers de seguranca" acima).

Os endpoints autenticados recebem token Bearer do Supabase. A administracao exige um UID listado em `ADMIN_USER_IDS` (variavel de ambiente do backend; sem padrao no codigo desde 18/09/2026). O guard do frontend pergunta ao backend (`GET /api/admin/acesso`, 204 ou 401/403) em vez de comparar com um UID fixo.

## Frontend e UX

### Rotas e navegacao

- `/` home. Todas as rotas tambem existem sob `/en` (ingles, ver "Idiomas").
- `/catalogo` usa scroll infinito e filtros.
- `/jogo/:slug` mostra ofertas e atualizacao individual.
- `/mais-vendidos`, `/gratuitos` e `/busca` sao as outras listagens publicas; `/promocoes` redireciona para o catalogo.
- `/login`, `/redefinir-senha`, `/configuracoes`, `/contato`, `/privacidade`, `/termos` e `/admin/coleta` completam as rotas.
- `/monitorados` mostra a lista de precos acompanhados. `/favoritos` redireciona por compatibilidade.
- `/perfil` e uma ponte autenticada: resolve/cria o handle e redireciona para a URL canonica.
- `/perfil/blocos` e o editor de blocos do perfil (autenticado). Declarada **antes** de `/:handle` no `app-routing-module`, senao "perfil" seria capturado como handle.
- `/:handle` e a pagina publica do perfil. Aceita `?editor=1`, que faz o dono entrar direto no modo de edicao inline (usado pelo ajuste de imagem, ver "Pagina Editar Blocos"). As rotas de produto sao reservadas e nao podem ser handles.
- Toda mudanca de rota deve iniciar no topo. A pagina publica observa mudancas de `handle` e descarta respostas de requisicoes antigas para nao manter o perfil anterior na tela.

### Mapa de paginas

| Pagina/rota | Finalidade | Comportamentos e dados importantes |
|---|---|---|
| **Inicio** (`/`) | Apresentar ofertas de interesse imediato. | Banner de melhor oferta, carrosseis de Jogos Monitorados, plataforma favorita quando definida, Lancamentos em alta, Promocoes nos jogos mais populares, Gratis da semana (brindes e, pra completar, free-to-play populares) e maiores descontos em jogos e em DLCs (regras em "Home, catalogo e monitoramento"). O conteudo geral nunca deve desaparecer ao selecionar uma plataforma favorita. |
| **Catalogo** (`/catalogo`) | Explorar todo o catalogo. | Scroll infinito; filtros de tipo, plataforma, desconto minimo e faixa de preco; ordenacao por dropdown customizado. As preferencias preenchem os filtros iniciais, mas o usuario pode mudar tudo manualmente. |
| **Detalhe do jogo** (`/jogo/:slug`) | Comparar lojas e reunir informacoes do jogo. | Hero com capa, melhor preco, botao `Atualizar precos`, acoes pessoais, tabela de ofertas e abas Precos/Sobre/Review/Conquistas quando ha dados. Review separa o resumo e as avaliacoes recentes reais da Steam do sistema proprio do Oferta Games. |
| **Busca** | Encontrar jogos, lojas e categorias pela topbar. | Sugestoes devem navegar diretamente para o jogo escolhido; a mudanca de URL precisa recarregar o detalhe mesmo quando o usuario ja esta em outro detalhe. |
| **Jogos Monitorados** (`/monitorados`) | Listar jogos acompanhados por preco. | Usa a tabela `favorites` e os endpoints `/api/favorites`. E diferente de favoritos pessoais do perfil. A rota antiga `/favoritos` somente redireciona para aqui. O popover de meta diz **"Opcional."**: sem meta o jogo continua monitorado e a notificacao de `queda` vem quando a variacao passa do limiar (ver "Reviews"/`RepositorioNotificacoes.registrarQueda`); a meta so troca isso por `meta_atingida` na travessia do valor. |
| **Mais vendidos** (`/mais-vendidos`) | Placar dos jogos mais populares. | Ordem do ranking diario, com posicao, setas de subida/descida e faixa de preco de 90 dias (ver "Mais Vendidos como placar"). |
| **Gratuitos** (`/gratuitos`) | Mostrar o que esta de graca por tempo limitado. | So brinde de verdade dos ultimos 10 dias, com a Epic numa secao propria (ver "Gratuitos por tempo limitado"). Free-to-play fica de fora. |
| **Login** | Autenticar por Supabase Auth. | Nao usa sidebar nem topbar. Depois do login, a navegacao volta ao fluxo normal do aplicativo. |
| **Configuracoes** (`/configuracoes`) | Centralizar opcoes da conta. | Abas separadas: Conta, Conexoes, Preferencias e Privacidade. Nao misturar assuntos entre abas. Preferencias afetam home/catalogo; Privacidade afeta o perfil publico; Conexoes concentra Steam e Xbox. |
| **Perfil proprio** (`/perfil` -> `/:handle`) | Personalizar e visualizar o perfil do usuario. | `/perfil` redireciona para o handle canonico. O dono pode editar bio, foto e pedir atualizacao Steam ali; ordem/visibilidade/tamanho dos blocos ficam em `/perfil/blocos`. A pagina canonica e a mesma que visitantes veem, com controles extras apenas para o dono. |
| **Editar Blocos** (`/perfil/blocos`) | Organizar os blocos do perfil. | Aberta pelo botao "Editar perfil" do cabecalho. Lista reordenavel com toggle Ativo/Oculto, menu por bloco (tamanho, visualizacao, cores, conteudo de texto/links) e Biblioteca de Blocos. A aba "Visualizar Perfil" e uma previa real do rascunho, renderizando o proprio `app-public-profile`. |
| **Perfil publico** (`/:handle`) | Compartilhar biblioteca e perfil gamer. | Respeita privacidade geral e dos dados escolhidos. Mostra uma faixa fixa com biblioteca, horas, conquistas desbloqueadas, jogos platinados (so quando ha algum) e icones das plataformas conectadas; abaixo, mostra Resumo, Jogos favoritos, Colecoes e Biblioteca quando liberados. Nunca mostra e-mail, UUID, Jogos Monitorados ou controles de edicao a visitantes. |
| **Administracao de coleta** (`/admin/coleta`) | Acompanhar e disparar jobs internos. | Exclusiva do UID administrador. Resumo no topo e abas Visao geral / Moderacao / Mensagens / Erros / Coleta / Ferramentas; na Coleta, grupos Precos e Steam (precos, metadados, descoberta, ranking) / Detalhes e Conquistas / Instant Gaming, cada uma com seus cards de status e sua propria fila; permite disparar coleta manual em segundo plano, mas nao substitui o scheduler. |

**Card do carrossel de monitorados** (12/09/2026): `.monitor-card` tem `flex: 0 0 210px`, mas sem `min-width: 0` o `flex-basis` nao era respeitado — flex item com `overflow: visible` ganha `min-width: auto`, e o min-content daqui e o titulo INTEIRO porque `.monitor-title` usa `white-space: nowrap`. Resultado no carrossel da Home: "Dying Light 2 Stay Human - Reloaded Edition" esticava o card pra 308px enquanto "7 Days to Die" ficava com 210px e, como `.monitor-cover` e 16/9, capa mais larga virava capa mais alta. O `.deal-card` nao tem o problema porque tem `overflow: hidden` (que tambem zera o minimo automatico); aqui o `overflow: hidden` nao pode existir por causa do popover de meta, entao a trava e o `min-width: 0`. A pagina `/monitorados` nunca sofreu disso: usa grid com `minmax(260px, 1fr)`, onde `flex-basis` e ignorado e o minimo automatico nao se aplica.

### Estados de erro e 404 (10/08/2026)

- `app-load-error` (`components/load-error/`): componente reutilizavel de erro de carregamento (`message` + evento `retry`), reaproveita o estilo global `.empty-state` com um botao "Tentar novamente". Usado em Catalogo, Home (bloco de destaques), Gratuitos, Mais Vendidos e Busca — as 5 paginas que carregam a lista principal via uma chamada HTTP unica. Antes, o `error:` do `.subscribe()` so desligava o loading sem mostrar nada, deixando a tela vazia sem explicacao quando a API falhava.
- Rota coringa (`**`) renderiza `pages/not-found/` (404 com link pra Home) em vez de redirecionar silenciosamente pra `/`. A rota `:handle` (perfil publico) continua casando primeiro com qualquer path de 1 segmento — o 404 real só é alcançado por paths com mais de 1 segmento que não bateram em nenhuma rota anterior.

- **`ngOnDestroy` sempre com `?.unsubscribe()` (19/09/2026)**: o Angular pode destruir um componente antes do `ngOnInit` rodar (sair da pagina logo depois de entrar, redirecionamento no meio da abertura — ex.: a trava de recuperacao de senha). Inscricao criada no `ngOnInit` ainda e `undefined` nesse caso, e `this.sub.unsubscribe()` quebrava com "Cannot read properties of undefined (reading 'unsubscribe')" (pego pela aba Erros do admin em /monitorados). Corrigido em Jogos Monitorados, card de jogo e topbar.

### Componentes globais

- **Movimento (26/09/2026):** base pra todas as animacoes do site, em `styles.scss`.
  - **Tres duracoes** (`--dur-rapido` 150ms, `--dur-medio` 200ms, `--dur-lento` 300ms) e duas curvas (`--curva-entrada` desacelera, `--curva-saida` acelera), no lugar das 11 duracoes soltas que existiam. Hover/foco/cor usa rapido; algo que entra ou sai da tela usa medio; deslocamento maior usa lento. **Transicao nova usa os tokens, nunca numero solto.** Ficam de fora de proposito so o movimento do banner da Home e a barra de progresso do admin (0.6s).
  - **Menos movimento (`prefers-reduced-motion`, 28/09/2026), pela boa pratica de acessibilidade** (no Windows: "Efeitos de animacao" desligado). Historico: de 26/09 ate aqui a regra zerava toda animacao de keyframe, e o site parecia morto (spinner parado); em 26/09 o dono pediu pra ignorar a opcao, e em 28/09 voltou atras e pediu as boas praticas. Regra atual, pensada pra quem tem enjoo com coisa se **deslocando** na tela:
    - **Continua igual:** spinners, brilho do skeleton, barra de progresso do banner, piscadas de cor (linhas da tabela de precos, card do admin, item da sidebar), brilho de meta atingida, fundo escurecido.
    - **Vira so fade, sem deslocamento e sem atraso em fila:** avisos, menus, conteudo de aba, cascata dos blocos do perfil, cards do carrossel, loja nova na tabela, texto "Meta atingida!".
    - **Nao acontece:** balanco do login, "pop" do botao de monitorar, pulso em escala (botao salvando, ponto do admin), icone da sidebar pulando, preco do topo crescendo, barra de meta enchendo (aparece cheia).
    - **JS** (`services/movimento.ts`, `prefereMenosMovimento()`): autoplay do banner nao liga, a contagem dos numeros do perfil mostra o valor direto, a seta do carrossel pula em vez de deslizar e `scrollIntoView` usa `comportamentoDeRolagem()`.
    - **Como fazer em animacao nova:** num componente, `@media (prefers-reduced-motion: reduce)` aninhado logo ao lado do `animation`, trocando o nome por um dos keyframes globais `menos-movimento-entrar` / `menos-movimento-sair` / `menos-movimento-parado` (este "nao faz nada" mas dura o mesmo, entao o `animationend` continua chegando: o login depende disso pra tirar a classe `tremer`). **Armadilha:** o Angular renomeia os keyframes de componente (escopo), mas NAO renomeia nada dentro de `@media`: redefinir o keyframe do componente ali, ou citar um nome local dentro do @media, simplesmente nao pega. Por isso `meta-brilho` mora no `styles.scss` (o @media do `.reached` cita esse nome). **Pra testar:** DevTools > Rendering > "Emulate CSS media feature prefers-reduced-motion".
  - **`shimmer` (brilho do skeleton) e global;** estava copiado em 7 paginas. Componente so usa `animation: shimmer ...`.
  - **Capa com fade ao carregar** (diretiva `FadeImagem`, `appFadeImagem` na `<img>`): so esconde imagem que ainda nao carregou e so no navegador, entao o HTML do SSR e a capa em cache nunca somem. Aplicada nas capas de `game-card`, `deals-carousel`, `monitored-game-card` e Gratuitos. Erro de carregamento tambem revela (senao capa quebrada ficaria invisivel).
- **Avisos (toast, 26/09/2026):** `AvisosService` (`sucesso`/`info`/`erro`) + `<app-avisos>` no `app.html`, fora do `router-outlet` (aviso dado antes de navegar segue visivel). No maximo 3 na tela, texto repetido substitui em vez de empilhar, erro fica 6s e o resto 3,5s, `aria-live`. So no navegador. Em desenvolvimento da pra testar pelo console: `avisos.sucesso('teste')`. Template com `*ngFor` e nao `@for` de proposito: o site nao usa o controle de fluxo novo, e so este componente puxaria ~6 kB pro pacote inicial (que chegou a estourar o budget de 850 kB).
- **Idioma dos numeros e datas (26/09/2026):** `LOCALE_ID` e `pt-BR` com `registerLocaleData` no `app-module.ts` (vale no SSR, que importa o mesmo modulo). Antes o Angular usava en-US: a pagina do jogo mostrava "Baseado em 856,041 avaliacoes" e nota "4.5", e o admin "4,997 jogos". Precos nunca dependeram disso (`toLocaleString('pt-BR')` na mao). **Budget do pacote inicial ficou apertado**: 848,9 de 850 kB (os dados do idioma pesam ~1,7 kB); o aviso subiu pra 880 kB (erro continua em 950) com o aval do dono, porque o crescimento e de recurso de verdade; assim ele volta a servir de sinal pra crescimento inesperado.
- **Inscricao que pode entregar valor no meio de uma renderizacao usa `markForCheck()`, nao `detectChanges()`** (26/09/2026). Caso real: a Home se inscreve em `favoritesService.list$` (BehaviorSubject) e, logado com monitorados ja carregados, recebia a lista durante a renderizacao; o `detectChanges()` ali era reentrante e dava NG0100 ("0" -> "1" em `favoritesDeals.length`) no dev. Sem zone.js, `markForCheck()` agenda e o Angular refaz a tela marcada antes de conferir, no mesmo ciclo. `detectChanges()` continua certo em retorno de HTTP e timer, que nunca chegam no meio de uma renderizacao.
- **Sidebar:** navegacao principal. O item de monitoramento deve se chamar **Jogos Monitorados** e usar o icone correspondente, nunca o de favoritos pessoais.
- **Topbar:** busca global, notificacoes e menu da conta. O botao de tema (sol/lua) saiu com o tema claro (16/10/2026); o lugar fica pro seletor de pais/idioma/moeda da internacionalizacao. Ao clicar em Perfil, deve resolver o handle do usuario e navegar diretamente para `/:handle`, nunca permanecer em `/perfil`.
- **Notificacoes:** sino da topbar; lista quedas de preco de Jogos Monitorados, permite marcar como lida ou remover e mostra badge de nao lidas.
- **Preco riscado (18/09/2026):** o preco "de" so aparece riscado quando e maior que o atual — no card do carrossel (`temPrecoAnterior`), no preco do topo da pagina do jogo (`precoAnteriorDaMelhor`) e na coluna "Preco regular" da tabela de lojas (sem desconto, o valor aparece sem risco). Antes, lancamento sem desconto mostrava "R$ 299,00 ~~R$ 299,00~~".
- **Card de jogo:** exibe capa, desconto, preco, loja e plataforma quando conhecidos. O icone de acao nele monitora preco, nao adiciona aos favoritos pessoais.
- **Feedback de monitorar (26/09/2026):** o botao do card pulsa enquanto o servidor nao responde (`salvando`), da um "pop" ao confirmar e fica com fundo na cor da marca quando o jogo esta monitorado (antes o estado ativo era igual ao hover de um jogo nao monitorado). O aviso diz o que muda pra pessoa, nao so "salvo": texto em `mensagemMeta` (`services/mensagem-monitoramento.ts`), um lugar so pra card, pagina do jogo e card de Monitorados. Jogo **novo** nos monitorados faz o item "Jogos Monitorados" da sidebar acender (`FavoritesService.adicionado$`, que nao dispara ao carregar a lista nem ao so editar meta). Os erros de monitorar viraram aviso de erro: antes eram um `<p>` solto (no topo da pagina do jogo, sem estilo; dentro do card, empurrando o layout).
- **"Atualizar preços" (26/09/2026):** o ↻ gira (tambem no desktop, onde normalmente fica escondido) ate os precos NOVOS estarem na tela. Antes "Ofertas atualizadas" aparecia quando o backend respondia, com a tabela ainda antiga, e nunca sumia. Agora `compararOfertas` (`pages/game-detail/comparar-ofertas.ts`) compara antes e depois por loja: linha que baixou pisca verde, que subiu pisca vermelho, loja nova entra com fade, o preco do topo pulsa se o menor preco baixou, e um aviso resume ("2 lojas baixaram" ou "Nenhuma loja mudou de preço", pra pessoa saber que o botao funcionou). 429 nao gera aviso: o proprio botao ja mostra a contagem regressiva.
- **Menus do topo e abas (26/09/2026):**
  - **Menus** (sugestoes da busca, notificacoes, conta) entram e saem animados com o `animate.enter` / `animate.leave` nativo do Angular (classes globais `menu-entrar` / `menu-sair`, com `translate`/`scale` separados pra nao desfazer transform de posicionamento). **Armadilha:** o Angular so insere/remove elemento com `animate.*` no ciclo completo da aplicacao. Mudanca feita fora de um evento de template com `detectChanges()` local nao dispara esse ciclo: o menu de sugestoes nao aparecia depois da resposta da busca ate a proxima tecla. Por isso o topbar usa `markForCheck()` na resposta da busca e na troca de rota. **Elemento com `animate.*` que muda fora de um evento de template precisa de `markForCheck()`.**
  - **Abas** (pagina do jogo, perfil, admin): diretiva `AbasDeslizantes` (`appAbasDeslizantes` no container) desenha um indicador unico que desliza ate a aba ativa, no lugar do sublinhado que pulava. Observa a classe `active` dos filhos, entao a pagina nao precisa mudar nada alem do atributo; aparencia por variavel CSS (`--aba-indicador-altura/recuo/raio/brilho`). Nao usa `requestAnimationFrame` (nao dispara com a aba do navegador em segundo plano; a 1a versao ficava parada) e nao toca API de navegador no `ngOnDestroy` do SSR (a 1a versao chamava `cancelAnimationFrame` e o servidor lancava ReferenceError).
  - **Conteudo da aba** entra com fade pela diretiva `EntradaAnimada` (`[appEntradaAnimada]`), e **nao** pelo `animate.enter`: pela armadilha acima, conteudo criado por `detectChanges()` depois de carregar dados ficaria fora da tela. So anima depois da primeira renderizacao no navegador (`animarTrocaDeAba`, ligado por `afterNextRender`): sem isso o conteudo que veio pronto do SSR sumia e reaparecia a cada carregamento.

- **Entrada de conteudo novo (26/09/2026):** `PrimeiraPintura` (`services/primeira-pintura.ts`, criado pelo App) diz se a primeira tela da visita ja foi pintada. **Animacao de entrada so roda em conteudo que nasce depois disso**: o que veio pronto do SSR ja esta na tela, e esconder pra animar seria uma piscada. Usam essa regra:
  - `ContarNumero` (`[appContarNumero]="valor"`, com `sufixo` opcional): numero conta de 0 ate o valor em 0,9s. O elemento fica vazio no template (a diretiva escreve o texto, em pt-BR; null vira "--"). Nao conta no SSR, com menos movimento pedido no sistema nem com a aba em segundo plano. Usado na faixa de estatisticas do perfil publico.
  - `EntradaCascata` (`[appEntradaCascata]="condicao"` + `[style.--i]` em cada filho): filhos entram um depois do outro (50ms entre eles, limitado a 8). CSS global `.cascata-entrar > *`; a classe sai sozinha em 1s, pra bloco adicionado depois nao entrar atrasado. Usado nos blocos do perfil (`animarTrocaDeAba`: entra ao trocar de aba ou chegar por navegacao interna, nunca no carregamento via SSR).
- **Login (26/09/2026):** link "← Voltar ao site" (a tela nao tem topbar, e sem ele so dava pra sair pelo voltar do navegador); fundo do modo ativo desliza entre Entrar e Criar conta; olho pra mostrar/esconder a senha; placeholder da senha virou texto ("Sua senha" / "Minimo de 6 caracteres") em vez de "••••••••", que parecia campo ja preenchido; enviar mostra um giro ao lado do texto em vez de trocar por "Aguarde..."; erro balanca o cartao (`falhar()` em `login.ts`, que tambem preenche a mensagem; a classe `tremer` sai no `animationend` pra poder repetir).
- **Notificacoes em tablet (26/09/2026):** ate 900px o painel e `position: fixed` e ocupava a largura toda (~740px em 768). Agora limita a ~380px encostado a direita (`left: max(12px, calc(100vw - 392px))`, celular continua com 12px de margem) e ganha fundo escurecido (`.notifications-fundo`, fecha no clique). O fundo fica dentro do `.notifications-menu`, entao o "clique fora" do document nao o ve: fecha pelo proprio `(click)`.

### Dominio proprio: ofertagames.com (17/10/2026)

Comprado na Hostinger pra o Google parar de mostrar "Vercel" como nome do site (o dominio era `*.vercel.app`; os sinais na pagina, de 05/10/2026, nao bastaram).

- **DNS (Hostinger, nameservers padrao dela), como ficou em 17/10/2026:** A `@` -> `216.198.79.1` e `64.29.17.1`; CNAME `www` -> `28795d11876aeefe.vercel-dns-017.com` (valores recomendados pela Vercel). Na Vercel o projeto tinha `ofertagames.com` e `www.ofertagames.com` (este redirecionava 308 pro sem www). **Substituido no corte de 10/11/2026** (ver "Migracao do front"): A `@` e A `www` passaram a apontar para `163.176.220.243`, a VM. O `www` continua 301 para o dominio sem www, agora pelo Caddy.
- **`security.allowedHosts`** (`angular.json`) precisou do dominio novo: sem ele o SSR responde 400 ("Header host ... is not allowed").
- **Endereco oficial no codigo:** `SITE_URL` (`services/seo.ts`: canonical, hreflang, og), `index.html` (og/twitter), `robots.txt`, e-mails do Supabase (`supabase/email-templates/gerar.mjs`; colar de novo no painel) e monitoramento. No backend, o sitemap usa `FRONTEND_URL` do `.env` da VM.
- **301 de `ofertagames.vercel.app`** (`frontend/vercel.json`, `redirects` com `has: host`), pagina por pagina e com a query. Exceto `google*.html`: e o arquivo que mantem a propriedade antiga verificada no Search Console (a tag do `<head>` deixa de ser lida com o redirect), exigencia da ferramenta "Mudanca de endereco". Previews (`*-git-*.vercel.app`) nao sao afetados. **Deixou de valer em 10/11/2026:** a Vercel pausou o projeto e `https://ofertagames.vercel.app` responde 402, sem 301. Producao e so `https://ofertagames.com` na VM.
- **Ordem que evita quebra:** (1) VM: `CORS_ALLOWED_ORIGINS` com o dominio novo (mantendo o antigo) e `FRONTEND_URL` novo, backend recriado; (2) Supabase Auth: Site URL e Redirect URLs com o dominio novo; (3) so entao o codigo com o 301. Sem (1) o navegador no dominio novo recebe 403 da API.
- **Sessao:** o login fica no `localStorage`, que e por dominio: quem estava logado no endereco antigo entra de novo uma vez.
- **OpenXBL:** o endereco de retorno do "Conectar Xbox" e cadastrado no painel deles; ate ser trocado, o antigo chega no mesmo lugar pelo 301.
- **API em `api.ofertagames.com`** (17/10/2026): registro A `api` -> `163.176.220.243` na Hostinger; o `Caddyfile` atende o endereco novo e o antigo `api.163.176.220.243.sslip.io` (fixos no arquivo; `API_DOMAIN` do `.env` deixou de ser lido), com certificado Let's Encrypt automatico. `PUBLIC_BACKEND_URL` (retorno do login da Steam e indice do sitemap) e `URL_API` do frontend, CSP, rewrites do sitemap, workflows e `scripts/deploy-oracle.ps1` usam o novo. **Pendente:** tirar o `sslip.io` do `Caddyfile` algumas semanas depois, quando nao houver mais aba aberta de antes da troca.

### Migracao do front da Vercel pra VM Oracle (10/11/2026)

**Por que:** em 10/11/2026 a Vercel pausou o time inteiro ("Deployments Paused", ate 10/12) por estourar o limite do plano Hobby: Fast Origin Transfer 22,95 GB/10 GB, Fluid Active CPU 11h51/4h, CDN Requests 706K/1M, Function Invocations 590K/1M (30 dias). Causa provavel: o crawl do Google nas ~149 mil paginas SSR (pt + en) depois do reenvio do sitemap. `ofertagames.com` respondia `402 DEPLOYMENT_DISABLED`; a API na VM seguiu de pe. Alternativa descartada por custo: Pro (US$ 20/mes).

**Como ficou (a VM tem 1 vCPU, 3,9 GB, ARM; load medio ~0,05 antes da migracao):**
- **Container `frontend`** (`compose.yml`): `node:24-alpine` rodando o build pronto (`node server/server.mjs`) de `/opt/oferta-games/frontend-dist/current`. Sem imagem propria e sem `env_file` (o `.env` tem chaves de banco; ele so recebe `SSR_API_TOKEN`, o mesmo valor do backend, e `PORT`). `mem_limit` 640m, heap do Node 384 MB, `healthcheck` em `/healthz` (so o Node responde, nao depende da API). Sem `ports:`: so o Caddy chega nele, por isso o `trustProxyHeaders` do `server.ts` e seguro.
- **Build no CI, nao na VM** (`deploy-oracle.yml`, depois do deploy do backend): `npm ci && npm run build`, apaga `index.csr.html`, gera `.gz` de JS/CSS/SVG/JSON/TXT, manda `browser/` + `server/` por ssh pra `frontend-dist/releases/<sha>/` e roda `deploy/oracle/deploy-frontend.sh <sha>`. O script copia os estaticos pra `frontend-dist/site/` (**acumula todos os deploys**: aba aberta durante um deploy ainda acha seus chunks), aponta `current`, recria so o container, espera `healthy` (60 s) e, se nao ficar, **volta pro release anterior** e falha. Guarda 3 releases e nunca poda o que esta em uso. Verificacao final do workflow: `GET /mais-vendidos` precisa ter `ng-server-context` (so existe em HTML renderizado de verdade).
- **Caddy** (`Caddyfile`): bloco `ofertagames.com, beta.ofertagames.com` e `www` -> 301 pro dominio sem www. Estaticos direto do disco (`file_server` com `precompressed gzip`; arquivo com hash e `/media/*` = `immutable` 1 ano, o resto revalida; arquivo inexistente = 404 sem acordar o Node); `/sitemap*.xml` -> backend (snippet `(backend)`, o mesmo da API); `/u/script.js` e `/u/api/send` -> Umami (so essas duas rotas; `CLIENT_IP_HEADER` do Umami agora e `x-forwarded-for`); lixo de scanner (`*.php`, `/wp-*`, `/.env`, `/.git`...) = 404 direto; o resto -> `frontend:4000` com `lb_try_duration 25s` (segura a requisicao enquanto o container reinicia no deploy). O que o `vercel.json` fazia (headers de cache, rewrites, 301 do `*.vercel.app`) esta aqui; o 301 do `vercel.app` nao tem equivalente (esse dominio e da Vercel).
- **`api.ofertagames.com` dentro do compose:** o Caddy tem esse nome como alias da rede, entao o SSR chama a API pela rede interna (certificado confere, nada sai pra internet e volta; a Oracle nao garante que a VM alcance o proprio IP publico).
- **Cache do HTML no Node** (`app/configuracao/cache-html-ssr.ts`, ligado no `server.ts`): faz o papel da CDN da Vercel seguindo o `Cache-Control` que cada rota ja declarava (`app.routes.server.ts`: `s-maxage` + `stale-while-revalidate`). Fresco = devolve a copia; velho dentro do SWR = devolve a copia e renova em segundo plano; pedidos simultaneos da mesma pagina dividem UMA renderizacao; so guarda 200 com `s-maxage`, sem `private`/`no-store`/`set-cookie` (erro de API sai 503 e nunca e guardado; renovacao que vira erro derruba a copia); 128 MB, descarta a menos usada. Cabecalho `X-Cache: HIT|STALE|MISS`. Chave = URL (host recusado da 400, que nao e guardado). Medido local: pagina de jogo 800 ms (MISS) -> 3 ms (HIT); rajada de 20 pedidos da mesma pagina vira 1 renderizacao. O cache zera a cada deploy do front (reinicia o container).
- **Estaticos do Node (`express.static`)** ficaram so como rede de seguranca: 1 ano so com hash (antes era 1 ano pra tudo, o que prenderia `robots.txt` no navegador).
- **Removido do front:** os scripts `/_vercel/insights` e `/_vercel/speed-insights` (`index.html`, `public/analytics-init.js`, `vitals.vercel-insights.com` da CSP): fora da Vercel 404 e cada visita faria o Node renderizar uma pagina de erro. **Perde-se o Vercel Web Analytics/Speed Insights**; as visitas seguem no Umami (aba "Acessos").
- **Testes:** `cache-html-ssr.spec.ts` (13 casos, relogio falso); `teste-deploy.sh` ganhou 3 cenarios do `deploy-frontend.sh` (publica+poda+acumula estaticos, rollback quando nao fica saudavel, release incompleto) e roda na CI; Caddyfile validado com `caddy validate` e roteamento testado num Caddy descartavel (paginas, slug com `.js`, estaticos, 404, sitemaps, Umami, scanners).

**Corte (feito em 10/11/2026):** registro A `beta` -> VM para testar; push (CI -> deploy criou o container e o Caddy emitiu o certificado do `beta`); depois, na Hostinger, apagados os A `@` da Vercel (`216.198.79.1` e `64.29.17.1`) e o CNAME `www`, e criados A `@` e A `www` -> `163.176.220.243` (TTL 300). Os servidores de nomes da Hostinger (`horizon`/`orbit.dns-parking.com`) passaram a responder so a VM na hora; resolvers publicos demoram ate o TTL antigo (4 h). **Pegadinha:** o Caddy tinha tentado o certificado de `ofertagames.com` enquanto o DNS estava sendo trocado (NXDOMAIN) e o validador do Let's Encrypt ficou com o IP antigo da Vercel em cache: o `www` saiu na hora e o dominio principal levou ~10 min (o Caddy repete sozinho, com intervalo crescente). Numa proxima troca de DNS, apagar os registros antigos e criar os novos de uma vez, sem deixar o nome sem resposta. Limpeza feita em 23/11/2026: `beta` saiu do Caddyfile e do `allowedHosts`, e a verificacao final do workflow passou a usar `https://ofertagames.com`. Pendente: apagar `frontend/vercel.json` e `frontend/api/index.mjs` (o projeto da Vercel ainda esta ligado ao GitHub e gera previews dos PRs do Dependabot; desconectar o repositorio la), tirar `ofertagames.vercel.app` do `allowedHosts`, rever `CORS_ALLOWED_ORIGINS` na VM (cita `ofertagames.vercel.app`), apagar o registro A `beta` na Hostinger, criar swap na VM e conferir o Search Console (o Google viu 402 durante a pausa).
- **431 com cookies grandes (23/11/2026):** o Node limita o cabecalho a 16 KB e acima disso responde 431 (medido: 20 KB de cookies = 431, com `--max-http-header-size=65536` = 200 ate 50 KB). No dia do corte o site abria na janela anonima e nao na normal. O `compose.yml` passou a dar 64 KB ao container `frontend` (o Caddy aceita ate 1 MB). Tambem no corte: resolvers de DNS e o cache do Chrome seguraram o IP antigo da Vercel por ate o TTL de 4 h.
- **Riscos conhecidos:** 1 vCPU dividido entre API, Postgres, Umami e SSR (cache e `mem_limit` mitigam; **sem swap na VM**, vale criar); sem CDN, o trafego de estaticos sai direto da VM (Cloudflare gratuito na frente seria o proximo passo, exige trocar nameservers); rajada de URLs com query aleatoria ainda renderiza (limitar por IP no Caddy se virar problema).

### Cloudflare na frente do site (07/12/2026)

- **Por que:** o tempo medio por visita no admin caiu pra ~3s. Nao era o site: dois robos que rodam JS inflavam o Umami com visitas de 1 pagina (o Umami conta 0s pra elas). Um "chines" (zh-CN, tela 1600x1600, Windows 10/Chrome, sem cidade; ~30-48 visitas/dia desde ~30/11) e o coletor de 22/11 de volta mais fraco (en-US, 1920x1080, Linux, IPs residenciais de varios paises; ~10-26/dia). Ambos abrem /jogo e /en/jogo aleatorios e nunca clicam. Gente de verdade (pt-BR) nos 7 dias ate 07/12: 39 visitas, media 2min25s, rejeicao 31%. O dono escolheu o Cloudflare gratuito pela saude futura do site.
- **Cloudflare (plano Free, nada pago):** zona `ofertagames.com` na conta do dono; nameservers `haley.ns.cloudflare.com` e `shane.ns.cloudflare.com` no lugar de `horizon`/`orbit.dns-parking.com` da Hostinger (o dominio continua registrado na Hostinger). Registros copiados iguais: A `@`, `www`, `api`, `stats` -> `163.176.220.243` (proxy laranja), TXT `_dmarc`, `google-site-verification` e SPF (so DNS). SSL/TLS **Full (strict)** (o Caddy segue com os certificados do Let's Encrypt; renovacao pelo desafio HTTP passa pelo Cloudflare). "Bot Preference Sync" desligado (mexeria no nosso robots.txt). DNSSEC estava desligado na Hostinger.
- **IP real (`Caddyfile`, bloco global no topo):** `trusted_proxies` so com as faixas oficiais do Cloudflare e `client_ip_headers CF-Connecting-IP`; todo `reverse_proxy` manda `X-Forwarded-For {client_ip}` (um IP so). Sem isso o `FiltroLimiteRequisicoes` (le a ULTIMA entrada do X-Forwarded-For) veria todo mundo com poucos IPs do Cloudflare e devolveria 429 pra gente de verdade, e o Umami mostraria o pais do Cloudflare. Quem vai direto no IP da VM continua com o IP da conexao (cabecalho forjado e ignorado). Faixas conferidas em 07/12/2026 em `cloudflare.com/ips-v4` e `ips-v6`: se mudarem, atualizar.
- **Sem Bot Fight Mode:** no plano Free ele nao aceita excecao e desafiaria o monitoramento e a checagem do deploy (curl do GitHub Actions). No lugar: regra WAF gratuita de desafio (so pra quem nao e bot verificado, entao o Googlebot passa) e uma regra de limite por IP.
- **Cache:** o Free nao guarda HTML; so os estaticos. Deploy blue/green e SSR nao mudam. Limite de envio do Free e 100 MB (o backend aceita arquivo de ate 50 MB).

### Log de acesso do Caddy (24/11/2026)

- **Por que:** o Umami so conta quem executa JavaScript. Em 22/11 comecou um coletor (~900 paginas/dia; en-US, tela 1920x1080, 1 pagina por sessao, 102 paises, navegadores em rodizio, ~2 mil paginas de jogo quase sem repetir; nenhum clique em "Foi para a loja") que so apareceu porque roda JS; um robo que so baixa HTML era invisivel. A VM seguia tranquila (load < 1). Bloquear por IP nao serve (proxies residenciais); filtrar no Umami por tela/idioma esconderia gente de verdade. Se o volume crescer, o remedio e Cloudflare gratuito na frente (exige trocar nameservers).
- **O que grava:** um arquivo por site em `/var/log/caddy/` (volume `caddy_logs`): `acesso-site.log` (`ofertagames.com`) e `acesso-api.log` (API; chamadas de IPs privados, ou seja, o SSR, ficam de fora com `log_skip`). JSON, uma linha por requisicao, com IP, caminho, status, user-agent, duracao e tamanho. **Nunca grava:** `Cookie`, `Authorization`, `X-SSR-Token`, `X-Sync-Key`, cabecalhos de resposta, nem a query string (vira `?[removido]`, tambem no `Referer`; o retorno do login da Steam e links com token passam por ela). Testado num Caddy descartavel com segredos falsos: 0 vazados.
- **Retencao:** o Caddy gira o arquivo a cada 24h (`roll_interval`, testado no 2.11.4) ou aos 20 MB, compacta os antigos e apaga os girados ha mais de 30 dias (`roll_keep 60`, `roll_keep_for 720h`). O `roll_interval` e essencial: o `roll_keep_for` so apaga arquivo ja girado, e so por tamanho um site pequeno guardaria IP por meses no arquivo atual. A politica de privacidade promete "cerca de 30 dias"; mudou o numero aqui, mudar la.
- **Politica de privacidade atualizada no mesmo dia** (`pages/legal/legal.html`, `REVISAO_TEXTOS_LEGAIS` 2026-11-24): ainda citava Vercel Web Analytics/Speed Insights e a Vercel como hospedagem (removidos na migracao de 10/11 sem atualizar o texto). Agora cita o Umami no nosso servidor (sem cookie, sem guardar IP; guarda pais, regiao, cidade, tela, idioma, navegador e cliques), a Oracle como servidor do site e a retencao de ~30 dias dos registros de acesso.
- **Ler:** `docker exec oferta-games-caddy cat /var/log/caddy/acesso-site.log` na VM.

### Vazamento de memoria no SSR (25/11/2026)

- **Sintoma:** o container `frontend` caia a cada 2-3h com `FATAL ERROR: Reached heap limit ... JavaScript heap out of memory` (~376 de 384 MB; 5 reinicios em 25/11). O Docker subia de novo e o Caddy segurava as requisicoes, entao o site quase sempre respondia, mas o cache de HTML se perdia a cada queda.
- **Causa:** o cliente do Supabase (`services/supabase.ts`) e um so pro processo inteiro, e o `AuthService`, recriado a cada pagina renderizada, registrava nele um `onAuthStateChange` que nunca saia. O ouvinte segurava o servico, o roteador, o injetor e o app inteiro de cada requisicao (~140 KB por pagina). Na Vercel nao aparecia porque as funcoes eram recicladas o tempo todo.
- **Correcao:** o ouvinte so e registrado no navegador (`isPlatformBrowser`). No servidor nao existe sessao, entao nao havia o que ouvir. Teste em `services/auth-ssr.spec.ts`.
- **Medido (build de producao, heap de 384 MB, GC forcado):** antes, o heap ia a 354 MB com 2.400 paginas de jogo; depois, fica entre 21 e 30 MB ao longo de ~5.700 requisicoes (o cache de HTML para no teto de 128 MB, fora do heap).
- **Regra:** nada criado por requisicao pode se inscrever em objeto que vive no modulo (cliente Supabase, `process`, singletons) sem cancelar a inscricao; no SSR, o melhor e nem inscrever. Como achar de novo: duas fotos do heap com carga entre elas (objetos `_Request` crescendo um por pagina) e seguir quem segura um deles ate a raiz.
- **Robos bloqueados no `robots.txt` (26/11/2026):** primeira leitura do log mostrou o `ElevenlabsCrawler` (coleta pra IA da ElevenLabs) com ~13 mil paginas de jogo diferentes em ~2 dias (43% das requisicoes das ultimas 24h), de 344 IPs. Bloqueados ele, o `SemrushBot` e o `PetalBot`: copiam o site e nao trazem visitante. Google, Bing, Yandex e os de busca de IA seguem liberados. `robots.txt` e um pedido: conferir no log se obedeceram (o doc da ElevenLabs fala em ~24h); se nao, bloquear por user-agent no Caddy.
- **PetalBot recusado no Caddy (28/11/2026):** ignorou o `robots.txt` (~1 mil paginas/24h sem reler o arquivo); `ElevenlabsCrawler` e `SemrushBot` pararam em menos de 1h. O snippet `(bloquear_robos)` responde 403 por user-agent no site e na API, com `/robots.txt` liberado. **Tem que ser `handle`, nao `respond` solto:** o Caddy roda os `handle` antes, e com `respond` o bloqueio so valia na API (pego no teste, com um Caddy 2.11.4 descartavel e servicos falsos, 15 casos).
- **`meta-externalagent` no `robots.txt` (01/12/2026):** o robo da Meta fazia ~42 mil paginas de jogo por dia (70% das 61 mil requisicoes, ~1.780 por hora o dia todo, 100 IPs, metade em `/en`), com a VM em carga ~0,95. Entrou no mesmo grupo do ElevenLabs/Semrush/PetalBot; o `facebookexternalhit` (previa de link) segue liberado. **Parou em 02/12 (~09h).** No lugar entrou o `meta-webindexer` (~34 mil paginas/dia), indexador da busca do Meta AI, que pode citar e linkar o site: ficou liberado; medir visitas vindas do `meta.ai` e decidir. **Decidido (04/12/2026): bloqueado** no mesmo grupo do `robots.txt`, por decisao do dono. O `meta-webindexer` leu ~35 mil paginas em 02-03/12, parou em 03/12 22:45 UTC, e o log do Caddy nao mostrou nenhuma visita com referer `meta.ai`, Facebook ou Instagram ate 04/12.
- **Ler o log:** o `zcat -f` da imagem do Caddy nao abre o `.log` atual (nao compactado) e some com ele se o stderr for ignorado. Usar `for f in /var/log/caddy/acesso-site*; do case $f in *.gz) zcat $f;; *) cat $f;; esac; done`.

### Estatisticas de acesso: Umami (20/10/2026)

- **O que e:** Umami 3.4.0 (codigo aberto, sem cookie, sem banner de LGPD) no container `oferta-games-umami` da VM, servico `umami` do `deploy/oracle/compose.yml`. Painel completo em `https://stats.ofertagames.com` (registro A `stats` na Hostinger, bloco proprio no `Caddyfile`). Login `admin` com senha trocada pelo dono (a de fabrica e `umami`; nunca deixar a padrao com o painel publico).
- **Banco:** database `umami` dentro do `catalogo-db`, com role propria `umami` (criada a mao em 20/10/2026: `CREATE ROLE umami LOGIN PASSWORD ...; CREATE DATABASE umami OWNER umami`). Nao toca nas tabelas do catalogo. Entra no backup do catalogo? Nao: o `backup.sh` faz dump so do database `catalogo`; perder o `umami` perde so historico de visitas.
- **Contagem:** `<script defer src="/u/script.js" data-website-id=... data-domains="ofertagames.com">` no `index.html`. A Vercel repassa `/u/script.js` e `/u/api/send` pro `stats.ofertagames.com` (`vercel.json`): mesmo dominio, entao passa pela CSP `'self'` sem mudanca e escapa da maioria dos bloqueadores. `data-domains` faz localhost e previas nao contarem. Troca de rota do Angular e contada sozinha (History API), inclusive `/en`.
- **IP/pais:** **desde 10/11/2026 (migracao do front pra VM) o Caddy atende o dominio e repassa `/u/*` direto pro Umami**; o IP do visitante vem em `x-forwarded-for` (`CLIENT_IP_HEADER` no compose). Ate o corte do DNS (ver "Migracao do front pra VM") quem repassa e a Vercel e o IP vinha em `x-vercel-forwarded-for`. Se o pais aparecer errado/vazio pra visitas reais, o plano B e carregar o script direto de `stats.ofertagames.com` (exige liberar o dominio em `script-src`/`connect-src` no `server.ts`).
- **Cliques registrados** (`services/estatisticas.ts`, funcoes soltas sem DI): `foi-para-loja` (botao "Ver oferta" e linhas da tabela de ofertas da pagina do jogo, com a loja) e `monitorou-jogo` (`FavoritesService.add` quando o jogo e novo nos monitorados). Sem script carregado vira no-op.
- **Aba "Acessos" do admin** (`pages/admin-coleta/acessos/`): `GET /api/admin/acessos?periodo=hoje|7d|30d` (`acessos.ControladorAcessos`). O backend le a API do Umami pela rede interna (`UMAMI_URL=http://umami:3000`) com o usuario so-leitura `painel-admin` (role `view-only`, no time "Oferta Games" que e dono do site; nao consegue apagar nada). Totais com variacao contra o periodo anterior, tops de paginas, paises, origem, aparelho, navegador, sistema e cliques; cache de 5 min por periodo. "Hoje" comeca a meia-noite de Brasilia. 204 = variaveis `UMAMI_*` vazias (aba avisa), 503 = Umami fora (aba avisa, resto do painel normal).
- **So HTTP/1.1 (20/10/2026):** o `ClienteUmami` usa `ConfiguracaoHttp.factoryHttp11`. O cliente HTTP do Java, em http:// sem TLS, manda `Upgrade: h2c` tentando HTTP/2, e o Umami (Node) fecha a conexao sem responder (`header parser received no bytes`): a aba Acessos dava 503 em producao. Reproduzido com curl (`Upgrade: h2c` = resposta vazia, exit 52; sem ele = 401 normal). Teste `falaHttp11SemPedirUpgradeParaH2c` cobre. Vale pra qualquer servico interno em http:// que o backend passe a chamar.
- **Nao mexer no usuario `painel-admin` dentro do painel do Umami** (21/10/2026): a senha dele e a `UMAMI_SENHA` do `.env` (o backend a le so no start). Quando ela divergiu, a aba Acessos passou a dar 503 e o log do backend mostrou `Umami recusou o login (HTTP 401)`. Conserto sem reiniciar o backend: regravar o hash bcrypt da senha do `.env` em `"user".password` do banco `umami` (python3 `bcrypt.hashpw` na VM, `UPDATE` so onde `username = 'painel-admin'`), sem imprimir a senha. Trocar a senha de verdade exige mudar `UMAMI_SENHA` e recriar o backend (deploy).
- **Variaveis** (`deploy/oracle/.env`, ver `.env.example`): `UMAMI_DB_PASSWORD`, `UMAMI_APP_SECRET`, `UMAMI_URL`, `UMAMI_USUARIO`, `UMAMI_SENHA`, `UMAMI_WEBSITE_ID`. Memoria: ~200 MB (teto 512 MB).

### Conteudo e links internos da pagina do jogo (SEO, 23/10/2026)

- **Diagnostico (Search Console, 23/10):** sitemap com 149.246 URLs (~74,6 mil jogos x pt/en), mas no dominio antigo so 7,57 mil indexadas e 66,8 mil "detectada/rastreada, mas nao indexada". Medido no HTML que o Googlebot recebe: a pagina de jogo "fraca" tinha ~600 caracteres de texto (quase tudo botao, ficha e preco), 0 links pra outros jogos, meta description e JSON-LD iguais (frase-modelo com preco); a descricao existia no estado do SSR mas so aparecia na aba "Sobre". Pelos links, so ~200 jogos eram alcancaveis (home 80, mais vendidos 40, gratuitos 65, catalogo 20 sem paginacao); o resto so pelo sitemap. TTFB, cache, canonical, hreflang, robots e redirects estavam corretos.
- **Secao "Sobre {jogo}"** na aba Precos (`pages/game-detail/sobre-jogo.ts`, com spec): frase com genero/desenvolvedora/lancamento + trecho da descricao da Steam (450 caracteres; 900 quando nao ha aba "Sobre" pra abrir o resto) + botao "Ver descricao completa, midia e requisitos" que abre a aba. Ja vai no HTML do servidor. Diggerman: 618 -> 1.311 caracteres de texto.
- **Texto de preco embaixo do grafico** (23/11/2026, `pages/game-detail/resumo-preco.ts`, com spec): no lugar da linha verde "Menor preco dos ultimos 90 dias", um paragrafo discreto (12px, `--text-muted`) com o dado que so o site tem: preco de hoje e a loja ("a melhor entre N lojas"), preco regular e desconto, e o menor preco do periodo. Acima do minimo: menor preco com data e loja + "Hoje esta 35% acima do menor preco do periodo"; no minimo: uma frase curta ("E o menor preco dos ultimos 90 dias"), sem repetir o mesmo preco duas vezes. **Sem "o melhor preco mudou N vezes"** (a primeira versao tinha; o melhor preco oscila entre lojas por centavos e "54 vezes" soava a ruido). Vai no HTML do servidor, em pt e en (chaves proprias em `i18n/en.ts`, montado por pedacos como o `resumoDoJogo`). **Motivo (hipotese, nao resultado):** em 23/11/2026 cruzei amostras do Search Console (215 indexadas x 263 "rastreadas, mas nao indexadas") com o catalogo e nenhuma caracteristica de conteudo (detalhes da Steam, texto "sobre", reviews, lojas, ranking, conquistas, idade) separava os dois grupos (diferencas de ate ~6 pontos); so o titulo em CJK era mais comum entre as indexadas (19% x 4%). Aposta: o texto da Steam existe em dezenas de sites, o preco em reais comparado com historico nao. **Sem media de proposito:** `price_history` guarda uma linha so quando o menor preco muda, entao uma media ficaria enviesada. Medir de novo em cerca de 4 semanas (mesma tecnica: exportar as listas do Search Console e cruzar). Nao mexer no sitemap por criterio de conteudo: a amostra nao sustenta nenhum.
- **JSON-LD:** `description` passa a ser o trecho da descricao (cai na frase de preco se nao houver), e ganha `genre`, `publisher` e `author`. Re-emitido quando os detalhes chegam.
- **"Jogos parecidos":** `GET /api/games/{slug}/parecidos` (`RepositorioJogos.listarParecidos`, cache do catalogo, 8 jogos). Mesmo genero (`game_details.genres &&`), **quem divide mais generos primeiro**, depois proximidade: por **rank** (+-600) pra jogo com rank, por **id** (+-3000) pra jogo sem rank. A faixa usa indice (nada de varrer o catalogo inteiro) e **espalha os links**: ordenar so por popularidade faria todas as paginas apontarem pros mesmos campeoes, que ja estao indexados. So jogos (sem DLC), com oferta visivel na regiao. Medido contra o catalogo real: 60-230 ms na primeira chamada, ~10 ms em cache. Testes com Postgres real em `CatalogoPostgresTest` (`TEST_CATALOGO_JDBC`; Postgres descartavel em Docker com `sql/catalogo/000..006`).
- **Ficha tecnica (24/10/2026):** saiu do topo e mora na secao "Sobre", ao lado do texto (ver "Pagina do jogo, topo novo"). O atalho "Ver mais" que existia no card foi dispensado: o botao "Ver descricao completa e requisitos" da secao abre a aba Sobre, e o link da Steam fica no fim da ficha.
- **Nao feito ainda:** paginacao do catalogo com links de verdade e canonical proprio por pagina (`/catalogo?page=2` aponta o canonical pra `/catalogo`), paginas por genero/plataforma/loja e trilha de navegacao (BreadcrumbList). O sitemap em etapas saiu em parte com o sitemap de prioridade (500 jogos mais populares).

### Pagina do jogo, topo novo (24/10/2026, fase 1 do redesenho)

- **Desenho aprovado pelo dono** (comparado com a pagina do Instant Gaming): conteudo numa coluna central de **1200 px** (`.detalhe-container`, `max-width: 1264px` com o respiro de 32 px de cada lado; **medido no Instant Gaming em 24/10/2026: conteudo 1200 px e caixa de compra 524 px**; a caixa de compra nossa e **mais estreita** que a deles de proposito: `clamp(340px, 36%, 432px)` com 40 px de espaco, o que deixa a midia com ~728 px em vez de ~620 e, com `align-items: stretch`, estica a caixa ate o fim das miniaturas (decisao do dono em 24/10/2026; a versao de 524 px ficou salva no scratchpad da sessao), arte do jogo como faixa de fundo ATRAS da barra de topo, midia grande a esquerda e caixa de compra a direita. Imagens do desenho foram geradas com dados reais do catalogo (nao ficam no repo).
- **Faixa de fundo** (`.game-hero` + `.hero-arte`): captura de tela (2a; a 1a vai na midia) borrada, esmaecendo ate o fundo da pagina; `margin-top: calc(var(--topbar-h) * -1)` a puxa pra tras da barra. A arte fica num filho com `overflow:hidden` pra o desfoque nao vazar e os menus da caixa de compra nao serem cortados. Sem captura, usa a capa. No celular some.
- **Midia** (`.hero-midia`): o trailer e as capturas, que moravam na aba Sobre, subiram pro topo (mesmos `midias`/`midiaAtual`/`tocarTrailer` e estilos `.about-media-*`). Proporcao fixa 16:9, setas e miniaturas (sem barra de rolagem). Sem trailer nem capturas (ou enquanto os detalhes nao chegam) mostra a capa inteira (`object-fit: contain`).
- **Caixa de compra** (`.hero-info`, so no computador, **tudo centralizado**): titulo, selos (loja com logo + "Melhor preco"), preco em 48 px com o **selo verde de desconto** ao lado (`.selo-desconto`, `descontoDaMelhor`, so a partir de 5%) e o botao "Ver oferta na {loja}". A caixa estica ate o fim das miniaturas; `margin-top:auto` no bloco do preco E no botao divide o espaco livre em dois, entao o preco fica no meio entre o titulo e o botao com titulo curto ou longo. **Saiu a linha "Menor preco dos ultimos 90 dias"** (o grafico ja diz). Favoritar/Monitorar/Lista lado a lado e "Atualizar precos" como link discreto. Menus de monitorar e das listas abrem dentro da caixa. A logica dos botoes e a mesma de antes.
- **Secao "Sobre {jogo}"** da aba Precos: texto a esquerda e a ficha tecnica (`.hero-facts`) a direita, no lugar do card que ficava no topo.
- **Aba Sobre** perdeu a coluna da midia (agora so texto, destaques, requisitos e dados).
- **Removida a medicao da capa** (`heroCoverWidth`, `capaCarregada`, `medirEAtualizarCapa`, `onCoverLoad`, `factsRef`, `aguardarFontesEEntao`, esqueleto `!capaCarregada`...): existia pra capa de tamanho variavel acompanhar a altura da ficha e a pagina so aparecer quando tudo assentava. Com a midia em 16:9 fixo nao ha o que medir; a pagina aparece assim que o jogo carrega.
- **Tabela de lojas** com mais largura (`2fr` + grafico `1fr`; abaixo de 1100 px o grafico desce) e coluna da oferta de 88 px (antes quebrava "Ver oferta"; a seta saiu a pedido do dono).
- **Celular:** a midia fica no topo de um card (com as miniaturas), a caixa de compra embaixo e as 4 acoes compactas de antes.
- **Orcamento de CSS:** `game-detail.scss` esta em ~37 kB (aviso 26, erro 40). A fase 2 deve tirar CSS das abas/cartao antigo antes de somar o das secoes.

### Avaliacoes da Steam: API nova (24/10/2026)

- **Incidente:** em 22/10/2026 a Steam desligou `store.steampowered.com/appreviews/{appid}?json=1`. Ele passou a responder **HTTP 200 com a pagina inicial da loja em HTML**, entao nada dava erro de rede: o parser falhava, o `catch` engolia e o site mostrava "A Steam nao retornou avaliacoes recentes" em TODOS os jogos (e o resumo de nota deixava de ser atualizado; o que ja estava em `game_details` continuou aparecendo).
- **Correcao:** `ServicoSteam.consultarAvaliacoes` usa `https://api.steampowered.com/IUserReviewsService/GetAppReviews/v1/?input_json={...}` (sem chave). Os mesmos parametros vao num JSON em `input_json` (`appid` numerico, `cursor`, `filter`, `language`, `num_per_page`, `purchase_type`, `review_type`) e a resposta vem em `response` (`query_summary`, `reviews`, `cursor`). Formato de cada avaliacao e igual ao antigo. Resumo = `filter=summary` com `num_per_page=0`. `day_range` foi descartado (so valia para ordenar por utilidade).
- **Licao:** endpoint que "falha" devolvendo 200 + HTML nao e pego por tratamento de erro HTTP. Se um dia isso se repetir, a dica e checar `Content-Type` e o corpo antes de culpar a rede.

### Pagina do jogo: caixa em degrade e resumo de reviews/conquistas (24/10/2026)

- **Quando existe a aba Sobre (`temSobre`):** antes so com destaques ou trailer; jogos como o Civilization VI (descricao completa de ~1.900 caracteres, categorias e requisitos, mas sem destaques/trailer) ficavam SEM a aba e sem o botao "Ver mais". Agora existe se houver destaques, trailer, categorias, requisitos ou descricao completa maior que o resumo.
- **Ficha tecnica:** o link "Ver na Steam ↗" virou o botao **"Ver mais"** (`.hero-fact-mais`), que abre a aba Sobre (`abrirSobre()`), a pedido do dono. O link da Steam so aparece como reserva quando a aba Sobre nao existe (`temSobre` falso).
- **Caixa de compra sem borda e em degrade** (`.hero-info`): a cor de card de antes (`--bg-card`) comeca forte no alto e vai sumindo ate a cor do fundo da pagina, onde a arte tambem termina (`.hero-arte::after`). Selo agora so "Melhor preco" (sem contagem de lojas; saiu `totalLojas`).
- **Resumo duplo** (`.resumo-duplo`, 50%/50%) logo abaixo do "Sobre", antes de DLCs e "Jogos parecidos": Review (nota Steam, barra, total de avaliacoes; sem dados, convite a avaliar) e Conquistas (percentual, desbloqueadas/total, barra). "Ver todas" chama `abrirAba('review'|'conquistas')`, que troca a aba e rola ate ela. As abas continuam existindo (decisao do dono: nao empilhar tudo). Celular: um bloco embaixo do outro.
- **Tabela de lojas, fontes:** "Ver oferta" subiu de 11 para **13 px**. Testei aumentar tambem desconto/preco regular/preco atual (15/14/17 px) e o dono **nao gostou**; os valores ficaram nos tamanhos de antes.
- **DLCs e "Jogos parecidos" recolhidos (24/10/2026):** so a primeira fileira aparece, com o botao **"Ver mais" / "Ver menos"** (`.dlc-expandir`, estado em `expandidos`); o botao so existe se houver mais cards que cabem numa fileira (`colunasGrade`, lido da grade real com `afterEveryRender`). Todos os cards continuam no HTML (links para o Google); a fileira de baixo e escondida por CSS (`.dlc-grid.recolhida`: linhas de altura 0, `overflow: clip`, cards extras com `visibility: hidden`). O bloco "Jogo base" nao recolhe (costuma ter 1 card).
- **Nome da primeira aba:** "Precos" virou **"Geral"** (EN: "Overview"), porque ela agora tem precos, sobre, resumo de avaliacoes/conquistas e jogos parecidos. O valor interno da aba continua `'precos'` (so o rotulo mudou).
- **Barra de abas (`.detail-tabs`):** testada fixa (`position: sticky`) em 24/10/2026 e **revertida a pedido do dono**: ela fica no lugar e nao acompanha a rolagem. Mantem so o `scroll-margin-top` para os botoes "Ver todas" pararem com a barra visivel.
- **Ficha tecnica do tamanho do historico:** `.sobre-resumo` usa as mesmas colunas e espaco da tabela de precos (`minmax(0,2fr) minmax(250px,1fr)`, gap 20 px); medido: ficha e grafico com a mesma largura e a mesma coluna.
- **Orcamento de CSS:** `game-detail.scss` esta em ~39,6 kB. Quase nao ha CSS morto (so 3 classes), entao em 24/10/2026 o orcamento de estilo por componente (`anyComponentStyle` em `angular.json`) subiu de aviso 26 / erro 40 kB para **aviso 42 / erro 46 kB** (~5% e ~10% acima do tamanho atual). Se passar disso de novo, vale quebrar a pagina em componentes (resumo duplo, caixa de compra) em vez de subir o limite.

### Barra de topo no lugar do menu lateral (24/10/2026)

- **Fundo de hover/ativo da barra de topo (24/10/2026):** um unico valor, a variavel `--fundo-barra-destaque` (`rgba(255,255,255,.13)`, em `styles.scss`), usado pelo item ativo e pelo hover do menu, pela bandeira (`seletor-regiao`, tambem quando aberta), pelo sino, pelo avatar do perfil, pela lupa e pelo hamburguer. Antes, bandeira/sino/perfil usavam `--bg-card` (azul-marinho) e o menu `.07`; o dono pediu tudo igual e branco clarinho.
- **Item ativo do menu:** o fundo deixou de ser azul e virou branco bem clarinho (`rgba(255,255,255,.13)`; com .09 ficou cinza e .16 passou, o dono escolheu 13%), so para marcar a pagina atual; o texto segue azul.
- **Itens do menu (ajuste de 24/10/2026, comparando com o Instant Gaming):** fonte 14 -> 15 px, icone 18 -> 20 px e preenchimento 9x12 -> 10x14 px (`menu-principal.scss`). Abaixo de 1280 px (antes 1180, subiu porque deslogado os botoes Entrar/Criar conta ocupam mais e o menu maior encostava) ficam so os icones.

- **Decisao do dono (apos ver o desenho comparado com o Instant Gaming):** sem menu lateral no computador; barra de topo fixa com o logo a esquerda, a navegacao no meio (icone + nome: Inicio, Catalogo, Mais Vendidos, Gratuitos, Monitorados) e, a direita, bandeira/moeda, sino e conta (ou Entrar/Criar conta). O conteudo ganhou os 220 px do antigo menu.
- **100% transparente no alto, vidro ao rolar:** no alto da pagina a barra NAO tem fundo, borda nem sombra (a arte do jogo aparece inteira por tras; a arte e que e escurecida la em cima, em `.hero-arte`). Passando de 8 px de rolagem (`rolou`), vira `rgba(8,13,24,.82)` com `backdrop-filter: blur(14px)` e uma linha de 1 px feita com `box-shadow` (nao borda). **Armadilha corrigida em 24/10/2026:** a versao inicial usava um degrade + `border-bottom: 1px solid transparent`; o degrade e dimensionado pela area do padding e REPETE na borda, entao o 1 px de baixo pegava a cor escura do inicio do degrade e desenhava uma linha preta embaixo da barra. Altura em `--topbar-h` (72 px; 64 px ate 900 px), definida em `styles.scss`; `.app-main` usa `padding-top: var(--topbar-h)` e paginas com banner (a do jogo) puxam o fundo pra tras da barra com margem negativa dessa variavel.
- **Busca so com lupa** (branca, sem fundo; hover leve): clicar abre o campo por cima da navegacao, ja com o cursor e o texto selecionado; resultados em lista com imagem, nome e preco; `Esc`, o X ou clique fora fecham. Atalhos: `/` (fora de campos de texto) e `Ctrl/Cmd+K`. Com texto aplicado e o campo fechado (filtro do catalogo), a lupa ganha um ponto azul. O campo e o MESMO elemento de antes (`buscaAberta`, antes `buscaMobileAberta`), entao o comportamento no catalogo (filtra a lista ao digitar) e no celular (campo ocupa a barra) continua.
- **Animacao da lupa (24/10/2026):** o campo abre pra **esquerda** a partir da lupa (`clip-path` de 100% a 0 no `.search-input`, 320 ms, `--curva-entrada`) e recolhe de volta pra direita ao fechar (200 ms, classe `.busca-fechando` enquanto recolhe; `DURACAO_FECHAR_BUSCA_MS` no ts tem de bater com o scss). O menu some/volta em fade. **Excecao a regra de menos movimento:** a pedido do dono esta animacao toca pra todo mundo, inclusive com "Efeitos de animacao" desligado no Windows. O Windows do dono esta assim (`prefers-reduced-motion: reduce` no navegador do app), por isso o resto do site aparece so em fade pra ele; se ele ligar a opcao, ve as animacoes como projetadas. Painel do navegador do app escondido nao avanca animacoes: pra conferir o quadro a quadro, pausar com `getAnimations()` e setar `currentTime`.
- **Componentes:** `components/menu-principal` (navegacao do topo e o destaque do item Monitorados quando entra jogo novo, antes na Sidebar) e `components/rodape` (Fale conosco, Termos e Privacidade, antes no pe do menu lateral). `Sidebar` ficou so como gaveta do celular (`@media (min-width: 901px)` esconde). Ate 1180 px o menu mostra so os icones (o nome vai no `title`).
- **Largura maxima nas demais paginas (24/10/2026):** `.page-content` (global em `styles.scss`) agora tem `max-width: 1360px` e `margin-inline: auto` (1296 de conteudo + 2x32 de respiro); so a pagina do jogo (`max-width: none`, faixa de arte de ponta a ponta) fica de fora, e ela usa a mesma coluna de 1360/1296 px. **Todas as telas na mesma largura:** o perfil publico (`/perfil` leva a ele) era 1600 px e o editor de blocos 1280 px; agora ambos usam 1360 px com 32 px de respiro. Medido em 1920 px em todas as rotas (inicio, catalogo, mais vendidos, busca, gratuitos, contato, configuracoes, monitorados, favoritos, admin, 404, perfil): 1360 px a partir de x=277. Excecao deliberada: Privacidade e Termos ficam em 820 px (texto corrido, linha longa demais cansa).
- **Pontos de quebra do inicio (24/10/2026):** nao precisaram de ajuste — o banner do `home.scss` ja decide por `@container banner` (largura do proprio banner), nao pela da tela, entao os 220 px do menu lateral que saiu nao pesam. Conferido em 1000 px (inicio e pagina do jogo).
- **"Criar conta" no celular (24/10/2026):** deslogado, a barra (hamburguer + logo + lupa + bandeira + Entrar + Criar conta) passava ~15 px da borda direita em 375 px. Agora, ate 420 px os botoes tem espaco/preenchimento menor e, ate 400 px, a barra tem margem de 8 px e vao de 4 px. Medido: termina com 8 px de folga em 375 e em 360 px.

### IndexNow e Bing Webmaster (17/10/2026)

- **Bing Webmaster Tools:** cadastro feito importando do Google Search Console (o Bing alimenta tambem DuckDuckGo e Yahoo); o sitemap vem junto na importacao.
- **IndexNow** (`sitemap/ServicoIndexNow`): a cada rodada da coleta de precos, os jogos cujo **menor preco mudou** (em qualquer regiao, comparacao por valor em `ServicoCatalogo.mesmoPreco`) sao avisados em `https://api.indexnow.org/indexnow`, nas paginas `/jogo/{slug}` e `/en/jogo/{slug}`. So jogos que estao no sitemap (`listarSlugsIndexaveis`, mesmo `filtroSitemap`). Freios: o mesmo jogo nao e reenviado por 12 h (preco que oscila a cada rodada) e teto de 20 mil URLs por dia. Liga sozinho so com `FRONTEND_URL` em HTTPS (producao). Falha vira aviso no log e nunca derruba a coleta. O Google nao usa IndexNow; pra ele vale o sitemap.
- **Chave:** publica por definicao do protocolo, em `frontend/public/7d006fdae74b09391af1a8bebdc012ca.txt` (servido em `https://ofertagames.com/<chave>.txt`) e em `app.indexnow-key` (`application.yml`, sobrescrevivel por `INDEXNOW_KEY`). Trocar as duas juntas.

### Idiomas: portugues e ingles (16/10/2026)

Design completo em `docs/superpowers/specs/2026-10-16-internacionalizacao-design.md`. Resumo do que existe:

- **A URL decide o idioma.** Portugues na raiz (`/catalogo`, nada do que ja existia mudou), ingles sob `/en` (`/en/catalogo`). Nunca cookie: o HTML vai pra CDN da Vercel em cache por URL, e cada idioma tem endereco proprio no Google. `i18n/idioma.ts`: `IDIOMA` le o caminho da requisicao (token `REQUEST`, no SSR) ou de `location`.
- **Links sem prefixo no codigo.** `APP_BASE_HREF` vira `/en` nas paginas em ingles e o Router poe/tira o prefixo sozinho (`routerLink="/catalogo"` vira `/en/catalogo`). Trocar de idioma recarrega a pagina no outro prefixo; o idioma nunca muda com o app rodando.
- **Rotas `en` duplicadas no Router e no `app.routes.server.ts`**, so pro servidor do Angular: ele confere no build que cada rota de servidor existe no Router e casa `/en/...` com o modo de renderizacao e o cache por essa arvore. Em execucao, as paginas em ingles usam as rotas normais (base `/en`). A rota `en` vem antes de `:handle`; handle `en` nunca existe (minimo de 3 caracteres no backend).
- **Traducao em tempo de execucao, texto em portugues como chave.** Template: `{{ 'Jogos Monitorados' | t }}`, com valores `{{ 'Meta: {valor}' | t: { valor: x } }}`; atributo: `[title]="'...' | t"`; TypeScript: `this.i18n.t('...')` (campo `private readonly i18n = inject(Traducao)`). Funcao pura recebe um `Tradutor` opcional (padrao: portugues), ex.: `mensagemMeta(..., this.i18n.t)`. So o ingles tem dicionario (`i18n/en.ts`, ~960 textos), num chunk separado (~20 kB gzip) baixado so por quem le em ingles; carrega antes da 1a tela (`provideAppInitializer`). Texto sem traducao aparece em portugues (e avisa no console em dev).
- **`npm run i18n:verificar` roda na CI** (`scripts/i18n-chaves.mjs`): falha se algum `| t` / `t('...')` do app nao tem traducao. Chave dinamica (vinda de variavel, ex.: `raridade()`, catalogo de blocos, mensagens da API) ele nao ve: essas estao no dicionario a mao. Um teste confere que os `{marcadores}` de cada traducao sao os mesmos do portugues.
- **Armadilhas encontradas:** (1) valor traduzido nao pode ir pra classe CSS: `raridade()` devolve a chave em portugues (vira `.raro`/`.comum`) e so a exibicao passa no `| t`; (2) comparacao com texto traduzido precisa traduzir os dois lados (`'EXCLUIR'` na exclusao de conta, `'Blocos salvos.'`); (3) componente instanciado com `new` nos testes precisa de `TestBed.runInInjectionContext` (o `inject(Traducao)` do campo), e com `Object.create` precisa do campo `i18n` atribuido.
- **Admin fica so em portugues** (so o dono usa).
- **SEO:** `<html lang>` por idioma (`Traducao.carregar`), titulo/descricao traduzidos, `og:locale`, `canonical` no proprio idioma e `<link rel="alternate" hreflang>` pt-BR/en/x-default em toda pagina com `path` (`SeoService`, `urlNoIdioma`). O sitemap (`ServicoSitemap`) lista cada pagina nos dois idiomas com as mesmas alternativas `xhtml:link`.
- **Seletor (bandeirinha)** no topo, no lugar do botao de tema: `components/seletor-regiao`. Idioma (Portugues/English) e Moeda (BRL/USD, ver "Precos por regiao" abaixo). Bandeiras em SVG (`public/bandeiras`): emoji de bandeira nao aparece no Windows. **Sem redirecionamento automatico** (o Google rastreia dos EUA; redirecionar tiraria o portugues do indice): navegador em outro idioma ve uma sugestao uma vez, escrita no idioma sugerido; qualquer escolha fica em `localStorage` (`oferta-games-idioma`).
- **Ainda em portugues no site em ingles:** o texto das atividades ja gravadas do perfil ("desbloqueou X"), que e salvo pronto no Supabase. Detalhes da Steam e conquistas ja tem ingles (secao abaixo).
- **Pacote inicial:** 880,95 kB depois do seletor, 883 kB com a moeda. Budget do `angular.json` subiu pra aviso 925 kB / erro 1000 kB (17/10/2026; o dono delegou essa decisao: folga de ~5% no aviso, ~10% acima no erro). Crescimento por recurso de verdade sobe o budget; crescimento acidental (ex.: sintaxe nova puxando codigo de runtime) se corrige.

### Precos por regiao: real e dolar (17/10/2026)

Os precos em dolar sao os **precos de verdade dos EUA** (a ITAD com `country=US`), nao conversao de cambio: a Steam e varias lojas tem preco regional.

- **Banco do catalogo:** `offers.region` e `price_history.region` (`'BR'`/`'US'`, padrao `'BR'`). A chave unica das ofertas virou `(game_id, source, store_name, region)`. Migrations em `backend-java/sql/catalogo/` (rodar com `psql` sem transacao unica: usam `CONCURRENTLY` pra nao travar a coleta): **`003_regiao_precos.sql` ANTES do deploy** (colunas, chave nova e indice novo, convive com o codigo antigo) e **`004_regiao_precos_chave_antiga.sql` DEPOIS do deploy** (tira a chave e o indice antigos; enquanto ela nao roda, a chave antiga barra a gravacao das ofertas dos EUA, e o codigo so registra aviso).
- **Banco das contas (Supabase):** `favorites.region` e `price_notifications.region` (`backend-java/sql/20261017_regiao_monitoramento.sql`, aplicada em 17/10/2026). O monitoramento fica na regiao em que a meta foi salva: editar a meta com o site em dolar passa o jogo pros EUA, e o alerta compara precos dessa regiao.
- **Backend:** enum `comum/Regiao` (`BR`→BRL, `US`→USD). Toda leitura de preco filtra por regiao (`Regiao.filtroSql`, valor vindo do enum, sem injecao). As rotas publicas aceitam `?regiao=US` (jogos, busca, detalhe, historico, descontos, perfil publico, favoritos e colecoes do perfil); ausente ou invalido vira Brasil, entao cliente antigo ve o mesmo de antes. Os caches do Spring tem a regiao na chave e o aquecimento roda as duas.
- **Coleta:** o lote agendado busca Brasil e depois EUA (`ServicoCatalogo.atualizarPrecosEmLote`). **EUA isolado:** falha la vira aviso no log e nao derruba o Brasil nem re-tenta o lote. O botao "Atualizar precos" tambem atualiza os EUA, isolado do mesmo jeito. Instant Gaming so existe no Brasil.
- **Frontend:** `i18n/moeda.ts`. Padrao pelo idioma (`/en` em dolar, portugues em real); escolha no seletor fica em `localStorage` (`oferta-games-moeda`). **Trocar de idioma esquece essa escolha** (`Moeda.esquecerPreferencia`, 17/10/2026): o idioma novo abre na moeda dele (portugues em real, ingles em dolar); antes, quem tinha escolhido dolar e voltava pro portugues continuava em dolar. O SSR **sempre** renderiza a moeda padrao do idioma (HTML em cache na CDN por URL); quem escolheu a outra ve a pagina do servidor e, quando ela assenta (`ApplicationRef.whenStable`), `Moeda.trocar` troca a regiao e recria a pagina aberta (`ReusoDeRotas`, um `RouteReuseStrategy` que nao reaproveita a rota durante a troca) pra ela buscar os precos de novo, sem recarregar o site. As chamadas levam `?regiao=US` so fora do Brasil (as URLs em real nao mudaram e nao perdem cache). Formatacao: `moeda.formatar(n)` (moeda escolhida, formato do idioma: "$9.99" / "US$ 9,99"). **Alertas e jogos monitorados** usam a moeda que vem com cada item (`moeda` na resposta), nao a escolhida agora.
- **Ordem do deploy:** backend antes do frontend. Frontend novo com backend velho mostraria preco em real com simbolo de dolar no `/en` (o backend velho ignora `?regiao`).

### Detalhes da Steam em ingles (17/10/2026)

Antes o site em `/en` mostrava descricao, "Sobre", generos, categorias, data e requisitos em portugues (o dono notou no Seven Days to Die): o `game_details` so era coletado com `l=brazilian`.

- **Tabela `game_details_en`** (`backend-java/sql/catalogo/005_detalhes_ingles.sql`): so os textos que mudam com o idioma. Screenshots, desenvolvedoras, trailer, contagem de reviews e DLCs continuam so em `game_details`. O resumo das reviews ("Very Positive") ja vem em ingles da Steam e o site traduz pro portugues.
- **Nao e copia do catalogo inteiro** (88 mil jogos, 309 MB): o job `detalhes` grava, alem do portugues, 40 jogos por rodada em ingles, so os do ranking (`listarPendentesDetalhesIngles`, ~6 mil em ~2 dias, renovados a cada 30 dias). O resto ganha ingles **sob demanda** (`ServicoDetalhesInglesSobDemanda`): a primeira visita em `/en` ve o portugues e agenda a coleta fora da requisicao (executor proprio `executorDetalhesIngles`, teto de 300/h, 1 tentativa por jogo a cada 6 h); a seguinte ja ve o ingles.
- **Leitura:** `GET /api/games/{slug}/detalhes?idioma=en` (`buscarDetalhesJogoEmIngles`). A troca e da linha inteira (nunca mistura "Sobre" em portugues com generos em ingles). Sem traducao, devolve o portugues **sem cache** (`no-store`), pra proxima visita ja pegar o ingles. Sem a tabela (backend novo antes da migration) cai no portugues em vez de dar erro, e o job so avisa no log.
- **Conquistas em ingles** (`game_achievements_en`, `backend-java/sql/catalogo/006_conquistas_ingles.sql`): so nome e descricao (icone, percentual e ordem ficam em `game_achievements`). So sob demanda, no mesmo `ServicoDetalhesInglesSobDemanda` (teto de 300/h somando detalhes e conquistas, tentativas separadas por tipo): `GET /api/games/{slug}/conquistas?idioma=en` agenda quando o jogo tem conquistas e nenhuma em ingles (`precisaConquistasEmIngles`), e o perfil publico com `?idioma=en` agenda os jogos das "Conquistas recentes" que ainda nao tem nome em ingles. Conquista sem traducao sai em portugues; sem a tabela, tudo em portugues.
- **Avaliacoes da Steam** no site em ingles pedem `english` primeiro (antes era sempre `brazilian`) e completam com os outros idiomas, igual ao portugues.
- **De brinde:** o "modo de jogo" da pagina do jogo procurava so "single" nas categorias, mas em portugues a Steam escreve "Um jogador"; ~77 mil jogos ficavam sem "Um jogador" no site. Agora reconhece os dois.

### Home, catalogo e monitoramento

- **Cards entrando (26/09/2026):** carrossel da Home que rola pra dentro da tela pela primeira vez entra em cascata (`DealsCarousel.animarAoAparecer`, IntersectionObserver). A primeira leitura do observer so decide se a secao ficou de fora: as que ja estavam visiveis ao abrir chegaram do SSR e nao animam.
- **Skeletons (26/09/2026):** o Catalogo mostra 6 cards fantasmas no fim da grade enquanto carrega a proxima pagina (no lugar exato onde os novos caem), em vez do "Carregando..." solto. Jogos Monitorados ganhou esqueleto no formato do card real (capa 16:9 + linhas de titulo, loja, preco, meta e barra): o retangulo 3:4 anterior era mais alto que o card e a pagina encolhia quando os dados chegavam.
- **Barra de meta dos monitorados (26/09/2026):** cor pela proximidade (`faixaMeta`): cor da marca longe, ambar a partir de 70%, verde ao atingir. Antes era sempre vermelha ate atingir, o que parecia erro. A barra enche do zero ao aparecer (`scaleX`, pra nao brigar com o `width` do template); meta atingida ganha um brilho unico, o texto "Meta atingida!" entra com pop e o card fica com borda verde. **O card nao pode ter `transform`** (quebraria o popover de meta, que e `position: fixed`): a animacao fica so na barra e no texto. Corrigido junto: preco 0,4% acima da meta arredondava pra 100% e a barra aparecia cheia sem a meta atingida; agora o maximo e 99% ate atingir.
- **Progresso do banner (26/09/2026):** o ponto ativo vira uma pilula que enche no intervalo do autoplay (`intervaloAutoplayCss`, derivado do mesmo `autoplayIntervalMs` do timer). Pausado (mouse em cima, aba oculta, menos movimento) a barra some e o ponto fica cheio e parado. Pra barra recomecar junto com o timer (clique num ponto, mouse saindo), `cicloAutoplay` alterna o nome da animacao entre duas copias identicas (`banner-progresso-a/-b`): trocar o nome e o que faz o navegador reiniciar do zero. Pontos e setas viraram botoes acessiveis (rotulo, `aria-current`, foco visivel, area de toque maior que o ponto de 8px).
- **Admin: feedback das coletas (26/09/2026):** "Rodando" virou um estado (fundo neutro com spinner) em vez do mesmo botao azul do "Rodar agora" desabilitado, que parecia clicavel. Com uma coleta rodando, os outros botoes mostram "Aguardando" (desabilitados, com dica): a trava e uma so e o backend ignora o disparo. Ao terminar, a barra de progresso ANDA ate 100% e fica verde (ou vermelha), e o card pisca na cor do resultado por ~2s: `AdminColeta.aplicarStatus` compara cada leitura com a anterior (quem rodava e parou acabou de terminar), e `barraProgresso` usa um elemento so pra "rodando" e "terminou", senao a barra sumiria no meio e reapareceria cheia. Estados vazios "nada pendente" ganharam um check verde (`.vazio.positivo`). Menu da conta ganhou o atalho **Administração**, so pra admin: `AcessoAdminService` pergunta ao backend (`GET /api/admin/acesso`) ao abrir o menu, guarda por usuario e tambem e usado pelo `adminGuard`.
- A home mantem conteudo geral misturado. Se houver plataforma preferida, cria uma secao adicional **Jogos da sua plataforma favorita** abaixo de Jogos Monitorados, sem esconder o restante.
- **Banner e grafico de historico (26/09/2026):** o grafico some pela largura do **proprio banner** (`@container banner`), e nao da tela. A regra antiga (`@media max-width 1100px`) ignorava a barra lateral de 220px: entre 1100 e ~1360px de tela o texto ficava com ~110px e o preco invadia o grafico. Hoje: grafico encolhe de 300 ate 220px, some abaixo de 904px de conteudo (capa 320 + texto 300 + grafico 220 + vaos), o texto tem minimo de 300px quando o grafico aparece, e o preco quebra de linha em tela estreita em vez de ser cortado. Medido: 1280 (grafico escondido, texto 492), 1366 (texto 300, grafico 246), 1440 (320/300), 1920, 820.
- **Secoes da Home (18/09/2026)**, todas dependentes do ranking diario (ver "Ranking de popularidade"):
  - **Banner** (o carrossel que passa sozinho) e **Promocoes nos jogos mais populares** (antes "Descontacos"): `/api/deals/top?sort=rank`, so desconto **a partir de 20%** (`DESCONTO_MINIMO_DESTAQUE` em `home.ts`; antes entravam 2% e 10% de jogo famoso), pega os 40 primeiros por popularidade e sorteia 5 pro banner e 20 pro carrossel a cada visita.
  - **Lancamentos em alta**: `/api/deals/lancamentos`, sem sorteio (ordem do rank), com ou sem desconto. Existe porque lancamento quase nunca esta em promocao e nunca aparecia nas secoes de desconto. Muda sozinha: janela de datas que anda todo dia, rank diario, descoberta de jogos a cada 3h e precos a cada 10 min. Limite conhecido: indie que viraliza nas listas da Steam tambem entra.
  - **Gratis da semana** (desde 03/12/2026): brindes por tempo limitado, Epic primeiro, completados com free-to-play populares (ver "Gratuitos por tempo limitado").
  - **Maiores descontos em Jogos/DLCs**: `/api/deals/top`.
- Preferencias de plataforma, ocultar DLC, desconto minimo e preco maximo preenchem inicialmente os filtros do catalogo; o usuario ainda pode altera-los.
- **Lojas preferidas** (22/08/2026): checkboxes em Configuracoes > Preferencias (`STORE_FILTER_OPTIONS` em `services/store-brand.ts`, chaves espelhando `LojasCatalogo` no backend). Sem nenhuma marcada, mostra ofertas de todas as lojas; com alguma marcada, o Catalogo aplica automaticamente ao abrir (`stores=` em `GameService.getGames`). Diferente do filtro de Plataforma, nao tem controle proprio dentro da pagina do Catalogo — so e definido nas Configuracoes.
- **Historico de preco (22/08/2026)**: grafico na aba Precos da pagina do jogo (abaixo das abas, acima da tabela de ofertas), so aparece com 2+ pontos de historico — ver "Historico de precos" em "Coletas e Atualizacao de Catalogo".
- Cards e detalhe usam o icone `jogos-monitorados.png` para monitoramento de preco. Nunca usar o icone de favorito pessoal nesse fluxo.
- **Colecoes ("Minhas Listas")** sao uma feature separada dos favoritos, na aba **Colecoes** do perfil: grupos nomeados criados pelo dono, com um jogo podendo estar em varias colecoes (N:N). Diferente dos favoritos, aceitam jogos do catalogo que o usuario **nao possui** (ex: "Quero jogar em 2027") alem de jogos da biblioteca Steam. Visibilidade pelo toggle proprio **Mostrar colecoes** em Configuracoes > Privacidade. O dono usa o modo **Organizar** da aba para criar, renomear e excluir; fora dele a aba so exibe as listas.
- Favoritos pessoais sao outra funcionalidade, mostrada no perfil e biblioteca Steam. Na aba **Jogos favoritos**, o dono entra no modo **Organizar** (botao no cabecalho da aba) para reordenar por arrastar e soltar e remover itens; fora desse modo os controles ficam escondidos e os cards navegam normalmente. A ordem e salva automaticamente via `PUT /api/profile-favorites/ordem`; visitantes so visualizam. A ordem manual e unica por usuario e vale para favoritos de catalogo e Steam juntos.

### Perfil publico e privado

- Perfis novos sao publicos por padrao. O dono pode tornar o perfil privado em Configuracoes > Privacidade.
- E-mail, UUID, Jogos Monitorados e dados de autenticacao nunca sao publicos.
- O dono escolhe a exposicao de horas, conquistas, biblioteca, favoritos pessoais, colecoes e atividade recente. O backend filtra a resposta publica.
- O dono na propria URL canonica ve controles de avatar, banner, bio, atualizacao e modo de edicao; visitantes nao veem esses comandos.
- O avatar e o banner do topo do perfil sao salvos no Storage com zoom e posicao persistidos para todos verem o mesmo enquadramento. O ajuste usa o mesmo editor em modal dos blocos de imagem: arrastar com mouse/touch para posicionar e scroll/pinca para zoom, com folga minima de 115% para sempre permitir arrastar em qualquer direcao, calculado em pixels reais (imagem x quadro) tanto no modal quanto na exibicao final. Os botoes "Trocar foto" e "Trocar banner" só aparecem no modo de edicao do perfil. O modal de ajuste mostra o tamanho recomendado (banner: 1600×400px).
- **Bug corrigido (26/09/2026): foto voltava a ser a do Google a cada login.** O upload gravava a foto em `user_metadata.avatar_url`, e o Supabase regrava os campos do provedor (`avatar_url`, `name`, `picture`...) no user_metadata a cada login por Google/Discord. Agora a foto enviada fica em `user_metadata.avatar_personalizado` (`CHAVE_AVATAR_PERSONALIZADO` em `services/auth.ts`), que nenhum provedor toca, e `AuthService.loadAvatar` usa: personalizada > do provedor > copia antiga no localStorage. **Contas afetadas antes da correcao** se consertam sozinhas: sem a chave nova, `recuperarAvatarPersonalizado` busca `GET /api/perfis/me` e, se `profiles.avatar_url` for do nosso bucket (`/avatars/<id>/`), mostra essa foto e grava a chave nova (uma vez por conta). Quem nunca enviou foto ganha um marcador no localStorage pra nao consultar o backend a cada visita. O perfil publico visto por outros nunca teve o bug: le `profiles.avatar_url`, que o login nao altera. **Limite conhecido:** o nome da topbar (`displayName`) ainda vem de `user_metadata.name`, que o login pelo Google tambem regrava.
- **Bug corrigido (01/08/2026)**: `avatarDisplayStyle`/`bannerDisplayStyle` (o avatar/banner exibidos na pagina, visiveis atras do backdrop semi-transparente/desfocado do modal de ajuste) usavam as mesmas variaveis (`avatarZoom`/`avatarPositionX/Y`, `bannerZoom`/`bannerPositionX/Y`) que o rascunho ao vivo do crop, entao arrastar pra reposicionar fazia a imagem de fundo "piscar" atras do modal a cada movimento do mouse. Agora esses dois metodos sempre leem o zoom/posicao ja salvos em `profile.*`, nunca o rascunho.
- A primeira sincronizacao Steam gera somente os resumos. Nas posteriores, novos jogos e conquistas viram atividades individuais.
- A atividade recente e publica por padrao, salvo escolha do dono na privacidade.
- **Favorito da Steam leva pro nosso catalogo, nao pra loja da Steam** (12/09/2026). `favoriteUrl()` usa `/jogo/{slug}` quando o item tem slug e cai na Steam quando nao tem; `RepositorioFavoritosPerfil.listarPorUsuario` montava os favoritos Steam com `slug` null fixo, entao **nenhum** favorito Steam ficava no site. Agora cruza os `app_id` com `games.steam_app_id` no banco do catalogo (mesmo cruzamento que a biblioteca ja fazia via `RepositorioJogos.buscarSlugsPorSteamAppIds`). Feito no repositorio, nao no `ServicoPerfis`, pra valer nos dois consumidores: o payload do perfil publico e o `GET /api/perfis/favoritos` que o dono usa. `steamAppId` continua preenchido, entao o card segue mostrando horas e percentual de conquistas. Favorito de jogo que nao existe no catalogo continua indo pra Steam (e o caso de Path of Exile 2 e GTA V Legacy, por exemplo).

### Redesign visual do perfil (11-12/09/2026)

Baseado em dois mockups do Figma, evoluindo o que existia em vez de reescrever — os componentes, tokens e dados sao os mesmos.

- **Altura uniforme, largura variavel** (12/09/2026): todo bloco da mesma linha tem a mesma altura — o tamanho muda so a largura. O grid ja esticava os blocos, mas o mais curto ficava com um buraco dentro (medido: bloco pequeno de Platinados em 514px com 263px vazios). Tres pecas resolvem: `.profile-block` e coluna flex, `.profile-game-grid` usa `flex: 1` + `grid-auto-rows: 1fr` (ocupa o que sobra e divide entre as linhas) e `.profile-block .profile-game-card` ganha `aspect-ratio: auto` — sem isso o card nao esticava e o vazio so migrava pro vao entre as linhas. A capa e `object-fit: cover`, entao card mais alto recorta mais imagem, sem distorcer. Fora dos blocos (aba Biblioteca) o 16/9 segue valendo, e no mobile tambem: la os blocos empilham, nao existe vizinho forcando altura, e o esticamento so deixaria o card achatado.
- **A altura e a MESMA em todos os tamanhos, nao so na mesma linha** (12/09/2026): `app-public-profile { --altura-bloco: 600px }` e `.profile-block { height: var(--altura-bloco) }`. Trocar o tamanho de um bloco muda **so a largura** (quantas das 12 colunas ele ocupa). Antes cada tamanho tinha seu proprio `min-height` (138/220/270/310px), entao Pequeno → Completo esticava o bloco e quebrava o alinhamento da linha. Dois detalhes que custaram tempo:
  - **`height`, nao `min-height`**: `min-height` e piso, o bloco seguia crescendo com o conteudo — a Biblioteca em Completo chegou a **922px** medidos. Com altura definida o conteudo se ajusta DENTRO dela, e pra isso cada area de conteudo precisa de `flex: 1` + `min-height: 0` (`.profile-game-grid`, `.profile-favorite-list`, `.achievement-list`, `.profile-block > p`): sem o `min-height: 0` o tamanho minimo automatico do flex ignora o teto e o bloco volta a crescer.
  - **Nada de `overflow: hidden` no `.profile-block`**: o menu `⋮` do editor vive dentro dele e seria cortado, igual ao que aconteceu com o dropdown do cabecalho. O corte fica nas listas de dentro.
  - **As listas crescem PRO LADO**, nunca pra baixo: 1 coluna no pequeno/medio (374px nao cabem duas capas + metas), 2 em largo/completo.
  - **As listas preenchem o bloco sozinhas, sem contagem calibrada** (12/09/2026): a primeira versao tinha limites exatos por tamanho calibrados pra 460px; quando a altura subiu pra 600px o bloco de conquistas ficou com 5 itens e um terco vazio. Agora `limiteLista` (12/12/20/20) e so um **teto de sobra**, e quem decide quantos aparecem e o CSS: `.achievement-list`/`.profile-favorite-list` dentro do bloco sao `flex-flow: column wrap` com `overflow: hidden` e cada item tem a largura de uma coluna — o que nao cabe na altura quebra pra uma coluna alem da borda e some, **nunca um item cortado ao meio**. Medido a 600px com 20 itens: 8/7/14/14 visiveis, 0 cortados. Qualquer `--altura-bloco` funciona sem recalibrar. Ordem de leitura: desce a 1a coluna, depois a 2a. O backend passou a mandar 20 conquistas recentes (era 12) pra encher as 2 colunas. No mobile a lista volta a nao quebrar e corta em 6 por `:nth-child(n + 7)`.
  - No **mobile** (≤620px) a altura volta pra `auto` e as listas perdem o `overflow: hidden`: os blocos empilham, nao existe vizinho pra igualar, e o teto so cortaria conteudo. Junto vai `.custom-image-frame.preenche` de volta pra uma altura propria, porque sem altura definida no bloco o `flex: 1` dele nao teria o que dividir.
  - **O valor do teto nao pode ser menor que a altura que o perfil ja tinha**: 460px encolheu o perfil aos olhos do usuario ("pq diminuiu a altura? esse tamanho tava bom") e 520px ainda ficou baixo. O teto existe pra impedir o bloco de CRESCER (Biblioteca em Completo chegou a 922px), nao pra apertar o que ja estava bom. Fechado em **600px**, escolhido pelo usuario. Medir "quanto o bloco teria sem o teto" **nao ajuda**: com `height: auto` o `flex: 1` do grid perde a base e o bloco desaba pra ~332px, numero que nao corresponde a nada que se via na tela.
  - Medido depois da mudanca: a mesma altura nos 7 tipos de bloco x 4 tamanhos.
- **Quantos jogos cada bloco mostra**: `previewLimit` = 8/6/9/12 (pequeno/medio/largo/completo). O pequeno era 1 card unico gigante (1 coluna, 1 item) — virou 2 colunas, como os outros. Cada tamanho tem largura de coluna diferente e capa 16/9, entao coluna estreita da card mais baixo: e por isso que o pequeno leva mais itens que o medio, nao menos.
- **Bloco de imagem** (12/09/2026): o quadro (`.custom-image-frame`) tinha altura `clamp(180px, 28vw, 420px)` — independente do bloco, o que deixava sobra quando a linha era mais alta. Agora o quadro **estica pela altura do bloco nos dois modos** (`.preenche`, `flex: 1`) e quem muda e o encaixe da imagem dentro dele: `redimensionar` usa cover (recorta) e `proporcao` usa contain (cabe inteira, com tarja nas laterais ou em cima/embaixo) — `coverGeometry` recebe o ajuste e troca `Math.max` por `Math.min` na escala. **Nao** dar `aspect-ratio` da imagem ao quadro: foi a primeira tentativa e uma foto em pe esticava o bloco, que passava a definir a altura da linha em vez de segui-la (o `max-height: 100%` nao segura nada, porque a altura da linha vem do bloco mais alto — circular). Verificado com um retrato 720×1280: bloco na altura padrao nos dois modos, igual aos vizinhos da linha. O select fica na barra de edicao inline do bloco, ao lado de tamanho e fundo, e aparece **so** no bloco de imagem. Junto vai uma dica com o tamanho recomendado, **medido do bloco renderizado** (area x 2, pra nao ficar borrada em retina) e guardado num Map por `medirTamanhoIdeal` — ler layout direto do template rodaria a cada ciclo de deteccao e devolveria valor diferente no meio dele (NG0100). No bloco medio a 1440px de largura da `1052 × 808 px`; num bloco pequeno ou largo o numero e outro, e por isso a dica nao pode ser fixa.
- **Cabecalho** (`.public-hero`): o banner cobre o card inteiro com um gradiente escuro a 95deg pra garantir contraste do texto (antes era uma faixa 5:1 separada); avatar de 124px com anel ciano e glow discreto; acoes do dono (`.hero-actions`) num canto: "Editar perfil" (vai pra `/perfil/blocos`), engrenagem pra `/configuracoes` e ↻ de atualizar. Os dois botoes redondos so tem glifo, sem rotulo, entao levam tamanho proprio (20-21px) — herdando o `font-size` do `.hero-btn` ficavam ilegiveis.
- **Faixa de estatisticas** (`.profile-stat-strip`): um card unico com celulas divididas, cada uma com o icone num tile arredondado. Afinada de 88px pra **60px** de altura em 12/09/2026 (numero 19px, rotulo 11px, tile 32px): e um resumo de leitura rapida e competia com o cabecalho. Os numeros usam `font-variant-numeric: tabular-nums` pra faixa nao mudar de largura quando um valor passa de 3 pra 4 digitos. "Plataformas conectadas" usa a mesma estrutura das outras celulas (valor em cima, rotulo embaixo), com os icones no lugar do numero — antes era o unico item invertido e ficava fora da linha de base.
- **Abas** com icone SVG inline (nao PNG): o icone precisa acompanhar a cor da aba ativa/inativa, e so `currentColor` faz isso sem duplicar arquivo.
- **Paineis** com icone no titulo e link "Ver todos ›" no canto.
- O layout inicial de quem nunca mexeu nos blocos coloca Platinados (`largo`, 8/12) e Favoritos (`pequeno`, 4/12) lado a lado, fechando uma linha do grid de 12 colunas.

`public-profile.scss` passou do budget de 26 kB (29,2 kB) e o build emite aviso — igual `game-detail.scss`, que ja estourava antes. Aviso, nao erro.

### Pagina "Editar Blocos" (/perfil/blocos) (11/09/2026)

O botao **Editar perfil** do cabecalho do perfil nao abre mais o modo de edicao inline: ele leva pra `/perfil/blocos` (`EditarBlocos`, lazy, atras do `authGuard`). A pagina lista os blocos numerados com alca de arraste (`cdkDropList`), setas cima/baixo, toggle **Ativo/Oculto** (`bloco.visivel`) e um menu `⋮` com tamanho, cores de fundo/texto, "voltar ao padrao" e remover. Blocos de **texto** e **links** editam titulo e conteudo no proprio menu. Do lado direito ficam a **Biblioteca de Blocos** (um card por tipo, desabilitado quando o tipo e unico e ja esta em uso, ou quando nao ha dado pra mostrar) e o card de dica. Os metadados de tipo (titulo padrao, descricao, icone, tipos unicos, layout inicial) vivem em `services/perfil-blocos.ts`, compartilhados com o perfil — `PublicProfile.defaultBlocks()` so delega pra `blocosPadrao()`.

O menu `⋮` de um bloco de jogos tambem tem **Visualização: Lista compacta / Cards com capa** (12/09/2026), persistida em `profile_blocks.view_mode`. Hoje so o bloco de favoritos tem as duas visualizacoes desenhadas (`TIPOS_COM_VISUALIZACAO` em `services/perfil-blocos.ts`); os demais blocos de jogos so existem como card. O limite de itens acompanha o modo: em cards vale o `previewLimit` normal (1/4/6/8), em lista cabem mais (5/6/8/10), porque cada item e uma linha e nao uma capa.

**Ocultar um bloco tira ele do perfil pra todo mundo, inclusive o dono** (12/09/2026), mesma regra do toggle da wishlist — o dono precisa ver o perfil como os outros veem. Filtrado nos dois lados: `ServicoPerfis.blocosPublicos` no backend e `PublicProfile.visibleBlocks` no frontend. Dois bugs foram corrigidos juntos aqui: (1) `RepositorioBlocosPerfil.substituir` gravava `visible = true` fixo, entao o toggle nunca persistia; (2) depois de persistir, nada filtrava na exibicao, e o bloco oculto continuava desenhado.

Por isso o editor **le os blocos de `GET /me/blocos`, nao do payload publico** (`perfis.publico`): o publico agora filtra os ocultos, e carregar dali faria o proximo "Salvar" — que substitui a lista inteira — apagar de vez o bloco que o dono so quis esconder. O `publico()` continua sendo chamado, mas so pra alimentar as regras de "tem dado pra mostrar?" da Biblioteca de Blocos (`temColecaoWishlistSteam`, `conquistasRecentes`, `biblioteca`).

A aba **Visualizar Perfil** e uma previa de verdade, nao um link: renderiza o proprio `app-public-profile` com dois inputs novos, `previewHandle` e `previewBlocos`. Nesse modo o componente ignora a rota, nao mexe no SEO, nao consulta `/me` e fica com `isOwner = false` — o dono ve exatamente o que um visitante veria, ja com o rascunho nao salvo (blocos ocultos somem, tamanhos novos valem). A previa fica **fora** do container de `max-width: 1280px` da pagina: o perfil real ocupa a largura inteira do `<main>`, e limitar a previa encolhia os cards e criava sobra vertical nos blocos, ou seja, a previa mentia sobre o resultado.

O modo de edicao inline descrito abaixo continua existindo, mas so pro ajuste de imagem dos blocos (que exige o bloco ja renderizado pra arrastar/dar zoom). Ele e aberto pelo item "Ajustar imagem no perfil" do menu `⋮` de um bloco de imagem, que navega pra `/{handle}?editor=1` — o `queryParam` `editor=1` faz o perfil entrar direto em `startLayoutEdit()` quando quem abre e o dono.

### Editor de perfil (modo inline)

> **Leia antes:** existem **dois editores, os dois legitimos**, e o botao "Editar perfil" do cabecalho abre um dropdown com os dois (12/09/2026):
>
> - **Organizar blocos** → `/perfil/blocos` (secao acima): lista com arrastar, biblioteca de blocos e previa.
> - **Editar na pagina** → o modo inline descrito abaixo, ligado no proprio perfil (`startLayoutEdit`), que mostra o resultado ao vivo. A pagina de blocos tambem tem o botao "Editar na pagina" (que avisa antes se houver rascunho nao salvo, porque o inline le o que esta salvo), e o menu de um bloco de imagem leva pra ca por `/{handle}?editor=1`.
>
> Ate 12/09/2026 o inline era tratado como legado ("modo antigo"): isso mudou quando ele passou a usar o mesmo menu `⋮` da pagina nova. O plano antigo de apaga-lo saiu de pauta — o que sobra e trazer pra pagina o que so existe aqui (recorte de imagem, gradiente, cor global). O texto abaixo descreve o que ele faz quando aberto; parte das funcoes (ordem, visibilidade, tamanho, visualizacao, cores, conteudo de texto/links) tambem existe — e e o caminho preferido — na pagina nova. O que **so** existe aqui: recorte/enquadramento de imagem, gradiente de fundo e o atalho de cor global. Mover o recorte de imagem pra um modal na pagina nova e o passo que permitiria apagar este modo por inteiro.

**Controles no menu "⋮", nao numa barra sobre o bloco (12/09/2026).** Antes cada bloco em edicao carregava uma barra empilhada acima dele com todos os controles — selects de tamanho e fundo, seletores de cor, botoes de imagem e, em texto/links, um formulario inteiro (titulo + textarea). Ocupava mais altura que o proprio conteudo do bloco. Agora a barra tem so a alca de arrastar e um botao `⋮` (43px de altura total), e o menu abre com as mesmas secoes do editor de `/perfil/blocos`: Tamanho, Visualizacao (blocos de jogos), Ajuste da imagem + Imagem (bloco de imagem), Conteudo (texto/links), Fundo, cores e Remover bloco. O modal de recorte fica **fora** do menu de proposito: ele precisa continuar aberto depois que o menu fecha. Sairam junto os controles que viraram orfaos (`editorSelectOpen`, `textColorMenuBlockId`, `isEditorSelectOpen`, `toggleEditorSelect`, `selectedEditorOption`, `isTextColorMenuOpen`, `toggleTextColorMenu`, o tipo `CampoEditor` e 15 regras de CSS) — `selectEditorOption` virou `definirFundo`, que e o unico caso que sobrou (ele semeia cor/gradiente inicial).

O modo de edicao permite reorganizar blocos por arrastar e soltar, mudar tamanho, remover e adicionar blocos. Ele existe somente na aba **Resumo**: ao abrir, as abas Jogos favoritos e Biblioteca ficam indisponiveis e os comandos internos Gerenciar/Ver biblioteca somem para evitar navegacao acidental. A faixa de estatisticas logo abaixo do cabecalho e fixa, portanto nao entra no editor: mostra jogos na biblioteca, horas jogadas, somente conquistas desbloqueadas e icones das plataformas conectadas. A barra "Modo de edicao" fica fixa na parte inferior da tela (nao rola com a pagina), com os botoes Cancelar/Salvar visualmente destacados a direita, separados do seletor de adicionar bloco. Tipos suportados:

- paineis de favoritos pessoais, biblioteca, atividade, platinados (01/08/2026), wishlist da Steam, conquistas recentes e mais jogados (11/09/2026);
- blocos personalizados de texto, imagem e links.

**Conquistas recentes** (11/09/2026) vem pronto do backend em `PerfilPublico.conquistasRecentes` (`ServicoConexoesSteam.conquistasRecentes`, que cruza `steam_library_games` com nome/icone do catalogo). O backend manda ate 20; quantos aparecem depende do que cabe inteiro na altura do bloco (ver "As listas preenchem o bloco sozinhas" no redesign acima). Visibilidade pro visitante segue `mostrarConquistas()`. **Mais jogados** nao tem dado proprio: e `profile.biblioteca` ordenada por horas, e segue `mostrarBiblioteca()`.

**Adicionar bloco e um dropdown, nao uma fileira de botoes (11/09/2026)**: um so seletor "Adicionar" (mesmo componente `.editor-custom-select` dos outros selects do editor) abre um menu — antes eram 7 botoes lado a lado, cada vez mais apertados a cada tipo novo (a wishlist teria sido o 8°). O menu abre **pra cima** (`.editor-select-menu.opens-up`, mesma tecnica ja usada pelo seletor de cor global 🎨): a barra "Modo de edicao" e fixa no rodape, um menu abrindo pra baixo sairia da tela. Opcoes ja adicionadas (favoritos/biblioteca/atividade/platinados/wishlist sao unicos por perfil) ficam desabilitadas em vez de somem, pra o usuario entender que ja existem; "Lista de Desejos (Steam)" so aparece na lista quando `profile.temColecaoWishlistSteam` e verdadeiro (dono tem Steam conectada com wishlist populada).

O painel **Platinados** e derivado da biblioteca (`profile.biblioteca` filtrado no frontend por `conquistasTotal > 0 && conquistasDesbloqueadas >= conquistasTotal`, com prioridade pra `platinumPosition` quando definida e senao ordenado por horas jogadas). So pode existir um bloco desse tipo por perfil. Visibilidade pro visitante depende do toggle **Mostrar biblioteca** (nao existe toggle proprio), ja que os dados vem de la; `ServicoPerfis.blocosPublicos` filtra o bloco do mesmo jeito. Os blocos de **Favoritos** e **Platinados** podem ser reordenados por arrastar direto no proprio bloco (dentro do modo de edicao de layout), sem precisar entrar em "Gerenciar" — reaproveita o `cdkDropList`/`dropFavorite` da aba Gerenciar pros favoritos; pros platinados existe `PUT /api/conexoes/steam/platinados/ordem` + tabela `profile_platinum_order` dedicada (nao reaproveita coluna em `steam_library_games` porque essa tabela e substituida inteira a cada sync da Steam). A ordem dos platinados so persiste pra itens Steam; itens Xbox no mesmo bloco reordenam visualmente mas nao salvam entre sessoes.

O **"Ver todos ›" do bloco de Platinados** (12/09/2026) abre a aba Biblioteca **filtrada nos platinados** (`openLibrary(true)` liga `librarySoPlatinados`, e `libraryGames` passa a partir de `platinumGames` em vez de `profile.biblioteca`) — antes levava pra biblioteca inteira, o oposto do que o bloco mostra (5 jogos viravam 224). O filtro aparece como chip "Só platinados ✕" ao lado dos controles, e nao como filtro escondido: sem ele a lista so apareceria curta e pareceria que a biblioteca encolheu. Clicar no chip, ou usar o "Ver todos" do bloco de Biblioteca, limpa. Busca, plataforma e ordenacao continuam valendo por cima do filtro.

O painel **Wishlist** (11/09/2026) e derivado da colecao de sistema da wishlist (ver "Colecoes de sistema" na API HTTP) — sem estado proprio, `wishlistPreview()` so pega `profile.colecoes.find(c => c.origemSistema)`. Sem reordenacao manual (segue a ordem da wishlist real da Steam). Visibilidade em `ServicoPerfis.blocosPublicos`: precisa de `mostrarColecoes()` (ou dono) **e** `mostrarWishlistSteam()` — esse ultimo esconde de todo mundo, inclusive o dono, mesma regra da aba Colecoes.

Todos os paineis de dados (favoritos, biblioteca, atividade, platinados e, desde 11/09/2026, wishlist, conquistas recentes e mais jogados) tem titulo editavel (01/08/2026), igual aos blocos personalizados de texto/links: campo de titulo no editor com o mesmo limite por tamanho (`maxTitleLength`), mostrando o nome padrao (`defaultBlockTitle`) como placeholder quando vazio. Sem titulo customizado, cai no nome padrao de sempre ("Jogos favoritos", "Biblioteca", "Atividade recente", "Platinados"). Nao ha validacao especifica no backend alem do limite de tamanho generico de `salvarBlocos` (mesma regra dos demais tipos).

Cada bloco pode usar fundo padrao, cor solida, gradiente ou imagem, alem de cor de texto hexadecimal livre. Cor solida e texto aceitam seletor visual e digitacao direta de `#RRGGBB`; o gradiente e montado visualmente por duas cores, sem exigir CSS. A opcao de texto fica dentro do menu de fundo e altera somente o conteudo do card, nunca os controles do editor. A imagem de fundo e escolhida por um comando explicito e enviada ao bucket `avatars`; nao existe privacidade por bloco. Blocos personalizados de imagem abrem um editor de enquadramento antes de salvar, exibido como modal grande sobre um fundo escurecido (nao mais embutido na lista de blocos), com pre-visualizacao ampla; o ajuste e feito arrastando a imagem com o mouse/touch para posicionar e girando o scroll (ou pinca no mobile) para dar zoom, sem sliders. O zoom minimo aplica uma pequena folga (115%) sobre o enquadramento padrao para garantir espaco de arraste em qualquer direcao, independente da proporcao da imagem enviada. O enquadramento (zoom e posicao) e calculado com base no tamanho real da imagem e do quadro (nao mais via `object-position` + `transform: scale`, que ficava preso na mesma janela de corte e podia travar um dos eixos do arraste); o mesmo calculo e usado tanto no editor quanto na exibicao final do bloco no perfil, garantindo que o resultado salvo seja igual ao que o dono ajustou. Esses dados sao persistidos junto da URL em formato compativel com blocos antigos que guardavam somente a URL. O campo "Usar URL" sempre abre vazio, mesmo quando o bloco ja tem uma imagem: ele nunca preenche com a URL interna do Supabase Storage, que nao deve ser exposta ao usuario. O editor de links separa titulo e lista de URLs no mesmo padrao visual dos demais campos.

Blocos de texto e links respeitam limites conforme o tamanho escolhido: pequeno (`42` caracteres de titulo e `180` de conteudo), medio (`64` e `420`), largo (`88` e `800`) e completo (`120` e `1400`). O conteudo aplica quebra de palavras longas para nunca vazar horizontalmente do card.

Os tamanhos sao composicoes diferentes, e nao apenas escala. Nos blocos de jogos, o pequeno mostra 1 card por linha, o medio 2, o largo 3 e o completo 4; os cards crescem verticalmente quando houver mais itens. A quantidade de itens exibida no bloco vem sempre do tamanho escolhido (pequeno 1, medio 4, largo 6, completo 8) e nao e configuravel separadamente. Favoritos pessoais e biblioteca usam cards visuais com capa, titulo e dados relevantes. Favoritos Steam usam a capa horizontal oficial `header.jpg`, igual aos cards da biblioteca, e exibem plataforma, horas jogadas e percentual de conquistas; favoritos do catalogo exibem a capa e o menor preco conhecido. O bloco de Biblioteca tem o comando **Ver biblioteca** no canto superior direito e abre a aba completa, que permite busca, ordenacao e favoritar jogos Steam mesmo quando eles nao existem no catalogo.

Os dropdowns de tamanho e fundo devem seguir o mesmo padrao visual do filtro de ordenacao do catalogo, nao usar `select` nativo. Links personalizados usam uma linha por item no formato `Nome - endereco.com` ou `Nome - https://url`; enderecos sem protocolo recebem `https://` automaticamente e devem abrir como links reais. No perfil publico, cada link renderiza como um card empilhado (nao mais uma pill inline), com o nome a esquerda e um icone de link externo a direita.

### Steam e Xbox

- Steam esta funcional por OpenID: nao solicitar Steam ID ou URL manualmente.
- Sincroniza biblioteca, horas totais/por jogo e conquistas gradualmente via Steam Web API.
- A aba Biblioteca busca, ordena por tempo/nome/conquistas e permite favoritar itens Steam ausentes do catalogo.
- **Wishlist Steam (10/09/2026)**: coletada automaticamente numa colecao de sistema, "Lista de Desejos (Steam)" — ver "Colecoes de sistema" abaixo.
- **Xbox implementado (06/08/2026)** via OpenXBL (xbl.io), usando o recurso "Xbox App" deles (nao a API key pessoal, que so serve pra consultar dados publicos de qualquer gamertag com uma chave do dono do site). O fluxo:
  1. O usuario cria um "Xbox App" no painel do OpenXBL — isso exige registrar tambem um app no Azure AD (Application/Client ID + Client Secret, tipo de conta "Somente contas pessoais", redirect URI `https://api.xbl.io/app/callback`) e colar essas credenciais de volta no OpenXBL. So precisa ser feito uma vez; gera a `app_key` ("Public Key") usada em `XBL_APP_KEY`.
  2. "Conectar" chama `POST /api/conexoes/xbox/iniciar` autenticado. A tentativa fica no servidor vinculada ao usuario e no sessionStorage da aba com prazo; o navegador segue a URL da OpenXBL.
  3. O retorno `https://ofertagames.com/configuracoes?code=...` so e aceito com tentativa local valida e mesma conta. `POST /concluir` consome a tentativa e troca o codigo, mas ainda NAO grava o vinculo. O bearer sozinho nao protege contra conexao induzida.
  4. A tela mostra o gamertag e exige "Confirmar conexao". `POST /confirmar` consome um segundo identificador e salva em `xbox_connections`; o token Xbox nunca e devolvido ao navegador. Logout, expiracao ou restart exigem reiniciar o fluxo. O retorno cadastrado no OpenXBL precisa usar o dominio canonico, pois sessionStorage nao atravessa dominios.
  - **Biblioteca**: `GET https://api.xbl.io/v2/player/titleHistory` devolve a biblioteca inteira numa unica chamada, ja com progresso de conquistas por jogo (`currentGamerscore`/`totalGamerscore`, mapeados pros mesmos campos de conquistas que a Steam usa — a OpenXBL as vezes devolve `totalAchievements=0` mesmo com progresso, mas o gamerscore bate certo com o `progressPercentage` que ela mesma reporta). Isso evita bater no rate limit apertado da OpenXBL (60 req/5min no free tier), que uma chamada por jogo estouraria rapido.
  - **Minutos jogados**: nao vem no `titleHistory` (so tem `lastTimePlayed`). Precisa de `POST https://api.xbl.io/v2/player/stats` com um item `{name: "MinutesPlayed", titleId}` por jogo — mas aceita todos em lote numa unica chamada (dividido em blocos de 200), entao ainda e barato. Esse endpoint **nao aparece na documentacao renderizada** (`api.xbl.io/docs`, um app JS que nao lista as rotas via scraping simples); foi encontrado no spec OpenAPI bruto do repositorio publico `github.com/OpenXBL/Docs`. Testado ao vivo e confere exatamente com o tempo jogado real.
  - **Sincronizacao e sempre upsert-only**: `xbox_library_games` nunca sofre DELETE, so INSERT/UPDATE por `title_id`. Isso foi uma decisao deliberada pra nunca apagar dados que o perfil do usuario ja tenha, mesmo que a OpenXBL pare de devolver algum titulo (ex: usuario escondeu do historico). **Correcao (31/08/2026)**: este trecho dizia que a Steam "substitui a biblioteca inteira a cada sync" — nao substitui mais. Isso valeu ate 06/08/2026, quando o DELETE em cascata do resync apagou favoritos e colecoes de usuarios; desde a correcao daquele incidente `steam_library_games` tambem e upsert-only (`INSERT ... ON CONFLICT (user_id, app_id) DO UPDATE`), sem nenhum DELETE no codigo. O metodo, que se chamava `substituirBiblioteca`, foi renomeado para `RepositorioConexoesSteam.salvarBiblioteca` na mesma data, ja que nao substitui nada.
  - **Biblioteca combinada**: `ServicoPerfis` mescla `steam.biblioteca()` + `xbox.biblioteca()` numa lista so, cada item com o campo `plataforma` ('steam'|'xbox'). `plataformasConectadas` passa a incluir `xbox` quando conectado. Os agregados do topo do perfil (total de horas, conquistas gerais) continuam vindo so da Steam — so a lista de biblioteca e o contador de jogos somam as duas plataformas. A aba Biblioteca ganha um filtro de plataforma (Steam/Xbox/Todas), visivel so quando o usuario tem mais de uma conectada.
  - **Limitacoes conhecidas**: favoritar, o link "Ver na [loja]" e a capa alternativa em cascata continuam Steam-only (favoritar por appId colidiria com titleId do Xbox, que sao so numeros indistinguiveis entre plataformas). Reordenar platinados por arrastar tambem so persiste pra itens Steam (o endpoint de ordem e especifico da Steam); itens Xbox reordenam na tela mas nao persistem entre sessoes ainda.

### Conquistas sao coletadas sob demanda, nao por varredura (01/09/2026)

A varredura agendada (`AgendadorColetas.coletarConquistasCatalogo`) foi **removida**. Ela percorria os 39 mil jogos com `steam_app_id` a cada 2 minutos; com a fila ja esgotada, gastava CPU e chamadas a Steam pra nao achar nada. `game_achievements` era a maior tabela do banco (121 MB de 361 MB) e completar a fila levaria o Supabase a ~590 MB, acima da cota de 0,5 GB do plano free.

> **Nota de 12/09/2026:** o argumento de cota nao vale mais — o catalogo saiu do Supabase e mora num Postgres proprio na VM, sem cota (ver "Migracao do catalogo pra fora do Supabase"). Medido hoje na VM: banco do catalogo **443 MB**, `game_achievements` **118 MB**, disco em 17 GB de 48 GB (35%). Espaco deixou de ser o gargalo; readicionar a varredura hoje e uma decisao de CPU (**1 vCPU**, que ja caiu sob carga real) e de volume de chamadas a Steam. **Continua desligada** por enquanto: os dois gatilhos sob demanda abaixo cobrem os casos que importam. O comentario no `AgendadorColetas` ainda cita a cota do Supabase — e a razao historica, nao a atual.

> **Atualizacao de 15/09/2026: varredura RELIGADA** (250 jogos a cada 10 min, `conquistas-catalogo-varredura-delay-ms`), a pedido do dono, pra popular os ~18,8 mil pendentes. Medido antes: a rodada de 250 jogos levou 22s (a maioria nao tem conquista e so ganha o carimbo), ~5% do tempo segurando a trava unica de coleta; ~1-2 chamadas a Steam por jogo, abaixo do limite diario da chave. Os gatilhos sob demanda continuam valendo pra jogo aberto antes de a varredura chegar nele.

### Descoberta de jogos novos (15/09/2026)

Ate aqui o catalogo so ganhava jogo novo quando alguem buscava pelo nome (`buscarComFallbackItad`): a coleta de precos atualiza o que ja existe. Caso real: "Resonance: A Plague Tale Legacy" so entrou em 12/09 porque o dono buscou. `ServicoDescobertaJogos` roda a cada 3h (`descoberta-delay-ms`): pega as listas `topsellers`, `popularnew` e `popularcomingsoon` da busca da loja Steam (100 cada, so jogos), descarta app ids ja no catalogo, converte o resto pra id da ITAD (`/lookup/id/shop/61/v1`), importa ate 40 jogos novos por rodada (`/games/info/v2`, so `type=game`, rank = posicao na lista) e ja preenche preco, capa, detalhes e conquistas na mesma rodada. Jogo que ja existia pela ITAD mas sem `steam_app_id` so ganha o app id. Card "Descoberta de jogos novos" no admin, aba Coleta > Precos e Steam. Limite: jogo exclusivo de outra loja (Epic, por exemplo) continua dependendo da busca.

`ServicoSincronizacao.sincronizarRodadaConquistasCatalogo` continua existindo e o botao **"conquistas-catalogo" do painel de admin ainda dispara a varredura manualmente**, pra quando fizer sentido (por exemplo, depois de uma entrada grande de jogos novos no catalogo).

**O gatilho e abrir a pagina do jogo**, via `GET /api/games/{slug}/conquistas`, que a pagina ja chamava. Nao e o botao "Atualizar precos": a aba "Conquistas" so aparece quando ja ha conquistas gravadas (`*ngIf="temConquistas"`), entao quem abre um jogo sem elas nao ve aba nenhuma e nao teria motivo pra imaginar que atualizar precos faria uma surgir — a coleta so aconteceria por acidente.

**Cada jogo e consultado uma vez.** Quem garante sao *duas* condicoes, ambas necessarias, em `listarPendentesConquistas`/`contarPendentesConquistas`/`precisaColetarConquistas`:

1. `achievements_checked_at IS NULL` — o carimbo e gravado quando a Steam devolve **esquema vazio**, e e o que tira da fila os 25.750 jogos que a Steam confirmou nao ter conquista nenhuma.
2. `NOT EXISTS (SELECT 1 FROM game_achievements WHERE game_id = g.id)` — e o que tira da fila o jogo coletado **com sucesso**, porque `RepositorioJogos.salvarConquistas` **nao** carimba `achievements_checked_at` no caminho de sucesso.

**Nao remova a condicao 2 achando que e redundante.** Isso foi feito em 12/09/2026 e quebrou: 13.614 jogos que ja tinham conquistas voltaram a ser considerados pendentes, e como `precisaColetarConquistas` usa a mesma condicao, **toda visita a pagina de um jogo ja coletado disparava uma nova busca do esquema na Steam**. Revertido no mesmo dia.

### Ranking de popularidade (16/09/2026)

`games.rank` ordena a Home, o catalogo (em "Popularidade" e dentro dos destaques), a busca (depois da relevancia) e a fila de precos (rank <= 200 = "relevantes"). Ate 16/09 ele era gravado **uma vez**, na importacao inicial de cada jogo, e nunca mudava: a Home mostrava sempre os mesmos jogos, o topo do catalogo tinha The Darkness II e jogo vindo da busca (Resonance, GTA VI) ficava sem rank, no fim de 190 mil.

`ServicoRankingJogos` roda 1x por dia (`ranking-delay-ms`, card "Ranking de popularidade" no admin) e combina tres fontes pelo **menor** valor (o jogo fica com a melhor posicao que tiver): listas da Steam (`topsellers`, `popularnew`, `popularcomingsoon`, as mesmas da descoberta, convertidas pra id da ITAD), ITAD `/stats/most-popular/v1` (a API so pagina ate o offset 500: no maximo 1.000 jogos) e ITAD `/deals/v2?sort=rank` (25 paginas de 200). So atualiza jogo que ja existe (`RepositorioJogos.atualizarRanksPorItadId`, um UPDATE com `unnest`); desde 20/09/2026, jogo fora das listas por sete dias perde o rank, somente numa coleta com todas as fontes completas; falhas parciais preservam os ausentes. A presenca e registrada em games.rank_updated_at mesmo quando o numero do rank nao muda. Primeira rodada: 5.555 jogos nas listas, 5.345 com rank novo (Baldur's Gate 3 = 1, Cyberpunk = 2, Elden Ring = 3). Limite: jogo que ainda nao tem pagina na Steam nem aparece nas listas da ITAD (GTA VI em 09/2026) fica sem rank; a busca por relevancia cobre esse caso.

**Incidente: `rank_updated_at` faltando em producao (22/09/2026).** O commit que introduziu a expiracao (20/09/2026) ja veio com `backend-java/sql/catalogo/001_validade_ranking.sql` (`ALTER TABLE games ADD COLUMN IF NOT EXISTS rank_updated_at ...`), mas a migration **nunca foi aplicada na VM** antes do deploy do codigo que passou a usa-la — job falhou com `BadSqlGrammarException` a cada rodada por dois dias, sem perda de dado (a transacao inteira da rollback, entao o rank so ficou parado no ultimo valor bom). Aplicada manualmente via SSH (`docker exec oferta-games-catalogo-db psql -U catalogo -d catalogo -c "ALTER TABLE ..."`, ver `backend-java/sql/catalogo/README.md`).

**Causa raiz, nao so o sintoma:** o banco do catalogo, diferente do Supabase, nao tem aplicacao automatica de migration (nao passa pelo MCP nem por nenhum passo do CI/CD) — o pipeline builda e reinicia o container do backend, mas nunca roda SQL contra `CATALOG_DATABASE_URL`. Uma migration em `backend-java/sql/catalogo/` so vira efeito se alguem lembrar de rodar na mao, na ordem certa, antes do deploy que depende dela — exatamente a mesma classe de risco que ja existe pras migrations do Supabase (ver "Migrations Supabase"), so que sem o lembrete automatico. **Checklist antes de publicar** ganhou um item por causa disso.
- **Rodada pulada tenta de novo (25/11/2026):** o agendamento bate a cada 5 min (`ranking-retry-delay-ms`) e a `RodadaDiaria` so roda quando as 24h (`ranking-delay-ms`) venceram; continua rodando ~2 min depois de cada boot. Se for **pulada** (trava ocupada), tenta na batida seguinte; antes so voltava 24h depois. Rodada com **erro** espera as 24h inteiras, pra nao repetir chamadas e avisos de WhatsApp. `ServicoExecucaoColeta` agora registra no log (INFO) toda coleta pulada, de qualquer tipo; antes sumia sem rastro.

### Recoleta de jogo live-service (12/09/2026)

Jogo que recebe conquista nova depois da nossa coleta (Dead by Daylight e afins) ficava desatualizado pra sempre: as duas condicoes acima, de proposito, nunca trazem de volta um jogo ja coletado. O sintoma aparecia no bloco **Conquistas recentes** do perfil — a conquista desbloqueada nao tinha linha em `game_achievements`, entao vinha sem icone e com nome derivado do `api_name` ("New achievement 334 3"). Medido na epoca: DBD tinha 303 conquistas no catalogo e 311 no esquema da Steam.

O gatilho e `ServicoConexoesSteam.conquistasRecentes`: quando alguma conquista recente **nao tem linha no catalogo**, ele chama `ServicoConquistasSobDemanda.agendarPreenchimentoCompleto(appIds)`, que roda `ServicoCatalogo.preencherTudoDoJogo` — exatamente o que o botao de admin "Preencher tudo agora" faz (metadados Steam forcados + detalhes + conquistas). Refaz o jogo inteiro e nao so as conquistas porque quem ganhou conquista nova normalmente tambem tem capa/descricao/review novos.

Nao passa pela fila de `listarPendentesConquistas` — aquela fila e so pra jogo que nunca foi coletado. Dois freios, porque o gatilho e leitura de perfil e repete muito:

- a trava `emAndamento` (`Set<Long>` concorrente, compartilhada com a coleta por pagina de jogo), pra visitas simultaneas nao duplicarem o trabalho;
- **intervalo minimo de 12h por jogo** (`INTERVALO_MINIMO`, cache em memoria por `steam_app_id`). Necessario porque conquista oculta/removida nao existe nem no esquema da Steam: sem o intervalo, jogo assim seria refeito em cada visita ao perfil, pra sempre. Reiniciar o backend limpa o cache e libera um preenchimento extra por jogo — barato e aceitavel.

Roda no `executorColetaManual`, fora da requisicao, e nunca lanca: e efeito colateral de uma leitura.

**Icone da conquista vinha de um caminho legado** (12/09/2026): `GetSchemaForGame` devolve a URL do icone em `steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/{appId}/{hash}.jpg`, mas a Steam migrou a arte pra `shared.fastly.steamstatic.com/community_assets/images/apps/...` — **mesmo hash, caminho diferente**. O caminho legado continua servindo arte antiga, entao o problema aparecia so nas conquistas novas: 404 no legado, 200 no novo. Medido nos dois casos e nos hosts `fastly`/`akamai` antes de mudar; a propria pagina `steamcommunity.com/stats/{appId}/achievements/` usa o caminho novo. Como `game_achievements.icon_url` guarda so `{appId}/{hash}.jpg` (511.319 linhas, zero absolutas), a correcao foi trocar o prefixo em `IconeConquista.expandir` — conserta todas de uma vez, sem migration. `compactar` passou a aceitar os dois caminhos, pra quando a API comecar a mandar o novo. Efeito colateral bom: o caminho novo devolve a arte em 256px, contra 64px do legado.

No frontend, o `(error)` da `<img>` do bloco cai no mesmo fallback `🏅` do `iconeUrl` null (`iconesConquistaIndisponiveis`, mesma tecnica de `capasSteamIndisponiveis`) — foi o que revelou esse bug e continua como rede de seguranca pra troca de CDN futura.

**Nome da conquista tambem tinha bug** (12/09/2026): `GetPlayerAchievements` ja e chamado com `l=brazilian` e devolve o nome oficial no campo `name`, mas `ClienteSteamWeb.buscarConquistas` ignorava o campo e derivava o titulo do `api_name` **sempre**. Conquista de `api_name` generico virava titulo lixo. Agora usa `name` e so cai no derivado se a Steam nao mandar. O titulo fica gravado em `steam_user_achievements.title` e e reescrito na proxima sincronizacao (o upsert tem `SET title = EXCLUDED.title`); na exibicao, `conquistasRecentes` prefere o `display_name` do catalogo, entao o preenchimento completo tambem conserta o nome sem depender de resync.

**A coleta roda fora da requisicao** e a resposta traz `coletando: true` quando a lista veio vazia *porque a coleta acabou de ser disparada* — e nao porque o jogo nao tem conquistas. So nesse caso o frontend reconsulta, uma vez, 5s depois (`game-detail.ts`, `carregarConquistas`). Sem esse sinal a alternativa seria tentar de novo em todo jogo de lista vazia: uma requisicao desperdicada por visita, na maioria dos jogos.

**Efeito colateral bom do SSR:** como o servidor renderiza a pagina e nisso ja chama `/conquistas`, a coleta costuma comecar antes do navegador pedir os dados — medido, a aba aparece **no primeiro frame, com uma unica requisicao**. A nova tentativa vira rede de seguranca pra quando a Steam demora, nao o caminho normal.

Pra testar de novo: apagar as linhas de `game_achievements` do jogo e zerar `achievements_checked_at`. Sao dados derivados da Steam, recolhidos sozinhos na visita seguinte.

### "Placar de precos": revisao visual (24/11/2026)

Saiu de uma avaliacao do front (tipografia padrao, texto de 9-11px, cinza sem contraste, nome de loja cortado no celular, capas em branco enquanto carregavam, cantos com 10 valores).

- **Celular, tabela de ofertas** (`game-detail.scss`, ate 640px): duas linhas por loja (loja inteira + preco de hoje; embaixo desconto, preco riscado e "Ver oferta"). Antes o nome era cortado ("Microso..."). Sem desconto, o "—"/preco riscado nao aparece.
- **Contraste:** `--text-muted` `#64748b` -> `#7b8aa1` (5,5:1 no fundo, 5,1:1 no card, 4,5:1 no card em hover; antes 4,1 e 3,7).
- **Escala:** nenhum texto abaixo de 12px (93 declaracoes subidas); **tres cantos** (`--border-radius-xs` 6, `-sm` 10, `--border-radius` 16; 190 declaracoes trocadas).
- **Cores por papel:** `--color-purple` (que era azul) virou `--color-action` (so acao); verde = preco/economia; `--color-warn` (ambar) = acima do menor preco.
- **Fontes:** Barlow Condensed (h1, h2 e precos, numeros tabulares) + Figtree (texto), no lugar da Inter; a condensada parece menor, entao precos de card/carrossel/tabela/rank e titulos de secao ganharam uns px (regras globais em `styles.scss`).
- **Medidor de preco** (`components/medidor-preco/`, conta em `leitura-medidor.ts` com spec): barra do menor ao maior preco dos 90 dias com a marca no preco de hoje; verde no minimo ou ate 10% acima, ambar acima disso, "Preco estavel" quando variou menos de 1%. Na caixa de compra da pagina do jogo e no destaque da home (no lugar de "Menor em 90 dias"; no celular o destaque nao mostra, como ja nao mostrava o grafico). **Cards do catalogo ficaram de fora:** as listas da API nao trazem min/max de 90 dias; exigiria mudanca no backend.
- **Capas carregando:** enquanto a `FadeImagem` deixa a capa invisivel, o espaco mostra o brilho de skeleton (`:has(> img.capa-fade:not(.carregada))`).
- **Toque:** links do rodape 32px (44px em tela de toque), "Ver mais" 40px e "Atualizar precos" 44px em tela de toque, "Ver oferta" 32px no celular.
- Verificado local em 375px e 1440px nas paginas publicas: sem rolagem lateral nem texto abaixo de 12px. Os avisos `NG0100` do catalogo e da pagina do jogo em modo de desenvolvimento ja existiam antes (conferido com o codigo original).

### Mais Vendidos como placar (25/11/2026)

- **Bug corrigido:** a pagina chamava `GET /games` com a ordem padrao `rank` (= destaque por MAIOR DESCONTO entre os populares): os 40 itens tinham 85-95% off e eram a mesma lista do Catalogo "Mais relevantes" (provavel causa do "rastreada, mas nao indexada" no Search Console). Agora usa popularidade de verdade.
- **API nova `GET /api/games/populares?regiao=`** (`ControladorPopulares`/`ServicoPopulares`/`RepositorioPopulares`, cache de catalogo): 100 jogos (sem DLC) em ordem de popularidade, cada um com o resumo do catalogo + `minimo90d`/`maximo90d` (conta o preco que ja valia no comeco da janela, porque `price_history` so grava quando muda; so a regiao pedida; ignora preco 0) + `variacao`/`novoNoRanking`.
- **Movimento no ranking:** tabela `rank_diario(dia, game_id, posicao)` (migracao `backend-java/sql/catalogo/007_rank_diario.sql`, **aplicar no catalogo**). O `ServicoRankingJogos` grava a foto do dia (500 posicoes) depois de atualizar o ranking e poda >30 dias; a seta compara com a foto mais antiga dos ultimos 7 dias (sem foto anterior, nada aparece; mesma posicao tambem nao). Sem a tabela o backend segue funcionando, so sem setas (falha vira aviso no log).
- **Pagina:** subtitulo diz a origem (Steam mais vendidos + popularidade ITAD, nao sao vendas nossas); podio dos 3 primeiros; placar com posicao, movimento, capa, loja, preco, regular, desconto, medidor compacto e botao de monitorar (`components/botao-monitorar/`); "Gratis" pra preco 0; filtros no navegador sobre os 100 (Todos, Em promocao, No menor preco, Ate R$ 50/US$ 10, Gratis; podio so em "Todos", posicao original mantida). Regras em `pages/best-sellers/placar.ts` com spec. No celular, sem a capa pequena e nome em ate 2 linhas.
- **Medidor:** a partir do dobro do minimo, o texto vira "Ja custou R$ X em 90 dias" ("356% acima" confundia; vale tambem na pagina do jogo e no destaque da home).
- **Testes:** `ServicoPopularesTest`, `PopularesPostgresTest` (SQL real; roda com `TEST_CATALOGO_JDBC` num Postgres local com o schema ate a 007, banco VAZIO porque o `CatalogoPostgresTest` assume isso), `placar.spec.ts`.
- **Rodar local com dados reais sem tocar em producao:** cluster temporario com o PostgreSQL 17 instalado (`initdb` numa pasta temporaria), schema de `sql/catalogo/`, recorte copiado por `COPY ... TO STDOUT` (so leitura), `DATABASE_URL` num banco local vazio com `coleta_status`/`sync_locks`, agendador desligado.
- **Cache proprio do placar (26/11/2026):** os populares sairam do `CACHE_CATALOGO` pro `CACHE_POPULARES`. Montar o placar chama `RepositorioJogos.listar` (cacheado no catalogo) e um calculo `sync = true` nao pode gravar no mesmo cache que esta calculando: deu `IllegalStateException: Recursive update` (503 por ~30s depois de um deploy; so estoura quando as duas chaves caem na mesma posicao do mapa). **Regra:** cache montado a partir de outro cache tem nome proprio. O `ServicoAquecimentoCache` agora limpa e aquece o placar (BR e US) junto com os outros. Teste que forca a colisao: `ServicoPopularesCacheTest`.

## Gratuitos por tempo limitado e secao da Epic (03/12/2026)

- **Brinde x sempre gratis:** `GET /api/deals/gratuitos` (`RepositorioDescontos.listarGratuitosTemporarios`) traz so a oferta que custa zero **e tem preco normal**; free-to-play e pacote de skin (preco normal zero) ficam de fora. Um por jogo, Epic primeiro. Endpoint proprio porque o `/deals/top` corta em 200 por popularidade e um brinde pouco conhecido sumia.
- **Aba Gratuitos:** so brinde de verdade desta semana (ultimos 10 dias): "Gratis na Epic esta semana" no topo e "Outros gratuitos" abaixo. Sempre gratuitos sairam da aba.
- **Home, "Gratis da semana":** brindes dos ultimos 10 dias (Epic primeiro) e, pra completar ate 15, free-to-play populares de `GET /api/deals/gratuitos/populares` (sem preco normal em loja nenhuma), por decisao do dono. A janela depende de `offers.updated_at` ser "mudou em" (issue #92) e tira dado velho (havia um item da Steam parado desde julho).
- **Limite:** nao temos a data em que o brinde acaba.
- **Auditoria no dia da publicacao:** aviso `GHSA-549f-4rpc-3rw9` no `spring-web` 6.2.19 (XSS em `Errors` com escape HTML). Nao se aplica (API so JSON, sem data binding nem view); excecao ate 10/01/2027 no `backend-java/osv-scanner.toml`. Correcao OSS so no Spring 7.

## Performance do backend (revisao de 02/12/2026)

Relatorio completo em `docs/revisao-performance-backend-2026-12-02.md` (so leitura; sem achado urgente). Issues #91 a #94.

- **Diagnostico (#91, no ar desde 02/12):** `catalogo-db` sobe com `pg_stat_statements` e `log_min_duration_statement=500ms`, sem valores de parametros no log e com rotacao (10 MB x 3). O deploy nao recria o container do banco: mudanca no servico `catalogo-db` do compose exige `docker compose -f deploy/oracle/compose.yml up -d --no-deps catalogo-db` na mao. Ver o que pesa: `SELECT calls, round(total_exec_time) ms, left(query,100) FROM pg_stat_statements ORDER BY total_exec_time DESC LIMIT 15;`
- **Ofertas (#92):** a rodada de precos fazia `DELETE` + `INSERT` de todas as ofertas ITAD do lote. Agora apaga so as que nao vieram na resposta e o upsert so reescreve linha que mudou (preco, preco normal, moeda, url ou cupom). Consequencia: `offers.updated_at` passa a ser "mudou em", nao "conferido em" (ninguem lia). A contagem de ofertas no painel continua sendo as processadas. Medido na primeira rodada: 5.990 ofertas processadas, 0 inserts, 0 deletes, 471 updates.
- **Jogos parecidos (#93):** cache proprio `jogosParecidos` (1000 entradas, 15 min), limpo junto com o do catalogo depois de cada rodada.
- **Teto de consulta (#94, resolvido em 04/12/2026):** 15 s nos dois pools, ajustavel por `STATEMENT_TIMEOUT_SEGUNDOS` (vazio, invalido ou < 1 = 15). Base: ~48h de `pg_stat_statements` no catalogo (02/12 23:44 a 04/12 23:25 UTC): consulta mais lenta do app 5,7 s, nenhuma do app acima de 15 s; so o `COPY` do backup (ate 24,6 s) passou disso, e ele roda no `pg_dump`, fora do pool. Como foi aplicado (`ConfiguracaoBancoDados`):
  - **Catalogo (Postgres direto, sem pooler):** `options=-c statement_timeout=15000` na conexao do pool; quem corta e o servidor.
  - **Supabase (pooler Supavisor em modo transaction):** sem timeout de sessao, de proposito. Nesse modo cada transacao pode cair numa conexao diferente do Postgres, entao `SET statement_timeout`/`connectionInitSql` nao fica na conexao certa (e pode vazar pra de outro cliente), e o `options` de inicio de conexao nao tem garantia de ser repassado. O teto aqui e do driver: `JdbcTemplate.setQueryTimeout(15)`, usado tambem pelos `JdbcClient` (vale pros dois pools). Passado o tempo, o pgjdbc manda um pedido de cancelamento ao servidor.
  - **Limites:** o timeout do driver depende do pooler repassar o cancelamento (nao testado contra o Supavisor; se nao repassar, a consulta segue no servidor ate o teto do proprio Supabase, mas a aplicacao ja recebeu o erro e solta a conexao). Num `batchUpdate` o teto do driver vale pro lote inteiro (as ofertas vao de 100 em 100, milissegundos cada). Quem cria `JdbcTemplate` proprio fica fora do teto do driver (hoje so o `ProntidaoBanco`, que ja usa 3 s).
- **Achados da mesma leitura (48h):** o maior consumo total e o "parecidos por id" (33 mil chamadas, media 125 ms, 4.160 s em 48h). Cinco consultas de lista rodam juntas a cada ~5 min com media de ~1,2 s (provavel refresh do cache da home, nao confirmado).
- **#92 conferido em producao (48h):** 4,2 mi upserts de oferta, so 8,7% gravaram; o `DELETE` das que sumiram apagou 564 ofertas.
- **Timeout do catalogo em 07/12/2026 20:31 BRT (corrigido):** `GET /api/games` com `sort=discount&type=dlc` estourou os 15 s do `statement_timeout`. Contexto: cache frio logo depois do deploy green (23:22 UTC) e uma rajada de 121 SSR do IP 104.164.173.60 (via Cloudflare), cada combinacao de filtro/pagina pagando a consulta cheia na VM de **1 vCPU**. Causa (medida em `.investigacao-timeout/explain-1..4`): o caminho nao pre-paginado de `RepositorioJogos.listar` fazia `games LEFT JOIN offers` + `GROUP BY` com `ARRAY_AGG(... ORDER BY)`, ordenando todas as linhas do join com colunas largas (`title`, `cover_url`, `slug`) em 2 workers paralelos, com 10-16 MB de sort em disco por worker (`work_mem` 4 MB). Com a VM calma ~1 s; sob a rajada, mais de 15 s.
  - **Reescrita (`sqlMelhorOferta`):** CTE `melhor_oferta AS MATERIALIZED` com `DISTINCT ON (game_id)` so com colunas estreitas (`game_id, id, price, regular_price`), escolhendo a mesma oferta de antes (menor preco, empate pelo menor `id`); join com `games`; filtros de preco/desconto viram `WHERE` sobre `m.min_price`/`m.regular_price`; `LIMIT/OFFSET`; e so entao `store_name`/`url` buscados pela PK para as linhas da pagina (posicao preservada por `ROW_NUMBER() OVER ()` sobre o subselect ordenado). Caminho pre-paginado intocado.
  - **Por que nao a versao "obvia":** a CTE sem `MATERIALIZED` era empurrada pros workers paralelos e cada um refazia o sort das ~171 mil ofertas BR (todos+discount: 2,1 s e 14.900 blocos temp, pior que a antiga). `store_name`/`url` como subconsulta no `SELECT` rodavam tambem nas linhas puladas pelo `OFFSET` (4.004 buscas na pagina 167) e a estimativa de custo inflada ligava o JIT (+450 ms). Tambem medidos e descartados: LATERAL top-1 por jogo (3,1 s) e `MIN(ARRAY[...])` com HashAggregate (~1 s so sem paralelismo).
  - **Antes/depois em producao** (EXPLAIN ANALYZE dentro de `BEGIN READ ONLY`, um por vez, 08/12 ~02:47 UTC, rodada com a VM calma; arquivos `.investigacao-timeout/explain-novo-*` e `explain-antigo-*-agora`): games+discount 1.243 -> 823 ms; dlc+discount 763 -> 885 ms (igual, dentro do ruido); todos+discount 1.467 -> 941 ms; dlc+discount pagina 167 (offset 3980) 819 -> 766 ms; preco max 50 com ordenacao padrao 6.279 -> 2.779 ms (VM ja carregando). Numa segunda rodada com a VM mais ocupada a nova ganhou em todas (1,4-2,4 s contra 1,7-3,1 s). **Temp escrito:** 1.909-5.896 -> 1.387 blocos nas variantes por desconto e 5.894 -> 3.588 no preco max 50. O que sobra de custo e CPU de dois filtros que nao mudaram: o regex de loja bloqueada em cada oferta (~300 ms) e os `LIKE` nos titulos (~200 ms).
  - **Indice descartado:** um indice `offers(game_id, price, id)` tiraria o sort que sobrou (~6,7 MB, ~100 ms), mas `offers` tem churn alto (cada rodada de precos reescreve ofertas) e o indice pesaria em toda sincronizacao. Nao foi criado nem escrito como migration.
  - **Testes:** `CatalogoMelhorOfertaPostgresTest` (Postgres local, `TEST_CATALOGO_JDBC`) roda a SQL antiga, copiada literal, contra a nova no mesmo banco em ~45 cenarios (ordenacoes discount/price_asc/price_desc/rank/popularity, tipo game/dlc, plataforma pc/xbox, lojas preferidas, regiao US, faixa de preco, desconto minimo, busca) e na paginacao; empates entre jogos sem preco nos sorts por preco sao comparados como conjunto (o Postgres ja devolvia empate em ordem arbitraria antes). `offers.price` e `NOT NULL`, entao "oferta com preco nulo" nao existe; `regular_price` nulo e jogo sem oferta estao cobertos. Observacao: plataforma `pc` so exclui xbox/playstation/psn, entao oferta da "Microsoft Store" conta como pc (comportamento antigo, mantido).

## Seguranca

### Busca com chaves dava 500 (07/12/2026)

`GET /api/games/search?q={search_term_string}` estourava `IllegalArgumentException: Not enough variable values available to expand 'search_term_string'`. O `ClienteItad.buscarJogos` punha o termo do usuario direto no `queryParam`, e o `UriBuilder` trata `{...}` como variavel do template. O texto e o placeholder do `SearchAction` do JSON-LD da home (`/busca?q={search_term_string}`, `frontend/src/app/services/seo.ts`), que robos chamam literalmente; o JSON-LD esta certo e fica. Corrigido:

- **Valor externo em URI sempre como variavel:** `queryParam("title", "{titulo}").build(Map.of(...))`. Assim chaves, `&` e `+` vao codificados (antes `&` e `+` tambem vazavam pra query da ITAD). Mesmo padrao no `buscarInfoJogo` e no `NotificadorWhatsapp` (mensagem pode ter titulo de jogo ou texto de erro). Regra pra codigo novo com `RestClient`: nunca concatenar nem passar dado de fora direto no `queryParam`/`uri(String)`.
- **Falha da ITAD na busca responde lista vazia** (com aviso no log) em vez de 500, e o termo enviado e o ja normalizado/cortado (`ParametrosPublicos.busca`).
- Testes: `ClienteItadTest` (reproduz o erro com o codigo antigo) e `ServicoCatalogoTest.falhaNaITADDuranteABuscaRespondeVazioEmVezDeEstourar`.

### Revisao de seguranca e performance (01/12/2026)

Auditoria de leitura (cabecalhos, codigo do backend/front, compose, VM) mais Lighthouse mobile. Os plugins Claude Security e backend-performance-review foram instalados, mas as skills deles nao carregaram nessa sessao (nem pra um subagente): a analise foi manual. Os achados viraram as issues #72 a #89 (confirmado x "do relatorio do subagente, a confirmar" esta escrito em cada uma).

- **Corrigido no codigo:** galeria do jogo baixava as capturas da Steam em 1920x1080 (7,6 MB); agora miniaturas `116x65` (~6 KB), `srcset` com `600x338` (~94 KB) na principal e no fundo desfocado (`pages/game-detail/miniatura-steam.ts`, #72). `logo.png` de 119 KB para 34 KB (360x100, #73). `X-Powered-By` desligado no `server.ts` (#74). `/.well-known/security.txt` publicado (arquivo em `frontend/public/.well-known/`, regra no Caddyfile; o `Expires` vence em **01/12/2027**, renovar antes, #75). O Caddy nao recebe mais o `.env` (`env_file` removido do compose, #78).
- **Nao mexer sem pensar:** `/actuator/readiness` e chamado de fora pelo deploy e pelo Monitoramento, bloquear no Caddy quebra os dois (#84). No catalogo a presenca de qualquer query muda o HTML (noindex), entao normalizar a chave do cache de HTML precisa manter um marcador de "query desconhecida" (#81).
- **VM (01/12/2026, autorizado):** `rpcbind` desligado e mascarado (porta 111 fechada, #77). Backend sem root (uid 10001), `cap_drop: ALL`, `no-new-privileges` e `mem_limit: 1400m`; `catalogo-db` com `oom_score_adj: -500` (o OOM do host mata os outros antes do banco) (#80). **Armadilha:** volume nomeado antigo mantem o dono antigo; o `anexos_contato` foi entregue ao uid 10001 a mao (`chown 10001:10001 /var/lib/docker/volumes/oferta-games_anexos_contato/_data`), senao o backend nao grava anexo. Volume novo herda o dono da pasta da imagem. **VM reiniciada uma vez em 02/12/2026 00:07 UTC (#76):** voltou em 28 s, kernel 6.17.0-1018 -> 7.0.0-1017-oracle, containers subiram sozinhos (`restart: unless-stopped` + docker habilitado) e o site/API responderam em ~42 s. Limpeza do Docker depois do deploy (nunca antes: apagar o cache do Maven deixa o build do deploy bem mais lento): ~2 GB liberados. **Risco aberto (#90):** os backups diarios (`backup.sh`, 04:00 UTC) so existem no disco da VM; falta configurar `BACKUP_RCLONE_REMOTE`.
- **`idx_offers_game_id` fica (#89, nao e redundante na pratica):** 1,34 bilhao de usos. A unica `(game_id, source, store_name, region)` tambem comeca por `game_id`, mas tem 28 MB contra 9 MB e o planner prefere o menor; dropar empurraria as consultas mais quentes pro indice maior no unico vCPU.
- **Ja estava bom:** CSP/HSTS/nosniff/XFO, comparacao em tempo constante da `X-Sync-Key`, limitador por IP no backend, SSH so por chave, ufw, CORS correto em producao (valor conferido no container), toda rota `/api/admin/**` e `/api/conta` exige o usuario do token.

### RLS: a chave do Supabase e publica, e o RLS e a unica barreira (01/09/2026)

A chave anon do Supabase e **publica por design** — vai no bundle do frontend e qualquer visitante extrai em segundos. Ela nao e segredo; quem protege os dados e o Row Level Security.

Ate 01/09/2026 o RLS estava **desligado nas 28 tabelas** do schema `public`. Verificado com a propria chave do bundle: dava pra **ler** `profiles`, `favorites`, `steam_connections`, `xbox_connections`, `steam_library_games`, `price_notifications` e `profile_collections`, e **escrever/apagar** em `favorites`, `profiles` e `price_history`. Um `DELETE` sem filtro apagaria os jogos monitorados de todos os usuarios, ou o historico de preco dos 110k jogos.

**Agora todas tem RLS ligado e nenhuma policy** (`backend-java/sql/20260901_rls_todas_tabelas.sql`). A ausencia de policy e o desenho, nao um passo esquecido:

- o frontend **nunca** acessa tabela direto — so `supabase.auth.*` (sessao) e `supabase.storage.*` (avatares); todo dado passa pelo backend Java. Nao existe caso legitimo de acesso pela API publica, entao negar tudo e o correto, e evita escrever policy por tabela (trabalhoso e sujeito a erro);
- o backend nao e afetado porque conecta por JDBC como `postgres`, dono das 28 tabelas, e **dono ignora RLS**. **Nunca usar `FORCE ROW LEVEL SECURITY`**: passaria a valer pro dono tambem e derrubaria a API inteira;
- o linter do Supabase passa a apontar `rls_enabled_no_policy` (nivel INFO) nas 28 tabelas. E esperado. O que nao pode reaparecer e o `rls_disabled_in_public`, que e ERROR.

Se algum dia o frontend precisar ler uma tabela direto, **a policy vem junto** — nao desligue o RLS.

`storage.objects` (bucket `avatars`): escrita, atualizacao e remocao restritas a pasta do proprio usuario (`foldername[1] = auth.uid()`). **Leitura mudou em 13/09/2026** (`sql/20260913_storage_leitura_propria_pasta.sql`, issue #30): havia uma policy de SELECT pra `public` que deixava qualquer um, so com a chave anon, **listar o bucket inteiro** — e cada pasta e o UUID de um usuario (verificado: a listagem anonima devolvia as pastas). Bucket publico nao precisa de SELECT pra servir arquivo por URL, entao a policy virou "usuario logado lista a propria pasta" (usada pela exclusao de conta). Conferido depois: avatar, banner e imagem de bloco seguem com 200; listagem anonima devolve `[]`.

**Ao testar escrita no PostgREST:** um `204` **nao** prova que a escrita passou — ele responde 204 mesmo afetando 0 linhas. So `Prefer: return=representation` e conclusivo: devolve as linhas afetadas, ou `[]` se o RLS bloqueou.

### O que ja estava certo

- **Admin validado no servidor** (`Administradores.exigir`, por UID; desde 13/09/2026 a lista vem de `ADMIN_USER_IDS`, com o UID antigo como padrao). O `adminGuard` do frontend e so cosmetico — quem protege e o backend.
- **Sem IDOR**: nenhum endpoint aceita `userId` vindo do cliente; e sempre derivado do token.
- **Sem SQL injection**: as interpolacoes em `comum/` usam constantes do codigo (alias literal, regex fixa), e `ordenarPor()` e um `switch` com `default`, entao `sort` arbitrario cai no padrao.
- `auth.users` (e-mails e hashes de senha) nao e exposta pelo PostgREST.
- Dependencias do frontend sem vulnerabilidade conhecida (`npm audit`).

### Limite de requisicoes e cache de token (01/09/2026)

**`FiltroLimiteRequisicoes`** — janela fixa de 1 minuto por IP, com dois tetos:

| | Limite/min | Por que |
|---|---:|---|
| Escrita (POST/PUT/PATCH/DELETE) | 30 | So parte de navegador real, entao pode ficar perto do uso humano |
| Leitura (GET/HEAD/OPTIONS) | 600 | **Precisa acomodar o SSR** |

O teto de leitura alto nao e frouxidao: o SSR na Vercel chama esta API para renderizar cada pagina, e todas essas chamadas saem de um punhado de IPs da Vercel. Um limite de navegador em GET derrubaria o site sob trafego normal — nao o atacante.

**Token do SSR (13/09/2026, issue #21).** O SSR manda `X-SSR-Token` (`SSR_API_TOKEN`, so no servidor: interceptor em `configuracao/token-ssr.ts`, provido so no `AppServerModule`, nunca no bundle do navegador). Token valido (comparacao em tempo constante) usa um balde proprio de 6.000/min. **O limite de navegador (120/min) so aperta depois que o backend VE o SSR mandando token valido nos ultimos 15 min** — antes disso segue o 600 de sempre. Isso elimina a armadilha de ordem de configuracao (VM com token e Vercel sem ele derrubaria o proprio SSR) e, se a Vercel perder a variavel, o limite volta a afrouxar sozinho. O valor fica em `deploy/oracle/.env` na VM e precisa ser o mesmo na Vercel.

Detalhes que nao sao obvios:

- **Usa a ultima entrada de `X-Forwarded-For`, nao a primeira.** O Caddy *anexa* o peer real ao que veio na requisicao, entao um cliente consegue plantar valores no inicio da lista — mas nunca no fim. Ler a primeira entrada deixaria qualquer um trocar de identidade a cada request e furar o limite por completo. Coberto por teste.
- **A recusa repete o `Access-Control-Allow-Origin`** (so para origem que ja esta na lista permitida). O CORS do Spring e aplicado no handler, depois dos filtros, entao uma resposta cortada no filtro sairia sem ele e o navegador reportaria "erro de CORS" no lugar do 429 — escondendo o motivo real.
- **Nao protege login**: a autenticacao vai direto do navegador para o Supabase, sem passar pelo backend. Forca bruta de senha e limitada pelo Supabase, nao aqui.
- Estado em memoria, por instancia. Basta para uma VM so; com mais de uma, o limite efetivo viraria a soma e seria preciso contador compartilhado.

**Cache de validacao de token** (`ServicoAutenticacao`) — 60s, chaveado pelo **hash SHA-256** do token. Antes era uma chamada ao Supabase por requisicao autenticada.

- O hash existe porque o id do usuario em cache nao serve para se autenticar, mas o token sim: guardar so o hash evita manter credencial reutilizavel viva em memoria, onde um dump de heap a pegaria pronta.
- **So o sucesso e cacheado.** Falha nao entra de proposito: como toda falha e indistinguivel — inclusive "Supabase fora do ar" —, cachear negativo faria uma instabilidade de um segundo virar um minuto de usuarios deslogados. O custo e que token invalido sempre bate no Supabase; quem contem enxurrada disso e o limite de requisicoes, nao o cache.
- Risco aceito: um token continua valido por ate 60s depois de invalidado. E pequeno porque o token de acesso ja e um JWT de ~1h — sair da conta nao o revoga de imediato de qualquer forma. Subir muito esse valor inverte a conta.

### Preparacao pro lancamento (13/09/2026)

Resultado da auditoria de ponta a ponta (issues #15 a #30). Cada item tem o detalhe na propria issue; aqui fica o que muda o jeito de trabalhar no codigo.

- **Erros 4xx chegam na tela** (`TratadorErrosApi`): o Spring omitia o `reason` das `ResponseStatusException`, entao nenhuma mensagem de validacao aparecia pro usuario. Agora sai `{"status": 400, "error": "..."}` — **o texto do `reason` e lido pelo usuario**: escreva em pt-BR, com acento, dizendo o que corrigir. 5xx continua sem detalhe. No frontend, `mensagemDaApi(erro, padrao)`.
- **Parametros publicos normalizados antes do cache** (`ParametrosPublicos`) e **teto de consultas pesadas simultaneas** (`LimiteConsultasPesadas`) — ver "Parametros normalizados e topo unico" na API.
- **Filtros de catalogo sem regex de alternativas** (`TermosSql`): regex `(a|b|c)` custa ~30 µs/linha no Postgres. Lista nova de termos bloqueados vai nas listas das classes, nunca num regex.
- **Blocos do perfil validados no servidor** (`ValidadorBlocos`): gradiente so no formato do editor, imagem so do bucket do proprio usuario (URL externa ja gravada no bloco continua valendo), limites de texto e links.
- **Moderacao**: `profile_reports` + `profiles.blocked_at`, denuncia com login, painel no `/admin/coleta`.
- **Exclusao de conta** (`RepositorioConta`): apaga `auth.users` e as tabelas SEM cascade. **Tabela nova com dado de usuario: ou FK com `ON DELETE CASCADE` pra `auth.users`, ou entra em `RepositorioConta.TABELAS_SEM_CASCADE`.**
- **Steam OpenID**: alem da assinatura, confere `op_endpoint`, `return_to` (com o `state` deste login) e `claimed_id == identity`.
- **CSP no SSR** (`server.ts`): aplicada so com `object-src/base-uri/form-action/frame-ancestors`; a politica completa vai em `Content-Security-Policy-Report-Only`. Integracao nova que carrega script/estilo/iframe de outro dominio: conferir o console e ajustar a Report-Only antes de promover.
- **`GET /error` direto responde 404** (antes 500 com status 999).

### Repositorio publico (18/09/2026)

O repositorio foi revisado pra virar publico (portfolio). Conferido: os segredos reais de producao (`.env` da VM) comparados um a um com os 533 commits, as 32 issues com comentarios, os PRs e os logs do GitHub Actions — nenhum aparece. O que e publico de proposito: URL do site e da API, URL e chave `anon` do Supabase (vao no navegador; a protecao e o RLS) e o e-mail de contato. A chave `anon` do projeto Supabase antigo tambem esta no historico, mas o projeto foi apagado (o dominio nem resolve). Tirado nessa revisao: o UID do admin (agora so em `ADMIN_USER_IDS`) e caminhos locais do computador do dono.

Regras daqui pra frente: valor de segredo so em `.env` da VM, segredos do GitHub e variaveis da Vercel; `.env.example` so com valor ficticio; nada de UID, e-mail pessoal ou caminho local em codigo, doc ou issue; backups ficam em `backups-locais/` (ignorado pelo Git).

### E-mails de conta e recuperacao de senha (15/09/2026)

- **SMTP provisorio**: o Supabase so libera editar os templates com SMTP proprio. Enquanto nao ha dominio, o envio sai pelo Gmail `ofertagamescontato@gmail.com` (senha de app, configurada pelo dono no painel; limite de ~500 e-mails/dia do Gmail). Rate limit de e-mails do Supabase Auth em **60/h** (padrao 30). Na migracao pro dominio (#19/#20), trocar por Resend/Brevo com `nao-responda@dominio`.
- **Templates** em pt-BR com a identidade do site: `supabase/email-templates/` (confirmar cadastro, redefinir senha, link de acesso, trocar e-mail, convite, codigo). Gerados por `gerar.mjs` a partir de um layout unico — editar la e colar de novo no painel (passo a passo e assuntos no README da pasta). Logo e links apontam pra `SITE` do script: trocar na migracao do dominio.
- **Link de recuperacao nao vira login**: o link do e-mail cria sessao (e assim que o Supabase deixa trocar a senha). `AuthService` marca a recuperacao como pendente (`localStorage`, sobrevive a F5) no evento `PASSWORD_RECOVERY` e, enquanto pendente, qualquer navegacao volta pra `/redefinir-senha`. Saidas: salvar a senha nova ou "Prefiro sair e entrar com a senha atual" (logout). Antes dava pra abrir o link e navegar logado sem nunca definir senha.
- **E-mail de contato** nos textos legais: o mesmo Gmail provisorio (`EMAIL_CONTATO` em `configuracao/contato.ts`), junto com o Fale conosco como canal do titular. Trocar por `contato@dominio` na migracao.

### Pendencias conhecidas

- **Protecao de senha vazada desligada** no Supabase Auth (conferido pelo advisor em 04/12/2026): toggle no painel, cruza a senha escolhida com a base do HaveIBeenPwned. E do lado do Supabase, nao do codigo (issue #20).
- **Rate limiting nao cobre login**, porque o login nao passa pelo backend (ver acima).
- Os demais itens em aberto estao em "Estado e Proximos Passos".

### Armadilha do SSR zoneless (13/09/2026)

Pagina que faz `await` antes da chamada HTTP precisa de `PendingTasks`, senao o servidor entrega a pagina antes dos dados (aconteceu no perfil: o `await supabase.auth.getSession()` nao era rastreado, issue #22).

## Estrutura de Codigo

```text
backend-java/
  Dockerfile
  pom.xml
  sql/
  src/main/java/com/ofertagames/backend/
    acessos/             estatisticas do Umami para o admin
    administracao/       status e disparo manual de coleta
    alertas/             aviso por WhatsApp
    atividadesperfil/    atividade recente do perfil
    avaliacoesjogo/      reviews do Oferta Games
    autenticacao/        Bearer token Supabase
    comum/               regras compartilhadas (DLC, lojas bloqueadas, cache, regiao)
    configuracao/        CORS, bancos, HTTP e limite de requisicoes
    conexoes/            Steam OpenID + Xbox OAuth (OpenXBL) e sincronizacao
    conta/               exclusao de conta
    contato/             Fale conosco e anexos
    descontos/           home, melhores descontos e gratuitos
    erros/               registro de erros do site
    favoritos/           Jogos Monitorados
    favoritosperfil/     favoritos pessoais
    colecoesperfil/      colecoes ("Minhas Listas") de jogos
    instantgaming/       preco extra da Instant Gaming via scraping (sem API)
    itad/                cliente da IsThereAnyDeal
    jogos/               catalogo, busca, detalhe e refresh
    notificacoes/        alertas de preco
    perfis/              perfil publico, avatar e blocos
    saude/               health e readiness
    sincronizacao/       scheduler, ITAD e locks
    sitemap/             sitemap.xml (indice + paginas de jogos)
    steam/               metadados Steam de catalogo

frontend/src/
  server.ts              entrypoint Express do SSR (@angular/ssr)
  app/
    components/          topbar, menu principal, rodape, cards, carrosseis e grafico
    guards/               auth.guard
    pages/                home, catalog, game-detail, profile, settings,
                          public-profile, editar-blocos (/perfil/blocos),
                          favorites/monitorados, login, search e outras
    services/             API, Auth, Supabase, tema, preferencias,
                          favoritos, favoritos pessoais, perfis,
                          perfil-blocos (metadados dos blocos) e SEO
```

Convencao obrigatoria no backend: classes, pacotes, metodos e variaveis em portugues. Marcas e contratos JSON podem manter termos externos, por exemplo ITAD, Steam, Bearer, `coverUrl` e `minPrice`.

### Documentacao de codigo (Javadoc / TSDoc)

O objetivo e que quem abre um arquivo pela primeira vez entenda **por que** ele existe e onde estao as pegadinhas — nao descrever o que a assinatura ja diz. Documentacao redundante nao e neutra: ela envelhece (parametro renomeado, comportamento mudado) e afunda os comentarios que realmente importam no meio do boilerplate.

**Sempre documentar:**

- **Toda classe/interface**: o que ela resolve, e quando houver, a restricao de arquitetura que explica o desenho dela. Exemplo real: `RepositorioInstantGaming` grava direto em `offers`/`games` via SQL propria porque nao pode depender do pacote `jogos` (dependencia circular com `ServicoCatalogo`).
- **Metodo com contrato nao-obvio**, ou seja quando existe pelo menos um destes:
  - **unidade ou formato** que a assinatura nao revela (`minutos` vs `segundos`, centavos vs reais, timestamp em UTC);
  - **efeito colateral** fora do retorno (grava historico, registra atividade, dispara notificacao, invalida cache);
  - **caso vazio/limite/erro** relevante pro chamador (retorna lista vazia vs 404, o que acontece quando nao ha oferta, o que acontece dentro do cooldown);
  - **invariante que o chamador precisa respeitar** (precisa ter chamado X antes, nao pode rodar concorrente, espera lote de no maximo N);
  - **decisao deliberada que parece bug** — sempre com o porque (ex: upsert em vez de DELETE+INSERT por causa do cascade; `prepareThreshold=0` por causa do pooler do Supabase).

**Nao documentar:** getters/setters, `record`, DTOs, construtores triviais e CRUD direto cujo nome ja diz tudo (`remover(usuarioId, jogoId)`). Javadoc que so repete a assinatura e ruido e nao deve ser adicionado.

**Clausula SQL sem comentario nao e clausula redundante.** Licao de 12/09/2026: o `NOT EXISTS` das consultas de pendencia de conquistas foi removido como "redundante" porque o carimbo `achievements_checked_at` parecia cobrir o caso. Nao cobria — o carimbo so e gravado quando o esquema da Steam vem vazio, entao era o `NOT EXISTS` que tirava da fila o jogo coletado com sucesso. Resultado: 13.614 jogos voltaram a ser considerados pendentes e cada visita a pagina de um jogo ja coletado refazia a busca do esquema na Steam. Antes de remover uma condicao que "parece" duplicada, cheque quem grava a outra ponta dela — e, ao restaurar, deixe o comentario explicando por que ela existe (foi o que foi feito).

**Formato:**

- Portugues, igual ao resto do backend. Sem acento e aceitavel (o codebase ja e assim).
- `@param`/`@return` **so quando agregam** informacao alem do nome — unidade, formato, o que significa `null`, faixa valida. Nao escrever `@param jogoId o id do jogo`.
- `@throws` quando a excecao faz parte do contrato (ex: `JogoSemItadException`).
- Comentario `//` dentro do metodo continua sendo o lugar certo pra explicar um trecho especifico (uma linha de SQL, um truque de CSS). Javadoc e pro contrato; `//` e pro trecho. O projeto ja usa bem esse estilo — manter.

No frontend a mesma regra vale com TSDoc (`/** ... */`), aplicada principalmente a services e aos componentes com logica nao-trivial (posicionamento calculado, change detection manual, workaround de SSR). Template e SCSS continuam com `//`/`<!-- -->` quando precisar.

**Como aplicar:** todo arquivo tocado por uma mudanca deve sair dela documentado conforme essa regra. O backfill do que ja existe esta rastreado em issue propria, com escopo nos arquivos que concentram a logica dificil — nao e pra sair documentando os 108 arquivos de uma vez.

## Assets e Tema

- Cor principal: `#29A8E0`.
- PNGs de perfil em `frontend/public/`: `horas-jogadas.png`, `conquistas.png`, `biblioteca.png`, `jogos-favoritos.png` e `jogos-monitorados.png`, com variantes por tema quando existentes.
- Logos de lojas/plataformas em `frontend/public/store-logos/` e `frontend/public/platform-logos/`.
- `store-brand.ts` resolve icones de loja e plataforma no frontend.

## Estado e Proximos Passos

Atualizado em 08/12/2026. O detalhe de cada recurso esta nas secoes acima; aqui fica so o resumo. Item resolvido sai da lista de abertos.

### No ar

- Catalogo, busca (siglas e relevancia), pagina do jogo com ofertas, cupons, historico de 90 dias, detalhes, reviews, conquistas e jogos parecidos.
- Home, Mais Vendidos (placar) e Gratuitos (brindes por tempo limitado, Epic em destaque).
- Portugues e ingles (`/en`), precos em real e dolar.
- Coletas agendadas no backend: precos ITAD, metadados e detalhes da Steam, conquistas, descoberta de jogos, ranking diario e Instant Gaming.
- Contas (Supabase Auth), Jogos Monitorados com meta e notificacao, perfis publicos com blocos, colecoes, favoritos e platinados, Steam e Xbox.
- Recuperacao de senha, exclusao de conta, Privacidade e Termos, denuncia e bloqueio de perfil, Fale conosco com anexos e resposta no site.
- Admin: coletas, moderacao, mensagens, erros e acessos (Umami).
- Operacao: VM Oracle unica (blue-green no backend), CI antes do deploy, auditoria OSV, monitoramento com issue de alerta, issue `erro` automatica por erro novo do backend (liga com `GITHUB_ISSUES_TOKEN`), aviso por WhatsApp, backup diario, log de acesso e bloqueio de robos.
- Migracao concluida: Render e Vercel nao sao mais usados, e so existe o projeto Supabase `oferta-games-sp`.

### Aberto (issues do GitHub)

| Issue | Assunto | Situacao |
|---|---|---|
| #90 | Backups so no disco da propria VM | adiado pelo dono em 02/12 |
| #88 | LCP da Home e acessibilidade | a investigar |
| #79 | Anexo anonimo no Fale conosco | decisao de produto |
| #81 a #87 | Endurecimentos de baixa prioridade (cache do SSR, token invalido, cursor, readiness, SSRF, alertas, CORS) | a confirmar antes de mexer; #84: bloquear o readiness quebraria deploy e monitoramento |
| #32 | Eneba | aguardando resposta do afiliado |

### Aberto fora das issues

- **Jogo sem classificacao some das listas "so jogos":** `ClassificadorDlc.filtroApenasJogosSql` descarta `is_dlc` nulo (3.335 jogos, 269 com ranking, em 03/12). Corrigido so no endpoint de free-to-play; falta em descontos `type=game` e lancamentos.
- **Dono:** desligar a integracao Git da Vercel (deixa PR vermelho) e depois revisar `frontend/vercel.json` e `frontend/api/`; ligar a protecao de senha vazada no Supabase; trocar o SMTP e o e-mail de contato provisorios (Gmail) pelos do dominio.
- **Excecoes do OSV** vencem em 10/01/2027; o `tar` inteiro esta ignorado ate la.
- **SEO:** paginacao do catalogo com links, paginas por genero/plataforma/loja e BreadcrumbList; remedir a indexacao por volta de 21/12/2026.
- **Perfil:** o modo de edicao na pagina (ajuste de imagem) nao tem layout de celular; levar pro `/perfil/blocos` o recorte, o gradiente e a cor global; avisar de rascunho nao salvo; platinados Xbox nao persistem a ordem.
- **Dependabot:** PR #71 (Angular 21.2.x) aberto; PR #58 (jsoup) ficou obsoleto.

## Checklist antes de Publicar

1. Conferir `git status --short` e nunca reverter mudancas do usuario.
2. Para frontend: `cd frontend; npm.cmd test -- --watch=false; npm.cmd run i18n:verificar; npm.cmd run build`.
3. Para backend: `cd backend-java; mvn -o test`. Nao ha `mvn` no PATH desta maquina nem `mvnw` no repo; usar o Maven baixado pelo wrapper em `%USERPROFILE%\.m2\wrapper\dists\apache-maven-3.9.12\<hash>\bin\mvn.cmd`. Os testes com Postgres real so rodam com `TEST_CATALOGO_JDBC` (ver `backend-java/sql/catalogo/README.md`).
4. Conferir se uma migration nova precisa ser aplicada antes do deploy — **nos dois bancos**: Supabase (`backend-java/sql/`, aplicada via MCP) e o catalogo na VM (`backend-java/sql/catalogo/`, **sem aplicacao automatica nenhuma** — precisa SSH manual, ver `backend-java/sql/catalogo/README.md`; foi exatamente esquecer essa segunda parte que derrubou o job de ranking por dois dias em 22/09/2026, ver "Ranking de popularidade").
5. Conferir CORS quando uma rota `PUT`, `PATCH` ou `POST` nova for adicionada.
6. Validar em producao: catalogo, detalhes, monitorados, perfil proprio, perfil anonimo e conexao Steam/Xbox quando afetados.
7. O deploy manual `scripts/deploy-oracle.ps1` valida a saude pela URL HTTPS publica do Caddy; a porta `8080` nao e exposta diretamente na VM.

## Regras de Seguranca e Produto

- Sem scraping de lojas ou plataformas, com uma excecao explicita: **Instant Gaming** (ver secao propria acima), porque nao tem API nem esta no ITAD e o contato oficial pedindo acesso foi negado. Qualquer nova excecao dessas deve ser decidida caso a caso, nao vira regra geral.
- Precos em real (Brasil) e dolar (EUA); nao inventar conversao de cambio no front.
- Sem exibir dados privados de perfil na rota publica.
- Nao reintroduzir sincronizacao recorrente pelo GitHub Actions.
- Nao colocar chaves do backend no frontend.
- Nao transformar favoritos pessoais em Jogos Monitorados nem o contrario.
