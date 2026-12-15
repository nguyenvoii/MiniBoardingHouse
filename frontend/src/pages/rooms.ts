import { meterChanges } from './roomMeters';
import { manageBookings } from './bookings';
import { roomFurnishings } from './roomFurnishings';
import { h, mount } from '../lib/dom';
import { icon } from '../lib/icons';
import { date, dateTime, money } from '../lib/format';
import { loadLive, LiveRoom } from '../data/live';
import { residentsBox } from '../ui/occupancy';
import { livingNoBillingPanel, loadLivingNoBilling } from '../ui/livingNoBilling';
import { roomUtilityBox } from '../ui/utilityConfig';
import { residenceReminderLine } from './shortStays';
import { tenantLink } from './tenants';
import { busy } from '../lib/dom';
import { api, errText, PROPERTY_ID } from '../lib/api';
import { loadProperties, loadRoomTypes, type RoomType } from '../data/live';
import { confirmDialog, dl, field, formError, input, openDialog, pageHead, plate, select, statusBadge, toast } from '../ui/kit';

export async function roomsPage(view: HTMLElement): Promise<void> {
  const [{ rooms }, types] = await Promise.all([loadLive(), loadRoomTypes()]);
  let filter = '';
  const codeQuery = input({ type: 'search', placeholder: 'Nhập mã phòng' });
  const floorFilter = select([['', 'Tất cả tầng'], ...[...new Set(rooms.map((r) => String(r.floor)))].map((floor): [string, string] => [floor, `Tầng ${floor}`])]);
  const peopleFilter = input({ type: 'number', min: '1', step: '1', placeholder: 'Ví dụ 3' });
  const typeFilter = select([['', 'Tất cả loại phòng'], ['unassigned', 'Chưa phân loại'], ...roomTypeOptions(types)]);
  const areaMin = input({ type: 'number', min: '0', step: '0.01' });
  const areaMax = input({ type: 'number', min: '0', step: '0.01' });
  const rentMin = input({ type: 'number', min: '0', step: '0.01' });
  const rentMax = input({ type: 'number', min: '0', step: '0.01' });
  const board = h('div', { class: 'stack' });
  const counts = (s: string) => rooms.filter((r) => r.status === s).length;

  const paint = () => {
    board.replaceChildren();
    for (const floor of [...new Set(rooms.map((r) => r.floor))]) {
      if (floorFilter.value && String(floor) !== floorFilter.value) continue;
      const query = codeQuery.value.trim().toLocaleLowerCase('vi');
      const list = rooms.filter((r) => r.floor === floor
        && (!filter || r.status === filter)
        && (!peopleFilter.value || r.maxPeople >= peopleFilter.valueAsNumber)
        && (!typeFilter.value || (r.roomTypeId == null ? 'unassigned' : String(r.roomTypeId)) === typeFilter.value)
        && r.code.toLocaleLowerCase('vi').includes(query)
        && (!areaMin.value || r.area >= Number(areaMin.value))
        && (!areaMax.value || r.area <= Number(areaMax.value))
        && (!rentMin.value || r.price >= Number(rentMin.value))
        && (!rentMax.value || r.price <= Number(rentMax.value)));
      if (!list.length) continue;
      board.appendChild(h('section', { class: 'floor' }, h('h2', null, `Tầng ${floor}`), h('div', { class: 'room-grid' }, ...list.map(tile))));
    }
    if (!board.childElementCount) board.append(h('p', null, 'Không có phòng phù hợp với bộ lọc.'));
  };
  const tile = (r: LiveRoom) =>
    h('div', { class: `room-tile has-stretched-action ${r.status === 'VACANT' ? 'vacant' : r.status === 'RENTED' ? '' : 'repair'}` },
      h('div', { class: 'top', style: 'gap:6px;flex-wrap:wrap' },
        h('button', { class: 'stretched-action', type: 'button', 'aria-label': `Mở phòng ${r.code}`,
          onclick: () => openRoom(r, types, () => void roomsPage(view)) },
          plate(r.code, r.status === 'VACANT' ? 'ghost' : r.status === 'RENTED' ? '' : 'off')),
        r.holdUntil ? h('span', { class: 'st wait' }, 'Đang giữ chỗ') : statusBadge(r.status)),
      r.tenantName ? h('div', { class: 'who' }, tenantLink(r.tenantName, r.tenantId)) : null,
      h('div', { class: 'meta', style: 'gap:4px 8px;flex-wrap:wrap' },
        h('span', { style: 'overflow-wrap:anywhere' }, r.roomTypeName ?? 'Chưa phân loại'),
        h('span', { style: 'display:inline-flex;align-items:center;gap:4px' }, icon('users', 14), `Tối đa ${r.maxPeople} người`)),
      h('div', { class: 'meta' }, h('span', null, `${r.area} m²`), h('span', { class: 'money' }, `${money(r.price)} ₫`)));
  const seg = h('div', { class: 'seg', role: 'group', 'aria-label': 'Lọc theo trạng thái' });
  for (const [v, l] of [['', `Tất cả ${rooms.length}`], ['RENTED', `Đang thuê ${counts('RENTED')}`], ['VACANT', `Trống ${counts('VACANT')}`], ['REPAIRING', `Đang sửa ${counts('REPAIRING')}`], ['SUSPENDED', `Tạm ngưng ${counts('SUSPENDED')}`], ['CLEANING', `Chờ dọn ${counts('CLEANING')}`]]) {
    seg.appendChild(h('button', { type: 'button', 'aria-pressed': String(v === filter), onclick: (e: Event) => {
      filter = v;
      seg.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', 'false'));
      (e.currentTarget as HTMLElement).setAttribute('aria-pressed', 'true');
      paint();
    } }, l));
  }
  for (const control of [codeQuery, floorFilter, peopleFilter, typeFilter, areaMin, areaMax, rentMin, rentMax]) {
    control.addEventListener('input', paint);
  }
  // Bộ lọc ít dùng gập lại; vẫn báo số điều kiện đang áp dụng để không ai tưởng danh sách bị thiếu phòng.
  const hidden = [peopleFilter, typeFilter, areaMin, areaMax, rentMin, rentMax];
  const moreLabel = h('summary', { style: 'cursor:pointer;font-weight:600;padding:10px 0;min-height:44px;box-sizing:border-box' }, 'Lọc thêm');
  const showCount = () => { const n = hidden.filter((c) => c.value).length; moreLabel.textContent = n ? `Lọc thêm (${n} điều kiện đang áp dụng)` : 'Lọc thêm'; };
  hidden.forEach((c) => c.addEventListener('input', showCount));
  const moreFilters = h('details', null, moreLabel, h('div', { class: 'form-grid' },
    field('Số người ở', peopleFilter), field('Loại phòng', typeFilter),
    field('Diện tích từ (m²)', areaMin), field('Diện tích đến (m²)', areaMax),
    field('Giá thuê từ (₫)', rentMin), field('Giá thuê đến (₫)', rentMax)));
  paint();
  view.replaceChildren(
    pageHead('Phòng', 'Sơ đồ phòng theo tầng. Phòng có hợp đồng còn hiệu lực là «Đang thuê».', [
      h('button', { class: 'btn secondary', onclick: () => manageBookings(rooms) }, 'Yêu cầu thuê phòng'),
      h('button', { class: 'btn secondary', onclick: () => api.download(`/api/chi/exports/rooms-tenants?propertyId=${PROPERTY_ID}${filter ? `&status=${filter}` : ''}`, 'phong-va-khach-thue.xlsx').catch((e) => toast(errText(e), 'err')) }, icon('download', 16), 'Xuất Excel'),
      h('button', { class: 'btn', onclick: () => void addRoom(types, () => void roomsPage(view)) }, icon('plus', 16), 'Thêm phòng'),
    ]),
    h('div', { class: 'stack' },
      h('div', { class: 'form-grid' }, field('Mã phòng', codeQuery), field('Tầng', floorFilter)),
      moreFilters,
      h('div', null, seg), board),
  );
}

