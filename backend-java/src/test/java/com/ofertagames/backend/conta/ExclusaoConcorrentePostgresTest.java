package com.ofertagames.backend.conta;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Banco dedicado e descartavel: nunca aceitar URL remota nem banco de catalogo real. */
@EnabledIfEnvironmentVariable(named = "TEST_CONTA_JDBC", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/conta_p1\\?.*")
class ExclusaoConcorrentePostgresTest {
  static final String USUARIO = "00000000-0000-0000-0000-000000000001";
  Connection admin;
  Connection abrir() throws SQLException { return DriverManager.getConnection(System.getenv("TEST_CONTA_JDBC")); }

  @BeforeEach void preparar() throws Exception {
    admin = abrir();
    var fixture = Files.readString(Path.of("src/test/resources/conta-storage-regressao.sql"));
    fixture = fixture.substring(0, fixture.indexOf("\\ir")).replace("BEGIN;", "");
    admin.createStatement().execute(fixture);
    admin.createStatement().execute(Files.readString(Path.of("../supabase/migrations/20261018201521_exclusao_conta_storage.sql")));
  }

  @AfterEach void limpar() throws Exception {
    admin.createStatement().execute("DROP SCHEMA storage CASCADE; DROP SCHEMA auth CASCADE; DROP TABLE public.account_deletions; DROP FUNCTION public.avatar_upload_allowed(); DROP OWNED BY authenticated; DROP ROLE authenticated; DROP ROLE anon;");
    admin.close();
  }

  @Test void exclusaoEsperaUploadEmAndamentoENaoPermiteUploadsPosteriores() throws Exception {
    try (var upload = abrir(); var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      upload.setAutoCommit(false);
      upload.createStatement().execute("SET LOCAL ROLE authenticated; SET LOCAL request.jwt.claim.sub = '" + USUARIO + "'");
      upload.createStatement().execute("INSERT INTO storage.objects VALUES ('avatars', '" + USUARIO + "/a.png', '" + USUARIO + "')");
      var iniciou = new CountDownLatch(1);
      var exclusao = executor.submit(() -> {
        try (var c = abrir()) {
          c.setAutoCommit(false);
          var repo = new RepositorioConta(JdbcClient.create(new SingleConnectionDataSource(c, true)));
          iniciou.countDown();
          repo.iniciarExclusao(USUARIO);
          c.commit();
          return repo.listarArquivos(USUARIO);
        }
      });
      assertTrue(iniciou.await(2, TimeUnit.SECONDS));
      assertThrows(TimeoutException.class, () -> exclusao.get(200, TimeUnit.MILLISECONDS));
      upload.commit();
      assertEquals(java.util.List.of(USUARIO + "/a.png"), exclusao.get(5, TimeUnit.SECONDS));
      upload.createStatement().execute("SET LOCAL ROLE authenticated; SET LOCAL request.jwt.claim.sub = '" + USUARIO + "'");
      assertThrows(SQLException.class, () -> upload.createStatement().execute("INSERT INTO storage.objects VALUES ('avatars', '" + USUARIO + "/novo.png', '" + USUARIO + "')"));
      upload.rollback();
    }
  }

  @Test void uploadQueEsperouMarcadorVeBloqueioDepoisDoCommit() throws Exception {
    admin.setAutoCommit(false);
    var repo = new RepositorioConta(JdbcClient.create(new SingleConnectionDataSource(admin, true)));
    repo.iniciarExclusao(USUARIO);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var iniciou = new CountDownLatch(1);
      var upload = executor.submit(() -> {
        try (var c = abrir()) {
          c.createStatement().execute("SET ROLE authenticated; SET request.jwt.claim.sub = '" + USUARIO + "'");
          iniciou.countDown();
          try {
            c.createStatement().execute("INSERT INTO storage.objects VALUES ('avatars', '" + USUARIO + "/tardio.png', '" + USUARIO + "')");
            return false;
          } catch (SQLException erro) { return "42501".equals(erro.getSQLState()); }
        }
      });
      assertTrue(iniciou.await(2, TimeUnit.SECONDS));
      assertThrows(TimeoutException.class, () -> upload.get(200, TimeUnit.MILLISECONDS));
      admin.commit();
      assertTrue(upload.get(5, TimeUnit.SECONDS));
    } finally { admin.setAutoCommit(true); }
  }
}
