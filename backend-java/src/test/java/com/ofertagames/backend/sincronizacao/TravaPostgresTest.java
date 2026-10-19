package com.ofertagames.backend.sincronizacao;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.*;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named="TEST_SYNC_JDBC", matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/sync_p2\\?.*")
class TravaPostgresTest {
  @Test void donoAntigoNaoRenovaLiberaNemFinalizaExecucaoNova() throws Exception {
    try (var c = DriverManager.getConnection(System.getenv("TEST_SYNC_JDBC"))) {
      c.setAutoCommit(false);
      try {
        c.createStatement().execute("""
            CREATE TABLE sync_locks(name text PRIMARY KEY, locked_until timestamptz NOT NULL);
            CREATE TABLE coleta_status(tipo text PRIMARY KEY, em_execucao boolean, inicio_atual timestamptz,
              ultima_conclusao timestamptz, ultima_duracao_ms bigint, jogos_atualizados int DEFAULT 0,
              ofertas_atualizadas int DEFAULT 0, ultimo_erro text);
            """);
        c.createStatement().execute(Files.readString(Path.of("../supabase/migrations/20261019222855_proprietario_trava_coleta.sql")));
        var jdbc = JdbcClient.create(new SingleConnectionDataSource(c, true));
        var lock = new RepositorioControleColeta(jdbc);
        var estado = new EstadoColeta(jdbc);
        String a = UUID.randomUUID().toString(), b = UUID.randomUUID().toString();
        assertTrue(lock.tentarAdquirir("coleta", a));
        assertFalse(lock.tentarAdquirir("coleta", b));
        assertTrue(lock.renovar("coleta", a));
        c.createStatement().execute("UPDATE sync_locks SET locked_until = now() - interval '1 second'");
        assertTrue(lock.tentarAdquirir("coleta", b));
        lock.liberar("coleta", a);
        assertFalse(lock.renovar("coleta", a));
        assertTrue(lock.renovar("coleta", b));
        estado.iniciar("precos", b);
        estado.concluir("precos", a, new ResultadoRodadaColeta(0, 0), 1);
        estado.limparExecucoesTravadas();
        assertTrue(estado.consultar("precos").emExecucao());
        lock.liberar("coleta", b);
        assertFalse(estado.consultar("precos").emExecucao());
      } finally { c.rollback(); }
    }
  }
}
