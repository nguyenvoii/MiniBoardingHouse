// Kiểm thật qua API (SQL Server, không mock) vòng đời hợp đồng 2 bên: DRAFT -> gửi khách -> ký -> chủ trọ ký -> ACTIVE,
// yêu cầu sửa -> phiên bản 2, hủy, khách không thấy hợp đồng nháp, gia hạn không lách được chữ ký chủ trọ.
// BASE_URL=http://127.0.0.1:18084 node contract-workflow-api.mjs   (app bật bảo mật + demo accounts, DB tạm)
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
const sql = (q) => execFileSync('sqlcmd', ['-S', 'localhost', '-E', '-C', '-d', process.env.TMP_DB ?? 'MBH_P123_TMP', '-h', '-1', '-W', '-Q', `SET NOCOUNT ON; ${q}`], { encoding: 'utf8' }).trim();

const base = process.env.BASE_URL ?? 'http://127.0.0.1:18084';
const tag = String(Date.now()).slice(-6);
const log = (...a) => console.log('•', ...a);
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');

async function call(method, url, { token, json, form } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  let body;
  if (json !== undefined) { headers['Content-Type'] = 'application/json'; body = JSON.stringify(json); }
  if (form) body = form;
  const res = await fetch(`${base}${url}`, { method, headers, body });
  const data = await res.json().catch(() => ({}));
  return { status: res.status, body: data, data: data.data ?? data };
}
const ok = async (method, url, opts) => { const r = await call(method, url, opts); assert.ok(r.status < 300, `${method} ${url} -> ${r.status} ${JSON.stringify(r.body).slice(0, 300)}`); return r.data; };
const image = (field = 'image', extra = {}) => { const f = new FormData(); f.append(field, new Blob([PNG], { type: 'image/png' }), 'sig.png'); for (const [k, v] of Object.entries(extra)) f.append(k, String(v)); return f; };

const admin = (await ok('POST', '/api/auth/login', { json: { identifier: 'admin@minihouse.local', password: 'Admin@123' } })).accessToken;
const A = { token: admin };
// Điều kiện đủ nội dung bắt buộc (Task 7): thông tin bên cho thuê + nội quy ở khu trọ, mẫu hợp đồng, thiết bị, phương thức thanh toán, điều khoản điện nước
const prop = await ok('GET', '/api/chi/properties/default', A);
const LANDLORD = { landlordName: 'Nguyễn Văn Chủ', landlordAddress: '12 Nguyễn Trãi, Quận 1', landlordIdentityNumber: '079123456789', landlordPhone: '0901000111', houseRules: 'Giữ yên tĩnh sau 22h. Không nuôi thú cưng.' };
const templates = await ok('GET', '/api/chi/contract-templates', A);
const TEMPLATE_ID = templates[0].templateId;
const day = (n) => { const d = new Date(); d.setDate(d.getDate() + n); return d.toISOString().slice(0, 10); };
const newRoom = async (label, { furnish = true } = {}) => {
  const r = await ok('POST', '/api/chi/rooms', { ...A, json: { propertyId: 1, floorId: 1, roomCode: `WF-${label}-${tag}`, areaSqm: 20, maxOccupants: 2, baseRentPrice: 3000000, depositAmount: 3000000, initialElectricMeter: 100, initialWaterMeter: 10 } });
  if (furnish) await ok('POST', `/api/chi/furnishings/apply-standard/${r.roomId}`, A);
  return r;
};
let ph = 0;
const newTenant = (label) => { ph++; const p = `09${tag}${String(10 + ph)}`; return ok('POST', '/api/chi/tenants', { ...A, json: { fullName: `WF Khách ${label} ${tag}`, phoneNumber: p, identityNumber: `0${tag}${p.slice(-4)}`, dob: '1995-01-01' } }); };
const newContract = async (room, tenant, { complete = true } = {}) => {
  const c = await ok('POST', '/api/contracts', { ...A, json: { roomId: room.roomId, tenantId: tenant.tenantId, startDate: day(0), endDate: day(365), monthlyRentPrice: 3000000, depositAmount: 3000000, paymentCycleMonths: 1, paymentDueDay: 5, lateFeePerDay: 10000, ...(complete ? { templateId: TEMPLATE_ID, paymentMethod: 'BOTH' } : {}) } });
  if (complete) await ok('PUT', `/api/contracts/${c.contractId}/utility-terms`, { ...A, json: { electricTerms: '3.500 đồng/kWh theo công tơ riêng', waterTerms: '15.000 đồng/m3 theo công tơ riêng' } });
  return c;
};
const setLandlord = (on) => ok('PUT', '/api/chi/properties/1', { ...A, json: { propertyName: prop.propertyName, address: prop.address, totalFloors: prop.totalFloors, supportPhone: prop.supportPhone, ...(on ? LANDLORD : { landlordName: '', landlordAddress: '', landlordIdentityNumber: '', landlordPhone: '', houseRules: '' }) } });
await setLandlord(true);
const roomStatus = async (roomId) => (await ok('GET', `/api/chi/rooms/${roomId}`, A)).status;

