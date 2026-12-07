package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ofertagames.backend.comum.Regiao;
import com.ofertagames.backend.instantgaming.ServicoInstantGaming;
import com.ofertagames.backend.itad.ClienteItad;
import com.ofertagames.backend.itad.DinheiroItad;
import com.ofertagames.backend.itad.LojaItad;
import com.ofertagames.backend.itad.OfertaPrecoItad;
import com.ofertagames.backend.itad.ResultadoPrecoItad;
import com.ofertagames.backend.notificacoes.RepositorioNotificacoes;
import com.ofertagames.backend.steam.ServicoSteam;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

// Cobre a logica adicionada em 10/08/2026: cooldown do refresh manual e cascata de preco pras
// DLCs do jogo. Nao usa Spring context (mocks puros) pra ficar rapido.
class ServicoCatalogoTest {
  @Test void atualizaDlcNosEuaEmLoteESinalizaFalhaRegional() {
    when(jogos.buscarParaAtualizar("base")).thenReturn(Optional.of(jogo(1L, "base-itad", null)));
    when(itad.buscarPrecos("base-itad")).thenReturn(List.of(ofertaItad("base-itad", BigDecimal.TEN)));
    when(jogos.listarDlcsDoJogo(1L, Regiao.BR)).thenReturn(List.of(new ResumoJogo("dlc", "DLC", null, true, null, null, null, null)));
    when(jogos.buscarParaAtualizarPorSlugs(List.of("dlc"))).thenReturn(List.of(jogo(2L, "dlc-itad", null)));
    when(itad.buscarPrecos(List.of("dlc-itad", "base-itad"), Regiao.US)).thenReturn(List.of(ofertaItad("dlc-itad", BigDecimal.ONE)));
    servico.atualizarPrecos("base");
    verify(jogos).substituirOfertasItad(eq(2L), anyList(), eq(Regiao.US));

    // Outro slug/instancia evita o cooldown de uma atualizacao ja concluida.
    servico = new ServicoCatalogo(jogos, itad, steam, notificacoes, instantGaming, indexNow);
    when(itad.buscarPrecos(List.of("dlc-itad", "base-itad"), Regiao.US)).thenThrow(new IllegalStateException("fora"));
    assertEquals(List.of("US"), servico.atualizarPrecos("base").regioesPendentes());
  }

  @Mock private RepositorioJogos jogos;
  @Mock private ClienteItad itad;
  @Mock private ServicoSteam steam;
  @Mock private RepositorioNotificacoes notificacoes;
  @Mock private ServicoInstantGaming instantGaming;
  @Mock private com.ofertagames.backend.sitemap.ServicoIndexNow indexNow;

  private ServicoCatalogo servico;

  @BeforeEach
  void configurar() {
    MockitoAnnotations.openMocks(this);
    servico = new ServicoCatalogo(jogos, itad, steam, notificacoes, instantGaming, indexNow);
  }

  private static JogoParaAtualizar jogo(long id, String itadId, Instant ultimoRefreshManual) {
    return new JogoParaAtualizar(id, "Jogo " + id, itadId, null, false, null, ultimoRefreshManual);
  }

  private static ResultadoPrecoItad ofertaItad(String itadId, BigDecimal preco) {
    OfertaPrecoItad oferta = new OfertaPrecoItad(
        new LojaItad(1, "Steam"),
        new DinheiroItad(preco, "BRL"),
        new DinheiroItad(preco.multiply(BigDecimal.valueOf(2)), "BRL"),
        "https://loja.exemplo/jogo",
        null);
    return new ResultadoPrecoItad(itadId, List.of(oferta));
  }

  @Test
  void lancaNaoEncontradoQuandoSlugNaoExiste() {
    when(jogos.buscarParaAtualizar("inexistente")).thenReturn(Optional.empty());

    assertThrows(ServicoCatalogo.JogoNaoEncontradoException.class, () -> servico.atualizarPrecos("inexistente"));
  }

