import { describe, expect, it } from 'vitest';
import type { GameDetails } from '../../services/game';
import { resumoDoJogo, textoDoSobre, trechoDescricao } from './sobre-jogo';

function detalhes(parcial: Partial<GameDetails> = {}): GameDetails {
  return {
    descricao: null, generos: [], desenvolvedores: [], publicadoras: [], dataLancamento: null, screenshots: [],
    notaReviews: null, reviewsPositivas: null, reviewsNegativas: null, trailerUrl: null, trailerThumbnail: null,
    sobreCompleto: null, destaques: [], categorias: [], requisitosMinimos: null, requisitosRecomendados: null,
    ...parcial,
  };
}

describe('trechoDescricao', () => {
  it('devolve o texto inteiro quando cabe, sem tags nem quebras de linha', () => {
    expect(trechoDescricao('<b>Um</b>   jogo\n\nde  teste', 100)).toBe('Um jogo de teste');
  });

  it('corta numa palavra, tira pontuacao do fim e poe reticencias', () => {
    expect(trechoDescricao('Uma aventura enorme, cheia de segredos para descobrir', 30)).toBe('Uma aventura enorme, cheia de…');
  });

  it('corta seco quando nao ha espaco perto do limite', () => {
    expect(trechoDescricao('a'.repeat(50), 20)).toBe('a'.repeat(20) + '…');
  });

  it('texto vazio ou ausente vira vazio', () => {
    expect(trechoDescricao(null, 50)).toBe('');
    expect(trechoDescricao('   ', 50)).toBe('');
  });
});

describe('textoDoSobre', () => {
  const curtaBoa = 'Uma descricao curta da Steam com bastante conteudo para valer como texto da pagina.';

  it('prefere a descricao curta quando tem tamanho de texto de verdade', () => {
    expect(textoDoSobre(detalhes({ descricao: curtaBoa, sobreCompleto: 'Outro texto' }), 500)).toBe(curtaBoa);
  });

  it('cai pro comeco da descricao completa quando a curta e curta demais', () => {
    expect(textoDoSobre(detalhes({ descricao: 'Curta', sobreCompleto: 'Texto completo e bem maior que a curta.' }), 500))
      .toBe('Texto completo e bem maior que a curta.');
  });

  it('sem detalhes ou sem texto devolve vazio', () => {
    expect(textoDoSobre(null, 500)).toBe('');
    expect(textoDoSobre(detalhes(), 500)).toBe('');
  });
});

describe('resumoDoJogo', () => {
  it('monta a frase com generos, desenvolvedora e lancamento', () => {
    const d = detalhes({ generos: ['Ação', 'Casual', 'Indie', 'RPG'], desenvolvedores: ['Digital Melody', 'Outra'], dataLancamento: '14/jun./2019' });
    expect(resumoDoJogo('Diggerman', d)).toBe('Diggerman é um jogo de Ação, Casual, Indie, desenvolvido por Digital Melody, lançado em 14/jun./2019.');
  });

  it('usa so o que existe', () => {
    expect(resumoDoJogo('X', detalhes({ dataLancamento: '2020' }))).toBe('X é um jogo, lançado em 2020.');
    expect(resumoDoJogo('X', detalhes({ generos: ['Ação'] }))).toBe('X é um jogo de Ação.');
  });

  it('sem nenhum dado nao repete o titulo', () => {
    expect(resumoDoJogo('X', detalhes())).toBe('');
    expect(resumoDoJogo('X', null)).toBe('');
  });
});
