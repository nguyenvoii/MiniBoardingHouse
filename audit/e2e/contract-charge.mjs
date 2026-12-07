// Chỉ chạy trên app dùng MBH_P123_TMP.
import { mkdir } from 'node:fs/promises';
import { assert, base, fixtureInvoice, openAs, start, tag, tenantToken } from './lib.mjs';

const s = await start();
const { page, api, goto } = s;
const shots = `audit/e2e/artifacts/contract-charge-${tag}`;
const amount = (n) => new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 }).format(n);
const button = (scope, name) => scope.getByRole('button', { name, exact: true });
const dialog = (scope, name) => scope.getByRole('dialog', { name, exact: true });
const row = (scope, description) => scope.getByRole('row').filter({ hasText: description });
const screenshot = (p, name) => p.screenshot({ path: `${shots}/${name}.png`, fullPage: true });
const post = (path) => page.waitForResponse((r) => new URL(r.url()).pathname === path && r.request().method() === 'POST');
const data = async (pending) => {
  const response = await pending;
  const body = await response.json();
  assert.ok(response.ok(), `${response.url()} → ${response.status()} ${body.message ?? ''}`);
  return body.data;
};

try {
  await mkdir(shots, { recursive: true });
  const fx = await fixtureInvoice(api, { label: 'CHG', draftOnly: true });
  const period = `/api/billing/periods/${fx.billingPeriodId}`;
  const contractPath = `/api/contracts/${fx.contract.contractId}`;
  const charges = `${contractPath}/charges`;
  const contract = (await api('GET', contractPath)).contract;
  const chargeDescription = `Thay tay nắm cửa ${tag}`;
  const discountDescription = `Hỗ trợ tiền thuê ${tag}`;
  const pendingDescription = `Thay thẻ ra vào ${tag}`;
  const cancelDescription = `Vệ sinh nhập nhầm ${tag}`;
  const manualDescription = `Vệ sinh ghế ${tag}`;
  const feeOf = async (id) => {
    const result = await api('GET', `/api/billing/periods/${id}`);
    const fee = result.fees.find((f) => f.contractId === fx.contract.contractId);
    assert.ok(fee, 'Có bảng tính cho đúng hợp đồng');
    return api('GET', `/api/billing/fees/${fee.calculatedFeeId}`);
  };
  const before = await feeOf(fx.billingPeriodId);

  await goto('/settings');
  await button(page, 'Phụ thu hàng tháng').click();
  await page.getByText(/Khoản cộng thêm hoặc giảm đi mỗi tháng cho một phòng/).waitFor();
  await page.getByRole('link', { name: 'Đến Hợp đồng để ghi khoản phát sinh' }).waitFor();
  await page.getByRole('link', { name: 'Đến Tính tiền để thêm khoản một lần' }).waitFor();
  await screenshot(page, '01-cai-dat');

  const openContract = async () => {
    await goto(`/contracts?open=${fx.contract.contractId}`);
    const detail = dialog(page, `Hợp đồng ${contract.contractCode}`);
    await detail.getByRole('heading', { name: 'Khoản phát sinh', exact: true }).waitFor();
    return detail;
  };
  const create = async (detail, type, description, value, status) => {
    await button(detail, 'Ghi khoản phát sinh').click();
    const form = dialog(page, 'Ghi khoản phát sinh');
    await form.getByLabel('Loại khoản', { exact: true }).selectOption(type);
    await form.getByLabel('Mô tả', { exact: true }).fill(description);
    await form.getByLabel('Số tiền (₫)', { exact: true }).fill(String(value));
    await form.getByLabel('Ghi chú', { exact: true }).fill('Khoản phát sinh của hợp đồng thử nghiệm.');
    await button(form, 'Tiếp tục').click();
    const confirm = dialog(page, 'Xác nhận ghi khoản phát sinh');
    await confirm.getByText(/hóa đơn kỳ tính tiền gần nhất/).waitFor();
    const created = post(charges);
    await button(confirm, 'Xác nhận ghi khoản').click();
    const charge = await data(created);
    assert.deepEqual([charge.type, charge.description, Number(charge.amount), charge.status],
      [type, description, value, status]);
    await form.waitFor({ state: 'hidden' });
    await row(detail, description).getByText(status === 'BILLED' ? 'Đã vào kỳ tính tiền' : 'Chờ tính tiền', { exact: true }).waitFor();
    return charge;
  };
  let detail = await openContract();
  const damage = await create(detail, 'DAMAGE', chargeDescription, 200000, 'BILLED');
  const discount = await create(detail, 'DISCOUNT', discountDescription, 50000.25, 'BILLED');
  await screenshot(page, '02-hop-dong-da-vao-ky');

  const customerToken = await tenantToken(s, fx.tenant.tenantId);
  assert.equal(await s.status(customerToken, 'GET', charges), 403);
  assert.equal(await s.status(customerToken, 'POST', charges,
    { type: 'DAMAGE', description: chargeDescription, amount: 10000 }), 403);
  assert.equal(await s.status(customerToken, 'POST', `${charges}/${damage.chargeId}/cancel`,
    { reason: 'Không có quyền hủy khoản' }), 403);

  await page.evaluate(() => document.querySelectorAll('dialog[open]').forEach((d) => d.close()));
  await goto(`/billing/${fx.billingPeriodId}`);
  await page.getByRole('row').filter({ has: page.getByRole('cell', { name: fx.room.roomCode, exact: true }) }).click();
  const feeDialog = dialog(page, `Phòng ${before.roomCode} · ${before.tenantName}`);
  const chargeLine = row(feeDialog, `Khoản phát sinh: ${chargeDescription}`);
  await chargeLine.getByRole('cell', { name: 'Một lần', exact: true }).waitFor();
  assert.equal(await chargeLine.getByRole('button', { name: /Xóa dòng/ }).count(), 0);
  await button(feeDialog, 'Thêm khoản một lần').click();
  const manual = dialog(page, 'Thêm khoản một lần');
  await manual.getByLabel('Loại khoản', { exact: true }).selectOption('CLEANING');
  await manual.getByLabel('Lý do / ghi chú', { exact: true }).fill(manualDescription);
  await manual.getByLabel('Số tiền (₫)', { exact: true }).fill('30000');
  await button(manual, 'Tiếp tục').click();
  const manualPost = post(`/api/billing/fees/${before.calculatedFeeId}/items`);
  await button(dialog(page, 'Xác nhận thêm khoản một lần'), 'Xác nhận thêm khoản').click();
  await data(manualPost);
  await manual.waitFor({ state: 'hidden' });
  await row(feeDialog, manualDescription).getByRole('cell', { name: 'Một lần', exact: true }).waitFor();
  await screenshot(page, '03-bang-tinh-nguon');

  await api('POST', `${period}/calculate`);
  const computed = await feeOf(fx.billingPeriodId);
  assert.deepEqual(computed.items.filter((i) => i.sourceChargeId != null)
    .map((i) => [i.sourceChargeId, Number(i.subtotal)]), [[damage.chargeId, 200000], [discount.chargeId, -50000.25]]);
  assert.equal(computed.items.filter((i) => i.itemName.includes(manualDescription)).length, 1);
  assert.equal(Number(computed.totalCalculatedAmount), Number(before.totalCalculatedAmount) + 179999.75);
  await api('POST', `${period}/approve?force=true`);
  await api('POST', '/api/invoices/batch', { billingPeriodId: fx.billingPeriodId });
  const invoice = (await api('GET', `/api/invoices?propertyId=1&monthYear=${fx.month}`))
    .find((i) => i.roomCode === fx.room.roomCode);
  assert.ok(invoice, 'Đã phát hành phiếu thu cho phòng');
  assert.equal(Number(invoice.totalAmount), Number(computed.totalCalculatedAmount));

  const checkStatement = async (p, suffix) => {
    const statement = dialog(p, `Hóa đơn ${invoice.invoiceCode}`);
    for (const [description, value] of [[chargeDescription, 200000], [discountDescription, -50000.25]]) {
      const line = statement.getByRole('row').filter({
        has: p.getByText(`Khoản phát sinh: ${description}`, { exact: true }),
      });
      await line.waitFor();
      assert.equal((await line.getByRole('cell').last().innerText()).trim(), `${amount(value)}${suffix}`);
    }
  };
  await page.evaluate(() => document.querySelectorAll('dialog[open]').forEach((d) => d.close()));
  await goto(`/invoices?q=${encodeURIComponent(invoice.invoiceCode)}`); await page.waitForTimeout(800);
  await row(page, invoice.invoiceCode).click();
  await checkStatement(page, '');
  await screenshot(page, '04-phieu-thu-nhan-vien');
  const { page: customer } = await openAs(s, customerToken, { width: 420, height: 900 });
  await customer.goto(`${base}/#/me/invoices`);
  await button(customer.locator('.inv-row').filter({ hasText: invoice.invoiceCode }), 'Xem chi tiết các khoản').click();
  await checkStatement(customer, ' ₫');
  await screenshot(customer, '05-phieu-thu-nguoi-thue');

  detail = await openContract();
  const pending = await create(detail, 'LOST_ITEM', pendingDescription, 90000, 'PENDING');
  const cancelled = await create(detail, 'CLEANING', cancelDescription, 110000, 'PENDING');
  assert.equal(Number((await api('GET', `/api/invoices/${invoice.invoiceId}`)).totalAmount), Number(invoice.totalAmount));

  const openCancel = async (description) => {
    await button(row(detail, description), `Hủy khoản ${description}`).click();
    const form = dialog(page, 'Hủy khoản phát sinh');
    await form.getByLabel('Lý do hủy', { exact: true }).fill('Đã kiểm tra và thống nhất với khách.');
    return form;
  };
  const cancelForm = await openCancel(cancelDescription);
  const cancelResponse = post(`${charges}/${cancelled.chargeId}/cancel`);
  await button(cancelForm, 'Xác nhận hủy khoản').click();
  assert.equal((await data(cancelResponse)).status, 'CANCELLED');
  await cancelForm.waitFor({ state: 'hidden' });
  await row(detail, cancelDescription).getByText('Đã hủy', { exact: true }).waitFor();
  await screenshot(page, '06-cho-ky-va-da-huy');

  const months = new Set((await api('GET', '/api/billing/periods?propertyId=1')).map((p) => p.monthYear));
  const startMonth = new Date(`${fx.month}-01T00:00:00Z`);
  do { startMonth.setUTCMonth(startMonth.getUTCMonth() + 1); }
  while (months.has(startMonth.toISOString().slice(0, 7)));
  const next = (await api('POST', '/api/billing/periods', { propertyId: 1, monthYear: startMonth.toISOString().slice(0, 7) })).period;
  await api('POST', `/api/billing/periods/${next.billingPeriodId}/calculate`);
  const nextFee = await feeOf(next.billingPeriodId);
  assert.deepEqual(nextFee.items.filter((i) => i.sourceChargeId != null).map((i) => [i.sourceChargeId, Number(i.subtotal)]),
    [[pending.chargeId, 90000]]);
  assert.ok(!nextFee.items.some((i) => i.itemName.includes(manualDescription)));

  // Drawer đang mở từ trước khi tính kỳ. Lỗi xung đột phải hiện nguyên văn và giữ lý do.
  const staleForm = await openCancel(pendingDescription);
  const staleResult = post(`${charges}/${pending.chargeId}/cancel`);
  await button(staleForm, 'Xác nhận hủy khoản').click();
  const failed = await staleResult;
  assert.equal(failed.status(), 409);
  const { message } = await failed.json();
  assert.ok(message);
  await staleForm.getByRole('alert').getByText(message, { exact: true }).waitFor();
  assert.equal(await staleForm.getByLabel('Lý do hủy', { exact: true }).inputValue(), 'Đã kiểm tra và thống nhất với khách.');
  await screenshot(page, '07-xung-dot-huy');
  console.log(`PASS contract-charge (${shots})`);
} finally {
  await s.browser.close();
}
