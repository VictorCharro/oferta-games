package com.ofertagames.backend.conta;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

class StorageContaTest {
  @Test void removePelaApiComBearerDoTitularEPropagaFalha() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    var metodo = new AtomicReference<String>();
    var bearer = new AtomicReference<String>();
    var corpo = new AtomicReference<String>();
    server.createContext("/storage/v1/object/avatars", exchange -> {
      metodo.set(exchange.getRequestMethod());
      bearer.set(exchange.getRequestHeaders().getFirst("Authorization"));
      corpo.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      exchange.sendResponseHeaders(503, -1);
      exchange.close();
    });
    server.start();
    try {
      var storage = new StorageConta(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort(), "anon-teste");
      assertThrows(RestClientException.class, () -> storage.remover("Bearer titular-teste", List.of("usuario/blocks/a.png")));
      assertEquals("DELETE", metodo.get());
      assertEquals("Bearer titular-teste", bearer.get());
      assertEquals("{\"prefixes\":[\"usuario/blocks/a.png\"]}", corpo.get());
    } finally { server.stop(0); }
  }
}
