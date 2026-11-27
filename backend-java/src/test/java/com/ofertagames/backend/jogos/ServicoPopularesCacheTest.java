package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ofertagames.backend.comum.ConfiguracaoCache;
import com.ofertagames.backend.comum.Regiao;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

class ServicoPopularesCacheTest {

  @Configuration
  @EnableCaching
  static class LigarCache {}

  /** Chave que cai na mesma posicao interna do cache que a do ranking pedido. */
  private record ChaveVizinha(int hash) {
    @Override public int hashCode() { return hash; }
  }

  // O 503 de 26/11/2026 ("Recursive update"): montar o Mais Vendidos chama RepositorioJogos.listar,
  // que e @Cacheable. Com os dois no MESMO cache, um calculo grava no mapa de dentro do outro, o que
  // o ConcurrentHashMap proibe. No site so estoura quando as duas chaves caem na mesma posicao do
  // mapa; aqui isso e forcado, pra o teste nao depender de sorte.
  @Test void montarOPlacarNaoEscreveNoMesmoCacheQueEstaSendoCalculado() {
    var jogos = mock(RepositorioJogos.class);
    var populares = mock(RepositorioPopulares.class);
    when(populares.faixasDePreco(anyCollection(), anyInt(), any())).thenReturn(Map.of());
    when(populares.posicoes(anyCollection())).thenReturn(new RepositorioPopulares.Posicoes(false, Map.of()));

    new ApplicationContextRunner()
        .withUserConfiguration(LigarCache.class, ConfiguracaoCache.class)
        .withBean(RepositorioJogos.class, () -> jogos)
        .withBean(RepositorioPopulares.class, () -> populares)
        .withBean(ServicoPopulares.class)
        .run(contexto -> {
          var catalogo = contexto.getBean(CacheManager.class).getCache(ConfiguracaoCache.CACHE_CATALOGO);
          when(jogos.listar(anyInt(), anyInt(), anyString(), anyString(), anyString(), any(), any(), any(), any(), any(), any()))
              .thenAnswer(chamada -> catalogo.get(new ChaveVizinha("populares-BR".hashCode()), () -> List.<ResumoJogo>of()));

          var servico = contexto.getBean(ServicoPopulares.class);
          assertDoesNotThrow(() -> servico.listar(Regiao.BR));
        });
  }
}
