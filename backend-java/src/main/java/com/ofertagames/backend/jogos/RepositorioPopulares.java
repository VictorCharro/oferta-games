package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.Regiao;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Dados extras do placar de Mais Vendidos: faixa de preco de 90 dias e posicoes do ranking. */
@Repository
public class RepositorioPopulares {
  private static final Logger logger = LoggerFactory.getLogger(RepositorioPopulares.class);

  /** Quantas posicoes entram na foto diaria: a pagina mostra 100 jogos, com folga pra quem entra. */
  static final int POSICOES_NA_FOTO = 500;
  /** A seta compara com a foto mais antiga dos ultimos 7 dias (sem contar a de hoje). */
  static final int DIAS_DE_REFERENCIA = 7;
  static final int DIAS_GUARDADOS = 30;

  private final JdbcClient jdbc;

  RepositorioPopulares(@Qualifier("catalogo") JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record FaixaPreco(BigDecimal minimo, BigDecimal maximo) {}

  /** @param anterior posicao na foto de referencia; {@code null} quando o jogo nao estava nela */
  public record Posicao(int atual, Integer anterior) {}

  /** @param temReferencia existe alguma foto de dias anteriores pra comparar */
  public record Posicoes(boolean temReferencia, Map<String, Posicao> porSlug) {
    static final Posicoes VAZIAS = new Posicoes(false, Map.of());
  }

  /**
   * Menor e maior preco de cada jogo nos ultimos {@code dias}. Conta tambem o preco que ja valia no
   * comeco da janela (a ultima linha anterior a ela): price_history so grava quando o preco muda,
   * entao um preco parado ha 4 meses nao teria nenhuma linha dentro dos 90 dias.
   */
  public Map<String, FaixaPreco> faixasDePreco(Collection<String> slugs, int dias, Regiao regiao) {
    if (slugs.isEmpty()) return Map.of();
    Map<String, FaixaPreco> faixas = new HashMap<>();
    jdbc.sql("""
        SELECT g.slug, min(h.price) AS minimo, max(h.price) AS maximo
        FROM games g
        CROSS JOIN LATERAL (
          SELECT ph.price FROM price_history ph
          WHERE ph.game_id = g.id AND ph.region = :regiao
            AND ph.captured_at >= now() - make_interval(days => :dias)
          UNION ALL
          (SELECT ph.price FROM price_history ph
           WHERE ph.game_id = g.id AND ph.region = :regiao
             AND ph.captured_at < now() - make_interval(days => :dias)
           ORDER BY ph.captured_at DESC, ph.id DESC LIMIT 1)
        ) h
        WHERE g.slug = ANY(CAST(:slugs AS text[])) AND h.price > 0
        GROUP BY g.slug
        """)
        .param("slugs", slugs.toArray(String[]::new))
        .param("dias", dias)
        .param("regiao", regiao.codigo())
        .query(rs -> {
          faixas.put(rs.getString("slug"), new FaixaPreco(rs.getBigDecimal("minimo"), rs.getBigDecimal("maximo")));
        });
    return faixas;
  }

  /**
   * Posicao atual de cada jogo no ranking e a que ele tinha na foto de referencia. As duas saem da
   * mesma ordem (rank, id), senao a seta compararia coisas diferentes. Sem a tabela rank_diario
   * (migracao 007 ainda nao aplicada), devolve vazio: a pagina funciona, so sem setas.
   */
  public Posicoes posicoes(Collection<String> slugs) {
    if (slugs.isEmpty()) return Posicoes.VAZIAS;
    try {
      Map<String, Posicao> porSlug = new HashMap<>();
      boolean[] temReferencia = {false};
      jdbc.sql("""
          WITH referencia AS (
            SELECT min(dia) AS dia FROM rank_diario
            WHERE dia < current_date AND dia >= current_date - :janela
          ),
          atual AS (
            SELECT id, slug, row_number() OVER (ORDER BY rank, id)::int AS posicao
            FROM games WHERE rank IS NOT NULL
          )
          SELECT a.slug, a.posicao AS atual, d.posicao AS anterior, r.dia IS NOT NULL AS tem_referencia
          FROM atual a
          CROSS JOIN referencia r
          LEFT JOIN rank_diario d ON d.dia = r.dia AND d.game_id = a.id
          WHERE a.slug = ANY(CAST(:slugs AS text[]))
          """)
          .param("janela", DIAS_DE_REFERENCIA)
          .param("slugs", slugs.toArray(String[]::new))
          .query(rs -> {
            temReferencia[0] = rs.getBoolean("tem_referencia");
            porSlug.put(rs.getString("slug"), new Posicao(rs.getInt("atual"), rs.getObject("anterior", Integer.class)));
          });
      return new Posicoes(temReferencia[0], porSlug);
    } catch (DataAccessException erro) {
      logger.warn("Posicoes do ranking indisponiveis (migracao 007_rank_diario.sql aplicada?): {}", erro.getMostSpecificCause().getMessage());
      return Posicoes.VAZIAS;
    }
  }

  /**
   * Grava a foto de hoje (substituindo a de uma rodada anterior do mesmo dia) e apaga as com mais de
   * 30 dias. Um comando so, entao e atomico sem transacao explicita.
   *
   * @return quantas posicoes foram gravadas
   */
  public int registrarFotoDoRanking() {
    return jdbc.sql("""
        WITH topo AS (
          SELECT id, row_number() OVER (ORDER BY rank, id)::int AS posicao
          FROM games WHERE rank IS NOT NULL
          ORDER BY rank, id LIMIT :posicoes
        ),
        sairam AS (
          DELETE FROM rank_diario WHERE dia = current_date AND game_id NOT IN (SELECT id FROM topo)
        ),
        antigas AS (
          DELETE FROM rank_diario WHERE dia < current_date - :guardados
        )
        INSERT INTO rank_diario (dia, game_id, posicao)
        SELECT current_date, id, posicao FROM topo
        ON CONFLICT (dia, game_id) DO UPDATE SET posicao = excluded.posicao
        """)
        .param("posicoes", POSICOES_NA_FOTO)
        .param("guardados", DIAS_GUARDADOS)
        .update();
  }

  /** So pra teste: lista as fotos gravadas de um jogo. */
  List<Integer> posicoesGravadas(long jogoId) {
    return jdbc.sql("SELECT posicao FROM rank_diario WHERE game_id = :id ORDER BY dia")
        .param("id", jogoId).query(Integer.class).list();
  }
}
