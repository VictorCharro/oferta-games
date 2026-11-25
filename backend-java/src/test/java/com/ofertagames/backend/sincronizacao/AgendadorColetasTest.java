package com.ofertagames.backend.sincronizacao;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AgendadorColetasTest {

  // O agendador so existe em producao (scheduler ligado): sem isto, um erro de montagem so
  // apareceria no deploy.
  @Test void springMontaOAgendadorERankingPuladoTentaDeNovo() {
    var execucao = mock(ServicoExecucaoColeta.class);
    when(execucao.executar(eq("ranking"), any())).thenReturn(false, true);

    new ApplicationContextRunner()
        .withPropertyValues("app.sync.scheduler.enabled=true")
        .withBean(ServicoSincronizacao.class, () -> mock(ServicoSincronizacao.class))
        .withBean(ServicoExecucaoColeta.class, () -> execucao)
        .withUserConfiguration(AgendadorColetas.class)
        .run(contexto -> {
          var agendador = contexto.getBean(AgendadorColetas.class);
          agendador.atualizarRanking(); // pulada
          agendador.atualizarRanking(); // roda
          agendador.atualizarRanking(); // ainda dentro das 24h: nem tenta
          verify(execucao, times(2)).executar(eq("ranking"), any());
        });
  }
}
