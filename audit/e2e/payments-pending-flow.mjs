// E2E thật: giao dịch chờ xác nhận (PENDING) và đã đóng (CANCELLED) sau patch_21. Chạy trên bản sao DB có giao dịch QR chờ.
// BASE_URL=http://127.0.0.1:18084 node payments-pending-flow.mjs
import { start, assert, log, fixtureInvoice } from './lib.mjs';

const s = await start();
const { page, api, goto } = s;
// Chọn bộ lọc rồi chờ danh sách tải xong (đổi hai bộ lọc liền nhau làm màn Thanh toán ghép kết quả của các lần tải chồng nhau: lỗi UI có sẵn, ghi trong ledger)
const pick = async (label, value) => {
  const r = page.waitForResponse((x) => x.url().includes('/api/payments?'));
  await page.getByLabel(label).selectOption(value);
  await r; await page.waitForTimeout(500);
};
const SCOPE = 'Chọn tháng của giao dịch', STATUS = 'Lọc theo trạng thái giao dịch';
const list = async (status) => (await api('GET', `/api/payments?status=${status}&size=100`)).items;

// Dựng hai hóa đơn riêng, mỗi hóa đơn một giao dịch QR chờ (xác nhận một khoản đủ tiền sẽ tự đóng các giao dịch chờ khác của CÙNG hóa đơn)
const fA = await fixtureInvoice(api, { label: 'PA' });
const fB = await fixtureInvoice(api, { label: 'PB' });
const qr = async (f) => (await api('POST', '/api/payments/qr', { invoiceId: f.invoice.invoiceId, method: 'QR_CODE' })).payment;
const qa = await qr(fA), qb = await qr(fB);
assert.equal(qa.status, 'PENDING', 'giao dịch QR mới tạo phải là PENDING');
const pending0 = await list('PENDING');
assert.ok(pending0.some((x) => x.transactionId === qa.transactionId) && pending0.some((x) => x.transactionId === qb.transactionId));
assert.equal((await list('FAILED')).length, 0, 'không còn giao dịch FAILED đại diện cho "đang chờ"');
log(`PENDING ban đầu: ${pending0.length} (gồm 2 giao dịch vừa tạo)`);

// ---- Màn Thanh toán: bộ lọc "Chờ xác nhận" hiện đúng và có nút Xác nhận
await goto('/payments');
await pick(SCOPE, 'all');
await pick(STATUS, 'PENDING');
const confirmBtns = page.getByRole('row').getByRole('button', { name: 'Xác nhận', exact: true });
await confirmBtns.first().waitFor();
const rows = await confirmBtns.count();
assert.equal(rows, pending0.length, 'mỗi giao dịch chờ có một nút Xác nhận trên giao diện');
await page.screenshot({ path: 'screens/p1-pending-list.png', fullPage: false });

// ---- Xác nhận giao dịch đầu tiên bằng UI: thành SUCCESS và hóa đơn được cộng đúng số tiền
const t1 = pending0.find((x) => x.transactionId === qa.transactionId);
const invBefore = await api('GET', `/api/invoices/${t1.invoiceId}`);
await page.getByRole('row').filter({ hasText: t1.transactionCode }).getByRole('button', { name: 'Xác nhận' }).click();
const dlg = page.getByRole('dialog').last();
await Promise.all([
  page.waitForResponse((r) => r.url().includes(`/api/payments/${t1.transactionId}/confirm`) && r.ok()),
  dlg.getByRole('button', { name: 'Xác nhận thanh toán', exact: true }).click(),
]);
const t1After = await api('GET', `/api/payments/${t1.transactionId}`);
assert.equal(t1After.status, 'SUCCESS', 'giao dịch đã xác nhận phải là SUCCESS');
const invAfter = await api('GET', `/api/invoices/${t1.invoiceId}`);
const paid = (i) => Number(i.paidAmount ?? i.invoice?.paidAmount ?? 0);
assert.equal(paid(invAfter) - paid(invBefore), Number(t1.amountPaid), 'hóa đơn được cộng đúng số tiền một lần');
log('Xác nhận bằng giao diện: PENDING -> SUCCESS, hóa đơn cộng đúng');

// ---- Xác nhận lại lần hai bị chặn, không cộng đôi
const again = await s.raw('POST', `/api/payments/${t1.transactionId}/confirm`, { amountReceived: Number(t1.amountPaid) });
assert.equal(again.status(), 409, 'xác nhận lần hai phải 409');
assert.equal(paid(await api('GET', `/api/invoices/${t1.invoiceId}`)), paid(invAfter), 'không cộng đôi');

// ---- Đóng giao dịch chờ thứ hai bằng UI: thành CANCELLED (không phải REVERSED) và hiện ở bộ lọc "Đã đóng"
const t2 = pending0.find((x) => x.transactionId === qb.transactionId);
await goto('/payments');
await pick(SCOPE, 'all');
await pick(STATUS, 'PENDING');
await page.getByRole('row').filter({ hasText: t2.transactionCode }).first().click();
await page.getByRole('button', { name: 'Đóng giao dịch chờ' }).first().click();
await page.getByRole('dialog').last().getByRole('button', { name: /Đóng giao dịch/ }).last().click();
await page.waitForResponse((r) => r.url().includes(`/api/payments/${t2.transactionId}/cancel`) && r.ok());
const t2After = await api('GET', `/api/payments/${t2.transactionId}`);
assert.equal(t2After.status, 'CANCELLED', 'giao dịch chờ bị đóng phải là CANCELLED');
await pick(STATUS, 'CANCELLED');
await page.getByRole('row').filter({ hasText: t2.transactionCode }).first().waitFor();
await page.screenshot({ path: 'screens/p1-cancelled-list.png', fullPage: false });
log('Đóng giao dịch chờ bằng giao diện: PENDING -> CANCELLED, hiện ở bộ lọc "Đã đóng"');

// ---- Giao dịch đã thu không đóng được
const closeSuccess = await s.raw('POST', `/api/payments/${t1.transactionId}/cancel`);
assert.equal(closeSuccess.status(), 409, 'không đóng được giao dịch SUCCESS');

// ---- Báo cáo đối soát: giao dịch chờ và đã đóng được đếm riêng, không vào "thất bại" hoặc "đảo"
const rep = await api('GET', '/api/payment-reports/daily?from=2026-01-01&to=2026-12-31');
const sm = rep.summary ?? rep;
const inRange = (x) => x.paymentDate.startsWith('2026');
const sum = (a) => a.reduce((n, x) => n + Number(x.amountPaid), 0);
const pendNow = (await list('PENDING')).filter(inRange), canNow = (await list('CANCELLED')).filter(inRange), revNow = (await list('REVERSED')).filter(inRange);
assert.equal(sm.failedTransactions, 0, 'không có giao dịch thất bại');
assert.equal(sm.pendingCount, pendNow.length, 'báo cáo đếm đúng số giao dịch còn chờ');
assert.equal(sm.cancelledCount, canNow.length, 'báo cáo đếm đúng số giao dịch đã đóng');
assert.ok(canNow.length >= 1, 'có ít nhất giao dịch vừa đóng');
assert.equal(Number(sm.reversedAmount), sum(revNow), 'tiền đảo chỉ gồm giao dịch REVERSED thật, không lẫn giao dịch đã đóng');
log('Báo cáo đối soát đếm PENDING/CANCELLED riêng, đảo = 0');

await s.browser.close();
console.log('PASS payments-pending-flow');
