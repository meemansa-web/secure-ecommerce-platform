import fs from 'node:fs';
import { chromium } from 'playwright-core';

const FRONTEND_URL = process.env.E2E_FRONTEND_URL || 'http://127.0.0.1:15173';
const BACKEND_URL = process.env.E2E_BACKEND_URL || 'http://127.0.0.1:18085';
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL || 'admin@nivora-e2e.local';
const ADMIN_PASS = process.env.E2E_ADMIN_PASS;

if (!ADMIN_PASS) {
  throw new Error('E2E_ADMIN_PASS environment variable is required to run E2E suite.');
}

function resolveBrowserExecutable() {
  if (process.env.E2E_CHROME_PATH && fs.existsSync(process.env.E2E_CHROME_PATH)) {
    return process.env.E2E_CHROME_PATH;
  }
  const candidates = [
    'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
    '/usr/bin/google-chrome',
    '/usr/bin/chromium',
    '/usr/bin/chromium-browser',
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
  ];
  return candidates.find((p) => fs.existsSync(p));
}

const results = [];
function record(id, name, status, details = '') {
  results.push({ id, name, status, details });
  console.log(`[${status}] ${id} ${name}${details ? ' — ' + details : ''}`);
}

const unexpectedConsoleErrors = [];
const unexpectedPageErrors = [];
const unexpectedServerErrors = [];
let allowExpectedAuthFailure = false;

async function clearSession(page) {
  await page.evaluate(() => {
    localStorage.clear();
    sessionStorage.clear();
  });
}

async function loginViaUi(page, email, password) {
  await page.goto(`${FRONTEND_URL}/login`, { waitUntil: 'networkidle' });
  await page.fill('#signin-email', email);
  await page.fill('#signin-password', password);
  await page.click('button.signin-submit-btn');
}

