package com.ofertagames.backend.perfis;

import com.ofertagames.backend.comum.Regiao;
import com.ofertagames.backend.conexoes.ServicoConexoesSteam;
import com.ofertagames.backend.conexoes.ServicoConexoesXbox;
import com.ofertagames.backend.atividadesperfil.AtividadePerfil;
import com.ofertagames.backend.atividadesperfil.RepositorioAtividadesPerfil;
import com.ofertagames.backend.colecoesperfil.ColecaoPerfil;
import com.ofertagames.backend.colecoesperfil.RepositorioColecoesPerfil;
import com.ofertagames.backend.favoritosperfil.FavoritoPerfilJogo;
import com.ofertagames.backend.favoritosperfil.RepositorioFavoritosPerfil;
import com.ofertagames.backend.jogos.RepositorioJogos;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Monta perfis e aplica privacidade tanto nos totais quanto nos itens aninhados. */
@Service
class ServicoPerfis {
  private static final Set<String> IDENTIFICADORES_RESERVADOS = Set.of(
      "admin", "api", "busca", "catalogo", "configuracoes", "favoritos", "gratuitos",
      "jogo", "login", "mais-vendidos", "monitorados", "perfil", "promocoes", "u",
      // Rotas de 13/09/2026: sem isso alguem registrava /termos como handle e a pagina sumia atras
      // do perfil (o roteador do Angular casa rota fixa antes, mas o link compartilhado confundiria).
      "redefinir-senha", "termos", "privacidade", "conta", "sobre", "contato", "ajuda");
  private final RepositorioPerfis perfis;
  private final ServicoConexoesSteam steam;
  private final ServicoConexoesXbox xbox;
  private final RepositorioFavoritosPerfil favoritosPerfil;
  private final RepositorioColecoesPerfil colecoesPerfil;
  private final RepositorioAtividadesPerfil atividades;
  private final RepositorioBlocosPerfil blocos;
  private final RepositorioJogos jogos;
  private final ValidadorBlocos validador;

  ServicoPerfis(RepositorioPerfis perfis, ServicoConexoesSteam steam, ServicoConexoesXbox xbox, RepositorioFavoritosPerfil favoritosPerfil, RepositorioColecoesPerfil colecoesPerfil, RepositorioAtividadesPerfil atividades, RepositorioBlocosPerfil blocos, RepositorioJogos jogos, com.fasterxml.jackson.databind.ObjectMapper json) { this.perfis = perfis; this.steam = steam; this.xbox = xbox; this.favoritosPerfil = favoritosPerfil; this.colecoesPerfil = colecoesPerfil; this.atividades = atividades; this.blocos = blocos; this.jogos = jogos; this.validador = new ValidadorBlocos(json); }

  RepositorioPerfis.Perfil proprio(String usuarioId) { return perfis.buscarPorUsuario(usuarioId).orElse(null); }

