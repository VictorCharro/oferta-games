package com.ofertagames.backend.saude;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named="TEST_CATALOGO_JDBC", matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/catalogo_p2\\?.*")
class ProntidaoBancoPostgresTest {
  @Test void recusaCatalogoVazioEMigrationAusente() throws Exception {
    try (var c = DriverManager.getConnection(System.getenv("TEST_CATALOGO_JDBC"))) {
      c.setAutoCommit(false);
      try {
        var jdbc = new JdbcTemplate(new SingleConnectionDataSource(c, true));
        assertThrows(IllegalStateException.class, () -> ProntidaoBanco.validarCatalogo(jdbc));
        jdbc.update("INSERT INTO games(id,title,slug) VALUES(-99999,'Pronto','pronto-readiness')");
        assertDoesNotThrow(() -> ProntidaoBanco.validarCatalogo(jdbc));
        jdbc.execute("ALTER TABLE games RENAME COLUMN rank_updated_at TO migration_ausente");
        assertThrows(RuntimeException.class, () -> ProntidaoBanco.validarCatalogo(jdbc));
      } finally { c.rollback(); }
    }
  }
}
