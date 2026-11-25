import { ChangeDetectorRef, Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { Subscription } from 'rxjs';
import { GameService } from '../../services/game';
import { TraduzirPipe } from '../../i18n/traducao';

/** Quantos jogos do ranking viram link de texto. O topo ja inclui os que o Google ainda nao viu. */
const JOGOS_NO_INDICE = 24;

/**
 * Lista de texto com os jogos mais populares (25/11/2026). Os carrosseis da Home linkam o que esta
 * em promocao, e um jogo popular sem desconto (Baldur's Gate 3, por exemplo) nao aparecia em nenhum
 * <a> da pagina inicial. Esta lista entra no HTML do SSR da Home e dos hubs.
 */
@Component({
  selector: 'app-links-populares',
  standalone: true,
  imports: [CommonModule, RouterModule, TraduzirPipe],
  templateUrl: './links-populares.html',
  styleUrl: './links-populares.scss',
})
export class LinksPopulares implements OnInit, OnDestroy {
  jogos: { slug: string; title: string }[] = [];
  private sub?: Subscription;

  constructor(private gameService: GameService, private cdr: ChangeDetectorRef) {}

  ngOnInit() {
    this.sub = this.gameService.getPopulares().subscribe({
      next: lista => {
        this.jogos = lista.filter(j => j.isDlc !== true).slice(0, JOGOS_NO_INDICE);
        this.cdr.detectChanges();
      },
      error: () => {},
    });
  }

  ngOnDestroy() {
    this.sub?.unsubscribe();
  }
}
