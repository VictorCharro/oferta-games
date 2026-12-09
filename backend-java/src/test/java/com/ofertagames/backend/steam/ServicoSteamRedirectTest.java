package com.ofertagames.backend.steam;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.Test;

/** resolverAppIdSteam segue redirect na mao e valida cada salto (#85). */
class ServicoSteamRedirectTest {
  private static HttpResponse<Void> resposta(URI uri, int status, String location) {
    HttpHeaders cabecalhos = HttpHeaders.of(location == null ? Map.of() : Map.of("Location", List.of(location)), (a, b) -> true);
    return new HttpResponse<>() {
      public int statusCode() { return status; }
      public java.net.http.HttpRequest request() { return null; }
      public Optional<HttpResponse<Void>> previousResponse() { return Optional.empty(); }
      public HttpHeaders headers() { return cabecalhos; }
      public Void body() { return null; }
      public Optional<SSLSession> sslSession() { return Optional.empty(); }
      public URI uri() { return uri; }
      public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    };
  }

  @Test void seguePorRedirectsAteAPaginaDoApp() {
    List<URI> pedidos = new ArrayList<>();
    var servico = new ServicoSteam(u -> true, u -> {
      pedidos.add(u);
      if (u.getHost().equals("itad.link")) return resposta(u, 302, "https://store.steampowered.com/app/1245620/Elden_Ring/");
      return resposta(u, 200, null);
    });
    assertEquals(Optional.of("1245620"), servico.resolverAppIdSteam("https://itad.link/abc"));
    assertEquals(2, pedidos.size());
  }

  @Test void redirectParaDestinoInternoNaoEhRequisitado() {
    List<URI> pedidos = new ArrayList<>();
    var servico = new ServicoSteam(u -> !u.getHost().equals("169.254.169.254"), u -> {
      pedidos.add(u);
      return resposta(u, 302, "https://169.254.169.254/latest/meta-data/");
    });
    assertTrue(servico.resolverAppIdSteam("https://itad.link/abc").isEmpty());
    assertEquals(1, pedidos.size(), "so o primeiro salto (publico) foi requisitado");
  }

  @Test void redirectParaHttpEhRecusadoPeloValidadorReal() {
    List<URI> pedidos = new ArrayList<>();
    var servico = new ServicoSteam(u -> "https".equals(u.getScheme()), u -> {
      pedidos.add(u);
      return resposta(u, 301, "http://interno/x");
    });
    assertTrue(servico.resolverAppIdSteam("https://itad.link/abc").isEmpty());
    assertEquals(1, pedidos.size());
  }

  @Test void limitaOsSaltosEmLoopDeRedirect() {
    List<URI> pedidos = new ArrayList<>();
    var servico = new ServicoSteam(u -> true, u -> {
      pedidos.add(u);
      return resposta(u, 302, "https://itad.link/outra");
    });
    assertTrue(servico.resolverAppIdSteam("https://itad.link/abc").isEmpty());
    assertEquals(6, pedidos.size());
  }

  @Test void urlOriginalInternaNemEhRequisitada() {
    List<URI> pedidos = new ArrayList<>();
    var servico = new ServicoSteam(u -> false, u -> { pedidos.add(u); return resposta(u, 200, null); });
    // Ainda extrai o app id do proprio texto, sem rede.
    assertEquals(Optional.of("10"), servico.resolverAppIdSteam("https://store.steampowered.com/app/10"));
    assertTrue(pedidos.isEmpty());
  }
}
