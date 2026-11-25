package com.ofertagames.backend.sincronizacao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class RodadaDiariaTest {
  private static final long MINUTO = Duration.ofMinutes(1).toNanos();
  private static final long HORA = 60 * MINUTO;

  private final AtomicLong relogio = new AtomicLong(-5 * HORA); // nanoTime pode ser negativo
  private final AtomicInteger chamadas = new AtomicInteger();
  private final RodadaDiaria rodada = new RodadaDiaria(Duration.ofHours(24), relogio::get);

  private void tentar(boolean conseguiuAVez) {
    rodada.tentar(() -> { chamadas.incrementAndGet(); return conseguiuAVez; });
  }

  @Test void depoisDeRodarSoVoltaQuandoOIntervaloPassa() {
    tentar(true);
    relogio.addAndGet(24 * HORA - MINUTO);
    tentar(true);
    assertEquals(1, chamadas.get());

    relogio.addAndGet(MINUTO);
    tentar(true);
    assertEquals(2, chamadas.get());
  }

  // O bug: o ranking pulado so tentava de novo 24h depois.
  @Test void rodadaPuladaTentaDeNovoNaProximaBatida() {
    tentar(false);
    relogio.addAndGet(5 * MINUTO);
    tentar(true);
    relogio.addAndGet(5 * MINUTO);
    tentar(true);
    assertEquals(2, chamadas.get());
  }

  // Falha nao e "pulada": repetir a cada 5 min encheria o WhatsApp de aviso.
  @Test void rodadaComErroEsperaOIntervaloInteiro() {
    assertThrows(IllegalStateException.class, () -> rodada.tentar(() -> {
      chamadas.incrementAndGet();
      throw new IllegalStateException("fonte fora");
    }));
    relogio.addAndGet(5 * MINUTO);
    tentar(true);
    assertEquals(1, chamadas.get());

    relogio.addAndGet(24 * HORA);
    tentar(true);
    assertEquals(2, chamadas.get());
  }
}
