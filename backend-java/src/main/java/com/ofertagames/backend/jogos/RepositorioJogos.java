package com.ofertagames.backend.jogos;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ofertagames.backend.comum.ApelidosBusca;
import com.ofertagames.backend.comum.ClassificadorDlc;
import com.ofertagames.backend.comum.ConfiguracaoCache;
import com.ofertagames.backend.comum.ConteudosNaoJogos;
import com.ofertagames.backend.comum.IconeConquista;
import com.ofertagames.backend.comum.JogosBloqueados;
import com.ofertagames.backend.comum.LimiteConsultasPesadas;
import com.ofertagames.backend.comum.LojasBloqueadas;
import com.ofertagames.backend.comum.LojasCatalogo;
import com.ofertagames.backend.comum.Regiao;
import com.ofertagames.backend.comum.VariacaoPrecoRelevante;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Acesso SQL a tudo que gira em torno de {@code games}: catalogo, detalhe, ofertas, historico de
 * preco, filas dos jobs de sincronizacao, metadados/detalhes/conquistas da Steam e sitemap.
 *
 * <p>E a maior classe do backend e concentra responsabilidades demais pra um repositorio so —
 * dividir por assunto (catalogo / ofertas / sincronizacao / steam) e uma refatoracao desejavel,
 * mas ainda nao feita.
 *
 * <h2>Convencoes das queries</h2>
 *
 * <ul>
 *   <li>As leituras do catalogo aplicam sempre os filtros de dominio de {@code comum/}
 *       ({@link com.ofertagames.backend.comum.LojasBloqueadas},
 *       {@link com.ofertagames.backend.comum.ConteudosNaoJogos},
 *       {@link com.ofertagames.backend.comum.JogosBloqueados}). Esses filtros devolvem fragmentos
 *       que comecam com {@code AND} — e por isso que as queries abrem com {@code WHERE 1=1}.</li>
 *   <li>Menor preco nunca e armazenado: sai de {@code MIN(o.price)} em tempo de query.</li>
 *   <li>Aliases interpolados em SQL sao sempre literais do proprio codigo, nunca valor de request.</li>
 * </ul>
 */
@Repository
public class RepositorioJogos {
  private final JdbcClient jdbc;
  private final JdbcTemplate jdbcTemplate;
  private final ObjectMapper objectMapper;
  private final LimiteConsultasPesadas limite;

  RepositorioJogos(
      @Qualifier("catalogo") JdbcClient jdbc,
      @Qualifier("catalogo") JdbcTemplate jdbcTemplate,
      ObjectMapper objectMapper,
      LimiteConsultasPesadas limite) {
    this.jdbc = jdbc;
    this.jdbcTemplate = jdbcTemplate;
    this.objectMapper = objectMapper;
    this.limite = limite;
  }

  /**
   * Pagina do catalogo, ja com o menor preco e a loja correspondente. Usada pelo Catalogo (scroll
   * infinito), pela pagina Mais Vendidos e pela busca com filtro.
   *
   * <p><b>Custo:</b> dois caminhos. Ordenacao {@code rank}/{@code popularity} sem filtro de preco
   * nem busca escolhe a pagina so por {@code games} ({@link #sqlPrePaginado}, ~30 ms). O resto
   * ({@code discount}, {@code price_asc}, {@code price_desc}, filtro de preco/desconto, busca)
   * precisa da melhor oferta de <i>todo</i> jogo que passa nos filtros antes do {@code LIMIT}
   * ({@link #sqlMelhorOferta}, ~0,7-1 s na VM, igual pra qualquer pagina). O cache de 10 min
   * ({@link ConfiguracaoCache#CACHE_CATALOGO}) segura isso — mas a chave inclui <i>todos</i> os
   * parametros, entao cada combinacao de filtro/pagina paga o custo cheio uma vez. Ver issue #3.
   *
   * <p><b>O que depende da melhor oferta</b> (relevante pra qualquer tentativa de pre-paginar em
   * {@code games}):
   *
   * <ul>
   *   <li>{@code precoMinimo}, {@code precoMaximo} e {@code descontoMinimo} filtram sobre
   *       {@code m.min_price}/{@code m.regular_price} — ver {@code filtroPreco}.</li>
   *   <li>As ordenacoes {@code discount}, {@code price_asc} e {@code price_desc} tambem, e a
   *       padrao ({@code rank}) parcialmente — ver {@code ordenarPor}.</li>
   *   <li>So {@code popularity} ordena exclusivamente por colunas de {@code games}.</li>
   * </ul>
   *
   * @param ordenacao {@code rank} (padrao: destaque com desconto primeiro, depois rank),
   *     {@code popularity}, {@code discount}, {@code price_asc} ou {@code price_desc}. Valor
   *     desconhecido cai no padrao
   * @param tipo {@code game}, {@code dlc} ou qualquer outro valor para nao filtrar
   * @param plataforma {@code pc}, {@code xbox}, {@code playstation}, ou outro valor para nao
   *     filtrar. Inferida do nome/URL da loja, nao de coluna propria
   * @param busca casa por {@code ILIKE} em qualquer posicao do titulo; nulo/vazio nao filtra
   * @param lojas chaves de {@link com.ofertagames.backend.comum.LojasCatalogo} ("lojas
   *     preferidas"). Lista vazia ou so com chaves invalidas <b>nao filtra</b> — nao devolve vazio.
   *     Quando filtra, restringe tanto quais jogos aparecem quanto quais ofertas contam pro preco
   *     exibido
   * @param regiao mercado dos precos (ver {@link Regiao}); entra na chave do cache como os demais,
   *     entao Brasil e EUA nunca dividem uma entrada
   * <p>Os parametros chegam normalizados por {@code ParametrosPublicos} (ver ControladorJogos) — e
   * isso que mantem finito o numero de chaves do cache. {@code sync = true} faz requisicoes
   * simultaneas pela mesma chave esperarem uma execucao so. O caminho que agrega o catalogo inteiro
   * passa por {@link LimiteConsultasPesadas}; o pre-paginado (~30ms) nao (issue #16).
   *
   * @return no maximo {@code tamanho} itens; lista vazia quando a pagina passa do fim
   */
  @Cacheable(value = ConfiguracaoCache.CACHE_CATALOGO, sync = true)
  public List<ResumoJogo> listar(int pagina, int tamanho, String ordenacao, String tipo, String plataforma, Double precoMinimo, Double precoMaximo, Double descontoMinimo, String busca, List<String> lojas, Regiao regiao) {
    int deslocamento = pagina * tamanho;
    String filtroTipo = switch (tipo) {
      case "dlc" -> "AND " + ClassificadorDlc.condicaoDlcSql("g");
      case "game" -> ClassificadorDlc.filtroApenasJogosSql("g");
      default -> "";
    };
    // Casa em INICIO DE PALAVRA (~* com \m) e aceita os apelidos conhecidos ("gta" tambem procura
    // "grand theft auto"). ILIKE '%termo%' dava "RagTag" pra quem buscava "gta" e nao achava nenhum
    // Grand Theft Auto.
    List<String> termosBusca = ApelidosBusca.expandir(busca);
    String filtroBusca = termosBusca.isEmpty() ? "" : "AND g.title ~* ANY(CAST(:termosRegex AS text[]))";
    String filtroPlataforma = filtroPlataforma(plataforma, regiao);
    String filtroOfertaPlataforma = filtroOfertaPlataforma(plataforma);
    String filtroLojaBloqueada = filtroLojaBloqueada("o");
    String filtroConteudoNaoJogo = ConteudosNaoJogos.filtroSql("g");
    String filtroJogoBloqueado = JogosBloqueados.filtroSql("g");
    String filtroPreco = filtroPreco(precoMinimo, precoMaximo, descontoMinimo);
    String regexLojas = LojasCatalogo.regexParaChaves(lojas);
    String filtroLojasPreferidas = filtroLojasPreferidas(regexLojas, regiao);
    String filtroOfertaLojasPreferidas = filtroOfertaLojasPreferidas(regexLojas);

    String filtrosDeJogo = String.join("\n", filtroTipo, filtroBusca, filtroPlataforma,
        filtroLojasPreferidas, filtroConteudoNaoJogo, filtroJogoBloqueado);
    String filtrosDeOferta = String.join(" ", filtroOfertaPlataforma, filtroLojaBloqueada,
        filtroOfertaLojasPreferidas, regiao.filtroSql("o"));

    // Busca por titulo ordena por RELEVANCIA antes de qualquer outra coisa: titulo igual ao termo,
    // depois titulo que comeca com ele, depois o resto (ai sim pelo rank). Sem isso, procurar
    // "resonance" ou "grand theft auto vi" enterrava o jogo certo atras de dezenas de homonimos com
    // rank melhor, e lancamento ainda sem rank caia no fim de 190 mil. A ordenacao pre-paginada nao
    // sabe fazer isso, entao busca sempre usa o caminho normal.
    boolean prePaginado = filtroBusca.isEmpty()
        && podePrePaginar(ordenacao, precoMinimo, precoMaximo, descontoMinimo);
    String ordemRelevancia = filtroBusca.isEmpty() ? "" : """
        CASE
          WHEN lower(g.title) = ANY(CAST(:termos AS text[])) THEN 0
          WHEN lower(g.title) LIKE ANY(CAST(:prefixosApelido AS text[])) THEN 1
          WHEN lower(g.title) LIKE ANY(CAST(:termosPrefixo AS text[])) THEN 2
          ELSE 3
        END ASC, length(g.title) ASC, """;
    String sql = prePaginado
        ? sqlPrePaginado(ordenacao, filtrosDeJogo, filtrosDeOferta)
        : sqlMelhorOferta(filtrosDeOferta, filtrosDeJogo, filtroPreco, ordemRelevancia + ordenarPor(ordenacao));

    var comando = jdbc.sql(sql).param("tamanho", tamanho).param("deslocamento", deslocamento);
    if (prePaginado) {
      // Teto do que a pagina pode consumir do "resto": as linhas de destaque so empurram itens
      // pra frente, nunca exigem mais linhas do resto do que isso.
      comando = comando.param("limiteResto", deslocamento + tamanho);
    }
    if (!termosBusca.isEmpty()) {
      comando = comando
          .param("termosRegex", termosBusca.stream().map(ApelidosBusca::regexInicioDePalavra).toArray(String[]::new))
          .param("termos", termosBusca.toArray(String[]::new))
          .param("termosPrefixo", termosBusca.stream().map(t -> t + "%").toArray(String[]::new))
          // O nome por extenso da sigla vem antes do que so comeca com as letras digitadas: quem
          // busca "cod" quer Call of Duty, nao "Coda".
          .param("prefixosApelido", termosBusca.stream().skip(1).map(t -> t + "%").toArray(String[]::new));
    }
    if (precoMinimo != null) {
      comando = comando.param("precoMinimo", precoMinimo);
    }
    if (precoMaximo != null) {
      comando = comando.param("precoMaximo", precoMaximo);
    }
    if (descontoMinimo != null) {
      comando = comando.param("descontoMinimo", descontoMinimo);
    }
    if (regexLojas != null) {
      comando = comando.param("lojasRegex", regexLojas);
    }

    var consulta = comando.query(RepositorioJogos::mapearResumo);
    return prePaginado
        ? consulta.list()
        : limite.executar("catalogo ordenacao=" + ordenacao, consulta::list);
  }

  /** Fatia de destaque da ordenacao padrao: ate 200 no rank, o que a torna barata de agregar. */
  private static final int RANK_MAXIMO_DESTAQUE = 200;

  /**
   * Se da pra escolher a pagina olhando so {@code games}, sem agregar o catalogo inteiro.
   *
   * <p>Impedem: filtros de preco/desconto (olham a melhor oferta de cada jogo) e as ordenacoes
   * que dependem do preco. Ver {@code filtroPreco} e {@code ordenarPor}.
   */
  private static boolean podePrePaginar(String ordenacao, Double precoMinimo, Double precoMaximo, Double descontoMinimo) {
    if (precoMinimo != null || precoMaximo != null || descontoMinimo != null) return false;
    return switch (ordenacao) {
      case "discount", "price_asc", "price_desc" -> false;
      default -> true;
    };
  }