// ---------- A. Tại quầy: nháp -> gửi -> khách ký tại quầy -> chủ trọ ký
const roomA = await newRoom('A'), tenA = await newTenant('A');
const cA = await newContract(roomA, tenA);
assert.equal(cA.status, 'DRAFT', 'hợp đồng mới tạo là DRAFT');
assert.notEqual(await roomStatus(roomA.roomId), 'RENTED', 'phòng chưa RENTED khi hợp đồng còn nháp');
const dup = await call('POST', '/api/contracts', { ...A, json: { roomId: roomA.roomId, tenantId: (await newTenant('A2')).tenantId, startDate: day(0), endDate: day(365), monthlyRentPrice: 3000000, depositAmount: 3000000, paymentCycleMonths: 1, paymentDueDay: 5 } });
assert.equal(dup.status, 409, 'phòng đã có hợp đồng nháp thì không lập thêm hợp đồng khác');
const subA = await ok('POST', `/api/contracts/${cA.contractId}/submit`, A);
assert.equal(subA.contract.status, 'PENDING_TENANT_SIGN'); assert.ok(subA.temporaryPassword, 'tạo tài khoản khách và trả mật khẩu tạm cho nhân viên');
const ext = await call('PUT', `/api/contracts/${cA.contractId}/extend`, { ...A, json: { newEndDate: day(500) } });
assert.equal(ext.status, 409, 'gia hạn không được kích hoạt hợp đồng chưa đủ chữ ký');
const ll0 = await call('POST', `/api/contracts/${cA.contractId}/landlord-sign`, { ...A, form: image() });
assert.equal(ll0.status, 409, 'chủ trọ không ký trước khi khách ký');
assert.equal((await ok('POST', `/api/contracts/${cA.contractId}/sign-in-person`, { ...A, form: image() })).status, 'PENDING_LANDLORD_SIGN');
assert.equal((await ok('POST', `/api/contracts/${cA.contractId}/landlord-sign`, { ...A, form: image() })).status, 'ACTIVE');
assert.equal(await roomStatus(roomA.roomId), 'RENTED', 'ACTIVE thì phòng RENTED');
assert.equal((await call('POST', `/api/contracts/${cA.contractId}/landlord-sign`, { ...A, form: image() })).status, 409, 'ký lần hai bị chặn');
const lock = await call('PUT', `/api/contracts/${cA.contractId}/pricing`, { ...A, json: { monthlyRentPrice: 3500000 } });
assert.equal(lock.status, 409, 'hợp đồng ACTIVE bị khóa sửa giá trực tiếp');
log('A. luồng tại quầy OK: DRAFT -> PENDING_TENANT_SIGN -> PENDING_LANDLORD_SIGN -> ACTIVE, phòng RENTED, gia hạn/ký lách bị chặn, khóa sửa giá');

