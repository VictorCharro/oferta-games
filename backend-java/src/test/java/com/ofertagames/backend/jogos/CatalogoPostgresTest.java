package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ofertagames.backend.comum.LimiteConsultasPesadas;
import com.ofertagames.backend.comum.Regiao;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** SQL real em PostgreSQL descartavel local. Cada teste desfaz seus dados e DDL com rollback. */
@EnabledIfEnvironmentVariable(named = "TEST_CATALOGO_JDBC", matches = "jdbc:postgresql://127\\.0\\.0\\.1:.*")
class CatalogoPostgresTest {
  @Test void descontoUsaPrecoOriginalDaMesmaOfertaERegiao() {
    template.update("INSERT INTO games(id,title,slug,rank,is_dlc) VALUES (-99001,'Oferta coerente','oferta-coerente-p2',1,false)");
    template.update("""
        INSERT INTO offers(game_id,source,store_name,price,regular_price,url,updated_at,region,currency) VALUES
        (-99001,'itad','Steam',50,100,'https://steam.test',now(),'BR','BRL'),
        (-99001,'itad','Outra',90,300,'https://outra.test',now(),'BR','BRL'),
        (-99001,'itad','Steam US',20,80,'https://us.test',now(),'US','USD')
        """);
    for (String ordem : List.of("rank", "popularity", "discount", "price_asc")) {
      var lista = jogos.listar(0, 20, ordem, "all", "all", null, null, null, "Oferta coerente", List.of(), Regiao.BR);
      assertEquals(1, lista.size());
      assertEquals(new BigDecimal("50.00"), lista.getFirst().minPrice());
      assertEquals(new BigDecimal("100.00"), lista.getFirst().regularPrice());
    }
    assertTrue(jogos.listar(0,20,"discount","all","all",null,null,80.0,"Oferta coerente",List.of(),Regiao.BR).isEmpty());
    var us = jogos.listar(0,20,"discount","all","all",null,null,null,"Oferta coerente",List.of(),Regiao.US);
    assertEquals(new BigDecimal("80.00"), us.getFirst().regularPrice());
    var prePaginada = jogos.listar(0,20,"popularity","all","all",null,null,null,null,List.of(),Regiao.BR);
    assertEquals(new BigDecimal("100.00"), prePaginada.stream().filter(j -> j.slug().equals("oferta-coerente-p2")).findFirst().orElseThrow().regularPrice());
  }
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
  }

  @AfterEach void fechar() throws Exception {
    if (conexao != null) { conexao.rollback(); conexao.close(); }
  }

  @Test void preservaAncoraDoHistoricoAposPoda() {
    template.update("INSERT INTO games(id,title,slug) VALUES (-99001,'Teste historico','teste-historico-revisao')");
    template.update("INSERT INTO price_history(game_id,price,captured_at) VALUES (-99001,10,now()-interval '120 days'),(-99001,20,now()-interval '100 days'),(-99001,30,now()-interval '10 days')");
    jogos.podarHistoricoDePrecos(90);
    assertEquals(2, template.queryForObject("SELECT count(*) FROM price_history WHERE game_id=-99001", Integer.class));
    var pontos = jogos.listarHistoricoDePrecos(-99001, 90, Regiao.BR);
    assertEquals(new BigDecimal("20.00"), pontos.getFirst().price());
    assertTrue(Duration.between(pontos.getFirst().capturadoEm(), Instant.now()).toDays() >= 89);
    assertEquals(new BigDecimal("30.00"), pontos.getLast().price());
  }

  @Test void expiraRankingSomenteQuandoAutorizadoPelaColetaCompleta() {
    String id = UUID.randomUUID().toString();
    template.update("INSERT INTO games(id, title, slug, rank, rank_updated_at) VALUES (-99001,'Velho','velho-revisao',1,now()-interval '8 days')");
    template.update("INSERT INTO games(id, itad_id, title, slug, rank) VALUES (-99002,?::uuid,'Atual','atual-revisao',2)", id);
    jogos.atualizarRanksPorItadId(Map.of(id, 2), false);
    assertEquals(1, template.queryForObject("SELECT rank FROM games WHERE id=-99001", Integer.class));
    jogos.atualizarRanksPorItadId(Map.of(id, 2), true);
    assertNull(template.queryForObject("SELECT rank FROM games WHERE id=-99001", Integer.class));
    assertEquals(2, template.queryForObject("SELECT rank FROM games WHERE id=-99002", Integer.class));
  }

  /** Issue #92: a rodada de precos gravava tudo de novo (DELETE + INSERT) mesmo sem nada mudar. */
  @Test void substituicaoEmLoteSoReescreveOQueMudou() {
    template.update("INSERT INTO games(id,title,slug) VALUES (-99001,'Teste lote','teste-lote-revisao')");
    template.update("""
        INSERT INTO offers(game_id,source,store_name,price,regular_price,currency,url,voucher_code,updated_at,region) VALUES
        (-99001,'itad','Igual',10,20,'BRL','https://igual.test',NULL,now()-interval '1 day','BR'),
        (-99001,'itad','Muda',30,40,'BRL','https://muda.test',NULL,now()-interval '1 day','BR'),
        (-99001,'itad','Sumiu',50,60,'BRL','https://sumiu.test',NULL,now()-interval '1 day','BR'),
        (-99001,'itad','Igual',5,8,'USD','https://us.test',NULL,now()-interval '1 day','US'),
        (-99001,'instant_gaming','Instant Gaming',15,25,'BRL','https://ig.test',NULL,now()-interval '1 day','BR')
        """);
    var antes = linhasDeOferta();

    int processadas = jogos.substituirOfertasItadEmLote(Map.of(-99001L, List.of(
        oferta("Igual", "10.00", "20.00", "https://igual.test"),
        oferta("Muda", "25.00", "40.00", "https://muda.test"),
        oferta("Nova", "70.00", "80.00", "https://nova.test"))), Regiao.BR);

    var depois = linhasDeOferta();
    assertEquals(3, processadas);
    // Igual: a mesma linha fisica de antes (nem apagada, nem atualizada).
    assertEquals(antes.get("BR:Igual"), depois.get("BR:Igual"));
    // Mudou: mesmo id, preco novo.
    assertEquals(antes.get("BR:Muda").split("\\|")[0], depois.get("BR:Muda").split("\\|")[0]);
    assertTrue(depois.get("BR:Muda").contains("|25.00|"));
    assertFalse(depois.containsKey("BR:Sumiu"));
    assertTrue(depois.containsKey("BR:Nova"));
    // Outra regiao e outra fonte intocadas.
    assertEquals(antes.get("US:Igual"), depois.get("US:Igual"));
    assertEquals(antes.get("BR:Instant Gaming"), depois.get("BR:Instant Gaming"));
  }

  private OfertaParaSalvar oferta(String loja, String preco, String normal, String url) {
    return new OfertaParaSalvar(-99001L, "itad", loja, new BigDecimal(preco), new BigDecimal(normal), "BRL", url, null, Regiao.BR);
  }

  private Map<String, String> linhasDeOferta() {
    Map<String, String> linhas = new HashMap<>();
    template.query("SELECT region, store_name, id, price, updated_at, ctid::text AS lugar FROM offers WHERE game_id=-99001",
        rs -> { linhas.put(rs.getString("region") + ":" + rs.getString("store_name"),
            rs.getLong("id") + "|" + rs.getBigDecimal("price") + "|" + rs.getString("updated_at") + "|" + rs.getString("lugar")); });
    return linhas;
  }

  @Test void gratuitosTemporariosSoTrazBrindeComPrecoNormalEEpicPrimeiro() {
    template.update("INSERT INTO games(id,title,slug,rank) VALUES (-99001,'Brinde Steam','brinde-steam-teste',1),(-99002,'Brinde Epic','brinde-epic-teste',900),(-99003,'Sempre gratis','sempre-gratis-teste',2)");
    template.update("""
        INSERT INTO offers(game_id,source,store_name,price,regular_price,url,updated_at,region,currency) VALUES
        (-99001,'itad','Steam',0,50,'https://s.test',now(),'BR','BRL'),
        (-99002,'itad','Epic Game Store',0,40,'https://e.test',now()-interval '2 days','BR','BRL'),
        (-99002,'itad','Steam',30,40,'https://p.test',now(),'BR','BRL'),
        (-99003,'itad','Steam',0,0,'https://f.test',now(),'BR','BRL'),
        (-99003,'itad','Outra',20,20,'https://o.test',now(),'BR','BRL')
        """);
    var limite = new LimiteConsultasPesadas();
    var descontos = new com.ofertagames.backend.descontos.GratuitosParaTeste(
        JdbcClient.create(new SingleConnectionDataSource(conexao, true)), limite).listar(Regiao.BR);
    var nossos = descontos.stream().filter(g -> g.slug().endsWith("-teste")).toList();
    assertEquals(List.of("brinde-epic-teste", "brinde-steam-teste"), nossos.stream().map(g -> g.slug()).toList());
    assertEquals("Epic Game Store", nossos.getFirst().storeName());
    assertNotNull(nossos.getFirst().desde());
    var sempre = new com.ofertagames.backend.descontos.GratuitosParaTeste(
        JdbcClient.create(new SingleConnectionDataSource(conexao, true)), limite).sempreGratis(Regiao.BR);
    // So entra quem nao tem preco em loja nenhuma: os brindes e o "Sempre gratis" vendido em outra ficam fora.
    assertTrue(sempre.stream().noneMatch(g -> g.slug().endsWith("-teste")));
    template.update("DELETE FROM offers WHERE game_id=-99003 AND store_name='Outra'");
    var depois = new com.ofertagames.backend.descontos.GratuitosParaTeste(
        JdbcClient.create(new SingleConnectionDataSource(conexao, true)), limite).sempreGratis(Regiao.BR);
    // O jogo de teste esta sem classificacao (is_dlc nulo) e mesmo assim entra.
    assertTrue(depois.stream().anyMatch(g -> g.slug().equals("sempre-gratis-teste")));
  }

  @Test void substituicaoVaziaMantemOutraFonteERegistraPrecoNovo() {
    template.update("INSERT INTO games(id,title,slug) VALUES (-99001,'Teste ofertas','teste-ofertas-revisao')");
    template.update("INSERT INTO offers(game_id,source,store_name,price,url,updated_at) VALUES (-99001,'itad','Steam',10,'https://example.com',now()),(-99001,'instant_gaming','Instant Gaming',20,'https://example.com',now())");
    jogos.registrarHistoricoDePrecos(List.of(-99001L), Regiao.BR);
    jogos.substituirOfertasItad(-99001L, List.of(), Regiao.BR);
    assertEquals(new BigDecimal("20.00"), jogos.precosMinimos(List.of(-99001L), Regiao.BR).get(-99001L));
    assertEquals(2, jogos.listarHistoricoDePrecos(-99001L, 90, Regiao.BR).size());
  }

  /**
   * O sitemap deixou de ser o catalogo inteiro em 22/09/2026: so jogo com oferta em loja visivel,
   * sem DLC, ordenado por rank. Este teste existe porque a mudanca e inteira em SQL — os testes de
   * {@code ServicoSitemapTest} usam o repositorio mockado e nao pegariam um filtro errado aqui.
   */
  @Test void sitemapTrazSoJogoComOfertaVisivelOrdenadoPorRank() {
    template.update("INSERT INTO games(id,title,slug,rank,is_dlc) VALUES "
        + "(-99001,'Popular','popular-revisao',5,false),"
        + "(-99002,'Sem rank','sem-rank-revisao',NULL,false),"
        + "(-99003,'Menos popular','menos-popular-revisao',900,false),"
        + "(-99004,'Sem oferta','sem-oferta-revisao',1,false),"
        + "(-99005,'Uma DLC','uma-dlc-revisao',2,true),"
        + "(-99006,'So loja bloqueada','so-bloqueada-revisao',3,false)");
    template.update("INSERT INTO offers(game_id,source,store_name,price,url,updated_at) VALUES "
        + "(-99001,'itad','Steam',10,'https://example.com',now()),"
        + "(-99002,'itad','Steam',10,'https://example.com',now()),"
        + "(-99003,'itad','Steam',10,'https://example.com',now()),"
        + "(-99005,'itad','Steam',10,'https://example.com',now()),"
        + "(-99006,'itad','GOG',10,'https://example.com',now())");

    var slugs = jogos.listarJogosParaSitemap(0, 500).stream()
        .map(RepositorioJogos.JogoParaSitemap::slug)
        .filter(s -> s.endsWith("-revisao"))
        .toList();

    assertEquals(List.of("popular-revisao", "menos-popular-revisao", "sem-rank-revisao"), slugs,
        "ordem por rank com os sem rank no fim; fora: sem oferta, DLC e so em loja bloqueada");
  }

  @Test void parecidosSaoDoMesmoGeneroComPopularidadeProximaSemDlcENaRegiao() {
    template.update("INSERT INTO games(id,title,slug,rank,is_dlc) VALUES "
        + "(-99101,'Base','base-parecidos',100,false),"
        + "(-99102,'Mais proximo','mais-proximo-parecidos',105,false),"
        + "(-99103,'Outro genero em comum','outro-genero-parecidos',150,false),"
        + "(-99104,'Genero diferente','genero-diferente-parecidos',101,false),"
        + "(-99105,'Sem oferta','sem-oferta-parecidos',102,false),"
        + "(-99106,'Uma DLC','dlc-parecidos',103,true),"
        + "(-99107,'Longe no rank','longe-parecidos',5000,false),"
        + "(-99108,'Dois generos em comum','dois-generos-parecidos',400,false)");
    template.update("INSERT INTO game_details(game_id,genres) VALUES "
        + "(-99101,ARRAY['Ação','Indie']),(-99102,ARRAY['Ação']),(-99103,ARRAY['Indie','RPG']),"
        + "(-99104,ARRAY['Corrida']),(-99105,ARRAY['Ação']),(-99106,ARRAY['Ação']),(-99107,ARRAY['Ação']),"
        + "(-99108,ARRAY['Ação','Indie'])");
    template.update("INSERT INTO offers(game_id,source,store_name,price,regular_price,url,updated_at,region,currency) VALUES "
        + "(-99102,'itad','Steam',10,20,'https://example.com/a',now(),'BR','BRL'),"
        + "(-99103,'itad','Steam',30,30,'https://example.com/b',now(),'BR','BRL'),"
        + "(-99104,'itad','Steam',10,10,'https://example.com/c',now(),'BR','BRL'),"
        + "(-99106,'itad','Steam',10,10,'https://example.com/d',now(),'BR','BRL'),"
        + "(-99107,'itad','Steam',10,10,'https://example.com/e',now(),'BR','BRL'),"
        + "(-99108,'itad','Steam',15,15,'https://example.com/f',now(),'BR','BRL')");

    var br = jogos.listarParecidos(-99101, Regiao.BR, 8);
    assertEquals(List.of("dois-generos-parecidos", "mais-proximo-parecidos", "outro-genero-parecidos"),
        br.stream().map(ResumoJogo::slug).toList(),
        "mais generos em comum primeiro, depois o mais proximo no rank; fora: outro genero, sem oferta, DLC e longe no rank");
    var maisProximo = br.get(1);
    assertEquals(new BigDecimal("10.00"), maisProximo.minPrice());
    assertEquals(new BigDecimal("20.00"), maisProximo.regularPrice());
    assertEquals("Steam", maisProximo.storeName());
    assertTrue(jogos.listarParecidos(-99101, Regiao.US, 8).isEmpty(), "sem oferta em dolar nao entra na regiao US");
    assertEquals(1, jogos.listarParecidos(-99101, Regiao.BR, 1).size(), "respeita o limite");
    assertTrue(jogos.listarParecidos(-99999, Regiao.BR, 8).isEmpty(), "jogo inexistente nao quebra");
  }

  @Test void parecidosDeJogoSemRankUsamVizinhancaPorIdEEspalhamOsLinks() {
    template.update("INSERT INTO games(id,title,slug,rank,is_dlc) VALUES "
        + "(-99201,'Sem rank A','sem-rank-a-parecidos',NULL,false),"
        + "(-99202,'Sem rank B','sem-rank-b-parecidos',NULL,false),"
        + "(-99203,'Sem rank C','sem-rank-c-parecidos',NULL,false),"
        + "(-99250,'Sem rank D','sem-rank-d-parecidos',NULL,false),"
        + "(-105000,'Fora da faixa','fora-faixa-parecidos',NULL,false)");
    template.update("INSERT INTO game_details(game_id,genres) SELECT id, ARRAY['Estrategia'] FROM games WHERE slug LIKE '%-parecidos' AND id IN (-99201,-99202,-99203,-99250,-105000)");
    template.update("INSERT INTO offers(game_id,source,store_name,price,url,updated_at,region,currency) SELECT id,'itad','Steam',10,'https://example.com/x',now(),'BR','BRL' FROM games WHERE id IN (-99201,-99202,-99203,-99250,-105000)");

    assertEquals(List.of("sem-rank-b-parecidos", "sem-rank-c-parecidos", "sem-rank-d-parecidos"),
        jogos.listarParecidos(-99201, Regiao.BR, 8).stream().map(ResumoJogo::slug).toList(),
        "vizinhos por id, do mais perto ao mais longe; o de id distante (-105000, a mais de 3000 de distancia) fica fora da faixa");
    // A e C estao a distancia 1 de B; o desempate e o id (menor primeiro), entao C vem antes de A.
    assertEquals(List.of("sem-rank-c-parecidos", "sem-rank-a-parecidos", "sem-rank-d-parecidos"),
        jogos.listarParecidos(-99202, Regiao.BR, 8).stream().map(ResumoJogo::slug).toList(),
        "cada jogo aponta pra uma vizinhanca diferente, nao pros mesmos campeoes");
  }

  @Test void lastmodDoSitemapVemDoHistoricoENaoDaSincronizacao() {
    template.update("INSERT INTO games(id,title,slug,rank,is_dlc,created_at,last_price_sync_at) VALUES "
        + "(-99001,'Com historico','com-historico-revisao',1,false,now()-interval '90 days',now()),"
        + "(-99002,'Sem historico','sem-historico-revisao',2,false,now()-interval '40 days',now())");
    template.update("INSERT INTO offers(game_id,source,store_name,price,url,updated_at) VALUES "
        + "(-99001,'itad','Steam',10,'https://example.com',now()),"
        + "(-99002,'itad','Steam',10,'https://example.com',now())");
    template.update("INSERT INTO price_history(game_id,price,captured_at) VALUES "
        + "(-99001,20,now()-interval '30 days'),(-99001,10,now()-interval '3 days')");

    var porSlug = new HashMap<String, Instant>();
    for (var jogo : jogos.listarJogosParaSitemap(0, 500)) porSlug.put(jogo.slug(), jogo.atualizadoEm());

    // Com historico: a ULTIMA mudanca de preco (3 dias), nao o last_price_sync_at de agora.
    assertEquals(3, Duration.between(porSlug.get("com-historico-revisao"), Instant.now()).toDays());
    // Sem historico: cai no created_at, tambem nao no last_price_sync_at.
    assertEquals(40, Duration.between(porSlug.get("sem-historico-revisao"), Instant.now()).toDays());
  }

  @Test void medeBuscaComEsemIndiceTrigramaSemAlterarResultados() {
    var termos = List.of("portal", "gta", "re", "dark");
    Map<String, List<ResumoJogo>> antes = new LinkedHashMap<>();
    for (String termo : termos) antes.put(termo, medir(termo, "antes"));
    template.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm");
    template.execute("CREATE INDEX IF NOT EXISTS idx_games_title_trgm ON games USING gin(title gin_trgm_ops)");
    template.execute("ANALYZE games");
    for (String termo : termos) assertEquals(antes.get(termo), medir(termo, "depois"));
  }

  private List<ResumoJogo> medir(String termo, String etapa) {
    var resultado = jogos.listar(0,20,"rank","all","all",null,null,null,termo,List.of(),Regiao.BR);
    var plano = nomeados.queryForList("EXPLAIN (ANALYZE, BUFFERS) " + consulta, parametros, String.class);
    System.out.println("BUSCA " + etapa + " " + termo + ": " + String.join(" | ", plano.stream()
        .filter(l -> l.contains("Execution Time") || l.contains("idx_games_title_trgm")).toList()));
    return resultado;
  }
}
