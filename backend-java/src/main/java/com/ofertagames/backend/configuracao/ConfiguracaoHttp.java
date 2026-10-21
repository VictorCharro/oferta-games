package com.ofertagames.backend.configuracao;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;

/** Limites para todas as integracoes que usam o builder gerenciado pelo Spring. */
@Configuration
public class ConfiguracaoHttp {
  @Bean
  RestClientCustomizer limitesHttp() {
    return builder -> builder.requestFactory(factory(Duration.ofSeconds(5), Duration.ofSeconds(20)));
  }

  static JdkClientHttpRequestFactory factory(Duration conexao, Duration resposta) {
    var client = HttpClient.newBuilder().connectTimeout(conexao).build();
    var factory = new JdkClientHttpRequestFactory(client);
    factory.setReadTimeout(resposta);
    return factory;
  }

  /**
   * Mesmos limites, mas so HTTP/1.1. O cliente do Java, em http:// (sem TLS), tenta subir pra HTTP/2
   * com `Upgrade: h2c`; servidores que nao aceitam isso (o Umami, em Node) fecham a conexao sem
   * responder ("header parser received no bytes"). Pra servico interno da rede do Docker.
   */
  public static JdkClientHttpRequestFactory factoryHttp11(Duration conexao, Duration resposta) {
    var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(conexao).build();
    var factory = new JdkClientHttpRequestFactory(client);
    factory.setReadTimeout(resposta);
    return factory;
  }
}
