package com.ofertagames.backend.configuracao;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

class ConfiguracaoHttpTest {
  // Folga larga (500 ms x 2 s): com 150 ms a chamada rapida tambem expirava em runner lento da CI.
  @Test void chamadaSemRespostaExpiraELiberaProximaChamada() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/lenta", exchange -> {
      try { Thread.sleep(2_000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
      exchange.close();
    });
    server.createContext("/ok", exchange -> { exchange.sendResponseHeaders(204, -1); exchange.close(); });
    server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
    server.start();
    try {
      var client = RestClient.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
          .requestFactory(ConfiguracaoHttp.factory(Duration.ofSeconds(1), Duration.ofMillis(500))).build();
      assertThrows(ResourceAccessException.class, () -> client.get().uri("/lenta").retrieve().toBodilessEntity());
      assertEquals(204, client.get().uri("/ok").retrieve().toBodilessEntity().getStatusCode().value());
    } finally { server.stop(0); }
  }
}
