import { GameDetail } from './game-detail';
import { semTraducao } from '../../i18n/traducao';
import { of } from 'rxjs';
import { afterEach, vi } from 'vitest';

// Object.create(prototype) evita passar pelo construtor (que precisa de ~9 dependencias via DI);
// so testa a logica pura do rotulo do botao de refresh (cooldown adicionado em 10/08/2026).
function criarInstanciaParcial(refreshing: boolean, cooldownSegundos: number): GameDetail {
  const instancia = Object.create(GameDetail.prototype) as GameDetail;
  instancia.refreshing = refreshing;
  instancia.cooldownSegundos = cooldownSegundos;
  // Campo pulado pelo Object.create: traducao em portugues (a padrao).
  Object.assign(instancia, { i18n: { t: semTraducao } });
  return instancia;
}

describe('GameDetail.rotuloBotaoRefresh', () => {
  it('avisa sobre falha regional em vez de anunciar sucesso completo', () => {
    const gd = criarInstanciaParcial(false, 0);
    const avisos = { info: vi.fn(), sucesso: vi.fn(), erro: vi.fn() };
    Object.assign(gd, {
      game: { slug: 'base', offers: [] },
      gameService: { refreshGame: () => of({ ok: true, updated: 1, regioesPendentes: ['US'] }), getGame: () => of({ offers: [] }) },
      avisos, cdr: { detectChanges() {} },
      limparMudancas() {}, iniciarCooldown() {}, mostrarMudancas() {}, carregarHistoricoPrecos() {},
    });
    gd.refresh();
    expect(avisos.info).toHaveBeenCalledWith(expect.stringContaining('Atualização parcial'));
    expect(avisos.sucesso).not.toHaveBeenCalled();
    expect(gd.refreshing).toBe(false);
  });
  it('mostra "Atualizando..." enquanto a requisição está em andamento', () => {
    const gd = criarInstanciaParcial(true, 0);
    expect(gd.rotuloBotaoRefresh).toBe('Atualizando...');
  });

  it('mostra o texto padrão quando não há cooldown nem requisição em andamento', () => {
    const gd = criarInstanciaParcial(false, 0);
    expect(gd.rotuloBotaoRefresh).toBe('Atualizar preços');
  });

  it('mostra a contagem regressiva no formato m:ss durante o cooldown', () => {
    expect(criarInstanciaParcial(false, 300).rotuloBotaoRefresh).toBe('Aguarde 5:00');
    expect(criarInstanciaParcial(false, 65).rotuloBotaoRefresh).toBe('Aguarde 1:05');
    expect(criarInstanciaParcial(false, 9).rotuloBotaoRefresh).toBe('Aguarde 0:09');
  });

  it('prioriza "Atualizando..." mesmo se por algum motivo houver cooldown residual', () => {
    const gd = criarInstanciaParcial(true, 120);
    expect(gd.rotuloBotaoRefresh).toBe('Atualizando...');
  });
});

describe('GameDetail.compartilharPorCanal', () => {
  afterEach(() => {
    delete window.umami;
  });

  it('registra o canal escolhido e fecha o menu', () => {
    const track = vi.fn();
    window.umami = { track };
    const gd = criarInstanciaParcial(false, 0);
    Object.assign(gd, { menuCompartilharAberto: true, cdr: { detectChanges() {} } });

    gd.compartilharPorCanal('telegram');

    expect(track).toHaveBeenCalledWith('compartilhou-jogo', { canal: 'telegram' });
    expect(gd.menuCompartilharAberto).toBe(false);
  });
});

describe('GameDetail.modoJogo', () => {
  const comCategorias = (categorias: string[]) => {
    const instancia = criarInstanciaParcial(false, 0);
    Object.assign(instancia, { detalhes: { categorias } });
    return instancia.modoJogo;
  };

  it('reconhece as categorias da Steam em portugues e em ingles', () => {
    expect(comCategorias(['Um jogador', 'Conquistas Steam'])).toBe('Um jogador');
    expect(comCategorias(['Single-player', 'Online PvP'])).toBe('Um jogador e multiplayer');
    expect(comCategorias(['Multijogador', 'Cooperativo'])).toBe('Multiplayer');
    expect(comCategorias(['Nuvem Steam'])).toBeNull();
  });
});
