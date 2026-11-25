import { CommonModule } from '@angular/common';
import { Component, Input } from '@angular/core';
import { TraduzirPipe } from '../../i18n/traducao';
import { LeituraMedidor, lerMedidor } from './leitura-medidor';

/**
 * Medidor de preco ("placar de precos", 24/11/2026): uma barra do menor ao maior preco dos ultimos
 * 90 dias, com a marca no preco de hoje. Verde no minimo ou perto dele, ambar quando esta caro em
 * relacao ao periodo. Sem historico, nao aparece nada.
 */
@Component({
  selector: 'app-medidor-preco',
  imports: [CommonModule, TraduzirPipe],
  templateUrl: './medidor-preco.html',
  styleUrl: './medidor-preco.scss',
})
export class MedidorPreco {
  @Input() historico: number[] = [];
  @Input() atual: number | null = null;
  @Input({ required: true }) formatar!: (valor: number) => string;
  /** Versao de linha de lista: veredito curto e barra fina, sem as pontas. */
  @Input() compacto = false;

  get leitura(): LeituraMedidor | null {
    return lerMedidor(this.historico, this.atual);
  }
}
