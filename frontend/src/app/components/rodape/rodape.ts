import { Component } from '@angular/core';
import { Router } from '@angular/router';
import { ConsentimentoService } from '../../services/consentimento';

/**
 * Rodape do site (21/10/2026). Os links legais e o Fale conosco moravam no pe do menu lateral
 * (issue #18); sem o menu lateral no computador, vem pra ca. No celular continuam tambem na gaveta.
 */
@Component({
  selector: 'app-rodape',
  standalone: false,
  templateUrl: './rodape.html',
  styleUrl: './rodape.scss',
})
export class Rodape {
  // O state leva a pagina atual pra mensagem de contato (ver pages/contato).
  constructor(public router: Router, public consentimento: ConsentimentoService) {}
}
