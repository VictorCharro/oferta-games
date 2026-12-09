#!/usr/bin/env bash
# Testa as decisoes do deploy blue-green (deploy/oracle/deploy.sh) sem VM e sem Docker: troca
# "docker" e "git" por versoes falsas que registram cada chamada e respondem conforme o cenario,
# e confere o que o script mandou fazer. Roda na CI (job "deploy"). Uso: bash deploy/oracle/teste-deploy.sh
#
# Cobre o que nao da pra errar em producao: subir a cor nova antes de desligar a antiga, nunca
# desligar a antiga se a nova nao responde, recriar o Caddy so depois da cor nova estar de pe (na
# migracao do container unico) e so gravar o marcador do que esta publicado quando deu certo.
set -uo pipefail

RAIZ=$(cd "$(dirname "$0")/../.." && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/bin" "$TMP/vm"

# Variaveis do cenario com prefixo TESTE_ de proposito: o deploy.sh tem variaveis proprias
# (SAUDAVEL, por exemplo), e um nome igual exportado aqui seria sobrescrito por ele.
cat > "$TMP/bin/docker" <<'EOF'
#!/usr/bin/env bash
echo "docker $*" >> "$TESTE_LOG"
case "$1" in
  ps)
    nome=$(echo "$*" | sed -n 's/.*name=^\([^$]*\)\$.*/\1/p')
    for r in $TESTE_RODANDO; do [ "$r" = "$nome" ] && echo "id-$nome"; done ;;
  inspect) echo "$TESTE_FRONT_SAUDE" ;;
  exec)
    cor=$(echo "$*" | sed -n 's#.*http://backend-\([a-z]*\):8080.*#\1#p')
    [ "$TESTE_SAUDAVEL" = "$cor" ] && echo '{"status":"UP"}' || exit 1 ;;
esac
exit 0
EOF
cat > "$TMP/bin/git" <<'EOF'
#!/usr/bin/env bash
echo "git $*" >> "$TESTE_LOG"
case "$1" in
  rev-parse) echo "sha-novo" ;;
  diff)
    filtros=$(echo "$*" | sed -n 's/.* -- //p')
    for f in $TESTE_MUDOU; do for p in $filtros; do case "$f" in "$p"*) echo "$f";; esac; done; done ;;
esac
exit 0
EOF
printf '#!/usr/bin/env bash\nexit 0\n' > "$TMP/bin/sleep"
chmod +x "$TMP/bin/"*
sed "s#^cd /opt/oferta-games#cd \"$TMP/vm\"#" "$RAIZ/deploy/oracle/deploy.sh" > "$TMP/deploy.sh"
sed "s#^cd /opt/oferta-games#cd \"$TMP/vm\"#" "$RAIZ/deploy/oracle/deploy-frontend.sh" > "$TMP/deploy-frontend.sh"

FALHAS=0
LOG="$TMP/log.txt"

# rodar <rodando> <saudavel> <mudou> <marcador> [forcar]
rodar() {
  : > "$LOG"
  if [ -n "$4" ]; then echo "$4" > "$TMP/vm/.deployed-sha"; else rm -f "$TMP/vm/.deployed-sha"; fi
  TESTE_LOG="$LOG" TESTE_RODANDO="$1" TESTE_SAUDAVEL="$2" TESTE_MUDOU="$3" FORCAR="${5:-0}" \
    PATH="$TMP/bin:$PATH" bash "$TMP/deploy.sh" > "$TMP/saida.txt" 2>&1
  CODIGO=$?
}

falhar() { echo "  FALHOU: $1"; FALHAS=$((FALHAS + 1)); }
tem() { grep -qF -- "$1" "$LOG" || falhar "esperava '$1'"; }
nao_tem() { ! grep -qF -- "$1" "$LOG" || falhar "nao esperava '$1'"; }
# "a" acontece antes de "b" no log
antes() {
  local la lb
  la=$(grep -nF -- "$1" "$LOG" | head -1 | cut -d: -f1)
  lb=$(grep -nF -- "$2" "$LOG" | head -1 | cut -d: -f1)
  { [ -n "$la" ] && [ -n "$lb" ] && [ "$la" -lt "$lb" ]; } || falhar "esperava '$1' antes de '$2'"
}
marcador() { [ "$(cat "$TMP/vm/.deployed-sha" 2>/dev/null)" = "$1" ] || falhar "marcador deveria ser '$1'"; }
codigo() { [ "$CODIGO" = "$1" ] || falhar "exit deveria ser $1, foi $CODIGO"; }

echo "Migracao do container unico pro blue-green"
rodar "oferta-games-backend" blue "deploy/oracle/Caddyfile deploy/oracle/compose.yml" sha-velho
codigo 0; marcador sha-novo
tem "docker build --build-arg APP_VERSAO=sha-novo -t oferta-games-backend:blue"
tem "/actuator/readiness"
antes "--force-recreate backend-blue" "--force-recreate caddy"
antes "--force-recreate caddy" "docker stop -t 30 oferta-games-backend"
tem "docker rm oferta-games-backend"
tem "docker tag oferta-games-backend:blue oferta-games-backend:green"

