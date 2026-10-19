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
}
