package com.ofertagames.backend.erros;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class NotificadorGithubTest {
  private static final String REPO = "https://api.github.com/repos/dono/repo";
  private static final String LISTA = REPO + "/issues?labels=erro&state=all&per_page=100&page=1";
  private static final String SIG = "abcdef0123456789aaaa";
  private static final String CHAVE = "abcdef012345";

  private MockRestServiceServer servidor;
  private NotificadorGithub notificador;
  private final AtomicReference<Instant> agora = new AtomicReference<>(Instant.parse("2026-12-07T12:00:00Z"));

  @BeforeEach void montar() {
    RestClient.Builder builder = RestClient.builder();
    servidor = MockRestServiceServer.bindTo(builder).build();
    Clock relogio = new Clock() {
      @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
      @Override public Clock withZone(java.time.ZoneId zona) { return this; }
      @Override public Instant instant() { return agora.get(); }
    };
    // Executor direto: roda a tarefa na hora, sem thread, pra o teste ser deterministico.
    notificador = new NotificadorGithub(builder, "tok", "dono/repo", "erro", "servidor", Runnable::run, relogio);
  }

  private void listaVazia() {
    servidor.expect(requestTo(LISTA)).andExpect(header("Authorization", "Bearer tok"))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
  }

  @Test void primeiraOcorrenciaCriaIssueComLabelETitulo() {
    listaVazia();
    servidor.expect(requestTo(REPO + "/issues")).andExpect(method(HttpMethod.POST))
        .andExpect(content().string(org.hamcrest.Matchers.allOf(
            org.hamcrest.Matchers.containsString("\"labels\":[\"erro\"]"),
            org.hamcrest.Matchers.containsString("[ERRO] QueryTimeoutException: tempo esgotado [" + CHAVE + "]"),
            org.hamcrest.Matchers.containsString("GET /api/games"))))
        .andRespond(withSuccess("{\"number\":7}", MediaType.APPLICATION_JSON));

    notificador.erroNovo("servidor", SIG, "org.springframework.dao.QueryTimeoutException: tempo esgotado",
        "at com.ofertagames.X.y(X.java:1)", "GET /api/games");

    servidor.verify();
  }

  @Test void ocorrenciasSeguidasNaoChamamDeNovoEComentamDepoisDe24h() {
    listaVazia();
    servidor.expect(requestTo(REPO + "/issues")).andRespond(withSuccess("{\"number\":7}", MediaType.APPLICATION_JSON));
    notificador.erroNovo("servidor", SIG, "Falha", null, "GET /x");

    // 50 ocorrencias na mesma hora: nenhuma chamada a mais (o MockRestServiceServer falharia).
    for (int i = 0; i < 50; i++) notificador.ocorrencia("servidor", SIG, "Falha", null, "GET /x");
    servidor.verify();

    servidor.reset();
    agora.set(agora.get().plus(Duration.ofHours(25)));
    servidor.expect(ExpectedCount.once(), requestTo(REPO + "/issues/7/comments"))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Ocorrencias desde o ultimo aviso: 51")))
        .andRespond(withSuccess());
    notificador.ocorrencia("servidor", SIG, "Falha", null, "GET /x");
    notificador.ocorrencia("servidor", SIG, "Falha", null, "GET /x");
    servidor.verify();
  }

  @Test void issueFechadaQueVoltaEReabertaSemCriarOutra() {
    servidor.expect(requestTo(LISTA)).andRespond(withSuccess(
        "[{\"number\":3,\"state\":\"closed\",\"title\":\"[ERRO] Falha [" + CHAVE + "]\",\"updated_at\":\"2026-12-07T11:00:00Z\"}]",
        MediaType.APPLICATION_JSON));
    servidor.expect(requestTo(REPO + "/issues/3/comments")).andExpect(method(HttpMethod.POST)).andRespond(withSuccess());
    servidor.expect(requestTo(REPO + "/issues/3")).andExpect(method(HttpMethod.PATCH))
        .andExpect(content().json("{\"state\":\"open\"}")).andRespond(withSuccess());

    notificador.ocorrencia("servidor", SIG, "Falha", null, "GET /x");

    servidor.verify();
  }

  @Test void origemForaDaListaNaoChamaNada() {
    notificador.erroNovo("navegador", SIG, "Falha", null, "/jogo/x");
    servidor.verify();
  }

  @Test void desligadoSemToken() {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer semChamadas = MockRestServiceServer.bindTo(builder).build();
    new NotificadorGithub(builder, "", "dono/repo", "erro", "servidor", Runnable::run, Clock.systemUTC())
        .erroNovo("servidor", SIG, "Falha", null, "GET /x");
    semChamadas.verify();
  }

  @Test void falhasSeguidasPausam() {
    servidor.expect(ExpectedCount.times(NotificadorGithub.FALHAS_PARA_PAUSAR), requestTo(LISTA))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    for (int i = 0; i < NotificadorGithub.FALHAS_PARA_PAUSAR + 5; i++) {
      notificador.erroNovo("servidor", SIG + i, "Falha", null, "GET /x");
    }
    servidor.verify();
  }

  @Test void limpaDadoPessoalESegredo() {
    String texto = NotificadorGithub.limpar("user joao@mail.com ip 187.10.2.3 e 2001:db8::1 Bearer abc.def "
        + "eyJhbGciOi.eyJzdWIi.sig apikey=XYZ123 id 1b4e28ba-2fa1-11d2-883f-0016d3cca427 steam 76561198000000000 "
        + "em 23:39:00 (Foo.java:123) x::text");
    assertThat(texto).doesNotContain("joao@", "187.10", "2001:db8", "abc.def", "eyJ", "XYZ123", "1b4e28ba", "76561198000000000")
        .contains("<email>", "<ip>", "Bearer <oculto>", "apikey=<oculto>", "<uuid>", "<steamid>", "23:39:00", "Foo.java:123", "x::text");
  }
}
