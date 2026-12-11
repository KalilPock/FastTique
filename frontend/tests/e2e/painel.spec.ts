import { expect, test } from '@playwright/test';

const eventId = '11111111-1111-1111-1111-111111111111';

const user = {
  id: '99999999-9999-9999-9999-999999999999',
  displayName: 'Produtora Favo Sonoro',
  role: 'ORGANIZER',
  organizationId: '88888888-8888-8888-8888-888888888888',
  events: [{ id: eventId, slug: 'favo-sonoro', title: 'Favo Sonoro' }],
};

const dashboard = {
  eventId,
  generatedAt: '2026-11-30T12:00:00Z',
  revenue: {
    grossCents: 10000,
    platformFeeCents: 500,
    gatewayFeeCents: 99,
    organizerNetCents: 9401,
    paidOrders: 1,
    pendingOrders: 0,
  },
  lots: [
    {
      lotId: '22222222-2222-2222-2222-222222222222',
      name: 'Lote 1',
      status: 'ACTIVE',
      priceCents: 5000,
      capacity: 10,
      available: 8,
      sold: 2,
      pendingHold: 0,
    },
  ],
  courtesies: { issued: 2 },
  checkins: { total: 10, paid: 8, courtesy: 2 },
  door: { sales: 2 },
  totalEntries: 12,
  alerts: { openConflicts: 0, latePayments: 0, emailFailures: 1 },
};

async function seedSession(page: import('@playwright/test').Page) {
  await page.addInitScript((session) => {
    sessionStorage.setItem('fasttique.jwt', 'e2e-token');
    sessionStorage.setItem('fasttique.user', JSON.stringify(session));
  }, user);
}

test('painel: dashboard, courtesy QR and list-only', async ({ page }) => {
  await seedSession(page);

  await page.route('**/api/v1/organizer/events/*/dashboard', (route) => {
    const ifNoneMatch = route.request().headers()['if-none-match'];
    if (ifNoneMatch === '"e2e-etag"') {
      return route.fulfill({ status: 304, headers: { ETag: '"e2e-etag"' } });
    }
    return route.fulfill({
      status: 200,
      headers: { 'Content-Type': 'application/json', ETag: '"e2e-etag"' },
      body: JSON.stringify(dashboard),
    });
  });

  await page.route(`**/api/v1/organizer/events/${eventId}/tickets`, async (route) => {
    if (route.request().method() !== 'POST') {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ items: [], nextCursor: null }),
      });
    }
    const body = route.request().postDataJSON() as {
      category: string;
      issuanceMode: string;
      holders: Array<{ name: string }>;
    };
    const items = body.holders.map((holder, index) => ({
      ticketId: `ticket-${body.issuanceMode}-${index}`,
      holderName: holder.name,
      category: body.category,
      issuanceMode: body.issuanceMode,
      status: 'VALID',
      magicLink: body.issuanceMode === 'QR' ? '/ingresso/magic-token' : null,
      emailSent: false,
    }));
    return route.fulfill({
      status: 201,
      contentType: 'application/json',
      body: JSON.stringify({ items }),
    });
  });

  await page.goto('/painel/');

  await expect(page.getByRole('heading', { name: 'Favo Sonoro' })).toBeVisible();
  await expect(page.getByText(/R\$\s*100,00/)).toBeVisible();
  await expect(page.getByText(/R\$\s*94,01/)).toBeVisible();
  await expect(page.getByText('Total de entradas', { exact: true })).toBeVisible();
  await expect(page.getByText('12', { exact: true })).toBeVisible();

  await page.getByRole('tab', { name: 'Cortesias' }).click();

  await page.getByLabel('Categoria').selectOption('ARTIST');
  await page.getByLabel('Modo de emissão').selectOption('QR');
  await page.getByLabel('Observação').fill('Banda X');
  await page.getByLabel('Nome do titular 1').fill('João Baterista');
  await page.getByRole('button', { name: 'Emitir ingressos' }).click();

  await expect(page.getByRole('heading', { name: 'Cortesias emitidas' })).toBeVisible();
  await expect(page.getByText('João Baterista')).toBeVisible();
  await expect(page.getByRole('link', { name: 'Abrir Magic Link' })).toHaveAttribute(
    'href',
    '/ingresso/magic-token',
  );

  await page.getByLabel('Modo de emissão').selectOption('LIST_ONLY');
  await page.getByLabel('Nome do titular 1').fill('Ana Backstage');
  await page.getByRole('button', { name: 'Emitir ingressos' }).click();

  await expect(page.getByText('Ana Backstage')).toBeVisible();
  await expect(page.getByText(/ARTIST · LIST_ONLY · VALID/)).toBeVisible();
});

