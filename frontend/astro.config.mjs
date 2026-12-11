// @ts-check
import { defineConfig } from 'astro/config';
import react from '@astrojs/react';
import { AstroPWAIntegration } from '@vite-pwa/astro';
import tailwindcss from '@tailwindcss/vite';

/**
 * Astro's static output only serves routes known at build time, so magic links
 * such as `/ingresso/<token>` would 404 in `astro dev`. Rewrite them to the
 * static ticket shell; the client reads the token from `location.pathname`.
 * Netlify performs the same rewrite in production (netlify.toml / _redirects).
 */
/** @returns {import('vite').Plugin} */
function spaFallbackPlugin() {
  const rewrites = [
    { pattern: /^\/ingresso\/[^/]+\/?$/, to: '/ingresso/' },
    { pattern: /^\/e\/[^/]+\/?$/, to: '/e/' },
    { pattern: /^\/painel\/.+/, to: '/painel/' },
    { pattern: /^\/portaria\/.+/, to: '/portaria/' },
  ];

  return {
    name: 'fasttique-spa-fallback',
    apply: 'serve',
    configureServer(server) {
      server.middlewares.use((req, _res, next) => {
        const request = /** @type {{ url?: string }} */ (req);
        const raw = request.url ?? '';
        const [pathname, query] = raw.split('?');
        const match = rewrites.find((rule) => rule.pattern.test(pathname));
        if (match) {
          request.url = `${match.to}${query ? `?${query}` : ''}`;
        }
        next();
      });
    },
  };
}

export default defineConfig({
  output: 'static',
  integrations: [
    react(),
    AstroPWAIntegration({
      registerType: 'autoUpdate',
      workbox: {
        navigateFallback: '/',
        navigateFallbackDenylist: [
          /^\/ingresso\//,
          /^\/e\//,
          /^\/painel\//,
          /^\/portaria\//,
        ],
      },
      manifest: {
        name: 'FastTique',
        short_name: 'FastTique',
        description: 'Bilheteria digital Pix-first para microeventos e festivais independentes.',
        lang: 'pt-BR',
        theme_color: '#111827',
        background_color: '#ffffff',
        display: 'standalone',
        start_url: '/',
      },
    }),
  ],
  vite: {
    plugins: [tailwindcss(), spaFallbackPlugin()],
  },
});
