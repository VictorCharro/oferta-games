package com.ofertagames.backend.jogos;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;

class ServicoDetalhesInglesSobDemandaTest {
  private final ServicoCatalogo catalogo = mock(ServicoCatalogo.class);
  private final RepositorioJogos jogos = mock(RepositorioJogos.class);

  @Test void coletaUmaVezEDepoisEsperaAntesDeTentarDeNovo() {
    when(jogos.buscarSteamAppId(1L)).thenReturn(Optional.of(251570));
    var servico = new ServicoDetalhesInglesSobDemanda(catalogo, jogos, new SyncTaskExecutor());

    servico.agendar(1L);
    servico.agendar(1L);

    // A Steam pode nao ter respondido: a segunda visita nao tenta de novo logo em seguida.
    verify(catalogo, times(1)).coletarDetalhesIngles(1L, 251570);
  }

  @Test void jogoSemPaginaNaSteamNaoChamaNada() {
    when(jogos.buscarSteamAppId(2L)).thenReturn(Optional.empty());
    new ServicoDetalhesInglesSobDemanda(catalogo, jogos, new SyncTaskExecutor()).agendar(2L);
    verify(catalogo, never()).coletarDetalhesIngles(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyInt());
  }

  @Test void filaCheiaLiberaOJogoPraProximaVisita() {
    when(jogos.buscarSteamAppId(3L)).thenReturn(Optional.of(10));
    boolean[] cheia = {true};
    TaskExecutor executor = tarefa -> {
      if (cheia[0]) throw new TaskRejectedException("cheia");
      tarefa.run();
    };
    var servico = new ServicoDetalhesInglesSobDemanda(catalogo, jogos, executor);
    servico.agendar(3L);
    // Agora com vaga: a recusa anterior nao deixou o jogo travado nem esperando o intervalo.
    cheia[0] = false;
    servico.agendar(3L);
    verify(catalogo, times(1)).coletarDetalhesIngles(3L, 10);
  }

  @Test void erroNaColetaNaoEscapaDaVisita() {
    when(jogos.buscarSteamAppId(4L)).thenReturn(Optional.of(20));
    when(catalogo.coletarDetalhesIngles(4L, 20)).thenThrow(new IllegalStateException("Steam fora"));
    new ServicoDetalhesInglesSobDemanda(catalogo, jogos, new SyncTaskExecutor()).agendar(4L);
  }
}
