package com.ofertagames.backend.conta;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exclusao definitiva da conta (LGPD, art. 18 — issue #17).
 *
 * <p>Apagar {@code auth.users} leva junto, por {@code ON DELETE CASCADE}, perfil, blocos, favoritos,
 * colecoes, avaliacoes, votos, notificacoes e atividades. <b>Mas nao tudo</b>: as tabelas abaixo nao
 * tem FK com {@code auth.users} (conferido no banco em 13/09/2026) e ficariam orfas, com SteamID,
 * biblioteca e horas jogadas de quem pediu pra sair. Por isso sao apagadas explicitamente, na mesma
 * transacao — se qualquer DELETE falhar, nada e apagado.
 *
 * <p>ServicoExclusaoConta remove os bytes pela API Storage antes de apagar o usuario.
 * O marcador account_deletions bloqueia uploads inclusive de JWTs ainda nao expirados.
 *
 * <p><b>Ao criar tabela nova com dado de usuario</b>: ou ela ganha FK com cascade pra
 * {@code auth.users}, ou entra nesta lista.
 */
@Repository
class RepositorioConta {
  /**
   * Ordem importa pouco (nao ha FK entre elas e auth.users), mas steam_connections vem antes de
   * auth.users por clareza: o cascade dela leva steam_library_games, steam_game_achievements,
   * steam_user_achievements e, por tabela, profile_steam_favorites e profile_collection_items.
   */
  static final List<String> TABELAS_SEM_CASCADE = List.of(
      "steam_auth_states",
      "steam_connections",
      "xbox_library_games",
      "xbox_connections",
      "profile_platinum_order");

  private final JdbcClient jdbc;

  RepositorioConta(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional
  public void iniciarExclusao(String usuarioId) {
    // Mesmo lock da policy de upload: aguarda escritas em andamento antes de bloquear.
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:usuario, 0))")
        .param("usuario", usuarioId).query().singleRow();
    jdbc.sql("INSERT INTO public.account_deletions(user_id) VALUES (CAST(:usuario AS uuid)) ON CONFLICT DO NOTHING")
        .param("usuario", usuarioId).update();
  }

  List<String> listarArquivos(String usuarioId) {
    // Somente metadados; a remocao dos bytes e feita pela API. Inclui qualquer subpasta.
    return jdbc.sql("""
        SELECT name FROM storage.objects
        WHERE bucket_id = 'avatars' AND starts_with(name, :prefixo)
        ORDER BY name LIMIT 1000
        """).param("prefixo", java.util.UUID.fromString(usuarioId) + "/").query(String.class).list();
  }

  @Transactional
  public void excluir(String usuarioId) {
    if (!listarArquivos(usuarioId).isEmpty()) throw new IllegalStateException("Limpeza de arquivos pendente");
    for (String tabela : TABELAS_SEM_CASCADE) {
      // Nome da tabela vem da lista fixa acima, nunca de request.
      jdbc.sql("DELETE FROM public." + tabela + " WHERE user_id = CAST(:usuario AS uuid)")
          .param("usuario", usuarioId)
          .update();
    }
    jdbc.sql("DELETE FROM auth.users WHERE id = CAST(:usuario AS uuid)")
        .param("usuario", usuarioId)
        .update();
  }
}
