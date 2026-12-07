package com.ofertagames.backend.itad;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

// 07/12/2026: GET /api/games/search?q={search_term_string} dava 500 ("Not enough variable values
// available to expand 'search_term_string'"), porque o termo entrava direto no template da URI.
class ClienteItadTest {

  private static String buscarETrazerUri(String termo) {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
    ClienteItad cliente = new ClienteItad(builder, "chave");
    String[] uri = new String[1];
    servidor.expect(method(HttpMethod.GET))
        .andExpect(request -> uri[0] = request.getURI().toString())
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
    assertEquals(List.of(), cliente.buscarJogos(termo));
    servidor.verify();
    return uri[0];
  }

  @Test
  void termoComChavesVaiCodificadoEmVezDeVirarVariavelDaUri() {
    assertEquals(
        "https://api.isthereanydeal.com/games/search/v1?title=%7Bsearch_term_string%7D&limit=10",
        buscarETrazerUri("{search_term_string}"));
  }

  @Test
  void eComercialEMaisNaoVazamPraQuery() {
    assertEquals(
        "https://api.isthereanydeal.com/games/search/v1?title=a%26b%20c%2B%2B&limit=10",
        buscarETrazerUri("a&b c++"));
  }

  @Test
  void termoComumContinuaIgual() {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
    servidor.expect(requestTo("https://api.isthereanydeal.com/games/search/v1?title=zelda&limit=10"))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
    new ClienteItad(builder, "chave").buscarJogos("zelda");
    servidor.verify();
  }
}
