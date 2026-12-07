// Chỉ chạy trên app dùng MBH_P123_TMP. BASE_URL=http://127.0.0.1:18084 node audit/e2e/invoice-statement.mjs
import { mkdir } from 'node:fs/promises';
import { assert, base, fixtureInvoice, log, openAs, start, tag, tenantToken } from './lib.mjs';

const session = await start();
const { page, api, goto } = session;
const artifacts = `audit/e2e/artifacts/invoice-statement-${tag}`;
const total = 2590000;
const words = 'Hai triệu năm trăm chín mươi nghìn đồng';
const amount = (value) => new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 }).format(value);

async function checkStatement(view, statement, withCurrency = true) {
  await view.getByText(statement.rentPeriod, { exact: true }).waitFor();
  await view.getByText(statement.utilityPeriod, { exact: true }).waitFor();
  const table = view.getByRole('table', { name: `Bảng kê hóa đơn ${statement.invoiceCode}` });
  for (const [name, indices, use] of [['Điện', '100 → 150', '50 kWh'], ['Nước', '10 → 15', '5 m³']]) {
    const line = statement.lines.find((item) => item.itemName === name);
    assert.ok(line && line.unitPrice > 0, `Đơn giá ${name} của kỳ tính tiền`);
    const row = table.getByRole('row').filter({ has: table.page().getByText(name, { exact: true }) });
    await row.getByText(`Chỉ số ${indices}`, { exact: true }).waitFor();
    await row.getByText(`${use} × ${amount(line.unitPrice)} ₫`, { exact: true }).waitFor();
  }
  const totalRow = table.getByRole('row').filter({ hasText: 'Tổng hóa đơn' });
  assert.equal(await totalRow.getByRole('cell').last().innerText(), amount(total) + (withCurrency ? ' ₫' : ''));
  await view.getByText(words, { exact: false }).waitFor();
  await view.getByText(statement.receivingAccount.accountNumber, { exact: true }).waitFor();
}