// ---------- B. Từ xa: khách yêu cầu sửa -> phiên bản 2 -> khách ký bản 2 -> chủ trọ ký
const roomB = await newRoom('B'), tenB = await newTenant('B');
const cB = await newContract(roomB, tenB);
const subB = await ok('POST', `/api/contracts/${cB.contractId}/submit`, A);
const first = (await ok('POST', '/api/auth/login', { json: { identifier: tenB.phoneNumber, password: subB.temporaryPassword } })).accessToken;
const pw = `Qa#${tag}Wf9`;
const chg = await call('POST', '/api/auth/password', { token: first, json: { currentPassword: subB.temporaryPassword, newPassword: pw } });
assert.ok(chg.status < 300, `đổi mật khẩu tạm: ${chg.status}`);
const T = { token: (await ok('POST', '/api/auth/login', { json: { identifier: tenB.phoneNumber, password: pw } })).accessToken };
const mine = await ok('GET', '/api/me/contracts', T);
assert.ok(mine.some((c) => c.contractId === cB.contractId && c.status === 'PENDING_TENANT_SIGN'), 'khách thấy hợp đồng chờ ký của mình');
const cr0 = await call('POST', `/api/me/contracts/${cB.contractId}/change-request`, { ...T, json: { clauseText: '', reason: '' } });
assert.equal(cr0.status, 400, 'yêu cầu sửa phải có điều khoản và lý do');
assert.equal((await ok('POST', `/api/me/contracts/${cB.contractId}/change-request`, { ...T, json: { clauseText: 'Giá thuê 3.000.000 đồng', reason: 'Xin giảm còn 2.800.000 đồng/tháng' } })).status, 'CHANGE_REQUESTED');
assert.equal((await call('POST', `/api/me/contracts/${cB.contractId}/sign`, { ...T, form: image('file') })).status, 409, 'đang chờ chủ trọ sửa thì khách chưa ký được');
const rev = await ok('PUT', `/api/contracts/${cB.contractId}/revise`, { ...A, json: { monthlyRentPrice: 2800000, reason: 'Theo đề nghị của khách' } });
assert.equal(rev.status, 'PENDING_TENANT_SIGN');
const stale = await call('POST', `/api/me/contracts/${cB.contractId}/sign`, { ...T, form: image('file', { versionNo: 1 }) });
assert.equal(stale.status, 409, 'không ký được phiên bản cũ');
const signed = await ok('POST', `/api/me/contracts/${cB.contractId}/sign`, { ...T, form: image('file', { versionNo: 2 }) });
assert.equal(signed.status, 'PENDING_LANDLORD_SIGN');
assert.equal((await ok('POST', `/api/contracts/${cB.contractId}/landlord-sign`, { ...A, form: image() })).status, 'ACTIVE');
assert.equal(await roomStatus(roomB.roomId), 'RENTED');
log('B. luồng từ xa OK: yêu cầu sửa -> phiên bản 2 -> khách ký bản 2 (bản 1 bị chặn) -> chủ trọ ký -> ACTIVE');

