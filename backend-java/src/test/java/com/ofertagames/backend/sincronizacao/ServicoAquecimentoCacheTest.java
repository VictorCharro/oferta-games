package com.ofertagames.backend.sincronizacao;

import static org.mockito.Mockito.*;
import com.ofertagames.backend.comum.ConfiguracaoCache;
import com.ofertagames.backend.comum.Regiao;
import com.ofertagames.backend.descontos.RepositorioDescontos;
import com.ofertagames.backend.jogos.RepositorioJogos;
import com.ofertagames.backend.jogos.ServicoPopulares;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

class ServicoAquecimentoCacheTest {
  @Test void reaqueceLancamentosDepoisDeInvalidarDescontos() {
    var manager = mock(CacheManager.class);
    var cache = mock(Cache.class);
    var descontos = mock(RepositorioDescontos.class);
    when(manager.getCache(ConfiguracaoCache.CACHE_DESCONTOS)).thenReturn(cache);
    new ServicoAquecimentoCache(manager, mock(RepositorioJogos.class), descontos, mock(ServicoPopulares.class)).aquecer();
    var ordem = inOrder(cache, descontos);
    ordem.verify(cache).clear();
    ordem.verify(descontos).listarLancamentos(Regiao.BR);
    // O site em ingles abre em dolar: os EUA tambem saem aquecidos.
    verify(descontos).listarLancamentos(Regiao.US);
    verify(descontos).listarTopo("rank", "all", Regiao.US);
  }

  // O placar tem cache proprio: precisa ser limpo junto (senao mostra preco velho) e voltar quente.
  @Test void limpaEReaqueceOPlacarDeMaisVendidos() {
    var manager = mock(CacheManager.class);
    var cache = mock(Cache.class);
    var populares = mock(ServicoPopulares.class);
    when(manager.getCache(ConfiguracaoCache.CACHE_POPULARES)).thenReturn(cache);
    new ServicoAquecimentoCache(manager, mock(RepositorioJogos.class), mock(RepositorioDescontos.class), populares).aquecer();
    var ordem = inOrder(cache, populares);
    ordem.verify(cache).clear();
    ordem.verify(populares).listar(Regiao.BR);
    verify(populares).listar(Regiao.US);
  }

  /** Issue #93: parecidos tem cache proprio, e continua sendo limpo depois da rodada de precos. */
  @org.junit.jupiter.api.Test
  void limpaOsParecidosDepoisDaRodada() {
    var manager = mock(CacheManager.class);
    var cache = mock(Cache.class);
    when(manager.getCache(ConfiguracaoCache.CACHE_PARECIDOS)).thenReturn(cache);
    new ServicoAquecimentoCache(manager, mock(RepositorioJogos.class), mock(RepositorioDescontos.class), mock(ServicoPopulares.class)).aquecer();
    org.mockito.Mockito.verify(cache).clear();
    org.junit.jupiter.api.Assertions.assertNotEquals(ConfiguracaoCache.CACHE_CATALOGO, ConfiguracaoCache.CACHE_PARECIDOS);
  }
}
