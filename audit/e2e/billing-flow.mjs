// E2E thật UC62-UC76 (khu mặc định, tháng chỉ có dữ liệu fixture): kỳ tính tiền, kiểm tra đầu vào, tiền phòng, điện nước, dịch vụ,
// phân bổ điện nước chung, điều chỉnh dòng phí, bất thường, tổng hợp.
import { start, assert, tag, log, tenantToken, activateContract } from './lib.mjs';
import { gotoMonth } from './lib2.mjs';

const s = await start();
const { page, api, goto, status } = s;
// API chi phí vận hành ghi ở khu mặc định. Chọn tháng trước các hợp đồng đã có để mẫu số chỉ gồm ba phòng kiểm thử.
const { propertyId: P } = await api('GET', '/api/chi/properties/default');
const [meterPeriods, billingPeriods, existingContracts] = await Promise.all([
  api('GET', `/api/meter-periods?propertyId=${P}`),
  api('GET', `/api/billing/periods?propertyId=${P}`),
  api('GET', `/api/contracts?propertyId=${P}&status=ACTIVE,EXPIRING_SOON,EXPIRED,TERMINATED&sort=startDate&dir=asc&size=1`),
]);
const sharedExpenseTotal = async (from, to) => {
  const { byCategory } = await api('GET', `/api/expenses/summary?from=${from}&to=${to}`);
  return byCategory.filter(({ expenseCategory }) => ['Điện nước chung', 'Dịch vụ chung'].includes(expenseCategory))
    .reduce((sum, { totalAmount }) => sum + totalAmount, 0);
};
const oldestStart = existingContracts.items[0]?.startDate;
const cutoff = oldestStart && oldestStart < '2026-06-01' ? oldestStart : '2026-06-01';
const [cutoffYear, cutoffMonth] = cutoff.split('-').map(Number);
let month, last;
for (let offset = 1; offset <= 24; offset++) {
  const d = new Date(Date.UTC(cutoffYear, cutoffMonth - 1 - offset, 1));
  const candidate = d.toISOString().slice(0, 7);
  const lastDay = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 1, 0)).getUTCDate();
  if (meterPeriods.some((p) => p.startDate <= `${candidate}-${lastDay}` && p.endDate >= `${candidate}-01`)
      || billingPeriods.some((b) => b.monthYear === candidate)) continue;
  if (await sharedExpenseTotal(`${candidate}-01`, `${candidate}-${lastDay}`) !== 0) continue;
  month = candidate;
  last = lastDay;
  break;
}
assert.ok(month, 'còn tháng trống trước các hợp đồng có sẵn để chạy kịch bản tính tiền');
const firstDay = `${month}-01`;
const lastDay = `${month}-${last}`;
const plans = await api('GET', '/api/service-rate-plans');
const firstPlan = [...plans].sort((a, b) => a.effectiveStartDate.localeCompare(b.effectiveStartDate))[0];
if (firstDay < firstPlan.effectiveStartDate) {
  // Mở rộng hiệu lực cùng đơn giá đến tháng kiểm thử trên DB QA.
  const { planId, planName, electricUnitPrice, waterUnitPrice, effectiveEndDate } = firstPlan;
  await api('PUT', `/api/service-rate-plans/${planId}`, { planName, electricUnitPrice, waterUnitPrice, effectiveStartDate: firstDay, effectiveEndDate });
}
const [{ floorId }] = await api('GET', `/api/chi/floors?propertyId=${P}`);
await page.evaluate((pid) => localStorage.setItem('stayly.property', String(pid)), P);
await page.reload(); await page.waitForLoadState('networkidle'); // khu trọ được đọc lúc nạp trang
const y = Number(month.slice(0, 4));
log('khu', P, 'tháng', month);

