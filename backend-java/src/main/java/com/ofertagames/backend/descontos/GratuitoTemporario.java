package com.ofertagames.backend.descontos;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Jogo pago que esta de graca por tempo limitado numa loja (ex.: o brinde semanal da Epic).
 *
 * @param desde quando a oferta passou a ser essa (offers.updated_at so muda quando a oferta muda)
 */
public record GratuitoTemporario(
    String slug,
    String title,
    String coverUrl,
    Boolean isDlc,
    Integer rank,
    String storeName,
    BigDecimal price,
    BigDecimal regularPrice,
    String url,
    Integer discountPct,
    Instant desde
) {}