  @Test
  void refreshManualEncerraOfertasAusentesEEmiteAlerta() {
    when(jogos.buscarParaAtualizar("jogo")).thenReturn(Optional.of(jogo(1L, "itad-1", null)));
    when(itad.buscarPrecos("itad-1")).thenReturn(List.of(new ResultadoPrecoItad("itad-1", List.of())));
    when(jogos.precosMinimos(List.of(1L), Regiao.BR)).thenReturn(
        java.util.Map.of(1L, BigDecimal.TEN), java.util.Map.of(1L, BigDecimal.ONE));

    servico.atualizarPrecos("jogo");

    verify(jogos).substituirOfertasItad(1L, List.of(), Regiao.BR);
    verify(notificacoes).registrarQueda(1L, BigDecimal.TEN, BigDecimal.ONE, Regiao.BR);
  }

  @Test
  void refreshManualPreservaOfertasQuandoItadOmiteJogo() {
    when(jogos.buscarParaAtualizar("jogo")).thenReturn(Optional.of(jogo(1L, "itad-1", null)));
    when(itad.buscarPrecos("itad-1")).thenReturn(List.of());
    servico.atualizarPrecos("jogo");
    verify(jogos, never()).substituirOfertasItad(anyLong(), anyList(), any());
    verify(notificacoes, never()).registrarQueda(anyLong(), any(), any(), any());
  }

  @Test
  void recusaComCooldownQuandoRefreshManualFoiRecente() {
    JogoParaAtualizar jogo = jogo(1L, "itad-1", Instant.now().minusSeconds(60));
    when(jogos.buscarParaAtualizar("jogo")).thenReturn(Optional.of(jogo));

    ServicoCatalogo.RefreshRecenteException erro = assertThrows(
        ServicoCatalogo.RefreshRecenteException.class,
        () -> servico.atualizarPrecos("jogo"));

    // Cooldown de 5min (300s); passaram 60s, entao devem sobrar por volta de 240s.
    assertEquals(240, erro.segundosRestantes(), 2);
    verify(itad, never()).buscarPrecos(anyString());
    verify(jogos, never()).marcarRefreshManual(anyLong());
  }

  @Test
  void permiteRefreshQuandoCooldownJaPassou() {
    JogoParaAtualizar jogo = jogo(1L, "itad-1", Instant.now().minusSeconds(400));
    when(jogos.buscarParaAtualizar("jogo")).thenReturn(Optional.of(jogo));
    when(itad.buscarPrecos("itad-1")).thenReturn(List.of(ofertaItad("itad-1", BigDecimal.TEN)));
    when(jogos.substituirOfertasItad(anyLong(), anyList(), any())).thenReturn(1);
    when(jogos.listarDlcsDoJogo(1L, Regiao.BR)).thenReturn(List.of());
    when(instantGaming.atualizarPrecoImediato(anyLong(), anyString())).thenReturn(false);

    ResultadoAtualizacaoJogo resultado = servico.atualizarPrecos("jogo");

    assertEquals(true, resultado.ok());
    assertEquals(1, resultado.updated());
    verify(jogos, times(1)).marcarRefreshManual(1L);
  }

  @Test
  void permiteRefreshQuandoNuncaFoiAtualizadoAntes() {
    JogoParaAtualizar jogo = jogo(1L, "itad-1", null);
    when(jogos.buscarParaAtualizar("jogo")).thenReturn(Optional.of(jogo));
    when(itad.buscarPrecos("itad-1")).thenReturn(List.of(ofertaItad("itad-1", BigDecimal.TEN)));
    when(jogos.substituirOfertasItad(anyLong(), anyList(), any())).thenReturn(1);
    when(jogos.listarDlcsDoJogo(1L, Regiao.BR)).thenReturn(List.of());
    when(instantGaming.atualizarPrecoImediato(anyLong(), anyString())).thenReturn(false);

    ResultadoAtualizacaoJogo resultado = servico.atualizarPrecos("jogo");

    assertEquals(1, resultado.updated());
  }

