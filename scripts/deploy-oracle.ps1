param(
    [Parameter(Mandatory = $true)]
    [string] $ChaveSsh,

    # IP ou host da VM (o mesmo do segredo ORACLE_HOST do GitHub Actions). Fica fora do repositorio.
    [Parameter(Mandatory = $true)]
    [string] $HostOracle,
    [string] $UsuarioOracle = "ubuntu",
    [string] $UrlSaude = "https://api.ofertagames.com/actuator/health"
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path -LiteralPath $ChaveSsh)) {
    throw "Chave SSH nao encontrada: $ChaveSsh"
}

# Deploy manual: mesma logica do workflow (blue-green, sem tirar o site do ar), porque roda o mesmo
# deploy/oracle/deploy.sh. FORCAR=1 recria o backend mesmo sem mudanca, como o workflow_dispatch.
# Antes este script fazia "docker compose up -d --build" por conta propria; com o blue-green isso
# subiria as duas cores sem compilar nada (o compose nao tem mais "build:").
$comandoRemoto = @'
set -e
cd /opt/oferta-games
GIT_SSH_COMMAND='ssh -i ~/.ssh/github_actions_oracle -o IdentitiesOnly=yes' git pull --ff-only origin master
FORCAR=1 bash deploy/oracle/deploy.sh
curl -fsS --retry 6 --retry-delay 2 "__URL_SAUDE__"
'@

$comandoRemoto = $comandoRemoto.Replace('__URL_SAUDE__', $UrlSaude)
ssh -i $ChaveSsh -o IdentitiesOnly=yes "$UsuarioOracle@$HostOracle" $comandoRemoto