// ---------- UC48. Gia hạn qua phụ lục, dùng chữ ký của phiên bản hợp đồng mới nhất
const contractPath = `/api/contracts/${cB.contractId}`;
const myContractPath = `/api/me/contracts/${cB.contractId}`;
const newEndDate = day(500);
assert.equal((await call('PUT', `${contractPath}/extend`, { ...A, json: { newEndDate: cB.endDate } })).status, 400);
const addendum = await ok('PUT', `${contractPath}/extend`, { ...A, json: { newEndDate } });
assert.equal(addendum.type, 'EXTENSION');
assert.equal(addendum.status, 'PENDING_TENANT_SIGN');
assert.equal(addendum.tenantSigned, false);
const path = `${contractPath}/addenda/${addendum.addendumNo}`;
assert.equal((await call('PUT', `${contractPath}/extend`, { ...A, json: { newEndDate } })).status, 409);
assert.equal((await call('POST', `${path}/landlord-sign`, { ...A, form: image() })).status, 409);
assert.equal((await call('GET', `/api/me/contracts/${cA.contractId}/addenda`, T)).status, 404);
assert.equal((await call('POST', `/api/me/contracts/${cA.contractId}/addenda/1/sign`, { ...T, form: image('file') })).status, 404);
assert.equal((await ok('GET', contractPath, A)).contract.endDate, cB.endDate);
const aTenant = await ok('POST', `${myContractPath}/addenda/${addendum.addendumNo}/sign`, { ...T, form: image('file') });
assert.equal(aTenant.status, 'PENDING_LANDLORD_SIGN');
assert.ok(aTenant.tenantSignedAt);
assert.equal((await ok('GET', contractPath, A)).contract.endDate, cB.endDate);
const aSigned = await ok('POST', `${path}/landlord-sign`, { ...A, form: image() });
assert.equal(aSigned.status, 'SIGNED');
assert.equal(aSigned.landlordSignedAt, aSigned.signedAt);
assert.equal((await ok('GET', contractPath, A)).contract.endDate, newEndDate);
assert.deepEqual(await ok('GET', `${myContractPath}/addenda`, T), [aSigned]);
assert.deepEqual(await ok('GET', `${contractPath}/addenda`, A), [aSigned]);
assert.equal((await call('POST', `${path}/landlord-sign`, { ...A, form: image() })).status, 409);
assert.equal(sql(`SELECT COUNT(*) FROM contract_signatures WHERE addendum_id=${addendum.addendumId} AND version_no=2`), '2');
log('UC48. gia hạn chỉ áp dụng sau hai chữ ký phụ lục, hai dòng chữ ký gắn với phiên bản 2');

// ---------- C. Khách không thấy hợp đồng nháp; D. hủy
const roomC = await newRoom('C');
const cC = await newContract(roomC, tenB);
assert.ok(!(await ok('GET', '/api/me/contracts', T)).some((c) => c.contractId === cC.contractId), 'hợp đồng nháp không hiện cho khách');
assert.equal((await call('GET', `/api/me/contracts/${cC.contractId}`, T)).status, 404, 'chi tiết hợp đồng nháp: 404 cho khách');
assert.equal((await call('GET', `/api/me/contracts/${cC.contractId}/addenda`, T)).status, 404, 'phụ lục hợp đồng nháp: 404 cho khách');
assert.equal((await call('POST', `/api/contracts/${cC.contractId}/cancel`, { ...A, json: { reason: 'ngắn' } })).status, 400, 'lý do hủy tối thiểu 10 ký tự');
assert.equal((await ok('POST', `/api/contracts/${cC.contractId}/cancel`, { ...A, json: { reason: 'Khách đổi ý trước khi ký' } })).status, 'CANCELLED');
assert.notEqual(await roomStatus(roomC.roomId), 'RENTED');
const again = await newContract(roomC, tenB, { complete: false });
assert.equal(again.status, 'DRAFT', 'hủy xong thì phòng lập được hợp đồng mới');
log('C/D. nháp ẩn với khách, hủy cần lý do, phòng được trả lại để lập hợp đồng mới');

