// Chạy với Spring Boot phục vụ frontend đã build, trên DB QA có admin seed.
import { mkdir } from 'node:fs/promises';
import { chromium } from 'playwright';
import { assert, base, log, tag } from './lib.mjs';

const shots = `audit/e2e/artifacts/home-login-${tag}`;
const staffLabel = 'Chủ trọ và nhân viên';
const tenantLabel = 'Người thuê';
const admin = 'admin@minihouse.local';
const staffTasks = [
  'Ghi chỉ số điện nước và tính tiền tháng',
  'Lập hóa đơn, thu tiền và theo dõi công nợ',
  'Quản lý hợp đồng, khách thuê và sửa chữa',
];
const tenantTasks = [
  'Xem hóa đơn từng khoản và hạn thanh toán',
  'Trả tiền bằng mã QR chuyển khoản',
  'Ký hợp đồng và báo sự cố ngay trên điện thoại',
];
const screenshot = (page, name) => page.screenshot({ path: `${shots}/${name}.png`, fullPage: true });
const loginRoot = (page) => page.locator('#home-login');
const radio = (page, name) => loginRoot(page).getByRole('radio', { name, exact: true });
const password = (page) => loginRoot(page).getByLabel('Mật khẩu', { exact: true });
const submit = (page) => loginRoot(page).getByRole('button', { name: 'Đăng nhập', exact: true });
const loginResponse = (page) => page.waitForResponse((r) =>
  new URL(r.url()).pathname === '/api/auth/login' && r.request().method() === 'POST');

async function assertAudience(page, staff) {
  const label = staff ? staffLabel : tenantLabel;
  const active = radio(page, label);
  const inactive = radio(page, staff ? tenantLabel : staffLabel);
  await active.waitFor();
  assert.equal(await active.getAttribute('aria-checked'), 'true', label);
  assert.equal(await inactive.getAttribute('aria-checked'), 'false');
  assert.equal(await active.getAttribute('tabindex'), '0');
  assert.equal(await inactive.getAttribute('tabindex'), '-1');
  const identifier = loginRoot(page).getByLabel('Email hoặc số điện thoại', { exact: true });
  assert.ok(await identifier.isVisible(), 'Cả hai nhóm dùng một ô email hoặc số điện thoại');
  assert.equal(await identifier.getAttribute('placeholder'), staff ? 'Ví dụ: ten@email.com' : 'Ví dụ: 0901234567', 'Ví dụ đổi theo nhóm');
  assert.equal(await identifier.getAttribute('inputmode'), 'text', 'Bàn phím chữ để gõ được cả email lẫn số điện thoại');
  assert.equal(await identifier.getAttribute('autocomplete'), 'username', 'Giữ username cho trình quản lý mật khẩu');
  assert.equal(await identifier.getAttribute('type'), 'text', 'Cùng ô nhập email hoặc số điện thoại');
  assert.deepEqual(await loginRoot(page).getByRole('listitem').allTextContents(), staff ? staffTasks : tenantTasks);
  assert.ok((await active.boundingBox()).height >= 44, 'Vùng chạm nút nhóm đủ 44 px');
}

async function openHome(page) {
  const response = await page.goto(`${base}/`);
  assert.equal(response.status(), 200);
  await submit(page).waitFor();
  const home = page.locator('#stayly-home');
  assert.match(await page.title(), /^Stayly – Quản lý nhà trọ$/);
  assert.ok(await home.locator('header').getByRole('link', { name: /Stayly/ }).isVisible());
  const property = home.getByRole('region', { name: 'Thông tin khu trọ' });
  assert.ok(await property.isVisible());
  for (const key of ['NAME', 'ADDRESS', 'PHONE', 'EMAIL']) {
    const expected = process.env[`APP_PUBLIC_OWNER_${key}`]?.trim();
    if (expected) assert.ok((await property.innerText()).includes(expected), `Hiện thông tin khu trọ: ${key}`);
  }
  const html = await response.text();
  assert.ok(!html.includes('<!--stayly:site-owner-card-->') && !html.includes('<!--stayly:site-owner-->'),
    'Spring đã chèn thông tin công khai vào HTML');
  const footer = home.locator('#site-legal');
  for (const path of ['/terms', '/privacy', '/pricing', '/contact']) {
    assert.ok(await footer.locator(`a[href="${path}"]`).isVisible(), `Liên kết ${path}`);
  }
  assert.doesNotMatch(await home.innerText(), /Gói hiện tại miễn phí|Dữ liệu mẫu|Cách hoạt động|Đăng ký tài khoản chủ trọ/);
}