  @Test
  void atualizaPrecoDasDlcsJuntoComOJogoBase() {
    JogoParaAtualizar base = jogo(1L, "itad-base", null);
    JogoParaAtualizar dlc1 = jogo(2L, "itad-dlc1", null);
    JogoParaAtualizar dlc2 = jogo(3L, "itad-dlc2", null);

    when(jogos.buscarParaAtualizar("jogo-base")).thenReturn(Optional.of(base));
    when(jogos.listarDlcsDoJogo(1L, Regiao.BR)).thenReturn(List.of(
        new ResumoJogo("dlc-1", "DLC 1", null, true, null, null, null, null),
        new ResumoJogo("dlc-2", "DLC 2", null, true, null, null, null, null)));
    when(jogos.buscarParaAtualizarPorSlugs(List.of("dlc-1", "dlc-2"))).thenReturn(List.of(dlc1, dlc2));

    when(itad.buscarPrecos("itad-base")).thenReturn(List.of(ofertaItad("itad-base", BigDecimal.TEN)));
    when(itad.buscarPrecos(List.of("itad-dlc1", "itad-dlc2"))).thenReturn(List.of(ofertaItad("itad-dlc1", BigDecimal.ONE)));

    when(jogos.substituirOfertasItad(anyLong(), anyList(), any())).thenReturn(1);
    when(instantGaming.atualizarPrecoImediato(anyLong(), anyString())).thenReturn(false);

    ResultadoAtualizacaoJogo resultado = servico.atualizarPrecos("jogo-base");

    // base (1 oferta salva) + dlc1 (1 oferta salva) + dlc2 (sem preco, nao conta) = 2.
    assertEquals(2, resultado.updated());
    // Cooldown/refresh manual e so registrado pro jogo principal, nao pras DLCs.
    verify(itad).buscarPrecos(List.of("itad-dlc1", "itad-dlc2"));
    verify(itad, never()).buscarPrecos("itad-dlc1");
    verify(jogos, times(1)).marcarRefreshManual(1L);
    verify(jogos, never()).marcarRefreshManual(2L);
    verify(jogos, never()).marcarRefreshManual(3L);
  }

  @Test
  void dlcSemFonteDePrecoNaoDerrubaORefreshDoJogoBase() {
    JogoParaAtualizar base = jogo(1L, "itad-base", null);
    JogoParaAtualizar dlcSemPreco = new JogoParaAtualizar(2L, "DLC sem preco", null, null, true, null, null);

    when(jogos.buscarParaAtualizar("jogo-base")).thenReturn(Optional.of(base));
    when(jogos.listarDlcsDoJogo(1L, Regiao.BR)).thenReturn(List.of(
        new ResumoJogo("dlc-sem-preco", "DLC sem preco", null, true, null, null, null, null)));
    when(jogos.buscarParaAtualizarPorSlugs(List.of("dlc-sem-preco"))).thenReturn(List.of(dlcSemPreco));

    when(itad.buscarPrecos("itad-base")).thenReturn(List.of(ofertaItad("itad-base", BigDecimal.TEN)));
    when(jogos.substituirOfertasItad(anyLong(), anyList(), any())).thenReturn(1);
    when(instantGaming.atualizarPrecoImediato(anyLong(), anyString())).thenReturn(false);

    ResultadoAtualizacaoJogo resultado = servico.atualizarPrecos("jogo-base");

    assertEquals(1, resultado.updated());
  }

  @Test
  void lancaSemItadQuandoJogoPrincipalNaoTemNenhumaFonteDePreco() {
    JogoParaAtualizar jogo = new JogoParaAtualizar(1L, "Sem fonte", null, null, false, null, null);
    when(jogos.buscarParaAtualizar("jogo")).thenReturn(Optional.of(jogo));
    when(instantGaming.atualizarPrecoImediato(anyLong(), anyString())).thenReturn(false);

    assertThrows(ServicoCatalogo.JogoSemItadException.class, () -> servico.atualizarPrecos("jogo"));
  }

  // Cobre o botao de admin "Preencher tudo agora" (ver ControladorAdministracao), adicionado em
  // 22/08/2026 pra atualizar metadados/detalhes/conquistas de um jogo especifico na hora.
  @Test
  void preencherTudoLancaNaoEncontradoQuandoSlugNaoExiste() {
    when(jogos.buscarIdPorSlug("inexistente")).thenReturn(Optional.empty());

    assertThrows(ServicoCatalogo.JogoNaoEncontradoException.class, () -> servico.preencherTudoDoJogo("inexistente"));
  }

