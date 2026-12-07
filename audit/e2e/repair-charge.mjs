// Chỉ chạy trên app dùng MBH_P123_TMP. BASE_URL=http://127.0.0.1:18084 node audit/e2e/repair-charge.mjs
import { mkdir } from 'node:fs/promises';
import { assert, base, fixtureInvoice, log, openAs, start, tag, tenantToken } from './lib.mjs';

const s = await start();
const { page, api, goto } = s;
const shots = process.env.SCREENSHOT_DIR ?? `audit/e2e/artifacts/repair-charge-${tag}`;
const cost = 200000;
const description = `Thay vòi lavabo bị gãy ${tag}`;
const rejectedDescription = `Kiểm tra đường nước ngoài phòng ${tag}`;
const rejectReason = 'Sự cố thuộc đường ống ngoài khu trọ, cần báo đơn vị cấp nước.';
const amount = (n) => new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 }).format(n);
const button = (scope, name) => scope.getByRole('button', { name, exact: true });
const click = (scope, name) => button(scope, name).click();
const visible = (scope, message) => scope.getByText(message, { exact: true }).waitFor();
const dialog = (p, name) => p.getByRole('dialog', { name, exact: true });
const screenshot = (p, name, mask = []) => p.screenshot({ path: `${shots}/${name}.png`, fullPage: true, mask });
const response = (p, method, path) => p.waitForResponse((r) =>
  new URL(r.url()).pathname === path && r.request().method() === method);
const data = async (pending) => {
  const result = await pending;
  const body = await result.json();
  assert.ok(result.ok(), `${result.request().method()} ${result.url()} → ${result.status()} ${body.message ?? ''}`);
  return body.data ?? body;
};

