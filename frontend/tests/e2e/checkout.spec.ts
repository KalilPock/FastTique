import { expect, test } from '@playwright/test';

const event = {
  id: '11111111-1111-1111-1111-111111111111',
  slug: 'favo-sonoro',
  title: 'Favo Sonoro',
  description: 'Festival independente no centro de Curitiba.',
  venue: { name: 'Casa de Shows', address: 'Rua das Flores, 100', city: 'Curitiba' },
  startsAt: '2026-12-20T23:00:00Z',
  timezone: 'America/Sao_Paulo',
  lineup: [{ name: 'Banda Local' }],
  maxTicketsPerOrder: 6,
  lots: [
    {
      id: '22222222-2222-2222-2222-222222222222',
      name: 'Lote 1',
      sequenceOrder: 1,
      priceCents: 5000,
      status: 'ACTIVE',
      available: 10,
    },
    {
      id: '33333333-3333-3333-3333-333333333333',
      name: 'Lote 2',
      sequenceOrder: 2,
      priceCents: 7000,
      status: 'UPCOMING',
    },
  ],
  serverTime: '2026-11-30T12:00:00Z',
};

const order = {
  orderId: '44444444-4444-4444-4444-444444444444',
  accessToken: 'access-token-de-teste',
  status: 'PENDING_PAYMENT',
  lot: { id: event.lots[0].id, name: event.lots[0].name },
  quantity: 2,
  unitPriceCents: 5000,
  subtotalCents: 10000,
  serviceFeeCents: 0,
  totalCents: 10000,
  expiresAt: new Date(Date.now() + 10 * 60 * 1000).toISOString(),
  pix: {
    copyPaste: '00020126580014br.gov.bcb.pix0136teste5204000053039865802BR',
    expiresAt: new Date(Date.now() + 10 * 60 * 1000).toISOString(),
  },
  statusUrl: '/api/v1/public/orders/access-token-de-teste',
  pollIntervalMs: 2000,
};

test('mobile checkout: 2 tickets to Pix QR and copy-and-paste', async ({ page }) => {
  await page.route('**/api/v1/public/events/favo-sonoro', (route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(event) }),
  );
  await page.route('**/api/v1/public/events/favo-sonoro/orders', (route) => {
    expect(route.request().headers()['idempotency-key']).toBeTruthy();
    return route.fulfill({
      status: 201,
      contentType: 'application/json',
      body: JSON.stringify(order),
    });
  });
  await page.route('**/api/v1/public/orders/**', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        kind: 'ORDER',
        ...order,
        event: { slug: event.slug, title: event.title },
        pollIntervalMs: 2000,
      }),
    }),
  );

  await page.goto('/e/favo-sonoro');
  await expect(page.getByRole('heading', { name: 'Favo Sonoro' })).toBeVisible();
  await expect(page.getByText('Lote 1')).toBeVisible();

  await page.getByRole('button', { name: 'Aumentar quantidade' }).click();
  await page.getByLabel('Nome completo').fill('Maria da Silva');
  await page.getByLabel('E-mail').fill('maria@exemplo.com');
  await page.getByLabel('CPF').fill('52998224725');

  await page.getByRole('button', { name: 'Continuar para o Pix' }).click();

  await expect(page.getByRole('heading', { name: 'Pague para garantir seus ingressos' })).toBeVisible();
  await expect(page.getByAltText('QR Code Pix')).toBeVisible();
  await expect(page.getByRole('button', { name: /Copiar Pix/ })).toBeVisible();
  await expect(page.getByText(/O Pix expira em \d{2}:\d{2}/)).toBeVisible();
});