async function run() {
  const executablePath = resolveBrowserExecutable();
  const launchOpts = {
    headless: true,
    args: ['--no-sandbox', '--disable-gpu']
  };
  if (executablePath) {
    launchOpts.executablePath = executablePath;
  }

  const browser = await chromium.launch(launchOpts);
  const context = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const page = await context.newPage();
  page.setDefaultTimeout(15000);

  page.on('console', (msg) => {
    if (msg.type() === 'error' && !allowExpectedAuthFailure) {
      unexpectedConsoleErrors.push(msg.text());
    }
  });
  page.on('pageerror', (err) => {
    unexpectedPageErrors.push(String(err));
  });
  page.on('response', (res) => {
    if (res.status() >= 500) {
      unexpectedServerErrors.push(`${res.status()} ${res.url()}`);
    }
  });

  const ts = Date.now().toString().slice(-6);
  const vendorEmail = `vendor.e2e.${ts}@nivora-e2e.local`;
  const vendorUser = `vendore2e${ts}`;
  const rejectVendorEmail = `vendor.reject.${ts}@nivora-e2e.local`;
  const customerEmail = `customer.e2e.${ts}@nivora-e2e.local`;
  const customerUser = `custome2e${ts}`;
  const vendorPass = `VendE2E!${ts}`;
  const customerPass1 = `Cust1E2E!${ts}`;
  const customerPass2 = `Cust2E2E!${ts}`;
  const categoryName = `E2E Horology ${ts}`;
  const productName = `Chronograph Master ${ts}`;
  let orderNum = '';

  try {
    // G1: Public browsing
    await page.goto(`${FRONTEND_URL}/`, { waitUntil: 'networkidle' });
    const homeTitle = await page.title();
    await page.goto(`${FRONTEND_URL}/products`, { waitUntil: 'networkidle' });
    await page.goto(`${FRONTEND_URL}/categories`, { waitUntil: 'networkidle' });
    record('G1', 'Public home, products, and categories load', 'PASS', `title="${homeTitle}"`);

    // G2: Unauthenticated guard
    await clearSession(page);
    await page.goto(`${FRONTEND_URL}/customer/dashboard`, { waitUntil: 'networkidle' });
    if (page.url().includes('/login')) {
      record('G2', 'Unauthenticated protected route redirects to /login', 'PASS', page.url());
    } else {
      record('G2', 'Unauthenticated protected route redirects to /login', 'FAIL', `landed on ${page.url()}`);
    }

    // G3: Hard refresh deep links + 404
    await page.goto(`${FRONTEND_URL}/products`, { waitUntil: 'networkidle' });
    await page.reload({ waitUntil: 'networkidle' });
    const reloadOk = page.url().includes('/products');
    await page.goto(`${FRONTEND_URL}/nonexistent-route-${ts}`, { waitUntil: 'networkidle' });
    const notFoundText = await page.locator('body').innerText();
    if (reloadOk && /404|not found|doesn't exist/i.test(notFoundText)) {
      record('G3', 'SPA deep-link refresh & 404 page handling', 'PASS');
    } else {
      record('G3', 'SPA deep-link refresh & 404 page handling', 'FAIL', `reloadOk=${reloadOk}`);
    }

    // A1: Admin login + create category
    await loginViaUi(page, ADMIN_EMAIL, ADMIN_PASS);
    await page.waitForURL((url) => url.pathname.startsWith('/admin'), { timeout: 15000 });
    await page.goto(`${FRONTEND_URL}/admin/categories`, { waitUntil: 'networkidle' });
    await page.getByRole('button', { name: /Create Category/i }).first().click();
    await page.fill('#cat-name', categoryName);
    await page.fill('#cat-desc', 'Precision luxury horology category for automated E2E testing.');
    await page.locator('form button[type="submit"]').click();
    await page.getByText(categoryName).waitFor({ state: 'visible', timeout: 10000 });
    record('A1', 'Admin login and category creation', 'PASS', categoryName);

    // V1: Vendor registration via UI
    await clearSession(page);
    await page.goto(`${FRONTEND_URL}/register`, { waitUntil: 'networkidle' });
    await page.getByRole('tab', { name: /Vendor/i }).click();
    await page.fill('#firstName', 'Victor');
    await page.fill('#lastName', 'Horologist');
    await page.fill('#username', vendorUser);
    await page.fill('#email', vendorEmail);
    await page.fill('#phoneNumber', '9876500011');
    await page.fill('#password', vendorPass);
    await page.fill('#confirmPassword', vendorPass);
    await page.fill('#businessName', `Atelier ${ts}`);
    await page.fill('#businessEmail', vendorEmail);
    await page.fill('#businessPhone', '+91 9876500011');
    await page.fill('#businessAddress', '100 Horology Plaza, Mumbai 400001');
    await page.getByRole('button', { name: /Apply as Vendor Partner/i }).click();
    await page.getByText(/Vendor Application Submitted/i).waitFor({ state: 'visible', timeout: 15000 });
    record('V1', 'Vendor self-registration via UI', 'PASS', vendorEmail);

    // V2: Unapproved vendor blocked before admin approval
    allowExpectedAuthFailure = true;
    await loginViaUi(page, vendorEmail, vendorPass);
    await page.waitForTimeout(1500);
    const blockedLoginUrl = page.url();
    allowExpectedAuthFailure = false;
    if (blockedLoginUrl.includes('/login')) {
      record('V2', 'Pending vendor blocked before admin approval', 'PASS');
    } else {
      record('V2', 'Pending vendor blocked before admin approval', 'FAIL', `unexpected url ${blockedLoginUrl}`);
    }

    // A3: Second vendor registers and Admin rejects vendor application
    await clearSession(page);
    await page.goto(`${FRONTEND_URL}/register`, { waitUntil: 'networkidle' });
    await page.getByRole('tab', { name: /Vendor/i }).click();
    await page.fill('#firstName', 'Rita');
    await page.fill('#lastName', 'Merchant');
    await page.fill('#username', `vendrej${ts}`);
    await page.fill('#email', rejectVendorEmail);
    await page.fill('#phoneNumber', '9876500019');
    await page.fill('#password', vendorPass);
    await page.fill('#confirmPassword', vendorPass);
    await page.fill('#businessName', `RejectedShop ${ts}`);
    await page.fill('#businessEmail', rejectVendorEmail);
    await page.fill('#businessPhone', '+91 9876500019');
    await page.fill('#businessAddress', '200 Market Rd, Pune 411001');
    await page.getByRole('button', { name: /Apply as Vendor Partner/i }).click();
    await page.getByText(/Vendor Application Submitted/i).waitFor({ state: 'visible', timeout: 15000 });

    await loginViaUi(page, ADMIN_EMAIL, ADMIN_PASS);
    await page.waitForURL((url) => url.pathname.startsWith('/admin'), { timeout: 15000 });
    await page.goto(`${FRONTEND_URL}/admin/vendors/pending`, { waitUntil: 'networkidle' });
    const rejCard = page.locator('div', { hasText: `RejectedShop ${ts}` }).filter({ has: page.getByRole('button', { name: 'Reject Vendor' }) }).last();
    await rejCard.getByRole('button', { name: 'Reject Vendor' }).click();
    await page.getByRole('button', { name: 'Reject Vendor' }).last().click();
    await page.getByText(/Vendor application rejected/i).waitFor({ state: 'visible', timeout: 10000 });
    record('A3', 'Admin rejects pending vendor application', 'PASS', `RejectedShop ${ts}`);

    // A2: Admin approves primary vendor
    const vendorCard = page.locator('div', { hasText: `Atelier ${ts}` }).filter({ has: page.getByRole('button', { name: 'Approve Vendor' }) }).last();
    await vendorCard.getByRole('button', { name: 'Approve Vendor' }).click();
    await page.locator('.modal-dialog, [role="dialog"], .v-modal-box, .confirmation-modal').getByRole('button', { name: 'Approve Vendor' }).last().click().catch(async () => {
      await page.getByRole('button', { name: 'Approve Vendor' }).last().click();
    });
    await page.getByText(/Vendor approved successfully/i).waitFor({ state: 'visible', timeout: 10000 });
    record('A2', 'Admin approves pending vendor', 'PASS', `Atelier ${ts}`);

    // V3 & R1: Approved vendor RBAC, creates product & adjusts inventory
    await clearSession(page);
    await loginViaUi(page, vendorEmail, vendorPass);
    await page.waitForURL((url) => url.pathname.startsWith('/vendor'), { timeout: 15000 });

    await page.goto(`${FRONTEND_URL}/admin/dashboard`, { waitUntil: 'networkidle' });
    if (page.url().includes('/unauthorized')) {
      record('R1', 'Vendor blocked from /admin/dashboard -> /unauthorized', 'PASS');
    } else {
      record('R1', 'Vendor blocked from /admin/dashboard -> /unauthorized', 'FAIL', page.url());
    }

    await page.goto(`${FRONTEND_URL}/vendor/products/new`, { waitUntil: 'networkidle' });
    await page.fill('#productName', productName);
    const catOptionValue = await page.locator('#categoryId option', { hasText: categoryName }).getAttribute('value');
    await page.selectOption('#categoryId', catOptionValue);
    await page.fill('#productPrice', '2499.00');
    await page.fill('#initialStock', '15');
    await page.fill('#lowStockThreshold', '3');
    await page.fill('#productDesc', 'Automated E2E verification luxury chronograph timepiece.');
    await page.getByRole('button', { name: /Publish Product to Store/i }).click();
    await page.getByText(/Product Published Successfully!/i).waitFor({ state: 'visible', timeout: 15000 });

    await page.goto(`${FRONTEND_URL}/vendor/inventory`, { waitUntil: 'networkidle' });
    const invRow = page.locator('tr', { hasText: productName });
    await invRow.waitFor({ state: 'visible', timeout: 10000 });
    await invRow.locator('button[title="Add 5 units"]').click();
    await invRow.locator('.stock-quantity-number', { hasText: '20' }).waitFor({ state: 'visible', timeout: 10000 });
    record('V3', 'Approved vendor creates product and updates inventory (15 -> 20)', 'PASS', productName);

    // C1: Customer registration & login
    await clearSession(page);
    await page.goto(`${FRONTEND_URL}/register`, { waitUntil: 'networkidle' });
    await page.fill('#firstName', 'Clara');
    await page.fill('#lastName', 'Buyer');
    await page.fill('#username', customerUser);
    await page.fill('#email', customerEmail);
    await page.fill('#phoneNumber', '9876500022');
    await page.fill('#password', customerPass1);
    await page.fill('#confirmPassword', customerPass1);
    await page.getByRole('button', { name: /Create Account/i }).click();
    await page.getByText(/Account Created Successfully/i).waitFor({ state: 'visible', timeout: 15000 });

    await loginViaUi(page, customerEmail, customerPass1);
    await page.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 });
    record('C1', 'Customer registration and login', 'PASS', customerEmail);

    // R2: Customer -> Vendor & Admin blocked
    await page.goto(`${FRONTEND_URL}/vendor/dashboard`, { waitUntil: 'networkidle' });
    const blockVendor = page.url().includes('/unauthorized');
    await page.goto(`${FRONTEND_URL}/admin/dashboard`, { waitUntil: 'networkidle' });
    const blockAdmin = page.url().includes('/unauthorized');
    if (blockVendor && blockAdmin) {
      record('R2', 'Customer blocked from /vendor and /admin -> /unauthorized', 'PASS');
    } else {
      record('R2', 'Customer blocked from /vendor and /admin -> /unauthorized', 'FAIL', `v=${blockVendor} a=${blockAdmin}`);
    }

    // C2: Product detail -> cart -> COD checkout -> customer orders
    await page.goto(`${FRONTEND_URL}/products`, { waitUntil: 'networkidle' });
    await page.getByText(productName).first().click();
    await page.waitForURL((url) => url.pathname.startsWith('/products/'), { timeout: 15000 });
    await page.getByRole('button', { name: /Add to Cart/i }).click();
    await page.goto(`${FRONTEND_URL}/customer/cart`, { waitUntil: 'networkidle' });
    await page.getByText(productName).waitFor({ state: 'visible', timeout: 10000 });
    await page.getByRole('button', { name: /Proceed to Checkout/i }).click();
    await page.fill('input[placeholder="e.g. Gunjan Sharma"]', 'Clara Buyer');
    await page.fill('input[placeholder="Flat, House no., Building, Apartment, Area"]', '42 Horology Lane');
    await page.fill('input[placeholder="New Delhi"]', 'New Delhi');
    await page.fill('input[placeholder="110001"]', '110001');
    await page.click('.state-select-trigger');
    await page.fill('.state-search-input', 'Delhi');
    await page.locator('.state-option-item', { hasText: 'Delhi' }).first().click();
    await page.fill('input[placeholder="+91 98765 43210"]', '+91 9876500022');
    await page.locator('.payment-method-card', { hasText: 'Cash on Delivery' }).click();
    await page.locator('form button[type="submit"]').click();
    await page.getByText(/Payment Confirmed!/i).waitFor({ state: 'visible', timeout: 15000 });
    orderNum = (await page.locator('.order-success-modal').innerText()).match(/ORD-[A-Z0-9-]+/i)?.[0] || 'ORD-VISIBLE';
    await page.getByRole('button', { name: /Track in My Orders/i }).click();
    await page.waitForURL((url) => url.pathname === '/customer/orders', { timeout: 15000 });
    await page.getByText(productName).waitFor({ state: 'visible', timeout: 10000 });
    record('C2', 'Customer product detail -> cart -> COD checkout -> customer orders', 'PASS', orderNum);

    // C3: Password change invalidates old JWT immediately and new password succeeds
    await page.goto(`${FRONTEND_URL}/customer/change-password`, { waitUntil: 'networkidle' });
    const oldToken = await page.evaluate(() => localStorage.getItem('token') || '');
    await page.fill('input[name="currentPassword"]', customerPass1);
    await page.fill('input[name="newPassword"]', customerPass2);
    await page.fill('input[name="confirmPassword"]', customerPass2);
    await page.getByRole('button', { name: /Update Password/i }).click();
    await page.locator('.dashboard-alert').waitFor({ state: 'visible', timeout: 10000 });
    const alertTxt = await page.locator('.dashboard-alert').innerText();
    let oldJwtStatus = -1;
    if (oldToken) {
      allowExpectedAuthFailure = true;
      oldJwtStatus = await page.evaluate(async ({ apiUrl, tok }) => {
        const resp = await fetch(`${apiUrl}/api/customer/orders`, {
          headers: { Authorization: `Bearer ${tok}` }
        });
        return resp.status;
      }, { apiUrl: BACKEND_URL, tok: oldToken });
      allowExpectedAuthFailure = false;
    }
    await clearSession(page);
    await loginViaUi(page, customerEmail, customerPass2);
    await page.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 });
    if (oldJwtStatus === 401 && /success|updated/i.test(alertTxt)) {
      record('C3', 'Password change invalidates old JWT (401) and allows new password login', 'PASS', `oldJwtStatus=${oldJwtStatus}`);
    } else {
      record('C3', 'Password change invalidates old JWT (401) and allows new password login', 'FAIL', `status=${oldJwtStatus}, alert="${alertTxt}"`);
    }

    // M1: Responsive matrix check across 320, 360, 390, 414, 768, 1024, 1440 px
    const widths = [320, 360, 390, 414, 768, 1024, 1440];
    const routes = ['/', '/products', '/categories'];
    const overflowViolations = [];
    for (const route of routes) {
      for (const w of widths) {
        await page.setViewportSize({ width: w, height: 844 });
        await page.goto(`${FRONTEND_URL}${route}`, { waitUntil: 'networkidle' });
        const ov = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
        if (ov > 0) {
          overflowViolations.push(`${route}@${w}:${ov}px`);
        }
      }
    }
    if (overflowViolations.length === 0) {
      record('M1', 'Zero horizontal overflow across 320/360/390/414/768/1024/1440 px', 'PASS', '21/21 checks = 0px overflow');
    } else {
      record('M1', 'Zero horizontal overflow across 320/360/390/414/768/1024/1440 px', 'FAIL', overflowViolations.join(', '));
    }

    console.log(`E2E_CREATED_ORDER=${orderNum}`);
    console.log(`E2E_CREATED_PRODUCT=${productName}`);
    console.log(`E2E_CUSTOMER_EMAIL=${customerEmail}`);
    console.log(`E2E_CUSTOMER_PASS=${customerPass2}`);
  } catch (err) {
    console.error('URL_AT_FAIL=' + page.url());
    console.error('BODY_AT_FAIL=' + (await page.locator('body').innerText().catch(() => '')).slice(0, 600));
    throw err;
  } finally {
    await browser.close();
  }

  console.log(`UNEXPECTED_CONSOLE_ERRORS=${unexpectedConsoleErrors.length}`);
  if (unexpectedConsoleErrors.length) console.log(JSON.stringify(unexpectedConsoleErrors));
  console.log(`UNEXPECTED_PAGE_ERRORS=${unexpectedPageErrors.length}`);
  if (unexpectedPageErrors.length) console.log(JSON.stringify(unexpectedPageErrors));
  console.log(`UNEXPECTED_SERVER_5XX=${unexpectedServerErrors.length}`);
  if (unexpectedServerErrors.length) console.log(JSON.stringify(unexpectedServerErrors));
  console.log('SUMMARY_JSON=' + JSON.stringify(results));

  const failed = results.filter((r) => r.status === 'FAIL').length;
  if (failed > 0 || unexpectedPageErrors.length > 0 || unexpectedServerErrors.length > 0) {
    process.exitCode = 1;
  }
}

run().catch((err) => {
  console.error('E2E_FATAL:', err);
  process.exitCode = 1;
});
