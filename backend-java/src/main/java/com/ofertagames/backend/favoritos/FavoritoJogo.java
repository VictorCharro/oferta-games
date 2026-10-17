package com.ofertagames.backend.favoritos;

import java.math.BigDecimal;

public record FavoritoJogo(
    String slug,
    String title,
    String coverUrl,
    Boolean isDlc,
    BigDecimal minPrice,
    BigDecimal regularPrice,
    String storeName,
    BigDecimal targetPrice,
    String favoritedAt,
    /** Moeda do preco e da meta (BRL/USD): a da regiao em que o jogo e monitorado. */
    String moeda
) {}