  @Test
  void preencherTudoNaoTentaDetalhesNemConquistasSemSteamAppId() {
    when(jogos.buscarIdPorSlug("sem-steam")).thenReturn(Optional.of(1L));
    when(jogos.buscarJogoParaMetadadosSteam(1L)).thenReturn(Optional.empty());
    when(jogos.buscarSteamAppId(1L)).thenReturn(Optional.empty());

    ServicoCatalogo.ResultadoPreenchimentoJogo resultado = servico.preencherTudoDoJogo("sem-steam");

    assertEquals(false, resultado.metadadosSteamAtualizados());
    assertEquals(false, resultado.temSteamAppId());
    assertEquals(false, resultado.detalhesAtualizados());
    assertEquals(false, resultado.conquistasAtualizadas());
    verify(steam, never()).buscarDetalhesAplicativo(anyString());
    verify(steam, never()).buscarEsquemaConquistas(anyString());
  }

  @Test
  void preencherTudoForcaMetadadosEmVezDeSoPreencherOQueFalta() {
    when(jogos.buscarIdPorSlug("com-oferta-steam")).thenReturn(Optional.of(1L));
    when(jogos.buscarJogoParaMetadadosSteam(1L))
        .thenReturn(Optional.of(new JogoSteamPendente(1L, "Jogo 1", "https://loja.exemplo/jogo")));
    when(steam.resolverAppIdSteam("https://loja.exemplo/jogo")).thenReturn(Optional.empty());
    when(steam.tituloPareceDlc("Jogo 1")).thenReturn(false);
    when(jogos.buscarSteamAppId(1L)).thenReturn(Optional.empty());

    servico.preencherTudoDoJogo("com-oferta-steam");

    // forcarMetadadosSteam (nao atualizarMetadadosSteam) e quem deve ser chamado - a versao que
    // sobrescreve capa/steam_app_id em vez de so preencher o que estava faltando.
    verify(jogos, times(1)).forcarMetadadosSteam(1L, false, null, null);
    verify(jogos, never()).atualizarMetadadosSteam(anyLong(), any(), any(), any());
  }

  @Test
  void preencherTudoBuscaDetalhesEConquistasQuandoJaTemSteamAppId() {
    when(jogos.buscarIdPorSlug("com-steam")).thenReturn(Optional.of(1L));
    when(jogos.buscarJogoParaMetadadosSteam(1L)).thenReturn(Optional.empty());
    when(jogos.buscarSteamAppId(1L)).thenReturn(Optional.of(730));
    when(steam.buscarDetalhesAplicativo("730")).thenReturn(Optional.empty());
    when(steam.buscarReviews("730")).thenReturn(Optional.empty());
    when(steam.buscarEsquemaConquistas("730")).thenReturn(List.of());

    ServicoCatalogo.ResultadoPreenchimentoJogo resultado = servico.preencherTudoDoJogo("com-steam");

    assertEquals(true, resultado.temSteamAppId());
    assertEquals(false, resultado.detalhesAtualizados());
    assertEquals(false, resultado.conquistasAtualizadas());
    verify(jogos, times(1)).marcarConquistasVerificadas(1L);
  }

  // Issue #24: termo que ja voltou vazio da ITAD nao gasta outra chamada da chave (nem com outra
  // caixa/espacos, que a normalizacao junta na mesma chave).
  @Test
  void buscaSemResultadoNaITADNaoConsultaDeNovoOMesmoTermo() {
    when(jogos.listar(anyInt(), anyInt(), anyString(), anyString(), anyString(), any(), any(), any(), any(), anyList(), any()))
        .thenReturn(List.of());
    when(itad.buscarJogos(anyString())).thenReturn(List.of());

    assertEquals(List.of(), servico.buscarComFallbackItad("jogo que nao existe", Regiao.BR));
    assertEquals(List.of(), servico.buscarComFallbackItad("  Jogo   que NAO existe ", Regiao.BR));

    verify(itad, times(1)).buscarJogos(anyString());
    verify(jogos, never()).salvarJogosItad(anyList());
  }

  // 07/12/2026: falha na ITAD durante a busca virava 500 no GET /api/games/search.
  @Test
  void falhaNaITADDuranteABuscaRespondeVazioEmVezDeEstourar() {
    when(jogos.listar(anyInt(), anyInt(), anyString(), anyString(), anyString(), any(), any(), any(), any(), anyList(), any()))
        .thenReturn(List.of());
    when(itad.buscarJogos(anyString())).thenThrow(new IllegalArgumentException("Not enough variable values"));

    assertEquals(List.of(), servico.buscarComFallbackItad("{search_term_string}", Regiao.BR));
    verify(jogos, never()).salvarJogosItad(anyList());
  }

