package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ofertagames.backend.comum.LimiteConsultasPesadas;
import com.ofertagames.backend.comum.Regiao;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * Caminho nao pre-paginado de {@link RepositorioJogos#listar} (timeout de 07/12/2026): a query nova
 * ({@code melhor_oferta} antes do join) contra a query antiga ({@code LEFT JOIN offers} +
 * {@code GROUP BY} + {@code ARRAY_AGG}), copiada aqui como estava, no mesmo banco e com os mesmos
 * filtros. Postgres real e descartavel (mesma regra do {@link CatalogoPostgresTest}); tudo desfeito
 * com rollback.
 *
 * <p>{@code offers.price} e {@code NOT NULL} no schema, entao "oferta com preco nulo" nao existe;
 * o que da pra ter nulo e {@code regular_price} e o jogo sem oferta nenhuma (ou so com oferta
 * filtrada), e esses casos estao no conjunto de dados.
 */
@EnabledIfEnvironmentVariable(named = "TEST_CATALOGO_JDBC", matches = "jdbc:postgresql://127\\.0\\.0\\.1:.*")
class CatalogoMelhorOfertaPostgresTest {
  Connection conexao;
  JdbcTemplate template;
  NamedParameterJdbcTemplate nomeados;
  RepositorioJogos jogos;
  String consulta;
  Map<String, Object> parametros;

  @BeforeEach void abrir() throws Exception {
    conexao = DriverManager.getConnection(System.getenv("TEST_CATALOGO_JDBC"));
    conexao.setAutoCommit(false);
    var ds = new SingleConnectionDataSource(conexao, true);
    template = new JdbcTemplate(ds);
    nomeados = new NamedParameterJdbcTemplate(ds);
    var real = JdbcClient.create(ds);
    var cliente = mock(JdbcClient.class);
    when(cliente.sql(anyString())).thenAnswer(inv -> {
      consulta = inv.getArgument(0);
      parametros = new HashMap<>();
      var comando = spy(real.sql(consulta));
      doAnswer(p -> {
        parametros.put(p.getArgument(0), p.getArgument(1));
        p.callRealMethod();
        return comando;
      }).when(comando).param(anyString(), any());
      return comando;
    });
    jogos = new RepositorioJogos(cliente, template, new ObjectMapper(), new LimiteConsultasPesadas());
    popular();
  }

  @AfterEach void fechar() throws Exception {
    if (conexao != null) { conexao.rollback(); conexao.close(); }
  }

  /**
   * Ranks distintos e menores precos distintos (fora os nulos), pra ordem ser deterministica nas
   * duas queries. Comentario = melhor oferta esperada no BR sem filtro.
   */
  private void popular() {
    template.update("""
        INSERT INTO games(id,title,slug,rank,is_dlc) VALUES
        (-99101,'Melhoroferta Alfa','mo-alfa',1,false),          -- 40/50 Fanatical (mais barata que a Steam)
        (-99102,'Melhoroferta Beta','mo-beta',2,false),          -- 30/60 Nuuvem (empate de preco: menor id)
        (-99103,'Melhoroferta Gama','mo-gama',3,false),          -- sem oferta
        (-99104,'Melhoroferta Delta','mo-delta',4,false),        -- 20/40 Steam (GOG mais barata e bloqueada)
        (-99105,'Melhoroferta Epsilon','mo-epsilon',5,false),    -- so oferta US
        (-99106,'Melhoroferta Zeta','mo-zeta',6,false),          -- so loja bloqueada
        (-99107,'Melhoroferta Eta Pack','mo-eta',7,true),        -- DLC 10/100
        (-99108,'Melhoroferta Theta','mo-theta',8,false),        -- 15/30 Microsoft (xbox); pc: 25/30 Steam
        (-99109,'Melhoroferta Iota','mo-iota',9,false),          -- 12/null
        (-99110,'Melhoroferta Kappa','mo-kappa',NULL,false),     -- 8/16, sem rank
        (-99111,'Melhoroferta Lambda','mo-lambda',300,false),    -- 70/70, sem desconto
        (-99112,'Melhoroferta Mu','mo-mu',10,NULL),              -- 0/0 (NULLIF), is_dlc nulo
        (-99113,'Melhoroferta Nu','mo-nu',150,false),            -- 45/90; US 1/2
        (-99114,'Melhoroferta Xi','mo-xi',11,false)              -- 33/66 IndieGala
        """);
    template.update("""
        INSERT INTO offers(game_id,source,store_name,price,regular_price,url,updated_at,region,currency) VALUES
        (-99101,'itad','Steam',50,100,'https://alfa-steam.test',now(),'BR','BRL'),
        (-99101,'itad','Fanatical',40,50,'https://alfa-fanatical.test',now(),'BR','BRL'),
        (-99102,'itad','Nuuvem',30,60,'https://beta-nuuvem.test',now(),'BR','BRL'),
        (-99102,'itad','GamersGate',30,90,'https://beta-gg.test',now(),'BR','BRL'),
        (-99104,'itad','GOG',1,100,'https://delta-gog.test',now(),'BR','BRL'),
        (-99104,'itad','Steam',20,40,'https://delta-steam.test',now(),'BR','BRL'),
        (-99105,'itad','Steam',5,10,'https://epsilon-us.test',now(),'US','USD'),
        (-99106,'itad','GOG',7,70,'https://zeta-gog.test',now(),'BR','BRL'),
        (-99107,'itad','Steam',10,100,'https://eta-steam.test',now(),'BR','BRL'),
        (-99108,'itad','Microsoft Store',15,30,'https://www.microsoft.com/theta',now(),'BR','BRL'),
        (-99108,'itad','Steam',25,30,'https://theta-steam.test',now(),'BR','BRL'),
        (-99109,'itad','Steam',12,NULL,'https://iota-steam.test',now(),'BR','BRL'),
        (-99110,'itad','Fanatical',8,16,'https://kappa-fanatical.test',now(),'BR','BRL'),
        (-99111,'itad','Nuuvem',70,70,'https://lambda-nuuvem.test',now(),'BR','BRL'),
        (-99112,'itad','Steam',0,0,'https://mu-steam.test',now(),'BR','BRL'),
        (-99113,'itad','Steam',45,90,'https://nu-steam.test',now(),'BR','BRL'),
        (-99113,'itad','Steam',1,2,'https://nu-us.test',now(),'US','USD'),
        (-99114,'itad','IndieGala Store',33,66,'https://xi-indiegala.test',now(),'BR','BRL')
        """);
  }

  /** Um cenario de {@code listar}: so os parametros que mudam entre os casos. */
  record Cenario(String ordenacao, String tipo, String plataforma, Double precoMinimo, Double precoMaximo,
      Double descontoMinimo, String busca, List<String> lojas, Regiao regiao) {
    static Cenario de(String ordenacao) {
      return new Cenario(ordenacao, "all", "all", null, null, null, null, List.of(), Regiao.BR);
    }
    Cenario tipo(String t) { return new Cenario(ordenacao, t, plataforma, precoMinimo, precoMaximo, descontoMinimo, busca, lojas, regiao); }
    Cenario plataforma(String p) { return new Cenario(ordenacao, tipo, p, precoMinimo, precoMaximo, descontoMinimo, busca, lojas, regiao); }
    Cenario precos(Double min, Double max) { return new Cenario(ordenacao, tipo, plataforma, min, max, descontoMinimo, busca, lojas, regiao); }
    Cenario desconto(Double d) { return new Cenario(ordenacao, tipo, plataforma, precoMinimo, precoMaximo, d, busca, lojas, regiao); }
    Cenario busca(String b) { return new Cenario(ordenacao, tipo, plataforma, precoMinimo, precoMaximo, descontoMinimo, b, lojas, regiao); }
    Cenario lojas(List<String> l) { return new Cenario(ordenacao, tipo, plataforma, precoMinimo, precoMaximo, descontoMinimo, busca, l, regiao); }
    Cenario regiao(Regiao r) { return new Cenario(ordenacao, tipo, plataforma, precoMinimo, precoMaximo, descontoMinimo, busca, lojas, r); }
  }

  static List<Cenario> cenarios() {
    List<Cenario> lista = new ArrayList<>();
    for (String ordem : List.of("discount", "price_asc", "price_desc")) {
      lista.add(Cenario.de(ordem));
      lista.add(Cenario.de(ordem).tipo("game"));
      lista.add(Cenario.de(ordem).tipo("dlc"));
      lista.add(Cenario.de(ordem).regiao(Regiao.US));
      lista.add(Cenario.de(ordem).plataforma("pc"));
      lista.add(Cenario.de(ordem).plataforma("xbox"));
      lista.add(Cenario.de(ordem).lojas(List.of("steam")));
      lista.add(Cenario.de(ordem).lojas(List.of("nuuvem", "fanatical")));
      lista.add(Cenario.de(ordem).precos(10.0, 40.0));
      lista.add(Cenario.de(ordem).desconto(50.0));
      lista.add(Cenario.de(ordem).desconto(0.0).tipo("game").plataforma("pc"));
      lista.add(Cenario.de(ordem).busca("melhoroferta"));
      lista.add(Cenario.de(ordem).busca("melhoroferta theta"));
    }
    // Ordenacao padrao so cai no caminho nao pre-paginado com busca ou filtro de preco.
    lista.add(Cenario.de("rank").busca("melhoroferta"));
    lista.add(Cenario.de("rank").precos(null, 50.0));
    lista.add(Cenario.de("rank").precos(5.0, null).tipo("game"));
    lista.add(Cenario.de("rank").desconto(10.0).lojas(List.of("steam")));
    lista.add(Cenario.de("popularity").precos(null, 45.0));
    return lista;
  }

  @Test void queryNovaDevolveOMesmoQueAAntigaEmTodosOsCenarios() throws Exception {
    for (Cenario c : cenarios()) {
      var nova = listar(c, 0, 100);
      assertTrue(consulta.contains("melhor_oferta"), "caminho nao pre-paginado: " + c);
      var antiga = listarComQueryAntiga(c, 0, 100);
      assertEquals(semOrdemNosEmpatesSemPreco(antiga), semOrdemNosEmpatesSemPreco(nova), "cenario " + c);
    }
  }

  /**
   * Jogos sem preco empatam em {@code price_asc}/{@code price_desc} (a ordenacao so olha o preco),
   * e o Postgres devolve empate em qualquer ordem — na query antiga e na nova. So nesse trecho a
   * comparacao e por conjunto (ordenado por slug); o resto da lista continua comparado na ordem.
   */
  private static List<ResumoJogo> semOrdemNosEmpatesSemPreco(List<ResumoJogo> lista) {
    List<ResumoJogo> resultado = new ArrayList<>();
    List<ResumoJogo> bloco = new ArrayList<>();
    for (ResumoJogo j : lista) {
      if (j.minPrice() == null) { bloco.add(j); continue; }
      bloco.sort(Comparator.comparing(ResumoJogo::slug));
      resultado.addAll(bloco);
      bloco.clear();
      resultado.add(j);
    }
    bloco.sort(Comparator.comparing(ResumoJogo::slug));
    resultado.addAll(bloco);
    return resultado;
  }

  @Test void paginacaoIgualAAntiga() throws Exception {
    // Nos sorts por preco, so jogos com preco: sem preco eles empatam e a fronteira entre paginas
    // ficaria arbitraria (nas duas queries). discount desempata por rank, entao vai inteiro.
    for (Cenario c : List.of(Cenario.de("discount"), Cenario.de("price_asc").precos(0.0, null),
        Cenario.de("price_desc").precos(0.0, null),
        Cenario.de("discount").tipo("game"), Cenario.de("rank").busca("melhoroferta"))) {
      List<ResumoJogo> todasNovas = new ArrayList<>();
      for (int pagina = 0; pagina < 6; pagina++) {
        var nova = listar(c, pagina, 3);
        var antiga = listarComQueryAntiga(c, pagina, 3);
        assertEquals(antiga, nova, "cenario " + c + " pagina " + pagina);
        todasNovas.addAll(nova);
      }
      assertEquals(listar(c, 0, 100), todasNovas, "paginas emendadas = lista inteira: " + c);
    }
  }

  /** Conferencia a mao, sem depender da query antiga. */
  @Test void escolheAMelhorOfertaComOsDesempates() {
    var lista = listar(Cenario.de("price_asc"), 0, 100);
    var porSlug = lista.stream().collect(Collectors.toMap(ResumoJogo::slug, j -> j));
    assertOferta(porSlug.get("mo-alfa"), "40.00", "50.00", "Fanatical", "https://alfa-fanatical.test");
    assertOferta(porSlug.get("mo-beta"), "30.00", "60.00", "Nuuvem", "https://beta-nuuvem.test");
    assertOferta(porSlug.get("mo-delta"), "20.00", "40.00", "Steam", "https://delta-steam.test");
    assertOferta(porSlug.get("mo-iota"), "12.00", null, "Steam", "https://iota-steam.test");
    assertOferta(porSlug.get("mo-nu"), "45.00", "90.00", "Steam", "https://nu-steam.test");
    // Sem oferta visivel no BR: continua na lista, com tudo nulo, e no fim do price_asc.
    for (String slug : List.of("mo-gama", "mo-epsilon", "mo-zeta")) {
      assertOferta(porSlug.get(slug), null, null, null, null);
    }
    assertEquals(List.of("mo-mu", "mo-kappa", "mo-eta"),
        lista.subList(0, 3).stream().map(ResumoJogo::slug).toList());
    assertNull(lista.getLast().minPrice());

    var pc = listar(Cenario.de("price_asc").plataforma("pc"), 0, 100).stream()
        .collect(Collectors.toMap(ResumoJogo::slug, j -> j));
    // "pc" so exclui xbox/playstation/psn — Microsoft Store continua contando (comportamento de
    // antes da reescrita, mantido).
    assertOferta(pc.get("mo-theta"), "15.00", "30.00", "Microsoft Store", "https://www.microsoft.com/theta");
    var xbox = listar(Cenario.de("price_asc").plataforma("xbox"), 0, 100);
    assertEquals(List.of("mo-theta"), xbox.stream().map(ResumoJogo::slug).toList());

    var descontoMinimo = listar(Cenario.de("discount").desconto(50.0), 0, 100);
    assertEquals(List.of("mo-eta", "mo-beta", "mo-delta", "mo-theta", "mo-xi", "mo-nu", "mo-kappa"),
        descontoMinimo.stream().map(ResumoJogo::slug).toList());
  }

  private void assertOferta(ResumoJogo jogo, String preco, String normal, String loja, String url) {
    assertNotNull(jogo);
    assertEquals(preco == null ? null : new BigDecimal(preco), jogo.minPrice(), jogo.slug());
    assertEquals(normal == null ? null : new BigDecimal(normal), jogo.regularPrice(), jogo.slug());
    assertEquals(loja, jogo.storeName(), jogo.slug());
    assertEquals(url, jogo.url(), jogo.slug());
  }

  private List<ResumoJogo> listar(Cenario c, int pagina, int tamanho) {
    return jogos.listar(pagina, tamanho, c.ordenacao(), c.tipo(), c.plataforma(), c.precoMinimo(),
        c.precoMaximo(), c.descontoMinimo(), c.busca(), c.lojas(), c.regiao());
  }

  /**
   * Roda a SQL antiga com os mesmos filtros. Os filtros de jogo e de oferta nao mudaram na
   * reescrita, entao sao tirados da SQL nova que o repositorio acabou de montar; o resto (corpo da
   * query, {@code HAVING} de preco e {@code ORDER BY}) e a copia literal do codigo antigo.
   */
  private List<ResumoJogo> listarComQueryAntiga(Cenario c, int pagina, int tamanho) throws Exception {
    listar(c, pagina, tamanho);
    String nova = consulta;
    Map<String, Object> params = new HashMap<>(parametros);

    String filtrosDeOferta = entre(nova, "WHERE 1=1 ", "\n  ORDER BY o.game_id").trim();
    String blocoJogo = entre(nova, "LEFT JOIN melhor_oferta m ON m.game_id = g.id\n  WHERE 1=1\n", "\n  ORDER BY ");
    String filtroPrecoNovo = (String) invocar("filtroPreco",
        new Class<?>[] {Double.class, Double.class, Double.class}, c.precoMinimo(), c.precoMaximo(), c.descontoMinimo());
    String filtrosDeJogo = filtroPrecoNovo.isEmpty() ? blocoJogo : blocoJogo.replace(filtroPrecoNovo, "");
    assertFalse(filtrosDeJogo.contains("m.min_price") || filtrosDeJogo.contains("m.regular_price"));

    boolean comBusca = params.containsKey("termosRegex");
    String ordemRelevancia = !comBusca ? "" : """
        CASE
          WHEN lower(g.title) = ANY(CAST(:termos AS text[])) THEN 0
          WHEN lower(g.title) LIKE ANY(CAST(:prefixosApelido AS text[])) THEN 1
          WHEN lower(g.title) LIKE ANY(CAST(:termosPrefixo AS text[])) THEN 2
          ELSE 3
        END ASC, length(g.title) ASC, """;

    String antiga = """
        SELECT
          g.slug,
          g.title,
          g.cover_url AS cover_url,
          g.is_dlc AS is_dlc,
          MIN(o.price) AS min_price,
          (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS regular_price,
          (ARRAY_AGG(o.store_name ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS store_name,
          (ARRAY_AGG(o.url ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS url
        FROM games g
        LEFT JOIN offers o ON o.game_id = g.id %s
        WHERE 1=1
        %s
        GROUP BY g.id, g.slug, g.title, g.cover_url, g.is_dlc
        %s
        ORDER BY %s
        LIMIT :tamanho OFFSET :deslocamento
        """.formatted(filtrosDeOferta, filtrosDeJogo,
            filtroPrecoAntigo(c.precoMinimo(), c.precoMaximo(), c.descontoMinimo()),
            ordemRelevancia + ordenarPorAntigo(c.ordenacao()));
    // Arrays de String viram text[] pelo driver, como no JdbcClient.
    return nomeados.query(antiga, params, (rs, i) -> new ResumoJogo(
        rs.getString("slug"), rs.getString("title"), rs.getString("cover_url"),
        rs.getObject("is_dlc", Boolean.class), rs.getBigDecimal("min_price"),
        rs.getBigDecimal("regular_price"), rs.getString("store_name"), rs.getString("url")));
  }

  // ---- copia literal do RepositorioJogos antes da reescrita (07/12/2026) ----

  private static String filtroPrecoAntigo(Double precoMinimo, Double precoMaximo, Double descontoMinimo) {
    List<String> condicoes = new java.util.ArrayList<>();
    if (precoMinimo != null) condicoes.add("MIN(o.price) >= :precoMinimo");
    if (precoMaximo != null) condicoes.add("MIN(o.price) <= :precoMaximo");
    if (descontoMinimo != null) {
      condicoes.add("ROUND((1 - MIN(o.price) / NULLIF((ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1], 0)) * 100) >= :descontoMinimo");
    }
    return condicoes.isEmpty() ? "" : "HAVING " + String.join(" AND ", condicoes);
  }

  private static String ordenarPorAntigo(String ordenacao) {
    return switch (ordenacao) {
      case "discount" -> "ROUND((1 - MIN(o.price) / NULLIF((ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1], 0)) * 100) DESC NULLS LAST, g.rank ASC NULLS LAST";
      case "price_asc" -> "MIN(o.price) ASC NULLS LAST";
      case "price_desc" -> "MIN(o.price) DESC NULLS LAST";
      case "popularity" -> "g.rank ASC NULLS LAST, g.id ASC";
      default -> """
          CASE
            WHEN g.rank <= 200
              AND MIN(o.price) IS NOT NULL
              AND (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] IS NOT NULL
              AND MIN(o.price) < (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] * 0.99
            THEN 0 ELSE 1
          END ASC,
          CASE
            WHEN g.rank <= 200
              AND MIN(o.price) IS NOT NULL
              AND (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] IS NOT NULL
              AND MIN(o.price) < (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] * 0.99
            THEN ROUND((1 - MIN(o.price) / NULLIF((ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1], 0)) * 100)
            ELSE NULL
          END DESC NULLS LAST,
          g.rank ASC NULLS LAST,
          g.id ASC
          """;
    };
  }

  // ---- utilitarios ----

  private static String entre(String texto, String inicio, String fim) {
    int a = texto.indexOf(inicio);
    assertTrue(a >= 0, "nao achei '" + inicio + "' em:\n" + texto);
    a += inicio.length();
    int b = texto.indexOf(fim, a);
    assertTrue(b >= 0, "nao achei '" + fim + "' em:\n" + texto);
    return texto.substring(a, b);
  }

  private static Object invocar(String nome, Class<?>[] tipos, Object... args) throws Exception {
    Method m = RepositorioJogos.class.getDeclaredMethod(nome, tipos);
    m.setAccessible(true);
    return m.invoke(null, args);
  }
}
