package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ofertagames.backend.comum.Regiao;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** SQL do placar de Mais Vendidos num Postgres de verdade (catalogo com as migracoes ate a 007). */
@EnabledIfEnvironmentVariable(named = "TEST_CATALOGO_JDBC", matches = "jdbc:postgresql://127\\.0\\.0\\.1:.*")
class PopularesPostgresTest {
  Connection conexao;
  JdbcTemplate template;
  RepositorioPopulares populares;

  @BeforeEach
  void abrir() throws Exception {
    conexao = DriverManager.getConnection(System.getenv("TEST_CATALOGO_JDBC"));
    conexao.setAutoCommit(false);
    var ds = new SingleConnectionDataSource(conexao, true);
    template = new JdbcTemplate(ds);
    populares = new RepositorioPopulares(JdbcClient.create(ds));
    // Rank negativo: os jogos do teste ficam no topo, mesmo num banco com dados.
    template.update("INSERT INTO games(id,title,slug,rank) VALUES (-5001,'Pop A','pop-teste-a',-30),(-5002,'Pop B','pop-teste-b',-20),(-5003,'Pop C','pop-teste-c',-10)");
    template.update("DELETE FROM rank_diario");
  }

  @AfterEach
  void fechar() throws Exception {
    if (conexao != null) { conexao.rollback(); conexao.close(); }
  }

  /** Compara o valor, nao a escala: o banco devolve 20.00 pra um 20. */
  private static void assertValor(String esperado, BigDecimal obtido) {
    assertEquals(0, new BigDecimal(esperado).compareTo(obtido), () -> "esperado " + esperado + ", veio " + obtido);
  }

  @Test
  void faixaContaOPrecoQueJaValiaNoComecoDaJanelaEIgnoraOMaisAntigoEOutraRegiao() {
    template.update("""
        INSERT INTO price_history(game_id,price,captured_at,region) VALUES
          (-5001, 5, now()-interval '200 days','BR'),
          (-5001,50, now()-interval '120 days','BR'),
          (-5001,20, now()-interval '30 days','BR'),
          (-5001,35, now()-interval '2 days','BR'),
          (-5001, 1, now()-interval '2 days','US'),
          (-5002,40, now()-interval '300 days','BR')""");
    var faixas = populares.faixasDePreco(List.of("pop-teste-a", "pop-teste-b", "pop-teste-c"), 90, Regiao.BR);

    // 5 e de antes do preco que valia ao abrir a janela (50): nao conta.
    assertValor("20", faixas.get("pop-teste-a").minimo());
    assertValor("50", faixas.get("pop-teste-a").maximo());
    // Preco parado ha 300 dias continua valendo na janela.
    assertValor("40", faixas.get("pop-teste-b").minimo());
    assertNull(faixas.get("pop-teste-c"));
    assertValor("1", populares.faixasDePreco(List.of("pop-teste-a"), 90, Regiao.US).get("pop-teste-a").minimo());
  }

  @Test
  void posicoesComparamComAFotoMaisAntigaDaSemanaEMarcamQuemNaoEstavaNela() {
    // Referencia: 5 dias atras (a de 2 dias e mais nova, a de 20 e velha demais).
    template.update("""
        INSERT INTO rank_diario(dia,game_id,posicao) VALUES
          (current_date-20,-5001,99),
          (current_date-5,-5001,3),(current_date-5,-5002,1),
          (current_date-2,-5001,1)""");
    var posicoes = populares.posicoes(List.of("pop-teste-a", "pop-teste-b", "pop-teste-c"));

    assertTrue(posicoes.temReferencia());
    assertEquals(1, posicoes.porSlug().get("pop-teste-a").atual());
    assertEquals(3, posicoes.porSlug().get("pop-teste-a").anterior());
    assertEquals(2, posicoes.porSlug().get("pop-teste-b").atual());
    assertEquals(1, posicoes.porSlug().get("pop-teste-b").anterior());
    assertNull(posicoes.porSlug().get("pop-teste-c").anterior());
  }

  @Test
  void fotoDeHojeSubstituiAAnteriorDoDiaEPodaAsVelhas() {
    template.update("INSERT INTO rank_diario(dia,game_id,posicao) VALUES (current_date-45,-5001,1),(current_date,-5003,1)");
    assertTrue(populares.registrarFotoDoRanking() > 0);
    template.update("UPDATE games SET rank = -40 WHERE id = -5002");
    populares.registrarFotoDoRanking();

    // Uma linha por dia (a de 45 dias atras foi podada) e a posicao e a da ultima rodada.
    assertEquals(List.of(2), populares.posicoesGravadas(-5001));
    assertEquals(List.of(1), populares.posicoesGravadas(-5002));
    assertEquals(List.of(3), populares.posicoesGravadas(-5003));
  }

  @Test
  void semFotoAnteriorNaoHaReferencia() {
    var posicoes = populares.posicoes(List.of("pop-teste-a"));
    assertEquals(false, posicoes.temReferencia());
    assertNull(posicoes.porSlug().get("pop-teste-a").anterior());
  }
}