  void salvar(String usuarioId, EntradaPerfil entrada) {
    String handle = normalizarHandle(entrada.handle());
    if (entrada.publico() && handle == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Defina a URL do perfil antes de torná-lo público");
    String avatarUrl = perfis.buscarPorUsuario(usuarioId).map(RepositorioPerfis.Perfil::avatarUrl).orElse(null);
    try { perfis.salvar(usuarioId, new RepositorioPerfis.DadosPerfil(handle, limitar(entrada.nomeExibicao(), 60), limitar(entrada.bio(), 180), avatarUrl, entrada.publico(), entrada.mostrarHoras(), entrada.mostrarConquistas(), entrada.mostrarBiblioteca(), entrada.mostrarFavoritos(), entrada.mostrarAtividades(), entrada.mostrarColecoes())); }
    // So violacao de unicidade (handle repetido) vira 409. Antes era catch de RuntimeException: queda
    // de conexao ou erro de SQL tambem aparecia como "URL ja em uso", confundindo quem salvava e
    // escondendo a falha real do log (issue #28).
    catch (org.springframework.dao.DuplicateKeyException erro) { throw new ResponseStatusException(HttpStatus.CONFLICT, "Esta URL de perfil já está em uso"); }
  }

  void atualizarAvatar(String usuarioId, EntradaAvatar entrada) {
    String avatarUrl = validarUrlPropriaPasta(usuarioId, entrada.avatarUrl(), "URL de avatar invalida");
    double zoom = Math.max(1, Math.min(3, entrada.zoom()));
    int posicaoX = Math.max(0, Math.min(100, entrada.posicaoX()));
    int posicaoY = Math.max(0, Math.min(100, entrada.posicaoY()));
    perfis.atualizarAvatar(usuarioId, avatarUrl, zoom, posicaoX, posicaoY);
  }

  void atualizarBanner(String usuarioId, EntradaBanner entrada) {
    String bannerUrl = validarUrlPropriaPasta(usuarioId, entrada.bannerUrl(), "URL de banner invalida");
    double zoom = Math.max(1, Math.min(3, entrada.zoom()));
    int posicaoX = Math.max(0, Math.min(100, entrada.posicaoX()));
    int posicaoY = Math.max(0, Math.min(100, entrada.posicaoY()));
    perfis.atualizarBanner(usuarioId, bannerUrl, zoom, posicaoX, posicaoY);
  }

  private static String validarUrlPropriaPasta(String usuarioId, String url, String mensagemErro) {
    String valor = url == null ? "" : url.trim();
    if (!ValidadorBlocos.urlDoProprioBucket(usuarioId, valor)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, mensagemErro);
    return valor;
  }

  List<RepositorioBlocosPerfil.BlocoPerfil> blocos(String usuarioId) { return blocos.listar(usuarioId); }

  void atualizarMostrarWishlistSteam(String usuarioId, boolean mostrar) {
    perfis.atualizarMostrarWishlistSteam(usuarioId, mostrar);
  }

  void salvarBlocos(String usuarioId, List<RepositorioBlocosPerfil.BlocoPerfil> entrada) {
    if (entrada == null || entrada.size() > 20) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quantidade de blocos inválida");
    // "conquistas" (sem sufixo) e um tipo aposentado, filtrado em blocosPublicos - o bloco novo de
    // conquistas recentes usa "conquistas-recentes" de proposito, pra nao cair naquele filtro.
    //
    // view_mode tem vocabulario POR TIPO de bloco (a coluna e "modo de visualizacao do bloco"):
    // blocos de jogos usam cards|lista, bloco de imagem usa proporcao|redimensionar. O valor so e
    // lido pelo tipo correspondente, entao um valor de outro vocabulario e inerte - por isso a
    // validacao aqui aceita o conjunto todo em vez de cruzar com o tipo.
    for (RepositorioBlocosPerfil.BlocoPerfil bloco : entrada) {
      if (bloco == null || bloco.id() == null || bloco.tipo() == null || bloco.tipo() == null || bloco.tamanho() == null || bloco.tipoFundo() == null || !bloco.id().matches("^[a-z0-9-]{3,60}$") || !Set.of("favoritos", "biblioteca", "atividade", "platinados", "wishlist", "conquistas-recentes", "mais-jogados", "texto", "imagem", "links").contains(bloco.tipo()) || !Set.of("pequeno", "medio", "largo", "completo").contains(bloco.tamanho()) || !Set.of("padrao", "cor", "imagem", "gradiente").contains(bloco.tipoFundo()) || bloco.opacidade() < 0 || bloco.opacidade() > 85 || (bloco.tipoFundo().equals("cor") && (bloco.valorFundo() == null || !bloco.valorFundo().matches("^#[0-9a-fA-F]{6}$"))) || (bloco.corTexto() != null && !bloco.corTexto().matches("^#[0-9a-fA-F]{6}$")) || (bloco.visualizacao() != null && !Set.of("cards", "lista", "proporcao", "redimensionar").contains(bloco.visualizacao()))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bloco de perfil inválido");
    }
    // Conteudo (texto, links, imagens, gradiente) numa segunda passada, com mensagem especifica:
    // aqui o dono precisa saber O QUE corrigir. Ver ValidadorBlocos (issue #25).
    Map<String, RepositorioBlocosPerfil.BlocoPerfil> anteriores = blocos.listar(usuarioId).stream()
        .collect(java.util.stream.Collectors.toMap(RepositorioBlocosPerfil.BlocoPerfil::id, b -> b, (a, b) -> a));
    for (RepositorioBlocosPerfil.BlocoPerfil bloco : entrada) {
      validador.validar(usuarioId, bloco, anteriores).ifPresent(problema -> {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problema);
      });
    }
    blocos.substituir(usuarioId, entrada);
  }

  /** @param regiao mercado dos precos de favoritos e colecoes, o de quem esta vendo (ver Regiao) */
  PerfilPublico publico(String handle, String visitanteId, Regiao regiao) {
    return publico(handle, visitanteId, regiao, false);
  }

  /** @param ingles nomes das conquistas recentes em ingles quando ja coletados (site em /en) */
  PerfilPublico publico(String handle, String visitanteId, Regiao regiao, boolean ingles) {
    RepositorioPerfis.Perfil perfil = perfis.buscarPorHandle(normalizarHandleObrigatorio(handle)).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    // Privado ou bloqueado pela moderacao: 404 pra quem nao e o dono (sem revelar qual dos dois).
    if ((!perfil.publico() || perfil.bloqueado()) && !perfil.usuarioId().equals(visitanteId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    ServicoConexoesSteam.StatusConexaoSteam status = steam.status(perfil.usuarioId());
    ServicoConexoesXbox.StatusConexaoXbox statusXbox = xbox.status(perfil.usuarioId());
    boolean dono = perfil.usuarioId().equals(visitanteId);
    boolean mostrarBiblioteca = dono || perfil.mostrarBiblioteca();
    boolean mostrarHoras = dono || perfil.mostrarHoras();
    boolean mostrarConquistas = dono || perfil.mostrarConquistas();
    List<ServicoConexoesSteam.JogoBibliotecaSteam> jogosSteam = mostrarBiblioteca ? enriquecerComCatalogSlug(steam.biblioteca(perfil.usuarioId())) : List.of();
    List<ServicoConexoesSteam.JogoBibliotecaSteam> jogosXbox = mostrarBiblioteca ? xbox.biblioteca(perfil.usuarioId()) : List.of();
    List<ServicoConexoesSteam.JogoBibliotecaSteam> jogos = java.util.stream.Stream.concat(jogosSteam.stream(), jogosXbox.stream())
        .map(j -> protegerJogo(j, mostrarHoras, mostrarConquistas)).toList();
    List<FavoritoPerfilJogo> favoritos = dono || perfil.mostrarFavoritos() ? favoritosPerfil.listarPorUsuario(perfil.usuarioId(), regiao) : List.of();
    favoritos = favoritos.stream().map(j -> protegerFavorito(j, mostrarHoras, mostrarConquistas)).toList();
    List<ColecaoPerfil> colecoesBrutas = dono || perfil.mostrarColecoes() ? colecoesPerfil.listarPorUsuario(perfil.usuarioId(), regiao) : List.of();
    // A wishlist da Steam tem toggle proprio (dentro do Organizar da aba Colecoes, nao em
    // Privacidade). Desmarcado, some pra todo mundo, inclusive o dono - ele ve exatamente o que
    // um visitante veria. O checkbox continua visivel de qualquer forma (fica no cabecalho do
    // painel, nao dentro do card da colecao) usando temColecaoWishlistSteam, calculado ANTES
    // desse filtro, pra saber se existe uma wishlist mesmo com ela escondida.
    boolean temColecaoWishlistSteam = colecoesBrutas.stream().anyMatch(ColecaoPerfil::origemSistema);
    List<ColecaoPerfil> colecoes = colecoesBrutas.stream()
        .filter(c -> !c.origemSistema() || perfil.mostrarWishlistSteam())
        .map(c -> new ColecaoPerfil(c.id(), c.nome(), c.origemSistema(), c.jogos().stream()
            .map(j -> protegerFavorito(j, mostrarHoras, mostrarConquistas)).toList()))
        .toList();
    // Mesmo toggle dos contadores de conquista da faixa de estatisticas: quem esconde conquistas
    // nao deve expor quais foram as ultimas.
    List<ServicoConexoesSteam.ConquistaRecenteSteam> conquistasRecentes =
        dono || perfil.mostrarConquistas() ? steam.conquistasRecentes(perfil.usuarioId(), 20, ingles) : List.of();
    boolean mostrarAtividades = dono || perfil.mostrarAtividades();
    List<AtividadePerfil> atividadeRecente = mostrarAtividades ? carregarAtividades(perfil.usuarioId()) : List.of();
    if (!mostrarConquistas) atividadeRecente = atividadeRecente.stream()
        .filter(a -> a.tipo() == null || !a.tipo().startsWith("CONQUISTA")).toList();
    boolean mostrarPlataforma = dono || perfil.mostrarHoras() || perfil.mostrarConquistas() || perfil.mostrarBiblioteca();
    List<String> plataformasConectadas = new java.util.ArrayList<>();
    if (status.conectada() && mostrarPlataforma) plataformasConectadas.add("steam");
    if (statusXbox.conectada() && mostrarPlataforma) plataformasConectadas.add("xbox");
    return new PerfilPublico(perfil.handle(), perfil.nomeExibicao(), perfil.bio(), perfil.avatarUrl(), perfil.avatarZoom(), perfil.avatarPosicaoX(), perfil.avatarPosicaoY(),
        perfil.bannerUrl(), perfil.bannerZoom(), perfil.bannerPosicaoX(), perfil.bannerPosicaoY(),
        dono || perfil.mostrarHoras() ? status.totalMinutos() : null,
        dono || perfil.mostrarConquistas() ? status.conquistasDesbloqueadas() : null,
        dono || perfil.mostrarConquistas() ? status.conquistasTotal() : null,
        dono || perfil.mostrarConquistas() ? status.jogosPlatinados() : null,
        mostrarBiblioteca ? status.totalJogos() + jogosXbox.size() : null,
        plataformasConectadas,
        jogos,
        favoritos,
        colecoes,
        atividadeRecente,
        perfil.mostrarAtividades(), blocosPublicos(perfil, dono), perfil.mostrarWishlistSteam(), temColecaoWishlistSteam,
        conquistasRecentes);
  }

  /** null significa oculto, e nao zero horas/conquistas. */
  static ServicoConexoesSteam.JogoBibliotecaSteam protegerJogo(ServicoConexoesSteam.JogoBibliotecaSteam j, boolean horas, boolean conquistas) {
    return new ServicoConexoesSteam.JogoBibliotecaSteam(j.appId(), j.titulo(), horas ? j.minutosJogadas() : null,
        j.iconeHash(), conquistas ? j.conquistasDesbloqueadas() : null, conquistas ? j.conquistasTotal() : null,
        j.capaUrl(), j.catalogSlug(), conquistas ? j.platinumPosition() : null, j.plataforma());
  }

  static FavoritoPerfilJogo protegerFavorito(FavoritoPerfilJogo j, boolean horas, boolean conquistas) {
    return new FavoritoPerfilJogo(j.slug(), j.steamAppId(), j.titulo(), j.capaUrl(), j.iconeHash(), j.ehDlc(),
        horas ? j.minutosJogadas() : null, conquistas ? j.conquistasDesbloqueadas() : null,
        conquistas ? j.conquistasTotal() : null, j.precoMinimo(), j.precoRegular(), j.favoritadoEm());
  }

  ResultadoAtualizacao solicitarAtualizacao(String handle, String visitanteId) {
    RepositorioPerfis.Perfil perfil = perfis.buscarPorHandle(normalizarHandleObrigatorio(handle))
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    boolean dono = perfil.usuarioId().equals(visitanteId);
    if ((!perfil.publico() || perfil.bloqueado()) && !dono) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    if (!steam.status(perfil.usuarioId()).conectada()) return new ResultadoAtualizacao("sem_conexao", null);
    if (!steam.reservarAtualizacaoPublica(perfil.usuarioId())) return new ResultadoAtualizacao("aguarde", null);
    return new ResultadoAtualizacao("agendada", perfil.usuarioId());
  }

  private static String normalizarHandle(String valor) { if (valor == null || valor.isBlank()) return null; return normalizarHandleObrigatorio(valor); }
  private static String normalizarHandleObrigatorio(String valor) { String handle = valor.trim().toLowerCase(Locale.ROOT); if (!handle.matches("^[a-z0-9][a-z0-9-]{2,29}$")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use de 3 a 30 caracteres: letras minúsculas, números e hífen"); if (IDENTIFICADORES_RESERVADOS.contains(handle)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Esta URL e reservada pelo sistema"); return handle; }
  private static String limitar(String valor, int maximo) { String resultado = valor == null ? "" : valor.trim(); return resultado.length() > maximo ? resultado.substring(0, maximo) : resultado; }

  // Cruza os jogos da biblioteca Steam com o catalogo (por steam_app_id) pra oferecer
  // "Ver no catalogo" nos cards do perfil, quando existir uma entrada correspondente.
  private List<ServicoConexoesSteam.JogoBibliotecaSteam> enriquecerComCatalogSlug(List<ServicoConexoesSteam.JogoBibliotecaSteam> lista) {
    if (lista.isEmpty()) return lista;
    Map<Integer, String> slugs = jogos.buscarSlugsPorSteamAppIds(lista.stream().map(ServicoConexoesSteam.JogoBibliotecaSteam::appId).toList());
    if (slugs.isEmpty()) return lista;
    return lista.stream().map(jogo -> jogo.comCatalogSlug(slugs.get(jogo.appId()))).toList();
  }

  // A atividade e complementar: uma migration pendente nao pode tornar o perfil indisponivel.
  private List<AtividadePerfil> carregarAtividades(String usuarioId) {
    try {
      return atividades.listarPorUsuario(usuarioId, 20);
    } catch (DataAccessException erro) {
      return List.of();
    }
  }

  private List<RepositorioBlocosPerfil.BlocoPerfil> blocosPublicos(RepositorioPerfis.Perfil perfil, boolean dono) {
    return blocos.listar(perfil.usuarioId()).stream()
        // Bloco marcado como Oculto no editor sai do perfil pra TODO MUNDO, inclusive o dono
        // (mesma regra do toggle da wishlist): o dono precisa ver o perfil como os outros veem.
        // O editor nao usa este metodo - ele le GET /me/blocos, que traz os ocultos tambem.
        .filter(RepositorioBlocosPerfil.BlocoPerfil::visivel)
        .filter(bloco -> !Set.of("resumo_favoritos", "horas", "conquistas").contains(bloco.tipo()))
        .filter(bloco -> dono || !"favoritos".equals(bloco.tipo()) || perfil.mostrarFavoritos())
        .filter(bloco -> dono || !"biblioteca".equals(bloco.tipo()) || perfil.mostrarBiblioteca())
        .filter(bloco -> dono || !"atividade".equals(bloco.tipo()) || perfil.mostrarAtividades())
        // Platinados e derivado da biblioteca (conquistasDesbloqueadas/Total de cada jogo Steam),
        // entao depende dos mesmos dados dela, nao so do toggle de conquistas.
        .filter(bloco -> dono || !"platinados".equals(bloco.tipo()) || (perfil.mostrarBiblioteca() && perfil.mostrarConquistas()))
        // Wishlist depende de show_collections (o dado vem de profile_collections) E do toggle
        // proprio show_steam_wishlist - esse ultimo esconde de TODO MUNDO, inclusive o dono
        // (mesma regra da colecao na aba Colecoes, ver "Colecoes de sistema").
        .filter(bloco -> !"wishlist".equals(bloco.tipo()) || ((dono || perfil.mostrarColecoes()) && perfil.mostrarWishlistSteam()))
        // Mesmo toggle da lista de conquistas recentes no PerfilPublico (e dos contadores da
        // faixa de estatisticas): esconder conquistas esconde o bloco tambem.
        .filter(bloco -> dono || !"conquistas-recentes".equals(bloco.tipo()) || perfil.mostrarConquistas())
        // "Mais jogados" e so a biblioteca ordenada por horas: segue o toggle da biblioteca.
        .filter(bloco -> dono || !"mais-jogados".equals(bloco.tipo()) || (perfil.mostrarBiblioteca() && perfil.mostrarHoras()))
        .toList();
  }

  record EntradaPerfil(String handle, String nomeExibicao, String bio, boolean publico, boolean mostrarHoras, boolean mostrarConquistas, boolean mostrarBiblioteca, boolean mostrarFavoritos, boolean mostrarAtividades, boolean mostrarColecoes) {}
  record EntradaAvatar(String avatarUrl, double zoom, int posicaoX, int posicaoY) {}
  record EntradaBanner(String bannerUrl, double zoom, int posicaoX, int posicaoY) {}
  record ResultadoAtualizacao(String status, String usuarioId) {}
  record PerfilPublico(String handle, String nomeExibicao, String bio, String avatarUrl, double avatarZoom, int avatarPosicaoX, int avatarPosicaoY,
      String bannerUrl, double bannerZoom, int bannerPosicaoX, int bannerPosicaoY,
      Long totalMinutos, Long conquistasDesbloqueadas, Long conquistasTotal, Long jogosPlatinados, Long totalJogosBiblioteca, List<String> plataformasConectadas, List<ServicoConexoesSteam.JogoBibliotecaSteam> biblioteca, List<FavoritoPerfilJogo> favoritos, List<ColecaoPerfil> colecoes, List<AtividadePerfil> atividades, boolean mostrarAtividades, List<RepositorioBlocosPerfil.BlocoPerfil> blocos,
      // mostrarWishlistSteam: esconde a colecao "Lista de Desejos (Steam)" de TODO MUNDO quando
      // false, inclusive o dono (ele ve exatamente o que um visitante veria). O dono le esse
      // valor pra saber o estado atual do proprio checkbox no Organizar.
      // temColecaoWishlistSteam: existe uma colecao de wishlist pra esse usuario, independente
      // do toggle acima - o frontend usa isso pra decidir se mostra o checkbox (que precisa
      // continuar visivel mesmo com a colecao escondida, senao ninguem reativaria).
      boolean mostrarWishlistSteam, boolean temColecaoWishlistSteam,
      // Ultimas conquistas com nome e icone do catalogo (ver ServicoConexoesSteam.conquistasRecentes);
      // vazio quando o perfil esconde conquistas ou nao tem Steam conectada.
      List<ServicoConexoesSteam.ConquistaRecenteSteam> conquistasRecentes) {}
}