  // Issue #23: a ITAD omite jogo sem preco no Brasil. Antes o lote sem nenhum preco estourava
  // excecao e ninguem era marcado, entao os mesmos jogos voltavam ao topo da fila pra sempre.
  @Test
  void loteSemNenhumPrecoNaITADMarcaTodosComoSincronizadosSemMexerNasOfertas() {
    var lote = List.of(
        new RepositorioJogos.JogoParaSincronizar(1L, "itad-1"),
        new RepositorioJogos.JogoParaSincronizar(2L, "itad-2"));
    when(itad.buscarPrecos(anyList(), eq(Regiao.BR))).thenReturn(List.of());

    var resultado = servico.atualizarPrecosEmLote(lote);

    assertEquals(0, resultado.jogosAtualizados());
    verify(jogos, never()).substituirOfertasItadEmLote(any(), any());
    verify(jogos).marcarPrecosSincronizados(List.of(1L, 2L));
  }

  @Test
  void loteParcialAtualizaQuemVeioEMarcaTambemQuemAITADOmitiu() {
    var lote = List.of(
        new RepositorioJogos.JogoParaSincronizar(1L, "itad-1"),
        new RepositorioJogos.JogoParaSincronizar(2L, "itad-sem-preco-no-br"));
    when(itad.buscarPrecos(anyList(), eq(Regiao.BR))).thenReturn(List.of(ofertaItad("itad-1", BigDecimal.TEN)));
    when(jogos.substituirOfertasItadEmLote(any(), eq(Regiao.BR))).thenReturn(1);

    var resultado = servico.atualizarPrecosEmLote(lote);

    assertEquals(1, resultado.jogosAtualizados());
    // So o jogo devolvido tem as ofertas substituidas; o omitido e so marcado.
    verify(jogos).substituirOfertasItadEmLote(org.mockito.ArgumentMatchers.argThat(mapa -> mapa.keySet().equals(java.util.Set.of(1L))), eq(Regiao.BR));
    verify(jogos).marcarPrecosSincronizados(List.of(1L, 2L));
  }

  @Test
  void detalhesEmInglesGravamSoOsTextosDaPaginaEmIngles() {
    var destaque = new com.ofertagames.backend.steam.DetalhesAplicativoSteam.DestaqueSteam("Survive", "Build and craft.");
    when(steam.buscarDetalhesAplicativoEmIngles("251570")).thenReturn(Optional.of(new com.ofertagames.backend.steam.DetalhesAplicativoSteam(
        false, null, "Survival horde crafting game", List.of("Action"), List.of("The Fun Pimps"), List.of(), "Jul 25, 2024",
        List.of(), null, null, "About text", List.of(destaque), List.of("Single-player"), "min", "rec", List.of())));

    assertEquals(true, servico.coletarDetalhesIngles(7L, 251570));

    verify(jogos).salvarDetalhesIngles(new RepositorioJogos.DetalhesIngles(7L, "Survival horde crafting game",
        List.of("Action"), "Jul 25, 2024", "About text", List.of(new DetalhesJogo.DestaqueJogo("Survive", "Build and craft.")),
        List.of("Single-player"), "min", "rec"));
  }

  @Test
  void conquistasEmInglesGravamNomeEDescricaoPorApiName() {
    when(steam.buscarEsquemaConquistasEmIngles("251570")).thenReturn(List.of(
        new com.ofertagames.backend.steam.ServicoSteam.ConquistaEsquemaSteam("ACH_DAY7", "Survive 7 Days", "Survive the first horde", "icone", null)));

    assertEquals(true, servico.coletarConquistasIngles(7L, 251570));

    verify(jogos).salvarConquistasIngles(7L, List.of(new RepositorioJogos.ConquistaIngles("ACH_DAY7", "Survive 7 Days", "Survive the first horde")));
  }

  @Test
  void conquistasEmInglesSemRespostaDaSteamNaoGravamNada() {
    when(steam.buscarEsquemaConquistasEmIngles("1")).thenReturn(List.of());
    assertEquals(false, servico.coletarConquistasIngles(1L, 1));
    verify(jogos, never()).salvarConquistasIngles(anyLong(), anyList());
  }

