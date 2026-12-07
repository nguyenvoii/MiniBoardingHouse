// BASE_URL=http://127.0.0.1:18084 node audit/e2e/confirmations.mjs
// Dùng app QA với SQL Server tạm MBH_P123_TMP. Fixture tạo và thay đổi dữ liệu thật.
import { mkdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { assert, base, fixtureInvoice, log, start, tag, tenantToken } from './lib.mjs';
import { fixtureRoom, gotoMonth } from './lib2.mjs';

const s = await start();
const { page, api, raw, goto } = s;
const artifacts = new URL(`./artifacts/confirmations-${tag}/`, import.meta.url);
const button = (scope, name) => scope.getByRole('button', { name, exact: true });
const click = (scope, name) => button(scope, name).click();
const dlg = (name) => page.getByRole('dialog', { name, exact: true });
const closeDetail = async (name) => {
  const detail = page.getByRole('dialog', { name, exact: true, includeHidden: true });
  await click(detail.locator('.dlg-head'), 'Đóng');
  await detail.waitFor({ state: 'detached' });
};
const row = (subject) => page.getByRole('row').filter({ hasText: subject });
const get = (path) => api('GET', path);
const visit = async (hash) => {
  if (page.url().endsWith(`#${hash}`)) await page.reload({ waitUntil: 'networkidle' });
  else await goto(hash);
};
const reason = 'Lý do xác nhận từ bộ kiểm thử giao diện';
const methodWrites = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);
const requests = [];
page.on('request', (request) => {
  const path = new URL(request.url()).pathname;
  if (path.startsWith('/api/') && methodWrites.has(request.method())) requests.push(`${request.method()} ${path}`);
});

const waitWrite = (test) => page.waitForResponse((res) =>
  res.request().method() === test.method && new URL(res.url()).pathname === test.path);

async function runCase(test, index) {
  const label = test.title;
  const dialog = page.getByRole('dialog', { name: label, exact: true, includeHidden: true });
  const before = await test.read();
  test.checkBefore?.(before);
  const startCancel = requests.length;
  const open = async () => {
    await test.open();
    await dialog.waitFor();
    for (const subject of test.subjects) await dialog.getByText(subject, { exact: false }).first().waitFor();
    if (test.focus) {
      assert.ok(await button(dialog, test.focus).evaluate((el) => el === document.activeElement),
        `${label}: hành động an toàn phải nhận focus trước`);
    }
    await test.fill?.(dialog);
  };
  await open();
  if (test.screenshot) {
    await page.screenshot({ path: fileURLToPath(new URL(`${index + 1}-${test.screenshot}.png`, artifacts)) });
  }
  if (test.cancel === 'Escape') await page.keyboard.press('Escape');
  else if (test.cancel === 'backdrop') await page.mouse.click(2, 2);
  else await click(dialog, test.cancel ?? 'Hủy bỏ');
  await dialog.waitFor({ state: 'detached' });
  assert.deepEqual(await test.read(), before, `${label}: API phải trả trạng thái cũ sau khi hủy`);
  assert.deepEqual(requests.slice(startCancel), [], `${label}: mở/hủy không được gửi request ghi`);

  await open();
  const action = button(dialog, test.confirm);
  if (test.code) {
    assert.ok(await action.isDisabled(), `${label}: chưa gõ mã thì không được xác nhận`);
    const code = dialog.getByLabel(test.code.label, { exact: true });
    await code.fill('SAI-MA');
    assert.ok(await action.isDisabled(), `${label}: gõ mã sai thì không được xác nhận`);
    await code.fill(test.code.value);
  }
  if (test.failOnce) {
    const message = 'Máy chủ tạm lỗi. Giữ hộp thoại để thử lại.';
    await page.route(`**${test.path}`, (route) => route.fulfill({ status: 503, json: { message } }), { times: 1 });
    const [failed] = await Promise.all([waitWrite(test), action.click()]);
    assert.equal(failed.status(), 503);
    await dialog.getByRole('alert').getByText(message, { exact: true }).waitFor();
    assert.deepEqual(await test.read(), before, `${label}: dữ liệu giữ nguyên khi có lỗi`);
  }
  const startConfirm = requests.length;
  const [response] = await Promise.all([waitWrite(test), test.failOnce ? action.dblclick() : action.click()]);
  const expectedWrites = [`${test.method} ${test.path}`];
  let result = response;
  if (test.allowForce && result.status() === 409) {
    const force = dlg('Còn phòng thiếu chỉ số');
    const { message } = await result.json();
    await force.getByText(message, { exact: false }).waitFor();
    [result] = await Promise.all([waitWrite(test), click(force, 'Vẫn duyệt')]);
    expectedWrites.push(expectedWrites[0]);
  }
  assert.ok(result.ok(), `${label}: ${result.status()} ${(await result.text()).slice(0, 300)}`);
  await dialog.waitFor({ state: 'detached' });
  const after = await test.read();
  assert.deepEqual(requests.slice(startConfirm), expectedWrites, `${label}: chỉ gửi lượt ghi đã xác nhận`);
  test.check(after, before);
  await test.cleanup?.();
  log(`${index + 1}. ${label} — hủy giữ dữ liệu, xác nhận đổi đúng`);
}

