// Kiểm thật qua API (SQL Server, không mock) vòng đời hợp đồng 2 bên: DRAFT -> gửi khách -> ký -> chủ trọ ký -> ACTIVE,
// yêu cầu sửa -> phiên bản 2, hủy, khách không thấy hợp đồng nháp, gia hạn không lách được chữ ký chủ trọ.
// BASE_URL=http://127.0.0.1:18084 node contract-workflow-api.mjs   (app bật bảo mật + demo accounts, DB tạm)
import assert from 'node:assert/strict';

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
const day = (n) => { const d = new Date(); d.setDate(d.getDate() + n); return d.toISOString().slice(0, 10); };
const newRoom = (label) => ok('POST', '/api/chi/rooms', { ...A, json: { propertyId: 1, floorId: 1, roomCode: `WF-${label}-${tag}`, areaSqm: 20, maxOccupants: 2, baseRentPrice: 3000000, depositAmount: 3000000, initialElectricMeter: 100, initialWaterMeter: 10 } });
let ph = 0;
const newTenant = (label) => { ph++; const p = `09${tag}${String(10 + ph)}`; return ok('POST', '/api/chi/tenants', { ...A, json: { fullName: `WF Khách ${label} ${tag}`, phoneNumber: p, identityNumber: `0${tag}${p.slice(-4)}`, dob: '1995-01-01' } }); };
const newContract = (room, tenant) => ok('POST', '/api/contracts', { ...A, json: { roomId: room.roomId, tenantId: tenant.tenantId, startDate: day(0), endDate: day(365), monthlyRentPrice: 3000000, depositAmount: 3000000, paymentCycleMonths: 1, paymentDueDay: 5, lateFeePerDay: 10000 } });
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

// ---------- C. Khách không thấy hợp đồng nháp; D. hủy
const roomC = await newRoom('C');
const cC = await newContract(roomC, tenB);
assert.ok(!(await ok('GET', '/api/me/contracts', T)).some((c) => c.contractId === cC.contractId), 'hợp đồng nháp không hiện cho khách');
assert.equal((await call('GET', `/api/me/contracts/${cC.contractId}`, T)).status, 404, 'chi tiết hợp đồng nháp: 404 cho khách');
assert.equal((await call('POST', `/api/contracts/${cC.contractId}/cancel`, { ...A, json: { reason: 'ngắn' } })).status, 400, 'lý do hủy tối thiểu 10 ký tự');
assert.equal((await ok('POST', `/api/contracts/${cC.contractId}/cancel`, { ...A, json: { reason: 'Khách đổi ý trước khi ký' } })).status, 'CANCELLED');
assert.notEqual(await roomStatus(roomC.roomId), 'RENTED');
const again = await newContract(roomC, tenB);
assert.equal(again.status, 'DRAFT', 'hủy xong thì phòng lập được hợp đồng mới');
log('C/D. nháp ẩn với khách, hủy cần lý do, phòng được trả lại để lập hợp đồng mới');

// ---------- E. Tìm kiếm theo trạng thái mới
const drafts = await ok('GET', '/api/contracts?status=DRAFT&size=100', A);
assert.ok((drafts.items ?? drafts.content ?? []).some((c) => c.contractId === again.contractId), 'tìm hợp đồng theo trạng thái DRAFT');
console.log('PASS contract-workflow-api');
