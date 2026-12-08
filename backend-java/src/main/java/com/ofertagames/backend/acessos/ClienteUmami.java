package com.ofertagames.backend.acessos;

import com.ofertagames.backend.configuracao.ConfiguracaoHttp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Leitura da API do Umami (estatisticas de acesso, 20/10/2026), com um usuario so-leitura.
 *
 * <p>O Umami roda na VM ao lado do backend e e consultado pela rede interna do Docker; a senha
 * nunca chega ao navegador. O token de login e guardado e refeito uma vez quando expira (401).
 */
@Component
class ClienteUmami {
  private final RestClient http;
  private final String usuario;
  private final String senha;
  private final String websiteId;
  private volatile String token;

  ClienteUmami(RestClient.Builder http,
      @Value("${app.umami.url:}") String url,
      @Value("${app.umami.usuario:}") String usuario,
      @Value("${app.umami.senha:}") String senha,
      @Value("${app.umami.website-id:}") String websiteId) {
    this.http = url.isBlank() ? null : http
        .baseUrl(url.endsWith("/") ? url.substring(0, url.length() - 1) : url)
        .requestFactory(ConfiguracaoHttp.factoryHttp11(Duration.ofSeconds(5), Duration.ofSeconds(20)))
        .build();
    this.usuario = usuario;
    this.senha = senha;
    this.websiteId = websiteId;
  }

  boolean configurado() {
    return http != null && !usuario.isBlank() && !senha.isBlank() && !websiteId.isBlank();
  }

  /** Totais do periodo; {@code comparison} e o periodo anterior de mesmo tamanho. */
  Estatisticas estatisticas(Instant inicio, Instant fim) {
    return comAutenticacao(() -> http.get()
        .uri("/api/websites/{id}/stats?startAt={a}&endAt={b}", websiteId, inicio.toEpochMilli(), fim.toEpochMilli())
        .header("Authorization", "Bearer " + token)
        .retrieve()
        .body(Estatisticas.class));
  }

  /** Igual a {@link #estatisticas(Instant, Instant)}, restrito a um pais (codigo ISO de 2 letras). */
  Estatisticas estatisticas(Instant inicio, Instant fim, String pais) {
    return comAutenticacao(() -> http.get()
        .uri("/api/websites/{id}/stats?startAt={a}&endAt={b}&country={p}", websiteId, inicio.toEpochMilli(), fim.toEpochMilli(), pais)
        .header("Authorization", "Bearer " + token)
        .retrieve()
        .body(Estatisticas.class));
  }

  /** Igual a {@link #metricas(String, Instant, Instant, int)}, restrito a um pais. */
  List<Metrica> metricas(String tipo, Instant inicio, Instant fim, int limite, String pais) {
    Metrica[] lista = comAutenticacao(() -> http.get()
        .uri("/api/websites/{id}/metrics?startAt={a}&endAt={b}&type={t}&limit={l}&country={p}",
            websiteId, inicio.toEpochMilli(), fim.toEpochMilli(), tipo, limite, pais)
        .header("Authorization", "Bearer " + token)
        .retrieve()
        .body(Metrica[].class));
    return lista == null ? List.of() : List.of(lista);
  }

  /** Top N de uma dimensao: path, country, referrer, device, browser, os ou event. */
  List<Metrica> metricas(String tipo, Instant inicio, Instant fim, int limite) {
    Metrica[] lista = comAutenticacao(() -> http.get()
        .uri("/api/websites/{id}/metrics?startAt={a}&endAt={b}&type={t}&limit={l}",
            websiteId, inicio.toEpochMilli(), fim.toEpochMilli(), tipo, limite)
        .header("Authorization", "Bearer " + token)
        .retrieve()
        .body(Metrica[].class));
    return lista == null ? List.of() : List.of(lista);
  }

  private <T> T comAutenticacao(java.util.function.Supplier<T> chamada) {
    if (token == null) entrar();
    try {
      return chamada.get();
    } catch (HttpClientErrorException.Unauthorized expirado) {
      entrar();
      return chamada.get();
    }
  }

  private synchronized void entrar() {
    RespostaLogin resposta = http.post()
        .uri("/api/auth/login")
        .body(Map.of("username", usuario, "password", senha))
        .retrieve()
        .onStatus(HttpStatusCode::isError, (req, res) -> {
          throw new IllegalStateException("Umami recusou o login (HTTP " + res.getStatusCode().value() + ")");
        })
        .body(RespostaLogin.class);
    if (resposta == null || resposta.token() == null) throw new IllegalStateException("Umami nao devolveu token");
    token = resposta.token();
  }

  record RespostaLogin(String token) {}

  record Totais(long pageviews, long visitors, long visits, long bounces, long totaltime) {}

  record Estatisticas(long pageviews, long visitors, long visits, long bounces, long totaltime, Totais comparison) {}

  record Metrica(String x, long y) {}
}