// ---------- F. Kiểm đủ nội dung bắt buộc khi gửi khách + PDF có dấu
await setLandlord(false);
const roomF = await newRoom('F', { furnish: false }), tenF = await newTenant('F');
const cF = await newContract(roomF, tenF, { complete: false });
const rej = await call('POST', `/api/contracts/${cF.contractId}/submit`, A);
assert.equal(rej.status, 409, 'thiếu nội dung bắt buộc thì không gửi khách');
const msg = JSON.stringify(rej.body);
for (const must of ['Hợp đồng còn thiếu', 'bên cho thuê', 'Thiết bị', 'Nội quy']) assert.ok(msg.includes(must), `thông báo thiếu phải nêu "${must}": ${msg.slice(0, 400)}`);
await setLandlord(true);
await ok('POST', `/api/chi/furnishings/apply-standard/${roomF.roomId}`, A);
// Mẫu mặc định được dùng khi không chọn: chỉ còn thiếu phương thức thanh toán và điều khoản điện nước (sửa được bằng các API điều khoản)
const still = await call('POST', `/api/contracts/${cF.contractId}/submit`, A);
assert.equal(still.status, 409); assert.ok(!JSON.stringify(still.body).includes('mẫu hợp đồng'), 'không chọn mẫu thì dùng mẫu mặc định, không còn thiếu mục mẫu: ' + JSON.stringify(still.body).slice(0, 300));
assert.ok(JSON.stringify(still.body).includes('Phương thức thanh toán'), 'vẫn thiếu phương thức thanh toán');
await ok('PUT', `/api/contracts/${cF.contractId}/payment-terms`, { ...A, json: { paymentMethod: 'TRANSFER' } });
await ok('PUT', `/api/contracts/${cF.contractId}/utility-terms`, { ...A, json: { electricTerms: '3.500 đồng/kWh', waterTerms: '15.000 đồng/m3' } });
assert.equal((await ok('POST', `/api/contracts/${cF.contractId}/submit`, A)).contract.status, 'PENDING_TENANT_SIGN', 'bổ sung xong thì gửi được (không còn ngõ cụt)');
log('F. hợp đồng tạo không chọn mẫu: dùng mẫu mặc định, bổ sung phương thức thanh toán + điều khoản điện nước rồi gửi được');
const roomG = await newRoom('G'), tenG = await newTenant('G');
const cG = await newContract(roomG, tenG);
assert.equal((await ok('POST', `/api/contracts/${cG.contractId}/submit`, A)).contract.status, 'PENDING_TENANT_SIGN', 'đủ nội dung thì gửi được');
const pdfRes = await fetch(`${base}/api/contracts/${cG.contractId}/pdf`, { headers: { Authorization: `Bearer ${admin}` } });
assert.equal(pdfRes.status, 200); const pdf = Buffer.from(await pdfRes.arrayBuffer());
assert.equal(pdf.subarray(0, 4).toString(), '%PDF'); assert.ok(pdf.length > 5000, 'PDF có nội dung và font nhúng');
(await import('node:fs')).writeFileSync(process.env.PDF_OUT ?? 'contract-sample.pdf', pdf);
log('F. gửi bị chặn khi thiếu, gửi được khi đủ, PDF', pdf.length, 'byte');

// ---------- G. Mốc ngày (Task 8): nhận phòng không trước ngày bắt đầu, ngày nhận phòng và trả phòng thực tế ghi vào hợp đồng, ngày người ở nằm trong hợp đồng
const insp = (checkinDate) => call('POST', '/api/chi/checkin-inspections', { ...A, json: { roomId: roomA.roomId, tenantId: tenA.tenantId, contractId: cA.contractId, checkinDate, initialElectricMeter: 100, initialWaterMeter: 10, keyHandedCount: 2, furnishingsCondition: 'Phòng sạch', tenantConfirmed: true } });
const early = await insp(day(-5));
assert.equal(early.status, 400, 'nhận phòng trước ngày bắt đầu hợp đồng bị chặn: ' + JSON.stringify(early.body).slice(0, 200));
assert.equal(sql(`SELECT ISNULL(CONVERT(varchar(10), handover_date, 23), 'NULL') FROM rental_contracts WHERE contract_id=${cA.contractId}`), 'NULL', 'chưa ghi handover_date khi bị chặn');
const okInsp = await insp(day(0));
assert.ok(okInsp.status < 300, 'nhận phòng hợp lệ: ' + JSON.stringify(okInsp.body).slice(0, 200));
assert.equal(sql(`SELECT CONVERT(varchar(10), handover_date, 23) FROM rental_contracts WHERE contract_id=${cA.contractId}`), day(0), 'handover_date = ngày nhận phòng');
const resBody = (extra) => ({ fullName: `Người ở cùng ${tag}`, identityNumber: `07${tag}${String(Math.floor(Math.random() * 900) + 100)}`, relationship: 'Bạn', ...extra });
assert.equal((await call('POST', `/api/rooms/${roomA.roomId}/residents`, { ...A, json: resBody({ startDate: day(-3) }) })).status, 400, 'ngày vào ở trước hợp đồng bị chặn');
assert.equal((await call('POST', `/api/rooms/${roomA.roomId}/residents`, { ...A, json: resBody({ startDate: day(1), endDate: day(400) }) })).status, 400, 'ngày rời đi sau hợp đồng bị chặn');
const resOk = await call('POST', `/api/rooms/${roomA.roomId}/residents`, { ...A, json: resBody({ startDate: day(1), endDate: day(30) }) });
assert.ok(resOk.status < 300, 'người ở trong khoảng hợp đồng được nhận: ' + JSON.stringify(resOk.body).slice(0, 200));
const term = await ok('POST', `/api/contracts/${cA.contractId}/terminate`, { ...A, json: { reason: 'Khách chuyển nơi ở sớm hơn dự kiến', confirmRoomCode: roomA.roomCode } });
assert.equal(term.status, 'TERMINATED');
assert.equal(sql(`SELECT CONVERT(varchar(10), actual_end_date, 23) FROM rental_contracts WHERE contract_id=${cA.contractId}`), day(0), 'actual_end_date ghi khi chấm dứt (hôm nay, không trước ngày nhận phòng)');
assert.equal(sql(`SELECT COUNT(*) FROM room_residents WHERE room_id=${roomA.roomId} AND is_active=1`), '0', 'chấm dứt thì người ở cùng được đóng');
log('G. mốc ngày OK: nhận phòng trước ngày bắt đầu bị chặn, handover_date/actual_end_date ghi đúng, người ở ngoài khoảng bị chặn, chấm dứt đóng người ở cùng');

