import { build } from 'esbuild';
import { mkdir, copyFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
const output = new URL('../optifacotry-api/target/generated-resources/frontend/static/monitoreo/', import.meta.url);
await mkdir(output, { recursive: true });
await build({ entryPoints: [fileURLToPath(new URL('src/main.jsx', import.meta.url))],
  bundle: true, minify: true, sourcemap: false, outfile: fileURLToPath(new URL('app.js', output)),
  define: { 'process.env.NODE_ENV': '"production"' }, jsx: 'automatic', legalComments: 'eof' });
await copyFile(new URL('index.html', import.meta.url), new URL('index.html', output));
console.log('Vista React compilada en /monitoreo/');
