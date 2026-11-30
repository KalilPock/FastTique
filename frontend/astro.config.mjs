// @ts-check
import { defineConfig } from 'astro/config';
import react from '@astrojs/react';
import { AstroPWAIntegration } from '@vite-pwa/astro';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig({
  output: 'static',
  integrations: [
    react(),
    AstroPWAIntegration({
      registerType: 'autoUpdate',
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
    plugins: [tailwindcss()],
  },
});
