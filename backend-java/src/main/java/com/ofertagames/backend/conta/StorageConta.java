package com.ofertagames.backend.conta;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** Remove os bytes pela API Storage com a permissao do titular, sem chave administrativa. */
@Service
class StorageConta {
  private final RestClient client;

  StorageConta(RestClient.Builder builder, @Value("${app.supabase.url}") String url,
      @Value("${app.supabase.anon-key}") String anonKey) {
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(5));
    factory.setReadTimeout(Duration.ofSeconds(15));
    client = builder.baseUrl(url + "/storage/v1").requestFactory(factory)
        .defaultHeader("apikey", anonKey).build();
  }

  void remover(String autorizacao, List<String> caminhos) {
    if (caminhos.isEmpty() || caminhos.size() > 1000) throw new IllegalArgumentException("Lote invalido");
    client.method(HttpMethod.DELETE).uri("/object/avatars")
        .header(HttpHeaders.AUTHORIZATION, autorizacao).contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("prefixes", caminhos)).retrieve().toBodilessEntity();
  }
}
