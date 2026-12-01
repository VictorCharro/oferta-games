import { miniaturaSteam, srcsetCapturaSteam } from './miniatura-steam';

const COMPLETA =
  'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1145360/ss_c0fed447426b69981cf1721756acf75369801b31.1920x1080.jpg?t=1758127023';

describe('miniaturaSteam', () => {
  it('troca o tamanho da captura da Steam e mantem o parametro de versao', () => {
    expect(miniaturaSteam(COMPLETA, '116x65')).toBe(
      'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1145360/ss_c0fed447426b69981cf1721756acf75369801b31.116x65.jpg?t=1758127023');
    expect(miniaturaSteam(COMPLETA, '600x338')).toContain('.600x338.jpg?t=1758127023');
  });

  it('deixa passar URL que nao e captura da Steam', () => {
    const capa = 'https://assets.isthereanydeal.com/abc/banner400.jpg?t=1';
    expect(miniaturaSteam(capa, '116x65')).toBe(capa);
    expect(miniaturaSteam('', '600x338')).toBe('');
  });

  it('nao mexe em captura que ja esta num tamanho menor', () => {
    const pequena = COMPLETA.replace('1920x1080', '600x338');
    expect(miniaturaSteam(pequena, '116x65')).toBe(pequena);
  });
});

describe('srcsetCapturaSteam', () => {
  it('monta o srcset com a de 600 e a original', () => {
    expect(srcsetCapturaSteam(COMPLETA)).toBe(`${miniaturaSteam(COMPLETA, '600x338')} 600w, ${COMPLETA} 1920w`);
  });

  it('devolve null quando nao e captura da Steam', () => {
    expect(srcsetCapturaSteam('https://exemplo.com/a.jpg')).toBeNull();
  });
});
