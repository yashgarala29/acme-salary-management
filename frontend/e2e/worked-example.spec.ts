import { expect, Page, test } from '@playwright/test';

import { E2EEnvironment, startIsolatedE2EEnvironment } from './helpers/backend-harness';

async function selectMatOption(page: Page, fieldLabel: string, optionText: string): Promise<void> {
  const field = page.locator('mat-form-field').filter({ hasText: fieldLabel });
  await field.locator('mat-select').click();
  await page.locator('mat-option').filter({ hasText: optionText }).first().click();
}

test.describe('ACME Pay worked example and core HR journey', () => {
  let env: E2EEnvironment;

  test.beforeAll(async () => {
    env = await startIsolatedE2EEnvironment({ seedOnStartup: false });
  });

  test.afterAll(async () => {
    if (env) {
      await env.stop();
    }
  });

  test('completes login, registration, salary revision, audit trail, INR/USD report, and reload logout', async ({
    page,
  }) => {
    const pageErrors: string[] = [];
    const serverErrors: string[] = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));
    page.on('response', (res) => {
      if (res.status() >= 500) {
        serverErrors.push(`${res.status()} ${res.url()}`);
      }
    });

    // Unauthenticated navigation to /reports redirects to /login with returnUrl and keeps shell off /login.
    await page.goto(`${env.baseUrl}/reports`);
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Freports/);
    await expect(page.locator('header.shell-header')).toHaveCount(0);

    // Invalid credentials show generic 401 message.
    await page.fill('input[formControlName="username"]', env.username);
    await page.fill('input[formControlName="password"]', 'WrongPassword!123');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByRole('alert')).toContainText(/invalid/i);

    // Valid sign-in fetches /session, honors returnUrl=/reports, then navigates to empty directory.
    await page.fill('input[formControlName="password"]', env.password);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/reports$/);
    await expect(page.locator('.shell-actor')).toContainText(env.username);
    await page.getByRole('link', { name: 'Employees', exact: true }).click();
    await expect(page).toHaveURL(/\/employees$/);
    await expect(page.getByTestId('directory-count')).toHaveText('0 employees');

    // Register IND-001 with INR 600,000.00
    await page.getByRole('link', { name: 'Add employee' }).first().click();
    await expect(page).toHaveURL(/\/employees\/new$/);
    await page.fill('input[formControlName="employeeCode"]', 'IND-001');
    await page.fill('input[formControlName="displayName"]', 'Aarav Patel');
    await selectMatOption(page, 'Country', 'India');
    await selectMatOption(page, 'Department', 'Engineering');
    await selectMatOption(page, 'Pay currency', 'INR');
    await page.fill('input[formControlName="annualAmount"]', '600000.00');
    await page.getByRole('button', { name: 'Register employee' }).click();

    await expect(page).toHaveURL(/\/employees\/[0-9a-f-]+$/);
    await expect(page.getByTestId('employee-annual-pay')).toHaveText('INR 600,000.00');
    await expect(page.locator('app-salary-history-section')).toContainText('Starting salary');

    // Register IND-002 with INR 900,000.00
    await page.getByRole('link', { name: 'Employees', exact: true }).click();
    await page.getByRole('link', { name: 'Add employee' }).click();
    await page.fill('input[formControlName="employeeCode"]', 'IND-002');
    await page.fill('input[formControlName="displayName"]', 'Riya Sharma');
    await selectMatOption(page, 'Country', 'India');
    await selectMatOption(page, 'Department', 'Engineering');
    await selectMatOption(page, 'Pay currency', 'INR');
    await page.fill('input[formControlName="annualAmount"]', '900000.00');
    await page.getByRole('button', { name: 'Register employee' }).click();
    await expect(page.getByTestId('employee-annual-pay')).toHaveText('INR 900,000.00');

    // Register USA-001 with USD 100,000.00
    await page.getByRole('link', { name: 'Employees', exact: true }).click();
    await page.getByRole('link', { name: 'Add employee' }).click();
    await page.fill('input[formControlName="employeeCode"]', 'USA-001');
    await page.fill('input[formControlName="displayName"]', 'Daniel Carter');
    await selectMatOption(page, 'Country', 'United States');
    await selectMatOption(page, 'Department', 'Engineering');
    await selectMatOption(page, 'Pay currency', 'USD');
    await page.fill('input[formControlName="annualAmount"]', '100000.00');
    await page.getByRole('button', { name: 'Register employee' }).click();
    await expect(page.getByTestId('employee-annual-pay')).toHaveText('USD 100,000.00');

    // Open IND-001 from directory and revise INR 600,000.00 -> 720,000.00
    await page.getByRole('link', { name: 'Employees', exact: true }).click();
    await expect(page.getByTestId('directory-count')).toContainText('3');
    await page.getByRole('link', { name: 'Aarav Patel', exact: true }).click();
    await expect(page).toHaveURL(/\/employees\/[0-9a-f-]+$/);

    await page.getByRole('button', { name: 'Revise salary' }).click();
    await page.fill('input[formControlName="annualAmount"]', '720000.00');
    await page.fill('input[formControlName="reason"]', 'Annual performance review');
    await expect(page.locator('.change-preview')).toContainText('+INR 120,000.00');
    await page.getByRole('button', { name: 'Save revision' }).click();

    await expect(page.getByTestId('employee-annual-pay')).toHaveText('INR 720,000.00');
    const historyPanel = page.locator('app-salary-history-section');
    await expect(historyPanel).toContainText('+INR 120,000.00');
    await expect(historyPanel).toContainText('+20.00%');
    await expect(historyPanel).toContainText('Annual performance review');
    await expect(historyPanel).toContainText('UTC');

    // Verify Pay summary report shows worked INR 1,620,000.00 / avg 810,000.00 and isolated USD
    await page.getByRole('link', { name: 'Pay summary' }).click();
    await expect(page).toHaveURL(/\/reports$/);
    const inrRow = page.locator('table tbody tr').filter({ hasText: 'INR' });
    await expect(inrRow).toContainText('INR 1,620,000.00');
    await expect(inrRow).toContainText('INR 810,000.00');
    await expect(inrRow).toContainText('INR 720,000.00');
    await expect(inrRow).toContainText('INR 900,000.00');
    const usdRow = page.locator('table tbody tr').filter({ hasText: 'USD' });
    await expect(usdRow).toContainText('USD 100,000.00');

    // Hard reload requires re-authentication because tokens remain strictly in memory.
    await page.reload();
    await expect(page).toHaveURL(/\/login/);

    expect(pageErrors).toEqual([]);
    expect(serverErrors).toEqual([]);
  });
});