  @Test
  void steamSemRespostaEmInglesNaoGravaNada() {
    when(steam.buscarDetalhesAplicativoEmIngles("1")).thenReturn(Optional.empty());
    assertEquals(false, servico.coletarDetalhesIngles(1L, 1));
    verify(jogos, never()).salvarDetalhesIngles(any());
  }

  @Test
  void jobDeInglesSemATabelaNaoQuebraARodada() {
    when(jogos.listarPendentesDetalhesIngles(anyInt()))
        .thenThrow(new org.springframework.jdbc.BadSqlGrammarException("x", "SELECT", new java.sql.SQLException("relation does not exist")));
    assertEquals(0, servico.preencherDetalhesIngles(40));
  }

  // 17/10/2026: o lote coleta Brasil e EUA; falha so nos EUA nao pode derrubar o Brasil ja gravado
  // nem impedir a marcacao (senao o lote inteiro seria re-tentado 3x pelo job).
  @Test
  void falhaNosPrecosDosEuaNaoDerrubaOLoteDoBrasil() {
    var lote = List.of(new RepositorioJogos.JogoParaSincronizar(1L, "itad-1"));
    when(itad.buscarPrecos(anyList(), eq(Regiao.BR))).thenReturn(List.of(ofertaItad("itad-1", BigDecimal.TEN)));
    when(itad.buscarPrecos(anyList(), eq(Regiao.US))).thenThrow(new IllegalStateException("ITAD fora"));
    when(jogos.substituirOfertasItadEmLote(any(), eq(Regiao.BR))).thenReturn(1);

    var resultado = servico.atualizarPrecosEmLote(lote);

    assertEquals(1, resultado.jogosAtualizados());
    verify(jogos, never()).substituirOfertasItadEmLote(any(), eq(Regiao.US));
    verify(jogos).marcarPrecosSincronizados(List.of(1L));
  }

  @Test
  void loteGravaOfertasDosEuaEmDolarNaRegiaoDosEua() {
    var lote = List.of(new RepositorioJogos.JogoParaSincronizar(1L, "itad-1"));
    when(itad.buscarPrecos(anyList(), eq(Regiao.US))).thenReturn(List.of(ofertaItad("itad-1", BigDecimal.ONE)));

    servico.atualizarPrecosEmLote(lote);

    verify(jogos).substituirOfertasItadEmLote(org.mockito.ArgumentMatchers.argThat(mapa -> mapa.get(1L).stream()
        .allMatch(oferta -> "USD".equals(oferta.moeda()) && oferta.regiao() == Regiao.US)), eq(Regiao.US));
    verify(notificacoes).registrarQuedas(any(), any(), eq(Regiao.US));
  }

  // 17/10/2026: so jogo cujo menor preco mudou vira aviso pro IndexNow.
  @Test
  void loteAvisaOIndexNowSoDosJogosCujoPrecoMudou() {
    var lote = List.of(
        new RepositorioJogos.JogoParaSincronizar(1L, "itad-1"),
        new RepositorioJogos.JogoParaSincronizar(2L, "itad-2"));
    when(itad.buscarPrecos(anyList(), eq(Regiao.BR))).thenReturn(List.of(ofertaItad("itad-1", BigDecimal.TEN), ofertaItad("itad-2", BigDecimal.ONE)));
    when(jogos.precosMinimos(anyList(), eq(Regiao.BR))).thenReturn(
        java.util.Map.of(1L, new BigDecimal("20.00"), 2L, new BigDecimal("1.0")),
        java.util.Map.of(1L, new BigDecimal("10.00"), 2L, new BigDecimal("1.00")));

    servico.atualizarPrecosEmLote(lote);

    verify(indexNow).avisarJogos(java.util.Set.of(1L));
  }

  @Test
  void mesmoPrecoComparaPorValor() {
    assertEquals(true, ServicoCatalogo.mesmoPreco(new BigDecimal("10.0"), new BigDecimal("10.00")));
    assertEquals(true, ServicoCatalogo.mesmoPreco(null, null));
    assertEquals(false, ServicoCatalogo.mesmoPreco(null, BigDecimal.ONE));
    assertEquals(false, ServicoCatalogo.mesmoPreco(BigDecimal.ONE, BigDecimal.TEN));
  }
}
