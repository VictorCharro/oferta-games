import { Component, OnInit, ChangeDetectorRef, inject } from '@angular/core';
import { GameService } from '../../services/game';
import { SeoService } from '../../services/seo';
import { Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';
import { storeBrand } from '../../services/store-brand';
import { trocarPorCapaPadrao } from '../../services/capa';
import { FiltroPlacar, LinhaPlacar, filtrarLinhas, montarLinhas } from './placar';

/** Quantas linhas a pagina mostra (o servidor manda 100, pra os filtros terem o que escolher). */
const LINHAS_NA_TELA = 40;

/**
 * Mais Vendidos como placar (25/11/2026): ordem de popularidade de verdade, podio dos 3 primeiros,
 * movimento no ranking, medidor de preco de 90 dias e filtros rapidos.
 */
@Component({
  selector: 'app-best-sellers',
  standalone: false,
  templateUrl: './best-sellers.html',
  styleUrl: './best-sellers.scss',
})
export class BestSellers implements OnInit {
  private readonly i18n = inject(Traducao);
  private readonly moeda = inject(Moeda);
  linhas: LinhaPlacar[] = [];
  podio: LinhaPlacar[] = [];
  lista: LinhaPlacar[] = [];
  filtro: FiltroPlacar = 'todos';
  filtros: { id: FiltroPlacar; rotulo: string; total: number }[] = [];
  loading = true;
  error = false;
  readonly capaIndisponivel = trocarPorCapaPadrao;
  readonly formatarValor = (valor: number) => this.moeda.formatar(valor);

  constructor(private gameService: GameService, private cdr: ChangeDetectorRef, private seo: SeoService) {}

  ngOnInit() {
    this.seo.set({
      title: this.i18n.t('Mais vendidos'),
      description: this.i18n.t('Os jogos mais populares do momento, em ordem, com o melhor preço de cada um e se está no menor preço dos últimos 90 dias.'),
      path: '/mais-vendidos',
    });
    this.load();
  }

  /** "Ate R$ 50" ou "Ate US$ 10": o limite acompanha a moeda escolhida. */
  get limitePreco(): number {
    return this.moeda.codigo === 'USD' ? 10 : 50;
  }

  load() {
    this.loading = true;
    this.error = false;
    this.gameService.getPopulares().subscribe({
      next: (jogos) => {
        this.linhas = montarLinhas(jogos);
        this.montarFiltros();
        this.aplicar(this.filtro);
        this.loading = false;
        this.cdr.detectChanges();
      },
      error: () => { this.loading = false; this.error = true; this.cdr.detectChanges(); }
    });
  }

  aplicar(filtro: FiltroPlacar) {
    this.filtro = filtro;
    const escolhidas = filtrarLinhas(this.linhas, filtro, this.limitePreco).slice(0, LINHAS_NA_TELA);
    // O podio e so da lista completa: num filtro, "os 3 primeiros" nao seriam o 1o, 2o e 3o.
    this.podio = filtro === 'todos' ? escolhidas.slice(0, 3) : [];
    this.lista = escolhidas.slice(this.podio.length);
  }

  private montarFiltros() {
    const total = (f: FiltroPlacar) => filtrarLinhas(this.linhas, f, this.limitePreco).length;
    this.filtros = ([
      { id: 'todos', rotulo: this.i18n.t('Todos') },
      { id: 'promocao', rotulo: this.i18n.t('Em promoção') },
      { id: 'menor-preco', rotulo: this.i18n.t('No menor preço') },
      { id: 'ate-limite', rotulo: this.i18n.t('Até {valor}', { valor: this.moeda.formatar(this.limitePreco).replace(/[.,]00$/, '') }) },
      { id: 'gratis', rotulo: this.i18n.t('Grátis') },
    ] as { id: FiltroPlacar; rotulo: string }[])
      .map(f => ({ ...f, total: total(f.id) }))
      .filter(f => f.id === 'todos' || f.total > 0);
  }

  posicaoDe = (_: number, linha: LinhaPlacar) => linha.jogo.slug;

  preco(valor: number | null): string {
    return valor == null ? '—' : this.moeda.formatar(valor);
  }

  logoDaLoja(loja: string | null | undefined): string {
    return storeBrand(loja).logo;
  }

  textoMovimento(linha: LinhaPlacar): string {
    const v = linha.jogo.variacao;
    if (linha.jogo.novoNoRanking) return this.i18n.t('Novo no ranking');
    // Quem ficou no mesmo lugar nao mostra nada: um "=" em quase toda linha era ruido.
    if (v == null || v === 0) return '';
    return v > 0
      ? this.i18n.t('Subiu {n} posições', { n: v })
      : this.i18n.t('Caiu {n} posições', { n: -v });
  }

  modulo(n: number): number {
    return Math.abs(n);
  }
}
