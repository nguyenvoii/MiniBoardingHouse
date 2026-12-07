// E2E thật UC110, UC111, UC114, UC115: khách báo sự cố/kiểm tra công tơ -> phân công -> xử lý -> hoàn tất -> điều chỉnh hóa đơn -> đánh giá.
import { start, assert, log, base, fixtureInvoice, tenantToken, openAs } from './lib.mjs';

const s = await start();
const { page, api, goto, status } = s;
const toast = (t) => page.getByText(t, { exact: true }).waitFor();
const fx = await fixtureInvoice(api, { label: 'MT' });
const inv = fx.invoice;
const tTok = await tenantToken(s, fx.tenant.tenantId);
const t = await openAs(s, tTok, { width: 420, height: 900 });

// ---------- UC110/111 khách báo "nghi công tơ tính sai" (khẩn)
await t.page.goto(`${base}/#/me/support`); await t.page.waitForLoadState('networkidle');
await t.page.getByRole('button', { name: 'Báo sự cố', exact: true }).click();
const td = t.page.getByRole('dialog', { name: 'Báo sự cố', exact: true });
const otherRepair = td.locator('summary').filter({ hasText: /^Báo sự cố ngoài bảng giá$/ });
const category = td.getByLabel('Nhóm sự cố', { exact: true });
await otherRepair.waitFor();
if (!(await category.isVisible())) await otherRepair.click();
await category.selectOption('METER_CHECK');
const submit = td.getByRole('button', { name: 'Gửi yêu cầu', exact: true });
await submit.click();
await td.getByRole('alert').getByText('Nhập mô tả ngắn về sự cố.', { exact: true }).waitFor();
await td.getByLabel('Mô tả ngắn', { exact: true }).fill('Số điện tháng này cao bất thường, xin kiểm tra công tơ');
await td.locator('summary').filter({ hasText: 'Thêm chi tiết' }).click();
await td.getByLabel('Mức độ', { exact: true }).selectOption('URGENT');
await submit.click();
await t.page.getByText('Đã gửi yêu cầu').first().waitFor();
const tick = (await api('GET', '/api/maintenance-requests?size=100')).items.find((x) => x.roomCode === fx.room.roomCode);
assert.ok(tick && tick.category === 'METER_CHECK' && tick.priority === 'URGENT' && tick.status === 'OPEN');
log('UC110/111 khách gửi yêu cầu kiểm tra công tơ OK');

// ---------- UC114 phân công, bắt đầu, hoàn tất
await goto('/maintenance');
const open = async () => {
  await page.getByRole('row').filter({ hasText: fx.room.roomCode }).click();
  return page.locator('dialog[open]').last();
};
let dlg = await open();
await dlg.getByRole('button', { name: 'Từ chối', exact: true }).waitFor();
await dlg.getByRole('heading', { name: 'Ai chịu phí', exact: true }).waitFor();
await dlg.getByRole('button', { name: 'Giao người khác', exact: true }).click();
const assignment = page.getByRole('dialog', { name: 'Phân công xử lý', exact: true });
await assignment.getByRole('searchbox', { name: 'Người xử lý' }).click();
await assignment.getByRole('option', { name: /\(tôi\)$/ }).click();
await assignment.getByRole('button', { name: 'Phân công', exact: true }).click();
await toast('Đã tiếp nhận yêu cầu');
assert.equal((await api('GET', `/api/maintenance-requests/${tick.requestId}`)).status, 'ASSIGNED');
await page.reload();
dlg = await open();
await dlg.getByRole('button', { name: 'Bắt đầu xử lý' }).click();
await page.getByRole('dialog', { name: 'Bắt đầu xử lý', exact: true }).getByRole('button', { name: 'Bắt đầu xử lý', exact: true }).click();
await toast('Đã bắt đầu xử lý');
assert.equal((await api('GET', `/api/maintenance-requests/${tick.requestId}`)).status, 'IN_PROGRESS');
await page.reload();
dlg = await open();
await dlg.getByRole('button', { name: 'Ghi kết quả, hoàn tất' }).click();
let rs = page.getByRole('dialog').last();
await rs.getByPlaceholder('0').fill('-5');
await rs.getByRole('button', { name: 'Hoàn tất', exact: true }).click();
await rs.locator('.form-error, [role=alert]').first().waitFor(); // chi phí âm bị từ chối
await rs.getByPlaceholder('0').fill('35000');
await rs.getByPlaceholder('Đã làm gì, thay linh kiện gì').fill('Kiểm tra công tơ: đọc nhầm số, đã hiệu chỉnh');
await rs.getByRole('button', { name: 'Hoàn tất', exact: true }).click();
await toast('Đã hoàn tất');
let cur = await api('GET', `/api/maintenance-requests/${tick.requestId}`);
assert.equal(cur.status, 'RESOLVED');
assert.equal(cur.log.repairCost, 35000);
log('UC114 phân công / xử lý / chi phí OK');

