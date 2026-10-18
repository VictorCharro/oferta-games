package com.ofertagames.backend.conexoes;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class FluxoVinculoXboxTest {
  final ClienteXbl xbl = mock(ClienteXbl.class);
  final RepositorioConexoesXbox conexoes = mock(RepositorioConexoesXbox.class);
  final AtomicLong tempo = new AtomicLong();
  final FluxoVinculoXbox fluxo = new FluxoVinculoXbox(xbl, conexoes, tempo::get);

  FluxoVinculoXboxTest() {
    when(xbl.configurada()).thenReturn(true);
    when(xbl.appKey()).thenReturn("publica");
    when(xbl.trocarCodigo("codigo")).thenReturn(new ClienteXbl.RespostaClaimXbl("123", "Jogador", "avatar", 42, "segredo", null));
  }

  @Test void retornoNuncaSalvaSemConfirmacaoExplicitaEConfirmacaoSoValeUmaVez() {
    var inicio = fluxo.iniciar("A");
    var previa = fluxo.preparar("A", inicio.tentativa(), "codigo");
    verifyNoInteractions(conexoes);
    assertEquals("Jogador", previa.gamertag());
    assertThrows(ResponseStatusException.class, () -> fluxo.confirmar("B", previa.confirmacao()));
    fluxo.confirmar("A", previa.confirmacao());
    verify(conexoes).salvarConexao("A", "123", "Jogador", "avatar", 42, "segredo");
    assertThrows(ResponseStatusException.class, () -> fluxo.confirmar("A", previa.confirmacao()));
    verifyNoMoreInteractions(conexoes);
  }

  @Test void recusaTentativaAusenteDeOutraContaEReutilizada() {
    assertThrows(ResponseStatusException.class, () -> fluxo.preparar("A", null, "codigo"));
    var inicio = fluxo.iniciar("A");
    assertThrows(ResponseStatusException.class, () -> fluxo.preparar("B", inicio.tentativa(), "codigo"));
    verify(xbl, never()).trocarCodigo(anyString());
    fluxo.preparar("A", inicio.tentativa(), "codigo");
    assertThrows(ResponseStatusException.class, () -> fluxo.preparar("A", inicio.tentativa(), "codigo"));
    verify(xbl, times(1)).trocarCodigo("codigo");
  }

  @Test void expiraInicioEConfirmacao() {
    var inicio = fluxo.iniciar("A");
    tempo.addAndGet(Duration.ofMinutes(11).toNanos());
    assertThrows(ResponseStatusException.class, () -> fluxo.preparar("A", inicio.tentativa(), "codigo"));
    var novo = fluxo.iniciar("A");
    var previa = fluxo.preparar("A", novo.tentativa(), "codigo");
    tempo.addAndGet(Duration.ofMinutes(6).toNanos());
    assertThrows(ResponseStatusException.class, () -> fluxo.confirmar("A", previa.confirmacao()));
    verifyNoInteractions(conexoes);
  }
}
