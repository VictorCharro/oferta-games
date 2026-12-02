package com.ofertagames.backend.comum;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cache em memoria (Caffeine) das leituras caras de catalogo e descontos.
 *
 * <p>E cache por instancia, nao distribuido: cada processo tem o seu, e um deploy zera tudo. Nao
 * ha invalidacao manual — as entradas so expiram por tempo, entao um preco recem-sincronizado
 * pode levar ate um TTL pra aparecer.
 *
 * <p>{@code ServicoAquecimentoCache} reaquece as combinacoes usadas pela Home logo apos cada
 * rodada de precos, pra ninguem pagar o caminho frio (medido em ~2s contra ~46ms quente).
 */
@Configuration
public class ConfiguracaoCache {

  public static final String CACHE_CATALOGO = "catalogoJogos";
  public static final String CACHE_DESCONTOS = "descontosTop";
  public static final String CACHE_AVALIACOES_STEAM = "avaliacoesSteam";
  /**
   * Placar de Mais Vendidos. <b>Tem que ser separado do catalogo:</b> montar o placar chama uma
   * consulta que e cacheada la, e um calculo {@code sync = true} nao pode gravar no mesmo cache que
   * esta calculando ({@code IllegalStateException: Recursive update}, 503 em 26/11/2026). Vale pra
   * qualquer cache novo que seja montado a partir de outro.
   */
  public static final String CACHE_POPULARES = "maisVendidos";

  /**
   * "Jogos parecidos", uma entrada por jogo e regiao (issue #93). Separado do catalogo porque os robos
   * pedem dezenas de milhares de paginas de jogo por dia: no mesmo cache, essas entradas baratas
   * disputavam as 500 vagas com as listagens do catalogo, que sao as caras. Mesmo TTL e limpo junto
   * (os parecidos trazem preco).
   */
  public static final String CACHE_PARECIDOS = "jogosParecidos";

  /**
   * TTL propositalmente <b>maior</b> que o intervalo do job de precos
   * ({@code APP_SYNC_SCHEDULER_PRICE_DELAY_MS}, 10 min).
   *
   * <p>Os dois eram 10 min, e isso criava uma corrida: como {@code ServicoAquecimentoCache} so
   * reaquece <i>depois</i> de cada rodada, a entrada as vezes expirava antes do reaquecimento
   * chegar e o usuario pagava o caminho frio — medido em ~2s contra ~46ms quente. Com folga de
   * 5 min o reaquecimento sempre chega primeiro.
   *
   * <p>Isso nao deixa o preco mais velho na pratica: o aquecimento reescreve as entradas a cada
   * rodada, entao o TTL so vale pras combinacoes que ninguem aquece (paginas fundas do catalogo,
   * filtros incomuns).
   */
  @Bean
  CacheManager cacheManager() {
    CaffeineCacheManager gerenciador = new CaffeineCacheManager(
        CACHE_CATALOGO, CACHE_DESCONTOS, CACHE_AVALIACOES_STEAM, CACHE_POPULARES);
    gerenciador.setCaffeine(Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(15)).maximumSize(500));
    gerenciador.registerCustomCache(CACHE_PARECIDOS,
        Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(15)).maximumSize(1000).build());
    return gerenciador;
  }
}