// ---------- UC111 điều chỉnh hóa đơn theo kết quả kiểm tra
await page.reload();
dlg = await open();
await dlg.getByText('Chờ xác nhận hoàn tất', { exact: true }).waitFor();
assert.equal(await dlg.getByRole('button', { name: 'Xác nhận tính vào khách', exact: true }).count(), 0, 'chi phí chưa quyết bên chịu phí thì chưa thể tính vào khách');
await dlg.getByRole('button', { name: 'Điều chỉnh hóa đơn' }).click();
const ad = page.getByRole('dialog').last();
await ad.getByRole('searchbox', { name: 'Hóa đơn cần điều chỉnh' }).fill(inv.invoiceCode);
await ad.getByRole('option', { name: new RegExp(inv.invoiceCode) }).click();
await ad.getByRole('button', { name: 'Điều chỉnh hóa đơn' }).click();
await ad.getByText('Nhập số tiền giảm lớn hơn 0 và lý do.', { exact: true }).waitFor();
await ad.getByLabel('Số tiền giảm').fill(String(inv.remainingAmount + 1000));
await ad.getByLabel('Lý do điều chỉnh').fill('Vượt số còn nợ');
await ad.getByRole('button', { name: 'Điều chỉnh hóa đơn' }).click();
await ad.getByText(/Số tiền giảm vượt quá số còn nợ/).waitFor();
assert.equal((await api('GET', `/api/invoices/${inv.invoiceId}`)).totalAmount, inv.totalAmount, 'giảm vượt số nợ bị từ chối');
await ad.getByLabel('Số tiền giảm').fill('150000');
await ad.getByLabel('Lý do điều chỉnh').fill('Công tơ đọc nhầm, giảm 150.000');
await ad.getByRole('button', { name: 'Điều chỉnh hóa đơn' }).click();
await toast('Đã điều chỉnh hóa đơn theo kết quả kiểm tra');
assert.equal((await api('GET', `/api/invoices/${inv.invoiceId}`)).totalAmount, inv.totalAmount - 150000);
log('UC111 điều chỉnh hóa đơn OK');

// ---------- UC114 xác nhận hoàn tất; UC115 khách đánh giá
await page.reload();
dlg = await open();
await dlg.getByRole('button', { name: 'Xác nhận hoàn tất' }).click();
await page.getByRole('dialog', { name: 'Đóng yêu cầu sửa chữa', exact: true }).getByRole('button', { name: 'Đóng yêu cầu sửa chữa', exact: true }).click();
await toast('Đã hoàn tất yêu cầu');
assert.equal((await api('GET', `/api/maintenance-requests/${tick.requestId}`)).status, 'CLOSED');
await page.getByRole('row').filter({ hasText: fx.room.roomCode }).getByText('Hoàn thành', { exact: true }).waitFor();
await t.page.goto(`${base}/#/me/support`); await t.page.reload(); await t.page.waitForLoadState('networkidle');
await t.page.getByRole('button', { name: /Đánh giá/ }).first().click();
const rt = t.page.getByRole('dialog', { name: 'Đánh giá chất lượng xử lý', exact: true });
await rt.getByLabel('Mức độ hài lòng', { exact: true }).selectOption('4');
await rt.getByRole('button', { name: 'Gửi đánh giá' }).click();
await t.page.getByText('Cảm ơn bạn đã đánh giá').first().waitFor();
cur = await api('GET', `/api/maintenance-requests/${tick.requestId}`);
assert.equal(cur.log.tenantRating, 4);
assert.equal(await status(tTok, 'POST', `/api/me/maintenance-requests/${tick.requestId}/rating`, { rating: 5 }), 400, 'đánh giá lần hai bị từ chối');
assert.ok([400, 409].includes(await status(tTok, 'POST', `/api/me/maintenance-requests/${tick.requestId}/rating`, { rating: 9 })), 'ngoài 1-5 bị từ chối');
log('UC115 đánh giá OK');

// ---------- phân quyền
const reader = await s.staffToken('METER_READER');
for (const [m, u, d] of [['GET', '/api/maintenance-requests'], ['PATCH', `/api/maintenance-requests/${tick.requestId}/assign`, { staffId: 1 }], ['POST', `/api/maintenance-requests/${tick.requestId}/invoice-adjustment`, { invoiceId: inv.invoiceId, reduceAmount: 1, reason: 'x' }]]) {
  assert.ok([401, 403].includes(await status(reader.token, m, u, d)), `METER_READER ${m} ${u} bị chặn`);
}
assert.equal(await status(tTok, 'GET', '/api/maintenance-requests'), 403, 'khách không dùng API quản lý sự cố');
const other = await fixtureInvoice(api, { label: 'MT2' });
const oTok = await tenantToken(s, other.tenant.tenantId);
assert.ok([403, 404].includes(await status(oTok, 'POST', `/api/me/maintenance-requests/${tick.requestId}/rating`, { rating: 3 })), 'khách khác không đánh giá sự cố của người khác');
log('phân quyền sự cố OK');

console.log(JSON.stringify({ ok: true, request: tick.requestId }));
await s.browser.close();
