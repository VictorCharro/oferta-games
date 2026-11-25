package com.ofertagames.backend.sincronizacao;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Ritmo de um job de intervalo longo que nao pode perder a vez. Quem agenda bate de poucos em
 * poucos minutos; a rodada so acontece quando o intervalo venceu.
 *
 * <p>Com {@code @Scheduled} de 24h direto, uma rodada <b>pulada</b> (trava ocupada por outra coleta,
 * ou pela cor antiga durante o deploy) so voltava no dia seguinte, e cada deploy zerava o relogio.
 * Aqui a pulada tenta de novo na batida seguinte. Rodada que <b>rodou</b>, com sucesso ou com erro,
 * espera o intervalo inteiro: repetir um erro a cada 5 min so geraria chamadas e avisos.
 */
final class RodadaDiaria {
  private final long intervaloNanos;
  private final LongSupplier relogioNanos;
  private boolean jaRodou;
  private long ultimaNanos;

  RodadaDiaria(Duration intervalo, LongSupplier relogioNanos) {
    this.intervaloNanos = intervalo.toNanos();
    this.relogioNanos = relogioNanos;
  }

  /** @param rodada devolve {@code false} quando foi pulada sem fazer nada */
  void tentar(BooleanSupplier rodada) {
    if (jaRodou && relogioNanos.getAsLong() - ultimaNanos < intervaloNanos) return;
    boolean pulada = false;
    try {
      pulada = !rodada.getAsBoolean();
    } finally {
      if (!pulada) {
        jaRodou = true;
        ultimaNanos = relogioNanos.getAsLong();
      }
    }
  }
}
