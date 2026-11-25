package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.CacheHttp;
import com.ofertagames.backend.comum.Regiao;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Publico e igual pra todos; so a regiao dos precos varia. Caminho literal: ganha de /api/games/{slug}. */
@RestController
public class ControladorPopulares {
  private final ServicoPopulares populares;

  ControladorPopulares(ServicoPopulares populares) {
    this.populares = populares;
  }

  @GetMapping("/api/games/populares")
  ResponseEntity<List<JogoPopular>> listar(@RequestParam(required = false) String regiao) {
    return ResponseEntity.ok()
        .cacheControl(CacheHttp.publico())
        .body(populares.listar(Regiao.deParametro(regiao)));
  }
}
