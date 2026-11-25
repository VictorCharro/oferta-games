package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.ConfiguracaoCache;
import com.ofertagames.backend.comum.Regiao;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Mais Vendidos (25/11/2026): os jogos em ordem de POPULARIDADE (Steam mais vendidos + ITAD, ver
 * ServicoRankingJogos). Ate aqui a pagina usava a ordem padrao do catalogo, que poe os maiores
 * descontos na frente: os 40 itens tinham 85-95% off e eram os mesmos do Catalogo.
 */
@Service
public class ServicoPopulares {
  /** A pagina mostra 40 e filtra dentro destes (em promocao, ate R$ 50, gratis). */
  static final int QUANTIDADE = 100;
  static final int DIAS = 90;

  private final RepositorioJogos jogos;
  private final RepositorioPopulares populares;

  ServicoPopulares(RepositorioJogos jogos, RepositorioPopulares populares) {
    this.jogos = jogos;
    this.populares = populares;
  }

  @Cacheable(value = ConfiguracaoCache.CACHE_CATALOGO, key = "'populares-' + #regiao.name()", sync = true)
  public List<JogoPopular> listar(Regiao regiao) {
    List<ResumoJogo> resumos = jogos.listar(0, QUANTIDADE, "popularity", "game", "all", null, null, null, null, List.of(), regiao);
    List<String> slugs = resumos.stream().map(ResumoJogo::slug).toList();
    var faixas = populares.faixasDePreco(slugs, DIAS, regiao);
    var posicoes = populares.posicoes(slugs);
    return resumos.stream().map(r -> montar(r, faixas.get(r.slug()), posicoes)).toList();
  }

  static JogoPopular montar(ResumoJogo r, RepositorioPopulares.FaixaPreco faixa, RepositorioPopulares.Posicoes posicoes) {
    var posicao = posicoes.porSlug().get(r.slug());
    boolean comparavel = posicoes.temReferencia() && posicao != null;
    Integer variacao = comparavel && posicao.anterior() != null ? posicao.anterior() - posicao.atual() : null;
    boolean novo = comparavel && posicao.anterior() == null;
    return new JogoPopular(r.slug(), r.title(), r.coverUrl(), r.isDlc(), r.minPrice(), r.regularPrice(), r.storeName(), r.url(),
        faixa == null ? null : faixa.minimo(), faixa == null ? null : faixa.maximo(), variacao, novo);
  }
}
