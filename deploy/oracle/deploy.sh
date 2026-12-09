#!/usr/bin/env bash
# Deploy do backend na VM Oracle, com blue-green (16/10/2026). Unica fonte da logica de deploy:
# roda tanto pelo workflow .github/workflows/deploy-oracle.yml quanto pelo deploy manual
# scripts/deploy-oracle.ps1. Quem chama ja fez o "git pull" (assim roda sempre a versao NOVA deste
# arquivo). FORCAR=1 recria o backend mesmo sem mudanca.
#
# Os comentarios abaixo contam os incidentes que moldaram cada passo; nao remover sem ler.
set -euo pipefail
FORCAR=${FORCAR:-0}
cd /opt/oferta-games

# A referencia e o que ESTA PUBLICADO (marcador gravado no fim de um deploy bem
# sucedido), nao o HEAD do checkout: o git pull pode ter trazido um commit de backend
# que nunca virou imagem - foi o que aconteceu em 12/09/2026, quando um deploy falhou no
# meio, deixou a VM no commit novo com a imagem velha, e o deploy seguinte comparou
# HEAD-antes com HEAD-depois, viu "nada de backend mudou" e pulou. Sem marcador, trata
# como primeiro deploy e publica.
# Pasta do site (migracao da Vercel, 10/11/2026), montada pelo Caddy e pelo container "frontend".
# Criada aqui, por quem tem permissao: se ela nao existir quando o Docker sobe o Caddy, o Docker a
# cria como root e o deploy-frontend.sh (usuario ubuntu) nao consegue escrever nela.
mkdir -p frontend-dist/site frontend-dist/releases

MARCADOR=.deployed-sha
PUBLICADO=$(cat "$MARCADOR" 2>/dev/null || true)
DEPOIS=$(git rev-parse HEAD)
ANTES=${PUBLICADO:-}

COMPOSE="docker compose -f deploy/oracle/compose.yml"
# O Caddyfile mudou desde o que esta publicado? (Decisao propria, separada da do backend:
# mudar so o Caddyfile nao precisa reiniciar a API, e vice-versa.)
CADDY_MUDOU=0
if [ -z "$ANTES" ] || [ -n "$(git diff --name-only "$ANTES" "$DEPOIS" -- deploy/oracle/Caddyfile)" ]; then
  CADDY_MUDOU=1
fi

recriar_caddy() {
  # Recria o container em vez de recarregar: o Caddyfile entra por bind mount de
  # ARQUIVO, que aponta pro inode. O git pull escreve um arquivo novo e renomeia, entao
  # o container continua vendo o antigo e um 'caddy reload' rele o arquivo velho - foi o
  # que aconteceu em 12/09/2026 (host com a config nova, container sem). Recriar custa
  # ~1s de indisponibilidade e so acontece quando o Caddyfile muda, que e raro. Os
  # certificados ficam no volume caddy_data, entao nada e reemitido.
  echo "Caddyfile mudou: recriando o Caddy."
  $COMPOSE up -d --no-deps --force-recreate caddy
}

rodando() { [ -n "$(docker ps --filter "name=^$1\$" --filter status=running -q)" ]; }

# Cor no ar. "legado" = o container unico de antes do blue-green (oferta-games-backend),
# que so existe ate o primeiro deploy com este script.
COR_ATIVA=""
if rodando oferta-games-backend-blue; then COR_ATIVA=blue
elif rodando oferta-games-backend-green; then COR_ATIVA=green
elif rodando oferta-games-backend; then COR_ATIVA=legado
fi

# Recria o backend quando: foi pedido na mao, nenhuma cor esta de pe, ou mudou algo que
# entra na imagem/no servico.
MOTIVO=""
if [ "$FORCAR" = "1" ]; then
  MOTIVO="deploy manual"
elif [ -z "$ANTES" ]; then
  MOTIVO="sem marcador do que esta publicado"
elif [ -z "$COR_ATIVA" ]; then
  MOTIVO="backend fora do ar"
elif [ "$COR_ATIVA" = "legado" ]; then
  MOTIVO="migracao pro blue-green"
elif [ -n "$(git diff --name-only "$ANTES" "$DEPOIS" -- backend-java/ deploy/oracle/compose.yml)" ]; then
  MOTIVO="mudanca em backend-java/ ou compose.yml"
fi

if [ -z "$MOTIVO" ]; then
  [ "$CADDY_MUDOU" = "1" ] && recriar_caddy
  echo "Backend inalterado entre $ANTES e $DEPOIS - cor $COR_ATIVA mantida no ar."
  echo "Reiniciar a API a cada push de frontend mataria a coleta em andamento a toa,"
  echo "entao so se mexe quando precisa."
