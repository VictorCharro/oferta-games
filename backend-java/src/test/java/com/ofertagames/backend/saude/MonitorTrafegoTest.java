package com.ofertagames.backend.saude;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MonitorTrafegoTest {
  @Test
  void normalizaRotasTrocandoIdsPorMarcador() {
    assertEquals("/api/games", MonitorTrafego.normalizar("/api/games"));
    assertEquals("/api/games/{id}", MonitorTrafego.normalizar("/api/games/12345"));
    assertEquals("/", MonitorTrafego.normalizar("/"));
  }

  @Test
  void identificaFamiliaDoAgente() {
    assertEquals("claudebot", MonitorTrafego.familiaAgente("Mozilla/5.0 (compatible; ClaudeBot/1.0; +claudebot@anthropic.com)"));
    assertEquals("(sem user-agent)", MonitorTrafego.familiaAgente(null));
    assertEquals("Chrome", MonitorTrafego.familiaAgente("Mozilla/5.0 (Windows NT 10.0) Chrome/120 Safari/537"));
  }
}
