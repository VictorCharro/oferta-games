package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.ClassificadorDlc;
import com.ofertagames.backend.comum.ConteudosNaoJogos;
import com.ofertagames.backend.comum.JogosBloqueados;
import com.ofertagames.backend.comum.Regiao;
import java.sql.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Pre-calcula a secao "Jogos parecidos" na tabela {@code game_similar} (migration 009), depois da
 * atualizacao diaria do ranking.
 *
 * <p>Mesma regra da consulta de {@link RepositorioJogos#calcularParecidos} (vizinhanca por rank ou
 * id, mais generos em comum, depois proximidade), mas com a conta feita aqui: o banco e lido uma vez,
 * em blocos, em vez de uma consulta de ~0,5 s por jogo (na VM de 1 vCPU, recalcular o catalogo todo
 * por SQL levaria horas). Mudou a regra de um lado, mude do outro: {@code ParecidosPostgresTest}
 * compara os dois.
 */
@Service
public class AtualizadorParecidos {
  /** Ids guardados por jogo: o dobro do que a pagina mostra, pra sobrar quando um perde a oferta. */
  static final int GUARDADOS = RepositorioJogos.LIMITE_PARECIDOS * 2;
  private static final int BLOCO_LEITURA = 5_000;
  private static final int BLOCO_GRAVACAO = 500;
  private static final Logger logger = LoggerFactory.getLogger(AtualizadorParecidos.class);

  private final JdbcClient jdbc;
  private final JdbcTemplate jdbcTemplate;

  AtualizadorParecidos(@Qualifier("catalogo") JdbcClient jdbc, @Qualifier("catalogo") JdbcTemplate jdbcTemplate) {
    this.jdbc = jdbc;
    this.jdbcTemplate = jdbcTemplate;
  }

  /** Um jogo com detalhes: o que a conta precisa, e se pode ser indicado em cada regiao. */
  record Jogo(long id, Integer rank, int[] generos, boolean[] elegivel) {}

  /** @return quantas linhas mudaram; 0 sem a tabela (migration ainda nao aplicada) */
  public int recalcular() {
    if (!Boolean.TRUE.equals(jdbc.sql("SELECT to_regclass('public.game_similar') IS NOT NULL")
        .query(Boolean.class).single())) {
      logger.info("Jogos parecidos: tabela game_similar nao existe, nada a pre-calcular");
      return 0;
    }
    long inicio = System.nanoTime();
    List<Jogo> jogos = carregar();
    int alteradas = 0;
    for (Regiao regiao : Regiao.values()) {
      Vizinhanca vizinhanca = new Vizinhanca(jogos, regiao);
      List<Object[]> bloco = new ArrayList<>(BLOCO_GRAVACAO);
      for (Jogo jogo : jogos) {
        // Desligamento do backend (deploy): para aqui; o proximo calculo cobre o resto.
        if (Thread.currentThread().isInterrupted()) return alteradas;
        bloco.add(new Object[] {jogo.id(), regiao.codigo(), vizinhanca.parecidos(jogo)});
        if (bloco.size() == BLOCO_GRAVACAO) alteradas += gravar(bloco);
      }
      alteradas += gravar(bloco);
    }
    logger.info("Jogos parecidos pre-calculados: {} jogos, {} linhas alteradas, {} ms",
        jogos.size(), alteradas, (System.nanoTime() - inicio) / 1_000_000);
    return alteradas;
  }

  /** Todos os jogos com detalhes, em blocos por id (cada consulta bem abaixo do statement_timeout). */
  private List<Jogo> carregar() {
    String filtrosJogo = String.join(" ", ConteudosNaoJogos.filtroSql("g"), JogosBloqueados.filtroSql("g"),
        ClassificadorDlc.filtroApenasJogosSql("g"));
    StringBuilder elegivel = new StringBuilder();
    for (Regiao regiao : Regiao.values()) {
      elegivel.append(", COALESCE(g.slug IS NOT NULL AND EXISTS (SELECT 1 FROM offers o WHERE o.game_id = g.id ")
          .append(RepositorioJogos.filtroLojaBloqueada("o")).append(regiao.filtroSql("o")).append(") ")
          .append(filtrosJogo).append(", false) AS em_").append(regiao.codigo());
    }
    String sql = "SELECT g.id, g.rank, d.genres" + elegivel
        + " FROM game_details d JOIN games g ON g.id = d.game_id"
        + " WHERE d.game_id > :apos ORDER BY d.game_id LIMIT " + BLOCO_LEITURA;

    Map<String, Integer> numeroDoGenero = new HashMap<>();
    List<Jogo> jogos = new ArrayList<>();
    long apos = Long.MIN_VALUE;
    while (true) {
      List<Jogo> bloco = jdbc.sql(sql).param("apos", apos).query((rs, linha) -> {
        Array lista = rs.getArray("genres");
        int[] generos = lista == null ? new int[0] : Arrays.stream((String[]) lista.getArray())
            .filter(nome -> nome != null)
            .mapToInt(nome -> numeroDoGenero.computeIfAbsent(nome, n -> numeroDoGenero.size()))
            .toArray();
        boolean[] em = new boolean[Regiao.values().length];
        for (Regiao regiao : Regiao.values()) em[regiao.ordinal()] = rs.getBoolean("em_" + regiao.codigo());
        return new Jogo(rs.getLong("id"), rs.getObject("rank", Integer.class), generos, em);
      }).list();
      jogos.addAll(bloco);
      if (bloco.size() < BLOCO_LEITURA) return jogos;
      apos = bloco.get(bloco.size() - 1).id();
    }
  }

