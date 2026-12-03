package com.ofertagames.backend.descontos;

import com.ofertagames.backend.comum.LimiteConsultasPesadas;
import com.ofertagames.backend.comum.Regiao;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Porta de entrada pro teste em Postgres real (o construtor do repositorio e do pacote). */
public class GratuitosParaTeste {
  private final RepositorioDescontos repositorio;

  public GratuitosParaTeste(JdbcClient jdbc, LimiteConsultasPesadas limite) {
    this.repositorio = new RepositorioDescontos(jdbc, limite);
  }

  public List<GratuitoTemporario> listar(Regiao regiao) {
    return repositorio.listarGratuitosTemporarios(regiao);
  }

  public List<DescontoJogo> sempreGratis(Regiao regiao) {
    return repositorio.listarSempreGratisPopulares(regiao);
  }
}
