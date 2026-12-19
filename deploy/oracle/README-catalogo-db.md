# Banco do catálogo (`catalogo-db`) e backups

As tabelas do catálogo de jogos (`games`, `game_details`, `game_achievements`, `offers`, `price_history` e `instant_gaming_catalog`) ficam num PostgreSQL próprio, que roda como container Docker (serviço `catalogo-db` em [`compose.yml`](compose.yml)). Esse banco só tem dados de catálogo, alimentados pelas coletas agendadas, e não se liga a nenhum usuário.

Tudo que pertence a usuário (favoritos, perfil, avaliações, notificações, conexões) fica no Supabase, junto com o login.

## Backup

O [`backup.sh`](backup.sh) roda todo dia por cron e faz o seguinte:

1. Gera o `pg_dump` do catálogo e o dos dados de usuário.
2. Valida cada arquivo (tamanho mínimo e `pg_restore --list`) antes de considerá-lo bom.
3. Faz rotação: mantém os 7 mais recentes e os de domingo das últimas 5 semanas.
4. Cria os arquivos com permissão `600`, porque trazem dado pessoal.
5. Opcionalmente copia para fora do servidor (`BACKUP_RCLONE_REMOTE`) e avisa um monitor externo (`BACKUP_HEARTBEAT_URL`). As duas variáveis estão em [`.env.example`](.env.example).

Para rodar na mão: `nice -n 10 deploy/oracle/backup.sh`.

## Restaurar o catálogo

1. Suba o container vazio: `docker compose -f deploy/oracle/compose.yml up -d catalogo-db`
2. Restaure o arquivo (o dump completo, não tabela por tabela, para trazer também as sequences):
   ```bash
   docker exec -i oferta-games-catalogo-db pg_restore -U catalogo -d catalogo --no-owner --no-privileges \
     < caminho/do/catalogo_AAAAMMDD_HHMMSS.dump
   ```
3. Confira as contagens: `select count(*) from games;` e `select count(*) from pg_sequences;`
4. Suba o backend pelo script de deploy, que compila a imagem e escolhe a cor (blue/green): `FORCAR=1 bash deploy/oracle/deploy.sh`

Sem o passo 2, um `catalogo-db` novo sobe vazio e toda consulta de catálogo falha com `relation "games" does not exist`.

Detalhes de operação, da cópia externa e da restauração dos dados de usuário ficam no documento privado do projeto.