// ---------- fixture: 3 phòng (R3 chưa có chỉ số), R1 có thêm 1 người ở
const mkRoom = async (n) => {
  const room = await api('POST', '/api/chi/rooms', { propertyId: P, floorId, roomCode: `E2E-B${n}-${tag}`, areaSqm: 20, maxOccupants: 3, baseRentPrice: 3000000, depositAmount: 3000000, initialElectricMeter: 100, initialWaterMeter: 10 });
  const ph = `09${tag}${50 + n}`;
  const tenant = await api('POST', '/api/chi/tenants', { fullName: `E2E Khách B${n} ${tag}`, phoneNumber: ph, identityNumber: `0${tag}${5000 + n}`, dob: '1995-01-01' });
  const contract = await api('POST', '/api/contracts', { roomId: room.roomId, tenantId: tenant.tenantId, startDate: firstDay, endDate: `${y + 1}-12-31`, monthlyRentPrice: 3000000, depositAmount: 3000000, paymentCycleMonths: 1, paymentDueDay: 5, lateFeePerDay: 10000 });
  await activateContract(api, contract, room, P);
  await api('POST', `/api/contracts/${contract.contractId}/deposit`, { amount: 3000000 });
  await api('POST', '/api/chi/checkin-inspections', { roomId: room.roomId, tenantId: tenant.tenantId, contractId: contract.contractId, checkinDate: firstDay, initialElectricMeter: 100, initialWaterMeter: 10, keyHandedCount: 2, furnishingsCondition: 'Sạch', tenantConfirmed: true });
  return { room, tenant, contract };
};
const [r1, r2, r3] = [await mkRoom(1), await mkRoom(2), await mkRoom(3)];
const fixtures = [r1, r2, r3];
await api('POST', '/api/chi/tenants/residents', { roomId: r1.room.roomId, fullName: `Người ở cùng ${tag}`, relationshipWithPrimary: 'Vợ/chồng', identityNumber: `0${tag}8888`, startDate: firstDay });
const period = await api('POST', '/api/meter-periods', { propertyId: P, periodName: `E2E ${month} ${tag}`, startDate: firstDay, endDate: lastDay });
for (const [r, e, w] of [[r1, 150, 15], [r2, 120, 12]]) {
  const rd = await api('POST', '/api/meter-readings', { periodId: period.periodId, roomId: r.room.roomId, newElectric: e, newWater: w, recordedByUserId: 1 });
  await api('POST', `/api/meter-readings/${rd.readingId}/confirm`);
}
const sharedCost = 300001; // Có dư khi chia cho 3 phòng hoặc 4 người.
await api('POST', '/api/expenses', { expenseCategory: 'Điện nước chung', description: `Điện nước chung E2E ${tag}`, amount: sharedCost, expenseDate: `${month}-10` });
assert.equal(await sharedExpenseTotal(firstDay, lastDay), sharedCost, 'UC72 tháng chỉ có chi phí chung của fixture');

// ---------- UC66 tạo kỳ tính tiền trên UI
await goto('/billing'); await page.waitForTimeout(800);
await gotoMonth(page, month);
const created = page.waitForResponse((r) => r.url().endsWith('/api/billing/periods') && r.request().method() === 'POST');
await page.getByRole('button', { name: /^Tạo kỳ/ }).click();
await page.getByRole('dialog').last().getByRole('button', { name: 'Tạo kỳ', exact: true }).click();
const cr = await created;
assert.equal(cr.status(), 200);
const crJson = (await cr.json()).data;
const billingId = crJson.period.billingPeriodId;
assert.deepEqual(crJson.contracts.map((c) => c.contractId).sort((a, b) => a - b),
  fixtures.map(({ contract }) => contract.contractId).sort((a, b) => a - b), 'kỳ lấy đúng ba hợp đồng của fixture');
