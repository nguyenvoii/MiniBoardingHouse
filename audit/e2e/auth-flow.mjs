// E2E thật UC3–UC13: đăng nhập/đăng xuất, quên/đổi mật khẩu, hồ sơ, ảnh, nhân viên, tài khoản khách, phân quyền, nhật ký.
// Mã OTP lấy từ log của backend QA (LogNotificationSender in mã khi chưa cấu hình SMTP/SMS).
import fs from 'node:fs';
import { start, assert, tag, log, base, openAs } from './lib.mjs';

const LOG = process.env.QA_LOG ?? 'target/qa-18091.log';
const otpFor = async (recipient) => {
  const prefix = `den=${recipient} | Mã đặt lại mật khẩu Stayly: `;
  for (let i = 0; i < 20; i++) {
    const text = fs.readFileSync(LOG, 'utf8');
    const at = text.lastIndexOf(prefix);
    const code = at < 0 ? '' : text.slice(at + prefix.length, at + prefix.length + 6);
    if (/^\d{6}$/.test(code)) return code;
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error(`không thấy mã OTP cho ${recipient} trong log`);
};
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');

const s = await start();
const { browser, page, api, goto, status } = s;
const login = async (pg, identifier, password) => {
  await pg.goto(`${base}/`);
  const home = pg.locator('#home-login');
  await home.getByLabel('Email hoặc số điện thoại', { exact: true }).fill(identifier);
  await home.getByLabel('Mật khẩu', { exact: true }).fill(password);
  const response = pg.waitForResponse((r) =>
    new URL(r.url()).pathname === '/api/auth/login' && r.request().method() === 'POST');
  await home.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  return response;
};

// UC1/UC2 khởi tạo chủ trọ đầu tiên thuộc việc thiết lập hệ thống.
// Trên DB QA đã có chủ trọ, dùng API cấp tài khoản nội bộ để dựng dữ liệu UC3–UC7 và UC13.
const ctx1 = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
const p1 = await ctx1.newPage();
const email = `e2e.owner.${tag}@example.test`;
const fullName = `E2E Chủ trọ ${tag}`;
const owner = await api('POST', '/api/owners', { fullName, email });
assert.ok(owner.temporaryPassword, 'Đồng chủ trọ được cấp mật khẩu tạm');
const firstLogin = await s.loginApi(email, owner.temporaryPassword);
assert.ok(firstLogin?.accessToken, 'Đăng nhập tài khoản QA bằng mật khẩu tạm');
const pass = `Qa#${tag}Ow1`;
const changed = await s.raw('POST', '/api/auth/password', {
  currentPassword: owner.temporaryPassword, newPassword: pass,
}, firstLogin.accessToken);
assert.equal(changed.status(), 200, 'Chuẩn bị mật khẩu cho tài khoản QA');

// ---------- UC3 đăng nhập / đăng xuất / giữ phiên theo vai trò
assert.equal((await login(p1, email, 'sai-mat-khau-1')).status(), 401);
await p1.locator('#home-login').getByRole('alert').getByText('Sai tài khoản hoặc mật khẩu').waitFor();
assert.equal((await login(p1, email, pass)).status(), 200);
await p1.waitForURL((url) => url.hash === '#/');
await p1.waitForFunction(() => !!sessionStorage.getItem('stayly.session'));
await p1.reload();
await p1.getByRole('heading', { name: 'Tổng quan', exact: true }).waitFor();
assert.ok(await p1.evaluate(() => !!sessionStorage.getItem('stayly.session')), 'Phiên được giữ sau khi tải lại');
await p1.getByText(fullName, { exact: true }).first().waitFor();
await p1.getByRole('button', { name: 'Đăng xuất', exact: true }).click();
await p1.waitForURL((url) => url.hash === '#/login');
assert.equal(await p1.evaluate(() => sessionStorage.getItem('stayly.session')), null);
log('UC3 đăng nhập / đăng xuất OK');

// ---------- UC4 quên mật khẩu -> kiểm tra mã -> đặt lại mật khẩu
await p1.goto(`${base}/`);
await p1.locator('#home-login').getByRole('button', { name: 'Quên mật khẩu?', exact: true }).click();
let dlg = p1.getByRole('dialog', { name: 'Đặt lại mật khẩu' });
await dlg.getByLabel('Email hoặc số điện thoại', { exact: true }).fill(email);
await dlg.getByRole('button', { name: 'Gửi mã xác nhận', exact: true }).click();
await dlg.getByText(/Nếu tài khoản tồn tại, mã xác nhận đã được gửi qua email/).waitFor();
const otp = await otpFor(email);
await dlg.getByLabel('Mã xác nhận', { exact: true }).fill(otp === '111111' ? '222222' : '111111');
await dlg.getByRole('button', { name: 'Tiếp tục', exact: true }).click();
await dlg.getByRole('alert').getByText('Mã xác thực không đúng hoặc đã hết hạn').waitFor();
assert.equal(await dlg.getByLabel('Mật khẩu mới', { exact: true }).count(), 0, 'Mã sai chưa sang bước đặt mật khẩu');
await dlg.getByLabel('Mã xác nhận', { exact: true }).fill(otp);
await dlg.getByRole('button', { name: 'Tiếp tục', exact: true }).click();
const resetPass = `New#${tag}pw2`;
await dlg.getByLabel('Mật khẩu mới', { exact: true }).fill(resetPass);
await dlg.getByLabel('Nhập lại mật khẩu mới', { exact: true }).fill(resetPass);
await dlg.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
await dlg.waitFor({ state: 'hidden' });
await p1.getByText('Đã đặt lại mật khẩu. Hãy đăng nhập bằng mật khẩu mới.', { exact: true }).waitFor();
const oldLogin = await p1.request.post(`${base}/api/auth/login`, { data: { identifier: email, password: pass } });
assert.equal(oldLogin.status(), 401, 'Mật khẩu cũ hết hiệu lực');
assert.equal((await login(p1, email, resetPass)).status(), 200);
await p1.waitForURL((url) => url.hash === '#/');
await p1.waitForFunction(() => !!sessionStorage.getItem('stayly.session'));
log('UC4 quên/đặt lại mật khẩu OK');

// ---------- UC5 đổi mật khẩu, UC6 hồ sơ, UC7 ảnh đại diện
await p1.goto(`${base}/#/profile`); await p1.waitForLoadState('networkidle');
await p1.getByLabel('Mật khẩu hiện tại').fill('sai-mat-khau');
await p1.getByLabel('Mật khẩu mới', { exact: false }).first().fill(`Chg#${tag}pw3`);
await p1.getByRole('button', { name: 'Đổi mật khẩu', exact: true }).click();
await p1.getByRole('dialog', { name: 'Đổi mật khẩu của tôi', exact: true }).getByRole('button', { name: 'Đổi mật khẩu', exact: true }).click();
await p1.getByRole('dialog', { name: 'Đổi mật khẩu của tôi', exact: true }).getByRole('alert').waitFor();
await p1.getByRole('dialog', { name: 'Đổi mật khẩu của tôi', exact: true }).getByRole('button', { name: 'Hủy bỏ', exact: true }).click(); // mật khẩu hiện tại sai
await p1.getByLabel('Mật khẩu hiện tại').fill(resetPass);
await p1.getByLabel('Mật khẩu mới', { exact: false }).first().fill('123'); // yếu
await p1.getByRole('button', { name: 'Đổi mật khẩu', exact: true }).click();
await p1.getByRole('dialog', { name: 'Đổi mật khẩu của tôi', exact: true }).getByRole('button', { name: 'Đổi mật khẩu', exact: true }).click();
await p1.getByRole('dialog', { name: 'Đổi mật khẩu của tôi', exact: true }).getByRole('alert').waitFor();
await p1.getByRole('dialog', { name: 'Đổi mật khẩu của tôi', exact: true }).getByRole('button', { name: 'Hủy bỏ', exact: true }).click();
await p1.getByLabel('Mật khẩu mới', { exact: false }).first().fill(`Chg#${tag}pw3`);
await p1.getByRole('button', { name: 'Đổi mật khẩu', exact: true }).click();
await p1.getByRole('dialog', { name: 'Đổi mật khẩu của tôi', exact: true }).getByRole('button', { name: 'Đổi mật khẩu', exact: true }).click();
await p1.getByText('Đã đổi mật khẩu').first().waitFor();
assert.ok((await s.page.request.post(`${base}/api/auth/login`, { data: { identifier: email, password: `Chg#${tag}pw3` } })).ok(), 'đăng nhập bằng mật khẩu mới');
log('UC5 đổi mật khẩu OK');
await p1.getByLabel('Họ tên').fill(`E2E Chủ trọ ${tag} sửa`);
await p1.getByLabel('Số điện thoại', { exact: true }).first().fill(`09${tag}81`);
await p1.getByRole('button', { name: 'Lưu hồ sơ' }).click();
await p1.getByText('Đã lưu hồ sơ').first().waitFor();
const tok1 = (await (await s.page.request.post(`${base}/api/auth/login`, { data: { identifier: email, password: `Chg#${tag}pw3` } })).json()).data.accessToken;
const prof = (await (await s.page.request.get(`${base}/api/auth/profile`, { headers: { Authorization: `Bearer ${tok1}` } })).json()).data;
assert.equal(prof.fullName, `E2E Chủ trọ ${tag} sửa`);
assert.equal(prof.phoneNumber, `09${tag}81`);
log('UC6 cập nhật hồ sơ OK');
await p1.getByLabel('Ảnh đại diện').setInputFiles({ name: 'ghi-chu.txt', mimeType: 'text/plain', buffer: Buffer.from('không phải ảnh') });
await p1.getByRole('button', { name: 'Lưu ảnh đại diện' }).click();
await p1.locator('.form-error, [role=alert]').first().waitFor();
await p1.getByLabel('Ảnh đại diện').setInputFiles({ name: 'a.png', mimeType: 'image/png', buffer: png });
await p1.getByRole('button', { name: 'Lưu ảnh đại diện' }).click();
await p1.waitForTimeout(1200);
const prof2 = (await (await s.page.request.get(`${base}/api/auth/profile`, { headers: { Authorization: `Bearer ${tok1}` } })).json()).data;
assert.ok(prof2.avatarUrl, 'ảnh đại diện được lưu');
log('UC7 ảnh đại diện OK');

// ---------- UC8/UC9 nhân viên: thêm, sửa vai trò, khóa/mở khóa
await goto('/staff'); await page.waitForTimeout(800);
await page.getByRole('button', { name: 'Thêm nhân viên' }).click();
dlg = page.getByRole('dialog').last();
await dlg.getByRole('button', { name: 'Tạo tài khoản' }).click();
await dlg.locator('.form-error, [role=alert]').first().waitFor();
const staffMail = `e2e.staff.${tag}@example.test`;
await dlg.getByLabel('Họ tên').fill(`E2E Thu ngân ${tag}`);
await dlg.getByLabel('Email').fill(staffMail);
await dlg.getByRole('button', { name: 'Tạo tài khoản' }).click();
const passwordPlate = dlg.locator('.qr-box .plate');
await passwordPlate.waitFor();
const tempPass = (await passwordPlate.innerText()).trim();
assert.ok(tempPass, 'Nhân viên được cấp mật khẩu tạm');
await dlg.getByRole('button', { name: 'Xong' }).click();
await goto('/billing'); await goto('/staff'); await page.waitForTimeout(800);
await page.getByRole('row').filter({ hasText: `E2E Thu ngân ${tag}` }).first().waitFor();
const st = (await api('GET', `/api/staff?keyword=${encodeURIComponent(staffMail)}`)).items[0];
assert.ok(st && st.roles.includes('CASHIER') && st.status === 'ACTIVE');
// sửa: đổi sang người ghi chỉ số
await page.getByRole('row').filter({ hasText: `E2E Thu ngân ${tag}` }).getByRole('button', { name: 'Sửa' }).click();
dlg = page.getByRole('dialog').last();
await dlg.getByRole('checkbox', { name: /Ghi chỉ số/ }).check();
await dlg.getByRole('checkbox', { name: /Thu ngân/ }).uncheck();
await dlg.getByRole('button', { name: 'Lưu', exact: true }).click();
await page.waitForTimeout(1200);
assert.deepEqual((await api('GET', `/api/staff/${st.userId}`)).roles, ['METER_READER']);
// khóa: không đăng nhập được, mở khóa: đăng nhập lại được
await page.getByRole('row').filter({ hasText: `E2E Thu ngân ${tag}` }).getByRole('button', { name: 'Khóa', exact: true }).click();
await page.getByRole('dialog').last().getByRole('button', { name: 'Khóa', exact: true }).click();
await page.waitForTimeout(1200);
const staffLoginOk = async () => (await s.page.request.post(`${base}/api/auth/login`, { data: { identifier: staffMail, password: tempPass } })).ok();
assert.equal(await staffLoginOk(), false, 'tài khoản bị khóa không đăng nhập được');
await page.getByRole('row').filter({ hasText: `E2E Thu ngân ${tag}` }).getByRole('button', { name: 'Mở khóa' }).click();
await page.getByRole('dialog').last().getByRole('button', { name: 'Mở khóa', exact: true }).click();
await page.waitForTimeout(1200);
{ const r = await s.page.request.post(`${base}/api/auth/login`, { data: { identifier: staffMail, password: tempPass } }); assert.equal(r.ok(), true, `mở khóa đăng nhập lại được: ${r.status()} ${(await r.text()).slice(0, 200)}`); }
log('UC8/UC9 nhân viên OK');

// ---------- UC10 cấp tài khoản cho khách thuê trên UI
const fxTenant = await api('POST', '/api/chi/tenants', { fullName: `E2E Khách TK ${tag}`, phoneNumber: `09${tag}91`, identityNumber: `0${tag}9191`, dob: '1995-01-01' });
await goto('/tenants'); await goto('/billing'); await goto('/tenants'); await page.waitForTimeout(1000);
await page.getByPlaceholder('Tên, số điện thoại, CCCD hoặc phòng').fill(`09${tag}91`);
await page.getByRole('row').filter({ hasText: `E2E Khách TK ${tag}` }).first().click();
dlg = page.getByRole('dialog').last();
await dlg.getByRole('button', { name: 'Cấp tài khoản đăng nhập' }).click();
await page.getByRole('dialog', { name: 'Cấp tài khoản đăng nhập', exact: true }).getByRole('button', { name: 'Cấp tài khoản', exact: true }).click();
await page.getByText('Mật khẩu tạm', { exact: true }).first().waitFor();
await page.getByRole('dialog').last().getByRole('button', { name: 'Xong' }).click();
const acct = await api('GET', `/api/tenants/${fxTenant.tenantId}/account`);
assert.ok(acct.exists, 'tài khoản khách có trong DB');
assert.equal(acct.phoneNumber, `09${tag}91`, 'Tài khoản gắn đúng số điện thoại của khách');
log('UC10 cấp tài khoản cho khách OK');

// ---------- UC11/UC12 phân quyền
await page.evaluate(() => document.querySelectorAll('dialog[open]').forEach((d) => d.close()));
await goto('/billing'); await goto('/staff'); await page.waitForTimeout(800);
await page.getByRole('button', { name: 'Quyền theo vai trò' }).click();
dlg = page.getByRole('dialog').last();
await dlg.getByRole('columnheader').nth(2).waitFor();
assert.ok((await dlg.getByRole('row').count()) > 5, 'bảng quyền có nhiều dòng');
const reader = await s.staffToken('METER_READER');
const cashier = await s.staffToken('CASHIER');
const manager = await s.staffToken('MANAGER');
const rd = await openAs(s, reader.token);
await rd.page.goto(`${base}/#/staff`); await rd.page.waitForLoadState('networkidle');
await rd.page.getByText('Bạn không có quyền mở màn này').waitFor();
await rd.page.goto(`${base}/#/billing`); await rd.page.waitForLoadState('networkidle');
await rd.page.getByText('Bạn không có quyền mở màn này').waitFor();
for (const [tok, name, url, expected] of [[reader.token, 'METER_READER', '/api/payments', 403], [reader.token, 'METER_READER', '/api/staff', 403], [cashier.token, 'CASHIER', '/api/staff', 403], [cashier.token, 'CASHIER', '/api/payments', 200], [cashier.token, 'CASHIER', '/api/meter-periods?propertyId=1', 403], [manager.token, 'MANAGER', '/api/staff', 200], [manager.token, 'MANAGER', '/api/activity-logs', 403], [manager.token, 'MANAGER', '/api/auth/activity', 200]]) {
  const got = await status(tok, 'GET', url);
  assert.equal(got, expected, `${name} GET ${url} phải ${expected} (được ${got})`);
}
assert.equal(await status(manager.token, 'POST', '/api/staff', { fullName: 'x', email: 'x@example.test', roles: ['CASHIER'] }), 403, 'chỉ chủ trọ thêm nhân viên');
log('UC11/UC12 phân quyền OK');

// ---------- UC13 nhật ký thao tác
await goto('/activity'); await page.waitForTimeout(1000);
await page.getByLabel('Tìm trong nhật ký').fill(`E2E Chủ trọ ${tag}`);
await page.getByRole('row').filter({ hasText: 'Đổi mật khẩu' }).first().waitFor();
await page.getByRole('row').filter({ hasText: 'Sửa hồ sơ' }).first().waitFor();
await page.getByRole('row').filter({ hasText: 'Đăng nhập' }).first().waitFor();
const mgr = await openAs(s, manager.token);
await mgr.page.goto(`${base}/#/activity`); await mgr.page.waitForLoadState('networkidle');
await mgr.page.getByText('Bạn không có quyền mở màn này').waitFor();
log('UC13 nhật ký OK');

console.log(JSON.stringify({ ok: true }));
await browser.close();