/** Người đã nhập nhanh vào phòng nhưng hợp đồng chưa hiệu lực: nhắc việc còn thiếu ngay trong chi tiết phòng. */
function pendingMoveIn(r: LiveRoom, close: () => void): HTMLElement {
  const holder = h('div');
  if (r.status !== 'VACANT' && r.status !== 'RENTED') return holder;
  void loadLivingNoBilling().then((people) => {
    const p = people.find((x) => x.roomId === r.roomId);
    if (p) holder.replaceChildren(livingNoBillingPanel(p, close));
  }).catch(() => { /* khung nhắc việc chỉ là phụ; lỗi tải không chặn chi tiết phòng */ });
  return holder;
}

function openRoom(r: LiveRoom, types: RoomType[], done: () => void): void {
  const c = r.contract;
  const d = openDialog(`Phòng ${r.code}`, { drawer: true });
  d.body.append(
    h('div', { style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' }, plate(r.code, 'lg'), r.holdUntil ? h('span', { class: 'st wait' }, 'Đang giữ chỗ') : statusBadge(r.status)),
    dl([['Tầng', r.floor], ['Giữ đến', r.holdUntil ? dateTime(r.holdUntil) : '–'], ['Loại phòng', r.roomTypeName ?? 'Chưa phân loại'], ['Diện tích', `${r.area} m²`], ['Giá thuê niêm yết', `${money(r.price)} ₫/tháng`], ['Tiền cọc', `${money(r.deposit)} ₫`], ['Số người tối đa', r.maxPeople],
      ['Người thuê', c ? tenantLink(c.tenantName, c.tenantId) : 'Chưa có'], ['Hợp đồng', c ? `${c.contractCode} (${date(c.startDate)} – ${date(c.endDate)})` : '–']]),
    pendingMoveIn(r, d.close),
    ...(r.roomTypeId == null && types.length ? [quickAssignRoomType(r, types, () => { d.close(); done(); })] : []),
    roomPhotos(r),
    roomFurnishings(r.roomId),
    ...(c ? [h('section', null, h('h3', null, 'Nhắc đăng ký tạm trú'), residenceReminderLine(c.contractId))] : []),
    h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Cách tính điện nước'), roomUtilityBox(r.roomId)),
    h('button', { class: 'btn secondary', onclick: () => meterChanges(r.roomId) }, 'Lịch sử công tơ'),
    h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Người ở cùng (tính tiền dịch vụ theo đầu người)'), residentsBox(r.roomId, r.maxPeople)),
  );
  d.foot.style.flexWrap = 'wrap'; // nhiều nút (có thêm Nhập nhanh) thì xuống dòng, không tràn ra ngoài ngăn kéo
  mount(d.foot, h('button', { class: 'btn secondary', onclick: d.close }, 'Đóng'),
    h('button', { class: 'btn secondary', onclick: () => { d.close(); editRoom(r, types, done); } }, icon('edit', 16), 'Sửa phòng'),
    !c && r.status !== 'RENTED' && r.status !== 'CLEANING' ? h('button', { class: 'btn secondary', onclick: () => { d.close(); changeRoomStatus(r, done); } }, 'Đổi trạng thái') : null,
    r.status === 'CLEANING' ? h('button', { class: 'btn', onclick: async () => {
      if (!await confirmDialog('Phòng đã dọn xong', `Phòng ${r.code} sẽ chuyển sang Trống và có thể cho thuê lại.`,
        'Đã dọn xong', false, () => api.patch(`/api/chi/rooms/${r.roomId}/confirm-cleaned`))) return;
      d.close(); toast(`Phòng ${r.code} đã sẵn sàng cho thuê`); done();
    } }, icon('check', 16), 'Đã dọn xong, cho thuê lại') : null,
    c ? h('a', { class: 'btn', href: `#/contracts?open=${c.contractId}`, onclick: d.close }, icon('file', 16), 'Mở hợp đồng') : null,
    r.status === 'VACANT' && !r.holdUntil ? h('a', { class: 'btn secondary', href: `#/quick-checkin?roomId=${r.roomId}`, onclick: d.close }, icon('plus', 16), 'Nhập nhanh') : null,
    r.status === 'VACANT' && !r.holdUntil ? h('a', { class: 'btn', href: `#/contracts?new=${r.roomId}`, onclick: d.close }, icon('file', 16), 'Lập hợp đồng') : null);
}

interface RoomPhoto { mediaId: number; mediaUrl: string; isCover: boolean }

function roomPhotos(room: LiveRoom): HTMLElement {
  const list = h('div', { class: 'stack' }, 'Đang tải ảnh…');
  const error = h('div', { role: 'alert' });
  const files = input({ type: 'file', accept: 'image/png,image/jpeg,image/webp', multiple: true });
  const upload = h('button', { class: 'btn secondary' }, 'Tải ảnh phòng');
  const load = async () => {
    try {
      const photos = await api.get<RoomPhoto[]>('/api/chi/media/room/' + room.roomId);
      if (!photos.length) {
        list.replaceChildren(h('p', { class: 'muted' }, 'Phòng chưa có ảnh.'));
        return;
      }
      list.replaceChildren(...photos.map((photo, index) => {
        const path = '/api/chi/media/' + photo.mediaId;
        const cover = h('button', { class: 'btn secondary sm' }, 'Đặt làm ảnh bìa');
        const remove = h('button', { class: 'btn secondary sm' }, 'Xóa ảnh');
        cover.addEventListener('click', () => busy(cover, async () => {
          try { await api.patch(path + '/cover'); await load(); }
          catch (e) { toast(errText(e), 'err'); }
        }));
        remove.addEventListener('click', () => busy(remove, async () => {
          if (!await confirmDialog('Xóa ảnh phòng',
            `Xóa ảnh số ${index + 1}${photo.isCover ? ' (ảnh bìa)' : ''} khỏi phòng ${room.code}. Ảnh sẽ biến mất khỏi album phòng.`,
            'Xóa ảnh', true, () => api.del(path))) return;
          toast('Đã xóa ảnh phòng'); await load();
        }));
        return h('div', { class: 'list-row' },
          h('img', { src: photo.mediaUrl, alt: 'Phòng ' + room.code + ', ảnh ' + (index + 1), width: 112, height: 76, style: 'object-fit:cover' }),
          h('div', { class: 'row-actions' }, photo.isCover ? h('span', { class: 'st ok' }, 'Ảnh bìa') : cover, remove));
      }));
    } catch (e) { list.replaceChildren(formError(errText(e))); }
  };
  upload.addEventListener('click', () => busy(upload, async () => {
    error.replaceChildren();
    const pending = Array.from(files.files ?? []);
    if (!pending.length) {
      error.replaceChildren(formError('Chọn ít nhất một ảnh.'));
      return;
    }
    files.disabled = true;
    try {
      while (pending.length) {
        await api.upload('/api/chi/media/upload?roomId=' + room.roomId, pending[0]);
        pending.shift();
      }
      toast('Đã tải ảnh phòng');
    } catch (e) {
      error.replaceChildren(formError('Chưa tải được ' + pending[0].name + '. ' + errText(e)));
    } finally {
      const remaining = new DataTransfer();
      pending.forEach((file) => remaining.items.add(file));
      files.files = remaining.files;
      files.disabled = false;
      await load();
    }
  }));
  void load();
  return h('section', { class: 'stack' }, h('h3', null, 'Ảnh phòng'), list, error,
    field('Chọn ảnh phòng', files, 'PNG, JPG hoặc WebP. Tối đa 5 MB mỗi ảnh.'), h('div', null, upload));
}

function changeRoomStatus(room: LiveRoom, done: () => void): void {
  const d = openDialog(`Đổi trạng thái phòng ${room.code}`, { width: 440 });
  const status = select([['VACANT', 'Trống'], ['CLEANING', 'Chờ dọn dẹp'], ['REPAIRING', 'Đang sửa chữa'], ['SUSPENDED', 'Tạm ngưng']], room.status);
  const error = h('div', { role: 'alert' });
  const save = h('button', { class: 'btn' }, 'Lưu trạng thái');
  save.addEventListener('click', () => busy(save, async () => {
    try {
      await api.patch(`/api/chi/rooms/${room.roomId}/status?status=${status.value}`);
      d.close();
      toast('Đã lưu trạng thái phòng');
      done();
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
  d.body.append(error, field('Trạng thái', status));
  mount(d.foot, h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), save);
}

function roomTypeOptions(types: RoomType[]): Array<[string, string]> {
  return types.map((type) => [String(type.roomTypeId), type.typeName]);
}

function quickAssignRoomType(room: LiveRoom, types: RoomType[], done: () => void): HTMLElement {
  const type = select([['', 'Chọn loại phòng'], ...roomTypeOptions(types)]);
  const error = h('div', { role: 'alert' });
  const save = h('button', { class: 'btn secondary', disabled: true }, 'Gán loại phòng');
  type.addEventListener('change', () => { save.disabled = !type.value; });
  save.addEventListener('click', () => busy(save, async () => {
    error.replaceChildren();
    type.disabled = true;
    try {
      await api.put(`/api/chi/rooms/${room.roomId}`, { roomTypeId: Number(type.value) });
      toast('Đã gán loại phòng');
      done();
    } catch (e) { error.replaceChildren(formError(errText(e))); }
    finally { type.disabled = false; }
  }));
  return h('div', { class: 'stack' }, field('Gán nhanh loại phòng', type), error, h('div', null, save));
}

function roomNumberError(area: HTMLInputElement, people: HTMLInputElement, rent: HTMLInputElement, deposit: HTMLInputElement): string {
  if (!area.checkValidity()) return 'Nhập diện tích từ 0,01 đến 999,99 m², tối đa 2 chữ số thập phân.';
  if (!people.checkValidity()) return 'Nhập số người tối đa là số nguyên từ 1 trở lên.';
  if (!rent.checkValidity() || (rent.valueAsNumber > 0 && rent.valueAsNumber < 100000)) {
    return 'Giá thuê phải bằng 0 hoặc từ 100.000 ₫/tháng, tối đa 2 chữ số thập phân.';
  }
  if (!deposit.checkValidity()) return 'Nhập tiền cọc không âm, tối đa 2 chữ số thập phân.';
  return '';
}

function editRoom(r: LiveRoom, types: RoomType[], done: () => void): void {
  const d = openDialog(`Sửa phòng ${r.code}`, { width: 520 });
  const err = h('div');
  const code = input({ value: r.code, maxlength: '50' });
  const area = input({ type: 'number', min: '0.01', max: '999.99', step: '0.01', required: true, value: String(r.area), class: 'input num-in' });
  const people = input({ type: 'number', min: '1', max: '2147483647', step: '1', required: true, value: String(r.maxPeople), class: 'input num-in' });
  const rent = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(r.price), class: 'input num-in' });
  const dep = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(r.deposit), class: 'input num-in' });
  const type = select([['', 'Chưa phân loại'], ...roomTypeOptions(types)], String(r.roomTypeId ?? ''));
  const electric = input({ type: 'number', min: '0', step: '1', value: String(r.initialElectricMeter ?? 0) });
  const water = input({ type: 'number', min: '0', step: '1', value: String(r.initialWaterMeter ?? 0) });
  d.body.append(err, ...(r.contract ? [h('p', { class: 'muted' }, 'Phòng đang có hợp đồng: giá và cọc sửa ở đây chỉ áp cho hợp đồng mới, hợp đồng hiện tại giữ nguyên giá đã ký.')] : []),
    h('div', { class: 'form-grid' }, field('Loại phòng', type), field('Mã phòng', code), field('Diện tích (m²)', area), field('Số người tối đa', people),
      field('Giá thuê niêm yết (₫/tháng)', rent), field('Tiền cọc (₫)', dep), field('Chỉ số điện ban đầu', electric), field('Chỉ số nước ban đầu', water)));
  const ok = h('button', { class: 'btn' }, 'Lưu phòng');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (!code.value.trim()) { err.replaceChildren(formError('Nhập mã phòng.')); return; }
    const invalid = roomNumberError(area, people, rent, dep);
    if (invalid) { err.replaceChildren(formError(invalid)); return; }
    try {
      if (![electric, water].every((meter) => meter.value !== '' && meter.checkValidity())) {
        err.replaceChildren(formError('Nhập chỉ số điện nước là số nguyên không âm.'));
        return;
      }
      await api.put(`/api/chi/rooms/${r.roomId}`, { roomCode: code.value.trim(), areaSqm: Number(area.value), maxOccupants: Number(people.value), baseRentPrice: Number(rent.value), depositAmount: Number(dep.value), roomTypeId: type.value ? Number(type.value) : null, initialElectricMeter: electric.valueAsNumber, initialWaterMeter: water.valueAsNumber });
      d.close(); toast('Đã lưu phòng'); done();
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

async function addRoom(types: RoomType[], done: () => void): Promise<void> {
  const props = await loadProperties().catch(() => null);
  if (!props) { toast('Không tải được khu trọ, thử lại.', 'err'); return; }
  const prop = props.find((p) => p.propertyId === PROPERTY_ID);
  const d = openDialog('Thêm phòng', { width: 560 });
  if (!prop || !prop.floors.length) {
    d.body.append(h('p', { class: 'muted' }, 'Khu trọ này chưa có tầng nào nên chưa thêm phòng được.'));
    d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Đóng'));
    return;
  }
  const err = h('div');
  const floor = select(prop.floors.map((f) => [String(f.floorId), f.floorName] as [string, string]));
  const code = input({ placeholder: 'Tự đặt theo tầng, có thể sửa', maxlength: '50' });
  // Gợi ý mã kế tiếp của tầng (101..108 thì 109; tầng 2 bắt đầu 201); người dùng đã tự gõ thì không ghi đè
  let codeEdited = false;
  code.addEventListener('input', () => { codeEdited = true; });
  const suggestCode = async () => {
    try {
      const s = await api.get<string>('/api/chi/rooms/next-code?floorId=' + floor.value);
      if (!codeEdited) code.value = s;
    } catch { /* không lấy được gợi ý thì để trống, bấm Thêm phòng hệ thống vẫn tự đặt */ }
  };
  floor.addEventListener('change', suggestCode);
  void suggestCode();
  const area = input({ type: 'number', min: '0.01', max: '999.99', step: '0.01', required: true, value: '20', class: 'input num-in' });
  const people = input({ type: 'number', min: '1', max: '2147483647', step: '1', required: true, value: '2', class: 'input num-in' });
  const rent = input({ type: 'number', min: '0', step: '0.01', required: true, value: '3000000', class: 'input num-in' });
  const dep = input({ type: 'number', min: '0', step: '0.01', required: true, value: '3000000', class: 'input num-in' });
  const type = select([['', types.length ? 'Chọn loại phòng' : 'Chưa phân loại'], ...roomTypeOptions(types)], '', { required: types.length > 0 });
  // Nội thất: nạp sẵn bộ chuẩn thành danh sách sửa được (đổi tên, số lượng, tình trạng; bớt hoặc thêm thiết bị)
  const furn = h('div', { class: 'stack' }, h('p', { class: 'muted' }, 'Đang tải bộ nội thất chuẩn…'));
  const furnRows: Array<{ row: HTMLElement; name: HTMLInputElement; qty: HTMLInputElement; cond: HTMLInputElement }> = [];
  const addFurn = (name = '', qty = 1, cond = 'Hoạt động tốt') => {
    const n = input({ maxlength: '100', value: name, placeholder: 'Tên thiết bị', 'aria-label': 'Tên thiết bị' });
    const q = input({ type: 'number', min: '1', step: '1', value: String(qty), class: 'input num-in', 'aria-label': 'Số lượng' });
    const c = input({ maxlength: '100', value: cond, placeholder: 'Tình trạng', 'aria-label': 'Tình trạng' });
    const rm = h('button', { class: 'btn secondary sm', type: 'button', 'aria-label': 'Bỏ thiết bị này' }, 'Bỏ');
    const row = h('div', { style: 'display:grid;grid-template-columns:minmax(0,2fr) 76px minmax(0,1.5fr) auto;gap:8px;align-items:center' }, n, q, c, rm);
    const entry = { row, name: n, qty: q, cond: c };
    furnRows.push(entry);
    rm.addEventListener('click', () => { furnRows.splice(furnRows.indexOf(entry), 1); row.remove(); });
    furn.append(row);
  };
  void api.get<Array<{ itemName: string; quantity: number; conditionStatus: string }>>('/api/chi/furnishings/standard-catalog').then((items) => {
    furn.replaceChildren();
    items.forEach((i) => addFurn(i.itemName, i.quantity, i.conditionStatus));
  }).catch(() => furn.replaceChildren(h('p', { class: 'muted' }, 'Không tải được bộ nội thất chuẩn. Bạn vẫn có thể bấm Thêm thiết bị để tự nhập.')));
  type.addEventListener('change', () => {
    const selected = types.find((t) => t.roomTypeId === Number(type.value));
    if (!selected) return;
    rent.value = String(selected.defaultRentPrice);
    dep.value = String(selected.defaultDepositAmount);
  });
  d.body.append(err, h('div', { class: 'form-grid' }, field('Tầng', floor), field('Loại phòng', type, types.length ? undefined : 'Thêm loại phòng trong Cài đặt.'), field('Mã phòng', code),
    field('Diện tích (m²)', area), field('Số người tối đa', people),
    field('Giá thuê niêm yết (₫/tháng)', rent), field('Tiền cọc (₫)', dep)),
    h('section', { class: 'stack' }, h('h3', null, 'Nội thất trong phòng'),
      h('p', { class: 'muted', style: 'margin:0' }, 'Nạp sẵn từ bộ nội thất chuẩn. Sửa tên, số lượng, tình trạng hoặc bấm Bỏ nếu phòng này không có.'),
      furn, h('div', null, h('button', { class: 'btn secondary sm', type: 'button', onclick: () => addFurn() }, 'Thêm thiết bị'))));
  const ok = h('button', { class: 'btn' }, 'Thêm phòng');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (!type.checkValidity()) { err.replaceChildren(formError('Chọn loại phòng.')); return; }
    const invalid = roomNumberError(area, people, rent, dep);
    if (invalid) { err.replaceChildren(formError(invalid)); return; }
    const items = furnRows.map((r) => ({ itemName: r.name.value.trim(), quantity: r.qty.valueAsNumber, conditionStatus: r.cond.value.trim() }));
    const bad = items.findIndex((i) => !i.itemName || !(i.quantity >= 1) || !Number.isInteger(i.quantity) || !i.conditionStatus);
    if (bad >= 0) { err.replaceChildren(formError(`Thiết bị thứ ${bad + 1} chưa đủ: nhập tên, số lượng nguyên từ 1 và tình trạng, hoặc bấm Bỏ để xóa dòng này.`)); return; }
    try {
      const created = await api.post<{ roomId: number }>('/api/chi/rooms', {
        propertyId: PROPERTY_ID, floorId: Number(floor.value), roomCode: code.value.trim(), areaSqm: Number(area.value), maxOccupants: Number(people.value),
        baseRentPrice: Number(rent.value), depositAmount: Number(dep.value), roomTypeId: type.value ? Number(type.value) : null, status: 'VACANT',
        applyStandardFurnishings: false,
      });
      try {
        for (const i of items) await api.post('/api/chi/furnishings', { roomId: created.roomId, ...i });
      } catch (e) {
        d.close(); done();
        toast(`Phòng đã tạo nhưng chưa ghi hết nội thất (${errText(e)}). Mở phòng, mục Thiết bị và nội thất để bổ sung.`, 'err');
        return;
      }
      d.close();
      toast(`Đã thêm phòng ${code.value.trim() || ''}`.trim());
      done();
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}
