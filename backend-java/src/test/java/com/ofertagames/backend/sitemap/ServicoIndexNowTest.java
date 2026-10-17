package com.ofertagames.backend.sitemap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ofertagames.backend.jogos.RepositorioJogos;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class ServicoIndexNowTest {
  private final RepositorioJogos jogos = mock(RepositorioJogos.class);

  private ServicoIndexNow servico(String frontendUrl) {
    return new ServicoIndexNow(jogos, RestClient.builder(), frontendUrl, "chave123");
  }

  @Test void avisaAsDuasLinguasDeCadaJogo() {
    var urls = servico("https://ofertagames.com/").urlsParaAvisar(List.of("hades"), Instant.now());
    assertEquals(List.of("https://ofertagames.com/jogo/hades", "https://ofertagames.com/en/jogo/hades"), urls);
  }

  @Test void naoReenviaOMesmoJogoAntesDoIntervalo() {
    var servico = servico("https://ofertagames.com");
    Instant agora = Instant.now();
    servico.urlsParaAvisar(List.of("hades"), agora);

    assertEquals(List.of(), servico.urlsParaAvisar(List.of("hades"), agora.plus(Duration.ofHours(1))));
    assertEquals(2, servico.urlsParaAvisar(List.of("hades"), agora.plus(Duration.ofHours(13))).size());
  }

  @Test void desligadoForaDeProducao() {
    servico("http://localhost:4200").avisarJogos(Set.of(1L));
    verify(jogos, never()).listarSlugsIndexaveis(any());
  }
}
