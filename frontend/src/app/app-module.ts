import { ErrorHandler, LOCALE_ID, NgModule, inject, provideAppInitializer, provideBrowserGlobalErrorListeners } from '@angular/core';
import { RelatorErros } from './configuracao/relator-erros';
import { BrowserModule, provideClientHydration } from '@angular/platform-browser';
import { APP_BASE_HREF, CommonModule, registerLocaleData } from '@angular/common';
import localePt from '@angular/common/locales/pt';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { tokenSsrInterceptor } from './configuracao/token-ssr';
import { FormsModule } from '@angular/forms';
import { DragDropModule } from '@angular/cdk/drag-drop';

import { AppRoutingModule } from './app-routing-module';
import { App } from './app';
import { Sidebar } from './components/sidebar/sidebar';
import { Topbar } from './components/topbar/topbar';
import { MenuPrincipal } from './components/menu-principal/menu-principal';
import { Rodape } from './components/rodape/rodape';
import { GameCard } from './components/game-card/game-card';
import { DealsCarousel } from './components/deals-carousel/deals-carousel';
import { LoadError } from './components/load-error/load-error';
import { PriceHistoryChart } from './components/price-history-chart/price-history-chart';
import { MedidorPreco } from './components/medidor-preco/medidor-preco';
import { BotaoMonitorar } from './components/botao-monitorar/botao-monitorar';
import { MonitoredDealsCarousel } from './components/monitored-deals-carousel/monitored-deals-carousel';
import { MonitoredGameCard } from './components/monitored-game-card/monitored-game-card';
import { Home } from './pages/home/home';
import { Catalog } from './pages/catalog/catalog';
import { BestSellers } from './pages/best-sellers/best-sellers';
import { Search } from './pages/search/search';
import { FreeGames } from './pages/free-games/free-games';
import { Favorites } from './pages/favorites/favorites';
import { NotFound } from './pages/not-found/not-found';
import { FadeImagem } from './diretivas/fade-imagem';
import { Avisos } from './components/avisos/avisos';
import { AvisoCookies } from './components/aviso-cookies/aviso-cookies';
import { AceiteTermos } from './components/aceite-termos/aceite-termos';
import { SeletorRegiao } from './components/seletor-regiao/seletor-regiao';
import { IDIOMA, baseDoIdioma, localeDoIdioma } from './i18n/idioma';
import { Traducao, TraduzirPipe } from './i18n/traducao';
import { ReusoDeRotas } from './i18n/moeda';
import { RouteReuseStrategy } from '@angular/router';

// Numeros e datas dos pipes (| number, | date) no formato brasileiro: "4.997" e nao "4,997", nota
// "4,5" e nao "4.5". Sem isto o Angular usa en-US, e isso aparecia na pagina do jogo (contagem de
// reviews) e no admin. Precos nao dependem disto: sao formatados a mao com toLocaleString('pt-BR').
// Fica aqui, e nao no main.ts, porque o AppServerModule importa este modulo: vale no SSR tambem.
registerLocaleData(localePt);

// As paginas pesadas nao aparecem aqui de proposito: sao standalone e entram por
// loadComponent nas rotas (ver app-routing-module). Declarar qualquer uma delas de volta faz
// ela voltar pro bundle inicial de todo visitante, desfazendo o lazy loading.
@NgModule({
  declarations: [
    App,
    Sidebar,
    Topbar,
    MenuPrincipal,
    Rodape,
    DealsCarousel,
    LoadError,
    MonitoredDealsCarousel,
    MonitoredGameCard,
    Home,
    Catalog,
    BestSellers,
    Search,
    FreeGames,
    Favorites,
    NotFound,
  ],
  // GameCard e PriceHistoryChart sao standalone (usados tanto pelas paginas lazy quanto pelas
  // declaradas aqui), entao entram como import, nao como declaration.
  imports: [BrowserModule, CommonModule, AppRoutingModule, FormsModule, DragDropModule,
    GameCard, PriceHistoryChart, MedidorPreco, BotaoMonitorar, FadeImagem, Avisos, AvisoCookies, AceiteTermos, TraduzirPipe, SeletorRegiao],
  providers: [
    // Idioma vem da URL ("/en/..." = ingles; ver i18n/idioma.ts). Os tres abaixo derivam dele:
    // formato de numero/data, prefixo dos links internos e o dicionario carregado antes da 1a tela.
    { provide: LOCALE_ID, useFactory: () => localeDoIdioma(inject(IDIOMA)) },
    { provide: APP_BASE_HREF, useFactory: () => baseDoIdioma(inject(IDIOMA)) },
    provideAppInitializer(() => inject(Traducao).carregar()),
    // Trocar a moeda recria a pagina aberta pra ela buscar os precos de novo (ver i18n/moeda.ts).
    { provide: RouteReuseStrategy, useExisting: ReusoDeRotas },
    provideBrowserGlobalErrorListeners(),
    { provide: ErrorHandler, useClass: RelatorErros },
    // Sem withEventReplay (20/10/2026): ele injeta scripts inline no HTML do SSR e a CSP (script-src
    // 'self', #41) os bloqueia. So perde a repeticao de clique dado antes da hidratacao.
    provideClientHydration(),
    provideHttpClient(withFetch(), withInterceptors([tokenSsrInterceptor])),
  ],
  bootstrap: [App],
})
export class AppModule {}
