import { expect, test } from '@playwright/test';

const eventId = '11111111-1111-1111-1111-111111111111';

const user = {
  id: '99999999-9999-9999-9999-999999999999',
  displayName: 'Portaria Favo',
  role: 'DOOR_OPERATOR',
  organizationId: '88888888-8888-8888-8888-888888888888',
  events: [{ id: eventId, slug: 'favo-sonoro', title: 'Favo Sonoro' }],
};

const snapshot = {
  eventId,
  version: 'W/"e2e"',
  generatedAt: '2026-11-30T12:00:00Z',
  tickets: [
    {
      id: 'ticket-1',
      qrTokenHash: '1111111111111111111111111111111111111111111111111111111111111111',
      status: 'VALID',
      category: 'PAID',
      holderName: 'Maria da Silva',
      cpfMasked: '***.456.789-**',
      checkedInAt: null,
      checkedInByName: null,
    },
  ],
  totals: { checkedInTickets: 0, doorSales: 0, totalEntries: 0 },
};

async function seedSession(page: import('@playwright/test').Page) {
  await page.addInitScript((session) => {
    sessionStorage.setItem('fasttique.jwt', 'e2e-token');
    sessionStorage.setItem('fasttique.user', JSON.stringify(session));
  }, user);
}

test('portaria: redirects without session', async ({ page }) => {
  await page.goto('/portaria/');
  await expect(page).toHaveURL(/\/entrar\/?$/);
});

test('portaria: smoke tabs and door counter', async ({ page }) => {
  await seedSession(page);

  await page.route(`**/api/v1/checkin/events/${eventId}/snapshot`, (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      headers: { ETag: 'W/"e2e"' },
      body: JSON.stringify(snapshot),
    }),
  );
  await page.route(`**/api/v1/checkin/events/${eventId}/totals`, (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ checkedInTickets: 0, doorSales: 0, totalEntries: 0, checkedInByCategory: {} }),
    }),
  );
  await page.route(`**/api/v1/checkin/events/${eventId}/door-sales`, (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ applied: true, totals: { checkedInTickets: 0, doorSales: 1, totalEntries: 1 }, replayed: false }),
    }),
  );

  await page.goto('/portaria/');
  await expect(page.getByRole('heading', { name: 'Favo Sonoro' })).toBeVisible();
  await page.getByRole('tab', { name: 'Porta' }).click();
  await page.getByRole('button', { name: '+1' }).click();
  await expect(page.getByText('Porta', { exact: true }).locator('..').getByText('1', { exact: true })).toBeVisible();
});
