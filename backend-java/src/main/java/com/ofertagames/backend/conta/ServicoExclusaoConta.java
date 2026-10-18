package com.ofertagames.backend.conta;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Falha parcial preserva a conta e o bloqueio de uploads: repetir DELETE retoma a limpeza. */
@Service
class ServicoExclusaoConta {
  private final RepositorioConta contas;
  private final StorageConta storage;

  ServicoExclusaoConta(RepositorioConta contas, StorageConta storage) {
    this.contas = contas;
    this.storage = storage;
  }

  void excluir(String usuario, String autorizacao) {
    contas.iniciarExclusao(usuario);
    List<String> anterior = List.of();
    for (int lote = 0; lote < 100; lote++) {
      List<String> caminhos = contas.listarArquivos(usuario);
      if (caminhos.isEmpty()) {
        contas.excluir(usuario);
        return;
      }
      // RLS pode recusar a exclusao silenciosamente: confirmar pelo banco antes de apagar a conta.
      if (caminhos.equals(anterior)) throw falha();
      try {
        storage.remover(autorizacao, caminhos);
      } catch (RestClientException erro) {
        throw falha(); // Nao expor resposta externa, headers ou token.
      }
      anterior = caminhos;
    }
    throw falha();
  }

  private ResponseStatusException falha() {
    return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
        "Nao foi possivel concluir a limpeza das imagens. Tente excluir a conta novamente.");
  }
}