try {
  await mkdir(shots, { recursive: true });
  const fx = await fixtureInvoice(api, { label: 'RCUI', draftOnly: true });
  assert.equal((await api('GET', `/api/contracts/${fx.contract.contractId}`)).contract.status, 'ACTIVE');
  const periodPath = `/api/billing/periods/${fx.billingPeriodId}`;
  const baseline = await api('GET', periodPath);
  const baselineFee = baseline.fees.find((f) => f.contractId === fx.contract.contractId);
  assert.equal(baseline.period.status, 'DRAFT');
  assert.ok(baselineFee, 'Có bảng tính của hợp đồng trong kỳ nháp');
  const category = (await api('GET', '/api/incident-categories?type=INCIDENT&active=true'))
    .find((c) => c.categoryCode === 'WATER_ISSUE');
  assert.ok(category, 'Có nhóm sự cố nước đang hoạt động');
  const price = await api('POST', '/api/repair-prices', {
    name: `Thay vòi lavabo E2E ${tag}`, categoryId: category.categoryId, unitPrice: cost, unit: 'cái', payer: 'TENANT',
  });
  const { page: customer } = await openAs(s, await tenantToken(s, fx.tenant.tenantId), { width: 420, height: 900 });
  const { page: manager } = await openAs(s, (await s.staffToken('MANAGER')).token);
  const customerCard = (note) => customer.locator('.inv-row').filter({ has: customer.getByText(note, { exact: true }) });
  const support = `${base}/#/me/support`;
  const tenantInvoices = `${base}/#/me/invoices`;
  const openTicket = async (staff, note, status) => {
    const row = staff.getByRole('row').filter({ hasText: note });
    await visible(row, status);
    await row.click();
    const detail = dialog(staff, `Sự cố phòng ${fx.room.roomCode}`);
    await visible(detail, status);
    return detail;
  };
  const submitRepair = async (note, priced, shot) => {
    await click(customer, 'Báo sự cố');
    const form = dialog(customer, 'Báo sự cố');
    if (priced) {
      await form.getByRole('button', { name: new RegExp(price.name) }).click();
      await visible(form.locator('.repair-total'), `${amount(cost)} ₫`);
    } else {
      await form.getByText('Báo sự cố ngoài bảng giá', { exact: true }).click();
      await form.getByLabel('Nhóm sự cố', { exact: true }).selectOption(category.categoryCode);
    }
    await form.getByLabel('Mô tả ngắn', { exact: true }).fill(note);
    await screenshot(customer, `${shot}-form`);
    const saved = response(customer, 'POST', '/api/me/maintenance-requests');
    await click(form, 'Gửi yêu cầu');
    const ticket = await data(saved);
    assert.equal(ticket.status, 'OPEN');
    assert.equal(ticket.roomId, fx.room.roomId);
    await form.waitFor({ state: 'hidden' });
    await visible(customerCard(note), 'Mới gửi');
    await screenshot(customer, shot);
    return ticket;
  };

  await customer.goto(support);
  const created = await submitRepair(description, true, '01-khach-gui-yeu-cau');
  assert.deepEqual(created.pricedItems.map((i) => [i.priceId, i.payer, Number(i.subtotal)]), [[price.priceId, 'TENANT', cost]]);
  const requestPath = `/api/maintenance-requests/${created.requestId}`;
  const chargePath = `/api/maintenance/${created.requestId}`;

  await manager.goto(`${base}/#/maintenance`);
  const opened = await openTicket(manager, description, 'Mới gửi');
  await visible(opened, 'Chưa quyết');
  await click(opened, 'Giao người khác');
  const assignment = dialog(manager, 'Phân công xử lý');
  await assignment.getByRole('searchbox', { name: 'Người xử lý' }).click();
  await assignment.getByRole('option', { name: /\(tôi\)$/ }).click();
  const assigned = response(manager, 'PATCH', `${requestPath}/assign`);
  await click(assignment, 'Phân công');
  assert.equal((await data(assigned)).status, 'ASSIGNED');
  await assignment.waitFor({ state: 'hidden' });
  const accepted = await openTicket(manager, description, 'Đã tiếp nhận');
  await screenshot(manager, '02-quan-ly-tiep-nhan');
  const started = response(manager, 'PATCH', `${requestPath}/start`);
  await click(accepted, 'Bắt đầu xử lý');
  await manager.getByRole('dialog', { name: 'Bắt đầu xử lý', exact: true }).getByRole('button', { name: 'Bắt đầu xử lý', exact: true }).click();
  assert.equal((await data(started)).status, 'IN_PROGRESS');
  await accepted.waitFor({ state: 'hidden' });
  const fixing = await openTicket(manager, description, 'Đang sửa');
  await screenshot(manager, '03-dang-sua');
  await click(fixing, 'Ghi kết quả, hoàn tất');
  const resolve = dialog(manager, 'Hoàn tất sửa chữa');
  await resolve.getByLabel('Chi phí thực tế (₫)', { exact: true }).fill(String(cost));
  await resolve.getByLabel('Ghi chú kết quả', { exact: true }).fill('Đã thay vòi và kiểm tra rò rỉ.');
  const resolved = response(manager, 'PATCH', `${requestPath}/resolve`);
  await click(resolve, 'Hoàn tất');
  const ticket = await data(resolved);
  assert.deepEqual([ticket.status, ticket.chargeTo, ticket.chargeConfirmed, Number(ticket.repairCost)], ['RESOLVED', 'TENANT', false, cost]);
  await resolve.waitFor({ state: 'hidden' });
  const resolvedDetail = await openTicket(manager, description, 'Chờ xác nhận hoàn tất');
  await visible(resolvedDetail, `${amount(cost)} ₫`);
  await screenshot(manager, '04-hoan-thanh');
  const closed = response(manager, 'PATCH', `${requestPath}/close`);
  await click(resolvedDetail, 'Xác nhận hoàn tất');
  await manager.getByRole('dialog', { name: 'Đóng yêu cầu sửa chữa', exact: true }).getByRole('button', { name: 'Đóng yêu cầu sửa chữa', exact: true }).click();
  assert.equal((await data(closed)).status, 'CLOSED');
  await resolvedDetail.waitFor({ state: 'hidden' });
  await manager.getByLabel('Lọc theo trạng thái sự cố').selectOption({ label: 'Hoàn thành' });
  const completed = await openTicket(manager, description, 'Hoàn thành');

  await click(completed, 'Đổi bên chịu phí');
  const edit = dialog(manager, 'Đổi bên chịu phí');
  const payer = edit.getByLabel('Ai chịu phí', { exact: true });
  const reason = edit.getByLabel('Lý do đổi bên chịu phí', { exact: true });
  await payer.selectOption('LANDLORD');
  await reason.fill('ngắn');
  await click(edit, 'Lưu');
  await visible(edit.getByRole('alert'), 'Lý do đổi bên chịu phí phải có ít nhất 10 ký tự');
  await screenshot(manager, '05-bat-buoc-ly-do-doi-ben');
  const chargeReason = 'Chủ trọ hỗ trợ vì vòi đã hao mòn.';
  await reason.fill(chargeReason);
  const toLandlord = response(manager, 'PUT', `${chargePath}/charge`);
  await click(edit, 'Lưu');
  const landlordCharge = await data(toLandlord);
  assert.deepEqual([landlordCharge.chargeTo, landlordCharge.chargeReason], ['LANDLORD', chargeReason]);
  await edit.waitFor({ state: 'hidden' });
  await visible(completed, `Lý do đổi bên chịu phí: ${chargeReason}`);
  assert.equal(await button(completed, 'Xác nhận tính vào khách').count(), 0);
  await customer.reload();
  await visible(customerCard(description), 'Chủ trọ chịu');
  await screenshot(customer, '06-chu-tro-chiu');

  await click(completed, 'Đổi bên chịu phí');
  await payer.selectOption('TENANT');
  await reason.waitFor({ state: 'hidden' });
  const toTenant = response(manager, 'PUT', `${chargePath}/charge`);
  await click(edit, 'Lưu');
  const tenantCharge = await data(toTenant);
  assert.deepEqual([tenantCharge.chargeTo, tenantCharge.chargeReason], ['TENANT', null]);
  await edit.waitFor({ state: 'hidden' });
  await customer.reload();
  await visible(customerCard(description), 'Chờ chủ trọ xác nhận chi phí');
  await screenshot(customer, '07-cho-xac-nhan-chi-phi');

  // Quản lý giữ hộp thoại cũ để thử xung đột thật khi chủ trọ xác nhận trước.
  await click(completed, 'Đổi bên chịu phí');
  await payer.selectOption('LANDLORD');
  await reason.fill(chargeReason);
  await goto('/maintenance');
  const ownerTicket = await openTicket(page, description, 'Hoàn thành');
  const confirmed = response(page, 'POST', `${chargePath}/confirm-charge`);
  await click(ownerTicket, 'Xác nhận tính vào khách');
  await page.getByRole('dialog', { name: 'Xác nhận phí sửa chữa', exact: true }).getByRole('button', { name: 'Xác nhận tính vào khách', exact: true }).click();
  const charged = await data(confirmed);
  assert.deepEqual([charged.chargeTo, charged.chargeConfirmed, charged.billed, Number(charged.repairCost)], ['TENANT', true, true, cost]);
  assert.ok(charged.chargeConfirmedAt);
  await visible(ownerTicket, 'Đã xác nhận');
  await visible(ownerTicket, 'Đã lên hóa đơn');
  assert.equal(await button(ownerTicket, 'Xác nhận tính vào khách').count(), 0);
  await screenshot(page, '08-chu-tro-xac-nhan-tinh-phi');

  const stale = response(manager, 'PUT', `${chargePath}/charge`);
  await click(edit, 'Lưu');
  const conflict = await stale;
  assert.equal(conflict.status(), 409);
  const { message } = await conflict.json();
  assert.ok(message, 'Có thông báo lỗi từ máy chủ');
  await visible(edit.getByRole('alert'), message);
  assert.equal(await reason.inputValue(), chargeReason);
  await screenshot(manager, '09-loi-xung-dot-giu-ly-do');

  await customer.reload();
  await visible(customerCard(description), `Khách chịu ${amount(cost)} đ, sẽ cộng vào hóa đơn tháng`);
  await screenshot(customer, '10-khach-thay-phi-da-xac-nhan');

  await click(ownerTicket, 'Thoát');
  await goto(`/billing/${fx.billingPeriodId}`);
  await click(page, 'Tính lại');
  const result = response(page, 'POST', `${periodPath}/calculate`);
  await click(dialog(page, 'Tính lại kỳ'), 'Tính lại');
  const calculated = await data(result);
  const listed = calculated.fees.find((f) => f.contractId === fx.contract.contractId);
  assert.ok(listed, 'Tính lại giữ bảng tính của hợp đồng');
  const fee = await api('GET', `/api/billing/fees/${listed.calculatedFeeId}`); // kết quả calculate không kèm dòng chi tiết
  const lineName = `Sửa chữa: ${description}`;
  const expectedTotal = Number(baselineFee.totalCalculatedAmount) + cost;
  const repairLines = fee.items.filter((line) => line.itemName.startsWith('Sửa chữa: '));
  assert.deepEqual(repairLines.map((line) => [line.itemName, Number(line.subtotal)]), [[lineName, cost]]);
  assert.equal(Number(fee.totalCalculatedAmount), expectedTotal);
  await page.getByRole('row').filter({ has: page.getByRole('cell', { name: fx.room.roomCode, exact: true }) }).click();
  const feeDialog = dialog(page, `Phòng ${fee.roomCode} · ${fee.tenantName}`);
  const feeLine = feeDialog.getByRole('row').filter({ has: page.getByRole('cell', { name: lineName, exact: true }) });
  await feeLine.getByRole('cell', { name: amount(cost), exact: true }).waitFor(); // cột Nguồn mới làm đổi chỉ số cột nên tìm ô theo nội dung
  await feeLine.getByText('Sửa chữa', { exact: true }).waitFor();
  await screenshot(page, '10b-tinh-lai-ky-thang');
  await click(feeDialog.locator('.dlg-head'), 'Đóng');
  await api('POST', `${periodPath}/approve?force=true`);
  await api('POST', '/api/invoices/batch', { billingPeriodId: fx.billingPeriodId });
  const invoice = (await api('GET', `/api/invoices?propertyId=1&monthYear=${fx.month}`)).find((i) => i.roomCode === fx.room.roomCode);
  assert.ok(invoice, 'Đã phát hành hóa đơn cho phòng');
  assert.equal(Number(invoice.totalAmount), expectedTotal);

  const openInvoice = async (p, subtotal) => {
    const detail = dialog(p, `Hóa đơn ${invoice.invoiceCode}`);
    const line = detail.getByRole('row').filter({ hasText: lineName });
    await line.waitFor();
    assert.equal(await line.count(), 1);
    assert.equal((await line.getByRole('cell').last().innerText()).trim(), subtotal);
    return detail;
  };
  await goto(`/invoices?q=${encodeURIComponent(invoice.invoiceCode)}`);
  await page.getByRole('row').filter({ hasText: invoice.invoiceCode }).click();
  const staffInvoice = await openInvoice(page, amount(cost));
  await screenshot(page, '11-bang-ke-nhan-vien');
  await page.keyboard.press('Escape');
  await staffInvoice.waitFor({ state: 'hidden' });

  await customer.goto(tenantInvoices);
  const invoiceCard = customer.locator('.inv-row').filter({ hasText: invoice.invoiceCode });
  await click(invoiceCard, 'Xem chi tiết các khoản');
  const customerInvoice = await openInvoice(customer, `${amount(cost)} ₫`);
  await visible(customerInvoice.getByRole('row').filter({ hasText: 'Tổng hóa đơn' }), `${amount(expectedTotal)} ₫`);
  await screenshot(customer, '12-bang-ke-khach');
  await click(customerInvoice.locator('.dlg-foot'), 'Đóng');

  // Tạo tài khoản mẫu nếu khu trọ tạm chưa có tài khoản mặc định để dựng giao dịch chờ.
  const bankPath = '/api/properties/1/bank-accounts';
  const banks = await api('GET', bankPath);
  if (!banks.some((b) => b.isDefault)) {
    const bank = banks[0] ?? await api('POST', bankPath, { bankName: 'MB Bank', accountNumber: `9900${tag}`, accountHolder: 'TAI KHOAN E2E' });
    if (!bank.isDefault) await api('PUT', `/api/bank-accounts/${bank.bankAccountId}/default`);
  }
  const qrResponse = response(customer, 'POST', '/api/me/payments/qr');
  await click(invoiceCard, `Trả ${amount(expectedTotal)} ₫ bằng QR`);
  await click(dialog(customer, 'Tạo mã QR thanh toán'), 'Tạo mã QR thanh toán');
  const { payment } = await data(qrResponse);
  assert.deepEqual([payment.status, Number(payment.amountPaid)], ['PENDING', expectedTotal]);
  const qr = dialog(customer, 'Quét mã để trả tiền');
  await qr.waitFor();
  await screenshot(customer, '13-khach-tao-thanh-toan', [qr.locator('.qr-box'), qr.locator('dl')]);
  const [paymentYear, paymentMonth] = payment.paymentDate.split('-').map(Number);
  const reportPath = `/api/reports/revenue?propertyId=1&year=${paymentYear}`;
  const monthRow = (report) => report.months.find((m) => m.month === paymentMonth);
  const revenueBefore = Number(monthRow(await api('GET', reportPath)).revenue);

  // Xác nhận bằng API: màn #/payments có lỗi đua tải lại đã biết (ngoài phạm vi sửa chữa) làm nút Xác nhận bị gỡ khỏi DOM.
  const receipt = await api('POST', `/api/payments/${payment.transactionId}/confirm`, { amountReceived: expectedTotal });
  assert.equal(receipt.confirmed, true);
  assert.equal(receipt.payment.status, 'SUCCESS');
  const invoiceAfter = await api('GET', `/api/invoices/${invoice.invoiceId}`);
  assert.deepEqual([invoiceAfter.paymentStatus, Number(invoiceAfter.paidAmount), Number(invoiceAfter.remainingAmount)], ['PAID', expectedTotal, 0]);
  await customer.reload();
  await visible(invoiceCard, 'Đã trả');
  await screenshot(customer, '15-khach-thay-da-tra');

  const month = monthRow(await api('GET', reportPath));
  assert.equal(Math.round(Number(month.revenue) * 100) - Math.round(revenueBefore * 100), Math.round(expectedTotal * 100));
  const mm = String(paymentMonth).padStart(2, '0');
  const lastDay = new Date(paymentYear, paymentMonth, 0).getDate();
  await page.goto(`${base}/#/reports?from=${paymentYear}-${mm}-01&to=${paymentYear}-${mm}-${lastDay}&by=month`);
  const revenueCard = page.locator('.figure').filter({ hasText: 'Doanh thu' }).first();
  await revenueCard.getByText(amount(Math.round(Number(month.revenue))), { exact: false }).waitFor();
  await screenshot(page, '16-doanh-thu-thang');
  log('Khoản sửa chữa 200.000 đồng vào đúng một dòng trên hai bảng kê, đã thu đủ và khớp doanh thu tháng');

  await customer.goto(support);
  const rejected = await submitRepair(rejectedDescription, false, '17-khach-gui-yeu-cau-tu-choi');
  await goto('/maintenance');
  const rejectTicket = await openTicket(page, rejectedDescription, 'Mới gửi');
  await click(rejectTicket, 'Từ chối');
  const reject = dialog(page, 'Từ chối yêu cầu sửa chữa');
  const rejectedNote = reject.getByLabel('Lý do từ chối', { exact: true });
  await rejectedNote.fill('ngắn');
  await click(reject, 'Từ chối yêu cầu');
  await visible(reject.getByRole('alert'), 'Lý do từ chối phải từ 10 đến 255 ký tự');
  await screenshot(page, '18-bat-buoc-ly-do-tu-choi');
  await rejectedNote.fill(rejectReason);
  const rejection = response(page, 'POST', `/api/maintenance/${rejected.requestId}/reject`);
  await click(reject, 'Từ chối yêu cầu');
  const rejectedTicket = await data(rejection);
  assert.deepEqual([rejectedTicket.status, rejectedTicket.rejectReason, rejectedTicket.billed], ['REJECTED', rejectReason, false]);
  await reject.waitFor({ state: 'hidden' });
  const rejectedDetail = await openTicket(page, rejectedDescription, 'Từ chối');
  await visible(rejectedDetail, rejectReason);
  assert.equal(await button(rejectedDetail, 'Đổi bên chịu phí').count(), 0);
  await screenshot(page, '19-nhan-vien-thay-ly-do-tu-choi');
  await customer.reload();
  await visible(customerCard(rejectedDescription), 'Từ chối');
  await visible(customerCard(rejectedDescription), `Lý do từ chối: ${rejectReason}`);
  await screenshot(customer, '20-khach-thay-ly-do-tu-choi');
  log('Yêu cầu bị từ chối hiện đúng trạng thái và lý do ở cả hai giao diện');
} finally {
  await s.browser.close();
}
