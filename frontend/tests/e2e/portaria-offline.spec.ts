import { expect, test } from '@playwright/test';

const eventId = '11111111-1111-1111-1111-111111111111';

const user = {
  id: '99999999-9999-9999-9999-999999999999',
  displayName: 'Portaria Favo',
  role: 'DOOR_OPERATOR',
  organizationId: '88888888-8888-8888-8888-888888888888',
  events: [{ id: eventId, slug: 'favo-sonoro', title: 'Favo Sonoro' }],
};

async function seedSession(page: import('@playwright/test').Page) {
  await page.addInitScript((session) => {
    sessionStorage.setItem('fasttique.jwt', 'e2e-token');
    sessionStorage.setItem('fasttique.user', JSON.stringify(session));
  }, user);
}

test('portaria: offline manual check-in and door sale sync on reconnect', async ({ page, context }) => {
  await seedSession(page);

  const server = {
    checkedInTickets: 0,
    doorSales: 0,
    totalEntries: 0,
    ticketStatus: 'VALID',
  };

  await page.route(`**/api/v1/checkin/events/${eventId}/snapshot`, (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      headers: { ETag: 'W/"offline-e2e"' },
      body: JSON.stringify({
        eventId,
        version: 'W/"offline-e2e"',
        generatedAt: '2026-11-30T12:00:00Z',
        tickets: [
          {
            id: 'ticket-offline-1',
            qrTokenHash:
              '1111111111111111111111111111111111111111111111111111111111111111',
            status: server.ticketStatus,
            category: 'PAID',
            holderName: 'Maria da Silva',
            cpfMasked: '***.456.789-**',
            checkedInAt: null,
            checkedInByName: null,
          },
        ],
        totals: {
          checkedInTickets: server.checkedInTickets,
          doorSales: server.doorSales,
          totalEntries: server.totalEntries,
        },
      }),
    }),
  );

  type SyncPayload = {
    deviceId: string;
    snapshotVersion?: string | null;
    items: Array<{ type: string; clientEventId: string; ticketId?: string; delta?: number }>;
  };
  const captured: { payload?: SyncPayload } = {};

  await page.route(`**/api/v1/checkin/events/${eventId}/sync`, async (route) => {
    captured.payload = route.request().postDataJSON();
    server.checkedInTickets = 1;
    server.doorSales = 1;
    server.totalEntries = 2;
    server.ticketStatus = 'CHECKED_IN';
    return route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        results: (captured.payload?.items ?? []).map((item) => ({
          clientEventId: item.clientEventId,
          outcome: 'APPLIED',
          firstCheckIn: null,
        })),
        conflicts: 0,
        totals: {
          checkedInTickets: server.checkedInTickets,
          doorSales: server.doorSales,
          totalEntries: server.totalEntries,
        },
      }),
    });
  });

  await page.goto('/portaria/');
  await expect(page.getByRole('heading', { name: 'Favo Sonoro' })).toBeVisible();

  await context.setOffline(true);
  await page.getByRole('tab', { name: 'Sync' }).click();
  await expect(page.getByText('Offline', { exact: true })).toBeVisible();
  await page.getByRole('tab', { name: 'Busca' }).click();

  await page.getByPlaceholder('Nome ou CPF (mín. 3 caracteres)').fill('Maria');
  const result = page.getByText('Maria da Silva');
  await expect(result).toBeVisible();
  await page.getByRole('button', { name: 'Check-in' }).click();
  await expect(page.getByText('Check-in manual enfileirado (offline).')).toBeVisible();

  await page.getByRole('tab', { name: 'Porta' }).click();
  await page.getByRole('button', { name: '+1' }).click();
  await page.getByRole('tab', { name: 'Sync' }).click();
  await expect(page.getByText(/Fila: 2/)).toBeVisible();

  const syncRequest = page.waitForRequest(`**/api/v1/checkin/events/${eventId}/sync`);
  await context.setOffline(false);
  await syncRequest;

  await expect.poll(() => captured.payload).toBeDefined();
  const payload = captured.payload!;
  expect(payload.deviceId).toBeTruthy();
  expect(payload.items).toHaveLength(2);
  expect(payload.items.map((item) => item.type).sort()).toEqual([
    'CHECKIN_MANUAL',
    'DOOR_SALE',
  ]);

  await expect(page.getByText(/Fila: 0/)).toBeVisible();
  await expect(page.getByText(/Última sincronização: \d{2}:\d{2}/)).toBeVisible();
});