test('painel: redirects to login without a session', async ({ page }) => {
  await page.goto('/painel/');
  await expect(page).toHaveURL(/\/entrar\/?$/);
});

test('painel: resend e-mail, issue late tickets and mark refunded', async ({ page }) => {
  await seedSession(page);

  await page.route('**/api/v1/organizer/events/*/dashboard', (route) =>
    route.fulfill({
      status: 200,
      headers: { 'Content-Type': 'application/json', ETag: '"e2e-etag"' },
      body: JSON.stringify(dashboard),
    }),
  );

  const orders = [
    {
      orderId: 'order-paid',
      createdAt: '2026-11-30T12:00:00Z',
      status: 'PAID',
      buyerName: 'Maria Paga',
      buyerEmailMasked: 'mar***@exemplo.com',
      buyerCpfMasked: '***.456.789-**',
      quantity: 2,
      totalCents: 10000,
      lotName: 'Lote 1',
      emailStatus: 'FAILED',
      accessToken: 'access-paid',
    },
    {
      orderId: 'order-late-issue',
      createdAt: '2026-11-30T12:05:00Z',
      status: 'PAID_LATE',
      buyerName: 'João Tarde',
      buyerEmailMasked: 'joa***@exemplo.com',
      buyerCpfMasked: '***.123.456-**',
      quantity: 1,
      totalCents: 5000,
      lotName: 'Lote 1',
      emailStatus: 'FAILED',
      accessToken: 'access-late-issue',
    },
    {
      orderId: 'order-late-refund',
      createdAt: '2026-11-30T12:10:00Z',
      status: 'PAID_LATE',
      buyerName: 'Ana Tardia',
      buyerEmailMasked: 'ana***@exemplo.com',
      buyerCpfMasked: '***.987.654-**',
      quantity: 1,
      totalCents: 5000,
      lotName: 'Lote 1',
      emailStatus: 'FAILED',
      accessToken: 'access-late-refund',
    },
  ];

  await page.route(
    new RegExp(`/api/v1/organizer/events/${eventId}/orders\\?`),
    (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ items: orders, nextCursor: null }),
      }),
  );

  const resendBodies: unknown[] = [];
  await page.route(`**/api/v1/organizer/events/${eventId}/orders/*/resend-email`, (route) => {
    resendBodies.push(route.request().postDataJSON());
    return route.fulfill({
      status: 202,
      contentType: 'application/json',
      body: JSON.stringify({ emailStatus: 'NOT_SENT' }),
    });
  });

  const resolveBodies: unknown[] = [];
  await page.route(
    `**/api/v1/organizer/events/${eventId}/orders/*/resolve-late-payment`,
    (route) => {
      resolveBodies.push(route.request().postDataJSON());
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ orderId: 'order-late-issue', status: 'PAID', ticketsIssued: 1 }),
      });
    },
  );

  await page.goto('/painel/');
  await page.getByRole('tab', { name: 'Pedidos' }).click();

  const paidCard = page.getByRole('article').filter({ hasText: 'Maria Paga' });
  await expect(paidCard.getByText('Pago', { exact: true })).toBeVisible();
  await paidCard.getByRole('button', { name: 'Reenviar e-mail' }).click();
  await paidCard.getByLabel('E-mail alternativo (opcional)').fill('novo@exemplo.com');
  await paidCard.getByRole('button', { name: 'Confirmar reenvio' }).click();
  await expect(
    page.getByText('Reenvio de e-mail solicitado. O status final aparece na lista.'),
  ).toBeVisible();

  const issueCard = page.getByRole('article').filter({ hasText: 'João Tarde' });
  await issueCard.getByRole('button', { name: 'Emitir ingressos' }).click();
  await expect(page.getByText('Ingressos emitidos para o pagamento tardio.')).toBeVisible();

  const refundCard = page.getByRole('article').filter({ hasText: 'Ana Tardia' });
  page.once('dialog', (dialog) => dialog.accept());
  await refundCard.getByRole('button', { name: 'Marcar estornado' }).click();
  await expect(page.getByText('Pedido marcado como estornado.')).toBeVisible();

  expect(resendBodies).toEqual([{ toEmail: 'novo@exemplo.com' }]);
  expect(resolveBodies).toEqual([{ action: 'ISSUE' }, { action: 'MARK_REFUNDED' }]);
});
