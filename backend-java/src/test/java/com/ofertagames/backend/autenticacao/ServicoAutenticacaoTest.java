package com.ofertagames.backend.autenticacao;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class ServicoAutenticacaoTest {
  private static final String URL = "https://supabase.test/auth/v1/user";

  @Test void distingueCredencialInvalidaDeFalhaExterna() {
    var builder = RestClient.builder();
    var server = MockRestServiceServer.bindTo(builder).build();
    var auth = new ServicoAutenticacao(builder, "https://supabase.test", "anon");
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    server.expect(requestTo(URL)).andRespond(withSuccess("{\"id\":\"usuario\"}", MediaType.APPLICATION_JSON));
    assertTrue(auth.buscarUsuarioPeloCabecalho("Bearer invalido").isEmpty());
    // Falha do provedor nao e cacheada e continua sendo 503 em rota que exige login.
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
        () -> auth.buscarUsuarioPeloCabecalho("Bearer outro")).getStatusCode());
    assertEquals("usuario", auth.buscarUsuarioPeloCabecalho("Bearer outro").orElseThrow());
    server.verify();
  }

  @Test void tokenInvalidoRepetidoChamaOSupabaseUmaVezSo() {
    var builder = RestClient.builder();
    var server = MockRestServiceServer.bindTo(builder).build();
    var auth = new ServicoAutenticacao(builder, "https://supabase.test", "anon");
    server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    for (int i = 0; i < 5; i++) {
      assertTrue(auth.buscarUsuarioPeloCabecalho("Bearer lixo").isEmpty());
    }
    server.verify();
  }

  @Test void rotaPublicaSegueComoVisitanteQuandoOSupabaseFalha() {
    var builder = RestClient.builder();
    var server = MockRestServiceServer.bindTo(builder).build();
    var auth = new ServicoAutenticacao(builder, "https://supabase.test", "anon");
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    assertTrue(auth.buscarUsuarioOpcional("Bearer qualquer").isEmpty());
    server.verify();
  }

  @Test void semCabecalhoOuMalformadoNaoChamaOSupabase() {
    var builder = RestClient.builder();
    var server = MockRestServiceServer.bindTo(builder).build();
    var auth = new ServicoAutenticacao(builder, "https://supabase.test", "anon");
    assertTrue(auth.buscarUsuarioOpcional(null).isEmpty());
    assertTrue(auth.buscarUsuarioOpcional("Basic x").isEmpty());
    server.verify();
  }
}