await mkdir(shots, { recursive: true });
const browser = await chromium.launch({ headless: true });
try {
  const desktop = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const page = await desktop.newPage();
  await openHome(page);
  await assertAudience(page, true);
  await screenshot(page, 'desktop-staff');
  await radio(page, staffLabel).focus();
  await page.keyboard.press('ArrowRight');
  await assertAudience(page, false);
  assert.equal(await radio(page, tenantLabel).evaluate((el) => el === document.activeElement), true);
  assert.match(await loginRoot(page).locator('[aria-live]').textContent(), /Đã chọn nhóm người thuê/);
  await screenshot(page, 'desktop-tenant');
  await page.reload();
  await assertAudience(page, false);
  await radio(page, staffLabel).click();

  await loginRoot(page).getByLabel('Email hoặc số điện thoại', { exact: true }).fill(admin);
  await password(page).fill('sai-mat-khau');
  const failed = loginResponse(page);
  await submit(page).click();
  const rejected = await failed;
  const rejectedBody = await rejected.json();
  assert.equal(rejected.status(), 401);
  assert.equal(rejectedBody.message, 'Sai tài khoản hoặc mật khẩu');
  const error = loginRoot(page).getByRole('alert');
  await error.waitFor();
  assert.equal(await error.innerText(), rejectedBody.message, 'Hiện lỗi máy chủ');
  assert.equal(await password(page).inputValue(), '');
  assert.ok(await password(page).evaluate((el) => el === document.activeElement), 'Trả tiêu điểm về mật khẩu');
  await screenshot(page, 'desktop-password-error');

  await password(page).fill('Admin@123');
  const staffLogin = loginResponse(page);
  await submit(page).click();
  const staffResponse = await staffLogin;
  assert.equal(staffResponse.status(), 200, 'Đăng nhập chủ trọ thành công');
  const { data: staffSession } = await staffResponse.json();
  await page.waitForURL((url) => url.hash === '#/');
  await page.locator('#app').getByRole('heading', { name: 'Tổng quan', exact: true }).waitFor();
  assert.equal(await page.evaluate(() => sessionStorage.getItem('stayly.session')), staffSession.accessToken);
  assert.ok(await page.locator('#stayly-home').isHidden());
  await screenshot(page, 'desktop-workspace');
  log('Trang chủ, chuyển nhóm bằng bàn phím, lỗi máy chủ và đăng nhập chủ trọ OK');

  async function create(path, data) {
    const response = await page.request.post(`${base}${path}`, {
      headers: { Authorization: `Bearer ${staffSession.accessToken}` }, data,
    });
    assert.ok(response.ok(), `Tạo dữ liệu QA ở ${path}: HTTP ${response.status()}`);
    return (await response.json()).data;
  }
  const fullName = `E2E Cổng người thuê ${tag}`;
  const tenant = await create('/api/chi/tenants', {
    fullName, phoneNumber: `09${tag}62`, identityNumber: `0${tag}6262`, dob: '1995-01-01',
  });
  const account = await create(`/api/tenants/${tenant.tenantId}/account`);
  assert.ok(account.temporaryPassword && account.phoneNumber, 'Đã cấp tài khoản và mật khẩu tạm');

  const mobile = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
  const phone = await mobile.newPage();
  await openHome(phone);
  await assertAudience(phone, false);
  const formBox = await loginRoot(phone).locator('form').boundingBox();
  assert.ok(formBox.y + formBox.height <= (await loginRoot(phone).getByRole('list').boundingBox()).y,
    'Form xuất hiện trước mô tả trên điện thoại');
  assert.ok(formBox.y < (await phone.locator('#home-property').boundingBox()).y);
  await screenshot(phone, 'mobile-tenant');
  await radio(phone, staffLabel).click();
  await assertAudience(phone, true);
  await screenshot(phone, 'mobile-staff');
  await phone.reload();
  await assertAudience(phone, true);
  await radio(phone, tenantLabel).click();
  await phone.setViewportSize({ width: 320, height: 844 });
  assert.ok(await phone.evaluate(() => document.documentElement.scrollWidth <= 320), 'Không tràn ngang ở 320 px');
  await phone.setViewportSize({ width: 390, height: 844 });

  await loginRoot(phone).getByLabel('Email hoặc số điện thoại', { exact: true }).fill(account.phoneNumber);
  await password(phone).fill(account.temporaryPassword);
  const tenantLogin = loginResponse(phone);
  await submit(phone).click();
  const tenantResponse = await tenantLogin;
  assert.equal(tenantResponse.status(), 200, 'Đăng nhập người thuê bằng số điện thoại và mật khẩu tạm');
  const { data: tenantSession } = await tenantResponse.json();
  await phone.waitForURL((url) => url.hash === '#/me');
  assert.equal(await phone.evaluate(() => sessionStorage.getItem('stayly.session')), tenantSession.accessToken);
  assert.equal(tenantSession.mustChangePassword, true);
  const dialog = phone.getByRole('dialog', { name: 'Đổi mật khẩu trước khi làm việc' });
  await dialog.waitFor();
  await screenshot(phone, 'mobile-change-password');
  await dialog.getByLabel('Mật khẩu tạm hiện tại', { exact: true }).fill(account.temporaryPassword);
  await dialog.getByLabel('Mật khẩu mới', { exact: true }).fill(`Qa#${tag}Tn9`);
  const changed = phone.waitForResponse((r) =>
    new URL(r.url()).pathname === '/api/auth/password' && r.request().method() === 'POST');
  await dialog.getByRole('button', { name: 'Đổi mật khẩu', exact: true }).click();
  assert.equal((await changed).status(), 200, 'Người thuê đổi mật khẩu tạm');
  await dialog.waitFor({ state: 'hidden' });
  assert.equal(await phone.evaluate(() => sessionStorage.getItem('stayly.mustChangePassword')), null);
  assert.ok(await phone.getByRole('button', { name: `Đăng xuất ${fullName}` }).isVisible(), 'Đúng phiên người thuê');
  assert.equal(await phone.getByRole('link', { name: 'Trang chủ', exact: true }).getAttribute('aria-current'), 'page');
  await phone.getByRole('heading', { name: 'Hóa đơn gần đây', exact: true }).waitFor();
  await screenshot(phone, 'mobile-workspace');
  log('Trang chủ điện thoại, ghi nhớ nhóm và khu làm việc người thuê OK', shots);
} finally {
  await browser.close();
}