else
  # BLUE-GREEN (16/10/2026, ver compose.yml). A versao nova sobe na cor PARADA enquanto a
  # antiga continua atendendo; a antiga so desliga depois que a nova responde. Nenhum
  # segundo fora do ar, e um backend que nao sobe nunca chega a receber trafego.
  if [ "$COR_ATIVA" = "blue" ]; then NOVA=green; else NOVA=blue; fi
  echo "Publicando backend ($MOTIVO): cor no ar '${COR_ATIVA:-nenhuma}', versao nova em '$NOVA'."

  # Compila direto na marca da cor nova. A antiga segue rodando com a imagem dela: a
  # marca so muda de dono, o container ativo nao e tocado.
  docker build --build-arg "APP_VERSAO=$(git rev-parse --short HEAD)" -t "oferta-games-backend:$NOVA" backend-java
  $COMPOSE up -d --no-deps --force-recreate "backend-$NOVA"

  # Espera a cor nova passar /actuator/readiness, que verifica os dois bancos e o schema.
  # O Caddy conserva /health como liveness; schema obrigatorio e validado antes de abrir HTTP.
  # Pergunta DE DENTRO do Caddy, que esta na mesma rede e tem wget: o backend nao
  # expoe porta pro host. O </dev/null impede o docker exec de ler a entrada padrao: um
  # comando que le stdin ja engoliu o resto de um script de deploy (12/09/2026). Ate 2 min: o boot e ~9s sozinho, mas na CPU unica da
  # VM, dividindo com a cor antiga, demora mais.
  SAUDAVEL=0
  PRAZO=$((SECONDS + 120))
  for i in $(seq 1 60); do
    if [ "$SECONDS" -ge "$PRAZO" ]; then break; fi
    if docker exec oferta-games-caddy wget -qO- -T 10 "http://backend-$NOVA:8080/actuator/readiness" </dev/null 2>/dev/null | grep -q UP; then
      SAUDAVEL=1
      echo "backend-$NOVA respondeu (tentativa $i)."
      break
    fi
    sleep 2
  done

  if [ "$SAUDAVEL" != "1" ]; then
    # A cor antiga continua no ar, intacta. Desliga a nova (que pode estar aceitando
    # conexao sem responder direito) e falha o deploy sem gravar o marcador.
    echo "backend-$NOVA nao ficou saudavel em 2 min. Desligando ela; '${COR_ATIVA:-nenhuma}' segue no ar."
    docker logs --tail 80 "oferta-games-backend-$NOVA" || true
    $COMPOSE stop -t 30 "backend-$NOVA"
    exit 1
  fi

  # O Caddy so e recriado agora, com a cor nova JA de pe: na migracao do container unico
  # pro blue-green, o Caddyfile novo so conhece as cores e nao pode entrar antes delas.
  [ "$CADDY_MUDOU" = "1" ] && recriar_caddy

  # Desliga a antiga com o shutdown gracioso: termina o que esta atendendo, recusa
  # conexao nova (o Caddy repete na cor nova, ver lb_try_duration) e devolve a trava de
  # coleta no @PreDestroy. "stop" e nao "rm": parada pelo deploy, a cor nao volta sozinha
  # num reboot da VM (restart: unless-stopped).
  case "$COR_ATIVA" in
    blue|green) $COMPOSE stop -t 30 "backend-$COR_ATIVA" ;;
    legado) docker stop -t 30 oferta-games-backend && docker rm oferta-games-backend ;;
  esac

  # As duas marcas passam a apontar pra versao nova: se a cor parada for ligada depois
  # (um "docker compose up -d" na mao), ela sobe com o codigo atual, nunca com o antigo.
  OUTRA=$([ "$NOVA" = "blue" ] && echo green || echo blue)
  docker tag "oferta-games-backend:$NOVA" "oferta-games-backend:$OUTRA"
  $COMPOSE ps

  # Cada build deixa a imagem anterior sem tag e mais cache de build: em 13/09/2026 eram
  # ~20 GB recuperaveis num disco de 48 GB (issue #29). Imagem sem uso sai sempre; cache
  # de build so o de mais de 72h, pra camada de dependencias do Maven continuar sendo
  # reaproveitada e o proximo build nao baixar tudo de novo.
  docker image prune -f
  docker builder prune -f --filter until=72h
fi

# So grava o marcador no fim: com set -e, qualquer falha acima deixa o marcador no
# commit anterior e o proximo deploy refaz o trabalho em vez de pular achando que ja foi.
echo "$DEPOIS" > "$MARCADOR"
