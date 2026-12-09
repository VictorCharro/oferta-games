package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.Regiao;
import com.ofertagames.backend.autenticacao.ServicoAutenticacao;
import com.ofertagames.backend.comum.CacheHttp;
import com.ofertagames.backend.comum.ParametrosPublicos;
import com.ofertagames.backend.steam.RespostaAvaliacoesSteam;
import com.ofertagames.backend.steam.ServicoSteam;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/games")
public class ControladorJogos {
  private final RepositorioJogos jogos;
  private final ServicoCatalogo catalogo;
  private final ServicoConquistasJogo conquistasJogo;
  private final ServicoAutenticacao autenticacao;
  private final ServicoSteam steam;
  private final ServicoConquistasSobDemanda conquistasSobDemanda;
  private final ServicoDetalhesInglesSobDemanda detalhesInglesSobDemanda;

  ControladorJogos(
      RepositorioJogos jogos,
      ServicoCatalogo catalogo,
      ServicoConquistasJogo conquistasJogo,
      ServicoAutenticacao autenticacao,
      ServicoSteam steam,
      ServicoConquistasSobDemanda conquistasSobDemanda,
      ServicoDetalhesInglesSobDemanda detalhesInglesSobDemanda) {
    this.jogos = jogos;
    this.catalogo = catalogo;
    this.conquistasJogo = conquistasJogo;
    this.autenticacao = autenticacao;
    this.steam = steam;
    this.conquistasSobDemanda = conquistasSobDemanda;
    this.detalhesInglesSobDemanda = detalhesInglesSobDemanda;
  }

  /**
   * Publico e igual pra todo mundo: as preferencias do usuario que afetam o resultado (lojas,
   * plataforma, faixa de preco) viajam como parametro de URL, entao ja fazem parte da chave de
   * cache.
   */
  @GetMapping
  ResponseEntity<List<ResumoJogo>> listar(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(defaultValue = "rank") String sort,
      @RequestParam(defaultValue = "all") String type,
      @RequestParam(defaultValue = "all") String platform,
      @RequestParam(required = false) Double minPrice,
      @RequestParam(required = false) Double maxPrice,
      @RequestParam(required = false) Double minDiscount,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String stores,
      @RequestParam(required = false) String regiao
  ) {
    // Tudo normalizado ANTES de virar chave do @Cacheable em RepositorioJogos.listar: valor
    // desconhecido cai no padrao, precos em reais inteiros, lojas ordenadas e sem repeticao. Ver
    // ParametrosPublicos (issue #16).
    return ResponseEntity.ok()
        .cacheControl(CacheHttp.publico())
        .body(jogos.listar(
            ParametrosPublicos.pagina(page),
            ParametrosPublicos.tamanhoCatalogo(size),
            ParametrosPublicos.ordenacaoCatalogo(sort),
            ParametrosPublicos.tipo(type),
            ParametrosPublicos.plataforma(platform),
            ParametrosPublicos.precoMinimo(minPrice),
            ParametrosPublicos.precoMaximo(maxPrice),
            ParametrosPublicos.descontoMinimo(minDiscount),
            ParametrosPublicos.busca(q),
            ParametrosPublicos.lojas(stores),
            Regiao.deParametro(regiao)));
  }

  @GetMapping("/search")
  ResponseEntity<?> buscar(@RequestParam(defaultValue = "") String q, @RequestParam(required = false) String regiao) {
    try {
      return ResponseEntity.ok(catalogo.buscarComFallbackItad(q, Regiao.deParametro(regiao)));
    } catch (ServicoCatalogo.BuscaCurtaException erro) {
      return ResponseEntity.badRequest().body(Map.of("error", "Busca muito curta"));
    }
  }

