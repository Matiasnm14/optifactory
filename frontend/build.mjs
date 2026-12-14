import { build } from 'esbuild';
import { mkdir, copyFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
const root = new URL('../optifacotry-api/target/generated-resources/frontend/static/', import.meta.url);
const pages = [
  { path: 'monitoreo', entry: 'src/main.jsx', template: 'index.html' },
  { path: 'acceso', entry: 'src/login.jsx', template: 'login.html' },
];

await Promise.all(pages.map(async ({ path, entry, template }) => {
  const output = new URL(`${path}/`, root);
  await mkdir(output, { recursive: true });
  await build({ entryPoints: [fileURLToPath(new URL(entry, import.meta.url))],
    bundle: true, minify: true, sourcemap: false, outfile: fileURLToPath(new URL('app.js', output)),
    define: { 'process.env.NODE_ENV': '"production"' }, jsx: 'automatic', legalComments: 'eof' });
  await copyFile(new URL(template, import.meta.url), new URL('index.html', output));
}));
console.log('Vistas React compiladas en /monitoreo/ y /acceso/');
