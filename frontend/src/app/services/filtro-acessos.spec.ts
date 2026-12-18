import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it, vi } from 'vitest';

const CODIGO = readFileSync(join(process.cwd(), 'public/filtro-acessos.js'), 'utf-8');
const CHROME = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/150 Safari/537.36';
const LINUX = 'Mozilla/5.0 (X11; Linux x86_64) Chrome/150 Safari/537.36';

function carregar(
  nav: { userAgent?: string; language?: string; webdriver?: boolean },
  tela = '1920x1080',
  chegada: { caminho?: string; busca?: string; referrer?: string } = {},
  consentimento: 'todos' | 'essenciais' | null = 'todos',
) {
  // Escolha do aviso de cookies, como o ConsentimentoService grava (src/app/services/consentimento.ts).
  let escolha = consentimento;
  const localStorage = {
    getItem: (chave: string) =>
      chave === 'oferta-games-consentimento' && escolha
        ? JSON.stringify({ escolha, versao: 1, em: '2026-12-17T00:00:00Z' })
        : null,
  };
  const [width, height] = tela.split('x').map(Number);
  type Evento = { isTrusted?: boolean; type?: string; detail?: string };
  const registrados: Record<string, (e: Evento) => void> = {};
  const track = vi.fn();
  const janela = {
    umami: { track },
    localStorage,
    addEventListener: (nome: string, f: (e: Evento) => void) =>
      (registrados[nome] = f),
    removeEventListener: (nome: string) => delete registrados[nome],
  } as Record<string, unknown>;
  new Function('window', 'navigator', 'screen', 'location', 'document', CODIGO)(
    janela,
    { userAgent: CHROME, language: 'pt-BR', webdriver: false, ...nav },
    { width, height },
    { pathname: chegada.caminho ?? '/', search: chegada.busca ?? '' },
    { referrer: chegada.referrer ?? '', visibilityState: 'visible' },
  );
  const filtrar = janela['filtrarAcesso'] as (tipo: string, dados: object) => object | false;
  const agir = (type: string, isTrusted = true) => registrados[type]?.({ type, isTrusted });
  const escolher = (nova: 'todos' | 'essenciais') => {
    escolha = nova;
    registrados['oferta-games:consentimento']?.({ detail: nova });
  };
  return { envia: () => filtrar('event', { url: '/' }) !== false, agir, track, escolher };
}

describe('filtro de acessos do Umami', () => {
  it('conta na hora a visita em portugues ou com origem, mesmo sem nenhuma acao', () => {
    expect(carregar({}).envia()).toBe(true);
    expect(carregar({ userAgent: LINUX, language: 'pt-BR' }).envia()).toBe(true);
    expect(carregar({ userAgent: 'Mozilla/5.0 (Linux; Android 10; CUBOT P40)' }).envia()).toBe(true);
    const en = { language: 'en-US' };
    const referrer = 'https://chatgpt.com/';
    expect(carregar(en, '1920x1080', { caminho: '/en/jogo/hades', referrer }).envia()).toBe(true);
    expect(carregar(en, '1920x1080', { busca: '?utm_source=chatgpt.com' }).envia()).toBe(true);
  });

  it('nunca conta automacao nem robo declarado', () => {
    expect(carregar({ webdriver: true }).envia()).toBe(false);
    expect(carregar({ userAgent: 'Mozilla/5.0 compatible; Claude-SearchBot/1.0' }).envia()).toBe(false);
    expect(carregar({ userAgent: 'Mozilla/5.0 HeadlessChrome/150' }).envia()).toBe(false);
  });

  it('visita sem origem fora do portugues, ou perfil de robo, so conta apos clique, toque ou tecla', () => {
    for (const [userAgent, language, tela] of [
      [CHROME, 'en-US', '1920x1080'],
      [CHROME, 'en', '1600x1600'],
      [LINUX, 'en-US', '1920x1080'],
      [CHROME, 'en-US', '1280x1200'],
      [CHROME, 'zh-CN', '1600x1600'],
    ]) {
      for (const acao of ['pointerdown', 'touchstart', 'keydown']) {
        const { envia, agir, track } = carregar({ userAgent, language }, tela);
        expect(envia()).toBe(false);
        agir(acao, false);
        expect(envia()).toBe(false);
        agir(acao);
        expect(track).toHaveBeenCalledTimes(1);
        expect(envia()).toBe(true);
      }
    }
  });

  it('mouse ou rolagem so valem depois de 15 s na pagina', () => {
    vi.useFakeTimers();
    try {
      const cedo = carregar({ language: 'en-US' });
      expect(cedo.envia()).toBe(false);
      cedo.agir('pointermove');
      cedo.agir('wheel');
      vi.advanceTimersByTime(14_000);
      expect(cedo.envia()).toBe(false);
      vi.advanceTimersByTime(1_000);
      expect(cedo.track).toHaveBeenCalledTimes(1);

      const parado = carregar({ language: 'en-US' });
      expect(parado.envia()).toBe(false);
      vi.advanceTimersByTime(20_000);
      expect(parado.envia()).toBe(false);
      parado.agir('wheel');
      expect(parado.envia()).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('sem aceitar as estatisticas no aviso de cookies, nada vai pro Umami', () => {
    const semEscolha = carregar({}, '1920x1080', {}, null);
    expect(semEscolha.envia()).toBe(false);
    expect(semEscolha.track).not.toHaveBeenCalled();

    const essencial = carregar({}, '1920x1080', {}, 'essenciais');
    expect(essencial.envia()).toBe(false);
    essencial.escolher('essenciais');
    expect(essencial.track).not.toHaveBeenCalled();
  });

  it('ao aceitar, manda a visita retida da pagina atual e passa a contar', () => {
    const visita = carregar({}, '1920x1080', {}, null);
    expect(visita.envia()).toBe(false);
    visita.escolher('todos');
    expect(visita.track).toHaveBeenCalledTimes(1);
    expect(visita.envia()).toBe(true);
  });

  it('aceitar nao libera robo', () => {
    const robo = carregar({ webdriver: true }, '1920x1080', {}, null);
    expect(robo.envia()).toBe(false);
    robo.escolher('todos');
    expect(robo.envia()).toBe(false);
  });
});