try {
  await mkdir(artifacts, { recursive: true });
  const fx = await fixtureInvoice(api, { label: 'XN', draftOnly: true });
  const paidFx = await fixtureInvoice(api, { label: 'XNTHU' });
  const billPath = `/api/billing/periods/${fx.billingPeriodId}`;
  const invoiceList = `/api/invoices?propertyId=1&monthYear=${fx.month}`;
  const invoiceForFixture = async () => {
    const invoice = (await get(invoiceList)).find((i) => i.roomId === fx.room.roomId);
    assert.ok(invoice, 'Có hóa đơn của fixture sau khi phát hành');
    return invoice;
  };
  const openInvoice = async (inv) => {
    await visit(`/invoices?q=${encodeURIComponent(inv.invoiceCode)}`);
    await row(inv.invoiceCode).click();
    return dlg(`Hóa đơn ${inv.invoiceCode}`);
  };
  const openContract = async (contract) => {
    await visit(`/contracts?open=${contract.contractId}`);
    const detail = dlg(`Hợp đồng ${contract.contractCode}`);
    await detail.waitFor();
    return detail;
  };
  const findFee = async () => (await get(billPath)).fees.find((f) => f.roomId === fx.room.roomId);
  const rate = async () => {
    const fee = await findFee();
    const rent = (await get(`/api/billing/fees/${fee.calculatedFeeId}`)).items.find((i) => i.itemName === 'Tiền phòng');
    assert.ok(rent, 'Có dòng tiền phòng chuẩn');
    return rent;
  };
  const originalPrice = Number((await rate()).unitPrice);
  await api('PUT', `/api/billing/fee-items/${(await rate()).detailId}`, { unitPrice: originalPrice + 13500 });
  const chargePath = `/api/contracts/${fx.contract.contractId}/charges`;
  const charge = await api('POST', chargePath, { type: 'DAMAGE', description: `Ổ khóa kiểm thử ${tag}`, amount: 185000 });
  const rentPrice = async () => Number((await rate()).unitPrice);

  const draftRoom = await api('POST', '/api/chi/rooms', {
    propertyId: 1, floorId: 1, roomCode: `E2E-XNNHAP-${tag}`, areaSqm: 21, maxOccupants: 2,
    baseRentPrice: 2900000, depositAmount: 1000000, initialElectricMeter: 0, initialWaterMeter: 0,
  });
  const draftTenant = await api('POST', '/api/chi/tenants', {
    fullName: `Khách xác nhận nháp ${tag}`, phoneNumber: `08${tag}83`, identityNumber: `0${tag}8301`, dob: '1995-01-01',
  });
  const draft = await api('POST', '/api/contracts', {
    tenantId: draftTenant.tenantId, roomId: draftRoom.roomId, startDate: `${fx.month}-01`, endDate: `${fx.month.slice(0, 4)}-12-31`,
    monthlyRentPrice: 2900000, depositAmount: 1000000, paymentCycleMonths: 1, paymentDueDay: 5,
  });

  const tenantAuth = await tenantToken(s, fx.tenant.tenantId);
  const loginPath = '/api/auth/login';
  const currentPassword = `Qa#${tag}Tn9`; // tenantToken đặt mật khẩu cho fixture
  const tenantLogin = (password) => raw('POST', loginPath, { identifier: fx.phone, password });
  const loginOk = async (password) => (await tenantLogin(password)).ok();
  const description = `Yêu cầu kiểm tra van nước ${tag}`;
  const repair = await raw('POST', '/api/me/maintenance-requests', { roomId: fx.room.roomId, category: 'WATER_ISSUE', description }, tenantAuth);
  assert.ok(repair.ok(), 'Dựng yêu cầu sửa chữa của khách');
  const { requestId } = (await repair.json()).data;
  const ticketPath = `/api/maintenance-requests/${requestId}`;

  const staffData = { fullName: `Nhân viên xác nhận ${tag}`, email: `xn.${tag}@example.test`, roles: ['CASHIER'] };
  const { staff } = await api('POST', '/api/staff', staffData);
  const staffPath = `/api/staff/${staff.userId}/status`;
  const staffStatus = async () => (await get(`/api/staff/${staff.userId}`)).status;

  const qr = (await api('POST', '/api/payments/qr', { invoiceId: paidFx.invoice.invoiceId, method: 'QR_CODE' })).payment;
  const qrPath = `/api/payments/${qr.transactionId}`;
  const paidState = async () => {
    const payment = await get(qrPath);
    const detail = await get(`/api/invoices/${qr.invoiceId}`);
    return { status: payment.status, paid: Number(detail.paidAmount ?? detail.invoice.paidAmount) };
  };

  const meterPeriods = await get('/api/meter-periods?propertyId=1');
  const billPeriods = await get('/api/billing/periods?propertyId=1');
  const meterMonth = Array.from({ length: 240 }, (_, i) => `${2038 + Math.floor(i / 12)}-${String(i % 12 + 1).padStart(2, '0')}`)
    .find((m) => !meterPeriods.some((p) => p.startDate.slice(0, 7) <= m && m <= p.endDate.slice(0, 7))
      && !billPeriods.some((b) => b.monthYear === m));
  assert.ok(meterMonth, 'Có tháng riêng cho bộ fixture chỉ số');
  const meterTenant = await api('POST', '/api/chi/tenants', {
    fullName: `Khách xác nhận chỉ số ${tag}`, phoneNumber: `08${tag}84`, identityNumber: `0${tag}8401`, dob: '1995-01-01',
  });
  const meterFx = await fixtureRoom(api, { label: 'XNCS', startMonth: meterMonth, tenant: meterTenant });
  const lastDay = new Date(Number(meterMonth.slice(0, 4)), Number(meterMonth.slice(5)), 0).getDate();
  const meter = await api('POST', '/api/meter-periods', {
    propertyId: 1, periodName: `Chỉ số xác nhận ${tag}`, startDate: `${meterMonth}-01`, endDate: `${meterMonth}-${lastDay}`,
  });
  const meterPath = `/api/meter-periods/${meter.periodId}`;
  await api('POST', '/api/meter-readings', { periodId: meter.periodId, roomId: meterFx.room.roomId, newElectric: 110, newWater: 11 });
  const grid = () => get(`${meterPath}/grid`);
  const verified = async () => (await grid()).rows.find((r) => r.roomId === meterFx.room.roomId).verified;
  const meterClosed = async () => (await get('/api/meter-periods?propertyId=1')).find((p) => p.periodId === meter.periodId).closed;

  const monthLabel = `Tháng ${Number(fx.month.slice(5))}/${fx.month.slice(0, 4)}`;
  const draftPath = `/api/contracts/${draft.contractId}`;
  const scans = (inv) => `/api/invoices/${inv.invoiceId}/scans`;
  const chargeStatus = async () => (await get(chargePath)).find((c) => c.chargeId === charge.chargeId).status;
  const billingStatus = async () => (await get(billPath)).period.status;
  const ids = async () => (await get(invoiceList)).map((i) => i.roomId).sort((a, b) => a - b);
  const openBill = () => goto(`/billing/${fx.billingPeriodId}`);
  const checkEq = (expected) => (actual) => assert.equal(actual, expected);
  const prepared = () => ({ focus: 'Quay lại', cancel: 'Quay lại', fill: (d) => d.getByLabel('Lý do hủy', { exact: true }).fill(reason) });

  const tests = [
    {
      title: 'Hủy hợp đồng', confirm: 'Hủy hợp đồng', subjects: [draft.contractCode, draftRoom.roomCode],
      method: 'POST', path: `${draftPath}/cancel`,
      open: async () => click(await openContract(draft), 'Hủy'),
      ...prepared(), code: { label: 'Gõ lại mã hợp đồng để xác nhận', value: draft.contractCode }, screenshot: 'huy-hop-dong',
      read: async () => (await get(draftPath)).contract.status, checkBefore: checkEq('DRAFT'), check: checkEq('CANCELLED'),
      cleanup: async () => {
        const name = `Hợp đồng ${draft.contractCode}`;
        await dlg(name).getByText('Đã hủy', { exact: true }).waitFor();
        await closeDetail(name);
      },
    },
    {
      title: 'Hủy khoản phát sinh', confirm: 'Xác nhận hủy khoản', subjects: [charge.description, fx.room.roomCode],
      method: 'POST', path: `${chargePath}/${charge.chargeId}/cancel`,
      open: async () => click(await openContract(fx.contract), `Hủy khoản ${charge.description}`),
      ...prepared(), read: chargeStatus, checkBefore: checkEq('BILLED'), check: checkEq('CANCELLED'),
      cleanup: () => closeDetail(`Hợp đồng ${fx.contract.contractCode}`),
    },
    {
      title: 'Từ chối yêu cầu sửa chữa', confirm: 'Từ chối yêu cầu', subjects: [`#${requestId}`, description, fx.room.roomCode],
      method: 'POST', path: `/api/maintenance/${requestId}/reject`, cancel: 'Escape', focus: 'Hủy bỏ',
      open: async () => {
        const detail = dlg(`Sự cố phòng ${fx.room.roomCode}`);
        if (!(await detail.isVisible())) {
          await visit('/maintenance');
          await page.getByLabel('Lọc theo trạng thái sự cố', { exact: true }).selectOption('OPEN');
          await row(fx.room.roomCode).filter({ has: page.getByRole('cell', { name: description, exact: true }) }).click();
        }
        await click(detail, 'Từ chối');
      },
      fill: (d) => d.getByLabel('Lý do từ chối', { exact: true }).fill(reason),
      read: async () => { const t = await get(ticketPath); return [t.status, t.rejectReason, t.billed]; },
      checkBefore: (state) => assert.equal(state[0], 'OPEN'), check: (state) => assert.deepEqual(state, ['REJECTED', reason, false]),
    },
    {
      title: 'Cấp lại mật khẩu', confirm: 'Cấp lại mật khẩu', subjects: [fx.tenant.fullName, fx.phone],
      method: 'POST', path: `/api/tenants/${fx.tenant.tenantId}/account/reset-password`, focus: 'Hủy bỏ',
      open: async () => {
        await visit('/tenants'); await page.getByPlaceholder('Tên, số điện thoại, CCCD hoặc phòng').fill(fx.phone);
        await row(fx.tenant.fullName).click(); await click(dlg(fx.tenant.fullName), 'Cấp lại mật khẩu tạm');
      },
      read: () => loginOk(currentPassword), checkBefore: checkEq(true), check: checkEq(false),
      cleanup: async () => {
        const credentials = dlg('Đã cấp tài khoản');
        const password = await credentials.locator('dd').last().innerText();
        assert.ok(await loginOk(password), 'Mật khẩu tạm mới đăng nhập được');
        await click(credentials, 'Xong');
        await closeDetail(fx.tenant.fullName);
      },
    },
    {
      title: 'Tính lại kỳ', confirm: 'Tính lại', subjects: [monthLabel, 'mất chỉnh sửa tay'],
      method: 'POST', path: `${billPath}/calculate`, focus: 'Hủy bỏ', cancel: 'Escape',
      open: async () => { await openBill(); await click(page, 'Tính lại'); },
      read: rentPrice, checkBefore: checkEq(originalPrice + 13500), check: checkEq(originalPrice),
    },
    {
      title: 'Duyệt kỳ tính tiền', confirm: 'Duyệt kỳ', subjects: [monthLabel, 'Bảng tính sẽ bị khóa'],
      method: 'POST', path: `${billPath}/approve`, allowForce: true,
      open: async () => { await openBill(); await click(page, 'Duyệt kỳ'); },
      read: billingStatus, checkBefore: checkEq('DRAFT'), check: checkEq('APPROVED'),
    },
    {
      title: 'Phát hành hóa đơn hàng loạt', confirm: /^Phát hành \d+ hóa đơn$/, subjects: [monthLabel, 'tổng bảng tính'],
      method: 'POST', path: '/api/invoices/batch', cancel: 'backdrop', screenshot: 'phat-hanh-hang-loat',
      open: async () => { await openBill(); await click(page, 'Phát hành hóa đơn'); },
      read: ids, checkBefore: (state) => assert.ok(!state.includes(fx.room.roomId)),
      check: (after, before) => assert.equal(after.filter((id) => id === fx.room.roomId).length - before.filter((id) => id === fx.room.roomId).length, 1),
    },
    {
      title: 'Xác nhận chỉ số điện nước', confirm: 'Xác nhận tất cả', subjects: [meter.periodName, 'đủ điều kiện'],
      method: 'POST', path: `${meterPath}/readings/confirm-all`, cancel: 'Escape',
      open: async () => {
        if (!page.url().endsWith('#/meters')) { await goto('/meters'); await gotoMonth(page, meterMonth); }
        await click(page, 'Xác nhận tất cả');
      },
      read: verified, checkBefore: checkEq(false), check: checkEq(true), screenshot: 'xac-nhan-chi-so',
    },
    {
      title: 'Đóng kỳ chỉ số', confirm: 'Đóng kỳ chỉ số', subjects: [meter.periodName, 'không thể ghi hoặc điều chỉnh'],
      method: 'PATCH', path: `${meterPath}/closed`, focus: 'Hủy bỏ',
      open: () => click(page, 'Đóng kỳ'),
      read: meterClosed, checkBefore: checkEq(false), check: checkEq(true),
    },
    {
      title: 'Khóa tài khoản', confirm: 'Khóa', subjects: [staff.fullName, staff.email],
      method: 'PATCH', path: staffPath, focus: 'Hủy bỏ', failOnce: true,
      open: async () => { await goto('/staff'); await page.getByLabel('Tìm nhân viên').fill(staff.email); await click(row(staff.fullName), 'Khóa'); },
      read: staffStatus, checkBefore: checkEq('ACTIVE'), check: checkEq('LOCKED'),
    },
    {
      title: `Xác nhận giao dịch ${qr.transactionCode ?? qr.transactionId}`, confirm: 'Xác nhận thanh toán', subjects: [qr.invoiceCode, 'Số tiền thực nhận'],
      method: 'POST', path: `${qrPath}/confirm`,
      open: async () => {
        if (!page.url().endsWith('#/payments')) {
          await goto('/payments');
          await page.getByLabel('Chọn tháng của giao dịch').selectOption('all');
          await page.waitForLoadState('networkidle');
          await page.getByLabel('Lọc theo trạng thái giao dịch').selectOption('PENDING');
        }
        await click(row(qr.transactionCode), 'Xác nhận');
      },
      read: paidState, checkBefore: (state) => assert.equal(state.status, 'PENDING'),
      check: (after, before) => assert.deepEqual(after, { status: 'SUCCESS', paid: before.paid + Number(qr.amountPaid) }),
    },
  ];

  // Phát hành từ màn hình trước, rồi dùng chính hóa đơn đó để kiểm tra xóa ảnh và hủy.
  for (const [index, test] of tests.entries()) await runCase(test, index);
  const inv = await invoiceForFixture();
  const scanPath = scans(inv);
  const scanName = `phieu-thu-${tag}.png`;
  const image = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGOQdDAEAAEAAIuSjMo4AAAAAElFTkSuQmCC', 'base64');
  const uploaded = await page.request.post(`${base}${scanPath}`, {
    headers: { Authorization: `Bearer ${await s.token()}` },
    multipart: { file: { name: scanName, mimeType: 'image/png', buffer: image } },
  });
  assert.ok(uploaded.ok(), `Dựng ảnh bản ký: ${uploaded.status()}`);
  const [scan] = await get(scanPath);
  assert.equal(scan.originalName, scanName);
  const invoiceCases = [
    {
      title: 'Xóa ảnh bản ký', confirm: 'Xóa ảnh', subjects: [scanName, inv.invoiceCode],
      method: 'DELETE', path: `${scanPath}/${scan.scanId}`, cancel: 'Escape', focus: 'Hủy bỏ', screenshot: 'xoa-anh',
      open: async () => {
        const receipt = await openInvoice(inv);
        await click(receipt, `Xóa ảnh ${scanName}`);
      },
      code: { label: `Gõ lại ${inv.invoiceCode} để xác nhận`, value: inv.invoiceCode },
      read: async () => (await get(scanPath)).map((photo) => photo.scanId),
      checkBefore: (state) => assert.deepEqual(state, [scan.scanId]), check: (state) => assert.deepEqual(state, []),
      cleanup: () => click(dlg(`Hóa đơn ${inv.invoiceCode}`), 'Đóng'),
    },
    {
      title: 'Hủy hóa đơn', confirm: 'Hủy hóa đơn', subjects: [inv.invoiceCode, inv.roomCode],
      method: 'PATCH', path: `/api/invoices/${inv.invoiceId}/cancel`, focus: 'Hủy bỏ',
      open: async () => {
        const receipt = await openInvoice(inv);
        await receipt.getByText('Hủy hóa đơn (phát hành nhầm)', { exact: true }).click();
        await receipt.getByLabel('Lý do hủy', { exact: true }).fill(reason);
        await click(receipt, 'Hủy hóa đơn');
      },
      read: async () => (await invoiceForFixture()).paymentStatus,
      checkBefore: (state) => assert.notEqual(state, 'CANCELLED'), check: checkEq('CANCELLED'),
    },
  ];
  for (const [index, test] of invoiceCases.entries()) await runCase(test, tests.length + index);
  log(`Hoàn thành ${tests.length + invoiceCases.length} ca xác nhận. Ảnh: ${fileURLToPath(artifacts)}`);
} finally {
  await s.browser.close();
}
