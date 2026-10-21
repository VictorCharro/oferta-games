package com.ofertagames.backend.acessos;

import static org.junit.jupiter.api.Assertions.*;

import com.ofertagames.backend.acessos.ServicoAcessos.Periodo;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class ServicoAcessosTest {
  private HttpServer umami;
  private final List<String> chamadas = new CopyOnWriteArrayList<>();
  private final AtomicInteger logins = new AtomicInteger();
  /** Quantas proximas leituras respondem 401 (token expirado). */
  private final AtomicInteger expirar = new AtomicInteger();
  /** Pedidos que chegaram com Upgrade: h2c (o cliente Java tenta HTTP/2 em conexao sem TLS). */
  private final AtomicInteger comUpgrade = new AtomicInteger();

  @BeforeEach
  void subirUmamiFalso() throws IOException {
    umami = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    umami.createContext("/api/auth/login", ex -> {
      if (ex.getRequestHeaders().containsKey("Upgrade")) comUpgrade.incrementAndGet();
      logins.incrementAndGet();
      responder(ex, 200, "{\"token\":\"t" + logins.get() + "\"}");
    });
    umami.createContext("/api/websites/site-1/", ex -> {
      chamadas.add(ex.getRequestURI().toString());
      if (ex.getRequestHeaders().containsKey("Upgrade")) comUpgrade.incrementAndGet();
      if (expirar.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
        responder(ex, 401, "{}");
      } else if (ex.getRequestURI().getPath().endsWith("/stats")) {
        responder(ex, 200, "{\"pageviews\":30,\"visitors\":10,\"visits\":12,\"bounces\":4,\"totaltime\":600,"
            + "\"comparison\":{\"pageviews\":20,\"visitors\":8,\"visits\":9,\"bounces\":3,\"totaltime\":400}}");
      } else if (ex.getRequestURI().getQuery().contains("type=referrer")) {
        responder(ex, 200, "[{\"x\":\"google.com\",\"y\":5},{\"x\":\"\",\"y\":3}]");
      } else {
        responder(ex, 200, "[{\"x\":\"BR\",\"y\":9}]");
      }
    });
    umami.start();
  }

  @AfterEach
  void derrubar() {
    umami.stop(0);
  }

  private ServicoAcessos servico(Instant agora) {
    var cliente = new ClienteUmami(RestClient.builder(), "http://127.0.0.1:" + umami.getAddress().getPort(),
        "leitor", "segredo", "site-1");
    return new ServicoAcessos(cliente, "https://stats.exemplo.test", Clock.fixed(agora, ZoneOffset.UTC));
  }

  @Test
  void montaResumoComTotaisAnterioresETops() {
    var resumo = servico(Instant.parse("2026-10-20T15:00:00Z")).resumo(Periodo.SETE_DIAS);

    assertEquals(10, resumo.atual().visitantes());
    assertEquals(30, resumo.atual().visualizacoes());
    assertEquals(8, resumo.anterior().visitantes());
    assertEquals(List.of(new ServicoAcessos.ItemTop("google.com", 5), new ServicoAcessos.ItemTop("(direto)", 3)), resumo.origens());
    assertEquals("BR", resumo.paises().get(0).nome());
    assertEquals("https://stats.exemplo.test", resumo.painelUrl());
    assertEquals(Instant.parse("2026-10-13T15:00:00Z"), resumo.inicio());
    assertEquals(1, logins.get());
  }

  /** Em producao o Umami (Next.js) fecha a conexao sem responder quando o pedido traz Upgrade: h2c. */
  @Test
  void falaHttp11SemPedirUpgradeParaH2c() {
    servico(Instant.parse("2026-10-20T15:00:00Z")).resumo(Periodo.SETE_DIAS);
    assertEquals(0, comUpgrade.get());
  }

  @Test
  void hojeComecaNaMeiaNoiteDeBrasilia() {
    // 01:30 UTC de 21/10 ainda e 20/10 em Brasilia (UTC-3): o dia comeca as 03:00 UTC de 20/10.
    var resumo = servico(Instant.parse("2026-10-21T01:30:00Z")).resumo(Periodo.HOJE);
    assertEquals(Instant.parse("2026-10-20T03:00:00Z"), resumo.inicio());
  }

  @Test
  void segundaConsultaDentroDeCincoMinutosNaoChamaOUmami() {
    var servico = servico(Instant.parse("2026-10-20T15:00:00Z"));
    servico.resumo(Periodo.TRINTA_DIAS);
    int depoisDaPrimeira = chamadas.size();
    servico.resumo(Periodo.TRINTA_DIAS);
    assertEquals(depoisDaPrimeira, chamadas.size());
  }

  @Test
  void tokenExpiradoRefazLoginUmaVez() {
    var servico = servico(Instant.parse("2026-10-20T15:00:00Z"));
    servico.resumo(Periodo.HOJE);
    expirar.set(1);
    servico.resumo(Periodo.SETE_DIAS);
    assertEquals(2, logins.get());
  }

  @Test
  void semConfiguracaoFicaDesligado() {
    var cliente = new ClienteUmami(RestClient.builder(), "", "", "", "");
    assertFalse(new ServicoAcessos(cliente, "", Clock.systemUTC()).configurado());
  }

  @Test
  void periodoDesconhecidoERecusado() {
    assertThrows(IllegalArgumentException.class, () -> Periodo.deParametro("1ano"));
  }

  private static void responder(HttpExchange ex, int status, String corpo) throws IOException {
    byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().add("Content-Type", "application/json");
    ex.sendResponseHeaders(status, bytes.length);
    ex.getResponseBody().write(bytes);
    ex.close();
  }
}
