import { PublicProfile } from './public-profile';

describe('listas derivadas do perfil', () => {
  it('reutiliza busca/ordenacao de 2000 jogos e limita os cards exibidos', () => {
    const perfil = Object.create(PublicProfile.prototype) as PublicProfile;
    perfil.librarySearch = '';
    perfil.libraryOrder = 'tempo';
    perfil.libraryPlatformFilter = 'todos';
    perfil.profile = { biblioteca: Array.from({ length: 2000 }, (_, i) => ({ appId: i, titulo: `Jogo ${i}`, minutosJogadas: i, plataforma: 'steam' })) } as any;
    const inicio = performance.now();
    const lista = perfil.libraryGames;
    for (let i = 0; i < 1000; i++) expect(perfil.libraryGames).toBe(lista);
    console.info(`Biblioteca 2000 jogos, ordenacao + 1000 leituras: ${(performance.now() - inicio).toFixed(1)}ms`);
    expect(perfil.libraryVisibleGames.length).toBe(60);
    const primeiraPagina = perfil.libraryVisibleGames;
    expect(perfil.libraryVisibleGames).toBe(primeiraPagina);
    perfil.mostrarMaisBiblioteca();
    expect(perfil.libraryVisibleGames.length).toBe(120);
    perfil.librarySearch = 'Jogo 1999';
    expect(perfil.libraryGames.length).toBe(1);
    expect(perfil.libraryVisibleGames.length).toBe(1);
    perfil.librarySearch = '';
    expect(perfil.libraryVisibleGames.length).toBe(60);
    perfil.libraryPlatformFilter = 'xbox';
    expect(perfil.libraryGames).toEqual([]);
  });
  it('reutiliza os platinados e recalcula quando a biblioteca e substituida', () => {
    const perfil = Object.create(PublicProfile.prototype) as PublicProfile;
    const jogo = { appId: 1, minutosJogadas: 60, conquistasTotal: 5, conquistasDesbloqueadas: 5 };
    perfil.profile = { biblioteca: [jogo] } as any;
    const primeira = perfil.platinumGames;
    expect(perfil.platinumGames).toBe(primeira);
    perfil.profile!.biblioteca = [];
    expect(perfil.platinumGames).toEqual([]);
    expect(perfil.platinumGames).not.toBe(primeira);
  });
});
