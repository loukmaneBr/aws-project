import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import resolveConfig from 'tailwindcss/resolveConfig.js';
import tailwindConfig from './tailwind.config.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

/**
 * Exposes what JavaScript needs from tailwind.config.js as `virtual:tailwind-colors`: the school theme presets
 * (real hex values, because a school's colour is turned into a shade scale at runtime).
 * Brand, status and neutral colours are CSS variables — charts reference them as rgb(var(--…)), which is also how
 * they follow the dark scheme — so they are not duplicated here. Resolving at build time keeps Tailwind's
 * Node-only code out of the bundle.
 */
function tailwindColors() {
  const id = 'virtual:tailwind-colors';
  const resolvedId = `\0${id}`;
  return {
    name: 'aulara:tailwind-colors',
    resolveId: (source) => (source === id ? resolvedId : null),
    load(source) {
      if (source !== resolvedId) return null;
      const { theme } = resolveConfig(tailwindConfig);
      const payload = { schoolThemes: theme.schoolThemes };
      return `export default ${JSON.stringify(payload)};`;
    },
  };
}

export default defineConfig({
  plugins: [react(), tailwindColors()],
  resolve: { alias: { '@': path.resolve(__dirname, 'src') } },
  server: { port: 5173 },
});
