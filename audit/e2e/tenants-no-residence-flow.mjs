// E2E thật: màn Khách hàng không còn trường bắt đầu/kết thúc cư trú (mốc ngày thuộc hợp đồng).
import { start, assert, log } from './lib.mjs';
const s = await start(); const { page, goto } = s;
await goto('/tenants'); await page.waitForTimeout(2000);
await page.getByRole('button', { name: /Thêm khách/ }).first().click();
const dlg = page.getByRole('dialog').last();
await dlg.waitFor(); await page.waitForTimeout(800);
const text = await dlg.innerText();
assert.ok(!/cư trú/i.test(text), 'form thêm khách không còn trường cư trú: ' + text.split('\n').filter((l) => /cư trú/i.test(l)).join(' | '));
await page.screenshot({ path: 'screens/p8-tenant-form.png' });
await dlg.getByRole('button', { name: /Hủy|Đóng/ }).first().click();
await page.waitForTimeout(500); await page.getByRole('row').nth(1).click();
const drawer = page.getByRole('dialog').last(); await drawer.waitFor();
const dtext = await drawer.innerText();
assert.ok(!/bắt đầu cư trú|kết thúc cư trú/i.test(dtext), 'chi tiết khách không hiện ngày cư trú');
log('Màn Khách hàng: form và chi tiết không còn ngày bắt đầu/kết thúc cư trú');
await s.browser.close(); console.log('PASS tenants-no-residence-flow');
