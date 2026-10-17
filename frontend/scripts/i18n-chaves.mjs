// Ferramenta de i18n (16/10/2026): lista as chaves de traducao usadas no app e confere o dicionario.
//
//   node scripts/i18n-chaves.mjs verificar   -> falha se algum texto do app nao tem traducao em ingles
//   node scripts/i18n-chaves.mjs faltando    -> imprime so as chaves faltando (pra traduzir)
//   node scripts/i18n-chaves.mjs suspeitas   -> chaves com cara de codigo (envolvidas por engano)
//
// Chave = texto em portugues usado como "'texto' | t" nos templates ou t('texto') / t(`texto`) no
// TypeScript (ver src/app/i18n/traducao.ts). O dicionario e src/app/i18n/en.ts.
import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const RAIZ = fileURLToPath(new URL('../src/app/', import.meta.url));

function arquivos(dir) {
  return readdirSync(dir, { withFileTypes: true }).flatMap(e =>
    e.isDirectory() ? arquivos(join(dir, e.name)) : [join(dir, e.name)]);
}

const desescapar = s => s.replace(/\\(['\\n])/g, (_, c) => (c === 'n' ? '\n' : c));

export function chavesUsadas() {
  const usos = new Map();
  const registrar = (chave, onde) => {
    if (!usos.has(chave)) usos.set(chave, []);
    usos.get(chave).push(onde);
  };
  for (const arq of arquivos(RAIZ)) {
    if (arq.endsWith('.spec.ts') || arq.includes(`${'i18n'}`)) continue;
    const texto = readFileSync(arq, 'utf8');
    if (arq.endsWith('.html')) {
      for (const m of texto.matchAll(/'((?:[^'\\]|\\.)*)'\s*\|\s*t\b/g)) registrar(desescapar(m[1]), arq);
    } else if (arq.endsWith('.ts')) {
      for (const m of texto.matchAll(/\bt\(\s*'((?:[^'\\]|\\.)*)'/g)) registrar(desescapar(m[1]), arq);
    }
  }
  return usos;
}

async function dicionario() {
  const fonte = readFileSync(join(RAIZ, 'i18n', 'en.ts'), 'utf8');
  const chaves = new Set();
  for (const m of fonte.matchAll(/^\s*'((?:[^'\\]|\\.)*)'\s*:/gm)) chaves.add(desescapar(m[1]));
  for (const m of fonte.matchAll(/^\s*"((?:[^"\\]|\\.)*)"\s*:/gm)) chaves.add(m[1].replace(/\\"/g, '"'));
  return chaves;
}

const modo = process.argv[2] ?? 'verificar';
const usos = chavesUsadas();

if (modo === 'suspeitas') {
  for (const [chave, onde] of usos) {
    if (/[="<>&|?()[\]]|=>|\b(true|false|null|undefined)\b/.test(chave)) console.log(`${onde[0]}: ${chave}`);
  }
} else {
  const dic = await dicionario();
  const faltando = [...usos.keys()].filter(c => !dic.has(c));
  if (modo === 'faltando') {
    for (const c of faltando) console.log(c);
  } else {
    console.log(`${usos.size} textos traduziveis, ${faltando.length} sem traducao em ingles.`);
    for (const c of faltando.slice(0, 50)) console.log(`  falta: ${c}  (${usos.get(c)[0]})`);
    if (faltando.length) process.exit(1);
  }
}
