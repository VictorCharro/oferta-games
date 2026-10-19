package com.ofertagames.backend.saude;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/actuator")
public class ControladorSaude {
  private final ProntidaoBanco banco;
  ControladorSaude(ProntidaoBanco banco) { this.banco = banco; }

  @GetMapping("/readiness")
  org.springframework.http.ResponseEntity<Map<String, String>> prontidao() {
    boolean pronta = banco.verificar();
    return org.springframework.http.ResponseEntity.status(pronta ? 200 : 503)
        .body(Map.of("status", pronta ? "UP" : "DOWN"));
  }

  @GetMapping("/health")
  Map<String, String> verificar() {
    return Map.of("status", "UP");
  }
}
