package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ServicoPopularesTest {
  private static final ResumoJogo RESUMO = new ResumoJogo("a", "Jogo A", null, false,
      new BigDecimal("10"), new BigDecimal("20"), "Steam", "https://x");

  private static RepositorioPopulares.Posicoes posicoes(boolean temReferencia, int atual, Integer anterior) {
    return new RepositorioPopulares.Posicoes(temReferencia, Map.of("a", new RepositorioPopulares.Posicao(atual, anterior)));
  }

  @Test
  void subiuEhPositivoECaiuEhNegativo() {
    assertEquals(3, ServicoPopulares.montar(RESUMO, null, posicoes(true, 2, 5)).variacao());
    assertEquals(-4, ServicoPopulares.montar(RESUMO, null, posicoes(true, 9, 5)).variacao());
    assertEquals(0, ServicoPopulares.montar(RESUMO, null, posicoes(true, 5, 5)).variacao());
  }

  @Test
  void foraDaFotoDeReferenciaEhNovoSemVariacao() {
    var jogo = ServicoPopulares.montar(RESUMO, null, posicoes(true, 5, null));
    assertTrue(jogo.novoNoRanking());
    assertNull(jogo.variacao());
  }

  @Test
  void semFotoDeReferenciaNaoHaSetaNemNovo() {
    var jogo = ServicoPopulares.montar(RESUMO, null, posicoes(false, 5, null));
    assertFalse(jogo.novoNoRanking());
    assertNull(jogo.variacao());
  }

  @Test
  void faixaDePrecoEntraQuandoExiste() {
    var com = ServicoPopulares.montar(RESUMO, new RepositorioPopulares.FaixaPreco(new BigDecimal("8"), new BigDecimal("30")), RepositorioPopulares.Posicoes.VAZIAS);
    assertEquals(new BigDecimal("8"), com.minimo90d());
    assertEquals(new BigDecimal("30"), com.maximo90d());
    assertNull(ServicoPopulares.montar(RESUMO, null, RepositorioPopulares.Posicoes.VAZIAS).minimo90d());
  }
}
