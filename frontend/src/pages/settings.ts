import { utilityModeTab } from '../ui/utilityConfig';
import { optionPicker, roomOption } from '../ui/roomPicker';
import { roomFurnishings } from './roomFurnishings';
import { h, busy } from '../lib/dom';
import { icon, type IconName } from '../lib/icons';
import { enterView } from '../lib/motion';
import { api, can, errText, loadSession, PROPERTY_ID, setProperty } from '../lib/api';
import { ownersTab } from './ownersTab';
import { repairPricesTab } from './repairPricesTab';
import { backupTab, categoriesTab, equipmentTab, jobsTab, templatesTab } from './systemTabs';
import { date, money, isoDay } from '../lib/format';
import { loadLive, loadProperties, loadRoomTypes, type PropertyInfo, type RoomType } from '../data/live';
import { confirmDialog, emptyState, field, formError, input, openDialog, pageHead, select, table, toast } from '../ui/kit';

interface Plan { planId: number; planName: string; electricUnitPrice: number; waterUnitPrice: number; effectiveStartDate: string; effectiveEndDate: string | null }
interface Svc { rateId: number; propertyId: number; serviceName: string; chargeType: string; unitPrice: number; active: boolean }
interface Custom { customRateId: number; roomId: number; rateName: string; customPrice: number; notes: string | null; kind: string }
interface Bank { bankAccountId: number; propertyId: number; bankName: string; accountNumber: string; accountHolder: string; qrImageUrl: string | null; isDefault: boolean; isActive: boolean }

const CHARGE: Record<string, string> = {
  FIXED_ROOM: 'Cố định mỗi phòng', PER_PERSON: 'Theo đầu người', PER_VEHICLE: 'Theo số xe', PER_METER_UNIT: 'Theo đơn vị công tơ (chưa tự tính)',
};
// Mỗi mục: [khóa, tên, mô tả hiện ở đầu khung nội dung]
const GROUPS: Array<[string, Array<[string, string, string]>]> = [
  ['Tính tiền', [
    ['rates', 'Đơn giá điện nước', 'Giá điện, nước đang áp dụng. Tính tiền hàng tháng đọc trực tiếp bảng giá này.'],
    ['utility-mode', 'Cách tính điện nước', 'Điện, nước tính theo công tơ từng phòng, cố định theo phòng hoặc người, hoặc chia theo công tơ tổng của khu.'],
    ['services', 'Dịch vụ hàng tháng', 'Dịch vụ dùng thường xuyên như Internet, vệ sinh hoặc gửi xe được tính mỗi tháng theo phòng, số người hoặc số xe. Dùng Phụ thu hàng tháng để đặt khoản cộng hoặc giảm riêng cho từng phòng.'],
    ['custom', 'Phụ thu hàng tháng', 'Khoản cộng thêm hoặc giảm đi mỗi tháng cho một phòng cho đến khi bạn xóa, ví dụ phụ phí thêm người hoặc giảm giá thuê dài hạn. Khoản phát sinh một lần như tiền đền đồ hỏng được ghi ở Hợp đồng hoặc ngay khi Tính tiền. Mở hợp đồng để chọn Ghi khoản phát sinh, hoặc mở bảng tính của phòng trong kỳ nháp để chọn Thêm khoản một lần.'],
  ]],
  ['Khu trọ và phòng', [
    ['property', 'Khu trọ và tầng', 'Thông tin các khu trọ bạn quản lý và các tầng của khu đang chọn.'],
    ['room-types', 'Loại phòng', 'Giá thuê và tiền cọc mặc định khi lập phòng hoặc hợp đồng mới.'],
    ['furnishings', 'Thiết bị chuẩn', 'Danh mục thiết bị có sẵn để gắn vào phòng.'],
    ['equipment', 'Thiết bị và phụ phí', 'Yêu cầu lắp thêm thiết bị của người thuê và phụ phí đi kèm.'],
  ]],
  ['Thanh toán', [
    ['bank', 'Ngân hàng và mã QR', 'Tài khoản mặc định được dùng khi tạo mã QR cho người thuê.'],
  ]],
  ['Vận hành', [
    ['repair-prices', 'Bảng giá sửa chữa', 'Đơn giá niêm yết dùng để tính chi phí dự kiến khi tạo yêu cầu.'],
    ['categories', 'Nhóm sự cố, thiết bị', 'Phân loại dùng khi người thuê báo sự cố.'],
    ['templates', 'Mẫu thông báo', 'Nội dung thông báo gửi tới người thuê.'],
    ['jobs', 'Lịch tự động', 'Các tác vụ chạy theo giờ (chỉ chủ trọ).'],
    ['backup', 'Sao lưu', 'Sao lưu và khôi phục dữ liệu (chỉ chủ trọ).'],
  ]],
  ['Chủ trọ', [
    ['owners', 'Đồng chủ trọ', 'Người có quyền chủ trọ đầy đủ như bạn (chỉ chủ trọ).'],
  ]],
];
const OWNER_ONLY = ['jobs', 'backup', 'owners', 'repair-prices']; // chỉ chủ trọ

