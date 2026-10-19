package com.ofertagames.backend.sincronizacao;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RepositorioControleColeta {
  private final JdbcClient jdbc;

  RepositorioControleColeta(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  boolean tentarAdquirir(String nome, String token) {
    return jdbc.sql("""
        INSERT INTO sync_locks (name, locked_until, owner_token)
        VALUES (:nome, now() + interval '5 minutes', CAST(:token AS uuid))
        ON CONFLICT (name) DO UPDATE
          SET locked_until = EXCLUDED.locked_until, owner_token = EXCLUDED.owner_token
          WHERE sync_locks.locked_until <= now()
        RETURNING name
        """)
        .param("nome", nome)
        .param("token", token)
        .query(String.class)
        .optional()
        .isPresent();
  }

  boolean renovar(String nome, String token) {
    return jdbc.sql("""
        UPDATE sync_locks SET locked_until = now() + interval '5 minutes'
        WHERE name = :nome AND owner_token = CAST(:token AS uuid) AND locked_until > now()
        """).param("nome", nome).param("token", token).update() == 1;
  }

  void liberar(String nome, String token) {
    jdbc.sql("UPDATE sync_locks SET locked_until = now() WHERE name = :nome AND owner_token = CAST(:token AS uuid)")
        .param("nome", nome)
        .param("token", token)
        .update();
  }
}
