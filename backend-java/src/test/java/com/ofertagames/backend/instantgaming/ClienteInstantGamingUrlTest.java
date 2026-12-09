package com.ofertagames.backend.instantgaming;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class ClienteInstantGamingUrlTest {
  @Test void soHttpsNoDominioDaLoja() {
    assertTrue(ClienteInstantGaming.urlDaLoja("https://www.instant-gaming.com/en/123-buy-x/"));
    assertTrue(ClienteInstantGaming.urlDaLoja("https://instant-gaming.com/pt/1-x/"));
    assertFalse(ClienteInstantGaming.urlDaLoja("http://www.instant-gaming.com/en/1-x/"));
    assertFalse(ClienteInstantGaming.urlDaLoja("https://www.instant-gaming.com.evil.test/x"));
    assertFalse(ClienteInstantGaming.urlDaLoja("https://evil-instant-gaming.com/x"));
    assertFalse(ClienteInstantGaming.urlDaLoja("https://www.instant-gaming.com@169.254.169.254/x"));
    assertFalse(ClienteInstantGaming.urlDaLoja("https://169.254.169.254/latest/meta-data/"));
    assertFalse(ClienteInstantGaming.urlDaLoja("not a url"));
  }

  @Test void urlSalvaForaDaLojaNaoGeraRequisicao() {
    var builder = RestClient.builder();
    var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(builder).build();
    var cliente = new ClienteInstantGaming(builder);
    assertTrue(cliente.buscarProdutoPorUrl("https://169.254.169.254/latest/meta-data/").isEmpty());
    assertTrue(cliente.buscarProdutoPorUrl("http://catalogo-db:5432/").isEmpty());
    server.verify();
  }
}