const TAB_ICON: Record<string, IconName> = {
  rates: 'zap', services: 'receipt', custom: 'calc', property: 'building', 'room-types': 'bed', furnishings: 'home',
  'repair-prices': 'wrench', equipment: 'wrench', bank: 'bank', categories: 'alert', templates: 'mail', jobs: 'clock', backup: 'shield', owners: 'user',
};

export async function settingsPage(view: HTMLElement, _p: Record<string, string>, query: URLSearchParams): Promise<void> {
  const items = GROUPS.map(([g, list]) => [g, list.filter(([k]) => !OWNER_ONLY.includes(k) || can('LANDLORD'))] as const).filter(([, list]) => list.length);
  const all = items.flatMap(([, list]) => list);
  let tab = (all.find(([k]) => k === query.get('tab')) ?? all[0])[0];
  const body = h('div');
  const head = h('div', { class: 'panel-head' });
  const pill = h('span', { class: 'settings-pill', 'aria-hidden': 'true' });
  const nav = h('nav', { class: 'settings-nav', 'aria-label': 'Nhóm cài đặt' }, pill);
  const btns = new Map<string, HTMLButtonElement>();
  items.forEach(([g, list]) => nav.append(h('div', { class: 'settings-group' }, h('h2', null, g), ...list.map(([k, l]) => {
    const b = h('button', { onclick: () => pick(k) }, h('span', { class: 'si' }, icon(TAB_ICON[k] ?? 'settings', 16)), h('span', null, l));
    btns.set(k, b);
    return b;
  }))));

  // Biển vàng trượt tới mục đang chọn (chỉ bản máy tính; bản điện thoại tô nền trực tiếp)
  const mark = () => {
    btns.forEach((b, k) => b.setAttribute('aria-current', k === tab ? 'page' : 'false'));
    const b = btns.get(tab);
    if (!b) return;
    pill.style.height = `${b.offsetHeight}px`;
    pill.style.transform = `translateY(${b.offsetTop}px)`;
    if (nav.scrollWidth > nav.clientWidth) nav.scrollTo({ left: b.offsetLeft - (nav.clientWidth - b.offsetWidth) / 2, behavior: 'smooth' });
  };

  const render = async (): Promise<Node> => {
    if (tab === 'furnishings') return h('div', { class: 'panel-body' }, roomFurnishings());
    if (tab === 'property') return propertyTab(reload);
    if (tab === 'rates') return ratesTab(reload);
    if (tab === 'utility-mode') return utilityModeTab();
    if (tab === 'services') return servicesTab(reload);
    if (tab === 'custom') return customTab();
    if (tab === 'room-types') return roomTypesTab(reload);
    if (tab === 'equipment') return equipmentTab(reload);
    if (tab === 'repair-prices' && can('LANDLORD')) return repairPricesTab(reload);
    if (tab === 'categories') return categoriesTab(reload);
    if (tab === 'templates') return templatesTab(reload);
    if (tab === 'jobs' && can('LANDLORD')) return jobsTab(reload);
    if (tab === 'backup' && can('LANDLORD')) return backupTab(reload);
    if (tab === 'owners' && can('LANDLORD')) return ownersTab(reload);
    return bankTab(reload);
  };

  // enter = true khi đổi mục (có chuyển động); false khi tải lại sau khi lưu (giữ nguyên chỗ, không chớp)
  let seq = 0;
  const load = async (enter: boolean) => {
    const mine = ++seq;
    body.classList.add('loading');
    const slow = enter ? setTimeout(() => body.replaceChildren(h('div', { class: 'panel-body' }, h('div', { class: 'skel', style: 'height:80px' }))), 200) : 0;
    let node: Node;
    try { node = await render(); } catch (e) { node = emptyState('Chưa tải được', errText(e)); }
    clearTimeout(slow);
    if (mine !== seq) return; // người dùng đã chuyển mục khác trong lúc chờ
    body.classList.remove('loading');
    body.replaceChildren(node);
    if (enter) enterView(body);
  };
  const reload = () => { void load(false); };

  const pick = (k: string) => {
    if (k === tab) return;
    tab = k;
    mark();
    paintHead();
    void load(true);
  };
  const paintHead = () => {
    const cur = all.find(([k]) => k === tab) ?? all[0];
    head.replaceChildren(h('div', { class: 'head-in' }, h('h2', null, cur[1]), h('p', null, cur[2])));
  };

  view.replaceChildren(pageHead('Cài đặt'), h('div', { class: 'settings' }, nav, h('section', { class: 'panel panel-flush' }, head, body)));
  paintHead();
  mark();
  requestAnimationFrame(() => requestAnimationFrame(() => pill.classList.add('ready'))); // lần đầu đặt ngay, không trượt từ góc
  new ResizeObserver(mark).observe(nav); // chữ tải xong hoặc đổi cỡ màn hình thì đặt lại biển
  await load(true);
}

