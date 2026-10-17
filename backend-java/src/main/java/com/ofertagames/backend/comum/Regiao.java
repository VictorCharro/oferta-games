package com.ofertagames.backend.comum;

import java.util.Locale;

/**
 * Regiao de preco (17/10/2026). Cada oferta e cada ponto do historico pertencem a uma regiao: o
 * mesmo jogo na Steam tem um preco no Brasil (BRL) e outro nos EUA (USD), e a Steam tem preco
 * regional de verdade, entao nao e conversao de cambio. A ITAD devolve cada uma pelo parametro
 * {@code country}.
 *
 * <p>Toda leitura de preco filtra por uma regiao. {@link #BR} e o padrao em todo lugar: quem nao
 * informa (cliente antigo, link salvo, job) continua vendo exatamente o que via antes.
 *
 * <p>{@link #filtroSql} vai direto no SQL: o valor sai deste enum, nunca de texto do usuario, entao
 * nao ha como injetar nada (o mesmo modelo de {@link LojasBloqueadas#filtroSql}).
 */
public enum Regiao {
  BR("BRL"),
  US("USD");

  private final String moeda;

  Regiao(String moeda) {
    this.moeda = moeda;
  }

  /** Codigo gravado em {@code offers.region} / {@code price_history.region} e usado como country na ITAD. */
  public String codigo() {
    return name();
  }

  /** Moeda ISO 4217 dos precos desta regiao. */
  public String moeda() {
    return moeda;
  }

  /** {@code " AND alias.region = 'BR'"} pra concatenar no WHERE/ON de uma consulta com ofertas. */
  public String filtroSql(String alias) {
    return " AND " + alias + ".region = '" + codigo() + "'";
  }

  /**
   * Regiao pedida pelo cliente ({@code ?regiao=US}). Ausente, vazia ou desconhecida vira {@link #BR}:
   * parametro invalido nao derruba a pagina, so cai no padrao.
   */
  public static Regiao deParametro(String valor) {
    if (valor == null || valor.isBlank()) return BR;
    try {
      return valueOf(valor.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException desconhecida) {
      return BR;
    }
  }
}
