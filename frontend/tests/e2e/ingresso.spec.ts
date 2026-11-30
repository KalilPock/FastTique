import { expect, test } from '@playwright/test';

const paidOrder = {
  kind: 'ORDER',
  orderId: '44444444-4444-4444-4444-444444444444',
  status: 'PAID',
  expiresAt: '2026-12-20T22:10:00Z',
  paidAt: '2026-12-20T22:03:00Z',
  totalCents: 10000,
  event: {
    slug: 'favo-sonoro',
    title: 'Festival Favo Sonoro',
    startsAt: '2026-12-20T23:00:00Z',
    venue: { name: 'Casa de Shows', city: 'Paranaguá' },
  },
  holder: { name: 'Maria da Silva', emailMasked: 'm***@exemplo.com' },
  quantity: 2,
  tickets: [
    {
      id: 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1',
      index: 1,
      qrToken: '11111111-1111-4111-8111-111111111111',
      status: 'VALID',
      category: 'PAID',
    },
    {
      id: 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2',
      index: 2,
      qrToken: '22222222-2222-4222-8222-222222222222',
      status: 'VALID',
      category: 'PAID',
    },
  ],
  pdfUrl: '/api/v1/public/orders/magic-token-teste/pdf',
  pollIntervalMs: 2000,
};

test('mobile magic link: 2 QR codes, PDF download and WhatsApp share', async ({ page }) => {
  await page.route('**/api/v1/public/orders/magic-token-teste', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(paidOrder),
    }),
  );

  await page.goto('/ingresso/magic-token-teste');

  await expect(page.getByRole('heading', { name: 'Festival Favo Sonoro' })).toBeVisible();
  await expect(page.getByText('Maria da Silva')).toBeVisible();
  await expect(page.getByAltText('QR do ingresso 1')).toBeVisible();
  await expect(page.getByAltText('QR do ingresso 2')).toBeVisible();

  const pdfLink = page.getByRole('link', { name: 'Baixar PDF dos ingressos' });
  await expect(pdfLink).toHaveAttribute('href', /\/api\/v1\/public\/orders\/magic-token-teste\/pdf$/);

  const whatsappLink = page.getByRole('link', { name: 'Compartilhar no WhatsApp' });
  await expect(whatsappLink).toHaveAttribute('href', /^https:\/\/wa\.me\/\?text=/);
});