// ------------------------------------------------------------------ đơn giá điện nước
async function ratesTab(reload: () => void): Promise<HTMLElement> {
  const plans = await api.get<Plan[]>('/api/service-rate-plans');
  const today = isoDay();
  const eff = plans.filter((p) => p.effectiveStartDate <= today && (!p.effectiveEndDate || p.effectiveEndDate >= today)).sort((a, b) => b.effectiveStartDate.localeCompare(a.effectiveStartDate))[0];
  return h('div', null,
    h('div', { class: 'toolbar' }, h('p', { class: 'grow' }, eff ? `Đang áp dụng: ${eff.planName}, điện ${money(eff.electricUnitPrice)} ₫/kWh, nước ${money(eff.waterUnitPrice)} ₫/m³.` : 'Chưa có bảng giá nào đang áp dụng, tiền điện nước sẽ bằng 0.'),
      h('button', { class: 'btn', onclick: () => planDialog(null, reload) }, icon('plus', 16), 'Thêm bảng giá')),
    table<Plan>([
      { key: 'n', label: 'Bảng giá', render: (p) => h('b', null, p.planName) },
      { key: 'e', label: 'Điện (₫/kWh)', num: true, render: (p) => money(p.electricUnitPrice) },
      { key: 'w', label: 'Nước (₫/m³)', num: true, render: (p) => money(p.waterUnitPrice) },
      { key: 's', label: 'Áp dụng từ', render: (p) => date(p.effectiveStartDate) },
      { key: 'x', label: 'Đến', render: (p) => (p.effectiveEndDate ? date(p.effectiveEndDate) : 'Không giới hạn') },
      { key: 'a', label: '', render: (p) => h('button', { class: 'btn secondary sm', onclick: () => planDialog(p, reload) }, icon('edit', 14), 'Sửa') },
    ], plans, { empty: emptyState('Chưa có bảng giá', 'Thêm bảng giá điện nước để tính tiền hàng tháng.') }),
  );
}

function planDialog(p: Plan | null, done: () => void): void {
  const d = openDialog(p ? 'Sửa bảng giá' : 'Thêm bảng giá');
  const err = h('div');
  const name = input({ value: p?.planName ?? '', placeholder: 'Ví dụ: Bảng giá 2027' });
  const e = input({ type: 'number', min: '0', step: '0.01', value: String(p?.electricUnitPrice ?? ''), class: 'input num-in' });
  const w = input({ type: 'number', min: '0', step: '0.01', value: String(p?.waterUnitPrice ?? ''), class: 'input num-in' });
  const from = input({ type: 'date', value: p?.effectiveStartDate ?? isoDay() });
  const to = input({ type: 'date', value: p?.effectiveEndDate ?? '' });
  d.body.append(err, field('Tên bảng giá', name), h('div', { class: 'form-grid' }, field('Giá điện (₫/kWh)', e), field('Giá nước (₫/m³)', w), field('Áp dụng từ', from), field('Đến ngày (bỏ trống = không giới hạn)', to)));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (![e, w].every((control) => control.checkValidity())) { err.replaceChildren(formError('Đơn giá điện nước phải là số không âm.')); return; }
    const body = { planName: name.value.trim(), electricUnitPrice: Number(e.value), waterUnitPrice: Number(w.value), effectiveStartDate: from.value, effectiveEndDate: to.value || null };
    try { await (p ? api.put(`/api/service-rate-plans/${p.planId}`, body) : api.post('/api/service-rate-plans', body)); d.close(); toast('Đã lưu bảng giá'); done(); }
    catch (x) { err.replaceChildren(formError(errText(x))); }
  }));
}

// ------------------------------------------------------------------ dịch vụ hàng tháng
async function servicesTab(reload: () => void): Promise<HTMLElement> {
  const list = await api.get<Svc[]>(`/api/property-service-rates?propertyId=${PROPERTY_ID}`);
  return h('div', null,
    h('div', { class: 'toolbar' }, h('p', { class: 'grow muted' }, 'Mỗi dịch vụ cộng vào tiền hàng tháng của từng phòng: cố định mỗi phòng, theo đầu người hoặc theo số xe.'),
      h('button', { class: 'btn', onclick: () => svcDialog(null, reload) }, icon('plus', 16), 'Thêm dịch vụ')),
    table<Svc>([
      { key: 'n', label: 'Dịch vụ', render: (s) => h('b', null, s.serviceName) },
      { key: 't', label: 'Cách tính', render: (s) => CHARGE[s.chargeType] ?? s.chargeType },
      { key: 'p', label: 'Đơn giá (₫)', num: true, render: (s) => money(s.unitPrice) },
      { key: 's', label: 'Trạng thái', render: (s) => (s.active ? h('span', { class: 'st ok' }, icon('check', 14), 'Đang áp dụng') : h('span', { class: 'st off' }, icon('x', 14), 'Đã tắt')) },
      { key: 'a', label: '', render: (s) => h('div', { class: 'row-actions' },
        h('button', { class: 'btn secondary sm', onclick: () => svcDialog(s, reload) }, icon('edit', 14), 'Sửa'),
        h('button', { class: 'btn secondary sm', onclick: async () => {
          if (!await confirmDialog('Xóa dịch vụ',
            `Xóa “${s.serviceName}” khỏi đơn giá dịch vụ của khu trọ. Khoản này không còn được áp dụng khi tính kỳ mới.`,
            'Xóa dịch vụ', true, () => api.del(`/api/property-service-rates/${s.rateId}`))) return;
          toast('Đã xóa dịch vụ'); reload();
        } }, 'Xóa')) },
    ], list, { empty: emptyState('Chưa có dịch vụ', 'Thêm Internet, vệ sinh, gửi xe... để cộng vào tiền hàng tháng.') }),
  );
}

