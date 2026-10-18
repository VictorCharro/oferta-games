package com.ofertagames.backend.conexoes;

import com.ofertagames.backend.autenticacao.ServicoAutenticacao;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/conexoes/xbox")
public class ControladorConexoesXbox {
  private final ServicoAutenticacao autenticacao;
  private final ServicoConexoesXbox xbox;
  private final TaskExecutor executor;
  private final FluxoVinculoXbox fluxo;

  ControladorConexoesXbox(ServicoAutenticacao autenticacao, ServicoConexoesXbox xbox,
      @Qualifier("executorColetaManual") TaskExecutor executor, FluxoVinculoXbox fluxo) {
    this.autenticacao = autenticacao;
    this.xbox = xbox;
    this.executor = executor;
    this.fluxo = fluxo;
  }

  @PostMapping("/iniciar")
  FluxoVinculoXbox.Inicio iniciar(@RequestHeader(value = "Authorization", required = false) String autorizacao) {
    return fluxo.iniciar(usuario(autorizacao));
  }

  @PostMapping("/concluir")
  FluxoVinculoXbox.Previa concluir(@RequestHeader(value = "Authorization", required = false) String autorizacao,
      @RequestBody(required = false) RequisicaoConcluirXbox requisicao) {
    if (requisicao == null || requisicao.code() == null || requisicao.code().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Codigo do Xbox ausente");
    }
    return fluxo.preparar(usuario(autorizacao), requisicao.tentativa(), requisicao.code());
  }

  @PostMapping("/confirmar")
  ResponseEntity<Void> confirmar(@RequestHeader(value = "Authorization", required = false) String autorizacao,
      @RequestBody RequisicaoConfirmarXbox requisicao) {
    fluxo.confirmar(usuario(autorizacao), requisicao.confirmacao());
    return ResponseEntity.ok().build();
  }

  @GetMapping
  ServicoConexoesXbox.StatusConexaoXbox status(@RequestHeader(value = "Authorization", required = false) String autorizacao) {
    return xbox.status(usuario(autorizacao));
  }

  @PostMapping("/sincronizar")
  ResponseEntity<Void> sincronizar(@RequestHeader(value = "Authorization", required = false) String autorizacao) {
    String usuarioId = usuario(autorizacao);
    executor.execute(() -> xbox.sincronizarBiblioteca(usuarioId));
    return ResponseEntity.accepted().build();
  }

  @DeleteMapping
  ResponseEntity<Void> remover(@RequestHeader(value = "Authorization", required = false) String autorizacao) {
    xbox.remover(usuario(autorizacao));
    return ResponseEntity.noContent().build();
  }

  private String usuario(String autorizacao) {
    return autenticacao.buscarUsuarioPeloCabecalho(autorizacao)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
  }

  record RequisicaoConcluirXbox(String code, String tentativa) {}
  record RequisicaoConfirmarXbox(String confirmacao) {}
}
