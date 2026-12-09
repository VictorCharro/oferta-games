package com.ofertagames.backend.jogos;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Cursor de avaliacoes da Steam (#83): cursores reais com '/' passam; o resto da 400. */
class ControladorJogosCursorTest {

  @Test void cursoresReaisDaSteamSaoAceitos() {
    assertTrue(ControladorJogos.cursorValido(""));
    assertTrue(ControladorJogos.cursorValido("*"));
    assertTrue(ControladorJogos.cursorValido("AoIFQFZhheAAAAB/goeaBw=="));
    assertTrue(ControladorJogos.cursorValido("AoIFQFZhheAAAAB7w/ubBw=="));
    assertTrue(ControladorJogos.cursorValido("AoMFQFX7/6AAAAAFP+NMzuAAAAB59PeVBw=="));
    assertTrue(ControladorJogos.cursorValido("a".repeat(200)));
  }

  @Test void cursoresInvalidosSaoRejeitados() {
    assertFalse(ControladorJogos.cursorValido("abc def"));
    assertFalse(ControladorJogos.cursorValido("<script>"));
    assertFalse(ControladorJogos.cursorValido("abc\"def"));
    assertFalse(ControladorJogos.cursorValido("abc\\def"));
    assertFalse(ControladorJogos.cursorValido("a".repeat(201)));
  }
}
