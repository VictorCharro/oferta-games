package com.ofertagames.backend.acessos;

import com.ofertagames.backend.acessos.ServicoAcessos.Periodo;
import com.ofertagames.backend.acessos.ServicoAcessos.ResumoAcessos;
import com.ofertagames.backend.autenticacao.Administradores;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Aba "Acessos" do admin. 204 = Umami nao configurado; 503 = Umami fora do ar. */
@RestController
class ControladorAcessos {
  private static final Logger log = LoggerFactory.getLogger(ControladorAcessos.class);

  private final Administradores administradores;
  private final ServicoAcessos acessos;

  ControladorAcessos(Administradores administradores, ServicoAcessos acessos) {
    this.administradores = administradores;
    this.acessos = acessos;
  }

  @GetMapping("/api/admin/acessos")
  ResponseEntity<ResumoAcessos> resumo(
      @RequestHeader(value = "Authorization", required = false) String autorizacao,
      @RequestParam(defaultValue = "7d") String periodo,
      @RequestParam(required = false) String pais) {
    administradores.exigir(autorizacao);
    Periodo escolhido;
    try {
      escolhido = Periodo.deParametro(periodo);
    } catch (IllegalArgumentException invalido) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "periodo deve ser hoje, 7d ou 30d");
    }
    if (pais != null && !pais.matches("[A-Za-z]{2}")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pais deve ter 2 letras");
    }
    if (!acessos.configurado()) return ResponseEntity.noContent().build();
    try {
      return ResponseEntity.ok(acessos.resumo(escolhido, pais == null ? null : pais.toUpperCase()));
    } catch (RuntimeException falha) {
      log.warn("Acessos: Umami nao respondeu ({})", falha.toString());
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "estatisticas indisponiveis");
    }
  }
}
