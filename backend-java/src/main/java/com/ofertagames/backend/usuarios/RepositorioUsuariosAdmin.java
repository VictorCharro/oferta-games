package com.ofertagames.backend.usuarios;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Leitura (somente) de contas e perfis para a aba Usuarios do admin. */
@Repository
class RepositorioUsuariosAdmin {
  private final JdbcClient jdbc;

  RepositorioUsuariosAdmin(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  record Contadores(long total, long hoje, long seteDias, long trintaDias, long ativos7Dias,
      long emailNaoConfirmado, long perfisPublicos, long perfisPrivados, long comSteam) {}

  record CadastroDia(LocalDate dia, long total) {}

  record Usuario(String id, String email, String provedor, String handle, String nome, Boolean publico,
      Instant criadoEm, Instant ultimoLogin, boolean emailConfirmado, boolean steamConectada, long favoritos) {}

  Contadores contadores() {
    return jdbc.sql("""
        SELECT
          (SELECT count(*) FROM auth.users) AS total,
          (SELECT count(*) FROM auth.users WHERE created_at >= now() - interval '1 day') AS hoje,
          (SELECT count(*) FROM auth.users WHERE created_at >= now() - interval '7 days') AS sete,
          (SELECT count(*) FROM auth.users WHERE created_at >= now() - interval '30 days') AS trinta,
          (SELECT count(*) FROM auth.users WHERE last_sign_in_at >= now() - interval '7 days') AS ativos,
          (SELECT count(*) FROM auth.users WHERE email_confirmed_at IS NULL) AS nao_confirmado,
          (SELECT count(*) FROM public.profiles WHERE is_public) AS publicos,
          (SELECT count(*) FROM public.profiles WHERE NOT is_public) AS privados,
          (SELECT count(*) FROM public.steam_connections) AS com_steam
        """)
        .query((rs, i) -> new Contadores(rs.getLong("total"), rs.getLong("hoje"), rs.getLong("sete"),
            rs.getLong("trinta"), rs.getLong("ativos"), rs.getLong("nao_confirmado"), rs.getLong("publicos"),
            rs.getLong("privados"), rs.getLong("com_steam")))
        .single();
  }

  List<CadastroDia> cadastrosPorDia(int dias) {
    return jdbc.sql("""
        SELECT d::date AS dia, count(u.id) AS total
        FROM generate_series((now() AT TIME ZONE 'America/Sao_Paulo')::date - (:dias - 1), (now() AT TIME ZONE 'America/Sao_Paulo')::date, interval '1 day') d
        LEFT JOIN auth.users u ON (u.created_at AT TIME ZONE 'America/Sao_Paulo')::date = d::date
        GROUP BY d ORDER BY d
        """)
        .param("dias", dias)
        .query((rs, i) -> new CadastroDia(rs.getDate("dia").toLocalDate(), rs.getLong("total")))
        .list();
  }

  List<Usuario> listar(String busca, int limite, int deslocamento) {
    return jdbc.sql("""
        SELECT u.id::text AS id, u.email, u.raw_app_meta_data->>'provider' AS provedor,
               p.handle, p.display_name, p.is_public, u.created_at, u.last_sign_in_at,
               (u.email_confirmed_at IS NOT NULL) AS confirmado,
               EXISTS (SELECT 1 FROM public.steam_connections s WHERE s.user_id = u.id) AS steam,
               (SELECT count(*) FROM public.profile_favorites f WHERE f.user_id = u.id) AS favoritos
        FROM auth.users u
        LEFT JOIN public.profiles p ON p.user_id = u.id
        WHERE (:busca = '' OR u.email ILIKE '%' || :busca || '%' OR p.handle ILIKE '%' || :busca || '%'
               OR p.display_name ILIKE '%' || :busca || '%')
        ORDER BY u.created_at DESC
        LIMIT :limite OFFSET :deslocamento
        """)
        .param("busca", busca)
        .param("limite", limite)
        .param("deslocamento", deslocamento)
        .query((rs, i) -> new Usuario(rs.getString("id"), rs.getString("email"), rs.getString("provedor"),
            rs.getString("handle"), rs.getString("display_name"),
            (Boolean) rs.getObject("is_public"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("last_sign_in_at") == null ? null : rs.getTimestamp("last_sign_in_at").toInstant(),
            rs.getBoolean("confirmado"), rs.getBoolean("steam"), rs.getLong("favoritos")))
        .list();
  }
}