  /** Candidatos de uma regiao, ordenados por rank e por id pra achar a faixa sem varrer tudo. */
  static final class Vizinhanca {
    private final Jogo[] porRank;
    private final long[] ranks;
    private final Jogo[] porId;
    private final long[] ids;

    Vizinhanca(List<Jogo> jogos, Regiao regiao) {
      porId = jogos.stream().filter(j -> j.elegivel()[regiao.ordinal()])
          .sorted(Comparator.comparingLong(Jogo::id)).toArray(Jogo[]::new);
      ids = Arrays.stream(porId).mapToLong(Jogo::id).toArray();
      porRank = Arrays.stream(porId).filter(j -> j.rank() != null)
          .sorted(Comparator.comparingInt((Jogo j) -> j.rank()).thenComparingLong(Jogo::id))
          .toArray(Jogo[]::new);
      ranks = Arrays.stream(porRank).mapToLong(j -> j.rank()).toArray();
    }

    /** Os {@link #GUARDADOS} melhores: mais generos em comum, depois mais perto, depois menor id. */
    Long[] parecidos(Jogo base) {
      boolean usaRank = base.rank() != null;
      Jogo[] candidatos = usaRank ? porRank : porId;
      long[] posicoes = usaRank ? ranks : ids;
      long centro = usaRank ? base.rank() : base.id();
      long raio = usaRank ? RepositorioJogos.RAIO_RANK : RepositorioJogos.RAIO_ID;

      long[] melhoresId = new long[GUARDADOS];
      long[] melhoresDistancia = new long[GUARDADOS];
      int[] melhoresComum = new int[GUARDADOS];
      int quantos = 0;
      for (int i = primeiro(posicoes, centro - raio); i < posicoes.length && posicoes[i] <= centro + raio; i++) {
        Jogo candidato = candidatos[i];
        if (candidato.id() == base.id()) continue;
        int comum = emComum(candidato.generos(), base.generos());
        if (comum == 0) continue;
        long distancia = Math.abs(posicoes[i] - centro);
        int lugar = quantos;
        while (lugar > 0 && vemAntes(comum, distancia, candidato.id(),
            melhoresComum[lugar - 1], melhoresDistancia[lugar - 1], melhoresId[lugar - 1])) {
          lugar--;
        }
        if (lugar == GUARDADOS) continue;
        int aMover = Math.min(quantos, GUARDADOS - 1) - lugar;
        System.arraycopy(melhoresId, lugar, melhoresId, lugar + 1, aMover);
        System.arraycopy(melhoresDistancia, lugar, melhoresDistancia, lugar + 1, aMover);
        System.arraycopy(melhoresComum, lugar, melhoresComum, lugar + 1, aMover);
        melhoresId[lugar] = candidato.id();
        melhoresDistancia[lugar] = distancia;
        melhoresComum[lugar] = comum;
        if (quantos < GUARDADOS) quantos++;
      }
      Long[] resultado = new Long[quantos];
      for (int i = 0; i < quantos; i++) resultado[i] = melhoresId[i];
      return resultado;
    }

    private static boolean vemAntes(int comum, long distancia, long id, int outroComum, long outraDistancia, long outroId) {
      if (comum != outroComum) return comum > outroComum;
      if (distancia != outraDistancia) return distancia < outraDistancia;
      return id < outroId;
    }

    private static int emComum(int[] doCandidato, int[] daBase) {
      int total = 0;
      for (int genero : doCandidato) {
        for (int outro : daBase) {
          if (genero == outro) {
            total++;
            break;
          }
        }
      }
      return total;
    }

    private static int primeiro(long[] ordenado, long minimo) {
      int inicio = 0;
      int fim = ordenado.length;
      while (inicio < fim) {
        int meio = (inicio + fim) >>> 1;
        if (ordenado[meio] < minimo) inicio = meio + 1;
        else fim = meio;
      }
      return inicio;
    }
  }

  /** Grava e esvazia o bloco. So reescreve linha que mudou; ignora jogo apagado no meio do calculo. */
  private int gravar(List<Object[]> bloco) {
    if (bloco.isEmpty()) return 0;
    int[][] resultado = jdbcTemplate.batchUpdate("""
        INSERT INTO game_similar (game_id, region, similar_ids)
        SELECT id, ?, ? FROM games WHERE id = ?
        ON CONFLICT (game_id, region)
        DO UPDATE SET similar_ids = EXCLUDED.similar_ids, computed_at = now()
        WHERE game_similar.similar_ids IS DISTINCT FROM EXCLUDED.similar_ids
        """, bloco, bloco.size(), (comando, linha) -> {
          comando.setString(1, (String) linha[1]);
          comando.setArray(2, comando.getConnection().createArrayOf("bigint", (Long[]) linha[2]));
          comando.setLong(3, (Long) linha[0]);
        });
    bloco.clear();
    return (int) Arrays.stream(resultado).flatMapToInt(Arrays::stream).filter(n -> n > 0).count();
  }
}