echo "Blue no ar, backend mudou: sobe green, desliga blue"
rodar "oferta-games-backend-blue" green "backend-java/X.java" sha-velho
codigo 0; marcador sha-novo
tem "docker build --build-arg APP_VERSAO=sha-novo -t oferta-games-backend:green"
antes "--force-recreate backend-green" "stop -t 30 backend-blue"
nao_tem "--force-recreate caddy"
tem "docker tag oferta-games-backend:green oferta-games-backend:blue"

echo "Green no ar, so frontend mudou: nada e tocado"
rodar "oferta-games-backend-green" "" "frontend/src/x.ts" sha-velho
codigo 0; marcador sha-novo
nao_tem "docker build"; nao_tem "stop"; nao_tem "--force-recreate"

echo "So o Caddyfile mudou: recria o Caddy e mantem o backend"
rodar "oferta-games-backend-green" "" "deploy/oracle/Caddyfile" sha-velho
codigo 0
tem "--force-recreate caddy"; nao_tem "docker build"; nao_tem "stop"

echo "Versao nova nao sobe: a antiga continua no ar e o deploy falha"
rodar "oferta-games-backend-blue" "" "backend-java/X.java" sha-velho
codigo 1; marcador sha-velho
tem "stop -t 30 backend-green"
nao_tem "stop -t 30 backend-blue"
nao_tem "docker tag"

echo "Nada rodando: sobe blue"
rodar "" blue "" sha-velho
codigo 0
tem "--force-recreate backend-blue"; nao_tem "stop -t 30"

echo "Deploy manual forcado (FORCAR=1) sem mudanca"
rodar "oferta-games-backend-green" blue "" sha-velho 1
codigo 0
antes "--force-recreate backend-blue" "stop -t 30 backend-green"

# --- Front (deploy-frontend.sh, migracao da Vercel em 10/11/2026) ---

# release <sha> [completo]: cria frontend-dist/releases/<sha> como o workflow deixaria, sempre mais
# novo que os anteriores (a poda ordena pela data da pasta)
NUM_RELEASE=0
release() {
  mkdir -p "$TMP/vm/frontend-dist/releases/$1/browser" "$TMP/vm/frontend-dist/releases/$1/server"
  NUM_RELEASE=$((NUM_RELEASE + 1))
  touch -d "@$((1700000000 + NUM_RELEASE * 100))" "$TMP/vm/frontend-dist/releases/$1"
  echo "chunk-$1" > "$TMP/vm/frontend-dist/releases/$1/browser/chunk-$1.js"
  [ "${2:-completo}" = "completo" ] && echo "bundle" > "$TMP/vm/frontend-dist/releases/$1/server/server.mjs"
  return 0
}
# rodar_front <sha> <saude do container>
rodar_front() {
  : > "$LOG"
  TESTE_LOG="$LOG" TESTE_FRONT_SAUDE="$2" PATH="$TMP/bin:$PATH" bash "$TMP/deploy-frontend.sh" "$1" > "$TMP/saida.txt" 2>&1
  CODIGO=$?
}
atual() { [ "$(readlink "$TMP/vm/frontend-dist/current")" = "releases/$1" ] || falhar "current deveria apontar pra releases/$1"; }

rm -rf "$TMP/vm/frontend-dist"
echo "Front: release novo saudavel entra no ar, acumula os estaticos e poda os antigos"
release r1; rodar_front r1 healthy; codigo 0; atual r1
release r2; rodar_front r2 healthy; codigo 0; atual r2
release r3; rodar_front r3 healthy; codigo 0; atual r3
release r4; rodar_front r4 healthy; codigo 0; atual r4
tem "--no-deps --force-recreate frontend"
[ -f "$TMP/vm/frontend-dist/site/chunk-r1.js" ] && [ -f "$TMP/vm/frontend-dist/site/chunk-r4.js" ] || falhar "site/ deveria acumular os estaticos de todos os deploys"
[ ! -d "$TMP/vm/frontend-dist/releases/r1" ] || falhar "o release mais antigo (r1) deveria ter sido podado"
[ -d "$TMP/vm/frontend-dist/releases/r2" ] && [ -d "$TMP/vm/frontend-dist/releases/r4" ] || falhar "os 3 ultimos releases deveriam ficar"

echo "Front: container novo nao fica saudavel, volta pro release anterior e o deploy falha"
release r5
rodar_front r5 unhealthy; codigo 1
atual r4
[ "$(grep -cF -- '--no-deps --force-recreate frontend' "$LOG")" = "2" ] || falhar "esperava recriar o container duas vezes (novo, depois o anterior)"

echo "Front: release incompleto nao mexe em nada"
release r6 incompleto
rodar_front r6 healthy; codigo 1
atual r4
nao_tem "--force-recreate"

if [ "$FALHAS" -gt 0 ]; then
  echo "$FALHAS verificacao(oes) falharam. Saida do ultimo cenario:"
  cat "$TMP/saida.txt"
  exit 1
fi
echo "Deploy blue-green e front: todos os cenarios OK."
