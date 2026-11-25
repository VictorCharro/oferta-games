package com.ofertagames.backend.jogos;

import java.math.BigDecimal;

/**
 * Um jogo da pagina Mais Vendidos: o resumo do catalogo mais o que o placar mostra.
 *
 * @param minimo90d menor preco nos ultimos 90 dias na regiao; {@code null} sem historico
 * @param maximo90d maior preco no mesmo periodo
 * @param variacao posicoes ganhas desde a foto de referencia (positivo = subiu, negativo = caiu,
 *     0 = igual); {@code null} quando nao ha referencia ou o jogo e novo no ranking
 * @param novoNoRanking ha foto de referencia e o jogo nao estava nela
 */
public record JogoPopular(
    String slug,
    String title,
    String coverUrl,
    Boolean isDlc,
    BigDecimal minPrice,
    BigDecimal regularPrice,
    String storeName,
    String url,
    BigDecimal minimo90d,
    BigDecimal maximo90d,
    Integer variacao,
    boolean novoNoRanking
) {}
