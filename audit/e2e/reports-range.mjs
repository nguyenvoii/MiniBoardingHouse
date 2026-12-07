// BASE_URL=http://127.0.0.1:18084 node audit/e2e/reports-range.mjs
// Chạy app với MBH_P123_TMP, tài khoản demo và APP_CACHE_ENABLED=false.
import { execFileSync } from 'node:child_process';
import { mkdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { assert, base, fixtureInvoice, log, openAs, start, tag } from './lib.mjs';

const DB = process.env.TMP_DB ?? 'MBH_P123_TMP';
assert.ok(DB.startsWith('MBH_P123_'), 'Dữ liệu kiểm thử chỉ dùng DB tạm MBH_P123_*');
const sql = (statement) => execFileSync('sqlcmd', ['-S', 'localhost', '-E', '-C', '-b', '-I', '-d', DB,
  '-h', '-1', '-W', '-Q', `SET NOCOUNT ON; SET XACT_ABORT ON;
  IF DB_NAME() NOT LIKE 'MBH_P123[_]%' THROW 50001, 'Temporary DB required', 1;
  ${statement}`], { encoding: 'utf8' }).trim();
const id = (value) => {
  assert.ok(Number.isSafeInteger(value) && value > 0, `ID fixture hợp lệ, nhận ${value}`);
  return value;
};
const shift = (day, days) => {
  const d = new Date(`${day}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
};
const vnd = (v) => new Intl.NumberFormat('vi-VN').format(v);
const artifacts = fileURLToPath(new URL(`./artifacts/reports-range-${tag}/`, import.meta.url));
const reportPath = '/api/reports/revenue';

// Chọn một năm tương lai trống, kể cả năm kề trước/sau để kiểm tra kỳ so sánh và giao năm.
const takenYears = new Set(sql(`SELECT DISTINCT YEAR(event_date) FROM (
  SELECT payment_date AS event_date FROM payment_transactions
  UNION ALL SELECT paid_date FROM partial_payment_logs
  UNION ALL SELECT deducted_at FROM prepayment_deductions
  UNION ALL SELECT refund_date FROM deposit_refund_vouchers
  UNION ALL SELECT expense_date FROM operating_expenses
  UNION ALL SELECT completed_at FROM maintenance_logs
  UNION ALL SELECT issue_date FROM invoices
) events WHERE event_date >= '2079-01-01' AND event_date < '2101-01-01';`).split(/\s+/).map(Number));
const year = Array.from({ length: 20 }, (_, i) => 2080 + i)
  .find((y) => [y - 1, y, y + 1].every((n) => !takenYears.has(n)));
assert.ok(year, 'Cần một khoảng tương lai chưa có giao dịch');
const nov = (day) => `${year}-11-${String(day).padStart(2, '0')}`;
const params = (from, to, groupBy) => new URLSearchParams({ from, to, ...(groupBy ? { groupBy } : {}) });
const url = (from, to, by) => `${reportPath}?propertyId=1&${params(from, to, by)}`;

const s = await start();
const { page, api, raw, goto } = s;
try {
  const repair = async (fx, chargeTo, repairCost, label) => {
    const req = await api('POST', '/api/maintenance-requests', {
      roomId: fx.room.roomId, tenantId: fx.tenant.tenantId, category: 'WATER_ISSUE',
      description: `E2E báo cáo ${tag}, ${label}`,
    });
    const p = `/api/maintenance-requests/${req.requestId}`;
    await api('PATCH', `${p}/assign`, { staffId: 1 });
    await api('PATCH', `${p}/start`);
    await api('PATCH', `${p}/resolve`, { repairCost, resolutionNotes: 'Đã xử lý sự cố' });
    await api('PUT', `/api/maintenance/${req.requestId}/charge`, { chargeTo, reason: 'Xác định bên chịu phí sau khi sửa' });
    if (chargeTo === 'TENANT') {
      const confirmed = await api('POST', `/api/maintenance/${req.requestId}/confirm-charge`);
      assert.equal(confirmed.chargeConfirmed, true);
    }
    return id(req.requestId);
  };
  const publish = async (fx) => {
    await api('POST', `/api/billing/periods/${fx.billingPeriodId}/approve?force=true`);
    await api('POST', '/api/invoices/batch', { billingPeriodId: fx.billingPeriodId });
    const invoices = await api('GET', `/api/invoices?propertyId=1&monthYear=${fx.month}`);
    const result = invoices.find((i) => i.roomCode === fx.room.roomCode);
    assert.ok(result, `Hóa đơn của ${fx.room.roomCode}`);
    return result;
  };
  const paidFx = await fixtureInvoice(api, { label: 'RRA', draftOnly: true });
  const paidRepair = await repair(paidFx, 'TENANT', 200000, 'khách đã trả');
  const paidInvoice = await publish(paidFx);
  const unpaidFx = await fixtureInvoice(api, { label: 'RRB', draftOnly: true });
  const unpaidRepair = await repair(unpaidFx, 'TENANT', 200000, 'khách chưa trả');
  const unpaidInvoice = await publish(unpaidFx);
  const ownerRepair = await repair(unpaidFx, 'LANDLORD', 150000, 'chủ trọ chịu');
  const unbilledRepair = await repair(unpaidFx, 'TENANT', 60000, 'chờ hóa đơn mới');
  const early = 500000;
  const rest = Number(paidInvoice.totalAmount) - early;
  assert.ok(rest > 0);
  const take = (amount) => api('POST', '/api/payments', { invoiceId: paidInvoice.invoiceId, method: 'CASH', amount });
  const paidEarly = await take(early);
  const paidRest = await take(rest);
  assert.equal(paidEarly.status, 'SUCCESS');
  assert.equal(paidRest.status, 'SUCCESS');
  assert.equal((await api('GET', `/api/invoices/${paidInvoice.invoiceId}`)).paymentStatus, 'PAID');

  const expenses = [
    ['Vệ sinh', 80000, nov(12)], ['Thuế', 20000, nov(5)], ['Điện nước chung', 40000, nov(19)],
    ['Bảo trì', 50000, nov(20)], ['Khác', 5000, `${year}-12-31`], ['Khác', 7000, `${year + 1}-01-01`],
  ];
  const today = new Date();
  const expenseDay = [today.getFullYear(), today.getMonth() + 1, today.getDate()]
    .map((n) => String(n).padStart(2, '0')).join('-');
  const expenseRows = [];
  for (const [expenseCategory, amount, targetDate] of expenses) {
    const e = await api('POST', '/api/expenses', { expenseCategory, amount, expenseDate: expenseDay,
      description: `E2E báo cáo ${tag} ${expenseCategory}` });
    expenseRows.push([id(e.expenseId), targetDate]);
  }
  // Đổi ngày riêng các ID vừa tạo để kết quả độc lập ngày chạy. Hóa đơn, log và khoản thu dùng API thật.
  sql(`BEGIN TRANSACTION;
    UPDATE payment_transactions SET payment_date = '${nov(8)}T00:00:00' WHERE transaction_id = ${id(paidEarly.transactionId)};
    UPDATE payment_transactions SET payment_date = '${nov(17)}T23:59:59.9999999' WHERE transaction_id = ${id(paidRest.transactionId)};
    INSERT payment_transactions (invoice_id, payment_method, transaction_code, amount_paid, payment_date, received_by_user_id, status)
    VALUES (${id(unpaidInvoice.invoiceId)}, 'QR_CODE', 'RR-P-${tag}', 12345, '${nov(17)}', 1, 'PENDING'),
           (${id(unpaidInvoice.invoiceId)}, 'QR_CODE', 'RR-C-${tag}', 56789, '${nov(17)}', 1, 'CANCELLED');
    ${[[paidRepair, 12], [ownerRepair, 14], [unpaidRepair, 18], [unbilledRepair, 20]].map(([requestId, day]) => `
      UPDATE maintenance_logs SET completed_at = '${nov(day)}T11:00:00' WHERE request_id = ${requestId} AND repair_cost > 0;
      UPDATE maintenance_requests SET created_at = '${nov(day)}T10:00:00',
          charge_confirmed_at = CASE WHEN charge_confirmed_at IS NOT NULL THEN '${nov(day)}T12:00:00' END
      WHERE request_id = ${requestId};`).join('\n')}
    ${expenseRows.map(([expenseId, day]) =>
      `UPDATE operating_expenses SET expense_date = '${day}' WHERE expense_id = ${expenseId} AND property_id = 1;`).join('\n')}
    COMMIT;`);

  const annual = await api('GET', `${reportPath}?propertyId=1&year=${year}`);
  const november = await api('GET', url(nov(1), nov(30), 'MONTH'));
  assert.equal(november.periods.length, 1);
  assert.deepEqual(annual.months[10], { month: 11, revenue: early + rest, expense: 800000, profit: early + rest - 800000 });
  assert.deepEqual([november.totalRevenue, november.totalExpense, november.totalProfit],
    [annual.months[10].revenue, annual.months[10].expense, annual.months[10].profit]);
  const mid = await api('GET', url(nov(11), nov(20)));
  assert.equal(mid.groupBy, 'DAY');
  assert.equal(mid.periods.length, 10);
  assert.deepEqual(mid.totals, { revenue: rest, expense: 780000, profit: rest - 780000,
    landlordExpense: 320000, advanceNotRecovered: 260000 });
  assert.equal(mid.periods.find((p) => p.from === nov(17)).revenue, rest);
  assert.deepEqual(mid.repairAdvance, { advanced: 460000, recovered: 200000, pending: 200000, unbilled: 60000 });
  const breakdown = Object.fromEntries(mid.expenseBreakdown.map((g) => [g.key, [g.amount, g.count, g.borneBy]]));
  assert.deepEqual(breakdown, {
    maintenance: [200000, 2, 'LANDLORD'], cleaning: [80000, 1, 'LANDLORD'],
    'shared-utilities': [40000, 1, 'SHARED'], 'repair-advance': [460000, 3, 'TENANT_ADVANCE'],
  });
  assert.deepEqual(mid.comparison.totals, { revenue: early, expense: 20000, profit: 480000,
    landlordExpense: 20000, advanceNotRecovered: 0 });
  assert.equal(mid.comparison.revenueChangePercent, Math.round((rest - early) / early * 1000) / 10);
  assert.equal(mid.comparison.from, nov(1));
  assert.equal(mid.comparison.to, nov(10));
  const sunday = new Date(`${nov(16)}T00:00:00Z`).getUTCDay();
  const weekEnd = shift(nov(16), (7 - sunday) % 7);
  const crossFrom = `${year}-12-29`, crossTo = `${year + 1}-01-06`;
  const weekly = await api('GET', url(nov(16), shift(weekEnd, 2), 'WEEK'));
  assert.equal(weekly.periods[0].from, nov(16));
  assert.equal(weekly.periods[0].to, weekEnd);
  assert.equal(weekly.periods[1].from, shift(weekEnd, 1));
  assert.equal(weekly.periods[1].to, shift(weekEnd, 2));
  const acrossYears = await api('GET', url(crossFrom, crossTo, 'MONTH'));
  assert.deepEqual(acrossYears.periods.map((p) => [p.from, p.to, p.expense]),
    [[crossFrom, `${year}-12-31`, 5000], [`${year + 1}-01-01`, crossTo, 7000]]);
  for (const bad of [url(nov(21), nov(20)), url(nov(1), `${year + 3}-11-02`),
    url(`${year}-11-31`, nov(30)), url(nov(1), nov(30), 'INVALID')]) {
    const response = await raw('GET', bad);
    assert.equal(response.status(), 400);
    assert.match((await response.json()).message, /ngày|năm|Nhóm theo/iu);
  }
  for (const path of ['/api/payment-reports/daily', '/api/checkout-reports',
    '/api/maintenance-requests/statistics', '/api/expenses/summary']) {
    await api('GET', `${path}?${params(nov(11), nov(20))}`);
  }
  log('API đúng tổng, nhóm ngày/tuần/tháng, kỳ trước và tách ứng sửa chữa');

  await goto('/reports');
  for (const label of ['Hôm nay', '7 ngày qua', '30 ngày qua', 'Tháng này', 'Tháng trước', 'Quý này', 'Năm nay', 'Năm trước']) {
    await page.getByRole('button', { name: label, exact: true }).waitFor();
  }
  await page.getByRole('button', { name: '7 ngày qua', exact: true }).click();
  assert.match(page.url(), /by=day$/);
  const from = page.getByLabel('Từ ngày', { exact: true });
  const to = page.getByLabel('Đến ngày', { exact: true });
  assert.equal(await from.inputValue(), shift(await to.inputValue(), -6));
  const apply = page.getByRole('button', { name: 'Áp dụng', exact: true });
  await from.fill(nov(21));
  await to.fill(nov(20));
  await apply.click();
  await page.getByText('Từ ngày phải trước hoặc bằng Đến ngày.', { exact: true }).waitFor();
  await from.fill(nov(11));
  await to.fill(nov(20));
  assert.equal(await page.getByLabel('Nhóm theo').inputValue(), 'DAY');
  await page.getByLabel('Nhóm theo').selectOption('WEEK');
  await apply.click();
  await page.getByRole('heading', { name: 'Chi tiết theo tuần' }).waitFor();
  await page.getByRole('img', { name: /Biểu đồ doanh thu và tổng chi/ }).waitFor();
  assert.ok((await page.locator('svg.chart .bar-rev title').allTextContents()).some((t) => t.includes(vnd(rest))));
  const totalRow = page.getByRole('row', { name: /Tổng cả khoảng/ });
  for (const amount of [rest, 320000, 460000, 780000, rest - 780000]) {
    await totalRow.getByRole('cell', { name: vnd(amount), exact: true }).waitFor();
  }
  await page.getByText(/So sánh với kỳ liền trước cùng số ngày/).waitFor();
  await page.getByText(new RegExp(`Tăng .+% · Kỳ trước ${vnd(early).replaceAll('.', '\\.')}`)).waitFor();
  await page.getByText(/Nhà trọ chịu · 2 khoản/).waitFor();
  await page.getByText(/Khách chịu – nhà trọ ứng trước · 3 khoản/).waitFor();
  await page.getByText('Còn chờ thu trên hóa đơn', { exact: true }).waitFor();
  const hash = `/reports?from=${nov(11)}&to=${nov(20)}&by=week`;
  assert.equal(new URL(page.url()).hash, `#${hash}`);
  await page.reload();
  await page.getByRole('heading', { name: 'Chi tiết theo tuần' }).waitFor();
  assert.equal(await from.inputValue(), nov(11));
  assert.equal(await to.inputValue(), nov(20));
  assert.equal(await page.getByLabel('Nhóm theo').inputValue(), 'WEEK');

  const failure = '**/api/reports/revenue?*';
  await page.route(failure, (route) => route.fulfill({ status: 503, json: { message: 'Lỗi tải báo cáo để kiểm thử' } }), { times: 1 });
  await apply.click();
  await page.getByText('Lỗi tải báo cáo để kiểm thử').waitFor();
  await page.getByRole('button', { name: 'Thử lại', exact: true }).click();
  await page.getByRole('heading', { name: 'Chi tiết theo tuần' }).waitFor();
  await mkdir(artifacts, { recursive: true });
  const [excel] = await Promise.all([page.waitForEvent('download'),
    page.getByRole('button', { name: 'Excel', exact: true }).first().click()]);
  assert.equal(excel.suggestedFilename(), `doanh-thu-${nov(11)}_${nov(20)}.xlsx`);
  assert.equal(await excel.failure(), null);
  const pdf = await raw('GET', `${reportPath}/export?propertyId=1&${params(nov(11), nov(20), 'WEEK')}&format=pdf`);
  assert.equal(pdf.status(), 200);
  assert.match(pdf.headers()['content-disposition'], new RegExp(`${nov(11)}_${nov(20)}\\.pdf`));
  assert.equal((await pdf.body()).subarray(0, 4).toString(), '%PDF');
  await page.waitForLoadState('networkidle');
  await page.screenshot({ path: `${artifacts}/desktop.png`, fullPage: true, animations: 'disabled' });
  const mobile = await openAs(s, await s.token(), { width: 390, height: 844 });
  await mobile.page.goto(`${base}/#${hash}`, { waitUntil: 'networkidle' });
  await mobile.page.getByRole('heading', { name: 'Chi tiết theo tuần' }).waitFor();
  assert.ok(await mobile.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'Trang điện thoại không tràn ngang');
  await mobile.page.screenshot({ path: `${artifacts}/mobile.png`, fullPage: true, animations: 'disabled' });
  await mobile.ctx.close();

  await goto('/expenses');
  await from.fill(nov(11));
  await to.fill(nov(20));
  await apply.click();
  await page.getByRole('row').filter({ hasText: `E2E báo cáo ${tag} Vệ sinh` }).waitFor();
  await page.getByLabel('Nhóm chi phí', { exact: true }).selectOption('Vệ sinh');
  await page.getByLabel('Tìm nội dung', { exact: true }).fill(tag);
  await page.getByRole('button', { name: 'Lọc khoản chi' }).click();
  await page.getByText('1 khoản · 80.000 ₫', { exact: true }).waitFor();
  await page.getByRole('navigation', { name: 'Phân trang' }).waitFor();
  log('Giao diện lọc, so sánh, tải lại, thử lại, xuất tệp và ảnh hai kích thước');
  console.log('PASS reports-range');
} finally {
  await s.browser.close();
}