function svcDialog(s: Svc | null, done: () => void): void {
  const d = openDialog(s ? 'Sửa dịch vụ' : 'Thêm dịch vụ');
  const err = h('div');
  const name = input({ value: s?.serviceName ?? '', placeholder: 'Ví dụ: Internet' });
  const type = select(Object.entries(CHARGE).filter(([k]) => k !== 'PER_METER_UNIT').map(([k, l]) => [k, l] as [string, string]), s?.chargeType ?? 'FIXED_ROOM');
  const price = input({ type: 'number', min: '0', step: '0.01', value: String(s?.unitPrice ?? ''), class: 'input num-in' });
  const active = h('input', { type: 'checkbox', checked: s ? s.active : true }) as HTMLInputElement;
  const impact = h('div', { class: 'route-next', style: 'margin:0' }, icon('info', 18), h('p', { style: 'flex:1' }, 'Nhập đơn giá để xem dịch vụ này cộng thêm bao nhiêu mỗi tháng.'));
  const UNIT: Record<string, string> = { FIXED_ROOM: 'phòng', PER_PERSON: 'người (1 người đứng tên + người ở cùng đã khai)', PER_VEHICLE: 'xe đã đăng ký' };
  let timer: number | undefined;
  const preview = () => {
    clearTimeout(timer);
    timer = window.setTimeout(async () => {
      const p = Number(price.value);
      if (!(p >= 0) || price.value === '') return;
      try {
        const r = await api.get<{ rooms: number; units: number; monthlyAmount: number }>(`/api/billing/service-preview?chargeType=${type.value}&unitPrice=${p}`);
        impact.querySelector('p')!.textContent = `Áp dụng cho ${r.units} ${UNIT[type.value] ?? 'đơn vị'} ở ${r.rooms} phòng đang thuê: thêm ${money(r.monthlyAmount)} ₫ mỗi tháng cho cả khu. Chỉ áp dụng cho kỳ tính tiền chưa duyệt (Nháp), kỳ đã duyệt giữ nguyên.`;
      } catch { /* không xem trước được thì thôi */ }
    }, 250);
  };
  type.addEventListener('change', preview);
  price.addEventListener('input', preview);
  if (s) preview();
  d.body.append(err, field('Tên dịch vụ', name), field('Cách tính', type), field('Đơn giá (₫)', price), impact, h('label', { style: 'display:flex;gap:8px;align-items:center;font-weight:500' }, active, 'Đang áp dụng'));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!price.checkValidity()) { err.replaceChildren(formError('Đơn giá dịch vụ phải là số không âm.')); return; }
    const body = { propertyId: PROPERTY_ID, serviceName: name.value.trim(), chargeType: type.value, unitPrice: Number(price.value), active: active.checked, changedByUserId: loadSession()?.userId ?? null };
    try { await (s ? api.put(`/api/property-service-rates/${s.rateId}`, body) : api.post('/api/property-service-rates', body)); d.close(); toast('Đã lưu dịch vụ'); done(); }
    catch (x) { err.replaceChildren(formError(errText(x))); }
  }));
}

// ------------------------------------------------------------------ phụ thu / giảm trừ từng phòng
async function customTab(): Promise<HTMLElement> {
  const { rooms } = await loadLive();
  const holder = h('div');
  const options = rooms.map((r) => roomOption(r));
  const sel = optionPicker(() => options, 'Tìm phòng', options[0]);
  const add = h('button', { class: 'btn', onclick: () => customDialog(Number(sel.value()), null, load) }, icon('plus', 16), 'Thêm khoản');
  const load = async () => {
    const roomId = Number(sel.value());
    add.disabled = !roomId;
    holder.replaceChildren();
    if (!roomId) { holder.append(emptyState('Chọn phòng', 'Tìm phòng để xem các khoản đã thiết lập.')); return; }
    try {
      const list = await api.get<Custom[]>(`/api/room-custom-rates?roomId=${roomId}`);
      if (Number(sel.value()) !== roomId) return;
      holder.replaceChildren(table<Custom>([
        { key: 'n', label: 'Khoản', render: (c) => h('b', null, c.rateName) },
        { key: 'k', label: 'Loại', render: (c) => (c.customPrice < 0 ? h('span', { class: 'st ok' }, 'Giảm trừ') : h('span', { class: 'st warn' }, 'Phụ thu')) },
        { key: 'cycle', label: 'Chu kỳ', render: () => 'Hàng tháng' },
        { key: 'p', label: 'Số tiền (₫)', num: true, render: (c) => money(c.customPrice) },
        { key: 'o', label: 'Ghi chú', render: (c) => c.notes ?? '–' },
        { key: 'a', label: '', render: (c) => h('div', { class: 'row-actions' },
          h('button', { class: 'btn secondary sm', onclick: () => customDialog(roomId, c, load) }, icon('edit', 14), 'Sửa'),
          h('button', { class: 'btn secondary sm', onclick: async () => {
            const code = rooms.find((r) => r.roomId === roomId)?.code ?? `#${roomId}`;
            if (!await confirmDialog('Xóa khoản định kỳ',
              `Xóa “${c.rateName}” (${money(c.customPrice)} ₫) của phòng ${code}. Các kỳ sau sẽ không tính khoản này.`,
              'Xóa khoản định kỳ', true, () => api.del(`/api/room-custom-rates/${c.customRateId}`))) return;
            toast('Đã xóa khoản định kỳ'); void load();
          } }, 'Xóa')) },
      ], list, { empty: emptyState('Phòng này không có phụ thu hay giảm trừ', 'Khoản dương là phụ thu (ví dụ máy lạnh), khoản âm là giảm trừ (ví dụ khuyến mãi). Cộng vào tiền hàng tháng của phòng.') }));
    } catch {
      if (Number(sel.value()) === roomId) holder.replaceChildren(formError('Không tải được phụ thu, giảm trừ.'),
        h('button', { class: 'btn secondary sm', onclick: load }, 'Thử lại'));
    }
  };
  sel.onChange(() => void load());
  void load();
  return h('div', null,
    h('div', { class: 'toolbar' },
      h('a', { class: 'btn secondary sm', href: '#/contracts' }, 'Đến Hợp đồng để ghi khoản phát sinh'),
      h('a', { class: 'btn secondary sm', href: '#/billing' }, 'Đến Tính tiền để thêm khoản một lần')),
    h('div', { class: 'toolbar' }, h('div', { style: 'min-width:240px' }, sel.root), h('span', { class: 'grow' }), add),
    holder);
}

