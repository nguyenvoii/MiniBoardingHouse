import { h, busy, mount } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText, can } from '../lib/api';
import { date, isoDay } from '../lib/format';
import { confirmDialog, field, formError, input, openDialog, select, toast } from './kit';

export interface Vehicle { vehicleId: number; tenantId: number; licensePlate: string; vehicleType: string; brand: string | null; color: string | null }
export interface Resident { residentId: number; roomId: number; fullName: string; phoneNumber: string | null; identityNumber: string | null; relationship: string | null; startDate: string;
  dateOfBirth: string | null; permanentAddress: string | null; tempResidenceRegisteredOn: string | null;
  idFrontImageUrl: string | null; idBackImageUrl: string | null; tempResidenceDueDate: string | null; tempResidence: TempResidence }

export interface TempResidence {
  status: 'PENDING' | 'REGISTERED' | 'EXEMPT';
  dueDate: string | null;
  daysLeft: number | null;
  dueSoon: boolean;
  overdue: boolean;
  registeredOn: string | null;
  note: string | null;
}

export interface TempResidencePerson {
  fullName: string;
  tenantId: number | null;
  contractId: number | null;
  roomCode: string;
  residence: TempResidence;
}

export const primaryResidences = (tenantId?: number) => api.get<TempResidencePerson[]>(
  '/api/tenants/temp-residence' + (tenantId === undefined ? '' : '?tenantId=' + tenantId),
);

const VEHICLE_TYPES: Array<[string, string]> = [['MOTORBIKE', 'Xe máy'], ['ELECTRIC_BIKE', 'Xe đạp điện'], ['BICYCLE', 'Xe đạp'], ['CAR', 'Ô tô'], ['OTHER', 'Khác']];
const typeLabel = (t: string) => VEHICLE_TYPES.find((x) => x[0] === t)?.[1] ?? t;

/** Khối "Xe đăng ký" của một khách: số xe này là số lượng thật để tính dịch vụ gửi xe. */
export function vehiclesBox(tenantId: number): HTMLElement {
  const box = h('div', { class: 'stack', style: 'gap:10px' });
  const canEdit = can('LANDLORD', 'MANAGER');
  const load = async () => {
    try {
      const list = await api.get<Vehicle[]>(`/api/tenants/${tenantId}/vehicles`);
      mount(box,
        list.length
          ? h('ul', null, ...list.map((v) => h('li', { class: 'list-row' },
              h('span', { class: 'plate ghost' }, v.licensePlate),
              h('div', { class: 'grow' }, h('b', null, typeLabel(v.vehicleType)), h('span', null, [v.brand, v.color].filter(Boolean).join(' · ') || ' ')),
              canEdit ? h('div', { class: 'row-actions' },
                h('button', { class: 'btn secondary sm', onclick: () => vehicleDialog(tenantId, v, load) }, icon('edit', 14), 'Sửa'),
                h('button', { class: 'btn secondary sm', onclick: async () => {
                  if (!await confirmDialog('Ngừng dùng xe', `Bỏ xe ${v.licensePlate}. Tiền gửi xe các kỳ sau sẽ không tính xe này.`,
                    'Bỏ xe', true, () => api.del(`/api/vehicles/${v.vehicleId}`))) return;
                  toast('Đã bỏ xe'); void load();
                } }, 'Bỏ')) : null)))
          : h('p', { class: 'muted' }, 'Chưa đăng ký xe nào. Dịch vụ gửi xe chỉ tính cho xe đã đăng ký ở đây.'),
        h('p', { class: 'muted' }, `Số xe đang tính tiền gửi xe: ${list.length}`),
        canEdit ? h('button', { class: 'btn secondary sm', style: 'align-self:flex-start', onclick: () => vehicleDialog(tenantId, null, load) }, icon('plus', 14), 'Thêm xe') : null,
      );
    } catch {
      box.replaceChildren(h('p', { class: 'muted' }, 'Chưa tải được danh sách xe (hồ sơ khách chưa có trong cơ sở dữ liệu).'));
    }
  };
  void load();
  return box;
}

