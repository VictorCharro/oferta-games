package com.ofertagames.backend.autenticacao;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class ServicoAutenticacaoTest {
  @Test void distingueCredencialInvalidaDeFalhaExternaESemCacheNegativo() {
    var builder = RestClient.builder();
    var server = MockRestServiceServer.bindTo(builder).build();
    var auth = new ServicoAutenticacao(builder, "https://supabase.test", "anon");
    server.expect(requestTo("https://supabase.test/auth/v1/user")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    server.expect(requestTo("https://supabase.test/auth/v1/user")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    server.expect(requestTo("https://supabase.test/auth/v1/user")).andRespond(withSuccess("{\"id\":\"usuario\"}", org.springframework.http.MediaType.APPLICATION_JSON));
    assertTrue(auth.buscarUsuarioPeloCabecalho("Bearer teste").isEmpty());
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
        () -> auth.buscarUsuarioPeloCabecalho("Bearer teste")).getStatusCode());
    assertEquals("usuario", auth.buscarUsuarioPeloCabecalho("Bearer teste").orElseThrow());
    server.verify();
  }
}