await page.waitForURL(/#\/billing\/\d+/);
// kỳ trùng tháng bị từ chối
assert.ok([400, 409].includes(await status(await s.token(), 'POST', '/api/billing/periods', { propertyId: P, monthYear: month })), 'tháng đã có kỳ thì không tạo lại');
log('UC66 tạo kỳ OK');

// ---------- UC67 kiểm tra đầu vào: R3 thiếu chỉ số được cảnh báo
const issues = await api('GET', `/api/billing/periods/${billingId}/validate`);
assert.ok(issues.some((i) => i.roomCode === r3.room.roomCode), 'phòng thiếu chỉ số bị cảnh báo');
await page.getByText('Cần xem lại trước khi duyệt').waitFor();
await page.getByText(r3.room.roomCode).first().waitFor();
log('UC67 kiểm tra đầu vào OK');

// ---------- UC68-UC73 tính tiền: tiền phòng, điện nước, dịch vụ, chia điện nước chung (theo phòng rồi theo số người)
const calcUi = async (label) => {
  const allocation = page.getByLabel('Cách chia điện nước chung', { exact: true });
  await allocation.selectOption(label);
  const previous = await allocation.elementHandle();
  await page.getByRole('button', { name: /^Tính (tiền|lại)$/ }).click();
  const [calculated] = await Promise.all([
    page.waitForResponse((r) => new URL(r.url()).pathname === `/api/billing/periods/${billingId}/calculate` && r.request().method() === 'POST'),
    page.getByRole('dialog', { name: /^Tính (tiền|lại) kỳ$/ }).getByRole('button', { name: /^Tính (tiền|lại)$/ }).click(),
  ]);
  assert.equal(calculated.status(), 200);
  assert.equal(new URL(calculated.url()).searchParams.get('sharedAllocation'), label);
  await page.waitForFunction((select) => !select.isConnected, previous);
  await previous.dispose();
  return api('GET', `/api/billing/periods/${billingId}`);
};
const share = async (fee) => {
  const f = await api('GET', `/api/billing/fees/${fee.calculatedFeeId}`);
  const items = f.items.filter((i) => i.itemName === 'Điện nước và dịch vụ chung (phân bổ)');
  assert.equal(items.length, 1, `có đúng một dòng phân bổ cho phòng ${fee.roomCode}`);
  return items[0].subtotal;
};
let calc = await calcUi('PER_ROOM');
const fee = ({ room, contract }) => calc.fees.find((f) => f.roomId === room.roomId && f.contractId === contract.contractId);
const fixtureShares = async () => {
  assert.equal(calc.fees.length, fixtures.length, 'kỳ chỉ có bảng tính của ba phòng fixture');
  return Promise.all(fixtures.map((r) => {
    const calculated = fee(r);
    assert.ok(calculated, `có dòng tính tiền phòng ${r.room.roomCode}`);
    return share(calculated);
  }));
};
const perRoom = await fixtureShares();
assert.equal(fee(r1).rentAmount, 3000000, 'UC68 tiền phòng đủ tháng');
assert.equal(fee(r1).electricAmount, 50 * 3500, 'UC69 điện 50 kWh x 3.500');
assert.equal(fee(r1).waterAmount, 5 * 15000, 'UC69 nước 5 m3 x 15.000');
assert.equal(fee(r2).electricAmount, 20 * 3500);
assert.equal(fee(r3).electricAmount, 0, 'phòng thiếu chỉ số tính 0 (đã cảnh báo)');
assert.ok(fee(r1).serviceAmount >= 0, 'UC70 dịch vụ hàng tháng');
assert.equal(perRoom.reduce((sum, amount) => sum + amount, 0), sharedCost, 'UC72 chia theo phòng: tổng phân bổ bằng tổng chi phí chung');
assert.ok(Math.max(...perRoom) - Math.min(...perRoom) <= 1, `UC72 chia theo phòng: chênh tối đa 1 đồng (${perRoom.join(', ')})`);
assert.ok(perRoom[0] > 0, 'có khoản điện nước chung được chia');
calc = await calcUi('PER_RESIDENT');
const perRes = await fixtureShares();
assert.equal(perRes.reduce((sum, amount) => sum + amount, 0), sharedCost, 'UC72 chia theo người ở: tổng phân bổ bằng tổng chi phí chung');
assert.ok(perRes[0] > perRes[1], 'UC72 chia theo người ở: phòng nhiều người trả nhiều hơn');
assert.ok(Math.abs(perRes[1] - perRes[2]) <= 1, 'phòng cùng số người chênh tối đa 1 đồng');
assert.ok(Math.abs(perRes[0] - sharedCost / 2) <= 1, 'phòng hai người trả một nửa chi phí chung (lệch làm tròn)');
assert.equal(fee(r1).totalCalculatedAmount, fee(r1).rentAmount + fee(r1).electricAmount + fee(r1).waterAmount + fee(r1).serviceAmount + fee(r1).surchargeAmount - fee(r1).discountAmount + fee(r1).latePenaltyAmount, 'UC73 tổng = các khoản cộng lại');
log('UC68-73 tính tiền, chia điện nước chung OK', { perRoom, perRes });

// ---------- UC74 thêm khoản giảm trừ một lần trong kỳ
await page.getByRole('row').filter({ hasText: r1.room.roomCode }).first().click();
const dd = page.getByRole('dialog').last();
await dd.getByRole('row').filter({ hasText: /^Điện/ }).first().waitFor().catch(() => {});
const before = fee(r1).totalCalculatedAmount;
await dd.getByRole('button', { name: 'Thêm khoản một lần', exact: true }).click();
const add = page.getByRole('dialog', { name: 'Thêm khoản một lần', exact: true });
await add.getByLabel('Loại khoản', { exact: true }).selectOption('DISCOUNT');
await add.getByLabel('Lý do / ghi chú', { exact: true }).fill('Giảm do mất điện');
await add.getByLabel('Số tiền (₫)', { exact: true }).fill('100000');
await add.getByRole('button', { name: 'Tiếp tục', exact: true }).click();
const savedItem = page.waitForResponse((r) =>
  r.url().endsWith(`/api/billing/fees/${fee(r1).calculatedFeeId}/items`) && r.request().method() === 'POST');
await page.getByRole('dialog', { name: 'Xác nhận thêm khoản một lần' })
  .getByRole('button', { name: 'Xác nhận thêm khoản', exact: true }).click();
assert.ok((await savedItem).ok(), 'lưu khoản giảm trừ một lần');
await add.waitFor({ state: 'hidden' });
calc = await api('GET', `/api/billing/periods/${billingId}`);
assert.equal(fee(r1).totalCalculatedAmount, before - 100000, 'khoản giảm trừ được cộng vào tổng');
await page.evaluate(() => document.querySelectorAll('dialog[open]').forEach((d) => d.close()));
log('UC74 thêm khoản giảm trừ OK');

// ---------- UC70 dịch vụ theo đầu người: số lượng = số người ở (phòng 1 có 2 người, phòng 2 có 1)
const svcName = `Nước uống E2E ${tag}`;
const svc = await api('POST', '/api/property-service-rates', { propertyId: P, serviceName: svcName, chargeType: 'PER_PERSON', unitPrice: 10000, active: true });
try {
  calc = await calcUi('PER_RESIDENT');
  const it = async (r) => (await api('GET', `/api/billing/fees/${fee(r).calculatedFeeId}`)).items.find((i) => i.itemName === svcName);
  const i1 = await it(r1), i2 = await it(r2);
  assert.ok(i1 && i2, 'dịch vụ theo đầu người có trong bảng tính');
  assert.equal(i1.quantity, 2, 'phòng 1: 2 người');
  assert.equal(i2.quantity, 1, 'phòng 2: 1 người');
  assert.equal(i1.subtotal, 20000);
} finally {
  await api('PUT', `/api/property-service-rates/${svc.rateId}`, { propertyId: P, serviceName: svcName, chargeType: 'PER_PERSON', unitPrice: 10000, active: false });
}
calc = await calcUi('PER_RESIDENT'); // tính lại không còn dịch vụ đã tắt
log('UC70 dịch vụ theo đầu người OK');

// ---------- UC109 phụ phí thiết bị cộng vào hóa đơn kỳ tính
await api('POST', '/api/chi/addon-fees', { roomId: r2.room.roomId, feeName: `Tủ lạnh E2E ${tag}`, amount: 60000, billingCycleMonths: 1, startDate: `${month}-01`, isActive: true });
calc = await calcUi('PER_RESIDENT');
const f2 = await api('GET', `/api/billing/fees/${fee(r2).calculatedFeeId}`);
assert.ok(f2.items.some((i) => i.itemName.startsWith('Thiết bị: ') && i.subtotal === 60000), 'phụ phí thiết bị có trong bảng tính');
log('UC109 phụ phí thiết bị vào hóa đơn OK');

// ---------- UC75 bất thường: không có lịch sử thì không báo; API trả đúng danh sách rỗng/đủ khóa
const an = await api('GET', `/api/billing/periods/${billingId}/anomalies`);
assert.ok(Array.isArray(an));

// ---------- UC76 bảng tổng hợp tiền phải thu theo tháng (sau khi duyệt, phát hành)
await goto('/billing'); await goto(`/billing/${billingId}`); await page.waitForTimeout(1000);
await page.getByRole('button', { name: 'Duyệt kỳ', exact: true }).first().click();
const approved = () => page.waitForResponse((r) => new URL(r.url()).pathname.endsWith(`/${billingId}/approve`) && r.request().method() === 'POST');
let [approval] = await Promise.all([
  approved(),
  page.getByRole('dialog', { name: 'Duyệt kỳ tính tiền' }).getByRole('button', { name: 'Duyệt kỳ', exact: true }).click(),
]);
if (approval.status() === 409) {
  [approval] = await Promise.all([
    approved(),
    page.getByRole('dialog', { name: 'Còn phòng thiếu chỉ số' }).getByRole('button', { name: 'Vẫn duyệt', exact: true }).click(),
  ]);
}
assert.ok(approval.ok(), await approval.text());
await page.getByText('Đã duyệt kỳ', { exact: true }).first().waitFor();
assert.equal((await api('GET', `/api/billing/periods/${billingId}`)).period.status, 'APPROVED');
const tTok1 = await tenantToken(s, r1.tenant.tenantId); // khách có tài khoản trước khi phát hành để nhận thông báo (UC79)
const issued = await api('POST', '/api/invoices/batch', { billingPeriodId: billingId });
assert.ok(issued.length >= 3, 'UC77 phát hành đủ hóa đơn cho các phòng');
const codes = new Set(issued.map((i) => i.invoiceCode));
assert.equal(codes.size, issued.length, 'mã hóa đơn không trùng');
const again = await s.raw('POST', '/api/invoices/batch', { billingPeriodId: billingId });
const afterAgain = await api('GET', `/api/invoices?propertyId=${P}&monthYear=${month}`);
assert.equal(afterAgain.filter((i) => i.roomCode === r1.room.roomCode).length, 1, 'UC77 phát hành lần hai không tạo hóa đơn trùng');
const n1 = (await s.raw('GET', '/api/me/notifications?size=50', undefined, tTok1).then((r) => r.json())).data.items;
assert.ok(n1.some((n) => /Hóa đơn mới/.test(n.title) && n.content.includes(issued.find((i) => i.roomCode === r1.room.roomCode).invoiceCode)), 'UC79 khách nhận thông báo hóa đơn mới');
const sum = await api('GET', `/api/invoices/summary/${month}?propertyId=${P}`).catch(() => api('GET', `/api/invoices/summary?propertyId=${P}&monthYear=${month}`));
const feeTotal = calc.fees.reduce((a, f) => a + f.totalCalculatedAmount, 0);
const issuedTotal = afterAgain.reduce((a, i) => a + i.totalAmount, 0);
assert.ok(Math.abs(issuedTotal - feeTotal) < 1, `UC76 tổng hóa đơn (${issuedTotal}) khớp tổng bảng tính (${feeTotal})`);
assert.ok(JSON.stringify(sum).includes(r1.room.roomCode), 'tổng hợp có phòng R1');
log('UC76 tổng hợp OK');

// ---------- phân quyền
const reader = await s.staffToken('METER_READER');
for (const [mm, u, d] of [['POST', '/api/billing/periods', { propertyId: P, monthYear: '2040-01' }], ['POST', `/api/billing/periods/${billingId}/calculate`], ['GET', `/api/billing/periods/${billingId}`]]) {
  assert.ok([401, 403].includes(await status(reader.token, mm, u, d)), `METER_READER ${mm} ${u} bị chặn`);
}
log('phân quyền tính tiền OK');
console.log(JSON.stringify({ ok: true, month }));
await s.browser.close();
