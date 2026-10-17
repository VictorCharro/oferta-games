package com.ofertagames.backend.favoritos;

import java.math.BigDecimal;

/**
 * @param regiao regiao da meta ({@code BR}/{@code US}, ver Regiao); ausente = BR. A meta e um valor
 *     na moeda dessa regiao, e o alerta compara com o preco dela.
 */
public record RequisicaoFavorito(String slug, BigDecimal targetPrice, String regiao) {}
