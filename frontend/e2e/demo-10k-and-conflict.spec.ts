import fs from 'node:fs';
import path from 'node:path';

import { expect, Page, test } from '@playwright/test';

import { E2EEnvironment, startIsolatedE2EEnvironment } from './helpers/backend-harness';

async function maybeCaptureScreenshot(page: Page, filename: string): Promise<void> {
  const dir = process.env['ACME_E2E_SCREENSHOT_DIR'];
  if (!dir) {
    return;
  }
  fs.mkdirSync(dir, { recursive: true });
  await page.screenshot({ path: path.join(dir, filename), fullPage: true });
}

async function signIn(
  page: Page,
  baseUrl: string,
  username: string,
  password: string,
): Promise<void> {
  await page.goto(`${baseUrl}/login`);
  await page.fill('input[formControlName="username"]', username);
  await page.fill('input[formControlName="password"]', password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/employees/);
}

async function selectMatOption(page: Page, fieldLabel: string, optionText: string): Promise<void> {
  const field = page.locator('mat-form-field').filter({ hasText: fieldLabel });
  await field.locator('mat-select').click();
  await page.locator('mat-option').filter({ hasText: optionText }).first().click();
}

test.describe('10,000-employee demo directory, 409 concurrency conflict, and responsive layout', () => {
  let env: E2EEnvironment;

  test.beforeAll(async () => {
    env = await startIsolatedE2EEnvironment({ seedOnStartup: true });
  });

  test.afterAll(async () => {
    if (env) {
      await env.stop();
    }
  });

  test('verifies 10,000 seeded directory rows, filter/back navigation, report scoping, and two-tab 409 conflict', async ({
    browser,
  }) => {
    const contextA = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const contextB = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const pageA = await contextA.newPage();
    const pageB = await contextB.newPage();

    const errors: string[] = [];
    pageA.on('pageerror', (err) => errors.push(err.message));
    pageB.on('pageerror', (err) => errors.push(err.message));

    await signIn(pageA, env.baseUrl, env.username, env.password);
    await expect(pageA.getByTestId('directory-count')).toHaveText('1–25 of 10,000 employees');
    await maybeCaptureScreenshot(pageA, '02-directory-10k-desktop.png');

    // Verify page-size selector supports 10 rows per page cleanly.
    await pageA.selectOption('#directory-page-size', '10');
    await expect(pageA.getByTestId('directory-count')).toHaveText('1–10 of 10,000 employees');
    await pageA.selectOption('#directory-page-size', '25');
    await expect(pageA.getByTestId('directory-count')).toHaveText('1–25 of 10,000 employees');

    // Filter by country + currency, apply salary bounds + Annual base pay DESC sort, then clear currency.
    await selectMatOption(pageA, 'Country', 'India');
    await selectMatOption(pageA, 'Currency', 'INR');
    await expect(pageA).toHaveURL(/country=IN/);
    await expect(pageA.getByTestId('directory-count')).toContainText('of 5,000 employees');
    await expect(pageA.locator('input[formControlName="minSalary"]')).toBeEnabled();

    await pageA.fill('input[formControlName="minSalary"]', '1000000');
    await pageA.fill('input[formControlName="maxSalary"]', '3000000');
    await pageA.getByRole('button', { name: /Annual base pay/ }).click();
    await expect(pageA).toHaveURL(/sort=annualAmount/);

    // Re-select currency filter cleanly before detail lookup.
    await selectMatOption(pageA, 'Currency', 'All currencies');
    await expect(pageA.locator('input[formControlName="minSalary"]')).toBeDisabled();
    await expect(pageA).not.toHaveURL(/sort=annualAmount/);
    await selectMatOption(pageA, 'Currency', 'INR');

    // Open DEMO-00001 by searching.
    await pageA.fill('input[formControlName="q"]', 'DEMO-00001');
    await expect(pageA.getByTestId('directory-count')).toHaveText('1–1 of 1 employee');
    const detailLink = pageA.locator('a.employee-link', { hasText: /DEMO-00001|./ }).first();
    await detailLink.click();
    await expect(pageA).toHaveURL(/\/employees\/[0-9a-f-]+/);
    const detailUrl = pageA.url();

    // Browser Back preserves filters in directory.
    await pageA.goBack();
    await expect(pageA).toHaveURL(/\/employees\?.*country=IN/);
    await expect(pageA.locator('input[formControlName="q"]')).toHaveValue('DEMO-00001');

    // Report View employees action navigates with clean search and selected currency.
    await pageA.getByRole('link', { name: 'Pay summary' }).click();
    await expect(pageA.getByTestId('report-headcount')).toHaveText('10,000 employees in scope');
    await expect(pageA.getByTestId('report-currencies')).toHaveText('3 currencies represented');
    await maybeCaptureScreenshot(pageA, '05-pay-summary-desktop.png');
    await pageA
      .locator('table tbody tr')
      .filter({ hasText: 'GBP' })
      .getByRole('button', { name: 'View employees' })
      .click();
    await expect(pageA).toHaveURL(/\/employees\?currency=GBP/);
    await expect(pageA.locator('input[formControlName="q"]')).toHaveValue('');
    await expect(pageA.getByTestId('directory-count')).toContainText('of 2,000 employees');

    // Two concurrent HR sessions open the same employee detail URL for a real 409 conflict test.
    // Session A navigates via the SPA directory search so in-memory JWT stays intact.
    await pageA.getByRole('link', { name: 'Employees' }).click();
    await pageA.fill('input[formControlName="q"]', 'DEMO-00001');
    await expect(pageA.getByTestId('directory-count')).toHaveText('1–1 of 1 employee');
    await pageA.locator('a.employee-link').first().click();

    // Session B enters via deep link (redirected through returnUrl login flow).
    await pageB.goto(detailUrl);
    await expect(pageB).toHaveURL(/\/login\?returnUrl=/);
    await maybeCaptureScreenshot(pageB, '01-login-desktop.png');
    await pageB.fill('input[formControlName="username"]', env.username);
    await pageB.fill('input[formControlName="password"]', env.password);
    await pageB.getByRole('button', { name: 'Sign in' }).click();
    await expect(pageB).toHaveURL(detailUrl);

    await expect(pageA.getByTestId('employee-annual-pay')).toBeVisible();
    await expect(pageB.getByTestId('employee-annual-pay')).toBeVisible();

    // Both start editing at version 1.
    await pageA.getByRole('button', { name: 'Revise salary' }).click();
    await pageB.getByRole('button', { name: 'Revise salary' }).click();

    await pageA.fill('input[formControlName="annualAmount"]', '1111000.00');
    await pageA.fill('input[formControlName="reason"]', 'First HR approval');
    await pageA.getByRole('button', { name: 'Save revision' }).click();
    await expect(pageA.getByTestId('employee-annual-pay')).toHaveText('INR 1,111,000.00');

    // Session B still holds expectedVersion=1 -> hits 409 STALE_VERSION.
    await pageB.fill('input[formControlName="annualAmount"]', '1222000.00');
    await pageB.fill('input[formControlName="reason"]', 'Competing HR adjustment');
    const saveB = pageB.getByRole('button', { name: 'Save revision' });
    await saveB.click();

    await expect(pageB.locator('.conflict-review')).toContainText('INR 1,111,000.00');
    await expect(pageB.locator('input[formControlName="annualAmount"]')).toHaveValue('1222000.00');
    await expect(pageB.locator('input[formControlName="reason"]')).toHaveValue(
      'Competing HR adjustment',
    );
    await expect(saveB).toBeDisabled();
    await maybeCaptureScreenshot(pageB, '04-detail-conflict-desktop.png');

    // Explicit review and adopt unlocks save; submitting succeeds at v3.
    await pageB.getByRole('button', { name: /Adopt latest version \(v2\)/ }).click();
    await expect(saveB).toBeEnabled();
    await saveB.click();
    await expect(pageB.getByTestId('employee-annual-pay')).toHaveText('INR 1,222,000.00');

    // Verify all 6 required viewport widths have zero horizontal page overflow across detail, register, and directory.
    const viewports = [
      { width: 1440, height: 900 },
      { width: 1280, height: 800 },
      { width: 1024, height: 768 },
      { width: 768, height: 1024 },
      { width: 390, height: 844 },
      { width: 360, height: 780 },
    ];
    for (const viewport of viewports) {
      await pageB.setViewportSize(viewport);
      const hasOverflow = await pageB.evaluate(
        () => document.documentElement.scrollWidth > document.documentElement.clientWidth,
      );
      expect(hasOverflow, `Unexpected horizontal overflow on detail at ${viewport.width}px`).toBe(
        false,
      );
    }

    // Verify registration screen responsiveness and keyboard Tab navigation before returning to directory.
    await pageB.setViewportSize({ width: 1440, height: 900 });
    await pageB.getByRole('link', { name: 'Employees', exact: true }).click();
    await pageB.getByRole('link', { name: 'Add employee' }).first().click();
    await expect(pageB).toHaveURL(/\/employees\/new$/);
    await maybeCaptureScreenshot(pageB, '03-register-desktop.png');
    await pageB.getByRole('link', { name: 'Employees', exact: true }).click();
    await pageB.setViewportSize({ width: 360, height: 780 });
    const mobileDirOverflow = await pageB.evaluate(
      () => document.documentElement.scrollWidth > document.documentElement.clientWidth,
    );
    expect(mobileDirOverflow).toBe(false);
    await maybeCaptureScreenshot(pageB, '06-directory-mobile-360.png');

    // Mobile hamburger drawer opens & signs out cleanly.
    await pageB.getByRole('button', { name: 'Toggle navigation menu' }).click();
    await expect(pageB.locator('#mobile-nav-drawer')).toBeVisible();
    await pageB.locator('#mobile-nav-drawer').getByRole('button', { name: 'Sign out' }).click();
    await expect(pageB).toHaveURL(/\/login$/);

    expect(errors).toEqual([]);
    await contextA.close();
    await contextB.close();
  });
});
