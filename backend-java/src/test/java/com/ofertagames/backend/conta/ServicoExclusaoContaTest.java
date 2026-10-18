package com.ofertagames.backend.conta;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

class ServicoExclusaoContaTest {
  final RepositorioConta contas = mock(RepositorioConta.class);
  final StorageConta storage = mock(StorageConta.class);
  final ServicoExclusaoConta servico = new ServicoExclusaoConta(contas, storage);

  @Test void apagaMaisDeMilArquivosAntesDaConta() {
    var lote = IntStream.range(0, 1000).mapToObj(i -> "A/blocks/" + i).toList();
    var ultimo = List.of("A/banner.png");
    when(contas.listarArquivos("A")).thenReturn(lote, ultimo, List.of());
    servico.excluir("A", "Bearer teste");
    var ordem = inOrder(contas, storage);
    ordem.verify(contas).iniciarExclusao("A");
    ordem.verify(contas).listarArquivos("A");
    ordem.verify(storage).remover("Bearer teste", lote);
    ordem.verify(contas).listarArquivos("A");
    ordem.verify(storage).remover("Bearer teste", ultimo);
    ordem.verify(contas).listarArquivos("A");
    ordem.verify(contas).excluir("A");
  }

  @Test void falhaParcialPreservaContaEPermiteRetomar() {
    var lote = List.of("A/a.png");
    when(contas.listarArquivos("A")).thenReturn(lote);
    doThrow(new RestClientException("falha externa")).doNothing().when(storage).remover("Bearer teste", lote);
    assertThrows(ResponseStatusException.class, () -> servico.excluir("A", "Bearer teste"));
    verify(contas, never()).excluir(anyString());
    when(contas.listarArquivos("A")).thenReturn(lote, List.of());
    servico.excluir("A", "Bearer teste");
    verify(contas).excluir("A");
  }

  @Test void respostaSemRemocaoNaoApagaContaNemEntraEmLoop() {
    when(contas.listarArquivos("A")).thenReturn(List.of("A/arquivo.png"));
    assertThrows(ResponseStatusException.class, () -> servico.excluir("A", "Bearer teste"));
    verify(storage, times(1)).remover(anyString(), anyList());
    verify(contas, never()).excluir(anyString());
  }
}