async function checkPrint(owner, dialog, label) {
  const [print] = await Promise.all([
    owner.waitForEvent('popup'),
    dialog.getByRole('button', { name: 'In phiếu thu', exact: true }).click(),
  ]);
  try {
    await print.getByRole('heading', { name: 'PHIẾU THU TIỀN PHÒNG', exact: true }).waitFor();
    assert.match(print.url(), /^blob:/);
    const table = print.getByRole('table', { name: 'Bảng kê tiền phòng' });
    for (const [name, oldValue, newValue, quantity] of [['Điện', '100', '150', '50 kWh'], ['Nước', '10', '15', '5 m³']]) {
      const row = table.getByRole('row').filter({ has: print.getByRole('cell', { name, exact: true }) });
      assert.deepEqual((await row.getByRole('cell').allTextContents()).slice(3, 6), [oldValue, newValue, quantity]);
    }
    assert.equal(await table.locator('tbody tr').count(), 15);
    await print.getByText(words, { exact: false }).waitFor();
    await print.getByText('Phiếu thu/bảng kê, không phải hóa đơn điện tử', { exact: true }).waitFor();
    const signatures = print.locator('.signatures');
    for (const role of ['Người thuê', 'Bên cho thuê']) {
      const space = signatures.locator('p').filter({ hasText: role });
      await space.getByText('(ký, ghi rõ họ tên)', { exact: false }).waitFor();
      assert.ok((await space.boundingBox()).height >= 100, `Đủ khoảng ký cho ${role}`);
    }
    assert.match(await print.content(), /@page\s*\{\s*size: A4 portrait; margin: 15mm;/);
    const pdf = await print.pdf({ preferCSSPageSize: true, displayHeaderFooter: false });
    // 15 dòng là tình huống cực đoan (10 khoản một lần thêm vào): tối đa 2 trang, khối ký nằm trọn ở trang cuối (break-inside: avoid)
    assert.ok((pdf.toString('latin1').match(/\/Type\s*\/Page\b/g) ?? []).length <= 2, 'Phiếu 15 dòng không quá 2 trang A4');
    await print.setViewportSize({ width: 794, height: 1123 });
    await print.emulateMedia({ media: 'print' });
    await print.screenshot({ path: `${artifacts}/${label}.png`, fullPage: true });
  } finally {
    await print.close();
  }
}

try {
  await mkdir(artifacts, { recursive: true });
  const fixture = await fixtureInvoice(api, { rent: 2000000, label: 'PT', draftOnly: true });
  const periodPath = `/api/billing/periods/${fixture.billingPeriodId}`;
  const calculated = await api('GET', periodPath);
  const listFee = calculated.fees.find((fee) => fee.contractId === fixture.contract.contractId);
  assert.ok(listFee, 'Có bảng tính cho hợp đồng của fixture');
  const feePath = `/api/billing/fees/${listFee.calculatedFeeId}`;
  let fee = await api('GET', feePath);
  assert.ok(fee.items.some((item) => item.itemName === 'Điện' && Number(item.quantity) === 50));
  assert.ok(fee.items.some((item) => item.itemName === 'Nước' && Number(item.quantity) === 5));
  assert.ok(fee.items.length < 15, 'Còn chỗ cho các dòng kiểm tra bố cục A4');
  while (fee.items.length < 14) {
    const unitPrice = Number(fee.totalCalculatedAmount) === total - 1000 ? 2000 : 1000;
    fee = await api('POST', `${feePath}/items`, { itemName: `Khoản kiểm thử ${fee.items.length}`, quantity: 1, unitPrice });
  }
  const delta = (total * 100 - Math.round(Number(fee.totalCalculatedAmount) * 100)) / 100;
  assert.notEqual(delta, 0, 'Có chênh lệch để tạo dòng kiểm tra cuối');
  await api('POST', `${feePath}/items`, { itemName: 'Điều chỉnh mẫu kiểm thử', quantity: 1, unitPrice: delta });
  await api('POST', `${periodPath}/approve?force=true`);
  await api('POST', '/api/invoices/batch', { billingPeriodId: fixture.billingPeriodId });
  const issued = (await api('GET', `/api/invoices?propertyId=1&monthYear=${fixture.month}`))
    .find((invoice) => invoice.roomCode === fixture.room.roomCode);
  assert.ok(issued, 'Đã phát hành hóa đơn của fixture');
  assert.equal(Number(issued.totalAmount), total);

  const bankPath = '/api/properties/1/bank-accounts';
  const banks = await api('GET', bankPath);
  if (!banks.some((bank) => bank.isActive && bank.isDefault)) {
    const bank = banks.find((candidate) => candidate.isActive) ?? await api('POST', bankPath,
      { bankName: 'MB Bank', accountNumber: `9900${tag}`, accountHolder: 'TAI KHOAN E2E' });
    if (!bank.isDefault) await api('PUT', `/api/bank-accounts/${bank.bankAccountId}/default`);
  }
  const invoicePath = `/api/invoices/${issued.invoiceId}`;
  const statement = await api('GET', `${invoicePath}/statement`);
  const [year, month] = fixture.month.split('-');
  assert.deepEqual([statement.rentPeriod, statement.utilityPeriod],
    [`Tiền phòng tháng ${month}/${year}`, `Điện nước tháng ${month}/${year}`]);
  const meterRows = statement.lines.filter((line) => line.unit);
  assert.deepEqual(meterRows.map((line) => [line.oldReading, line.newReading, Number(line.quantity)]),
    [[100, 150, 50], [10, 15, 5]]);
  assert.equal(statement.totalInWords, words);
  assert.equal(Number(statement.totalAmount), total);
  assert.ok(statement.receivingAccount?.accountNumber);

  const title = `Hóa đơn ${issued.invoiceCode}`;
  await goto(`/invoices?q=${encodeURIComponent(issued.invoiceCode)}`);
  await page.getByRole('row').filter({ hasText: issued.invoiceCode }).click();
  const staffDialog = page.getByRole('dialog', { name: title, exact: true });
  await checkStatement(staffDialog, statement, false);
  await checkPrint(page, staffDialog, '01-ban-in-nhan-vien');

  const { page: tenant } = await openAs(session, await tenantToken(session, fixture.tenant.tenantId), { width: 420, height: 900 });
  const tenantStatementPath = `/api/me/invoices/${issued.invoiceId}/statement`;
  await tenant.goto(`${base}/#/me/invoices`);
  const openDetail = tenant.locator('.inv-row').filter({ hasText: issued.invoiceCode })
    .getByRole('button', { name: 'Xem chi tiết các khoản', exact: true });
  await tenant.route(`**${tenantStatementPath}`, (route) => route.fulfill({
    status: 503, json: { message: 'Thử nghiệm lỗi tải phiếu thu' },
  }), { times: 1 });
  await openDetail.click();
  await tenant.getByText('Không tải được phiếu thu.', { exact: false }).waitFor();
  assert.equal(await tenant.getByRole('dialog', { name: title, exact: true }).count(), 0);
  await openDetail.click();
  const tenantDialog = tenant.getByRole('dialog', { name: title, exact: true });
  await checkStatement(tenantDialog, statement);
  await checkPrint(tenant, tenantDialog, '02-ban-in-nguoi-thue');

  const { shareLink } = await api('POST', `${invoicePath}/share-link`);
  const publicPage = await session.browser.newPage();
  const shared = await publicPage.request.get(`${base}${shareLink}`);
  assert.ok(shared.ok(), 'Mở liên kết chia sẻ không cần JWT');
  const data = await shared.json();
  for (const field of ['landlord', 'tenantPhone', 'tenantName', 'contractCode', 'roomCode']) {
    assert.equal(data.statement[field] ?? null, null, `Ẩn thông tin ${field} khi chia sẻ`);
  }
  assert.doesNotMatch(JSON.stringify(data), /identityNumber|cccd/i);
  await publicPage.goto(`${base}/#/share/${shareLink.split('/').at(-1)}`);
  await checkStatement(publicPage, statement);
  log(`Đối chiếu phiếu thu ở ba màn hình và hai bản in A4. Ảnh tại ${artifacts}`);
} finally {
  await session.browser.close();
}
