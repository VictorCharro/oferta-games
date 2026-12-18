// E-mail publico de contato do site, usado na Politica de Privacidade e nos Termos (canal do
// titular pra exercer direitos da LGPD). Vazio = as paginas escondem a linha do e-mail e orientam
// a usar Configuracoes. Hoje e um Gmail provisorio (o mesmo do SMTP): trocar por
// contato@<dominio> na migracao pro dominio proprio (issue #19).
export const EMAIL_CONTATO = 'ofertagamescontato@gmail.com';

// Responsavel pelo site (controlador dos dados na LGPD, art. 9º): nome da pessoa ou da empresa (com
// CNPJ, se houver), como deve aparecer na Politica e nos Termos. Vazio = os textos dizem "projeto
// independente mantido por pessoa fisica", sem nome. Pessoa fisica, sem CNPJ (dono, 17/12/2026); CPF nao vai pro site.
export const RESPONSAVEL_LEGAL = 'Victor Charro';

// Data da ultima revisao dos textos legais (AAAA-MM-DD). Mudou o texto, muda aqui. A pagina formata
// no idioma de quem le ("15 de setembro de 2026" / "September 15, 2026").
export const REVISAO_TEXTOS_LEGAIS = '2026-12-17';
