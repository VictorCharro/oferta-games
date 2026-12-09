package com.ofertagames.backend.saude;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ofertagames.backend.configuracao.FiltroLimiteRequisicoes;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

class MonitorTrafegoTest {
  @Test
  void normalizaRotasTrocandoIdsPorMarcador() {
    assertEquals("/api/games", MonitorTrafego.normalizar("/api/games"));
    assertEquals("/api/games/{id}", MonitorTrafego.normalizar("/api/games/12345"));
    assertEquals("/", MonitorTrafego.normalizar("/"));
  }

  @Test
  void agrupaPeloPadraoDoSpringECaiNaNormalizacaoSemEle() {
    var comPadrao = new MockHttpServletRequest("GET", "/api/games/tropico-reloaded");
    comPadrao.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/games/{slug}");
    assertEquals("/api/games/{slug}", MonitorTrafego.rota(comPadrao));
    assertEquals("/api/games/{id}", MonitorTrafego.rota(new MockHttpServletRequest("GET", "/api/games/12345")));
  }

  @Test
  void usaOVisitanteSoQuandoOTokenDoSsrConferiu() {
    var monitor = new MonitorTrafego();
    monitor.registrar(chamadaDoSite(true), 200, 5);
    monitor.registrar(chamadaDoSite(false), 200, 5);

    var porIp = monitor.resumo().topClientes().stream()
        .collect(java.util.stream.Collectors.toMap(MonitorTrafego.Cliente::ip, c -> c));
    assertEquals("claudebot (via site)", porIp.get("203.0.113.9").agente());
    assertEquals(true, porIp.get("203.0.113.9").robo());
    // Sem token valido o cabecalho e ignorado: vale o IP que o Caddy viu.
    assertEquals(1, porIp.get("172.18.0.2").requisicoes());
  }

  private static MockHttpServletRequest chamadaDoSite(boolean tokenValido) {
    var requisicao = new MockHttpServletRequest("GET", "/api/games/portal");
    requisicao.addHeader("X-Forwarded-For", "172.18.0.2");
    requisicao.addHeader("User-Agent", "node");
    requisicao.addHeader("X-Cliente-Ip", "203.0.113.9");
    requisicao.addHeader("X-Cliente-Agente", "Mozilla/5.0 (compatible; ClaudeBot/1.0)");
    if (tokenValido) requisicao.setAttribute(FiltroLimiteRequisicoes.ATRIBUTO_SSR_VALIDO, Boolean.TRUE);
    return requisicao;
  }

  @Test
  void identificaFamiliaDoAgente() {
    assertEquals("claudebot", MonitorTrafego.familiaAgente("Mozilla/5.0 (compatible; ClaudeBot/1.0; +claudebot@anthropic.com)"));
    assertEquals("(sem user-agent)", MonitorTrafego.familiaAgente(null));
    assertEquals("Chrome", MonitorTrafego.familiaAgente("Mozilla/5.0 (Windows NT 10.0) Chrome/120 Safari/537"));
  }
}
