import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { readPackageVersion } from './scripts/lib/version.mjs';

const root = fileURLToPath(new URL('.', import.meta.url));
const entry = (p: string) => fileURLToPath(new URL(p, import.meta.url));

/**
 * Injects package.json's version into dist/manifest.json after Vite copies the
 * public directory. public/manifest.json keeps the "0.0.0" placeholder so the
 * version is managed in exactly one place.
 */
function manifestVersionPlugin(): Plugin {
  return {
    name: 'tabpilot-manifest-version',
    apply: 'build',
    closeBundle() {
      const version = readPackageVersion(root);
      const manifestPath = entry('dist/manifest.json');
      const manifest = JSON.parse(readFileSync(manifestPath, 'utf8')) as Record<string, unknown>;
      manifest.version = version;
      writeFileSync(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`);
    },
  };
}

export default defineConfig({
  root,
  plugins: [react(), tailwindcss(), manifestVersionPlugin()],
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    // Chrome 116+ is the floor declared in the manifest.
    target: 'chrome116',
    // No inline script injection: MV3 CSP forbids it and Chrome 116 supports
    // modulepreload natively anyway.
    modulePreload: { polyfill: false },
    rollupOptions: {
      input: {
        popup: entry('popup.html'),
        options: entry('options.html'),
        background: entry('src/background/service-worker.ts'),
      },
      output: {
        entryFileNames: (chunk) =>
          chunk.name === 'background' ? 'background.js' : 'assets/[name]-[hash].js',
        chunkFileNames: 'assets/[name]-[hash].js',
        assetFileNames: 'assets/[name]-[hash][extname]',
      },
    },
  },
});
