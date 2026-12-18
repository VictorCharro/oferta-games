import { describe, expect, it, vi } from 'vitest';
import { Profile } from './profile';

function criar(perfil: unknown) {
  const p = Object.create(Profile.prototype) as Profile;
  const salvar = vi.fn(async () => {});
  Object.assign(p, { perfisService: { proprio: async () => perfil, salvar } });
  return { p, salvar };
}
const base = { handle: 'vfulls', nomeExibicao: 'vfulls#0', bio: 'oi', publico: true, mostrarHoras: false, mostrarConquistas: true, mostrarBiblioteca: true, mostrarFavoritos: true, mostrarAtividades: false, mostrarColecoes: true };

describe('Profile.atualizarNomePublico', () => {
  it('troca so o nome publico e mantém handle, bio e privacidade', async () => {
    const { p, salvar } = criar(base);
    await p.atualizarNomePublico('VFulls');
    expect(salvar).toHaveBeenCalledWith({ ...base, nomeExibicao: 'VFulls' });
  });
  it('sem perfil com handle ou com o mesmo nome, nao grava', async () => {
    const a = criar({ ...base, handle: null }); await a.p.atualizarNomePublico('X'); expect(a.salvar).not.toHaveBeenCalled();
    const b = criar(base); await b.p.atualizarNomePublico('vfulls#0'); expect(b.salvar).not.toHaveBeenCalled();
  });
});