function customDialog(roomId: number, c: Custom | null, done: () => void): void {
  const d = openDialog(c ? 'Sửa khoản' : 'Thêm khoản cho phòng');
  const err = h('div');
  const name = input({ value: c?.rateName ?? '', placeholder: 'Ví dụ: Máy lạnh riêng, Khuyến mãi tháng 12' });
  const price = input({ type: 'number', step: '0.01', value: String(c?.customPrice ?? ''), class: 'input num-in' });
  const notes = input({ value: c?.notes ?? '' });
  d.body.append(err, field('Tên khoản', name), field('Số tiền (₫)', price, 'Số dương là phụ thu, số âm là giảm trừ'), field('Ghi chú', notes));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!price.valueAsNumber || !price.checkValidity()) { err.replaceChildren(formError('Nhập số tiền phụ thu hoặc giảm trừ khác 0.')); return; }
    const body = { roomId, rateName: name.value.trim(), customPrice: Number(price.value), notes: notes.value.trim() || null };
    try { await (c ? api.put(`/api/room-custom-rates/${c.customRateId}`, body) : api.post('/api/room-custom-rates', body)); d.close(); toast('Đã lưu'); done(); }
    catch (x) { err.replaceChildren(formError(errText(x))); }
  }));
}


type Floor = PropertyInfo['floors'][number];

async function propertyTab(reload: () => void): Promise<HTMLElement> {
  const all = await loadProperties();
  const property = all.find((p) => p.propertyId === PROPERTY_ID);
  return h('div', null,
    h('div', { class: 'toolbar' }, h('h3', { class: 'grow' }, `Các khu trọ (${all.length})`),
      can('LANDLORD') ? h('button', { class: 'btn', onclick: () => propertyDialog(null) }, icon('plus', 16), 'Thêm khu trọ') : null),
    table<PropertyInfo>([
      { key: 'n', label: 'Khu trọ', render: (p) => h('span', null, h('b', null, p.propertyName), p.propertyId === PROPERTY_ID ? h('span', { class: 'st ok', style: 'margin-left:8px' }, 'Đang chọn') : null) },
      { key: 'a', label: 'Địa chỉ', render: (p) => p.address },
      { key: 'p', label: 'Hỗ trợ', render: (p) => p.supportPhone ?? '–' },
      { key: 'r', label: 'Số phòng', num: true, render: (p) => String(p.roomCount) },
      { key: 'x', label: '', render: (p) => h('div', { class: 'row-actions' },
        p.propertyId === PROPERTY_ID ? null : h('button', { class: 'btn secondary sm', onclick: () => { setProperty(p.propertyId); location.reload(); } }, 'Chuyển sang khu này'),
        h('button', { class: 'btn secondary sm', onclick: () => propertyDialog(p) }, icon('edit', 14), 'Sửa')) },
    ], all, { empty: emptyState('Chưa có khu trọ', 'Thêm khu trọ đầu tiên để bắt đầu.') }),
    property ? h('div', null,
      h('div', { class: 'toolbar' }, h('h3', { class: 'grow' }, `Các tầng của ${property.propertyName}`),
        h('button', { class: 'btn', onclick: () => floorDialog(undefined, reload) }, icon('plus', 16), 'Thêm tầng')),
      table<Floor>([
        { key: 'number', label: 'Số tầng', render: (f) => String(f.floorNumber) },
        { key: 'name', label: 'Tên tầng', render: (f) => f.floorName },
        { key: 'actions', label: '', render: (f) => h('div', { class: 'row-actions' },
          h('button', { class: 'btn secondary sm', onclick: () => floorDialog(f, reload) }, 'Sửa'),
          h('button', { class: 'btn secondary sm', onclick: async () => {
            if (!await confirmDialog('Xóa tầng',
              `Xóa tầng ${f.floorName} khỏi khu ${property.propertyName}. Tầng này sẽ không còn để chọn khi xếp phòng.`,
              'Xóa tầng', true, () => api.del('/api/chi/floors/' + f.floorId))) return;
            toast('Đã xóa tầng'); reload();
          } }, 'Xóa')) },
      ], property.floors, { empty: emptyState('Chưa có tầng', 'Thêm tầng để xếp phòng theo tầng.') })) : null);
}

