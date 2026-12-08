package com.ofertagames.backend.erros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

class ObservadorExcecoesTest {

  @Test
  void entradaInvalidaDoVisitanteNaoViraErro() {
    assertThat(ObservadorExcecoes.deveRegistrar(
        new MethodArgumentTypeMismatchException("abc", Integer.class, "page", null, null))).isFalse();
    assertThat(ObservadorExcecoes.deveRegistrar(new TypeMismatchException("abc", Integer.class))).isFalse();
    assertThat(ObservadorExcecoes.deveRegistrar(
        new HttpMessageNotReadableException("json quebrado", (HttpInputMessage) null))).isFalse();
    assertThat(ObservadorExcecoes.deveRegistrar(new ResponseStatusException(HttpStatus.BAD_REQUEST))).isFalse();
  }

  @Test
  void bugDeVerdadeViraErro() {
    assertThat(ObservadorExcecoes.deveRegistrar(new IllegalStateException("bug"))).isTrue();
    assertThat(ObservadorExcecoes.deveRegistrar(new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR))).isTrue();
  }
}
