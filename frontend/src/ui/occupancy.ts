import { h, busy, mount } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText, can } from '../lib/api';
import { date, isoDay } from '../lib/format';
import { confirmDialog, field, formError, input, openDialog, plate, select, toast } from './kit';
import { personProfileLink } from './personLink';

export interface Vehicle { vehicleId: number; tenantId: number; licensePlate: string; vehicleType: string; brand: string | null; color: string | null;
  residentId?: number | null; ownerName?: string | null }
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

const VEHICLE_TYPES: Array<[string, string]> = [['MOTORBIKE', 'Xe máy'], ['ELECTRIC_BIKE', 'Xe đạp điện'], ['BICYCLE', 'Xe đạp'], ['CAR', 'Ô tô'], ['OTHER', 'Khác']];
export const vehicleTypeLabel = (t: string): string => VEHICLE_TYPES.find(([key]) => key === t)?.[1] ?? 'Khác';

function vehicleOwnerLink(vehicle: Vehicle, holderLink?: (name: string) => Node): Node | null {
  if (!vehicle.ownerName) return null;
  if (vehicle.residentId == null && holderLink) return holderLink(vehicle.ownerName);
  return personProfileLink(vehicle.ownerName, () => [
    ['Vai trò', vehicle.residentId == null ? 'Người đứng tên' : 'Người ở cùng'],
    ['Biển số xe', plate(vehicle.licensePlate)],
    ['Loại xe', vehicleTypeLabel(vehicle.vehicleType)],
    ['Hãng xe', vehicle.brand],
    ['Màu xe', vehicle.color],
  ], 'Hồ sơ chủ xe');
}

/** Khối "Xe đăng ký" của một khách: số xe này là số lượng thật để tính dịch vụ gửi xe. */
export function vehiclesBox(tenantId: number, roomId?: number, holderLink?: (name: string) => Node): HTMLElement {
  const box = h('div', { class: 'stack', style: 'gap:10px' }, h('p', { class: 'muted' }, 'Đang tải danh sách xe…'));
  const canEdit = can('LANDLORD', 'MANAGER');
  const load = async () => {
    try {
      const list = await api.get<Vehicle[]>(`/api/tenants/${tenantId}/vehicles`);
      mount(box,
        list.length
          ? h('ul', null, ...list.map((v) => {
              const owner = vehicleOwnerLink(v, holderLink);
              const description = [v.brand, v.color].filter(Boolean).join(' · ');
              return h('li', { class: 'list-row' },
                h('span', { class: 'plate ghost' }, v.licensePlate),
                h('div', { class: 'grow' }, h('b', null, vehicleTypeLabel(v.vehicleType)),
                  h('span', null, owner, owner && description ? ' · ' : null, description)),
                canEdit ? h('div', { class: 'row-actions' },
                  h('button', { class: 'btn secondary sm', onclick: () => vehicleDialog(tenantId, v, load, roomId) }, icon('edit', 14), 'Sửa'),
                  h('button', { class: 'btn secondary sm', onclick: async () => {
                    if (!await confirmDialog('Ngừng dùng xe', `Bỏ xe ${v.licensePlate}. Tiền gửi xe các kỳ sau sẽ không tính xe này.`,
                      'Bỏ xe', true, () => api.del(`/api/vehicles/${v.vehicleId}`))) return;
                    toast('Đã bỏ xe'); void load();
                  } }, 'Bỏ')) : null);
            }))
          : h('p', { class: 'muted' }, 'Chưa đăng ký xe nào. Dịch vụ gửi xe chỉ tính cho xe đã đăng ký ở đây.'),
        h('p', { class: 'muted' }, `Số xe đang tính tiền gửi xe: ${list.length}`),
        canEdit ? h('button', { class: 'btn secondary sm', style: 'align-self:flex-start', onclick: () => vehicleDialog(tenantId, null, load, roomId) }, icon('plus', 14), 'Thêm xe') : null,
      );
    } catch {
      box.replaceChildren(h('p', { class: 'muted' }, 'Chưa tải được danh sách xe (hồ sơ khách chưa có trong cơ sở dữ liệu).'));
    }
  };
  void load();
  return box;
}

function vehicleDialog(tenantId: number, v: Vehicle | null, done: () => void, roomId?: number): void {
  const d = openDialog(v ? 'Sửa xe' : 'Đăng ký xe');
  const err = h('div');
  const ownerField = h('div', { hidden: true });
  let owner: HTMLSelectElement | undefined;
  const plate = input({ value: v?.licensePlate ?? '', placeholder: 'Ví dụ: 59A1-123.45' });
  const type = select(VEHICLE_TYPES, v?.vehicleType ?? 'MOTORBIKE');
  const brand = input({ value: v?.brand ?? '', placeholder: 'Hãng xe (không bắt buộc)' });
  const color = input({ value: v?.color ?? '', placeholder: 'Màu xe (không bắt buộc)' });
  d.body.append(err, field('Biển số', plate), ownerField, field('Loại xe', type), h('div', { class: 'form-grid' }, field('Hãng', brand), field('Màu', color)));
  const ok = h('button', { class: 'btn', disabled: roomId !== undefined }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  if (roomId !== undefined) {
    ownerField.hidden = false;
    ownerField.append(h('p', { class: 'muted', role: 'status' }, 'Đang tải danh sách người ở cùng…'));
    void api.get<Resident[]>(`/api/rooms/${roomId}/residents`).then((rows) => {
      ownerField.hidden = !rows.length;
      if (!rows.length) return;
      const currentOwner = v?.residentId == null ? '' : String(v.residentId);
      const options: Array<[string, string]> = [['', 'Người đứng tên'], ...rows.map((r): [string, string] => [String(r.residentId), r.fullName])];
      if (currentOwner && !options.some(([id]) => id === currentOwner)) {
        options.push([currentOwner, v?.ownerName || 'Chủ xe hiện tại']);
      }
      owner = select(options, currentOwner);
      ownerField.replaceChildren(field('Xe của', owner));
    }).catch((e) => ownerField.replaceChildren(formError(`Chưa tải được danh sách người ở cùng. ${errText(e)}`)))
      .finally(() => { ok.disabled = false; });
  }
  ok.addEventListener('click', () => busy(ok, async () => {
    const residentId = owner?.value ? Number(owner.value) : undefined;
    // Không có ô chọn chủ xe (hoặc không đổi) thì không gửi gì: máy chủ giữ chủ xe cũ. Chọn lại "Người đứng tên" thì gửi holderOwned.
    const toHolder = !!v && !!owner && owner.value === '' && v.residentId != null;
    const body = { licensePlate: plate.value, vehicleType: type.value, brand: brand.value, color: color.value,
      residentId: residentId !== v?.residentId ? residentId : undefined, holderOwned: toHolder ? true : undefined };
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
              h('div', { class: 'grow' },
                h('b', null, personProfileLink(r.fullName, () => [
                  ['Vai trò', 'Người ở cùng'], ['Quan hệ', r.relationship], ['Ở từ', date(r.startDate)], ['Điện thoại', r.phoneNumber],
                ])),
                h('span', null, [r.relationship, r.phoneNumber, `ở từ ${date(r.startDate)}`].filter(Boolean).join(' · '))),
              canEdit ? h('div', { class: 'row-actions' },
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