/** property = null: thêm khu mới (chỉ chủ trọ). Xong thì tải lại trang để ô chọn khu ở thanh trên cập nhật. */
function propertyDialog(property: PropertyInfo | null): void {
  const d = openDialog(property ? 'Sửa khu trọ' : 'Thêm khu trọ');
  const error = h('div', { role: 'alert' });
  const name = input({ value: property?.propertyName ?? '', required: true, placeholder: 'Ví dụ: Khu trọ Bình An' });
  const address = input({ value: property?.address ?? '', required: true });
  const phone = input({ type: 'tel', value: property?.supportPhone ?? '' });
  const landlordName = input({ value: property?.landlordName ?? '', maxlength: 100 });
  const landlordAddress = input({ value: property?.landlordAddress ?? '', maxlength: 255 });
  const landlordIdentity = input({ value: property?.landlordIdentityNumber ?? '', inputmode: 'numeric', maxlength: 20 });
  const landlordPhone = input({ type: 'tel', value: property?.landlordPhone ?? '', maxlength: 20 });
  const houseRules = h('textarea', { class: 'textarea', maxlength: 4000, rows: 4 }, property?.houseRules ?? '') as HTMLTextAreaElement;
  const electricTerms = input({ value: property?.defaultElectricTerms ?? '', maxlength: 255, placeholder: 'Ví dụ: 3.500 ₫/kWh theo công tơ riêng' });
  const waterTerms = input({ value: property?.defaultWaterTerms ?? '', maxlength: 255, placeholder: 'Ví dụ: 20.000 ₫/m³ theo công tơ riêng' });
  const rentMode = select([
    ['ARREARS', 'Trả sau: tiền phòng và điện nước cùng tháng (cách cũ)'],
    ['ADVANCE', 'Trả trước: tiền phòng tháng này, điện nước tháng trước'],
  ], property?.rentBillingMode ?? 'ADVANCE');
  const refundUnusedRent = h('input', { type: 'checkbox', role: 'switch', checked: property?.refundUnusedRent ?? true }) as HTMLInputElement;
  const save = h('button', { class: 'btn' }, property ? 'Lưu thông tin' : 'Thêm khu trọ');
  d.body.append(error, field('Tên khu trọ', name), field('Địa chỉ khu trọ', address), field('Số điện thoại hỗ trợ', phone),
    field('Cách thu tiền phòng', rentMode),
    field('Hoàn tiền phòng những ngày chưa ở khi trả phòng giữa tháng', refundUnusedRent, 'Áp dụng khi thu tiền phòng trả trước.'),
    field('Họ tên chủ trọ đứng tên hợp đồng', landlordName), field('Địa chỉ bên cho thuê', landlordAddress),
    h('div', { class: 'form-grid' },
      field('CCCD bên cho thuê', landlordIdentity, '9 hoặc 12 chữ số'), field('Số điện thoại bên cho thuê', landlordPhone)),
    field('Nội quy', houseRules),
    field('Điều khoản điện mặc định', electricTerms, 'Hợp đồng mới tự điền câu này, vẫn sửa được từng hợp đồng.'),
    field('Điều khoản nước mặc định', waterTerms, 'Hợp đồng mới tự điền câu này, vẫn sửa được từng hợp đồng.'));
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), save);
  save.addEventListener('click', () => busy(save, async () => {
    if (!name.value.trim() || !address.value.trim()) {
      error.replaceChildren(formError('Nhập tên và địa chỉ khu trọ.'));
      return;
    }
    if (property && (rentMode.value !== property.rentBillingMode || refundUnusedRent.checked !== property.refundUnusedRent)) {
      const messages = [];
      if (rentMode.value !== property.rentBillingMode) {
        messages.push('Cách thu mới áp dụng cho kỳ tính tiền tạo từ nay. Kỳ đã duyệt và hóa đơn đã phát hành giữ nguyên. Kỳ nháp hiện có cần bấm Tính lại trước khi duyệt.');
      }
      if (refundUnusedRent.checked !== property.refundUnusedRent) {
        messages.push('Cài đặt hoàn tiền áp dụng khi tất toán các hồ sơ trả trước chưa ghi nhận chi hoàn.');
      }
      const modeLabel = rentMode.selectedOptions[0]?.textContent ?? rentMode.value;
      messages.unshift(`Khu ${property.propertyName} sẽ dùng cách thu “${modeLabel}” và ${refundUnusedRent.checked ? 'hoàn' : 'không hoàn'} tiền phòng cho các ngày chưa ở.`);
      if (!(await confirmDialog('Xác nhận thay đổi cách thu và hoàn tiền', messages.join(' '), 'Xác nhận thay đổi'))) return;
    }
    const body = {
      propertyName: name.value.trim(), address: address.value.trim(), supportPhone: phone.value.trim(),
      landlordName: landlordName.value.trim(), landlordAddress: landlordAddress.value.trim(),
      landlordIdentityNumber: landlordIdentity.value.trim(), landlordPhone: landlordPhone.value.trim(),
      houseRules: houseRules.value.trim(),
      defaultElectricTerms: electricTerms.value.trim(), defaultWaterTerms: waterTerms.value.trim(),
      rentBillingMode: rentMode.value, refundUnusedRent: refundUnusedRent.checked,
    };
    try {
      if (property) await api.put('/api/chi/properties/' + property.propertyId, body);
      else setProperty((await api.post<PropertyInfo>('/api/chi/properties', body)).propertyId); // chuyển sang khu vừa thêm
      location.reload();
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
}

function floorDialog(floor: Floor | undefined, done: () => void): void {
  const d = openDialog(floor ? 'Sửa tầng' : 'Thêm tầng');
  const error = h('div', { role: 'alert' });
  const number = input({ type: 'number', step: '1', required: true, value: String(floor?.floorNumber ?? '') });
  const name = input({ required: true, value: floor?.floorName ?? '' });
  const save = h('button', { class: 'btn' }, 'Lưu tầng');
  d.body.append(error, field('Số tầng', number), field('Tên tầng', name));
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), save);
  save.addEventListener('click', () => busy(save, async () => {
    if (!number.reportValidity() || !name.value.trim()) {
      error.replaceChildren(formError('Nhập số tầng nguyên và tên tầng.'));
      return;
    }
    const body = { floorNumber: number.valueAsNumber, floorName: name.value.trim() };
    try {
      if (floor) await api.put('/api/chi/floors/' + floor.floorId, body);
      else await api.post('/api/chi/floors', { ...body, propertyId: PROPERTY_ID });
      d.close(); toast('Đã lưu tầng'); done();
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
}

// ------------------------------------------------------------------ loại phòng
async function roomTypesTab(reload: () => void): Promise<HTMLElement> {
  const list = await loadRoomTypes();
  return h('div', null,
    h('div', { class: 'toolbar' }, h('p', { class: 'grow muted' }, 'Giá và tiền cọc mặc định dùng khi lập phòng/hợp đồng mới.'),
      h('button', { class: 'btn', onclick: () => roomTypeDialog(null, reload) }, icon('plus', 16), 'Thêm loại phòng')),
    table<RoomType>([
      { key: 'n', label: 'Tên loại', render: (x) => h('b', null, x.typeName) },
      { key: 'r', label: 'Giá thuê mặc định', num: true, render: (x) => `${money(x.defaultRentPrice)} ₫` },
      { key: 'd', label: 'Cọc mặc định', num: true, render: (x) => `${money(x.defaultDepositAmount)} ₫` },
      { key: 'x', label: 'Mô tả', render: (x) => x.description ?? '–' },
      { key: 'a', label: '', render: (x) => h('div', { class: 'row-actions' },
        h('button', { class: 'btn secondary sm', onclick: () => roomTypeDialog(x, reload) }, icon('edit', 14), 'Sửa'),
        h('button', { class: 'btn secondary sm', onclick: async () => {
          if (!await confirmDialog('Xóa loại phòng', `Xóa “${x.typeName}”. Loại phòng này sẽ không còn để chọn khi thêm hoặc sửa phòng.`,
            'Xóa loại phòng', true, () => api.del(`/api/chi/room-types/${x.roomTypeId}`))) return;
          toast('Đã xóa loại phòng'); reload();
        } }, 'Xóa')) },
    ], list, { empty: emptyState('Chưa có loại phòng', 'Thêm loại phòng để quản lý giá mặc định theo từng kiểu phòng.') }),
  );
}

function roomTypeDialog(x: RoomType | null, done: () => void): void {
  const d = openDialog(x ? 'Sửa loại phòng' : 'Thêm loại phòng');
  const err = h('div');
  const name = input({ value: x?.typeName ?? '', placeholder: 'Ví dụ: Phòng đơn' });
  const rent = input({ type: 'number', min: '0', step: '0.01', value: String(x?.defaultRentPrice ?? ''), class: 'input num-in' });
  const dep = input({ type: 'number', min: '0', step: '0.01', value: String(x?.defaultDepositAmount ?? ''), class: 'input num-in' });
  const desc = input({ value: x?.description ?? '', placeholder: 'Mô tả ngắn' });
  d.body.append(err, h('div', { class: 'form-grid' }, field('Tên loại phòng', name), field('Giá thuê mặc định (₫)', rent), field('Tiền cọc mặc định (₫)', dep)), field('Mô tả', desc));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (![rent, dep].every((control) => control.checkValidity())) { err.replaceChildren(formError('Kiểm tra giá thuê và tiền cọc mặc định.')); return; }
    if (rent.valueAsNumber > 0 && rent.valueAsNumber < 100000) { err.replaceChildren(formError('Giá thuê bằng 0 hoặc từ 100.000 ₫/tháng.')); return; }
    try {
      const body = { propertyId: PROPERTY_ID, typeName: name.value.trim(), description: desc.value.trim() || null, defaultRentPrice: Number(rent.value), defaultDepositAmount: Number(dep.value) };
      await (x ? api.put(`/api/chi/room-types/${x.roomTypeId}`, body) : api.post('/api/chi/room-types', body));
      d.close(); toast('Đã lưu loại phòng'); done();
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

async function bankTab(reload: () => void): Promise<HTMLElement> {
  const list = await api.get<Bank[]>(`/api/properties/${PROPERTY_ID}/bank-accounts`);
  return h('div', null,
    h('div', { class: 'toolbar' }, h('p', { class: 'grow muted' }, 'Tài khoản mặc định được dùng khi tạo mã QR cho người thuê. Tải ảnh QR của ngân hàng để người thuê quét.'),
      h('button', { class: 'btn', onclick: () => bankDialog(null, reload) }, icon('plus', 16), 'Thêm tài khoản')),
    table<Bank>([
      { key: 'b', label: 'Ngân hàng', render: (b) => h('b', null, b.bankName) },
      { key: 'n', label: 'Số tài khoản', render: (b) => b.accountNumber },
      { key: 'h', label: 'Chủ tài khoản', render: (b) => b.accountHolder },
      { key: 'q', label: 'Ảnh QR', render: (b) => (b.qrImageUrl ? h('img', { src: b.qrImageUrl, alt: 'QR', style: 'height:48px;border:1px solid var(--line);border-radius:6px' }) : h('span', { class: 'muted' }, 'Chưa có')) },
      { key: 'd', label: 'Mặc định', render: (b) => (b.isDefault ? h('span', { class: 'st ok' }, icon('check', 14), 'Mặc định') : '') },
      { key: 'a', label: '', render: (b) => bankActions(b, reload) },
    ], list, { empty: emptyState('Chưa có tài khoản ngân hàng', 'Thêm tài khoản để người thuê có nơi chuyển tiền và quét mã QR.') }),
  );
}

function bankActions(b: Bank, reload: () => void): HTMLElement {
  const file = h('input', { type: 'file', accept: 'image/png,image/jpeg,image/webp', hidden: true }) as HTMLInputElement;
  file.addEventListener('change', async () => {
    const f = file.files?.[0];
    if (!f) return;
    file.value = '';
    if (!await confirmDialog('Cập nhật ảnh QR ngân hàng',
      `Dùng tệp “${f.name}” làm ảnh QR cho tài khoản ${b.bankName} ${b.accountNumber} của ${b.accountHolder}. Người thuê có thể sử dụng ảnh này để chuyển tiền.`,
      'Cập nhật ảnh QR', false, () => api.upload(`/api/bank-accounts/${b.bankAccountId}/qr`, f, 'PUT'))) return;
    toast('Đã tải ảnh QR'); reload();
  });
  return h('div', { class: 'row-actions' }, file,
    h('button', { class: 'btn secondary sm', onclick: () => file.click() }, icon('qr', 14), 'Ảnh QR'),
    b.isDefault ? null : h('button', { class: 'btn secondary sm', onclick: async () => {
      if (!await confirmDialog('Đổi tài khoản nhận tiền mặc định',
        `Dùng ${b.bankName} ${b.accountNumber} của ${b.accountHolder} cho các mã QR thanh toán tạo sau thay đổi này.`,
        'Đặt làm mặc định', false, () => api.put(`/api/bank-accounts/${b.bankAccountId}/default`))) return;
      toast('Đã đặt mặc định'); reload();
    } }, 'Đặt mặc định'),
    h('button', { class: 'btn secondary sm', onclick: () => bankDialog(b, reload) }, icon('edit', 14), 'Sửa'),
    h('button', { class: 'btn secondary sm', onclick: async () => {
      if (!await confirmDialog('Ngừng dùng tài khoản',
        `Ngừng dùng ${b.bankName} ${b.accountNumber} của ${b.accountHolder}. Tài khoản này sẽ không được chọn để nhận thanh toán mới.`,
        'Ngừng dùng tài khoản', true, () => api.del(`/api/bank-accounts/${b.bankAccountId}`))) return;
      toast('Đã ngừng dùng'); reload();
    } }, 'Ngừng'));
}

function bankDialog(b: Bank | null, done: () => void): void {
  const d = openDialog(b ? 'Sửa tài khoản ngân hàng' : 'Thêm tài khoản ngân hàng');
  const err = h('div');
  const bank = input({ value: b?.bankName ?? '', placeholder: 'Ví dụ: Vietcombank' });
  const num = input({ value: b?.accountNumber ?? '', inputmode: 'numeric', placeholder: '6 đến 30 chữ số' });
  const holder = input({ value: b?.accountHolder ?? '', placeholder: 'Tên chủ tài khoản, viết hoa không dấu' });
  d.body.append(err, field('Ngân hàng', bank), field('Số tài khoản', num), field('Chủ tài khoản', holder));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    const body = { bankName: bank.value.trim(), accountNumber: num.value.trim(), accountHolder: holder.value.trim() };
    try { await (b ? api.put(`/api/bank-accounts/${b.bankAccountId}`, body) : api.post(`/api/properties/${PROPERTY_ID}/bank-accounts`, body)); d.close(); toast('Đã lưu'); done(); }
    catch (x) { err.replaceChildren(formError(errText(x))); }
  }));
}

