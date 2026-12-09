package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ofertagames.backend.comum.LimiteConsultasPesadas;
import com.ofertagames.backend.comum.Regiao;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * "Jogos parecidos" pre-calculado contra a consulta completa, em Postgres real e descartavel (mesma
 * regra do {@link CatalogoPostgresTest}); tudo, inclusive a tabela, e desfeito com rollback.
 */
@EnabledIfEnvironmentVariable(named = "TEST_CATALOGO_JDBC", matches = "jdbc:postgresql://127\\.0\\.0\\.1:.*")
class ParecidosPostgresTest {
  Connection conexao;
  JdbcTemplate template;
  RepositorioJogos jogos;
  AtualizadorParecidos atualizador;

  @BeforeEach void abrir() throws Exception {
    conexao = DriverManager.getConnection(System.getenv("TEST_CATALOGO_JDBC"));
    conexao.setAutoCommit(false);
    var ds = new SingleConnectionDataSource(conexao, true);
    template = new JdbcTemplate(ds);
    var cliente = JdbcClient.create(ds);
    jogos = new RepositorioJogos(cliente, template, new ObjectMapper(), new LimiteConsultasPesadas());
    atualizador = new AtualizadorParecidos(cliente, template);
    template.execute(Files.readString(Path.of("sql/catalogo/009_jogos_parecidos.sql")));

    // Com rank: base e 4 candidatos (generos e distancias diferentes) e um fora da faixa.
    jogo(-99301, 900_000, "{Ação,RPG}", true);
    jogo(-99302, 900_001, "{Ação}", true);
    jogo(-99303, 900_009, "{Ação,RPG}", true);
    jogo(-99304, 900_003, "{RPG}", true);
    jogo(-99305, 900_002, "{Corrida}", true);
    jogo(-99306, 905_000, "{Ação,RPG}", true);
    jogo(-99307, 900_004, "{Ação}", false); // sem oferta: nunca e indicado
    // Sem rank: a vizinhanca e por id.
    jogo(-99401, null, "{Estratégia}", true);
    jogo(-99402, null, "{Estratégia}", true);
    jogo(-99403, null, "{}", true);
  }

  @AfterEach void fechar() throws Exception {
    if (conexao != null) { conexao.rollback(); conexao.close(); }
  }

  private void jogo(long id, Integer rank, String generos, boolean comOferta) {
    template.update("INSERT INTO games (id, slug, title, rank, is_dlc) VALUES (?, ?, ?, ?, false)",
        id, "parecido" + id, "Parecido " + id, rank);
    template.update("INSERT INTO game_details (game_id, genres) VALUES (?, CAST(? AS text[]))", id, generos);
    if (comOferta) {
      template.update("INSERT INTO offers (game_id, source, store_name, price, regular_price, url, region, updated_at) "
          + "VALUES (?, 'itad', 'Steam', 10, 20, ?, 'BR', now())", id, "https://exemplo.test/" + id);
    }
  }

  private List<String> slugs(List<ResumoJogo> lista) {
    return lista.stream().map(ResumoJogo::slug).toList();
  }

  @Test void semCalculoUsaAConsultaCompleta() {
    assertEquals(List.of("parecido-99303", "parecido-99302", "parecido-99304"),
        slugs(jogos.listarParecidos(-99301, Regiao.BR, 8)));
  }

  @Test void preCalculadoDevolveOMesmoQueAConsultaCompleta() {
    atualizador.recalcular();

    for (long id : new long[] {-99301, -99302, -99304, -99306, -99307, -99401, -99402, -99403}) {
      for (Regiao regiao : Regiao.values()) {
        assertEquals(slugs(jogos.calcularParecidos(id, regiao, 8)), slugs(jogos.listarParecidos(id, regiao, 8)),
            id + " " + regiao);
      }
    }
    assertEquals(0, atualizador.recalcular(), "sem mudanca nao reescreve nada");
  }

  @Test void quemPerdeAOfertaSaiSemEsperarONovoCalculo() {
    atualizador.recalcular();
    template.update("DELETE FROM offers WHERE game_id = -99303");

    assertEquals(List.of("parecido-99302", "parecido-99304"), slugs(jogos.listarParecidos(-99301, Regiao.BR, 8)));
  }
}