  /**
   * <b>Sem cache HTTP de proposito.</b> O botao "Atualizar precos" recarrega este endpoint logo
   * apos o POST de refresh; com resposta cacheada o usuario veria os precos antigos e concluiria
   * que a atualizacao nao funcionou. Ver {@link CacheHttp}.
   */
  @GetMapping("/{slug}")
  ResponseEntity<DetalheJogo> detalhar(@PathVariable String slug, @RequestParam(required = false) String regiao) {
    return jogos.buscarPorSlug(slug, Regiao.deParametro(regiao))
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  /** Sem cache HTTP: tambem e recarregado logo apos o refresh manual (ver {@link #detalhar}). */
  @GetMapping("/{slug}/historico-precos")
  ResponseEntity<List<RepositorioJogos.PontoHistoricoPreco>> historicoPrecos(
      @PathVariable String slug,
      @RequestParam(defaultValue = "90") int dias,
      @RequestParam(required = false) String regiao
  ) {
    int diasSeguro = Math.min(90, Math.max(1, dias));
    Regiao mercado = Regiao.deParametro(regiao);
    return jogos.buscarIdPorSlug(slug)
        .map(id -> ResponseEntity.ok(jogos.listarHistoricoDePrecos(id, diasSeguro, mercado)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  /**
   * Metadados da Steam (descricao, generos, midia, requisitos). Cacheavel: nao tem preco, entao o
   * botao "Atualizar precos" nao mexe nisso, e o job que preenche so revisita cada jogo a cada
   * 30 dias.
   *
   * <p>{@code ?idioma=en} (site em /en, 17/10/2026): textos em ingles quando ja coletados. Sem eles
   * devolve o portugues, agenda a coleta e nao deixa a resposta em cache, pra proxima visita ja
   * pegar o ingles (ver ServicoDetalhesInglesSobDemanda).
   */
  @GetMapping("/{slug}/detalhes")
  ResponseEntity<DetalhesJogo> detalhes(@PathVariable String slug, @RequestParam(required = false) String idioma) {
    Optional<Long> jogoId = jogos.buscarIdPorSlug(slug);
    if (jogoId.isEmpty()) return ResponseEntity.notFound().build();
    if (!"en".equalsIgnoreCase(idioma)) {
      return jogos.buscarDetalhesJogo(jogoId.get())
          .map(detalhe -> ResponseEntity.ok().cacheControl(CacheHttp.publico()).body(detalhe))
          .orElseGet(() -> ResponseEntity.notFound().build());
    }
    var noIdioma = jogos.buscarDetalhesJogoEmIngles(jogoId.get()).orElse(null);
    if (noIdioma == null) return ResponseEntity.notFound().build();
    if (noIdioma.emIngles()) {
      return ResponseEntity.ok().cacheControl(CacheHttp.publico()).body(noIdioma.detalhes());
    }
    detalhesInglesSobDemanda.agendar(jogoId.get());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(noIdioma.detalhes());
  }

  /**
   * Jogos do mesmo genero e de popularidade parecida, pra secao "Jogos parecidos" da pagina do jogo
   * (ver {@link RepositorioJogos#listarParecidos}). Lista vazia (200) quando nao ha parecido: a
   * secao simplesmente nao aparece. 404 so pra slug que nao existe.
   */
  @GetMapping("/{slug}/parecidos")
  ResponseEntity<List<ResumoJogo>> parecidos(@PathVariable String slug, @RequestParam(required = false) String regiao) {
    return jogos.buscarIdPorSlug(slug)
        .map(id -> ResponseEntity.ok()
            .cacheControl(CacheHttp.publico())
            .body(jogos.listarParecidos(id, Regiao.deParametro(regiao), RepositorioJogos.LIMITE_PARECIDOS)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  /** Base64 padrao da Steam inclui '/' (ex.: AoIFQFZhheAAAAB/goeaBw==); o cursor segue escapado no JSON enviado (#83). */
  static boolean cursorValido(String cursor) {
    return cursor != null && cursor.matches("[A-Za-z0-9%*=_.+/-]{0,200}");
  }

  @GetMapping("/{slug}/avaliacoes/steam")
  ResponseEntity<RespostaAvaliacoesSteam> avaliacoesSteam(
      @PathVariable String slug,
      @RequestParam(defaultValue = "") String cursor,
      @RequestParam(defaultValue = "recent") String ordenacao,
      @RequestParam(defaultValue = "brazilian") String idioma
  ) {
    // Cursor da Steam e opaco mas so tem estes caracteres; outro valor nao gera chamada externa (#83).
    if (!cursorValido(cursor)) {
      return ResponseEntity.badRequest().build();
    }
    return jogos.buscarIdESteamAppIdPorSlug(slug)
        .filter(jogo -> jogo.steamAppId() != null)
        .map(jogo -> steam.buscarAvaliacoes(
            String.valueOf(jogo.steamAppId()),
            cursor,
            ordenacao,
            idioma))
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.ok(
            new RespostaAvaliacoesSteam(null, List.of(), null, false, idioma, ordenacao)));
  }

  /**
   * <b>Nunca cachear publicamente:</b> o {@code Authorization} e opcional, mas quando presente a
   * resposta muda (traz o progresso pessoal). Um cache compartilhado entregaria o progresso de um
   * usuario para outro.
   */
  @GetMapping("/{slug}/conquistas")
  ResponseEntity<RespostaConquistas> conquistas(
      @PathVariable String slug,
      @RequestHeader(value = "Authorization", required = false) String autorizacao,
      @RequestParam(required = false) String idioma
  ) {
    // A pagina do jogo chama esta rota ao abrir, entao ela e o gatilho da coleta sob demanda que
    // substituiu a varredura agendada. Nao bloqueia: agenda, marca "coletando" e responde na hora —
    // o frontend reconsulta sozinho quando essa marca vem, sem precisar de F5.
    boolean coletando = conquistasSobDemanda.agendarSeNecessario(slug);
    String visitanteId = autenticacao.buscarUsuarioPeloCabecalho(autorizacao).orElse(null);
    boolean ingles = "en".equalsIgnoreCase(idioma);
    // Site em /en: conquistas sem traducao ainda saem em portugues e a coleta em ingles e agendada.
    if (ingles) jogos.buscarIdPorSlug(slug).ifPresent(detalhesInglesSobDemanda::agendarConquistas);
    return conquistasJogo.buscar(slug, visitanteId, ingles)
        .map(resposta -> ResponseEntity.ok(resposta.comColeta(coletando)))
        .orElseGet(() -> ResponseEntity.ok(new RespostaConquistas(0, 0, 0, null, List.of(), coletando)));
  }

  @PostMapping("/{slug}/refresh")
  ResponseEntity<?> atualizarPrecos(@PathVariable String slug) {
    try {
      return ResponseEntity.ok(catalogo.atualizarPrecos(slug));
    } catch (ServicoCatalogo.JogoNaoEncontradoException erro) {
      return ResponseEntity.status(404).body(Map.of("error", "Jogo não encontrado"));
    } catch (ServicoCatalogo.JogoSemItadException erro) {
      return ResponseEntity.badRequest().body(Map.of("error", "Jogo sem fonte de preços para atualizar"));
    } catch (ServicoCatalogo.RefreshRecenteException erro) {
      return ResponseEntity.status(429)
          .header("Retry-After", String.valueOf(erro.segundosRestantes()))
          .body(Map.of("error", "Preços atualizados recentemente", "segundosRestantes", erro.segundosRestantes()));
    }
  }
}
