import { Component, Input, ElementRef, ViewChild, AfterViewInit, OnChanges, OnDestroy, HostListener, inject } from '@angular/core';
import { Moeda } from '../../i18n/moeda';
import { DealCardView } from '../../pages/home/home';
import { resolveDlc } from '../../services/filters';
import { PlatformBrand, storeBrand, storePlatforms } from '../../services/store-brand';
import { trocarPorCapaPadrao } from '../../services/capa';
import { prefereMenosMovimento } from '../../services/movimento';

@Component({
  selector: 'app-deals-carousel',
  standalone: false,
  templateUrl: './deals-carousel.html',
  styleUrl: './deals-carousel.scss',
})
export class DealsCarousel implements AfterViewInit, OnChanges, OnDestroy {
  /** Capa que nao carregou vira a imagem padrao (ver services/capa). */
  readonly capaIndisponivel = trocarPorCapaPadrao;

  @Input() deals: DealCardView[] = [];
  @ViewChild('row') rowRef!: ElementRef<HTMLElement>;
  @ViewChild('prevBtn') prevBtnRef!: ElementRef<HTMLElement>;
  @ViewChild('nextBtn') nextBtnRef!: ElementRef<HTMLElement>;
  @ViewChild('carrossel') carrosselRef!: ElementRef<HTMLElement>;

  private observer?: MutationObserver;
  private observadorEntrada?: IntersectionObserver;

  ngAfterViewInit() {
    // MutationObserver nao existe em Node (SSR); esse rastreio de scroll so faz sentido no
    // browser, depois da hidratacao.
    if (typeof MutationObserver === 'undefined') return;
    const row = this.rowRef.nativeElement;
    this.observer = new MutationObserver(() => this.scheduleUpdate());
    this.observer.observe(row, { childList: true });
    this.scheduleUpdate();
    this.animarAoAparecer();
  }

  /**
   * Cards entram em cascata na PRIMEIRA vez que a secao rola pra dentro da tela. So nas secoes
   * que estavam fora da tela ao abrir: as visiveis ja chegaram prontas do SSR, e esconder pra
   * animar de novo seria uma piscada. Por isso a primeira leitura do observer, que ja vem com o
   * estado inicial, so decide se a secao fica de fora.
   */
  private animarAoAparecer() {
    if (typeof IntersectionObserver === 'undefined') return;
    let primeiraLeitura = true;
    this.observadorEntrada = new IntersectionObserver(([entrada]) => {
      const visivel = entrada.isIntersecting;
      if (!primeiraLeitura && visivel) this.carrosselRef.nativeElement.classList.add('aparecer');
      if (visivel) this.observadorEntrada?.disconnect();
      primeiraLeitura = false;
    }, { threshold: 0.15 });
    this.observadorEntrada.observe(this.carrosselRef.nativeElement);
  }

  ngOnChanges() {
    this.scheduleUpdate();
  }

  ngOnDestroy() {
    this.observer?.disconnect();
    this.observadorEntrada?.disconnect();
  }

  @HostListener('window:resize')
  onResize() {
    this.scheduleUpdate();
  }

  onScroll() {
    this.updateScrollState();
  }

  private scheduleUpdate() {
    setTimeout(() => this.updateScrollState());
  }

  // Toggled via direct DOM writes (not Angular bindings) so measuring the row
  // after render never fights Angular's change-detection pass.
  private updateScrollState() {
    const row = this.rowRef?.nativeElement;
    if (!row) return;
    const canLeft = row.scrollLeft > 4;
    const canRight = row.scrollLeft < row.scrollWidth - row.clientWidth - 4;
    if (this.prevBtnRef) this.prevBtnRef.nativeElement.style.display = canLeft ? 'flex' : 'none';
    if (this.nextBtnRef) this.nextBtnRef.nativeElement.style.display = canRight ? 'flex' : 'none';
  }

  scroll(dir: number) {
    const row = this.rowRef.nativeElement;
    const delta = dir * row.clientWidth * 0.8;
    const max = row.scrollWidth - row.clientWidth;
    const target = Math.min(Math.max(row.scrollLeft + delta, 0), max);
    this.animateScrollTo(row, target);
  }

  private animateScrollTo(el: HTMLElement, target: number, duration = 400) {
    const start = el.scrollLeft;
    const change = target - start;
    if (change === 0) return;
    // Menos movimento: pula direto pro destino em vez de deslizar.
    if (prefereMenosMovimento()) { el.scrollLeft = target; return; }
    const startTime = performance.now();
    const ease = (t: number) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);
    const step = (now: number) => {
      const progress = Math.min((now - startTime) / duration, 1);
      el.scrollLeft = start + change * ease(progress);
      if (progress < 1) requestAnimationFrame(step);
    };
    requestAnimationFrame(step);
  }

  isDlc(deal: DealCardView): boolean {
    return resolveDlc(deal.title, deal.isDlc);
  }

  /** Preco "de" riscado so quando ele e maior que o atual: lancamento sem desconto mostra so o preco. */
  temPrecoAnterior(deal: DealCardView): boolean {
    return deal.regularPrice != null && Number(deal.regularPrice) > Number(deal.price);
  }

  private readonly moeda = inject(Moeda);

  formatPrice(price: number | string | null): string {
    const n = Number(price);
    if (price == null || isNaN(n)) return '—';
    return this.moeda.formatar(n);
  }
  storeLogo(storeName?: string | null): string {
    return storeBrand(storeName).logo;
  }

  platforms(storeName?: string | null, url?: string | null): PlatformBrand[] {
    return storePlatforms(storeName, url);
  }
}
