// Chạy trên SQL Server tạm đã nạp dữ liệu, với app ở cổng 18084.
import { mkdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { assert, activateContract, base, start, tag } from './lib.mjs';

assert.equal(new URL(base).origin, 'http://127.0.0.1:18084', 'Dùng app nối DB tạm MBH_P123_TMP');
const artifacts = new URL(`./artifacts/billing-advance-${tag}/`, import.meta.url);
await mkdir(artifacts, { recursive: true });
const { api, raw, goto, page, browser } = await start();
const now = new Date();
// Nhân viên có thể ghi lùi ngày trả phòng. Dùng năm trước nếu 31/12 năm nay chưa qua.
const year = Number(process.env.BILLING_ADVANCE_YEAR ?? (
  now.getMonth() === 11 && now.getDate() === 31 ? now.getFullYear() : now.getFullYear() - 1));
assert.ok(Number.isInteger(year) && year > 2000 && new Date(year, 11, 31) <= now);
const nov = `${year}-11`, dec = `${year}-12`, jan = `${year + 1}-01`;
const rent = 3000000;
const properties = [];
const originals = [];

async function property(label, mode) {
  const p = await api('POST', '/api/chi/properties', {
    propertyName: `E2E ${label} ${tag}`, address: '12 Nguyễn Trãi, Quận 1', totalFloors: 1,
    ...(mode ? { rentBillingMode: mode } : {}),
  });
  properties.push(p.propertyId);
  assert.equal(p.rentBillingMode, mode ?? 'ADVANCE');
  assert.equal(p.refundUnusedRent, true);
  const floor = await api('POST', '/api/chi/floors', { propertyId: p.propertyId, floorNumber: 1, floorName: 'Tầng 1' });
  return { ...p, floorId: floor.floorId };
}

async function contract(p, n) {
  const room = await api('POST', '/api/chi/rooms', {
    propertyId: p.propertyId, floorId: p.floorId, roomCode: `AD${n}-${tag}`, areaSqm: 20, maxOccupants: 2,
    baseRentPrice: rent, depositAmount: rent, initialElectricMeter: 100, initialWaterMeter: 10,
  });
  const tenant = await api('POST', '/api/chi/tenants', {
    fullName: `E2E Trả trước ${tag} ${n}`, phoneNumber: `09${tag}2${n}`,
    identityNumber: `079${tag}02${n}`, dob: '1995-01-01',
  });
  const draft = await api('POST', '/api/contracts', {
    roomId: room.roomId, tenantId: tenant.tenantId, startDate: `${nov}-10`, endDate: `${year + 2}-12-31`,
    monthlyRentPrice: rent, depositAmount: rent, paymentCycleMonths: 1, paymentDueDay: 5, lateFeePerDay: 0,
  });
  const active = await activateContract(api, draft, room, p.propertyId);
  assert.equal(active.status, 'ACTIVE');
  await api('POST', `/api/contracts/${draft.contractId}/deposit`, { amount: rent });
  await api('POST', '/api/chi/checkin-inspections', {
    roomId: room.roomId, tenantId: tenant.tenantId, contractId: draft.contractId, checkinDate: `${nov}-10`,
    initialElectricMeter: 100, initialWaterMeter: 10, keyHandedCount: 2,
    furnishingsCondition: 'Phòng sạch', tenantConfirmed: true,
  });
  return { ...draft, room };
}

async function billingPeriod(p, month) {
  return (await api('POST', '/api/billing/periods', { propertyId: p.propertyId, monthYear: month })).period;
}

async function meters(p, month, last, contracts, electric, water) {
  const mp = await api('POST', '/api/meter-periods', {
    propertyId: p.propertyId, periodName: `E2E ${month} ${tag}`, startDate: `${month}-01`, endDate: `${month}-${last}`,
  });
  for (const c of contracts) {
    const r = await api('POST', '/api/meter-readings', {
      periodId: mp.periodId, roomId: c.room.roomId, newElectric: electric, newWater: water, recordedByUserId: 1,
    });
    await api('POST', `/api/meter-readings/${r.readingId}/confirm`);
  }
  return mp;
}

const bill = (bp, action) => `/api/billing/periods/${bp.billingPeriodId}/${action}`;
const feeNumbers = (f) => [f.rentAmount, f.electricAmount, f.waterAmount, f.totalCalculatedAmount].map(Number);
const onlyFee = (calculation, c) => calculation.fees.find((fee) => fee.contractId === c.contractId);
const statementFor = (invoice) => api('GET', `/api/invoices/${invoice.invoiceId}/statement`);

async function issue(bp) {
  await api('POST', bill(bp, 'approve'));
  return api('POST', '/api/invoices/batch', { billingPeriodId: bp.billingPeriodId });
}

async function pay(invoices) {
  for (const i of invoices) {
    await api('POST', '/api/payments', { invoiceId: i.invoiceId, method: 'CASH', amount: Number(i.totalAmount) });
    const st = await statementFor(i);
    assert.equal(st.paymentStatus, 'PAID');
    assert.equal(Number(st.remainingAmount), 0);
  }
}

async function checkout(c, date) {
  const opened = await api('POST', '/api/checkout-requests', { contractId: c.contractId, expectedCheckoutDate: date });
  const path = `/api/checkout-requests/${opened.checkoutId}`;
  await api('PATCH', `${path}/confirm`, { expectedCheckoutDate: date });
  return path;
}

const inspection = (path) => api('PUT', `${path}/inspection`, {
  finalElectricMeter: 190, finalWaterMeter: 20, damages: [],
});
const settlement = (path) => api('GET', `${path}/settlement`);

try {
  // Đơn giá là cấu hình toàn hệ thống. Giữ bản gốc và phục hồi trong finally.
  const plans = await api('GET', '/api/service-rate-plans');
  assert.ok(plans.length, 'Cần DB tạm đã có bảng giá');
  const applicable = plans.filter((p) => p.effectiveStartDate <= `${dec}-31`
    && (!p.effectiveEndDate || p.effectiveEndDate >= `${nov}-01`));
  const changed = applicable.length ? applicable : [plans[plans.length - 1]];
  // Bảo đảm có một bảng giá bao phủ toàn khoảng, kể cả khi DB mẫu có khoảng trống.
  for (const [index, plan] of changed.entries()) {
    originals.push(plan);
    await api('PUT', `/api/service-rate-plans/${plan.planId}`, {
      ...plan, electricUnitPrice: 3500, waterUnitPrice: 15000,
      ...(index === changed.length - 1 ? {
        effectiveStartDate: plan.effectiveStartDate < `${nov}-01` ? plan.effectiveStartDate : `${nov}-01`,
        effectiveEndDate: !plan.effectiveEndDate || plan.effectiveEndDate > `${dec}-31` ? plan.effectiveEndDate : `${dec}-31`,
      } : {}),
    });
  }

  const advance = await property('Trả trước');
  const mid = await contract(advance, 1);
  const last = await contract(advance, 2);
  const first = await billingPeriod(advance, nov);
  assert.deepEqual(await api('GET', bill(first, 'validate')), []);
  const firstCalculation = await api('POST', bill(first, 'calculate'));
  assert.deepEqual(firstCalculation.warnings, []);
  for (const c of [mid, last]) assert.deepEqual(feeNumbers(onlyFee(firstCalculation, c)), [2100000, 0, 0, 2100000]);
  await pay(await issue(first));

  const second = await billingPeriod(advance, dec);
  const missing = await api('GET', bill(second, 'validate'));
  assert.ok(missing.some((i) => i.message.includes('kỳ ghi chỉ số') && i.message.includes(nov)));
  await meters(advance, nov, 30, [mid, last], 160, 14);
  assert.deepEqual(await api('GET', bill(second, 'validate')), []);
  const secondCalculation = await api('POST', bill(second, 'calculate'));
  for (const c of [mid, last]) assert.deepEqual(feeNumbers(onlyFee(secondCalculation, c)), [rent, 210000, 60000, 3270000]);
  const december = await issue(second);
  const invoice = december.find((i) => i.roomCode === mid.room.roomCode);
  assert.ok(invoice);
  const st = await statementFor(invoice);
  assert.deepEqual([st.rentPeriod, st.utilityPeriod], [`Tiền phòng tháng 12/${year} (trả trước)`, `Điện nước tháng 11/${year}`]);
  assert.deepEqual(st.lines.map((i) => [i.itemName, i.period, i.oldReading, i.newReading, Number(i.quantity), Number(i.subtotal)]), [
    ['Tiền phòng', `12/${year}`, null, null, 1, rent],
    ['Điện', `11/${year}`, 100, 160, 60, 210000],
    ['Nước', `11/${year}`, 10, 14, 4, 60000],
  ]);
  assert.equal(Number(st.totalAmount), 3270000);

  const midPath = await checkout(mid, `${dec}-14`);
  const invalid = await raw('PUT', `${midPath}/inspection`, { finalElectricMeter: 190 });
  assert.equal(invalid.status(), 400);
  assert.match(JSON.stringify(await invalid.json()), /Thiếu chỉ số điện\/nước cuối/);
  assert.equal((await inspection(midPath)).meterRecorded, false);
  assert.equal(Number((await settlement(midPath)).refundable), 1180161, 'Khoản chưa thu được cấn trừ một lần');
  await pay(december);
  const midSettle = await settlement(midPath);
  assert.deepEqual(['unusedRentCredit', 'finalElectricAmount', 'finalWaterAmount', 'refundable', 'tenantMustPay']
    .map((field) => Number(midSettle[field])), [1645161, 105000, 90000, 4450161, 0]);
  assert.deepEqual(midSettle.items.map((i) => [i.label, Number(i.amount)]), [
    ['Hoàn tiền phòng 17 ngày chưa ở', -1645161], ['Điện (từ 30/11 đến 14/12)', 105000],
    ['Nước (từ 30/11 đến 14/12)', 90000],
  ]);
  await api('PUT', `/api/chi/properties/${advance.propertyId}`, { refundUnusedRent: false });
  assert.equal(Number((await settlement(midPath)).refundable), 2805000);
  await api('PUT', `/api/chi/properties/${advance.propertyId}`, { refundUnusedRent: true });
  const lastPath = await checkout(last, `${dec}-31`);
  await inspection(lastPath);
  const lastSettle = await settlement(lastPath);
  assert.equal(Number(lastSettle.unusedRentCredit), 0);
  assert.equal(Number(lastSettle.refundable), 2805000);
  for (const [path, amount] of [[midPath, 4450161], [lastPath, 2805000]]) {
    const voucher = await api('POST', `${path}/refund-voucher`);
    const refund = await api('POST', `/api/refund-vouchers/${voucher.refundId}/pay`);
    assert.equal(Number(refund.actualRefundAmount), amount);
    assert.equal((await raw('POST', `/api/refund-vouchers/${voucher.refundId}/pay`)).status(), 400);
    assert.equal((await api('POST', `${path}/finalize`)).status, 'FINALIZED');
    assert.equal(Number((await settlement(path)).refundable), amount);
  }
  const january = await billingPeriod(advance, jan);
  assert.deepEqual((await api('POST', bill(january, 'calculate'))).fees, []);

  const arrears = await property('Trả sau', 'ARREARS');
  const old = await contract(arrears, 3);
  await meters(arrears, nov, 30, [old], 160, 14);
  await meters(arrears, dec, 31, [old], 190, 20);
  const oldPeriod = await billingPeriod(arrears, dec);
  assert.deepEqual(feeNumbers(onlyFee(await api('POST', bill(oldPeriod, 'calculate')), old)), [rent, 105000, 90000, 3195000]);
  const oldInvoices = await issue(oldPeriod);
  await pay(oldInvoices);
  const oldPath = await checkout(old, `${dec}-14`);
  await inspection(oldPath);
  const oldSettle = await settlement(oldPath);
  assert.equal(oldSettle.rentBillingMode, 'ARREARS');
  assert.equal(Number(oldSettle.refundable), rent);
  assert.equal(oldSettle.unusedRentCredit, null);
  assert.equal(oldSettle.finalElectricAmount, null);

  await goto('/settings?tab=property');
  const propertyRow = page.getByRole('row').filter({ hasText: advance.propertyName });
  await propertyRow.getByRole('button', { name: 'Sửa', exact: true }).click();
  const edit = page.getByRole('dialog', { name: 'Sửa khu trọ' });
  await edit.getByLabel('Cách thu tiền phòng').selectOption('ARREARS');
  await edit.getByRole('switch', { name: /Hoàn tiền phòng/ }).uncheck();
  await edit.getByRole('button', { name: 'Lưu thông tin' }).click();
  const confirmation = page.getByRole('dialog', { name: 'Xác nhận thay đổi cách thu và hoàn tiền' });
  await confirmation.getByText(/Kỳ nháp hiện có cần bấm Tính lại/).waitFor();
  await confirmation.getByText(advance.propertyName, { exact: false }).waitFor();
  await page.screenshot({ path: fileURLToPath(new URL('01-xac-nhan-cach-thu.png', artifacts)) });
  await Promise.all([page.waitForResponse((r) => r.url().endsWith(`/api/chi/properties/${advance.propertyId}`)
    && r.request().method() === 'PUT' && r.ok()), confirmation.getByRole('button', { name: 'Xác nhận thay đổi' }).click()]);
  await page.waitForLoadState('networkidle'); await page.waitForTimeout(1200); // trang tải lại sau khi lưu: tránh gọi api giữa lúc điều hướng
  const updated = (await api('GET', '/api/chi/properties')).find((p) => p.propertyId === advance.propertyId);
  assert.equal(updated.rentBillingMode, 'ARREARS');
  assert.equal(updated.refundUnusedRent, false);
  assert.ok((await api('GET', bill(january, 'validate'))).some((i) => i.message.includes('Tính lại')));
  assert.equal((await statementFor(invoice)).rentPeriod, st.rentPeriod);
  assert.equal(Number((await settlement(midPath)).refundable), 4450161);

  await goto('/settings?tab=property');
  await propertyRow.getByRole('button', { name: 'Chuyển sang khu này' }).click();
  await page.waitForLoadState('networkidle');
  await goto(`/invoices?q=${encodeURIComponent(invoice.invoiceCode)}`);
  await page.getByRole('row').filter({ hasText: invoice.invoiceCode }).click();
  const dialog = page.getByRole('dialog', { name: `Hóa đơn ${invoice.invoiceCode}` });
  await dialog.getByText(st.rentPeriod, { exact: true }).waitFor();
  await dialog.getByText(st.utilityPeriod, { exact: true }).waitFor();
  await page.screenshot({ path: fileURLToPath(new URL('02-phieu-thu-hai-ky.png', artifacts)) });
  console.log(`PASS billing-advance ${year}, kỳ đầu 2100000, kỳ sau 3270000, hoàn 4450161 và 2805000`);
} finally {
  try {
    const restore = [
      ...properties.map((id) => [`/api/chi/properties/${id}`, { rentBillingMode: 'ARREARS', refundUnusedRent: true }]),
      ...originals.map((plan) => [`/api/service-rate-plans/${plan.planId}`, plan]),
    ];
    const errors = [];
    for (const [path, body] of restore) {
      try { await api('PUT', path, body); } catch (error) { errors.push(error); }
    }
    if (errors.length) throw new AggregateError(errors, 'Phục hồi cấu hình sau test');
  } finally {
    await browser.close();
  }
}