// ---------- H. Phụ lục (Task 9): gia hạn và đổi giá chỉ có hiệu lực khi đủ 2 chữ ký; không sửa đè hợp đồng gốc
const endOf = (id) => sql(`SELECT CONVERT(varchar(10), end_date, 23) FROM rental_contracts WHERE contract_id=${id}`);
const rentOf = (id) => sql(`SELECT CAST(monthly_rent_price AS BIGINT) FROM rental_contracts WHERE contract_id=${id}`);
const baseEnd = endOf(cB.contractId); const plus = (n) => { const d = new Date(baseEnd + 'T00:00:00Z'); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10); };
const ex1 = await ok('PUT', `/api/contracts/${cB.contractId}/extend`, { ...A, json: { newEndDate: plus(100) } });
assert.equal(ex1.status, 'PENDING_TENANT_SIGN'); assert.equal(endOf(cB.contractId), baseEnd, 'tạo phụ lục chưa đổi ngày hết hạn');
assert.equal((await call('POST', `/api/contracts/${cB.contractId}/addenda/${ex1.addendumNo}/landlord-sign`, { ...A, form: image() })).status, 409, 'chủ trọ không ký phụ lục trước khách');
const tsg = await ok('POST', `/api/me/contracts/${cB.contractId}/addenda/${ex1.addendumNo}/sign`, { ...T, form: image('file') });
assert.equal(tsg.status, 'PENDING_LANDLORD_SIGN'); assert.equal(endOf(cB.contractId), baseEnd, 'mới một chữ ký thì chưa đổi ngày hết hạn');
assert.equal((await ok('POST', `/api/contracts/${cB.contractId}/addenda/${ex1.addendumNo}/landlord-sign`, { ...A, form: image() })).status, 'SIGNED');
assert.equal(endOf(cB.contractId), plus(100), 'đủ 2 chữ ký thì ngày hết hạn đổi');
assert.equal((await call('POST', `/api/contracts/${cB.contractId}/addenda/${ex1.addendumNo}/landlord-sign`, { ...A, form: image() })).status, 409, 'ký lần hai bị chặn');
const ex2 = await ok('PUT', `/api/contracts/${cB.contractId}/extend`, { ...A, json: { newEndDate: plus(200) } });
assert.equal((await call('PUT', `/api/contracts/${cB.contractId}/extend`, { ...A, json: { newEndDate: plus(300) } })).status, 409, 'mỗi loại chỉ một phụ lục đang chờ ký');
assert.equal((await call('POST', `/api/contracts/${cB.contractId}/addenda/${ex2.addendumNo}/cancel`, { ...A, json: { reason: 'ngắn' } })).status, 400);
assert.equal((await ok('POST', `/api/contracts/${cB.contractId}/addenda/${ex2.addendumNo}/cancel`, { ...A, json: { reason: 'Hai bên thống nhất không gia hạn nữa' } })).status, 'CANCELLED');
const lastBilled = sql("SELECT CONVERT(varchar(7), MAX(month_year)) FROM monthly_billing_periods WHERE status<>'DRAFT'"); // YYYY-MM hoặc NULL
const [ly, lm] = (lastBilled && lastBilled !== 'NULL' ? lastBilled : '2020-01').split('-').map(Number);
const nextFirst = new Date(Date.UTC(ly, lm, 1)).toISOString().slice(0, 10); // ngày 1 của tháng kế tiếp sau kỳ đã duyệt
const badDay = nextFirst.slice(0, 8) + '15';
assert.equal((await call('POST', `/api/contracts/${cB.contractId}/addenda`, { ...A, json: { type: 'PRICE', newMonthlyRent: 3200000, effectiveFrom: badDay } })).status, 400, 'ngày hiệu lực không phải ngày 1 bị chặn');
assert.equal((await call('POST', `/api/contracts/${cB.contractId}/addenda`, { ...A, json: { type: 'PRICE', newMonthlyRent: 3200000, effectiveFrom: '2020-01-01' } })).status, 400, 'ngày hiệu lực trong kỳ đã duyệt bị chặn');
const pr = await ok('POST', `/api/contracts/${cB.contractId}/addenda`, { ...A, json: { type: 'PRICE', newMonthlyRent: 3200000, effectiveFrom: nextFirst, note: 'Tăng giá theo thỏa thuận' } });
assert.equal((await ok('POST', `/api/contracts/${cB.contractId}/addenda/${pr.addendumNo}/sign-in-person`, { ...A, form: image() })).status, 'PENDING_LANDLORD_SIGN');
assert.equal((await ok('POST', `/api/contracts/${cB.contractId}/addenda/${pr.addendumNo}/landlord-sign`, { ...A, form: image() })).status, 'SIGNED');
assert.equal(rentOf(cB.contractId), '2800000', 'phụ lục đổi giá KHÔNG sửa đè giá gốc của hợp đồng');
assert.ok(Number(sql(`SELECT COUNT(*) FROM contract_adjustments WHERE contract_id=${cB.contractId} AND adjustment_type IN ('PRICE_CHANGE','EXTENSION')`)) >= 2, 'lịch sử ghi gia hạn và đổi giá');
const list = await ok('GET', `/api/contracts/${cB.contractId}/addenda`, A);
assert.ok(list.filter((x) => x.status === 'SIGNED').length >= 2 && list.some((x) => x.status === 'CANCELLED'), 'danh sách phụ lục đủ trạng thái');
const mineAd = await ok('GET', `/api/me/contracts/${cB.contractId}/addenda`, T);
assert.equal(mineAd.length, list.length, 'khách thấy phụ lục của mình');
assert.equal((await call('PUT', `/api/contracts/${cC.contractId}/extend`, { ...A, json: { newEndDate: day(900) } })).status, 409, 'hợp đồng đã hủy không có phụ lục');
log('H. phụ lục OK: gia hạn cần đủ 2 chữ ký, giá gốc không bị sửa đè, ngày hiệu lực đổi giá phải là ngày 1 sau kỳ đã duyệt, hủy phụ lục, khách xem được');

// ---------- E. Tìm kiếm theo trạng thái mới
const drafts = await ok('GET', '/api/contracts?status=DRAFT&size=100', A);
assert.ok((drafts.items ?? drafts.content ?? []).some((c) => c.contractId === again.contractId), 'tìm hợp đồng theo trạng thái DRAFT');
console.log('PASS contract-workflow-api');
