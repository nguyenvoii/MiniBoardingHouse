// Chỉ chạy trên MBH_P123_TMP. BASE_URL=http://127.0.0.1:18084 node audit/e2e/signed-paper.mjs
import { mkdir } from 'node:fs/promises';
import { assert, base, fixtureInvoice, log, start, tag, tenantToken } from './lib.mjs';

const session = await start();
const { page, api, goto } = session;
const artifacts = `audit/e2e/artifacts/signed-paper-${tag}`;
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGOQdDAEAAEAAIuSjMo4AAAAAElFTkSuQmCC', 'base64');
const image = (name) => ({ name, mimeType: 'image/png', buffer: png });
const dialog = (name) => page.getByRole('dialog', { name, exact: true });
const click = (scope, name) => scope.getByRole('button', { name, exact: true }).click();
const shot = (name) => page.screenshot({ path: `${artifacts}/${name}.png`, fullPage: true });
const response = (path, method = 'POST') => page.waitForResponse((r) =>
  new URL(r.url()).pathname === path && r.request().method() === method);

async function signPaper(scope, label, path, filename, expectedStatus, printPath) {
  const signing = dialog(label);
  await click(scope, label);
  await signing.getByRole('tab', { name: 'Ký giấy', selected: true }).waitFor();
  await signing.getByRole('button', { name: 'Xác nhận bản ký giấy', exact: true }).waitFor();
  assert.ok(await signing.getByRole('button', { name: 'Xác nhận bản ký giấy', exact: true }).isDisabled());
  if (printPath) {
    const [pdf, popup] = await Promise.all([
      response(printPath, 'GET'), page.waitForEvent('popup'), click(signing, 'In hợp đồng'),
    ]);
    assert.equal(pdf.status(), 200);
    assert.match(pdf.headers()['content-type'], /^application\/pdf/);
    await pdf.finished();
    await popup.close();
  }
  await signing.locator('input[type=file]').setInputFiles(image(filename));
  const preview = signing.getByRole('img', { name: 'Xem trước ảnh bản ký', exact: true });
  await preview.waitFor();
  await preview.evaluate((img) => img.decode());
  await shot(expectedStatus === 'ACTIVE' ? '02-chu-tro-ky-giay' : '01-khach-ky-giay');
  const [saved] = await Promise.all([response(path), click(signing, 'Xác nhận bản ký giấy')]);
  assert.equal(saved.status(), 200);
  assert.equal((await saved.json()).data.status, expectedStatus);
  await signing.waitFor({ state: 'hidden' });
}

