package com.ofertagames.backend.jogos;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.ofertagames.backend.comum.GeradorSlug;
import com.ofertagames.backend.comum.LimitePorJanela;
import com.ofertagames.backend.comum.ParametrosPublicos;
import com.ofertagames.backend.comum.Regiao;
import com.ofertagames.backend.itad.ClienteItad;
import com.ofertagames.backend.itad.ItemOfertaItad;
import com.ofertagames.backend.itad.OfertaPrecoItad;
import com.ofertagames.backend.itad.ResultadoBuscaItad;
import com.ofertagames.backend.itad.ResultadoPrecoItad;
import com.ofertagames.backend.instantgaming.ServicoInstantGaming;
import com.ofertagames.backend.notificacoes.RepositorioNotificacoes;
import com.ofertagames.backend.steam.DetalhesAplicativoSteam;
import com.ofertagames.backend.steam.ServicoSteam;
import com.ofertagames.backend.steam.ServicoSteam.ReviewsSteam;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orquestra o catalogo: busca com fallback na ITAD, atualizacao de preco (manual e agendada) e os
 * tres passos de enriquecimento vindos da Steam.
 *
 * <p>Os passos da Steam tem <b>ordem obrigatoria</b>, porque cada um depende do anterior:
 *
 * <ol>
 *   <li>{@link #preencherMetadadosSteam} — resolve {@code games.steam_app_id} (alem de capa e
 *       {@code is_dlc});</li>
 *   <li>{@link #preencherDetalhesJogos} — precisa do {@code steam_app_id} ja resolvido;</li>
 *   <li>{@link #preencherConquistas} — idem.</li>
 * </ol>
 *
 * <p>Consequencia: jogo sem oferta Steam nunca ganha {@code steam_app_id} e portanto fica
 * permanentemente sem as abas Sobre/Review/Conquistas. E limitacao conhecida, nao bug.
 *
 * <p>Os metodos {@code preencher*} sao os que os jobs agendados chamam e processam um lote da
 * fila; {@link #preencherTudoDoJogo} faz os tres de uma vez para um jogo so (botao de admin).
 */
@Service
public class ServicoCatalogo {
  private static final Logger logger = LoggerFactory.getLogger(ServicoCatalogo.class);

  // POST /api/games/{slug}/refresh nao exige login (qualquer visitante ve o botao "Atualizar
  // precos"); este cooldown por jogo segura alguem martelando o botao de UM jogo.
  private static final Duration COOLDOWN_REFRESH_MANUAL = Duration.ofMinutes(5);

  /**
   * ... e este teto global segura quem percorre MUITOS jogos (issue #24): com 110 mil jogos o
   * cooldown por jogo nao limitava nada, e cada refresh e uma chamada a ITAD (mais uma por DLC).
   * 120 por hora e folgado pro uso real do botao; acima disso a resposta e 429 com Retry-After,
   * igual ao cooldown, entao o frontend ja sabe mostrar a contagem.
   */
  private final LimitePorJanela limiteRefreshManual = new LimitePorJanela(120, Duration.ofHours(1));

  /** Chamadas de busca na ITAD por hora, somando todos os visitantes. */
  private final LimitePorJanela limiteBuscasItad = new LimitePorJanela(200, Duration.ofHours(1));

  /** Termos (normalizados) que ja voltaram vazios da ITAD: nao pergunta de novo por 1h. */
  private final Cache<String, Boolean> buscasSemResultadoItad = Caffeine.newBuilder()
      .expireAfterWrite(Duration.ofHours(1))
      .maximumSize(20_000)
      .build();

  private final RepositorioJogos jogos;
  private final ClienteItad itad;
  private final ServicoSteam steam;
  private final RepositorioNotificacoes notificacoes;
  private final ServicoInstantGaming instantGaming;
  private final com.ofertagames.backend.sitemap.ServicoIndexNow indexNow;

  ServicoCatalogo(RepositorioJogos jogos, ClienteItad itad, ServicoSteam steam, RepositorioNotificacoes notificacoes, ServicoInstantGaming instantGaming,
      com.ofertagames.backend.sitemap.ServicoIndexNow indexNow) {
    this.jogos = jogos;
    this.itad = itad;
    this.steam = steam;
    this.notificacoes = notificacoes;
    this.instantGaming = instantGaming;
    this.indexNow = indexNow;
  }

  /**
   * Busca no catalogo local e, so quando nao ha nenhum resultado, consulta a ITAD.
   *
   * <p><b>Efeito colateral:</b> os jogos encontrados na ITAD sao <b>persistidos no catalogo</b>
   * antes de retornar. E por isso que buscar por um jogo inexistente faz ele passar a existir aqui
   * — e um dos caminhos pelos quais o catalogo cresce, junto da coleta agendada.
   *
   * <p>Os jogos recem-salvos entram sem preco: so ganham oferta quando a sincronizacao passar por
   * eles.
   *
   * @param busca termo com no minimo 2 caracteres uteis (apos {@code trim})
   * @return resultados locais quando houver; senao os recem-importados da ITAD; senao lista vazia
   * @throws BuscaCurtaException quando o termo tem menos de 2 caracteres
   */
  public List<ResumoJogo> buscarComFallbackItad(String busca, Regiao regiao) {
    String termo = busca == null ? "" : busca.trim();
    if (termo.length() < 2) {
      throw new BuscaCurtaException();
    }

    // Mesma normalizacao do GET /api/games (caixa e espacos nao mudam o ILIKE), pra "Zelda" e
    // "zelda  " caírem na mesma entrada de cache.
    String normalizado = ParametrosPublicos.busca(termo);
    List<ResumoJogo> locais = jogos.listar(0, 20, "rank", "all", "all", null, null, null, normalizado, List.of(), regiao);
    if (!locais.isEmpty()) {
      return locais;
    }

    // Fallback na ITAD so com freio (issue #24): a rota e anonima, e cada termo sem resultado local
    // gastava uma chamada da chave e ainda gravava no catalogo tudo que a ITAD devolvesse. Um script
    // com palavras aleatorias esgotava a cota e enchia o banco de lixo.
    // - termo que ja nao achou nada na ITAD nao pergunta de novo por 1h;
    // - acima do teto global por hora, responde so com o que existe localmente (vazio).
    if (normalizado == null || buscasSemResultadoItad.getIfPresent(normalizado) != null) {
      return List.of();
    }
    if (!limiteBuscasItad.tentarConsumir()) {
      logger.warn("Teto de buscas na ITAD por hora atingido; respondendo so com o catalogo local");
      return List.of();
    }

    // Termo ja normalizado (e cortado no tamanho maximo). Falha da ITAD nao vira 500: a busca e
    // so um complemento do catalogo local, entao responde vazio e registra o aviso.
    List<ResultadoBuscaItad> encontrados;
    try {
      encontrados = Objects.requireNonNullElse(itad.buscarJogos(normalizado), List.of());
    } catch (RuntimeException falha) {
      logger.warn("Busca na ITAD falhou para o termo informado: {}", falha.toString());
      return List.of();
    }
    if (encontrados.isEmpty()) {
      buscasSemResultadoItad.put(normalizado, Boolean.TRUE);
      return List.of();
    }

    List<RepositorioJogos.JogoParaSalvar> jogosParaSalvar = encontrados.stream()
        .map(jogo -> {
          String slug = jogo.slug() == null || jogo.slug().isBlank() ? GeradorSlug.porTitulo(jogo.title()) : jogo.slug();
          String capa = jogo.assets() == null ? null : jogo.assets().banner400();
          return new RepositorioJogos.JogoParaSalvar(jogo.id(), jogo.title(), slug, capa, null);
        })
        .toList();

    jogos.salvarJogosItad(jogosParaSalvar);

    return jogos.listarPorItadIds(encontrados.stream().map(ResultadoBuscaItad::id).toList(), regiao);
  }

  /**
   * Atualiza na hora os precos de um jogo (botao "Atualizar precos"), incluindo os das DLCs dele.
   *
   * <p>O endpoint e publico, entao o unico freio e o cooldown de 5 min por jogo — que vale so pro
   * <b>jogo principal</b>: as DLCs sao atualizadas junto sem consumir/checar cooldown proprio.
   * Atualizar o jogo base ja cobre as DLCs pra o usuario nao ter que repetir a acao em cada uma.
   *
   * <p>Uma DLC sem fonte de preco e ignorada em silencio; so a ausencia de fonte no jogo principal
   * derruba a operacao.
   *
   * @return total de ofertas gravadas somando jogo base e DLCs
   * @throws JogoNaoEncontradoException slug inexistente
   * @throws RefreshRecenteException ainda dentro do cooldown; carrega os segundos restantes, que
   *     viram {@code Retry-After} e a contagem regressiva no botao
   * @throws JogoSemItadException o jogo principal nao tem ITAD nem Instant Gaming
   */
  public ResultadoAtualizacaoJogo atualizarPrecos(String slug) {
    JogoParaAtualizar jogo = jogos.buscarParaAtualizar(slug).orElseThrow(JogoNaoEncontradoException::new);

    if (jogo.ultimoRefreshManual() != null) {
      Duration decorrido = Duration.between(jogo.ultimoRefreshManual(), Instant.now());
      if (decorrido.compareTo(COOLDOWN_REFRESH_MANUAL) < 0) {
        long restanteSegundos = COOLDOWN_REFRESH_MANUAL.minus(decorrido).toSeconds() + 1;
        throw new RefreshRecenteException(restanteSegundos);
      }
    }
    if (!limiteRefreshManual.tentarConsumir()) {
      throw new RefreshRecenteException(limiteRefreshManual.segundosAteLiberar());
    }
    jogos.marcarRefreshManual(jogo.id());

    int atualizadas = atualizarPrecosDoJogo(jogo, true);

    // As DLCs sao entradas proprias do catalogo (ver "Plataformas e DLCs" em doc.md); atualizar o
    // jogo base deve atualizar o preco delas junto, pra quem clica "Atualizar precos" nao precisar
    // repetir a acao em cada DLC. Busca todas de uma vez (evita 1 query por DLC).
    List<String> slugsDlcs = jogos.listarDlcsDoJogo(jogo.id(), Regiao.BR).stream().map(ResumoJogo::slug).toList();
    List<JogoParaAtualizar> dlcs = jogos.buscarParaAtualizarPorSlugs(slugsDlcs);
    List<String> idsDlcs = dlcs.stream().map(JogoParaAtualizar::itadId)
        .filter(id -> id != null && !id.isBlank()).distinct().toList();
    Map<String, ResultadoPrecoItad> precosDlcs = new LinkedHashMap<>();
    for (int inicio = 0; inicio < idsDlcs.size(); inicio += 200) {
      for (var preco : Objects.requireNonNullElse(itad.buscarPrecos(idsDlcs.subList(inicio, Math.min(inicio + 200, idsDlcs.size()))), List.<ResultadoPrecoItad>of())) {
        if (preco != null && preco.id() != null) precosDlcs.put(preco.id(), preco);
      }
    }
    for (JogoParaAtualizar jogoDlc : dlcs) {
      atualizadas += atualizarPrecosDoJogo(jogoDlc, false, precosDlcs.get(jogoDlc.itadId()));
    }

    List<String> regioesPendentes = new ArrayList<>();
    List<JogoParaAtualizar> todos = new ArrayList<>(dlcs);
    todos.add(jogo);
    atualizadas += atualizarPrecosForaDoBrasil(todos, regioesPendentes);
    return new ResultadoAtualizacaoJogo(true, atualizadas, regioesPendentes);
  }

  /**
   * Busca preco de um jogo nas duas fontes (ITAD e Instant Gaming) e grava o resultado.
   *
   * @param obrigatorio {@code true} exige que ao menos uma fonte tenha respondido — usado pro jogo
   *     principal do refresh. {@code false} (usado pras DLCs) ignora a ausencia de fonte em
   *     silencio, pra uma DLC sem preco nao derrubar o refresh do jogo base
   * @throws JogoSemItadException so quando {@code obrigatorio} e nenhuma fonte trouxe preco
   */
  private int atualizarPrecosDoJogo(JogoParaAtualizar jogo, boolean obrigatorio) {
    boolean temItad = jogo.itadId() != null && !jogo.itadId().isBlank();
    List<ResultadoPrecoItad> resultados = temItad
        ? Objects.requireNonNullElse(itad.buscarPrecos(jogo.itadId()), List.of()) : List.of();
    ResultadoPrecoItad resultado = resultados.stream().filter(r -> r != null && jogo.itadId().equals(r.id())).findFirst().orElse(null);
    return atualizarPrecosDoJogo(jogo, obrigatorio, resultado);
  }

  /** Recebe o preco ja consultado: DLCs compartilham chamadas ITAD de ate 200 IDs. */
  private int atualizarPrecosDoJogo(JogoParaAtualizar jogo, boolean obrigatorio, ResultadoPrecoItad resultado) {
    boolean temItad = jogo.itadId() != null && !jogo.itadId().isBlank();
    int atualizadas = 0;
    if (temItad) {
      if (resultado != null) {
        List<OfertaPrecoItad> ofertasRecebidas = Objects.requireNonNullElse(resultado.deals(), List.of());
        atualizadas += gravarOfertasDoJogo(jogo.id(), resultado, Regiao.BR);
        atualizarMetadadosSteamSeNecessario(jogo, ofertasRecebidas);
      }
    }
    boolean instantGamingAtualizado = instantGaming.atualizarPrecoImediato(jogo.id(), jogo.titulo());
    if (instantGamingAtualizado) {
      atualizadas++;
    }

    if (obrigatorio && !temItad && !instantGamingAtualizado) {
      throw new JogoSemItadException();
    }
    return atualizadas;
  }

  /**
   * Caminho da coleta agendada: busca precos de varios jogos numa chamada so a ITAD e substitui as
   * ofertas do lote inteiro.
   *
   * <p><b>Efeito colateral:</b> compara o menor preco antes e depois de gravar e cria notificacao
   * de queda pra quem monitora o jogo. A comparacao usa {@link RepositorioJogos#precosMinimos},
   * que nao filtra lojas bloqueadas — ver o Javadoc de la. Ao final marca todos como
   * sincronizados, o que os manda pro fim da fila.
   *
   * <p>Jogo do lote que a ITAD nao devolver tem as ofertas <b>preservadas</b>; jogo devolvido mas sem
   * nenhuma oferta valida tem as ofertas ITAD apagadas (ver
   * {@link RepositorioJogos#substituirOfertasItadEmLote}).
   *
   * <p><b>Todo jogo consultado e marcado como sincronizado</b>, inclusive os que a ITAD nao devolveu
   * (issue #23). Ela simplesmente omite jogo sem preco no Brasil (fora de venda no pais, removido,
   * id mesclado). Antes esses jogos ficavam sem marca e, como a fila ordena por
   * {@code last_price_sync_at NULLS FIRST}, voltavam pro comeco toda rodada; com o tempo se juntaram
   * em lotes INTEIROS sem preco — a ITAD respondia vazio, o lote "falhava" 3 vezes (30s de espera) e
   * 588 jogos ficaram parados ha semanas, gerando 806 linhas de erro por dia. Marcados, eles vao pro
   * fim da fila e sao tentados de novo na proxima volta completa, sem travar ninguem.
   *
   * <p>Resposta vazia <b>nao</b> e erro: falha de verdade (HTTP, timeout, chave) ja estoura como
   * excecao no {@code RestClient} e continua sendo re-tentada pelo job.
   */
  public ResultadoAtualizacaoLote atualizarPrecosEmLote(List<RepositorioJogos.JogoParaSincronizar> jogosParaAtualizar) {
    if (jogosParaAtualizar == null || jogosParaAtualizar.isEmpty()) {
      return new ResultadoAtualizacaoLote(0, 0);
    }
    // Jogos cujo menor preco mudou (em qualquer regiao): a pagina deles mudou, os buscadores sao avisados.
    java.util.Set<Long> precoMudou = new java.util.HashSet<>();
    ResultadoAtualizacaoLote brasil = atualizarPrecosEmLote(jogosParaAtualizar, Regiao.BR, precoMudou);
    // EUA isolado (17/10/2026): falha aqui vira aviso no log e nunca derruba o lote do Brasil, que
    // ja foi gravado. Sem isso uma falha so da regiao nova (ou a janela entre o deploy e a migration
    // 004, quando a chave antiga ainda barra a oferta dos EUA) re-tentaria o lote inteiro 3x.
    try {
      atualizarPrecosEmLote(jogosParaAtualizar, Regiao.US, precoMudou);
    } catch (RuntimeException erro) {
      logger.warn("Precos dos EUA nao atualizados neste lote ({} jogos); Brasil seguiu normal",
          jogosParaAtualizar.size(), erro);
    }
    // Mesmos jogos de sempre: os consultados na ITAD (com id dela), inclusive os que ela omitiu.
    jogos.marcarPrecosSincronizados(jogosParaAtualizar.stream()
        .filter(jogo -> jogo.itadId() != null && !jogo.itadId().isBlank())
        .map(RepositorioJogos.JogoParaSincronizar::id).distinct().toList());
    indexNow.avisarJogos(precoMudou);
    return brasil;
  }

  private ResultadoAtualizacaoLote atualizarPrecosEmLote(List<RepositorioJogos.JogoParaSincronizar> jogosParaAtualizar, Regiao regiao,
      java.util.Set<Long> precoMudou) {

    Map<String, Long> jogosPorIdItad = new LinkedHashMap<>();
    for (RepositorioJogos.JogoParaSincronizar jogo : jogosParaAtualizar) {
      if (jogo.itadId() != null && !jogo.itadId().isBlank()) {
        jogosPorIdItad.put(jogo.itadId(), jogo.id());
      }
    }
    if (jogosPorIdItad.isEmpty()) {
      return new ResultadoAtualizacaoLote(0, 0);
    }

    List<ResultadoPrecoItad> resultados = Objects.requireNonNullElse(
        itad.buscarPrecos(new ArrayList<>(jogosPorIdItad.keySet()), regiao), List.of());

    Map<Long, List<OfertaParaSalvar>> ofertasPorJogo = new LinkedHashMap<>();
    for (ResultadoPrecoItad resultado : resultados) {
      if (resultado == null || resultado.id() == null) {
        continue;
      }
      Long jogoId = jogosPorIdItad.get(resultado.id());
      if (jogoId == null) {
        continue;
      }

      ofertasPorJogo.put(jogoId, converterOfertas(jogoId, resultado, regiao));
    }

    int ofertasAtualizadas = 0;
    if (!ofertasPorJogo.isEmpty()) {
      List<Long> jogosIds = new ArrayList<>(ofertasPorJogo.keySet());
      Map<Long, java.math.BigDecimal> precosAnteriores = jogos.precosMinimos(jogosIds, regiao);
      ofertasAtualizadas = jogos.substituirOfertasItadEmLote(ofertasPorJogo, regiao);
      Map<Long, java.math.BigDecimal> precosAtuais = jogos.precosMinimos(jogosIds, regiao);
      notificacoes.registrarQuedas(precosAnteriores, precosAtuais, regiao);
      for (Long jogoId : jogosIds) {
        if (!mesmoPreco(precosAnteriores.get(jogoId), precosAtuais.get(jogoId))) precoMudou.add(jogoId);
      }
    }

    int semPreco = jogosPorIdItad.size() - ofertasPorJogo.size();
    if (semPreco > 0) {
      logger.info("Lote de precos ({}): {} de {} jogos sem preco na ITAD (ofertas mantidas, voltam no proximo ciclo)",
          regiao, semPreco, jogosPorIdItad.size());
    }
    return new ResultadoAtualizacaoLote(ofertasPorJogo.size(), ofertasAtualizadas);
  }

  /** Compara por valor (10.0 == 10.00); os dois nulos tambem contam como iguais. */
  static boolean mesmoPreco(java.math.BigDecimal antes, java.math.BigDecimal depois) {
    if (antes == null || depois == null) return antes == depois;
    return antes.compareTo(depois) == 0;
  }

  /**
   * Ofertas ITAD validas de um jogo, prontas pra gravar na {@code regiao}. Oferta sem loja, preco ou
   * link e descartada (a ITAD as vezes devolve item incompleto).
   */
  private static List<OfertaParaSalvar> converterOfertas(long jogoId, ResultadoPrecoItad resultado, Regiao regiao) {
    List<OfertaParaSalvar> ofertas = new ArrayList<>();
    for (OfertaPrecoItad oferta : Objects.requireNonNullElse(resultado.deals(), List.<OfertaPrecoItad>of())) {
      if (oferta == null
          || oferta.shop() == null
          || oferta.shop().name() == null || oferta.shop().name().isBlank()
          || oferta.price() == null || oferta.price().amount() == null
          || oferta.url() == null || oferta.url().isBlank()) {
        continue;
      }
      ofertas.add(new OfertaParaSalvar(
          jogoId,
          "itad",
          oferta.shop().name(),
          oferta.price().amount(),
          oferta.regular() == null ? null : oferta.regular().amount(),
          regiao.moeda(),
          oferta.url(),
          oferta.voucher(),
          regiao));
    }
    return ofertas;
  }

  /**
   * Troca as ofertas ITAD de UM jogo numa regiao e avisa quem monitora se o menor preco caiu.
   * Resposta presente e vazia encerra as ofertas; jogo omitido pela ITAD nem chega aqui.
   */
  private int gravarOfertasDoJogo(long jogoId, ResultadoPrecoItad resultado, Regiao regiao) {
    var anteriores = jogos.precosMinimos(List.of(jogoId), regiao);
    int gravadas = jogos.substituirOfertasItad(jogoId, converterOfertas(jogoId, resultado, regiao), regiao);
    var atuais = jogos.precosMinimos(List.of(jogoId), regiao);
    notificacoes.registrarQueda(jogoId, anteriores.get(jogoId), atuais.get(jogoId), regiao);
    return gravadas;
  }

  /**
   * Refresh manual nas regioes alem do Brasil (hoje so EUA). Isolado: falha aqui nao derruba o
   * botao "Atualizar precos", que ja atualizou o Brasil.
   */
  private int atualizarPrecosForaDoBrasil(List<JogoParaAtualizar> lista, List<String> pendentes) {
    Map<String, JogoParaAtualizar> porId = new LinkedHashMap<>();
    for (var jogo : lista) if (jogo.itadId() != null && !jogo.itadId().isBlank()) porId.put(jogo.itadId(), jogo);
    var ids = new ArrayList<>(porId.keySet());
    int atualizadas = 0;
    for (int inicio = 0; inicio < ids.size(); inicio += 200) {
      try {
        for (var resultado : Objects.requireNonNullElse(itad.buscarPrecos(ids.subList(inicio, Math.min(inicio + 200, ids.size())), Regiao.US), List.<ResultadoPrecoItad>of())) {
          if (resultado != null && porId.containsKey(resultado.id())) {
            atualizadas += gravarOfertasDoJogo(porId.get(resultado.id()).id(), resultado, Regiao.US);
          }
        }
      } catch (RuntimeException erro) {
        if (!pendentes.contains("US")) pendentes.add("US");
        logger.warn("Refresh manual: lote dos EUA parcialmente atualizado; Brasil preservado");
      }
    }
    return atualizadas;
  }

  public int salvarOfertasDoSync(List<ItemOfertaItad> itens, int deslocamento) {
    if (itens == null || itens.isEmpty()) {
      return 0;
    }

    List<RepositorioJogos.JogoParaSalvar> jogosParaSalvar = new ArrayList<>();
    for (int i = 0; i < itens.size(); i++) {
      ItemOfertaItad item = itens.get(i);
      if (item == null || item.id() == null || item.title() == null || item.deal() == null) {
        continue;
      }
      String slug = item.slug() == null || item.slug().isBlank() ? GeradorSlug.porTitulo(item.title()) : item.slug();
      String capa = item.assets() == null ? null : item.assets().banner400();
      jogosParaSalvar.add(new RepositorioJogos.JogoParaSalvar(item.id(), item.title(), slug, capa, deslocamento + i));
    }

    if (jogosParaSalvar.isEmpty()) {
      return 0;
    }

    Map<String, Long> mapaIds = jogos.salvarJogosItad(jogosParaSalvar).stream()
        .collect(Collectors.toMap(RepositorioJogos.IdJogoItad::itadId, RepositorioJogos.IdJogoItad::id));

    List<String> idsItad = new ArrayList<>(mapaIds.keySet());
    List<ResultadoPrecoItad> resultados = itad.buscarPrecos(idsItad);
    if (resultados == null || resultados.isEmpty()) {
      throw new IllegalStateException("A ITAD nao retornou precos para o lote do sync");
    }

    int atualizadas = 0;
    for (ResultadoPrecoItad resultado : resultados) {
      if (resultado == null || resultado.id() == null) {
        continue;
      }
      Long jogoId = mapaIds.get(resultado.id());
      if (jogoId == null) {
        continue;
      }

      // Jogo recem-descoberto entra com o preco do Brasil; os EUA chegam na coleta agendada.
      atualizadas += gravarOfertasDoJogo(jogoId, resultado, Regiao.BR);
    }

    return atualizadas;
  }

  public int preencherMetadadosSteam(int limite) {
    int atualizados = 0;
    for (JogoSteamPendente pendente : jogos.listarPendentesSteam(limite)) {
      if (processarMetadadosSteam(pendente, false)) atualizados++;
    }
    return atualizados;
  }

  /**
   * Resolve o app id da Steam pela URL da oferta e grava capa, {@code is_dlc} e
   * {@code steam_app_id}.
   *
   * <p>{@code is_dlc} sai do OR entre o sinal da Steam e a heuristica de titulo: a Steam classifica
   * trilha sonora como {@code music}, entao depender so dela deixava esses itens como jogo base.
   *
   * @param forcar {@code false} (lote agendado) preenche so o que falta;
   *     {@code true} (admin) sobrescreve sempre que a Steam devolver algo, pra corrigir dado errado
   * @return sempre {@code true} — grava mesmo quando a Steam nao devolve nada, pra tirar o jogo da
   *     fila e nao ficar reconsultando pra sempre quem simplesmente nao tem pagina na Steam
   */
  private boolean processarMetadadosSteam(JogoSteamPendente pendente, boolean forcar) {
    var appId = steam.resolverAppIdSteam(pendente.url());
    var detalhes = appId.flatMap(steam::buscarDetalhesAplicativo);
    boolean ehDlc = Boolean.TRUE.equals(detalhes.map(DetalhesAplicativoSteam::ehDlc).orElse(null))
        || steam.tituloPareceDlc(pendente.titulo());
    String capa = detalhes.map(DetalhesAplicativoSteam::imagemCabecalho).orElse(null);
    Integer steamAppId = appId.map(Integer::parseInt).orElse(null);
    if (forcar) {
      jogos.forcarMetadadosSteam(pendente.id(), ehDlc, capa, steamAppId);
    } else {
      jogos.atualizarMetadadosSteam(pendente.id(), ehDlc, capa, steamAppId);
    }
    return true;
  }

  // Descricao/generos/reviews vem da mesma chamada appdetails ja usada acima; so persistimos mais campos dela.
  public int preencherDetalhesJogos(int limite) {
    int atualizados = 0;
    for (JogoDetalhesPendente pendente : jogos.listarPendentesDetalhes(limite)) {
      if (processarDetalhesJogo(pendente)) atualizados++;
    }
    return atualizados;
  }

  /**
   * Salva descricao, generos, midia, requisitos, resumo de reviews e a lista de DLCs de um jogo.
   *
   * <p>Exige {@code steam_app_id} ja resolvido. O array {@code dlc} salvo aqui em
   * {@code game_details.dlc_steam_app_ids} e o que alimenta as duas direcoes de DLC na pagina do
   * jogo ({@link RepositorioJogos#listarDlcsDoJogo} e
   * {@link RepositorioJogos#listarJogosBaseDaDlc}).
   *
   * @return {@code false} quando nem detalhes nem reviews vieram — nesse caso nada e gravado e o
   *     jogo <b>continua na fila</b> pra ser tentado de novo
   */
  private boolean processarDetalhesJogo(JogoDetalhesPendente pendente) {
    String appId = String.valueOf(pendente.steamAppId());
    var detalhes = steam.buscarDetalhesAplicativo(appId);
    var reviews = steam.buscarReviews(appId);
    if (detalhes.isEmpty() && reviews.isEmpty()) {
      return false;
    }

    List<DetalhesJogo.DestaqueJogo> destaques = detalhes.map(DetalhesAplicativoSteam::destaques).stream()
        .flatMap(List::stream)
        .map(destaque -> new DetalhesJogo.DestaqueJogo(destaque.titulo(), destaque.texto()))
        .toList();

    jogos.salvarDetalhesJogo(new DetalhesParaSalvar(
        pendente.id(),
        detalhes.map(DetalhesAplicativoSteam::descricaoCurta).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::generos).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::desenvolvedores).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::publicadoras).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::dataLancamento).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::screenshots).orElse(null),
        reviews.map(ReviewsSteam::descricaoNota).orElse(null),
        reviews.map(ReviewsSteam::positivas).orElse(null),
        reviews.map(ReviewsSteam::negativas).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::trailerUrl).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::trailerThumbnail).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::sobreCompleto).orElse(null),
        destaques,
        detalhes.map(DetalhesAplicativoSteam::categorias).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::requisitosMinimos).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::requisitosRecomendados).orElse(null),
        detalhes.map(DetalhesAplicativoSteam::dlcAppIds).orElse(null)));
    return true;
  }

  /**
   * Job leve dos detalhes em ingles (17/10/2026): so os jogos do ranking, ver
   * {@link RepositorioJogos#listarPendentesDetalhesIngles}. Sem a tabela (migration 005 ainda nao
   * aplicada) a rodada nao faz nada e so avisa no log.
   */
  public int preencherDetalhesIngles(int limite) {
    List<JogoDetalhesPendente> pendentes;
    try {
      pendentes = jogos.listarPendentesDetalhesIngles(limite);
    } catch (org.springframework.jdbc.BadSqlGrammarException semTabela) {
      logger.warn("Detalhes em ingles: tabela game_details_en ainda nao existe (migration 005)");
      return 0;
    }
    int atualizados = 0;
    for (JogoDetalhesPendente pendente : pendentes) {
      if (coletarDetalhesIngles(pendente.id(), pendente.steamAppId())) atualizados++;
    }
    return atualizados;
  }

  /**
   * Busca e grava os textos da pagina da Steam em ingles de um jogo (site em /en).
   *
   * @return {@code false} quando a Steam nao respondeu: nada e gravado e o jogo volta na proxima
   */
  public boolean coletarDetalhesIngles(long jogoId, int steamAppId) {
    var detalhes = steam.buscarDetalhesAplicativoEmIngles(String.valueOf(steamAppId));
    if (detalhes.isEmpty()) return false;
    DetalhesAplicativoSteam d = detalhes.get();
    jogos.salvarDetalhesIngles(new RepositorioJogos.DetalhesIngles(
        jogoId,
        d.descricaoCurta(),
        d.generos(),
        d.dataLancamento(),
        d.sobreCompleto(),
        Objects.requireNonNullElse(d.destaques(), List.<DetalhesAplicativoSteam.DestaqueSteam>of()).stream()
            .map(destaque -> new DetalhesJogo.DestaqueJogo(destaque.titulo(), destaque.texto()))
            .toList(),
        d.categorias(),
        d.requisitosMinimos(),
        d.requisitosRecomendados()));
    return true;
  }

  /**
   * Nome e descricao das conquistas de um jogo em ingles (site em /en; icone e percentual ficam so
   * no portugues).
   *
   * @return {@code false} quando a Steam nao devolveu nada: nada e gravado
   */
  public boolean coletarConquistasIngles(long jogoId, int steamAppId) {
    var esquema = steam.buscarEsquemaConquistasEmIngles(String.valueOf(steamAppId));
    if (esquema.isEmpty()) return false;
    jogos.salvarConquistasIngles(jogoId, esquema.stream()
        .map(conquista -> new RepositorioJogos.ConquistaIngles(conquista.nome(), conquista.tituloExibicao(), conquista.descricao()))
        .toList());
    return true;
  }

  // Schema (nomes/descricoes/icones) muda raramente; percentual global e' mesclado na mesma passada.
  public int preencherConquistas(int limite) {
    int atualizados = 0;
    for (JogoDetalhesPendente pendente : jogos.listarPendentesConquistas(limite)) {
      if (processarConquistas(pendente)) atualizados++;
    }
    return atualizados;
  }

  /**
   * Salva o catalogo de conquistas do jogo, mesclando o esquema da Steam com o percentual global
   * de cada uma.
   *
   * <p><b>Cuidado com o retorno:</b> quando o esquema vem vazio (jogo sem conquista nenhuma) este
   * metodo devolve {@code false} <b>mas mesmo assim trabalhou</b> — ele chama
   * {@link RepositorioJogos#marcarConquistasVerificadas}, que e o que tira o jogo da fila.
   * Portanto "0 atualizados" numa rodada nao significa que nada avancou.
   *
   * <p>Essa marcacao e essencial: sem ela os jogos sem conquista voltavam pra fila pra sempre e
   * travavam o backlog (bug corrigido em 09/08/2026).
   *
   * @return {@code true} so quando havia conquistas de fato pra gravar
   */
  /**
   * Coleta as conquistas de um jogo especifico, fora da fila.
   *
   * <p>Usado pela coleta sob demanda ({@code ServicoConquistasSobDemanda}), que substituiu a
   * varredura agendada dos 39 mil jogos com {@code steam_app_id}.
   *
   * @return {@code true} se havia conquistas de fato pra gravar
   */
  public boolean coletarConquistasDoJogo(long jogoId, int steamAppId) {
    return processarConquistas(new JogoDetalhesPendente(jogoId, steamAppId));
  }

  private boolean processarConquistas(JogoDetalhesPendente pendente) {
    String appId = String.valueOf(pendente.steamAppId());
    var esquema = steam.buscarEsquemaConquistas(appId);
    if (esquema.isEmpty()) {
      jogos.marcarConquistasVerificadas(pendente.id());
      return false;
    }
    var percentuais = steam.buscarPercentuaisGlobais(appId);

    List<ConquistaParaSalvar> conquistas = esquema.stream()
        .map(conquista -> new ConquistaParaSalvar(
            conquista.nome(),
            conquista.tituloExibicao(),
            conquista.descricao(),
            conquista.iconeUrl(),
            percentuais.get(conquista.nome())))
        .toList();

    jogos.salvarConquistas(pendente.id(), conquistas);
    return true;
  }

  /**
   * Roda os tres passos da Steam para um unico jogo, na hora — botao de admin "Preencher tudo
   * agora", pra quando nao vale esperar o jogo chegar na vez da fila (que pode levar horas).
   *
   * <p>Executa na ordem obrigatoria (metadados primeiro, pra resolver o {@code steam_app_id} de
   * que detalhes e conquistas dependem) e usa {@code forcar = true} nos metadados, entao aqui
   * <b>sobrescreve</b> capa/{@code steam_app_id} ja existentes — e o proposito: corrigir dado
   * errado.
   *
   * <p>Se mesmo depois do primeiro passo o jogo continuar sem {@code steam_app_id}, detalhes e
   * conquistas sao pulados e o resultado sai com {@code temSteamAppId = false}.
   *
   * @throws JogoNaoEncontradoException slug inexistente
   */
  public ResultadoPreenchimentoJogo preencherTudoDoJogo(String slug) {
    long jogoId = jogos.buscarIdPorSlug(slug).orElseThrow(JogoNaoEncontradoException::new);

    boolean metadadosAtualizados = jogos.buscarJogoParaMetadadosSteam(jogoId)
        .map(pendente -> processarMetadadosSteam(pendente, true))
        .orElse(false);

    Integer steamAppId = jogos.buscarSteamAppId(jogoId).orElse(null);
    boolean detalhesAtualizados = false;
    boolean conquistasAtualizadas = false;
    if (steamAppId != null) {
      JogoDetalhesPendente pendente = new JogoDetalhesPendente(jogoId, steamAppId);
      detalhesAtualizados = processarDetalhesJogo(pendente);
      conquistasAtualizadas = processarConquistas(pendente);
    }

    return new ResultadoPreenchimentoJogo(metadadosAtualizados, steamAppId != null, detalhesAtualizados, conquistasAtualizadas);
  }

  private void atualizarMetadadosSteamSeNecessario(JogoParaAtualizar jogo, List<OfertaPrecoItad> ofertas) {
    if (jogo.capaUrl() != null && jogo.ehDlc() != null) {
      return;
    }

    OfertaPrecoItad ofertaSteam = ofertas.stream()
        .filter(oferta -> oferta.shop() != null && "Steam".equals(oferta.shop().name()))
        .findFirst()
        .orElse(null);
    if (ofertaSteam == null) {
      return;
    }

    var appId = steam.resolverAppIdSteam(ofertaSteam.url());
    var detalhes = appId.flatMap(steam::buscarDetalhesAplicativo);

    Boolean ehDlc = null;
    String capa = null;
    if (jogo.ehDlc() == null) {
      ehDlc = Boolean.TRUE.equals(detalhes.map(DetalhesAplicativoSteam::ehDlc).orElse(null))
          || steam.tituloPareceDlc(jogo.titulo());
    }
    if (jogo.capaUrl() == null) {
      capa = detalhes.map(DetalhesAplicativoSteam::imagemCabecalho).orElse(null);
    }

    Integer steamAppId = appId.map(Integer::parseInt).orElse(null);
    if (ehDlc != null || capa != null || steamAppId != null) {
      jogos.atualizarMetadadosSteam(jogo.id(), ehDlc, capa, steamAppId);
    }
  }

  public static class BuscaCurtaException extends RuntimeException {}
  public static class JogoNaoEncontradoException extends RuntimeException {}
  public static class JogoSemItadException extends RuntimeException {}

  public static class RefreshRecenteException extends RuntimeException {
    private final long segundosRestantes;

    RefreshRecenteException(long segundosRestantes) {
      this.segundosRestantes = segundosRestantes;
    }

    public long segundosRestantes() {
      return segundosRestantes;
    }
  }
  public record ResultadoAtualizacaoLote(int jogosAtualizados, int ofertasAtualizadas) {}

  public record ResultadoPreenchimentoJogo(
      boolean metadadosSteamAtualizados,
      boolean temSteamAppId,
      boolean detalhesAtualizados,
      boolean conquistasAtualizadas) {}
}