function vehicleDialog(tenantId: number, v: Vehicle | null, done: () => void): void {
  const d = openDialog(v ? 'Sửa xe' : 'Đăng ký xe');
  const err = h('div');
  const plate = input({ value: v?.licensePlate ?? '', placeholder: 'Ví dụ: 59A1-123.45' });
  const type = select(VEHICLE_TYPES, v?.vehicleType ?? 'MOTORBIKE');
  const brand = input({ value: v?.brand ?? '', placeholder: 'Hãng xe (không bắt buộc)' });
  const color = input({ value: v?.color ?? '', placeholder: 'Màu xe (không bắt buộc)' });
  d.body.append(err, field('Biển số', plate), field('Loại xe', type), h('div', { class: 'form-grid' }, field('Hãng', brand), field('Màu', color)));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    const body = { licensePlate: plate.value, vehicleType: type.value, brand: brand.value, color: color.value };
    try { await (v ? api.put(`/api/vehicles/${v.vehicleId}`, body) : api.post(`/api/tenants/${tenantId}/vehicles`, body)); d.close(); toast('Đã lưu xe'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

/** Khối "Người ở cùng" của một phòng: tiền dịch vụ theo đầu người = 1 (người đứng tên) + số người ở cùng ở đây. */
export function residentsBox(roomId: number, maxOccupants: number, onLoad?: (rows: Resident[] | null) => void): HTMLElement {
  const box = h('div', { class: 'stack', style: 'gap:10px' });
  const canEdit = can('LANDLORD', 'MANAGER');
  const load = async () => {
    try {
      const list = await api.get<Resident[]>(`/api/rooms/${roomId}/residents`);
      onLoad?.(list);
      mount(box,
        list.length
          ? h('ul', null, ...list.map((r) => h('li', { class: 'list-row' },
              h('div', { class: 'grow' }, h('b', null, r.fullName), h('span', null, [r.relationship, r.phoneNumber, `ở từ ${date(r.startDate)}`].filter(Boolean).join(' · '), tempBadge(r.tempResidence))),
              canEdit ? h('div', { class: 'row-actions' },
                tempResidenceActions(r.tempResidence, '/api/residents/' + r.residentId + '/temp-residence', load),
                h('button', { class: 'btn secondary sm', onclick: () => idCardDialog(r, load) }, icon('shield', 14), r.idFrontImageUrl || r.idBackImageUrl ? 'Ảnh CCCD' : 'Thêm ảnh CCCD'),
                h('button', { class: 'btn secondary sm', onclick: () => residentDialog(roomId, r, load) }, icon('edit', 14), 'Sửa'),
                h('button', { class: 'btn secondary sm', onclick: async () => {
                  if (!await confirmDialog('Gỡ người ở cùng', `Ghi nhận ${r.fullName} đã rời phòng. Phí dịch vụ theo đầu người ở các kỳ tiếp theo sẽ giảm.`,
                    'Gỡ người ở cùng', true, () => api.del(`/api/residents/${r.residentId}`))) return;
                  toast('Đã gỡ người ở cùng'); void load();
                } }, 'Rời phòng')) : null)))
          : h('p', { class: 'muted' }, 'Chưa khai người ở cùng. Phòng đang được tính 1 người (người đứng tên hợp đồng).'),
        h('p', { class: 'muted' }, `Số người tính tiền dịch vụ theo đầu người: ${1 + list.length} (tối đa ${maxOccupants})`),
        canEdit ? h('button', { class: 'btn secondary sm', style: 'align-self:flex-start', onclick: () => residentDialog(roomId, null, load) }, icon('plus', 14), 'Thêm người ở cùng') : null,
      );
    } catch {
      onLoad?.(null);
      box.replaceChildren(h('p', { class: 'muted' }, 'Chưa tải được danh sách người ở (phòng chưa có trong cơ sở dữ liệu).'));
    }
  };
  void load();
  return box;
}

export function tempBadge(r: TempResidence): HTMLElement {
  if (r.status === 'REGISTERED') return h('span', { class: 'st ok', title: r.note }, 'Đã đăng ký · ' + date(r.registeredOn));
  if (r.status === 'EXEMPT') return h('span', { class: 'st wait', title: r.note }, 'Không cần đăng ký');
  const left = r.daysLeft;
  // Đăng ký tạm trú là việc của người thuê (điều khoản hợp đồng), chủ trọ chỉ theo dõi: không báo đỏ như lỗi của chủ trọ.
  if (r.overdue && left !== null) return h('span', { class: 'st wait', title: 'Người thuê tự đăng ký tạm trú với công an nơi ở' }, `Chưa thấy đăng ký · quá mốc 30 ngày ${-left} ngày`);
  if (r.dueSoon) return h('span', { class: 'st wait' }, `Mốc 30 ngày: ${date(r.dueDate)}`);
  return h('span', { class: 'st wait' }, r.dueDate ? `Chưa thấy đăng ký · mốc ${date(r.dueDate)}` : 'Chưa thấy đăng ký');
}

function tempResidenceActions(r: TempResidence, path: string, done: () => void): HTMLElement {
  if (r.status !== 'PENDING') {
    return h('button', { class: 'btn secondary sm', onclick: () => tempResidenceDialog(r, path, r.status, done) }, 'Sửa tạm trú');
  }
  return h('div', { class: 'row-actions' },
    h('button', { class: 'btn secondary sm', onclick: () => tempResidenceDialog(r, path, 'REGISTERED', done) }, 'Đã khai tạm trú'),
    h('button', { class: 'btn secondary sm', onclick: () => tempResidenceDialog(r, path, 'EXEMPT', done) }, 'Không cần'));
}

function tempResidenceDialog(r: TempResidence, path: string, initial: TempResidence['status'], done: () => void): void {
  const d = openDialog('Khai báo tạm trú');
  const err = h('div');
  const status = select([['PENDING', 'Chưa khai'], ['REGISTERED', 'Đã khai'], ['EXEMPT', 'Không cần khai']], initial);
  const when = input({ type: 'date', value: r.registeredOn ?? isoDay(), max: isoDay() });
  const note = input({ value: r.note ?? '', maxlength: '255' });
  const whenField = field('Ngày đăng ký', when);
  const noteField = field('Ghi chú', note, 'Cơ quan tiếp nhận, mã hồ sơ hoặc lý do không cần (đã thường trú tại đây, ở dưới 30 ngày).');
  const paint = () => {
    whenField.style.display = status.value === 'REGISTERED' ? '' : 'none';
    noteField.style.display = status.value === 'PENDING' ? 'none' : '';
  };
  status.addEventListener('change', paint);
  paint();
  d.body.append(err, field('Tình trạng', status), whenField, noteField);
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    try {
      await api.put(path, { status: status.value, registeredOn: status.value === 'REGISTERED' ? when.value || null : null, note: note.value });
      d.close(); toast('Đã lưu tình trạng tạm trú'); done();
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

export function primaryResidenceBox(tenantId: number, contractId?: number,
  onLoad?: (rows: TempResidencePerson[] | null) => void, onUpdate?: () => void): HTMLElement {
  const box = h('div', { class: 'stack', style: 'gap:8px' }, h('p', { class: 'muted' }, 'Đang tải tình trạng tạm trú…'));
  const load = async () => {
    try {
      const rows = (await primaryResidences(tenantId)).filter((row) => contractId === undefined || row.contractId === contractId);
      onLoad?.(rows);
      box.replaceChildren(...(rows.length ? rows.map((row) => h('div', { class: 'list-row' },
        h('div', { class: 'grow' }, h('b', null, row.fullName), h('span', null, `Người đứng tên · ${row.roomCode}`),
          tempBadge(row.residence), row.residence.note ? h('span', null, row.residence.note) : null),
        can('LANDLORD', 'MANAGER') ? tempResidenceActions(row.residence, `/api/contracts/${row.contractId}/temp-residence`,
          () => { void load().then(onUpdate); }) : null))
        : [h('p', { class: 'muted' }, 'Chưa có hợp đồng đang thuê.')]));
    } catch (e) {
      onLoad?.(null);
      box.replaceChildren(formError(errText(e)),
        h('button', { class: 'btn secondary sm', onclick: () => void load() }, 'Tải lại tạm trú'));
    }
  };
  void load();
  return box;
}

function idCardDialog(r: Resident, done: () => void): void {
  const d = openDialog(`Ảnh CCCD: ${r.fullName}`, { width: 520 });
  const err = h('div');
  const front = input({ type: 'file', accept: 'image/*', 'aria-label': 'Ảnh CCCD mặt trước' });
  const back = input({ type: 'file', accept: 'image/*', 'aria-label': 'Ảnh CCCD mặt sau' });
  const preview = async (url: string | null) => {
    const src = url ? await api.blobUrl(url) : null;
    return src ? h('img', { src, alt: '', style: 'max-width:100%;max-height:170px;border:1px solid var(--line);border-radius:8px' }) : h('span', { class: 'muted' }, 'Chưa có ảnh');
  };
  const fPrev = h('div'); const bPrev = h('div');
  void preview(r.idFrontImageUrl).then((n) => fPrev.replaceChildren(n));
  void preview(r.idBackImageUrl).then((n) => bPrev.replaceChildren(n));
  d.body.append(err, h('div', { class: 'form-grid' }, h('div', { class: 'stack' }, fPrev, field('Mặt trước', front)), h('div', { class: 'stack' }, bPrev, field('Mặt sau', back))),
    h('p', { class: 'muted' }, 'Ảnh PNG, JPEG hoặc WebP, tối đa 2 MB mỗi ảnh. Chỉ chọn mặt nào muốn thêm hoặc thay.'));
  const ok = h('button', { class: 'btn' }, 'Lưu ảnh');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Đóng'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (!front.files?.[0] && !back.files?.[0]) { err.replaceChildren(formError('Chọn ít nhất một ảnh.')); return; }
    const form = new FormData();
    if (front.files?.[0]) form.append('front', front.files[0]);
    if (back.files?.[0]) form.append('back', back.files[0]);
    try { await api.uploadForm(`/api/residents/${r.residentId}/id-card`, form); d.close(); toast('Đã lưu ảnh CCCD'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

function residentDialog(roomId: number, r: Resident | null, done: () => void): void {
  const d = openDialog(r ? 'Sửa người ở cùng' : 'Thêm người ở cùng');
  const err = h('div');
  const name = input({ value: r?.fullName ?? '', placeholder: 'Họ và tên' });
  const rel = input({ value: r?.relationship ?? '', placeholder: 'Quan hệ: bạn bè, vợ/chồng, con...' });
  const phone = input({ type: 'tel', value: r?.phoneNumber ?? '' });
  const idn = input({ value: r?.identityNumber ?? '', placeholder: 'CCCD (không bắt buộc)' });
  const since = input({ type: 'date', value: r?.startDate ?? isoDay(), 'aria-label': 'Ngày vào ở' });
  const dob = input({ type: 'date', value: r?.dateOfBirth ?? '', 'aria-label': 'Ngày sinh' });
  const addr = input({ value: r?.permanentAddress ?? '', maxlength: '255', placeholder: 'Địa chỉ thường trú (không bắt buộc)', 'aria-label': 'Địa chỉ thường trú' });
  const temp = input({ type: 'date', value: r?.tempResidenceRegisteredOn ?? '', 'aria-label': 'Ngày đăng ký tạm trú' });
  d.body.append(err, field('Họ tên', name), field('Quan hệ với người đứng tên', rel), h('div', { class: 'form-grid' }, field('Số điện thoại', phone), field('CCCD', idn),
    field('Ngày sinh', dob), field('Ngày vào ở', since), field('Địa chỉ thường trú', addr), field('Ngày đăng ký tạm trú', temp, 'Để trống nếu chưa khai báo với công an khu vực')));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    const startDate = r && since.value === r.startDate ? undefined : since.value || null;
    const body = { fullName: name.value, relationship: rel.value, phoneNumber: phone.value, identityNumber: idn.value, startDate,
      dateOfBirth: dob.value || null, permanentAddress: addr.value, tempResidenceRegisteredOn: temp.value || null };
    try { await (r ? api.put(`/api/residents/${r.residentId}`, body) : api.post(`/api/rooms/${roomId}/residents`, body)); d.close(); toast('Đã lưu'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}