try {
  await mkdir(artifacts, { recursive: true });
  const property = await api('GET', '/api/chi/properties/default');
  await api('PUT', `/api/chi/properties/${property.propertyId}`, {
    propertyName: property.propertyName, address: property.address, totalFloors: property.totalFloors,
    supportPhone: property.supportPhone, landlordName: 'Nguyễn Văn Chủ', landlordAddress: '12 Nguyễn Trãi',
    landlordIdentityNumber: '079123456789', landlordPhone: '0901000111', houseRules: 'Giữ yên tĩnh sau 22h.',
  });
  const tpl = await api('POST', '/api/chi/contract-templates', {
    templateName: `Mẫu hợp đồng ký giấy ${tag}`, termsContent: 'Bên thuê sử dụng phòng đúng mục đích.', isDefault: false,
  });
  const room = await api('POST', '/api/chi/rooms', {
    propertyId: property.propertyId, floorId: 1, roomCode: `E2E-GIAY-${tag}`, areaSqm: 20, maxOccupants: 2,
    baseRentPrice: 3000000, depositAmount: 3000000, initialElectricMeter: 100, initialWaterMeter: 10,
  });
  await api('POST', `/api/chi/furnishings/apply-standard/${room.roomId}`);
  const tenant = await api('POST', '/api/chi/tenants', {
    fullName: `E2E Khách ký giấy ${tag}`, phoneNumber: `08${tag}27`, identityNumber: `9${tag}9047`, dob: '1995-01-01',
  });
  await goto('/contracts');
  await click(page, 'Lập hợp đồng');
  const draft = dialog('Lập hợp đồng thuê');
  await draft.getByRole('searchbox', { name: 'Tìm phòng' }).fill(room.roomCode);
  await draft.getByRole('option', { name: new RegExp(room.roomCode) }).click();
  await draft.getByRole('searchbox', { name: 'Tìm người thuê' }).fill(tenant.phoneNumber);
  await draft.getByRole('option', { name: new RegExp(tenant.phoneNumber) }).click();
  const end = new Date();
  end.setFullYear(end.getFullYear() + 1);
  await draft.getByLabel('Ngày kết thúc', { exact: true }).fill(end.toISOString().slice(0, 10));
  await draft.getByLabel('Mẫu hợp đồng', { exact: true }).selectOption(String(tpl.templateId));
  await draft.getByLabel('Phương thức thanh toán', { exact: true }).selectOption('BOTH');
  const [creation] = await Promise.all([response('/api/contracts'), click(draft, 'Lập hợp đồng')]);
  assert.ok(creation.ok());
  const contract = (await creation.json()).data;
  assert.equal(contract.status, 'DRAFT');
  const detail = dialog(`Hợp đồng ${contract.contractCode}`);
  const contractPath = `/api/contracts/${contract.contractId}`;
  await click(detail, 'Sửa điều khoản');
  const terms = dialog('Sửa điều khoản hợp đồng');
  await terms.getByLabel('Điều khoản điện', { exact: true }).fill('3.500 đồng/kWh theo công tơ');
  await terms.getByLabel('Điều khoản nước', { exact: true }).fill('15.000 đồng/m³ theo công tơ');
  const [updated] = await Promise.all([response(`${contractPath}/utility-terms`, 'PUT'), click(terms, 'Lưu')]);
  assert.ok(updated.ok());
  await terms.waitFor({ state: 'hidden' });
  await detail.getByText('3.500 đồng/kWh theo công tơ', { exact: true }).waitFor();
  await click(detail, 'Gửi khách');
  const [submitted] = await Promise.all([response(`${contractPath}/submit`), click(dialog('Gửi hợp đồng cho khách'), 'Gửi hợp đồng')]);
  assert.equal((await submitted.json()).data.contract.status, 'PENDING_TENANT_SIGN');
  await click(dialog('Đã cấp tài khoản cho khách'), 'Xong');

  await signPaper(detail, 'Ký tại quầy', `${contractPath}/sign-in-person`, 'hop-dong-khach.png',
    'PENDING_LANDLORD_SIGN', `${contractPath}/pdf`);
  assert.equal((await api('GET', `/api/chi/rooms/${room.roomId}`)).status, 'VACANT');
  await signPaper(detail, 'Chủ trọ ký', `${contractPath}/landlord-sign`, 'hop-dong-chu-tro.png', 'ACTIVE');
  const versions = await api('GET', `${contractPath}/versions`);
  assert.deepEqual(versions.map((v) => [v.versionNo, v.signatures.map((s) => [s.party, s.method])]),
    [[1, [['TENANT', 'PAPER'], ['LANDLORD', 'PAPER']]]]);
  assert.equal((await api('GET', `/api/chi/rooms/${room.roomId}`)).status, 'RENTED');
  await detail.getByText('Đã có bản ký tay', { exact: true }).first().waitFor();
  await click(detail, 'Xem bản ký giấy của bên cho thuê');
  const contractImage = dialog('Bản ký giấy · Bên cho thuê');
  await contractImage.getByRole('img').waitFor();
  await click(contractImage, 'Đóng ảnh');
  await contractImage.waitFor({ state: 'hidden' });
  await shot('03-hop-dong-da-ky');

  const fixture = await fixtureInvoice(api, { label: 'GIAYPT' });
  const { invoice } = fixture;
  const invoicePath = `/api/invoices/${invoice.invoiceId}`;
  const scanPath = `${invoicePath}/scans`;
  await page.evaluate(() => document.querySelectorAll('dialog[open]').forEach((d) => d.close()));
  await goto(`/invoices?q=${encodeURIComponent(invoice.invoiceCode)}`); await page.waitForTimeout(800);
  await page.getByRole('row').filter({ hasText: invoice.invoiceCode }).click();
  const receipt = dialog(`Hóa đơn ${invoice.invoiceCode}`);
  const upload = dialog('Tải ảnh bản ký');
  await receipt.getByText('Chưa có bản ký tay', { exact: true }).waitFor();
  await click(receipt, 'Tải ảnh bản ký');
  await upload.locator('input[type=file]').setInputFiles(image('phieu-thu-da-ky.png'));
  await upload.getByRole('img', { name: 'Xem trước ảnh bản ký', exact: true }).evaluate((img) => img.decode());
  const [uploaded] = await Promise.all([response(scanPath), click(upload, 'Tải lên')]);
  assert.equal(uploaded.status(), 201);
  const scan = await uploaded.json();
  await receipt.getByText('Đã có bản ký tay (1 ảnh)', { exact: true }).waitFor();
  await receipt.getByText(scan.originalName, { exact: true }).waitFor();
  assert.equal((await api('GET', `${invoicePath}/statement`)).signedScanCount, 1);
  await shot('04-phieu-thu-da-ky');

  const customer = await tenantToken(session, fixture.tenant.tenantId);
  const { data: customerStatement } = await (await session.raw('GET', `/api/me/invoices/${invoice.invoiceId}/statement`, undefined, customer)).json();
  assert.equal(customerStatement.hasSignedScan, true);
  assert.equal('signedScanCount' in customerStatement, false);
  assert.equal(await session.status(customer, 'GET', scan.fileUrl), 403);
  assert.equal((await page.request.get(`${base}${scan.fileUrl}`)).status(), 401);
  await click(receipt, `Xem ảnh ${scan.originalName}`);
  const photo = dialog(scan.originalName);
  await photo.getByRole('img').evaluate((img) => img.decode());
  await click(photo, 'Đóng ảnh');
  await photo.waitFor({ state: 'hidden' });

  await click(receipt, 'Tải ảnh bản ký');
  await upload.locator('input[type=file]').setInputFiles({
    name: 'khong-phai-anh.txt', mimeType: 'text/plain', buffer: Buffer.from('Dữ liệu kiểm thử không phải ảnh.'),
  });
  const [rejected] = await Promise.all([response(scanPath), click(upload, 'Tải lên')]);
  assert.equal(rejected.status(), 400);
  const { message } = await rejected.json();
  assert.equal(message, 'Chỉ nhận ảnh PNG hoặc JPEG');
  await upload.getByText(message, { exact: true }).waitFor();
  await shot('05-loi-dinh-dang');
  await click(upload, 'Hủy');
  await upload.waitFor({ state: 'hidden' });

  await click(receipt, `Xóa ảnh ${scan.originalName}`);
  const confirm = dialog('Xóa ảnh bản ký');
  await confirm.getByText(`Xóa ảnh “${scan.originalName}” khỏi phiếu thu ${invoice.invoiceCode}`, { exact: false }).waitFor();
  await confirm.getByLabel(`Gõ lại ${invoice.invoiceCode} để xác nhận`, { exact: true }).fill(invoice.invoiceCode);
  await shot('06-xac-nhan-xoa');
  const [deleted] = await Promise.all([response(`${scanPath}/${scan.scanId}`, 'DELETE'), click(confirm, 'Xóa ảnh')]);
  assert.equal(deleted.status(), 204);
  await receipt.getByText('Chưa có bản ký tay', { exact: true }).waitFor();
  assert.deepEqual(await api('GET', scanPath), []);
  assert.equal(await session.status(await session.token(), 'GET', scan.fileUrl), 404);
  log(`Hợp đồng ký giấy hai bên và bản ký phiếu thu. Ảnh tại ${artifacts}`);
} finally {
  await session.browser.close();
}