  /**
   * Caminho que nao da pra pre-paginar (ordenacao por preco/desconto, filtro de preco ou busca):
   * escolhe a melhor oferta de cada jogo <b>antes</b> de juntar com {@code games}.
   *
   * <p>A versao anterior fazia {@code games LEFT JOIN offers} + {@code GROUP BY} com
   * {@code ARRAY_AGG(... ORDER BY)}: ordenava todas as linhas do join carregando colunas largas
   * ({@code title}, {@code cover_url}, {@code slug}) e espalhava isso em 2 workers paralelos — na VM
   * de 1 vCPU, 10-16 MB de sort em disco por worker. Com a VM calma era ~1 s; sob rajada, passava
   * dos 15 s do {@code statement_timeout} (07/12/2026, ver doc.md).
   *
   * <p>Aqui:
   *
   * <ol>
   *   <li>{@code melhor_oferta} pega, por jogo, a oferta de menor preco (empate: menor {@code id})
   *       so com colunas estreitas ({@code game_id, id, price, regular_price}). Mesma escolha do
   *       {@code MIN(price)} + {@code ARRAY_AGG(... ORDER BY price ASC NULLS LAST, id ASC)[1]}
   *       antigo. {@code MATERIALIZED} de proposito: sem ele o planejador empurrava a CTE pra dentro
   *       dos workers paralelos e <i>cada</i> worker refazia o sort das ~170 mil ofertas (medido:
   *       2,1 s contra 1,0 s);</li>
   *   <li>jogo sem oferta continua saindo, com preco nulo, pelo {@code LEFT JOIN};</li>
   *   <li>filtros de preco/desconto viram {@code WHERE} sobre {@code m.min_price}/
   *       {@code m.regular_price} (nulo nao passa, igual ao {@code HAVING} antigo);</li>
   *   <li>{@code store_name}/{@code url} so sao buscados pela chave primaria depois do
   *       {@code LIMIT/OFFSET}, para as linhas da pagina. Subconsulta na lista do {@code SELECT}
   *       nao servia: rodava tambem pras linhas puladas pelo {@code OFFSET} (4.004 buscas na pagina
   *       167) e a estimativa de custo inflada ligava o JIT (+450 ms). {@code numerada} guarda a
   *       posicao de cada linha na ordem da pagina ({@code pagina} e um subselect ordenado lido
   *       direto, sem join no meio) pra ordem sobreviver ao join final.</li>
   * </ol>
   *
   * <p>Os filtros de oferta entram na CTE exatamente como entravam no {@code ON} do join antigo.
   */
  private static String sqlMelhorOferta(String filtrosDeOferta, String filtrosDeJogo, String filtroPreco, String ordem) {
    return """
        WITH melhor_oferta AS MATERIALIZED (
          SELECT DISTINCT ON (o.game_id) o.game_id, o.id AS oferta_id, o.price AS min_price, o.regular_price
          FROM offers o
          WHERE 1=1 %s
          ORDER BY o.game_id, o.price ASC NULLS LAST, o.id ASC
        ),
        pagina AS (
          SELECT g.slug, g.title, g.cover_url, g.is_dlc, m.min_price, m.regular_price, m.oferta_id
          FROM games g
          LEFT JOIN melhor_oferta m ON m.game_id = g.id
          WHERE 1=1
          %s
          %s
          ORDER BY %s
          LIMIT :tamanho OFFSET :deslocamento
        ),
        numerada AS (
          SELECT p.*, ROW_NUMBER() OVER () AS posicao FROM pagina p
        )
        SELECT
          n.slug,
          n.title,
          n.cover_url,
          n.is_dlc,
          n.min_price,
          n.regular_price,
          oe.store_name,
          oe.url
        FROM numerada n
        LEFT JOIN offers oe ON oe.id = n.oferta_id
        ORDER BY n.posicao
        """.formatted(filtrosDeOferta, filtrosDeJogo, filtroPreco, ordem);
  }

  /**
   * Mesma pagina do catalogo, sem agregar o catalogo inteiro pra devolver 24 linhas.
   *
   * <p>A query antiga fazia {@code games JOIN offers} + {@code GROUP BY} sobre os 110k jogos, e so
   * entao aplicava {@code LIMIT} — 519ms e 215 mil buffers pra descartar 110.309 linhas. Aqui a
   * pagina e escolhida primeiro (usando {@code idx_games_rank}) e as ofertas so sao buscadas para
   * as linhas que sobraram: <b>27ms e 2,3 mil buffers</b>, mesmo resultado.
   *
   * <p>Duas partes, porque a ordenacao padrao promove ao topo os jogos de rank alto que estao em
   * promocao de verdade:
   *
   * <ol>
   *   <li>{@code destaque} — jogos ate {@link #RANK_MAXIMO_DESTAQUE} no rank com desconto real.
   *       Sao ~250 linhas, entao agregar as ofertas <i>deles</i> e barato;</li>
   *   <li>{@code resto} — todo o restante por {@code rank, id}, puro {@code games}. Busca so
   *       {@code deslocamento + tamanho} linhas, que e o maximo que a pagina pode precisar.</li>
   * </ol>
   *
   * <p>{@code popularity} nao tem fatia de destaque (ordena so por {@code rank, id}), entao a
   * parte 1 e omitida.
   *
   * <p>Os filtros de <b>oferta</b> entram duas vezes de proposito — no agregado do destaque e no
   * LATERAL final. Se sairem de sincronia, o desconto que decide a posicao passa a ser calculado
   * sobre um conjunto de ofertas diferente do preco exibido.
   */
  private static String sqlPrePaginado(String ordenacao, String filtrosDeJogo, String filtrosDeOferta) {
    boolean comDestaque = !"popularity".equals(ordenacao);

    String descontoReal = "MIN(o.price) IS NOT NULL AND (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] IS NOT NULL"
        + " AND MIN(o.price) < (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] * 0.99";

    String cteDestaque = !comDestaque ? "" : """
        destaque AS MATERIALIZED (
          SELECT g.id, g.rank,
                 ROUND((1 - MIN(o.price) / NULLIF((ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1], 0)) * 100)::int AS desconto
          FROM games g
          JOIN offers o ON o.game_id = g.id %s
          WHERE g.rank <= %d
          %s
          GROUP BY g.id, g.rank
          HAVING %s
        ),
        """.formatted(filtrosDeOferta, RANK_MAXIMO_DESTAQUE, filtrosDeJogo, descontoReal);

    // Sem o curto-circuito por rank, o NOT EXISTS seria avaliado pros 110k jogos; com ele, so pros
    // ~290 que poderiam estar no destaque.
    String excluirDestaque = !comDestaque ? "" :
        "AND (g.rank IS NULL OR g.rank > %d OR NOT EXISTS (SELECT 1 FROM destaque d WHERE d.id = g.id))"
            .formatted(RANK_MAXIMO_DESTAQUE);

    String uniaoDestaque = !comDestaque ? "" : """
        SELECT id, ROW_NUMBER() OVER (ORDER BY desconto DESC NULLS LAST, rank ASC NULLS LAST, id) AS ordem
        FROM destaque
        UNION ALL
        """;

    return """
        WITH %s
        resto AS (
          SELECT g.id, g.rank
          FROM games g
          WHERE 1=1
          %s
          %s
          ORDER BY g.rank ASC NULLS LAST, g.id ASC
          LIMIT :limiteResto
        ),
        pagina AS (
          SELECT id, ordem FROM (
            %s
            SELECT id, 1000000 + ROW_NUMBER() OVER (ORDER BY rank ASC NULLS LAST, id) AS ordem
            FROM resto
          ) ordenado
          ORDER BY ordem
          LIMIT :tamanho OFFSET :deslocamento
        )
        SELECT
          g.slug,
          g.title,
          g.cover_url AS cover_url,
          g.is_dlc AS is_dlc,
          oferta.min_price,
          oferta.regular_price,
          oferta.store_name,
          oferta.url
        FROM pagina p
        JOIN games g ON g.id = p.id
        LEFT JOIN LATERAL (
          SELECT
            MIN(o.price) AS min_price,
            (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS regular_price,
            (ARRAY_AGG(o.store_name ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS store_name,
            (ARRAY_AGG(o.url ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS url
          FROM offers o
          WHERE o.game_id = p.id %s
        ) oferta ON true
        ORDER BY p.ordem
        """.formatted(cteDestaque, filtrosDeJogo, excluirDestaque, uniaoDestaque, filtrosDeOferta);
  }

