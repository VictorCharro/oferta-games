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

  @Test void conquistasSoSaoColetadasQuandoFaltaOIngles() {
    when(jogos.buscarSteamAppId(5L)).thenReturn(Optional.of(30));
    when(jogos.precisaConquistasEmIngles(5L)).thenReturn(false);
    var servico = new ServicoDetalhesInglesSobDemanda(catalogo, jogos, new SyncTaskExecutor());

    servico.agendarConquistas(5L);
    verify(catalogo, never()).coletarConquistasIngles(5L, 30);

    when(jogos.precisaConquistasEmIngles(5L)).thenReturn(true);
    servico.agendarConquistas(5L);
    verify(catalogo, times(1)).coletarConquistasIngles(5L, 30);
  }

  @Test void detalhesEConquistasTemTentativasSeparadas() {
    when(jogos.buscarSteamAppId(6L)).thenReturn(Optional.of(40));
    when(jogos.precisaConquistasEmIngles(6L)).thenReturn(true);
    var servico = new ServicoDetalhesInglesSobDemanda(catalogo, jogos, new SyncTaskExecutor());

    // Ter tentado os detalhes ha pouco nao pode segurar as conquistas do mesmo jogo.
    servico.agendar(6L);
    servico.agendarConquistas(6L);

    verify(catalogo, times(1)).coletarDetalhesIngles(6L, 40);
    verify(catalogo, times(1)).coletarConquistasIngles(6L, 40);
  }

  @Test void erroNaColetaNaoEscapaDaVisita() {
    when(jogos.buscarSteamAppId(4L)).thenReturn(Optional.of(20));
    when(catalogo.coletarDetalhesIngles(4L, 20)).thenThrow(new IllegalStateException("Steam fora"));
    new ServicoDetalhesInglesSobDemanda(catalogo, jogos, new SyncTaskExecutor()).agendar(4L);
  }
}
