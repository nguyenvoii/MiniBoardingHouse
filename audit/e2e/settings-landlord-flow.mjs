// E2E thật: màn Cài đặt > Khu trọ và tầng lưu thông tin bên cho thuê + nội quy; form lập hợp đồng có phương thức thanh toán.
import { start, assert, log } from './lib.mjs';
const s = await start(); const { page, api, goto } = s;
const stamp = String(Date.now()).slice(-5);
await goto('/settings');
await page.getByText('Khu trọ và tầng').first().click();
await page.getByRole('row').filter({ hasText: 'Khu trọ Stayly' }).first().getByRole('button', { name: 'Sửa' }).click();
const dlg = page.getByRole('dialog').last();
await dlg.getByLabel('Họ tên chủ trọ đứng tên hợp đồng').fill(`Chủ Trọ ${stamp}`);
await dlg.getByLabel('Địa chỉ bên cho thuê').fill('99 Lê Lợi, Quận 1');
await dlg.getByLabel('CCCD bên cho thuê').fill('12345'); // sai: phải 9 hoặc 12 chữ số
await dlg.getByRole('button', { name: /Lưu/ }).click();
await page.waitForTimeout(800);
const bad = await api('GET', '/api/chi/properties/default');
assert.notEqual(bad.landlordIdentityNumber, '12345', 'CCCD sai độ dài không được lưu');
await dlg.getByLabel('CCCD bên cho thuê').fill('079123456789');
await dlg.getByLabel('Số điện thoại bên cho thuê').fill('0901000222');
await dlg.getByLabel('Nội quy').fill('Không hút thuốc trong phòng.');
await dlg.getByRole('button', { name: /Lưu/ }).click();
await page.waitForResponse((r) => r.url().includes('/api/chi/properties/') && r.request().method() === 'PUT' && r.ok());
await page.waitForTimeout(1500); await page.waitForLoadState('networkidle');
const saved = await api('GET', '/api/chi/properties/default');
assert.equal(saved.landlordName, `Chủ Trọ ${stamp}`); assert.equal(saved.landlordIdentityNumber, '079123456789'); assert.equal(saved.houseRules, 'Không hút thuốc trong phòng.');
await page.screenshot({ path: 'screens/p7-property-saved.png' });
log('Khu trọ: lưu 5 trường mới, CCCD sai độ dài bị chặn');

await goto('/contracts');
await page.getByRole('button', { name: /Lập hợp đồng/ }).first().click();
const f = page.getByRole('dialog').last();
await f.getByLabel('Phương thức thanh toán').waitFor();
const opts = await f.getByLabel('Phương thức thanh toán').locator('option').allInnerTexts();
assert.ok(opts.some((o) => /Tiền mặt/.test(o)) && opts.some((o) => /Chuyển khoản/.test(o)), `ô phương thức thanh toán có lựa chọn: ${opts}`);
await page.screenshot({ path: 'screens/p7-contract-form.png' });
log('Form lập hợp đồng có ô Phương thức thanh toán:', opts.join(' | '));
await s.browser.close(); console.log('PASS settings-landlord-flow');