  /** Jogo com as ofertas, DLCs e jogos base com os precos da {@code regiao} (ver {@link Regiao}). */
  public Optional<DetalheJogo> buscarPorSlug(String slug, Regiao regiao) {
    Optional<LinhaJogo> jogo = jdbc.sql("""
        SELECT id, slug, title, cover_url
        FROM games
        WHERE slug = :slug
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("games"), JogosBloqueados.filtroSql("games")))
        .param("slug", slug)
        .query((rs, linha) -> new LinhaJogo(
            rs.getLong("id"),
            rs.getString("slug"),
            rs.getString("title"),
            rs.getString("cover_url")))
        .optional();

    return jogo.map(linha -> new DetalheJogo(
        linha.id(), linha.slug(), linha.title(), linha.coverUrl(), listarOfertas(linha.id(), regiao),
        listarDlcsDoJogo(linha.id(), regiao), listarJogosBaseDaDlc(linha.id(), regiao)));
  }

  /**
   * DLCs de um jogo base, para a secao correspondente na aba Precos.
   *
   * <p>A relacao vem do array {@code dlc} da appdetails da Steam, salvo em
   * {@code game_details.dlc_steam_app_ids} quando os detalhes do jogo base sao preenchidos. So
   * retorna DLCs que <b>ja existem no nosso catalogo</b> (descobertas via ITAD em algum momento),
   * entao a lista costuma ser menor que a da Steam.
   *
   * @return lista vazia quando o jogo base ainda nao foi detalhado ou nenhuma DLC dele esta no
   *     catalogo — nos dois casos a secao inteira fica oculta na interface
   */
  public List<ResumoJogo> listarDlcsDoJogo(long jogoId, Regiao regiao) {
    List<Integer> appIds = jdbc.sql("SELECT dlc_steam_app_ids FROM game_details WHERE game_id = :jogoId")
        .param("jogoId", jogoId)
        .query((rs, linha) -> {
          java.sql.Array array = rs.getArray("dlc_steam_app_ids");
          if (array == null) {
            return List.<Integer>of();
          }
          Object[] valores = (Object[]) array.getArray();
          List<Integer> resultado = new ArrayList<>();
          for (Object valor : valores) {
            if (valor != null) resultado.add(((Number) valor).intValue());
          }
          return resultado;
        })
        .optional()
        .orElse(List.of());
    if (appIds.isEmpty()) {
      return List.of();
    }

    return jdbc.sql("""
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
        WHERE g.steam_app_id IN (:appIds)
          %s
          %s
        GROUP BY g.id, g.slug, g.title, g.cover_url, g.is_dlc
        ORDER BY g.title
        """.formatted(filtroLojaBloqueada("o") + regiao.filtroSql("o"), ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g")))
        .param("appIds", appIds)
        .query(RepositorioJogos::mapearResumo)
        .list();
  }

  /** Quantos jogos parecidos cada pagina mostra. */
  public static final int LIMITE_PARECIDOS = 8;
  /** Vizinhanca de popularidade (rank) e de cadastro (id) onde se procura. Limita a consulta a uma faixa do indice. */
  static final int RAIO_RANK = 600;
  static final int RAIO_ID = 3000;

  /**
   * Jogos do mesmo genero e de popularidade parecida (20/10/2026): a secao "Jogos parecidos" da
   * pagina do jogo. Serve a quem le e, principalmente, ao Google: so ~200 jogos tinham link vindo de
   * algum lugar; o resto so aparecia no sitemap e ficava em "detectada, mas nao indexada".
   *
   * <p>Dentro da vizinhanca, quem divide <b>mais generos</b> com o jogo vem primeiro; o resto, por
   * proximidade. A vizinhanca e por <b>rank</b> (jogo popular linka pra popular) ou, sem rank, por <b>id</b>
   * (cada jogo sem rank linka pros cadastrados perto dele). Ordenar so por popularidade faria todas
   * as paginas apontarem pros mesmos poucos campeoes, que ja estao indexados; assim o grafo de
   * links se espalha pelo catalogo todo. A faixa de rank/id usa indice, entao a consulta nao varre
   * os ~190 mil jogos. So entram jogos de verdade (sem DLC), com oferta visivel na regiao.
   *
   * @return vazia quando o jogo nao tem detalhes/generos ou nao ha parecido na faixa; a secao some
   */
  @Cacheable(value = ConfiguracaoCache.CACHE_PARECIDOS, sync = true)
  public List<ResumoJogo> listarParecidos(long jogoId, Regiao regiao, int limite) {
    List<ResumoJogo> prontos = lerParecidosPrecalculados(jogoId, regiao, limite);
    return prontos != null ? prontos : calcularParecidos(jogoId, regiao, limite);
  }

  /**
   * Le a escolha ja feita por {@link AtualizadorParecidos} (tabela {@code game_similar}), reaplicando
   * os filtros de visibilidade: quem perdeu a oferta ou foi bloqueado desde o calculo sai na hora (a
   * tabela guarda ids de sobra pra isso).
   *
   * @return {@code null} quando nao ha calculo pro jogo/regiao (jogo novo, ou tabela ainda nao criada
   *     ou vazia), e quem chama faz a consulta completa
   */
  private List<ResumoJogo> lerParecidosPrecalculados(long jogoId, Regiao regiao, int limite) {
    try {
      boolean calculado = jdbc.sql("SELECT 1 FROM game_similar WHERE game_id = :jogoId AND region = :regiao")
          .param("jogoId", jogoId)
          .param("regiao", regiao.codigo())
          .query(Integer.class)
          .optional()
          .isPresent();
      if (!calculado) return null;
      return jdbc.sql("""
          SELECT
            g.slug,
            g.title,
            g.cover_url AS cover_url,
            g.is_dlc AS is_dlc,
            MIN(o.price) AS min_price,
            (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS regular_price,
            (ARRAY_AGG(o.store_name ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS store_name,
            (ARRAY_AGG(o.url ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS url
          FROM game_similar s
          CROSS JOIN LATERAL unnest(s.similar_ids) WITH ORDINALITY AS e(id, ordem)
          JOIN games g ON g.id = e.id
          JOIN offers o ON o.game_id = g.id %s
          WHERE s.game_id = :jogoId AND s.region = :regiao
            AND g.slug IS NOT NULL
            %s
            %s
            %s
          GROUP BY g.id, g.slug, g.title, g.cover_url, g.is_dlc, e.ordem
          ORDER BY e.ordem
          LIMIT :limite
          """.formatted(filtroLojaBloqueada("o") + regiao.filtroSql("o"), ConteudosNaoJogos.filtroSql("g"),
              JogosBloqueados.filtroSql("g"), ClassificadorDlc.filtroApenasJogosSql("g")))
          .param("jogoId", jogoId)
          .param("regiao", regiao.codigo())
          .param("limite", limite)
          .query(RepositorioJogos::mapearResumo)
          .list();
    } catch (BadSqlGrammarException semTabela) {
      // Deploy antes da migration 009: a pagina segue com a consulta completa.
      return null;
    }
  }

  /** A consulta completa, usada enquanto o jogo nao tem calculo pronto. */
  List<ResumoJogo> calcularParecidos(long jogoId, Regiao regiao, int limite) {
    Integer rank = jdbc.sql("SELECT rank FROM games WHERE id = :jogoId")
        .param("jogoId", jogoId)
        .query((rs, linha) -> rs.getObject("rank", Integer.class))
        .optional()
        .orElse(null);
    boolean porRank = rank != null;
    String coluna = porRank ? "g.rank" : "g.id";
    long centro = porRank ? rank : jogoId;
    int raio = porRank ? RAIO_RANK : RAIO_ID;
    String filtroOferta = filtroLojaBloqueada("o") + regiao.filtroSql("o");

    return jdbc.sql("""
        WITH base AS (
          SELECT genres FROM game_details WHERE game_id = :jogoId
        ),
        escolhidos AS (
          SELECT g.id, abs(%1$s - :centro) AS distancia,
                 (SELECT count(*) FROM unnest(d.genres) AS gen(x) WHERE x = ANY(b.genres)) AS em_comum
          FROM games g
          JOIN game_details d ON d.game_id = g.id
          CROSS JOIN base b
          WHERE g.id <> :jogoId
            AND g.slug IS NOT NULL
            AND %1$s BETWEEN :centro - :raio AND :centro + :raio
            AND d.genres && b.genres
            AND EXISTS (SELECT 1 FROM offers o WHERE o.game_id = g.id %2$s)
            %3$s
            %4$s
            %5$s
          ORDER BY em_comum DESC, distancia, g.id
          LIMIT :limite
        )
        SELECT
          g.slug,
          g.title,
          g.cover_url AS cover_url,
          g.is_dlc AS is_dlc,
          MIN(o.price) AS min_price,
          (ARRAY_AGG(o.regular_price ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS regular_price,
          (ARRAY_AGG(o.store_name ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS store_name,
          (ARRAY_AGG(o.url ORDER BY o.price ASC NULLS LAST, o.id ASC))[1] AS url
        FROM escolhidos e
        JOIN games g ON g.id = e.id
        LEFT JOIN offers o ON o.game_id = g.id %2$s
        GROUP BY g.id, g.slug, g.title, g.cover_url, g.is_dlc, e.distancia, e.em_comum
        ORDER BY e.em_comum DESC, e.distancia, g.id
        """.formatted(coluna, filtroOferta, ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g"),
            ClassificadorDlc.filtroApenasJogosSql("g")))
        .param("jogoId", jogoId)
        .param("centro", centro)
        .param("raio", raio)
        .param("limite", limite)
        .query(RepositorioJogos::mapearResumo)
        .list();
  }

  /**
   * Caminho inverso de {@link #listarDlcsDoJogo}: dado uma DLC, os jogos base dos quais ela faz
   * parte — o que fecha a ida e volta entre as duas paginas.
   *
   * <p>Cruza o {@code steam_app_id} deste jogo contra o {@code dlc_steam_app_ids} de todos os
   * demais, entao so encontra algo depois que o <b>jogo base</b> foi detalhado. Devolve lista (nao
   * um item so) porque a mesma DLC pode constar em mais de um jogo base, como edicoes/bundles.
   */
  public List<ResumoJogo> listarJogosBaseDaDlc(long jogoId, Regiao regiao) {
    Integer steamAppId = jdbc.sql("SELECT steam_app_id FROM games WHERE id = :jogoId")
        .param("jogoId", jogoId)
        .query(Integer.class)
        .optional()
        .orElse(null);
    if (steamAppId == null) {
      return List.of();
    }

    return jdbc.sql("""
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
        JOIN game_details gd ON gd.game_id = g.id
        LEFT JOIN offers o ON o.game_id = g.id %s
        WHERE gd.dlc_steam_app_ids @> ARRAY[:steamAppId]::integer[]
          %s
          %s
        GROUP BY g.id, g.slug, g.title, g.cover_url, g.is_dlc
        ORDER BY g.title
        """.formatted(filtroLojaBloqueada("o") + regiao.filtroSql("o"), ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g")))
        .param("steamAppId", steamAppId)
        .query(RepositorioJogos::mapearResumo)
        .list();
  }

  /**
   * Quais jogos entram no sitemap.xml.
   *
   * <p><b>O sitemap nao e o catalogo inteiro (22/09/2026).</b> Ate aqui ele listava os 190 mil
   * jogos por {@code id}, ou seja, na ordem em que foram importados — e o Google, que tem
   * orcamento de rastreamento pequeno pra site novo, gastava ele nas primeiras 10 mil URLs, que
   * eram add-on de simulador, bundle e "super detonado". Tres cortes, todos pelo mesmo motivo
   * (pagina que nao merece ser rastreada consome a vez de uma que merece):
   *
   * <ul>
   *   <li><b>precisa ter oferta em loja visivel</b> — jogo sem nenhuma oferta rende uma pagina sem
   *       preco, que e justamente o conteudo que o visitante veio buscar;</li>
   *   <li><b>DLC fica de fora</b> — a pagina dela existe e continua acessivel por link do jogo
   *       base (e assim que o Google a descobre), mas nao vale uma vaga no sitemap;</li>
   *   <li>os filtros de dominio de sempre ({@code ConteudosNaoJogos}, {@code JogosBloqueados}).</li>
   * </ul>
   *
   * <p>Usado por {@code contarJogosParaSitemap} e {@code listarJogosParaSitemap}, que <b>precisam
   * usar exatamente o mesmo filtro</b>: o controller valida o numero da pagina pela contagem, e
   * uma divergencia entre os dois faria a ultima pagina responder 404 ou vir vazia.
   */
  private static String filtroSitemap() {
    return """
        WHERE g.slug IS NOT NULL
          AND EXISTS (SELECT 1 FROM offers o WHERE o.game_id = g.id %s)
          %s
          %s
          %s
        """.formatted(
            LojasBloqueadas.filtroSql("o"),
            ConteudosNaoJogos.filtroSql("g"),
            JogosBloqueados.filtroSql("g"),
            ClassificadorDlc.filtroApenasJogosSql("g"));
  }

  /**
   * Cacheada porque e uma contagem do catalogo inteiro (com {@code EXISTS} por linha) numa URL
   * publica e sem login: o controller a chama pra validar o numero da pagina, entao um crawler
   * percorrendo o indice a dispararia uma vez por sub-sitemap, e recarregar {@code /sitemap.xml}
   * em rajada custaria o mesmo que uma consulta pesada do catalogo. O total muda devagar (jogo
   * novo entrando), entao servir por ate um TTL nao tem custo pratico.
   */
  @Cacheable(value = ConfiguracaoCache.CACHE_CATALOGO, key = "'sitemapTotal'", sync = true)
  public long contarJogosParaSitemap() {
    return jdbc.sql("SELECT COUNT(*) FROM games g " + filtroSitemap())
        .query(Long.class)
        .single();
  }

  /**
   * Uma pagina do sitemap, <b>ordenada por rank</b> (mais popular primeiro), pra pagina 1 conter
   * os jogos que as pessoas de fato procuram. Jogo sem rank vai pro fim, nao pra fora.
   *
   * <p>{@code atualizadoEm} vira o {@code <lastmod>} e sai do <b>historico de preco</b>, nao de
   * {@code last_price_sync_at}: a sincronizacao carimba todo jogo a cada volta da fila, mesmo sem
   * nada ter mudado, entao usar ela faria toda URL alegar "mudei hoje" e o Google passaria a
   * ignorar o campo inteiro (lastmod so vale enquanto for confiavel). {@code price_history} so
   * ganha linha quando o menor preco muda de verdade — e exatamente "quando esta pagina mudou".
   * Jogo que nunca mudou de preco desde que o historico existe cai em {@code created_at}.
   *
   * <p>O LATERAL roda <b>depois</b> do LIMIT, de proposito: a ordenacao so usa colunas de
   * {@code games}, entao a pagina e escolhida primeiro e o historico e consultado so pras linhas
   * que sobraram. Sem isso ele seria avaliado pros ~30 mil jogos elegiveis a cada requisicao (o
   * mesmo erro que o LATERAL de {@code RepositorioDescontos} ja tinha custado 28s).
   *
   * @param pagina 0-indexed
   */
  public List<JogoParaSitemap> listarJogosParaSitemap(int pagina, int tamanho) {
    return jdbc.sql("""
        SELECT p.slug, COALESCE(ultimo.captured_at, p.created_at) AS atualizado_em
        FROM (
          SELECT g.id, g.slug, g.rank, g.created_at
          FROM games g
          %s
          ORDER BY g.rank ASC NULLS LAST, g.id ASC
          LIMIT :tamanho OFFSET :deslocamento
        ) p
        LEFT JOIN LATERAL (
          SELECT ph.captured_at
          FROM price_history ph
          WHERE ph.game_id = p.id
          ORDER BY ph.captured_at DESC
          LIMIT 1
        ) ultimo ON true
        ORDER BY p.rank ASC NULLS LAST, p.id ASC
        """.formatted(filtroSitemap()))
        .param("tamanho", tamanho)
        .param("deslocamento", pagina * tamanho)
        .query((rs, linha) -> new JogoParaSitemap(
            rs.getString("slug"),
            rs.getTimestamp("atualizado_em") == null ? null : rs.getTimestamp("atualizado_em").toInstant()))
        .list();
  }

  /** @param atualizadoEm quando o preco mudou pela ultima vez; {@code null} quando nao se sabe */
  public record JogoParaSitemap(String slug, java.time.Instant atualizadoEm) {}

  /** Slugs dos jogos informados que estao no sitemap (mesmo filtro), pro aviso do IndexNow. */
  public List<String> listarSlugsIndexaveis(java.util.Collection<Long> jogoIds) {
    if (jogoIds.isEmpty()) return List.of();
    return jdbc.sql("SELECT g.slug FROM games g " + filtroSitemap() + " AND g.id IN (:ids)")
        .param("ids", List.copyOf(jogoIds))
        .query(String.class)
        .list();
  }

  public Optional<Long> buscarIdPorSlug(String slug) {
    return jdbc.sql("SELECT id FROM games WHERE slug = :slug "
        + ConteudosNaoJogos.filtroSql("games")
        + JogosBloqueados.filtroSql("games"))
        .param("slug", slug)
        .query(Long.class)
        .optional();
  }

  public long salvarJogoItad(String itadId, String titulo, String slug, String capa, Integer rank) {
    try {
      return jdbc.sql("""
          INSERT INTO games (itad_id, title, slug, cover_url, rank)
          VALUES (CAST(:itadId AS uuid), :titulo, :slug, :capa, :rank)
          ON CONFLICT (itad_id) DO UPDATE
            SET title = EXCLUDED.title,
                cover_url = COALESCE(EXCLUDED.cover_url, games.cover_url),
                rank = COALESCE(EXCLUDED.rank, games.rank)
          RETURNING id
          """)
          .param("itadId", itadId)
          .param("titulo", titulo)
          .param("slug", slug)
          .param("capa", capa)
          .param("rank", rank)
          .query(Long.class)
          .single();
    } catch (DuplicateKeyException conflito) {
      return buscarIdPorSlug(slug).orElseThrow(() -> conflito);
    }
  }

  /**
   * Grava o ranking de popularidade de uma leva de jogos (job de ranking). Um UPDATE so, com as
   * duas listas em paralelo, em vez de um por jogo.
   *
   * @return quantos jogos do catalogo tiveram o rank alterado
   */
  @Transactional("transactionManagerCatalogo")
  public int atualizarRanksPorItadId(Map<String, Integer> ranksPorItadId, boolean expirarAntigos) {
    if (ranksPorItadId.isEmpty()) return 0;
    List<String> ids = new ArrayList<>(ranksPorItadId.keySet());
    List<Integer> ranks = ids.stream().map(ranksPorItadId::get).toList();
    int atualizados = jdbc.sql("""
        UPDATE games g
        SET rank = novo.rank, rank_updated_at = now()
        FROM (SELECT unnest(CAST(:ids AS uuid[])) AS itad_id, unnest(CAST(:ranks AS integer[])) AS rank) novo
        WHERE g.itad_id = novo.itad_id
        """)
        .param("ids", ids.toArray(String[]::new))
        .param("ranks", ranks.toArray(Integer[]::new))
        .update();
    // Falha parcial de fonte nao prova que um jogo saiu das listas: nesse caso nao expira nada.
    if (expirarAntigos) jdbc.sql("UPDATE games SET rank = NULL WHERE rank IS NOT NULL AND rank_updated_at < now() - interval '7 days'").update();
    return atualizados;
  }

  /** Quais desses app ids da Steam ja estao em algum jogo do catalogo (descoberta de jogos novos). */
  public Set<Integer> steamAppIdsExistentes(List<Integer> appIds) {
    if (appIds.isEmpty()) return Set.of();
    return new HashSet<>(jdbc.sql("SELECT steam_app_id FROM games WHERE steam_app_id IN (:ids)")
        .param("ids", appIds).query(Integer.class).list());
  }

  /** Id do jogo por id da ITAD, so dos que ja existem no catalogo. */
  public Map<String, Long> idsPorItadIds(List<String> itadIds) {
    if (itadIds.isEmpty()) return Map.of();
    Map<String, Long> resultado = new HashMap<>();
    jdbc.sql("SELECT itad_id::text AS itad_id, id FROM games WHERE itad_id IN (:ids)")
        .param("ids", itadIds.stream().map(UUID::fromString).toList())
        .query((rs, linha) -> resultado.put(rs.getString("itad_id"), rs.getLong("id")))
        .list();
    return resultado;
  }

  public List<IdJogoItad> salvarJogosItad(List<JogoParaSalvar> jogos) {
    return jogos.stream()
        .filter(jogo -> !ConteudosNaoJogos.contem(jogo.title()))
        .filter(jogo -> !JogosBloqueados.contemSlug(jogo.slug()))
        .map(jogo -> new IdJogoItad(
            salvarJogoItad(jogo.itadId(), jogo.title(), jogo.slug(), jogo.coverUrl(), jogo.rank()),
            jogo.itadId()))
        .toList();
  }

  public List<ResumoJogo> listarPorItadIds(List<String> itadIds, Regiao regiao) {
    return jdbc.sql("""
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
        WHERE g.itad_id::text IN (:itadIds)
          %s
          %s
        GROUP BY g.id, g.slug, g.title, g.cover_url, g.is_dlc
        ORDER BY g.title
        """.formatted(
            filtroLojaBloqueada("o") + regiao.filtroSql("o"),
            ConteudosNaoJogos.filtroSql("g"),
            JogosBloqueados.filtroSql("g")))
        .param("itadIds", itadIds)
        .query(RepositorioJogos::mapearResumo)
        .list();
  }

  // Usado pra oferecer "Ver no catalogo" nos cards da biblioteca Steam do perfil, quando o app
  // tiver uma entrada correspondente no nosso catalogo.
  public Map<Integer, String> buscarSlugsPorSteamAppIds(List<Integer> appIds) {
    if (appIds.isEmpty()) {
      return Map.of();
    }
    List<SlugPorAppId> linhas = jdbc.sql("""
        SELECT steam_app_id, slug
        FROM games
        WHERE steam_app_id IN (:appIds)
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("games"), JogosBloqueados.filtroSql("games")))
        .param("appIds", appIds)
        .query((rs, linha) -> new SlugPorAppId(rs.getInt("steam_app_id"), rs.getString("slug")))
        .list();
    Map<Integer, String> resultado = new HashMap<>();
    for (SlugPorAppId linha : linhas) {
      resultado.put(linha.steamAppId(), linha.slug());
    }
    return resultado;
  }

  private record SlugPorAppId(int steamAppId, String slug) {}

  // Usado pra sincronizar a colecao automatica de wishlist da Steam (ver ServicoConexoesSteam):
  // cruza os appIds da wishlist com o catalogo pra saber o game_id de cada um. AppId sem entrada
  // no catalogo (jogo ainda nao descoberto) simplesmente nao aparece no resultado.
  public Map<Integer, Long> buscarIdsPorSteamAppIds(List<Integer> appIds) {
    if (appIds.isEmpty()) {
      return Map.of();
    }
    List<IdPorAppId> linhas = jdbc.sql("""
        SELECT steam_app_id, id
        FROM games
        WHERE steam_app_id IN (:appIds)
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("games"), JogosBloqueados.filtroSql("games")))
        .param("appIds", appIds)
        .query((rs, linha) -> new IdPorAppId(rs.getInt("steam_app_id"), rs.getLong("id")))
        .list();
    Map<Integer, Long> resultado = new HashMap<>();
    for (IdPorAppId linha : linhas) {
      resultado.put(linha.steamAppId(), linha.id());
    }
    return resultado;
  }

  private record IdPorAppId(int steamAppId, long id) {}

  /**
   * Nome oficial (pt-BR) e icone das conquistas informadas, pra enfeitar "Conquistas recentes" do
   * perfil — o progresso do usuario mora no Supabase e so tem {@code api_name}, enquanto nome e
   * icone estao no catalogo. Chave do mapa: {@code appId + "|" + apiName}.
   *
   * <p>Filtra pelas duas listas ao mesmo tempo porque o {@code api_name} nao e unico entre jogos
   * ({@code WAKE_UP} existe em varios); o par com o {@code steam_app_id} e que identifica.
   */
  public Map<String, ConquistaDoCatalogo> buscarConquistasDoCatalogo(List<Integer> appIds, List<String> apiNames) {
    return buscarConquistasDoCatalogo(appIds, apiNames, false);
  }

  /**
   * @param ingles nome em ingles quando ja coletado (site em /en, ver sql/catalogo/006); sem ele,
   *     o portugues, com {@code emIngles = false} pra quem chama agendar a coleta
   */
  public Map<String, ConquistaDoCatalogo> buscarConquistasDoCatalogo(List<Integer> appIds, List<String> apiNames, boolean ingles) {
    if (appIds.isEmpty() || apiNames.isEmpty()) {
      return Map.of();
    }
    String sqlIngles = """
        SELECT g.id AS game_id, g.steam_app_id, ga.api_name, COALESCE(en.display_name, ga.display_name) AS display_name,
               ga.icon_url, en.api_name IS NOT NULL AS em_ingles
        FROM game_achievements ga
        JOIN games g ON g.id = ga.game_id
        LEFT JOIN game_achievements_en en ON en.game_id = ga.game_id AND en.api_name = ga.api_name
        WHERE g.steam_app_id IN (:appIds) AND ga.api_name IN (:apiNames)
        """;
    String sqlPortugues = """
        SELECT g.id AS game_id, g.steam_app_id, ga.api_name, ga.display_name, ga.icon_url, false AS em_ingles
        FROM game_achievements ga
        JOIN games g ON g.id = ga.game_id
        WHERE g.steam_app_id IN (:appIds) AND ga.api_name IN (:apiNames)
        """;
    List<ConquistaDoCatalogo> linhas;
    try {
      linhas = consultarConquistasDoCatalogo(ingles ? sqlIngles : sqlPortugues, appIds, apiNames);
    } catch (org.springframework.jdbc.BadSqlGrammarException semTabela) {
      if (!ingles) throw semTabela;
      linhas = consultarConquistasDoCatalogo(sqlPortugues, appIds, apiNames);
    }
    Map<String, ConquistaDoCatalogo> resultado = new HashMap<>();
    for (ConquistaDoCatalogo conquista : linhas) {
      resultado.put(conquista.steamAppId() + "|" + conquista.apiName(), conquista);
    }
    return resultado;
  }

  private List<ConquistaDoCatalogo> consultarConquistasDoCatalogo(String sql, List<Integer> appIds, List<String> apiNames) {
    return jdbc.sql(sql)
        .param("appIds", appIds)
        .param("apiNames", apiNames)
        .query((rs, linha) -> new ConquistaDoCatalogo(
            rs.getInt("steam_app_id"),
            rs.getString("api_name"),
            rs.getString("display_name"),
            IconeConquista.expandir(rs.getString("icon_url")),
            rs.getLong("game_id"),
            rs.getBoolean("em_ingles")))
        .list();
  }

  /** {@code emIngles}: o nome ja veio em ingles (so faz sentido na consulta com ingles). */
  public record ConquistaDoCatalogo(int steamAppId, String apiName, String nome, String iconeUrl, long jogoId, boolean emIngles) {}

  public void salvarOferta(OfertaParaSalvar oferta) {
    if (lojaBloqueada(oferta.loja())) {
      return;
    }
    jdbc.sql("""
        INSERT INTO offers (game_id, source, store_name, price, regular_price, currency, url, voucher_code, region, updated_at)
        VALUES (:jogoId, :fonte, :loja, :preco, :precoNormal, :moeda, :url, :cupom, :regiao, now())
        ON CONFLICT (game_id, source, store_name, region) DO UPDATE
          SET price = EXCLUDED.price,
              regular_price = EXCLUDED.regular_price,
              currency = EXCLUDED.currency,
              url = EXCLUDED.url,
              voucher_code = EXCLUDED.voucher_code,
              updated_at = EXCLUDED.updated_at
        """)
        .param("jogoId", oferta.jogoId())
        .param("fonte", oferta.fonte())
        .param("loja", oferta.loja())
        .param("preco", oferta.preco())
        .param("precoNormal", oferta.precoNormal())
        .param("moeda", oferta.moeda())
        .param("url", oferta.url())
        .param("cupom", oferta.cupom())
        .param("regiao", oferta.regiao().codigo())
        .update();
  }

  /**
   * Grava ofertas em lote (upsert por {@code game_id + source + store_name}).
   *
   * <p>Descarta silenciosamente ofertas de loja bloqueada, entao o retorno pode ser menor que a
   * lista recebida — e uma lista so de lojas bloqueadas resulta em zero, sem erro.
   *
   * <p><b>Efeito colateral:</b> chama {@link #registrarHistoricoDePrecos} para todos os jogos
   * tocados. E por aqui que o historico de preco e alimentado nos tres caminhos que escrevem
   * oferta da ITAD (refresh manual, {@link #substituirOfertasItad} e
   * {@link #substituirOfertasItadEmLote}).
   *
   * @return quantidade de linhas afetadas no {@code offers}
   */
  public int salvarOfertas(List<OfertaParaSalvar> ofertas) {
    List<OfertaParaSalvar> ofertasPermitidas = ofertas.stream()
        .filter(oferta -> !lojaBloqueada(oferta.loja()))
        .toList();
    if (ofertasPermitidas.isEmpty()) {
      return 0;
    }

    String sql = """
        INSERT INTO offers (game_id, source, store_name, price, regular_price, currency, url, voucher_code, region, updated_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now())
        ON CONFLICT (game_id, source, store_name, region) DO UPDATE
          SET price = EXCLUDED.price,
              regular_price = EXCLUDED.regular_price,
              currency = EXCLUDED.currency,
              url = EXCLUDED.url,
              voucher_code = EXCLUDED.voucher_code,
              updated_at = EXCLUDED.updated_at
          WHERE (offers.price, offers.regular_price, offers.currency, offers.url, offers.voucher_code)
              IS DISTINCT FROM (EXCLUDED.price, EXCLUDED.regular_price, EXCLUDED.currency, EXCLUDED.url, EXCLUDED.voucher_code)
        """;
    jdbcTemplate.batchUpdate(sql, ofertasPermitidas, 100, (ps, o) -> {
      ps.setLong(1, o.jogoId());
      ps.setString(2, o.fonte());
      ps.setString(3, o.loja());
      ps.setBigDecimal(4, o.preco());
      ps.setBigDecimal(5, o.precoNormal());
      ps.setString(6, o.moeda());
      ps.setString(7, o.url());
      ps.setString(8, o.cupom());
      ps.setString(9, o.regiao().codigo());
    });

    // Historico por regiao: o "menor preco" do Brasil e o dos EUA sao series separadas.
    ofertasPermitidas.stream()
        .collect(java.util.stream.Collectors.groupingBy(OfertaParaSalvar::regiao,
            java.util.stream.Collectors.mapping(OfertaParaSalvar::jogoId, java.util.stream.Collectors.toList())))
        .forEach((regiao, ids) -> registrarHistoricoDePrecos(ids, regiao));

    // Ofertas processadas, e nao linhas reescritas: e o numero que o painel e os logs sempre mostraram.
    return ofertasPermitidas.size();
  }

  /**
   * Grava um ponto em {@code price_history} para cada jogo cujo menor preco mudou.
   *
   * <p><b>So grava em mudanca</b>, nao a cada sincronizacao: compara o {@code MIN(price)} atual
   * com a ultima linha registrada daquele jogo. Isso mantem o volume da tabela proporcional a
   * mudancas de preco e nao ao ritmo dos jobs (que tocam milhares de jogos a cada 10 min mesmo sem
   * nada ter mudado). O {@code IS DISTINCT FROM} com subquery vazia cobre a primeira linha de cada
   * jogo.
   *
   * <p>Duas consequencias que importam pra quem le o historico depois:
   *
   * <ul>
   *   <li>Um jogo com <b>um unico ponto</b> nao e um jogo sem dado — e um jogo cujo preco nunca
   *       mudou desde aquela data.</li>
   *   <li>O ultimo ponto e a ultima <b>mudanca</b>, nao o estado de hoje. Um grafico fiel precisa
   *       estender o ultimo valor ate a data atual (ver issue #4).</li>
   * </ul>
   *
   * <p>Variacao abaixo do limiar de {@link VariacaoPrecoRelevante} e descartada, pra ruido de
   * conversao cambial nao virar ponto no grafico nem alerta de queda.
   *
   * <p>Normalmente nao e chamado direto — {@link #salvarOfertas} ja invoca.
   */
  public void registrarHistoricoDePrecos(List<Long> jogosIds, Regiao regiao) {
    if (jogosIds == null || jogosIds.isEmpty()) {
      return;
    }
    List<Long> idsUnicos = List.copyOf(new LinkedHashSet<>(jogosIds));
    // Ignora lojas bloqueadas (mesmo filtro da tabela de ofertas da pagina do jogo) - senao o
    // "menor preco" do historico podia vir de uma loja que o usuario nem consegue ver na pagina.
    jdbc.sql("""
        INSERT INTO price_history (game_id, price, store_name, region)
        SELECT atual.game_id, atual.preco, atual.loja, :regiao
        FROM (
          SELECT DISTINCT ON (o.game_id) o.game_id, o.price AS preco, o.store_name AS loja
          FROM offers o
          WHERE o.game_id IN (:jogosIds)
            %s
          ORDER BY o.game_id, o.price ASC
        ) atual
        LEFT JOIN LATERAL (
          SELECT ph.price
          FROM price_history ph
          WHERE ph.game_id = atual.game_id AND ph.region = :regiao
          ORDER BY ph.captured_at DESC, ph.id DESC
          LIMIT 1
        ) ultimo ON true
        WHERE %s
        """.formatted(
            LojasBloqueadas.filtroSql("o") + regiao.filtroSql("o"),
            VariacaoPrecoRelevante.condicaoSql("atual.preco", "ultimo.price")))
        .param("jogosIds", idsUnicos)
        .param("regiao", regiao.codigo())
        .update();
  }

  /**
   * Pontos do historico em ordem cronologica (mais antigo primeiro), ja no formato que o grafico
   * da pagina do jogo espera.
   *
   * <p>Cada ponto e uma <b>mudanca</b> de preco, nao uma amostragem periodica: os intervalos entre
   * pontos sao irregulares e o ultimo ponto costuma ser mais antigo que hoje. Ver
   * {@link #registrarHistoricoDePrecos}.
   *
   * @param dias janela pra tras a partir de agora; o filtro e por
   *     {@code captured_at >= now() - dias}
   * @return lista vazia quando o jogo nao tem historico na janela — nunca {@code null}
   */
  public List<PontoHistoricoPreco> listarHistoricoDePrecos(long jogoId, int dias, Regiao regiao) {
    return jdbc.sql("""
        WITH limite AS (SELECT now() - make_interval(days => :dias) AS inicio),
        anterior AS (
          SELECT price, store_name, captured_at
          FROM price_history, limite
          WHERE game_id = :jogoId AND region = :regiao AND captured_at < inicio
          ORDER BY captured_at DESC, id DESC LIMIT 1
        )
        SELECT price, store_name, captured_at FROM price_history, limite
        WHERE game_id = :jogoId AND region = :regiao AND captured_at >= inicio
        UNION ALL
        SELECT price, store_name, inicio AS captured_at FROM anterior, limite
        ORDER BY captured_at ASC
        """)
        .param("jogoId", jogoId)
        .param("dias", dias)
        .param("regiao", regiao.codigo())
        .query((rs, linha) -> new PontoHistoricoPreco(
            rs.getBigDecimal("price"),
            rs.getString("store_name"),
            rs.getTimestamp("captured_at").toInstant()))
        .list();
  }

  /**
   * Apaga pontos de historico mais antigos que a retencao. Roda diariamente pelo
   * {@code AgendadorColetas}.
   *
   * <p>Perda de dado e definitiva e nao ha backup do historico — reduzir a retencao descarta o
   * passado na primeira execucao seguinte.
   *
   * @return quantidade de linhas removidas
   */
  public int podarHistoricoDePrecos(int diasRetencao) {
    // Guarda a ultima mudanca anterior a janela: ela define o preco vigente no inicio dos 90 dias.
    return jdbc.sql("""
        WITH antigos AS (
          SELECT id, row_number() OVER (PARTITION BY game_id, region ORDER BY captured_at DESC, id DESC) AS posicao
          FROM price_history WHERE captured_at < now() - make_interval(days => :dias)
        )
        DELETE FROM price_history ph USING antigos a WHERE ph.id = a.id AND a.posicao > 1
        """)
        .param("dias", diasRetencao)
        .update();
  }

  /**
   * Apaga so as ofertas ITAD destes jogos (nesta regiao) que nao vieram na resposta nova; as que
   * continuam ficam e sao atualizadas por {@link #salvarOfertas} apenas se algo mudou (issue #92:
   * antes era DELETE de tudo + INSERT a cada rodada, mesmo sem mudanca). Por isso
   * {@code offers.updated_at} significa "mudou em", nao "conferido em".
   */
  private void apagarOfertasItadQueSumiram(List<Long> jogosIds, List<OfertaParaSalvar> ofertas, Regiao regiao) {
    // Loja bloqueada fica fora da lista de mantidas, entao uma oferta antiga dela tambem sai.
    List<OfertaParaSalvar> mantidas = ofertas.stream().filter(o -> !lojaBloqueada(o.loja())).toList();
    jdbc.sql("""
        DELETE FROM offers
        WHERE source = 'itad' AND region = :regiao AND game_id IN (:jogosIds)
          AND NOT EXISTS (
            SELECT 1 FROM unnest(CAST(:jogosMantidos AS bigint[]), CAST(:lojasMantidas AS text[])) AS m(game_id, store_name)
            WHERE m.game_id = offers.game_id AND m.store_name = offers.store_name)
        """)
        .param("jogosIds", jogosIds)
        .param("regiao", regiao.codigo())
        .param("jogosMantidos", mantidas.stream().map(OfertaParaSalvar::jogoId).toArray(Long[]::new))
        .param("lojasMantidas", mantidas.stream().map(OfertaParaSalvar::loja).toArray(String[]::new))
        .update();
  }

  public record PontoHistoricoPreco(BigDecimal price, String lojaNome, java.time.Instant capturadoEm) {}

  /**
   * Troca as ofertas ITAD de um jogo pelas recebidas, removendo as que a ITAD nao devolve mais.
   *
   * <p>O {@code DELETE} e restrito a {@code source = 'itad'}: ofertas de outras fontes (hoje
   * {@code instant_gaming}) sobrevivem. Transacional, entao nunca deixa o jogo sem oferta nenhuma
   * caso a insercao falhe.
   */
  @Transactional("transactionManagerCatalogo")
  public int substituirOfertasItad(long jogoId, List<OfertaParaSalvar> ofertas, Regiao regiao) {
    // So a regiao que esta sendo atualizada: trocar o Brasil nunca apaga os EUA, e vice-versa.
    apagarOfertasItadQueSumiram(List.of(jogoId), ofertas, regiao);
    int gravadas = salvarOfertas(ofertas);
    // A remocao da ITAD pode deixar outra fonte como menor preco, mesmo sem novos INSERTs.
    if (ofertas.isEmpty()) registrarHistoricoDePrecos(List.of(jogoId), regiao);
    return gravadas;
  }

  /**
   * Versao em lote de {@link #substituirOfertasItad}, usada pela coleta agendada: um unico
   * {@code DELETE} e um unico batch de insercao para todos os jogos da rodada.
   *
   * <p>Cuidado ao chamar: um jogo presente no mapa com lista vazia tem as ofertas ITAD apagadas e
   * nenhuma inserida no lugar — e assim que um jogo delistado perde as ofertas.
   */
  @Transactional("transactionManagerCatalogo")
  public int substituirOfertasItadEmLote(Map<Long, List<OfertaParaSalvar>> ofertasPorJogo, Regiao regiao) {
    if (ofertasPorJogo.isEmpty()) {
      return 0;
    }
    List<Long> jogosIds = List.copyOf(ofertasPorJogo.keySet());
    List<OfertaParaSalvar> ofertas = ofertasPorJogo.values().stream()
        .flatMap(List::stream)
        .toList();
    apagarOfertasItadQueSumiram(jogosIds, ofertas, regiao);
    int gravadas = salvarOfertas(ofertas);
    registrarHistoricoDePrecos(ofertasPorJogo.entrySet().stream()
        .filter(entrada -> entrada.getValue().isEmpty())
        .map(Map.Entry::getKey).toList(), regiao);
    return gravadas;
  }

  /**
   * Menor preco atual de varios jogos de uma vez. Usado por {@code ServicoCatalogo} antes e depois
   * de gravar as ofertas, pra comparar e decidir se houve queda (ver
   * {@code RepositorioNotificacoes.registrarQueda}).
   *
   * <p>Aplica {@link com.ofertagames.backend.comum.LojasBloqueadas} igual as demais leituras do
   * catalogo — o preco daqui precisa ser o mesmo que o usuario ve na tela, senao a notificacao
   * anuncia uma queda que nao existe em nenhuma loja visivel.
   *
   * @return mapa so com os jogos que tem ao menos uma oferta em loja visivel; jogo sem oferta fica
   *     ausente (nao vem com valor nulo)
   */
  public Map<Long, BigDecimal> precosMinimos(List<Long> jogosIds, Regiao regiao) {
    if (jogosIds == null || jogosIds.isEmpty()) return Map.of();
    Map<Long, BigDecimal> precos = new HashMap<>();
    jdbc.sql("""
        SELECT o.game_id, MIN(o.price) AS preco
        FROM offers o
        WHERE o.game_id IN (:jogosIds)
          %s
        GROUP BY o.game_id
        """.formatted(LojasBloqueadas.filtroSql("o") + regiao.filtroSql("o")))
        .param("jogosIds", jogosIds)
        .query((rs, linha) -> new PrecoMinimo(rs.getLong("game_id"), rs.getBigDecimal("preco")))
        .list()
        .forEach(preco -> precos.put(preco.jogoId(), preco.preco()));
    return precos;
  }

  public List<JogoParaSincronizar> listarParaSincronizar(int limiteRelevantes, int limiteGerais) {
    return jdbc.sql("""
        WITH relevantes AS (
          SELECT id, itad_id::text AS itad_id
          FROM games
          WHERE itad_id IS NOT NULL AND rank IS NOT NULL AND rank <= 2000
            %s
            %s
          ORDER BY last_price_sync_at ASC NULLS FIRST, rank ASC, id ASC
          LIMIT :limiteRelevantes
        ), gerais AS (
          SELECT id, itad_id::text AS itad_id
          FROM games
          WHERE itad_id IS NOT NULL AND (rank IS NULL OR rank > 2000)
            %s
            %s
          ORDER BY last_price_sync_at ASC NULLS FIRST, rank ASC NULLS LAST, id ASC
          LIMIT :limiteGerais
        )
        SELECT id, itad_id FROM relevantes
        UNION ALL
        SELECT id, itad_id FROM gerais
        """.formatted(
            ConteudosNaoJogos.filtroSql("games"),
            JogosBloqueados.filtroSql("games"),
            ConteudosNaoJogos.filtroSql("games"),
            JogosBloqueados.filtroSql("games")))
        .param("limiteRelevantes", limiteRelevantes)
        .param("limiteGerais", limiteGerais)
        .query((rs, linha) -> new JogoParaSincronizar(rs.getLong("id"), rs.getString("itad_id")))
        .list();
  }

  public void marcarPrecosSincronizados(List<Long> jogosIds) {
    if (jogosIds.isEmpty()) {
      return;
    }
    jdbc.sql("UPDATE games SET last_price_sync_at = now() WHERE id IN (:jogosIds)")
        .param("jogosIds", jogosIds)
        .update();
  }

  public ResumoFilaColeta resumirFilaColeta() {
    return jdbc.sql("""
        SELECT
          COUNT(*) FILTER (WHERE last_price_sync_at IS NULL) AS nunca_sincronizados,
          MIN(last_price_sync_at)::text AS sincronizacao_mais_antiga,
          COUNT(*) FILTER (WHERE is_dlc IS NULL OR cover_url IS NULL) AS pendentes_steam
        FROM games
        WHERE itad_id IS NOT NULL
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("games"), JogosBloqueados.filtroSql("games")))
        .query((rs, linha) -> new ResumoFilaColeta(
            rs.getLong("nunca_sincronizados"),
            rs.getString("sincronizacao_mais_antiga"),
            rs.getLong("pendentes_steam")))
        .single();
  }

  public Optional<JogoParaAtualizar> buscarParaAtualizar(String slug) {
    return jdbc.sql("""
        SELECT id, title, itad_id::text AS itad_id, cover_url, is_dlc, instant_gaming_url, last_manual_refresh_at
        FROM games
        WHERE slug = :slug
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("games"), JogosBloqueados.filtroSql("games")))
        .param("slug", slug)
        .query((rs, linha) -> new JogoParaAtualizar(
            rs.getLong("id"),
            rs.getString("title"),
            rs.getString("itad_id"),
            rs.getString("cover_url"),
            rs.getObject("is_dlc", Boolean.class),
            rs.getString("instant_gaming_url"),
            rs.getTimestamp("last_manual_refresh_at") == null ? null : rs.getTimestamp("last_manual_refresh_at").toInstant()))
        .optional();
  }

  // Batch de buscarParaAtualizar por slug, usado pelo refresh das DLCs de um jogo: evita 1 query
  // por DLC (N+1) quando o jogo tem varias.
  public List<JogoParaAtualizar> buscarParaAtualizarPorSlugs(List<String> slugs) {
    if (slugs.isEmpty()) {
      return List.of();
    }
    return jdbc.sql("""
        SELECT id, title, itad_id::text AS itad_id, cover_url, is_dlc, instant_gaming_url, last_manual_refresh_at
        FROM games
        WHERE slug IN (:slugs)
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("games"), JogosBloqueados.filtroSql("games")))
        .param("slugs", slugs)
        .query((rs, linha) -> new JogoParaAtualizar(
            rs.getLong("id"),
            rs.getString("title"),
            rs.getString("itad_id"),
            rs.getString("cover_url"),
            rs.getObject("is_dlc", Boolean.class),
            rs.getString("instant_gaming_url"),
            rs.getTimestamp("last_manual_refresh_at") == null ? null : rs.getTimestamp("last_manual_refresh_at").toInstant()))
        .list();
  }

  /**
   * Carimba {@code games.last_manual_refresh_at = now()}, iniciando o cooldown do botao
   * "Atualizar precos".
   *
   * <p>O endpoint de refresh e <b>publico</b> (sem login), entao este cooldown e o unico freio
   * contra alguem martelando o botao no mesmo jogo. Vale por jogo, nao por usuario ou IP.
   */
  public void marcarRefreshManual(long jogoId) {
    jdbc.sql("UPDATE games SET last_manual_refresh_at = now() WHERE id = :jogoId")
        .param("jogoId", jogoId)
        .update();
  }

  /**
   * Preenche apenas o que ainda esta faltando — <b>nunca sobrescreve</b> {@code cover_url} ou
   * {@code steam_app_id} ja resolvidos.
   *
   * <p>E a versao usada pelo job em lote, que roda o tempo todo: passar por um jogo de novo nao
   * pode trocar dado que ja esta correto. Para forcar correcao, use
   * {@link #forcarMetadadosSteam}.
   */
  public void atualizarMetadadosSteam(long jogoId, Boolean ehDlc, String capaSteam, Integer steamAppId) {
    jdbc.sql("""
        UPDATE games
        SET is_dlc = COALESCE(:ehDlc, is_dlc),
            cover_url = COALESCE(cover_url, :capaSteam),
            steam_app_id = COALESCE(steam_app_id, :steamAppId),
            last_steam_sync_at = now()
        WHERE id = :jogoId
        """)
        .param("ehDlc", ehDlc)
        .param("capaSteam", capaSteam)
        .param("steamAppId", steamAppId)
        .param("jogoId", jogoId)
        .update();
  }

  /**
   * Contrario de {@link #atualizarMetadadosSteam}: o valor novo <b>sobrescreve</b> o existente,
   * mantendo o antigo apenas quando a Steam nao devolveu nada nesta chamada.
   *
   * <p>Existe pro botao de admin "Preencher tudo agora", cujo proposito e justamente corrigir na
   * hora uma capa ou {@code steam_app_id} errado. Nao usar em job automatico — ficaria trocando
   * dado correto a cada rodada.
   */
  public void forcarMetadadosSteam(long jogoId, Boolean ehDlc, String capaSteam, Integer steamAppId) {
    jdbc.sql("""
        UPDATE games
        SET is_dlc = COALESCE(:ehDlc, is_dlc),
            cover_url = COALESCE(:capaSteam, cover_url),
            steam_app_id = COALESCE(:steamAppId, steam_app_id),
            last_steam_sync_at = now()
        WHERE id = :jogoId
        """)
        .param("ehDlc", ehDlc)
        .param("capaSteam", capaSteam)
        .param("steamAppId", steamAppId)
        .param("jogoId", jogoId)
        .update();
  }

  // Prioriza jogos rankeados (top 2000) sobre o resto do catalogo: sao um preenchimento
  // unico (nao precisam de re-sync continuo como preco), entao vale esgotar os relevantes primeiro.
  private static final String PRIORIDADE_RANK = "CASE WHEN g.rank IS NOT NULL AND g.rank <= 2000 THEN 0 ELSE 1 END ASC, ";

  public List<JogoSteamPendente> listarPendentesSteam(int limite) {
    return jdbc.sql("""
        SELECT g.id, g.title, o.url
        FROM games g
        JOIN offers o ON o.game_id = g.id AND o.store_name = 'Steam' AND o.region = 'BR'
        WHERE (g.is_dlc IS NULL OR g.cover_url IS NULL OR g.steam_app_id IS NULL)
          %s
          %s
        ORDER BY %s g.last_steam_sync_at ASC NULLS FIRST, g.id ASC
        LIMIT :limite
        """.formatted(ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g"), PRIORIDADE_RANK))
        .param("limite", limite)
        .query((rs, linha) -> new JogoSteamPendente(
            rs.getLong("id"),
            rs.getString("title"),
            rs.getString("url")))
        .list();
  }

  public List<JogoDetalhesPendente> listarPendentesDetalhes(int limite) {
    return jdbc.sql("""
        SELECT g.id, g.steam_app_id
        FROM games g
        LEFT JOIN game_details gd ON gd.game_id = g.id
        WHERE g.steam_app_id IS NOT NULL
          AND (gd.game_id IS NULL OR gd.dlc_steam_app_ids IS NULL OR gd.updated_at < now() - interval '30 days')
          %s
          %s
        ORDER BY %s g.id ASC
        LIMIT :limite
        """.formatted(ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g"), PRIORIDADE_RANK))
        .param("limite", limite)
        .query((rs, linha) -> new JogoDetalhesPendente(rs.getLong("id"), rs.getInt("steam_app_id")))
        .list();
  }

  public long contarPendentesDetalhes() {
    return jdbc.sql("""
        SELECT COUNT(*)
        FROM games g
        LEFT JOIN game_details gd ON gd.game_id = g.id
        WHERE g.steam_app_id IS NOT NULL
          AND (gd.game_id IS NULL OR gd.dlc_steam_app_ids IS NULL OR gd.updated_at < now() - interval '30 days')
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g")))
        .query(Long.class)
        .single();
  }

  // CUIDADO: o NOT EXISTS nao e redundante e nao pode sair daqui. salvarConquistas NAO carimba
  // achievements_checked_at (o carimbo so acontece quando a Steam devolve esquema vazio, ver
  // ServicoCatalogo.processarConquistas), entao e ele que tira da fila o jogo que foi coletado
  // com sucesso. Sem ele, 13.614 jogos ja coletados voltaram pra fila e seriam recoletados a cada
  // rodada pra sempre (regressao de 12/09/2026, corrigida no mesmo dia). Recoleta de jogo
  // live-service nao passa por esta fila: e ServicoConquistasSobDemanda quem refaz o jogo inteiro
  // quando aparece conquista desbloqueada que o catalogo nao conhece.
  public List<JogoDetalhesPendente> listarPendentesConquistas(int limite) {
    return jdbc.sql("""
        SELECT g.id, g.steam_app_id
        FROM games g
        WHERE g.steam_app_id IS NOT NULL
          AND g.achievements_checked_at IS NULL
          AND NOT EXISTS (SELECT 1 FROM game_achievements ga WHERE ga.game_id = g.id)
          %s
          %s
        ORDER BY %s g.id ASC
        LIMIT :limite
        """.formatted(ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g"), PRIORIDADE_RANK))
        .param("limite", limite)
        .query((rs, linha) -> new JogoDetalhesPendente(rs.getLong("id"), rs.getInt("steam_app_id")))
        .list();
  }

  /**
   * Se a Steam ainda nao foi consultada sobre as conquistas deste jogo.
   *
   * <p>Mesma condicao de {@link #contarPendentesConquistas}, para um jogo so: usada pela coleta sob
   * demanda, disparada ao abrir a pagina. Devolve {@code false} tambem quando a consulta ja foi
   * feita e a Steam nao tinha conquista nenhuma — e para isso que serve o carimbo
   * {@code achievements_checked_at} (ver {@link #marcarConquistasVerificadas}).
   */
  public boolean precisaColetarConquistas(long jogoId) {
    return Boolean.TRUE.equals(jdbc.sql("""
        SELECT g.achievements_checked_at IS NULL
               AND NOT EXISTS (SELECT 1 FROM game_achievements ga WHERE ga.game_id = g.id)
        FROM games g
        WHERE g.id = :jogoId
        """)
        .param("jogoId", jogoId)
        .query(Boolean.class)
        .optional()
        .orElse(false));
  }

  public long contarPendentesConquistas() {
    return jdbc.sql("""
        SELECT COUNT(*)
        FROM games g
        WHERE g.steam_app_id IS NOT NULL
          AND g.achievements_checked_at IS NULL
          AND NOT EXISTS (SELECT 1 FROM game_achievements ga WHERE ga.game_id = g.id)
          %s
          %s
        """.formatted(ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g")))
        .query(Long.class)
        .single();
  }

  /**
   * Carimba {@code games.achievements_checked_at}, marcando que a Steam ja foi consultada — mesmo
   * quando ela devolveu esquema vazio (jogo sem conquista nenhuma).
   *
   * <p>Precisa ser chamado tambem no caso vazio. Sem isso, {@link #listarPendentesConquistas}
   * reconsulta pra sempre os mesmos jogos sem conquista (o {@code NOT EXISTS} segue verdadeiro),
   * e como a fila e {@code ORDER BY id ASC} eles entopem o inicio dela e travam o backlog inteiro.
   * Foi exatamente o bug corrigido em 09/08/2026.
   */
  public void marcarConquistasVerificadas(long jogoId) {
    jdbc.sql("UPDATE games SET achievements_checked_at = now() WHERE id = :jogoId")
        .param("jogoId", jogoId)
        .update();
  }

  // Versoes "de um jogo so" das buscas usadas pelo preenchimento em lote (listarPendentesSteam
  // etc.) - usadas pelo botao de admin "Preencher tudo agora" pra atualizar um jogo especifico na
  // hora, sem esperar ele chegar na fila. Ao contrario das versoes em lote, nao filtram por "ainda
  // nao preenchido" - forcam a busca de novo mesmo se o jogo ja tiver dado, pra sempre trazer o
  // mais atual quando o admin pede explicitamente.
  public Optional<JogoSteamPendente> buscarJogoParaMetadadosSteam(long jogoId) {
    return jdbc.sql("""
        SELECT g.id, g.title, o.url
        FROM games g
        JOIN offers o ON o.game_id = g.id AND o.store_name = 'Steam' AND o.region = 'BR'
        WHERE g.id = :jogoId
        LIMIT 1
        """)
        .param("jogoId", jogoId)
        .query((rs, linha) -> new JogoSteamPendente(rs.getLong("id"), rs.getString("title"), rs.getString("url")))
        .optional();
  }

  public Optional<Integer> buscarSteamAppId(long jogoId) {
    return jdbc.sql("SELECT steam_app_id FROM games WHERE id = :jogoId")
        .param("jogoId", jogoId)
        .query(Integer.class)
        .optional();
  }

  public void salvarDetalhesJogo(DetalhesParaSalvar dados) {
    String destaquesJson;
    try {
      destaquesJson = dados.destaques() == null ? null : objectMapper.writeValueAsString(dados.destaques());
    } catch (com.fasterxml.jackson.core.JsonProcessingException erro) {
      destaquesJson = null;
    }
    jdbc.sql("""
        INSERT INTO game_details (
          game_id, short_description, genres, developers, publishers, release_date, screenshots,
          review_score_desc, review_positive, review_negative,
          trailer_url, trailer_thumbnail, about_full, feature_highlights, categories,
          requirements_min, requirements_rec, dlc_steam_app_ids, updated_at)
        VALUES (:jogoId, :descricao, :generos, :desenvolvedores, :publicadoras, :dataLancamento, :screenshots,
          :notaReviews, :reviewsPositivas, :reviewsNegativas,
          :trailerUrl, :trailerThumbnail, :sobreCompleto, CAST(:destaques AS jsonb), :categorias,
          :requisitosMinimos, :requisitosRecomendados, :dlcAppIds, now())
        ON CONFLICT (game_id) DO UPDATE
          SET short_description = EXCLUDED.short_description,
              genres = EXCLUDED.genres,
              developers = EXCLUDED.developers,
              publishers = EXCLUDED.publishers,
              release_date = EXCLUDED.release_date,
              screenshots = EXCLUDED.screenshots,
              review_score_desc = EXCLUDED.review_score_desc,
              review_positive = EXCLUDED.review_positive,
              review_negative = EXCLUDED.review_negative,
              trailer_url = EXCLUDED.trailer_url,
              trailer_thumbnail = EXCLUDED.trailer_thumbnail,
              about_full = EXCLUDED.about_full,
              feature_highlights = EXCLUDED.feature_highlights,
              categories = EXCLUDED.categories,
              requirements_min = EXCLUDED.requirements_min,
              requirements_rec = EXCLUDED.requirements_rec,
              dlc_steam_app_ids = EXCLUDED.dlc_steam_app_ids,
              updated_at = now()
        """)
        .param("jogoId", dados.jogoId())
        .param("descricao", dados.descricaoCurta())
        .param("generos", dados.generos() == null ? null : dados.generos().toArray(new String[0]))
        .param("desenvolvedores", dados.desenvolvedores() == null ? null : dados.desenvolvedores().toArray(new String[0]))
        .param("publicadoras", dados.publicadoras() == null ? null : dados.publicadoras().toArray(new String[0]))
        .param("dataLancamento", dados.dataLancamento())
        .param("screenshots", dados.screenshots() == null ? null : dados.screenshots().toArray(new String[0]))
        .param("notaReviews", dados.notaReviews())
        .param("reviewsPositivas", dados.reviewsPositivas())
        .param("reviewsNegativas", dados.reviewsNegativas())
        .param("trailerUrl", dados.trailerUrl())
        .param("trailerThumbnail", dados.trailerThumbnail())
        .param("sobreCompleto", dados.sobreCompleto())
        .param("destaques", destaquesJson)
        .param("categorias", dados.categorias() == null ? null : dados.categorias().toArray(new String[0]))
        .param("requisitosMinimos", dados.requisitosMinimos())
        .param("requisitosRecomendados", dados.requisitosRecomendados())
        .param("dlcAppIds", dados.dlcAppIds() == null ? null : dados.dlcAppIds().toArray(new Integer[0]))
        .update();
  }

  @Transactional("transactionManagerCatalogo")
  public void salvarConquistas(long jogoId, List<ConquistaParaSalvar> conquistas) {
    if (conquistas.isEmpty()) {
      return;
    }
    for (int i = 0; i < conquistas.size(); i++) {
      ConquistaParaSalvar conquista = conquistas.get(i);
      // icon_gray_url saiu do schema: era gravado e nunca lido (a UI usa o icone colorido com um
      // cadeado por cima, nao uma versao cinza), custando 57 MB. Ver migration de 01/09/2026.
      jdbc.sql("""
          INSERT INTO game_achievements (
            game_id, api_name, display_name, description, icon_url, global_percent, position)
          VALUES (:jogoId, :apiName, :displayName, :descricao, :iconeUrl, :percentualGlobal, :posicao)
          ON CONFLICT (game_id, api_name) DO UPDATE
            SET display_name = EXCLUDED.display_name,
                description = EXCLUDED.description,
                icon_url = EXCLUDED.icon_url,
                global_percent = EXCLUDED.global_percent,
                position = EXCLUDED.position
          """)
          .param("jogoId", jogoId)
          .param("apiName", conquista.apiName())
          .param("displayName", conquista.displayName())
          .param("descricao", conquista.descricao())
          .param("iconeUrl", IconeConquista.compactar(conquista.iconeUrl()))
          .param("percentualGlobal", conquista.percentualGlobal())
          .param("posicao", i)
          .update();
    }
  }

  public List<ConquistaJogo> listarConquistas(long jogoId) {
    return jdbc.sql("""
        SELECT api_name, display_name, description, icon_url, global_percent
        FROM game_achievements
        WHERE game_id = :jogoId
        ORDER BY position ASC
        """)
        .param("jogoId", jogoId)
        .query((rs, linha) -> {
          BigDecimal percentual = rs.getBigDecimal("global_percent");
          return new ConquistaJogo(
              rs.getString("api_name"),
              rs.getString("display_name"),
              rs.getString("description"),
              // Guardado sem o prefixo do CDN da Steam; expandir aceita tanto o formato compacto
              // quanto URL completa, entao funciona antes e depois da migration.
              IconeConquista.expandir(rs.getString("icon_url")),
              percentual == null ? null : percentual.doubleValue());
        })
        .list();
  }

  /**
   * Conquistas com nome e descricao em ingles quando ja coletados (game_achievements_en, ver
   * sql/catalogo/006); conquista sem a linha em ingles fica em portugues. Sem a tabela (backend
   * antes da migration) cai no portugues em vez de dar erro.
   */
  public List<ConquistaJogo> listarConquistasEmIngles(long jogoId) {
    try {
      return jdbc.sql("""
          SELECT ga.api_name,
                 CASE WHEN en.api_name IS NULL THEN ga.display_name ELSE en.display_name END AS display_name,
                 CASE WHEN en.api_name IS NULL THEN ga.description ELSE en.description END AS description,
                 ga.icon_url, ga.global_percent
          FROM game_achievements ga
          LEFT JOIN game_achievements_en en ON en.game_id = ga.game_id AND en.api_name = ga.api_name
          WHERE ga.game_id = :jogoId
          ORDER BY ga.position ASC
          """)
          .param("jogoId", jogoId)
          .query((rs, linha) -> {
            BigDecimal percentual = rs.getBigDecimal("global_percent");
            return new ConquistaJogo(
                rs.getString("api_name"),
                rs.getString("display_name"),
                rs.getString("description"),
                IconeConquista.expandir(rs.getString("icon_url")),
                percentual == null ? null : percentual.doubleValue());
          })
          .list();
    } catch (org.springframework.jdbc.BadSqlGrammarException semTabela) {
      return listarConquistas(jogoId);
    }
  }

  /** O jogo tem conquistas no catalogo e ainda nenhuma em ingles (gatilho da coleta sob demanda). */
  public boolean precisaConquistasEmIngles(long jogoId) {
    try {
      return Boolean.TRUE.equals(jdbc.sql("""
          SELECT EXISTS (SELECT 1 FROM game_achievements WHERE game_id = :jogoId)
             AND NOT EXISTS (SELECT 1 FROM game_achievements_en WHERE game_id = :jogoId)
          """)
          .param("jogoId", jogoId)
          .query(Boolean.class)
          .single());
    } catch (org.springframework.jdbc.BadSqlGrammarException semTabela) {
      return false;
    }
  }

  public record ConquistaIngles(String apiName, String nome, String descricao) {}

  @Transactional("transactionManagerCatalogo")
  public void salvarConquistasIngles(long jogoId, List<ConquistaIngles> conquistas) {
    for (ConquistaIngles conquista : conquistas) {
      jdbc.sql("""
          INSERT INTO game_achievements_en (game_id, api_name, display_name, description)
          VALUES (:jogoId, :apiName, :nome, :descricao)
          ON CONFLICT (game_id, api_name) DO UPDATE
            SET display_name = EXCLUDED.display_name,
                description = EXCLUDED.description
          """)
          .param("jogoId", jogoId)
          .param("apiName", conquista.apiName())
          .param("nome", conquista.nome())
          .param("descricao", conquista.descricao())
          .update();
    }
  }

  public Optional<JogoESteamAppId> buscarIdESteamAppIdPorSlug(String slug) {
    return jdbc.sql("SELECT id, steam_app_id FROM games WHERE slug = :slug "
        + ConteudosNaoJogos.filtroSql("games")
        + JogosBloqueados.filtroSql("games"))
        .param("slug", slug)
        .query((rs, linha) -> new JogoESteamAppId(rs.getLong("id"), rs.getObject("steam_app_id", Integer.class)))
        .optional();
  }

  public Optional<DetalhesJogo> buscarDetalhesJogo(long jogoId) {
    return jdbc.sql("""
        SELECT short_description, genres, developers, publishers, release_date, screenshots,
               review_score_desc, review_positive, review_negative,
               trailer_url, trailer_thumbnail, about_full, feature_highlights, categories,
               requirements_min, requirements_rec
        FROM game_details
        WHERE game_id = :jogoId
        """)
        .param("jogoId", jogoId)
        .query((rs, linha) -> detalhesDaLinha(rs))
        .optional();
  }

  /** Detalhes em ingles (site em /en) e se a traducao existia; sem ela, o portugues. */
  public record DetalhesNoIdioma(DetalhesJogo detalhes, boolean emIngles) {}

  /**
   * Detalhes do jogo com os textos em ingles quando ja coletados (game_details_en, ver
   * sql/catalogo/005). A troca e da linha inteira, nao campo a campo: misturar "Sobre" em portugues
   * com generos em ingles ficaria pior que tudo em portugues ate a traducao chegar.
   *
   * <p>Sem a tabela (backend novo antes da migration 005) cai no portugues em vez de dar erro.
   */
  public Optional<DetalhesNoIdioma> buscarDetalhesJogoEmIngles(long jogoId) {
    String texto = "CASE WHEN en.game_id IS NULL THEN gd.%1$s ELSE en.%1$s END AS %1$s";
    String textos = String.join(",\n               ", List.of("short_description", "genres", "release_date",
        "about_full", "feature_highlights", "categories", "requirements_min", "requirements_rec").stream()
        .map(texto::formatted).toList());
    try {
      return jdbc.sql("""
          SELECT %s,
                 gd.developers, gd.publishers, gd.screenshots,
                 gd.review_score_desc, gd.review_positive, gd.review_negative,
                 gd.trailer_url, gd.trailer_thumbnail,
                 en.game_id IS NOT NULL AS em_ingles
          FROM game_details gd
          LEFT JOIN game_details_en en ON en.game_id = gd.game_id
          WHERE gd.game_id = :jogoId
          """.formatted(textos))
          .param("jogoId", jogoId)
          .query((rs, linha) -> new DetalhesNoIdioma(detalhesDaLinha(rs), rs.getBoolean("em_ingles")))
          .optional();
    } catch (org.springframework.jdbc.BadSqlGrammarException semTabela) {
      return buscarDetalhesJogo(jogoId).map(detalhes -> new DetalhesNoIdioma(detalhes, false));
    }
  }

  private DetalhesJogo detalhesDaLinha(ResultSet rs) throws SQLException {
    return new DetalhesJogo(
        rs.getString("short_description"),
        listaDeArray(rs.getArray("genres")),
        listaDeArray(rs.getArray("developers")),
        listaDeArray(rs.getArray("publishers")),
        rs.getString("release_date"),
        listaDeArray(rs.getArray("screenshots")),
        rs.getString("review_score_desc"),
        rs.getObject("review_positive", Integer.class),
        rs.getObject("review_negative", Integer.class),
        rs.getString("trailer_url"),
        rs.getString("trailer_thumbnail"),
        rs.getString("about_full"),
        listaDeDestaques(rs.getString("feature_highlights")),
        listaDeArray(rs.getArray("categories")),
        rs.getString("requirements_min"),
        rs.getString("requirements_rec"));
  }

  /** Textos da pagina da Steam em ingles (so os que mudam com o idioma; ver sql/catalogo/005). */
  public record DetalhesIngles(
      long jogoId,
      String descricaoCurta,
      List<String> generos,
      String dataLancamento,
      String sobreCompleto,
      List<DetalhesJogo.DestaqueJogo> destaques,
      List<String> categorias,
      String requisitosMinimos,
      String requisitosRecomendados) {}

  public void salvarDetalhesIngles(DetalhesIngles dados) {
    String destaquesJson;
    try {
      destaquesJson = dados.destaques() == null ? null : objectMapper.writeValueAsString(dados.destaques());
    } catch (com.fasterxml.jackson.core.JsonProcessingException erro) {
      destaquesJson = null;
    }
    jdbc.sql("""
        INSERT INTO game_details_en (
          game_id, short_description, genres, release_date, about_full, feature_highlights, categories,
          requirements_min, requirements_rec, updated_at)
        VALUES (:jogoId, :descricao, :generos, :dataLancamento, :sobreCompleto, CAST(:destaques AS jsonb), :categorias,
          :requisitosMinimos, :requisitosRecomendados, now())
        ON CONFLICT (game_id) DO UPDATE
          SET short_description = EXCLUDED.short_description,
              genres = EXCLUDED.genres,
              release_date = EXCLUDED.release_date,
              about_full = EXCLUDED.about_full,
              feature_highlights = EXCLUDED.feature_highlights,
              categories = EXCLUDED.categories,
              requirements_min = EXCLUDED.requirements_min,
              requirements_rec = EXCLUDED.requirements_rec,
              updated_at = now()
        """)
        .param("jogoId", dados.jogoId())
        .param("descricao", dados.descricaoCurta())
        .param("generos", dados.generos() == null ? null : dados.generos().toArray(new String[0]))
        .param("dataLancamento", dados.dataLancamento())
        .param("sobreCompleto", dados.sobreCompleto())
        .param("destaques", destaquesJson)
        .param("categorias", dados.categorias() == null ? null : dados.categorias().toArray(new String[0]))
        .param("requisitosMinimos", dados.requisitosMinimos())
        .param("requisitosRecomendados", dados.requisitosRecomendados())
        .update();
  }

  /**
   * Fila do job de detalhes em ingles: so jogos do ranking (os que mais aparecem e o Google mais
   * visita), sem traducao ou com ela vencida (30 dias, igual ao portugues). O resto do catalogo
   * ganha ingles sob demanda, quando alguem abre o jogo em /en (ServicoDetalhesInglesSobDemanda).
   */
  public List<JogoDetalhesPendente> listarPendentesDetalhesIngles(int limite) {
    return jdbc.sql("""
        SELECT g.id, g.steam_app_id
        FROM games g
        JOIN game_details gd ON gd.game_id = g.id
        LEFT JOIN game_details_en en ON en.game_id = g.id
        WHERE g.steam_app_id IS NOT NULL
          AND g.rank IS NOT NULL
          AND (en.game_id IS NULL OR en.updated_at < now() - interval '30 days')
          %s
          %s
        ORDER BY g.rank ASC, g.id ASC
        LIMIT :limite
        """.formatted(ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g")))
        .param("limite", limite)
        .query((rs, linha) -> new JogoDetalhesPendente(rs.getLong("id"), rs.getInt("steam_app_id")))
        .list();
  }

  private List<DetalhesJogo.DestaqueJogo> listaDeDestaques(String json) {
    if (json == null || json.isBlank()) return List.of();
    try {
      return objectMapper.readValue(json, new TypeReference<List<DetalhesJogo.DestaqueJogo>>() {});
    } catch (com.fasterxml.jackson.core.JsonProcessingException erro) {
      return List.of();
    }
  }

  private static List<String> listaDeArray(java.sql.Array array) throws SQLException {
    if (array == null) return List.of();
    Object[] valores = (Object[]) array.getArray();
    List<String> resultado = new java.util.ArrayList<>();
    for (Object valor : valores) {
      if (valor != null) resultado.add(valor.toString());
    }
    return resultado;
  }

  private List<OfertaJogo> listarOfertas(long jogoId, Regiao regiao) {
    return jdbc.sql("""
        SELECT o.store_name, o.price, o.regular_price, o.currency, o.url, o.voucher_code
        FROM offers o
        WHERE o.game_id = :jogoId
          %s
        ORDER BY price ASC
        """.formatted(filtroLojaBloqueada("o") + regiao.filtroSql("o")))
        .param("jogoId", jogoId)
        .query((rs, linha) -> new OfertaJogo(
            rs.getString("store_name"),
            rs.getBigDecimal("price"),
            rs.getBigDecimal("regular_price"),
            rs.getString("currency"),
            rs.getString("url"),
            rs.getString("voucher_code")))
        .list();
  }

  private static ResumoJogo mapearResumo(ResultSet rs, int linha) throws SQLException {
    return new ResumoJogo(
        rs.getString("slug"),
        rs.getString("title"),
        rs.getString("cover_url"),
        rs.getObject("is_dlc", Boolean.class),
        rs.getBigDecimal("min_price"),
        rs.getBigDecimal("regular_price"),
        rs.getString("store_name"),
        rs.getString("url"));
  }

  // Regiao tambem no EXISTS: "tem oferta pra Xbox" so vale se for no mercado que esta sendo exibido.
  private static String filtroPlataforma(String plataforma, Regiao regiao) {
    String condicao = condicaoPlataforma("op", plataforma);
    if (condicao.isBlank()) return "";
    return "AND EXISTS (SELECT 1 FROM offers op WHERE op.game_id = g.id " + filtroLojaBloqueada("op")
        + regiao.filtroSql("op") + " AND " + condicao + ")";
  }

  static String filtroLojaBloqueada(String alias) {
    return LojasBloqueadas.filtroSql(alias);
  }

  private static boolean lojaBloqueada(String loja) {
    return LojasBloqueadas.contem(loja);
  }

  private static String filtroOfertaPlataforma(String plataforma) {
    String condicao = condicaoPlataforma("o", plataforma);
    return condicao.isBlank() ? "" : "AND " + condicao;
  }

  // "Lojas preferidas" (preferencias do usuario, ver LojasCatalogo): filtra tanto quais jogos entram
  // no resultado (EXISTS) quanto quais ofertas contam pro MIN(price)/store_name exibidos, senao um
  // jogo so em loja nao-preferida apareceria com preco de uma loja que o usuario nao quer ver.
  private static String filtroLojasPreferidas(String regexLojas, Regiao regiao) {
    if (regexLojas == null) return "";
    return "AND EXISTS (SELECT 1 FROM offers ol WHERE ol.game_id = g.id " + filtroLojaBloqueada("ol")
        + regiao.filtroSql("ol") + " AND ol.store_name ~* :lojasRegex)";
  }

  private static String filtroOfertaLojasPreferidas(String regexLojas) {
    return regexLojas == null ? "" : "AND o.store_name ~* :lojasRegex";
  }

  private static String condicaoPlataforma(String alias, String plataforma) {
    String origem = "lower(coalesce(" + alias + ".store_name, '') || ' ' || coalesce(" + alias + ".url, ''))";
    String condicao = switch (plataforma) {
      case "xbox" -> origem + " ~ 'xbox|microsoft'";
      case "playstation" -> origem + " ~ 'playstation|\\mpsn\\M|store\\.playstation\\.com'";
      case "pc" -> "(" + origem + " !~ 'xbox|playstation|\\mpsn\\M|store\\.playstation\\.com')";
      default -> "";
    };
    return condicao;
  }

  /** Menor preco do jogo, vindo de {@code melhor_oferta} (ver {@link #sqlMelhorOferta}). */
  private static final String PRECO = "m.min_price";
  /** Preco normal da mesma oferta do menor preco (mesma loja e regiao). */
  private static final String PRECO_NORMAL = "m.regular_price";
  private static final String DESCONTO = "ROUND((1 - " + PRECO + " / NULLIF(" + PRECO_NORMAL + ", 0)) * 100)";
  /** Desconto real: abaixo de 99% do preco normal (a folga evita tratar ruido de cambio como promocao). */
  private static final String TEM_DESCONTO_REAL = PRECO + " IS NOT NULL AND " + PRECO_NORMAL + " IS NOT NULL AND "
      + PRECO + " < " + PRECO_NORMAL + " * 0.99";

  /**
   * Condicoes dos filtros de preco/desconto, para o {@code WHERE} de {@link #sqlMelhorOferta}.
   *
   * <p>Olham a melhor oferta do jogo ({@code m.min_price}/{@code m.regular_price}), que so existe
   * depois de escolher a oferta de cada jogo — por isso, com qualquer um desses filtros ativo, nao
   * da pra escolher a pagina olhando so {@code games} (ver {@link #podePrePaginar}). Jogo sem oferta
   * tem preco nulo e nao passa em nenhum deles.
   *
   * @return string vazia quando nenhum filtro foi informado (nao filtrar)
   */
  private static String filtroPreco(Double precoMinimo, Double precoMaximo, Double descontoMinimo) {
    List<String> condicoes = new java.util.ArrayList<>();
    if (precoMinimo != null) condicoes.add(PRECO + " >= :precoMinimo");
    if (precoMaximo != null) condicoes.add(PRECO + " <= :precoMaximo");
    if (descontoMinimo != null) condicoes.add(DESCONTO + " >= :descontoMinimo");
    return condicoes.isEmpty() ? "" : "AND " + String.join(" AND ", condicoes);
  }

  /**
   * Traduz a ordenacao pedida em {@code ORDER BY}.
   *
   * <p>Usa as colunas de {@code melhor_oferta} ({@link #sqlMelhorOferta}). Quais dependem da melhor
   * oferta (e portanto impedem escolher a pagina so por
   * {@code games}):
   *
   * <table border="1">
   *   <caption>Dependencia de agregado por ordenacao</caption>
   *   <tr><th>ordenacao</th><th>depende da melhor oferta?</th></tr>
   *   <tr><td>{@code popularity}</td><td>nao — so {@code g.rank}, {@code g.id}</td></tr>
   *   <tr><td>{@code rank} (padrao)</td><td>parcialmente — ver abaixo</td></tr>
   *   <tr><td>{@code discount}</td><td>sim</td></tr>
   *   <tr><td>{@code price_asc} / {@code price_desc}</td><td>sim</td></tr>
   * </table>
   *
   * <p>A ordenacao padrao promove pro topo os jogos com {@code rank <= 200} que estejam com
   * desconto real (menor preco abaixo de 99% do preco normal — a folga de 1% evita tratar ruido de
   * conversao cambial como promocao), ordenados por maior desconto; o resto sai por
   * {@code rank}. Ou seja: ela precisa da melhor oferta <b>apenas</b> para decidir a fatia de ate 200
   * jogos do topo — da metade pra baixo e ordenacao pura de {@code games}.
   */
  private static String ordenarPor(String ordenacao) {
    return switch (ordenacao) {
      case "discount" -> DESCONTO + " DESC NULLS LAST, g.rank ASC NULLS LAST";
      case "price_asc" -> PRECO + " ASC NULLS LAST";
      case "price_desc" -> PRECO + " DESC NULLS LAST";
      case "popularity" -> "g.rank ASC NULLS LAST, g.id ASC";
      default -> """
          CASE WHEN g.rank <= 200 AND %1$s THEN 0 ELSE 1 END ASC,
          CASE WHEN g.rank <= 200 AND %1$s THEN %2$s ELSE NULL END DESC NULLS LAST,
          g.rank ASC NULLS LAST,
          g.id ASC
          """.formatted(TEM_DESCONTO_REAL, DESCONTO);
    };
  }

  private record LinhaJogo(Long id, String slug, String title, String coverUrl) {}
  record JogoParaSalvar(String itadId, String title, String slug, String coverUrl, Integer rank) {}
  record IdJogoItad(long id, String itadId) {}
  public record JogoParaSincronizar(long id, String itadId) {}
  private record PrecoMinimo(long jogoId, BigDecimal preco) {}
  public record ResumoFilaColeta(long nuncaSincronizados, String sincronizacaoMaisAntiga, long pendentesSteam) {}
}
