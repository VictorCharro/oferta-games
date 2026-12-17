import { NgModule } from '@angular/core';
import { RouterModule, Routes } from '@angular/router';
import { Home } from './pages/home/home';
import { Catalog } from './pages/catalog/catalog';
import { BestSellers } from './pages/best-sellers/best-sellers';
import { Search } from './pages/search/search';
import { FreeGames } from './pages/free-games/free-games';
import { Favorites } from './pages/favorites/favorites';
import { NotFound } from './pages/not-found/not-found';
import { authGuard } from './guards/auth.guard';
import { adminGuard } from './guards/admin.guard';

// As paginas mais pesadas usam loadComponent pra sair do bundle inicial: antes todo visitante
// baixava as 14 paginas so pra abrir a Home, incluindo /admin/coleta (usavel por um unico UID).
// As leves (Home, Catalogo, Busca...) continuam eager porque sao o caminho comum de entrada e
// separa-las custaria uma requisicao a mais sem economia relevante.
const rotasDoSite: Routes = [
  { path: '', component: Home },
  { path: 'catalogo', component: Catalog },
  { path: 'promocoes', redirectTo: 'catalogo', pathMatch: 'full' },
  { path: 'mais-vendidos', component: BestSellers },
  { path: 'jogo/:slug', loadComponent: () => import('./pages/game-detail/game-detail').then(m => m.GameDetail) },
  { path: 'busca', component: Search },
  { path: 'gratuitos', component: FreeGames },
  { path: 'login', loadComponent: () => import('./pages/login/login').then(m => m.Login) },
  // Login por e-mail e senha desligado em 17/12/2026 (so Google e Discord): link antigo de
  // "esqueci minha senha" cai no login.
  { path: 'redefinir-senha', redirectTo: 'login', pathMatch: 'full' },
  { path: 'privacidade', data: { tipo: 'privacidade' }, loadComponent: () => import('./pages/legal/legal').then(m => m.Legal) },
  { path: 'termos', data: { tipo: 'termos' }, loadComponent: () => import('./pages/legal/legal').then(m => m.Legal) },
  { path: 'contato', loadComponent: () => import('./pages/contato/contato').then(m => m.Contato) },
  { path: 'perfil', canActivate: [authGuard], loadComponent: () => import('./pages/profile/profile').then(m => m.Profile) },
  { path: 'perfil/blocos', canActivate: [authGuard], loadComponent: () => import('./pages/editar-blocos/editar-blocos').then(m => m.EditarBlocos) },
  { path: 'configuracoes', canActivate: [authGuard], loadComponent: () => import('./pages/settings/settings').then(m => m.Settings) },
  { path: 'monitorados', canActivate: [authGuard], component: Favorites },
  { path: 'admin/coleta', canActivate: [adminGuard], loadComponent: () => import('./pages/admin-coleta/admin-coleta').then(m => m.AdminColeta) },
  { path: 'favoritos', redirectTo: 'monitorados', pathMatch: 'full' },
  { path: ':handle', loadComponent: () => import('./pages/public-profile/public-profile').then(m => m.PublicProfile) },
  { path: '**', component: NotFound },
];

/**
 * Copia das rotas sob "en" (16/10/2026, ver i18n/idioma.ts). NAO e por onde a navegacao em ingles
 * passa: nas paginas "/en/..." o APP_BASE_HREF vira "/en" e o Router enxerga "/catalogo", usando as
 * rotas normais. Existe porque o servidor do Angular confere no build que cada rota de
 * app.routes.server.ts (ex.: "en/catalogo") existe aqui, e e por esta arvore que ele casa a
 * requisicao "/en/..." com o modo de renderizacao e o cache certos. Vem antes de ":handle", senao
 * "/en" seria lido como o perfil de alguem chamado "en".
 */
const routes: Routes = [
  { path: 'en', children: rotasDoSite },
  ...rotasDoSite,
];

@NgModule({
  imports: [RouterModule.forRoot(routes, { scrollPositionRestoration: 'top' })],
  exports: [RouterModule]
})
export class AppRoutingModule { }
