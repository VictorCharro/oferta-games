import { describe, expect, it } from 'vitest';
import { BehaviorSubject } from 'rxjs';
import { AuthService, CHAVE_NOME_PERSONALIZADO } from './auth';


function criar(user: unknown, nomeDoPerfil: string | null = null) {
  const auth = Object.create(AuthService.prototype) as AuthService;
  Object.assign(auth, {
    _user: new BehaviorSubject(user),
    nomeConferido: new Set<string>(),
    perfis: { proprio: async () => ({ nomeExibicao: nomeDoPerfil }) },
  });
  return auth;
}

describe('AuthService.displayName', () => {
  // O bug: login pelo Discord regrava `name` ("vfulls#0") e o apelido editado sumia.
  it('nome editado vence o do provedor regravado no login', () => {
    const auth = criar({ email: 'a@b.com', user_metadata: { name: 'vfulls#0', [CHAVE_NOME_PERSONALIZADO]: 'VFulls' } });
    expect(auth.displayName).toBe('VFulls');
  });

  it('sem nome editado usa o do provedor, depois o e-mail', () => {
    expect(criar({ email: 'a@b.com', user_metadata: { name: 'vfulls#0' } }).displayName).toBe('vfulls#0');
    expect(criar({ email: 'a@b.com', user_metadata: {} }).displayName).toBe('a');
  });

  it('deslogado fica vazio', () => {
    expect(criar(null).displayName).toBe('');
  });
});
