package com.ofertagames.backend.configuracao;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ConfiguracaoBancoDadosTest {
  @Test void semVariavelUsaQuinzeSegundos() {
    assertEquals(15, ConfiguracaoBancoDados.lerTimeoutSegundos(null));
    assertEquals(15, ConfiguracaoBancoDados.lerTimeoutSegundos("  "));
  }

  @Test void valorValidoEhUsado() {
    assertEquals(30, ConfiguracaoBancoDados.lerTimeoutSegundos(" 30 "));
  }

  @Test void valorInvalidoOuNaoPositivoCaiNoPadrao() {
    assertEquals(15, ConfiguracaoBancoDados.lerTimeoutSegundos("15s"));
    assertEquals(15, ConfiguracaoBancoDados.lerTimeoutSegundos("0"));
    assertEquals(15, ConfiguracaoBancoDados.lerTimeoutSegundos("-5"));
  }
}
