import { expect, Page, test } from '@playwright/test';

import { E2EEnvironment, startIsolatedE2EEnvironment } from './helpers/backend-harness';

async function selectOption(page: Page, label: string, option: string): Promise<void> {
  await page.locator('mat-form-field').filter({ hasText: label }).locator('mat-select').click();
  await page.locator('mat-option').filter({ hasText: option }).first().click();
}

test.describe('Employee profile editing', () => {
  let env: E2EEnvironment;

  test.beforeAll(async () => {
    env = await startIsolatedE2EEnvironment({ seedOnStartup: false });
  });

  test.afterAll(async () => {
    if (env) await env.stop();
  });

  test('edits a profile, reviews a conflict, protects a draft and revises pay with the latest version', async ({
    page,
  }, info) => {
    const login = await page.request.post(`${env.baseUrl}/api/v1/auth/login`, {
      data: { username: env.username, password: env.password },
    });
    expect(login.status()).toBe(200);
    const token = (await login.json()).accessToken as string;
    const headers = { Authorization: `Bearer ${token}` };
    const created = await page.request.post(`${env.baseUrl}/api/v1/employees`, {
      headers,
      data: {
        employeeCode: 'EDIT-E2E',
        displayName: 'Original Employee',
        country: 'IN',
        department: 'ENG',
        currency: 'INR',
        annualAmount: '600000.00',
      },
    });
    expect(created.status()).toBe(201);
    const { id } = (await created.json()) as { id: string };

    await page.goto(`${env.baseUrl}/employees/${id}`);
    await page.fill('input[formControlName="username"]', env.username);
    await page.fill('input[formControlName="password"]', env.password);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(
      page.getByRole('heading', { name: 'Original Employee', exact: true }),
    ).toBeVisible();
    await page.getByRole('link', { name: 'Edit employee', exact: true }).click();
    await page.fill('input[formControlName="displayName"]', 'Updated Profile');
    await selectOption(page, 'Country', 'United States');
    await selectOption(page, 'Department', 'Operations');
    await page.getByRole('button', { name: 'Save employee', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Updated Profile', exact: true })).toBeVisible();
    await expect(page.getByTestId('employee-annual-pay')).toHaveText('INR 600,000.00');
    await expect(page.getByRole('dialog')).toHaveCount(0);

    await page.getByRole('link', { name: 'Edit employee', exact: true }).click();
    await page.fill('input[formControlName="displayName"]', 'My retained draft');
    const other = await page.request.put(`${env.baseUrl}/api/v1/employees/${id}/profile`, {
      headers,
      data: {
        displayName: 'Other HR update',
        country: 'GB',
        department: 'SALES',
        expectedVersion: 2,
      },
    });
    expect(other.status()).toBe(200);
    await page.getByRole('button', { name: 'Save employee', exact: true }).click();
    await expect(
      page.getByRole('heading', { name: 'Review the latest record before saving' }),
    ).toBeVisible();
    await expect(page.locator('.review-panel')).toContainText('Other HR update');
    await expect(page.locator('input[formControlName="displayName"]')).toHaveValue(
      'My retained draft',
    );
    await expect(page.getByRole('button', { name: 'Save employee', exact: true })).toBeDisabled();
    await page.getByRole('button', { name: 'Keep my draft and use latest version' }).click();
    await page.getByRole('button', { name: 'Save employee', exact: true }).click();
    await expect(
      page.getByRole('heading', { name: 'My retained draft', exact: true }),
    ).toBeVisible();

    await page.getByRole('button', { name: 'Revise salary', exact: true }).click();
    await page.fill('input[formControlName="annualAmount"]', '720000.00');
    await page.fill('input[formControlName="reason"]', 'Review after profile edits');
    await page.getByRole('button', { name: 'Save revision', exact: true }).click();
    await expect(page.getByTestId('employee-annual-pay')).toHaveText('INR 720,000.00');
    const history = await page.request.get(`${env.baseUrl}/api/v1/employees/${id}/salary-history`, {
      headers,
    });
    const historyBody = (await history.json()) as {
      items: { version: number }[];
      totalElements: number;
    };
    expect(historyBody.totalElements).toBe(2);
    expect(historyBody.items.map((entry) => entry.version)).toEqual([5, 1]);

    await page.setViewportSize({ width: 390, height: 844 });
    await page.getByRole('link', { name: 'Edit employee', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Edit employee', exact: true })).toBeVisible();
    await page.screenshot({ path: info.outputPath('employee-edit-mobile.png'), fullPage: true });
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true);
    await page.fill('input[formControlName="displayName"]', 'Unsaved draft');
    await page.getByRole('link', { name: 'Cancel', exact: true }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.getByRole('button', { name: 'Keep editing', exact: true }).click();
    await expect(page.locator('input[formControlName="displayName"]')).toHaveValue('Unsaved draft');
    await page.getByRole('link', { name: 'Cancel', exact: true }).click();
    await page.getByRole('button', { name: 'Discard changes', exact: true }).click();
    await expect(
      page.getByRole('heading', { name: 'My retained draft', exact: true }),
    ).toBeVisible();
  });
});
