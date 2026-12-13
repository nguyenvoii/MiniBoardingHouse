import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText } from '../lib/api';
import { date, isoDay } from '../lib/format';
import { loadLive } from '../data/live';
import { optionPicker, roomOption } from '../ui/roomPicker';
import { card, field, formError, input, openDialog, pageHead, plate, select, toast } from '../ui/kit';

interface ExistingTenant { tenantId: number; fullName: string; phone: string; idMasked: string }
interface QuickResult {
  status: 'CREATED' | 'REUSED' | 'NEEDS_CONFIRM';
  contractId: number | null; tenantId: number | null; movedInOn: string | null; endDate: string | null;
  existing: ExistingTenant | null;
}
interface ResidentRow { key: number; name: string; relationship: string; idNumber: string; phone: string }
interface VehicleRow { plate: string; type: string; ownerKey: number | null }

const VEHICLE_TYPES: Array<[string, string]> = [['MOTORBIKE', 'Xe máy'], ['ELECTRIC_BIKE', 'Xe đạp điện'], ['BICYCLE', 'Xe đạp'], ['CAR', 'Ô tô'], ['OTHER', 'Khác']];

/** Ngày hết hạn hợp đồng hiển thị cho chủ trọ xem: ngày vào ở + số tháng - 1 ngày (giống cách máy chủ tính, ngày cuối tháng được giữ). */
export function contractEnd(movedIn: string, months: number): string | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(movedIn);
  if (!m || !Number.isInteger(months) || months < 1 || months > 120) return null;
  const y = Number(m[1]), mo = Number(m[2]) - 1, d = Number(m[3]);
  const target = new Date(y, mo + months, 1);
  const last = new Date(target.getFullYear(), target.getMonth() + 1, 0).getDate();
  const end = new Date(target.getFullYear(), target.getMonth(), Math.min(d, last));
  end.setDate(end.getDate() - 1);
  return `${end.getFullYear()}-${String(end.getMonth() + 1).padStart(2, '0')}-${String(end.getDate()).padStart(2, '0')}`;
}

