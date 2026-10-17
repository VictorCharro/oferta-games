package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.Regiao;
import java.math.BigDecimal;

/**
 * Oferta pronta pra gravar em {@code offers}. {@code regiao} decide em qual mercado ela vale (ver
 * {@link Regiao}); a moeda acompanha a regiao.
 */
public record OfertaParaSalvar(
    long jogoId,
    String fonte,
    String loja,
    BigDecimal preco,
    BigDecimal precoNormal,
    String moeda,
    String url,
    String cupom,
    Regiao regiao
) {
  /** Oferta do Brasil (fontes que so existem aqui, como a Instant Gaming, e codigo anterior as regioes). */
  public OfertaParaSalvar(long jogoId, String fonte, String loja, BigDecimal preco, BigDecimal precoNormal,
      String moeda, String url, String cupom) {
    this(jogoId, fonte, loja, preco, precoNormal, moeda, url, cupom, Regiao.BR);
  }
}
