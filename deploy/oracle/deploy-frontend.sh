#!/usr/bin/env bash
# Publica o build do front (SSR do Angular) na VM Oracle. Migrado da Vercel em 10/11/2026.
#
# Quem chama e o workflow .github/workflows/deploy-oracle.yml, DEPOIS de ele compilar o Angular no
# runner (a VM tem 1 vCPU: compilar aqui travaria a API) e mandar o resultado pra
# /opt/oferta-games/frontend-dist/releases/<sha>/ (pastas browser/ e server/). Uso: deploy-frontend.sh <sha>
#
# Layout em frontend-dist/ (fora do git, ver .gitignore):
#   releases/<sha>/   build completo (server/server.mjs e browser/). Guarda as 3 ultimas.
#   current           link pra releases/<sha> em uso; o container "frontend" roda de la.
#   site/             estaticos de TODOS os deploys juntos, servidos direto pelo Caddy. Os arquivos com
#                     hash no nome nao conflitam entre versoes: quem estava com a aba aberta durante um
#                     deploy ainda acha os chunks da versao que carregou (sem erro de "chunk 404").
set -euo pipefail
SHA=${1:?uso: deploy-frontend.sh <sha>}
cd /opt/oferta-games

BASE=frontend-dist
REL="$BASE/releases/$SHA"
COMPOSE="docker compose -f deploy/oracle/compose.yml"

if [ ! -f "$REL/server/server.mjs" ] || [ ! -d "$REL/browser" ]; then
  echo "Release incompleto em $REL (faltou server/server.mjs ou browser/)."
  exit 1
fi
mkdir -p "$BASE/site"

# Primeiro os estaticos: quando o HTML novo sair, os chunks que ele pede ja estao no disco.
# cp -a sobrescreve os sem hash (robots.txt, logos...) e soma os com hash.
cp -a "$REL/browser/." "$BASE/site/"

ANTERIOR=$(readlink "$BASE/current" 2>/dev/null || true)
ln -sfn "releases/$SHA" "$BASE/current"

# O Umami agora recebe o trafego pelo Caddy (CLIENT_IP_HEADER: x-forwarded-for, ver compose.yml). O
# deploy.sh so recria backend e Caddy, entao e aqui que a mudanca de configuracao dele entra. Sem
# --force-recreate: o compose so recria se a configuracao mudou, e nao faz nada nos outros deploys.
$COMPOSE up -d --no-deps umami

# O Node carrega o bundle uma vez so, entao so recriando o container o codigo novo entra. O Caddy
# segura as requisicoes por ate 25s enquanto ele sobe (lb_try_duration no Caddyfile).
$COMPOSE up -d --no-deps --force-recreate frontend

STATUS=none
for _ in $(seq 1 30); do
  STATUS=$(docker inspect -f '{{.State.Health.Status}}' oferta-games-frontend 2>/dev/null || echo none)
  [ "$STATUS" = "healthy" ] && break
  sleep 2
done

if [ "$STATUS" != "healthy" ]; then
  echo "Front novo ($SHA) nao ficou saudavel em 1 min (estado: $STATUS)."
  docker logs --tail 60 oferta-games-frontend || true
  if [ -n "$ANTERIOR" ] && [ -d "$BASE/$ANTERIOR" ]; then
    echo "Voltando pro release anterior: $ANTERIOR"
    ln -sfn "$ANTERIOR" "$BASE/current"
    $COMPOSE up -d --no-deps --force-recreate frontend
  fi
  exit 1
fi
echo "Front publicado: $SHA"

# Poda: 3 releases (o SSR carrega modulos do proprio release, entao o em uso nunca sai) e estaticos
# nao tocados ha mais de 60 dias (todo build reescreve os arquivos que ainda existem, entao so o que
# nenhuma versao recente usa envelhece).
# Nunca o apontado por "current", mesmo que por algum motivo nao seja um dos 3 mais novos.
EM_USO="$BASE/$(readlink "$BASE/current")/"
ls -1dt "$BASE"/releases/*/ | tail -n +4 | { grep -vxF "$EM_USO" || true; } | xargs -r rm -rf
find "$BASE/site" -type f -mtime +60 -delete