export async function quickCheckinPage(view: HTMLElement, _params: Record<string, string>, query: URLSearchParams): Promise<void> {
  view.replaceChildren(h('p', { class: 'muted' }, 'Đang tải phòng trống…'));
  let rooms: ReturnType<typeof roomOption>[] = [];
  const roomById = new Map<string, string>();
  try {
    const [live, occupied] = await Promise.all([loadLive(), api.get<number[]>('/api/contracts/occupied-room-ids')]);
    const taken = new Set(occupied);
    const free = live.rooms.filter((r) => r.status === 'VACANT' && !r.holdUntil && !taken.has(r.roomId));
    rooms = free.map((r) => roomOption(r));
    free.forEach((r) => roomById.set(String(r.roomId), r.code));
  } catch (e) {
    view.replaceChildren(pageHead('Nhập nhanh người vào ở'), formError(`Không tải được phòng trống. ${errText(e)}`),
      h('button', { class: 'btn secondary sm', onclick: () => void quickCheckinPage(view, _params, query) }, 'Thử lại'));
    return;
  }

  const preRoom = query.get('roomId');
  const room = optionPicker(() => rooms, 'Phòng trống', rooms.find(([id]) => id === preRoom));
  const name = input({ autocomplete: 'off', placeholder: 'Họ và tên' });
  const phone = input({ type: 'tel', inputmode: 'tel', autocomplete: 'off', placeholder: 'Số điện thoại' });
  const idNumber = input({ inputmode: 'numeric', autocomplete: 'off', placeholder: '9 hoặc 12 chữ số' });
  const movedIn = input({ type: 'date', value: isoDay(), max: isoDay(30) });
  const months = input({ type: 'number', min: '1', max: '120', step: '1', value: '12' });
  const endNote = h('span', { class: 'hint' });
  const errBox = h('div', { role: 'alert' });
  const fieldErr: Record<string, HTMLElement> = {};
  const withErr = (key: string, label: string, el: HTMLElement, hint?: string): HTMLElement => {
    fieldErr[key] = h('span', { class: 'error', role: 'alert' });
    const f = field(label, el, hint);
    f.appendChild(fieldErr[key]);
    return f;
  };

  // Sửa ô nào thì lỗi của ô đó biến mất ngay (không để lỗi cũ nằm lại khi đã nhập đúng).
  const clearOnInput: Array<[string, HTMLElement]> = [['room', room.input], ['name', name], ['phone', phone], ['id', idNumber], ['date', movedIn], ['months', months]];
  clearOnInput.forEach(([key, el]) => { el.addEventListener('input', () => { if (fieldErr[key]) fieldErr[key].textContent = ''; }); });

  const residents: ResidentRow[] = [];
  const vehicles: VehicleRow[] = [];
  let nextKey = 1;
  const residentsHolder = h('div', { class: 'stack', style: 'gap:10px' });
  const vehiclesHolder = h('div', { class: 'stack', style: 'gap:10px' });

  const updateEnd = () => {
    const end = contractEnd(movedIn.value, Number(months.value));
    endNote.textContent = end ? `Hợp đồng nháp đến hết ngày ${date(end)}. Sửa số tháng nếu thỏa thuận khác.` : 'Nhập ngày vào ở và số tháng từ 1 đến 120.';
  };
  movedIn.addEventListener('input', updateEnd);
  months.addEventListener('input', updateEnd);
  updateEnd();

  const paintResidents = () => {
    residentsHolder.replaceChildren(...residents.map((r, i) => h('div', { class: 'quick-row' },
      field('Họ tên', input({ value: r.name, 'aria-label': `Người ở cùng ${i + 1}: họ tên`, oninput: (e: Event) => { r.name = (e.target as HTMLInputElement).value; paintVehicleOwners(); } })),
      field('Quan hệ', input({ value: r.relationship, placeholder: 'Vợ/chồng, bạn…', 'aria-label': `Người ở cùng ${i + 1}: quan hệ`, oninput: (e: Event) => { r.relationship = (e.target as HTMLInputElement).value; } })),
      field('CCCD (tùy chọn)', input({ value: r.idNumber, inputmode: 'numeric', 'aria-label': `Người ở cùng ${i + 1}: CCCD`, oninput: (e: Event) => { r.idNumber = (e.target as HTMLInputElement).value; } })),
      h('button', { type: 'button', class: 'btn secondary sm', onclick: () => {
        residents.splice(i, 1);
        vehicles.forEach((v) => { if (v.ownerKey === r.key) v.ownerKey = null; });
        paintResidents(); paintVehicles();
      } }, 'Bỏ'))));
    if (!residents.length) residentsHolder.replaceChildren(h('p', { class: 'muted' }, 'Chưa có người ở cùng. Thêm sau cũng được ở chi tiết phòng.'));
  };
  const ownerOptions = (): Array<[string, string]> => [['', 'Người đứng tên'], ...residents.filter((r) => r.name.trim())
    .map((r): [string, string] => [String(r.key), r.name.trim()])];
  const paintVehicleOwners = () => { if (vehicles.length) paintVehicles(); };
  const paintVehicles = () => {
    vehiclesHolder.replaceChildren(...vehicles.map((v, i) => h('div', { class: 'quick-row' },
      field('Biển số', input({ value: v.plate, placeholder: '59A1-123.45', autocomplete: 'off', 'aria-label': `Xe ${i + 1}: biển số`, oninput: (e: Event) => { v.plate = (e.target as HTMLInputElement).value; } })),
      field('Loại xe', Object.assign(select(VEHICLE_TYPES, v.type, { 'aria-label': `Xe ${i + 1}: loại xe` }), {
        onchange: (e: Event) => { v.type = (e.target as HTMLSelectElement).value; } })),
      field('Xe của', Object.assign(select(ownerOptions(), v.ownerKey === null ? '' : String(v.ownerKey), { 'aria-label': `Xe ${i + 1}: chủ xe` }), {
        onchange: (e: Event) => { const x = (e.target as HTMLSelectElement).value; v.ownerKey = x ? Number(x) : null; } })),
      h('button', { type: 'button', class: 'btn secondary sm', onclick: () => { vehicles.splice(i, 1); paintVehicles(); } }, 'Bỏ'))));
    if (!vehicles.length) vehiclesHolder.replaceChildren(h('p', { class: 'muted' }, 'Chưa đăng ký xe. Chỉ xe đã đăng ký mới được tính tiền gửi xe và tra cứu theo biển số.'));
  };
  paintResidents(); paintVehicles();

  const clearErrors = () => { errBox.replaceChildren(); Object.values(fieldErr).forEach((e) => { e.textContent = ''; }); };
  /** Kiểm tra phía trình duyệt cho nhanh; máy chủ vẫn kiểm lại tất cả. */
  const validate = (): boolean => {
    clearErrors();
    let ok = true;
    const bad = (key: string, msg: string) => { fieldErr[key].textContent = msg; ok = false; };
    if (!room.value()) bad('room', 'Chọn phòng trống từ danh sách.');
    if (!name.value.trim()) bad('name', 'Nhập họ tên.');
    if (!/^\d{9,11}$/.test(phone.value.replace(/[\s.]/g, ''))) bad('phone', 'Số điện thoại gồm 9 đến 11 chữ số.');
    if (!/^(\d{9}|\d{12})$/.test(idNumber.value.trim())) bad('id', 'CCCD gồm 12 chữ số (CMND cũ 9 chữ số).');
    if (!movedIn.value) bad('date', 'Chọn ngày vào ở.');
    const n = Number(months.value);
    if (!Number.isInteger(n) || n < 1 || n > 120) bad('months', 'Số tháng từ 1 đến 120.');
    return ok;
  };

  const save = async (confirmSameName: boolean): Promise<void> => {
    if (!validate()) return;
    const named = residents.filter((r) => r.name.trim());
    const body = {
      roomId: Number(room.value()), fullName: name.value.trim(), phone: phone.value.replace(/[\s.]/g, ''), idNumber: idNumber.value.trim(),
      movedInOn: movedIn.value, termMonths: Number(months.value), confirmSameName,
      residents: named.map((r) => ({ fullName: r.name.trim(), relationship: r.relationship.trim() || null, identityNumber: r.idNumber.trim() || null,
        phoneNumber: r.phone.trim() || null, startDate: null, dateOfBirth: null, permanentAddress: null, tempResidenceRegisteredOn: null, endDate: null })),
      vehicles: vehicles.filter((v) => v.plate.trim()).map((v) => {
        const idx = v.ownerKey === null ? -1 : named.findIndex((r) => r.key === v.ownerKey);
        return { vehicle: { licensePlate: v.plate.trim(), vehicleType: v.type }, residentIndex: idx >= 0 ? idx : null };
      }),
    };
    try {
      const result = await api.post<QuickResult>('/api/checkin/quick', body);
      if (result.status === 'NEEDS_CONFIRM' && result.existing) { askReuse(result.existing); return; }
      done(result, roomById.get(room.value()) ?? '', name.value.trim());
    } catch (e) {
      errBox.replaceChildren(formError(errText(e)));
      errBox.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  };

  const askReuse = (existing: ExistingTenant) => {
    const d = openDialog('Hồ sơ này đã có trong hệ thống', { width: 480 });
    d.body.append(
      h('p', null, `Số điện thoại hoặc CCCD bạn nhập đã thuộc về hồ sơ tên "${existing.fullName}" (SĐT ${existing.phone}, CCCD ${existing.idMasked}), khác với tên bạn vừa gõ.`),
      h('p', { class: 'muted' }, 'Nếu đúng là người này, dùng lại hồ sơ cũ (tên cũ được giữ nguyên). Nếu không, sửa lại thông tin vừa nhập.'));
    d.foot.append(
      h('button', { type: 'button', class: 'btn secondary', onclick: d.close }, 'Sửa lại thông tin'),
      h('button', { type: 'button', class: 'btn', onclick: (e: Event) => { void busy(e.currentTarget as HTMLElement, async () => { d.close(); await save(true); }); } }, 'Dùng hồ sơ này'));
  };

  const done = (r: QuickResult, roomCode: string, personName: string) => {
    toast(r.status === 'REUSED' ? 'Bản ghi này đã có sẵn' : 'Đã ghi nhận người vào ở');
    view.replaceChildren(
      pageHead('Nhập nhanh người vào ở'),
      card(null, [
        h('div', { class: 'stack', style: 'gap:12px' },
          h('h2', null, `Đã ghi nhận ${personName} vào ở phòng `, plate(roomCode)),
          h('p', null, r.status === 'REUSED'
            ? 'Người này đã được ghi nhận ở phòng này trước đó. Hệ thống không tạo thêm bản ghi nào.'
            : `Hợp đồng nháp đến hết ngày ${date(r.endDate)}. Từ giờ người này đã hiện trong danh sách đang ở với nhãn "Đang ở, chưa tính tiền" cho đến khi nhận phòng xong.`),
          h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' },
            h('a', { class: 'btn', href: `#/checkin?contract=${r.contractId}` }, 'Hoàn tất hợp đồng ngay', icon('right', 16)),
            h('a', { class: 'btn secondary', href: `#/people?q=${encodeURIComponent(roomCode)}` }, 'Xem trong danh sách ở'),
            h('button', { type: 'button', class: 'btn secondary', onclick: () => { location.hash = '#/quick-checkin'; void quickCheckinPage(view, _params, new URLSearchParams()); } }, 'Nhập người khác')))]));
  };

  const saveBtn = h('button', { type: 'button', class: 'btn' }, icon('check', 16), 'Lưu');
  saveBtn.addEventListener('click', () => void busy(saveBtn, () => save(false)));

  view.replaceChildren(
    pageHead('Nhập nhanh người vào ở', 'Ghi nhận người vừa vào phòng trong một màn hình. Hợp đồng chỉ ở dạng nháp; ký hợp đồng, thu cọc và lập biên bản làm sau ở bước nhận khách đầy đủ.'),
    errBox,
    card('Người đứng tên', h('div', { class: 'form-grid' },
      withErr('room', 'Phòng trống', room.root),
      withErr('name', 'Họ và tên', name),
      withErr('phone', 'Số điện thoại', phone),
      withErr('id', 'CCCD', idNumber),
      withErr('date', 'Ngày vào ở', movedIn),
      withErr('months', 'Thời hạn hợp đồng (tháng)', months, undefined))),
    h('p', { class: 'muted', style: 'margin:-6px 4px 0' }, endNote),
    card('Người ở cùng', [residentsHolder, h('button', { type: 'button', class: 'btn secondary sm', style: 'align-self:flex-start;margin-top:10px', onclick: () => {
      residents.push({ key: nextKey++, name: '', relationship: '', idNumber: '', phone: '' }); paintResidents();
    } }, icon('plus', 14), 'Thêm người ở cùng')]),
    card('Xe', [vehiclesHolder, h('button', { type: 'button', class: 'btn secondary sm', style: 'align-self:flex-start;margin-top:10px', onclick: () => {
      vehicles.push({ plate: '', type: 'MOTORBIKE', ownerKey: null }); paintVehicles();
    } }, icon('plus', 14), 'Thêm xe')]),
    h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap;align-items:center;margin-top:4px' }, saveBtn,
      h('a', { class: 'btn secondary', href: '#/checkin' }, 'Nhận khách đầy đủ (ký, thu cọc, bàn giao)')),
  );
}
