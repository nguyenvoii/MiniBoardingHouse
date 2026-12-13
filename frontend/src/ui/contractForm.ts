import { utilityText } from './utilityConfig';
import './contractForm.css';
import { h } from '../lib/dom';
import { api, errText, PROPERTY_ID } from '../lib/api';
import { isoDay, money } from '../lib/format';
import { field, input, select } from './kit';

/** Một dòng của tờ hợp đồng do máy chủ dựng (cùng nguồn với bản PDF). */
interface PaperBlock { kind: string; lead: string | null; text: string | null; field: string | null; leadRight: string | null; textRight: string | null }
interface PaperDoc { blocks: PaperBlock[] }

export interface ContractPayload {
  roomId: number; tenantId: number | null; templateId: number | null; bookingId: number | null;
  startDate: string; endDate: string; monthlyRentPrice: number; depositAmount: number;
  paymentCycleMonths: number; paymentDueDay: number; lateFeePerDay: number; paymentMethod: string;
  electricUnitPrice: number | null; waterUnitPrice: number | null; rentIncreaseNoticeDays: number;
  handoverElectricMeter: number | null; handoverWaterMeter: number | null;
}

export interface ContractFormOptions {
  roomId: () => number | null;
  tenantId: () => number | null;
  templateId: () => number | null;
  bookingId: () => number | null;
  /** Phòng đã biết lúc mở form (giá thuê và cọc mặc định). */
  room?: { price: number; deposit: number } | null;
  /** split: form và bản xem trước cạnh nhau (hộp thoại rộng); stack: bản xem trước nằm dưới form (chỗ hẹp). */
  layout?: 'split' | 'stack';
}

export interface ContractForm {
  /** Hai cột: bên trái là form, bên phải là bản xem trước hợp đồng. */
  root: HTMLElement;
  /** Chỗ để chèn thêm ô của nơi dùng (chọn phòng, khách, mẫu, giữ chỗ) lên đầu form. */
  top: HTMLElement;
  /** Dòng tóm tắt tiền mỗi tháng, cọc và hóa đơn đầu, đặt ở chân hộp thoại. */
  summary: HTMLElement;
  setRoom: (room: { price: number; deposit: number } | null) => void;
  refresh: () => void;
  collect: () => { payload: ContractPayload } | { error: string; focus?: HTMLElement };
  /** Sau khi lập hợp đồng: ghi nhận cọc nếu đã bật "đã nhận cọc lúc ký". Trả về lỗi (nếu có) để báo người dùng. */
  afterCreate: (contractId: number) => Promise<string | null>;
}

/** Ngày kết thúc = cùng ngày sau m tháng trừ 1 ngày (12 tháng từ 01/01 hết 31/12), không tràn tháng. */
export function addMonths(iso: string, m: number): string {
  const [y, mo, da] = iso.split('-').map(Number);
  const last = new Date(y, mo - 1 + m + 1, 0).getDate();
  const d = new Date(y, mo - 1 + m, Math.min(da, last));
  d.setDate(d.getDate() - 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

const UNIT: Record<string, string> = { FIXED_ROOM: 'phòng', PER_PERSON: 'người', PER_VEHICLE: 'xe', PER_METER_UNIT: 'đơn vị' };
const num = (el: HTMLInputElement): number | null => (el.value.trim() === '' ? null : Number(el.value));

function section(title: string, hint: string | null, ...children: Array<Node | null>): HTMLElement {
  return h('section', { class: 'cf-sec' }, h('h3', null, title), hint ? h('p', { class: 'cf-hint' }, hint) : null, ...children);
}

export function contractForm(opts: ContractFormOptions): ContractForm {
  let roomDefaults = opts.room ?? null;
  const echoes: Array<() => void> = [];
  /** Ô tiền: dưới ô hiện số có dấu chấm ngăn cách (2.800.000 ₫) để khỏi đếm số không. */
  const moneyField = (label: string, el: HTMLInputElement, hint?: string, unit = '₫'): HTMLElement => {
    const echo = h('span', { class: 'cf-echo', 'aria-hidden': 'true' });
    echoes.push(() => {
      const v = el.value.trim() === '' ? null : Number(el.value);
      echo.textContent = v !== null && Number.isFinite(v) && v >= 0 ? `= ${money(v)} ${unit}` : '';
    });
    const f = field(label, el, hint);
    f.insertBefore(echo, f.querySelector('.hint'));
    return f;
  };
  const dirty = new Set<string>(); // ô người dùng đã tự sửa: không ghi đè bằng giá trị mặc định nữa

  const start = input({ type: 'date', value: isoDay(), required: true });
  const term = select([['6', '6 tháng'], ['12', '12 tháng'], ['24', '24 tháng'], ['custom', 'Chọn ngày kết thúc']], '12');
  const end = input({ type: 'date' });
  const endWrap = field('Ngày kết thúc', end);
  endWrap.hidden = true;
  const rent = input({ type: 'number', min: '1', step: '1000', class: 'input num-in', required: true });
  const dep = input({ type: 'number', min: '0', step: '1000', class: 'input num-in', required: true });
  const chips = h('div', { class: 'seg', role: 'group', 'aria-label': 'Chọn nhanh tiền cọc' });
  const received = h('input', { type: 'checkbox', id: 'cf-received' }) as HTMLInputElement;
  const due = input({ type: 'number', min: '1', max: '28', step: '1', value: '5', class: 'input num-in', required: true });
  const method = select([['CASH', 'Tiền mặt'], ['TRANSFER', 'Chuyển khoản'], ['BOTH', 'Cả hai']], 'CASH');
  const late = input({ type: 'number', min: '0', step: '1000', value: '10000', class: 'input num-in' });
  const electric = input({ type: 'number', min: '1', step: '1', class: 'input num-in', required: true, placeholder: 'Ví dụ 3.800' });
  const water = input({ type: 'number', min: '1', step: '1', class: 'input num-in', required: true, placeholder: 'Ví dụ 16.000' });
  const notice = input({ type: 'number', min: '0', max: '365', step: '1', value: '30', class: 'input num-in' });
  const hoElectric = input({ type: 'number', min: '0', step: '1', class: 'input num-in', placeholder: 'Để trống nếu ghi sau' });
  const hoWater = input({ type: 'number', min: '0', step: '1', class: 'input num-in', placeholder: 'Để trống nếu ghi sau' });
  const services = h('div', { class: 'cf-services' }, 'Đang tải dịch vụ…');
  const rateNote = h('p', { class: 'cf-hint', role: 'status' });
  // Cách tính điện nước của phòng đang chọn (theo cấu hình phòng/khu); hợp đồng sẽ chụp đúng cách này lúc lập.
  const modeNote = h('p', { class: 'cf-hint', role: 'status' });
  let modes: { electricMode: string; waterMode: string; waterFixedPrice: number | null } | null = null;
  let modesFor: number | null = null;
  const meteredElectric = () => !modes || modes.electricMode === 'BY_METER';
  const meteredWater = () => !modes || modes.waterMode === 'BY_METER';
  async function loadModes(): Promise<void> {
    const id = opts.roomId();
    if (id === modesFor) return;
    modesFor = id;
    modes = null;
    if (id) {
      try { modes = (await api.get<{ effective: { electricMode: string; waterMode: string; waterFixedPrice: number | null } }>(`/api/rooms/${id}/utility-config`)).effective; }
      catch { modes = null; }
    }
    modeNote.textContent = modes && (!meteredElectric() || !meteredWater())
      ? `Cách tính điện nước của phòng này: ${utilityText(modes)}. Hợp đồng sẽ ghi đúng cách tính này. Đổi ở chi tiết phòng hoặc Cài đặt trước khi lập hợp đồng.`
      : '';
    water.disabled = !meteredWater();
  }

  const top = h('div', { class: 'cf-top' });
  const summary = h('div', { class: 'cf-summary', 'aria-live': 'polite' });
  const paper = h('div', { class: 'paper', tabindex: '0', 'aria-label': 'Bản xem trước hợp đồng' });
  const previewState = h('p', { class: 'cf-hint', role: 'status' });

  const endDate = (): string => (term.value === 'custom' ? end.value : start.value ? addMonths(start.value, Number(term.value)) : '');

  // ---- bản xem trước ----
  let timer: number | undefined;
  let serial = 0;
  const lenient = () => ({
    roomId: opts.roomId(), tenantId: opts.tenantId(), templateId: opts.templateId(),
    startDate: start.value || null, endDate: endDate() || null,
    monthlyRentPrice: num(rent), depositAmount: num(dep), paymentDueDay: num(due), lateFeePerDay: num(late),
    paymentMethod: method.value, electricUnitPrice: num(electric), waterUnitPrice: num(water),
    rentIncreaseNoticeDays: num(notice), handoverElectricMeter: num(hoElectric), handoverWaterMeter: num(hoWater),
  });
  const render = (doc: PaperDoc, flash: string | null) => {
    const nodes: Node[] = [];
    for (const b of doc.blocks) {
      const mark = (el: HTMLElement) => { if (b.field) el.dataset.field = b.field; return el; };
      switch (b.kind) {
        case 'NATIONAL_HEADER': nodes.push(h('div', { class: 'p-nation' }, h('b', null, 'CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM'), h('b', { class: 'p-motto' }, 'Độc lập – Tự do – Hạnh phúc'))); break;
        case 'TITLE': nodes.push(h('h4', { class: 'p-title' }, b.text)); break;
        case 'SUBTITLE': nodes.push(h('p', { class: 'p-sub' }, b.text)); break;
        case 'HEADING': nodes.push(h('h5', { class: 'p-heading' }, b.text)); break;
        case 'PARTY': nodes.push(h('p', { class: 'p-party' }, b.text)); break;
        case 'CLAUSE': nodes.push(mark(h('p', { class: 'p-line' }, h('b', null, `${b.lead ?? ''} `), b.text))); break;
        case 'BULLET': nodes.push(mark(h('p', { class: 'p-line p-bullet' }, `– ${b.text ?? ''}`))); break;
        case 'NOTE': nodes.push(h('p', { class: 'p-line p-note' }, b.text)); break;
        case 'SIGNATURES': nodes.push(h('div', { class: 'p-sign' },
          h('div', null, h('b', null, b.lead), h('i', null, '(Ký, ghi rõ họ tên)'), h('b', { class: 'p-name' }, b.text)),
          h('div', null, h('b', null, b.leadRight), h('i', null, '(Ký, ghi rõ họ tên)'), h('b', { class: 'p-name' }, b.textRight)))); break;
        default: nodes.push(mark(h('p', { class: 'p-line' }, b.text)));
      }
    }
    paper.replaceChildren(...nodes);
    if (flash) {
      const hit = [...paper.querySelectorAll<HTMLElement>(`[data-field="${flash}"]`)];
      hit.forEach((el) => el.classList.add('flash'));
      hit[0]?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
      setTimeout(() => hit.forEach((el) => el.classList.remove('flash')), 1400);
    }
  };
  const loadPreview = async (flash: string | null) => {
    if (!opts.roomId()) {
      paper.replaceChildren(h('p', { class: 'cf-empty' }, 'Chọn phòng ở bên trái, tờ hợp đồng sẽ hiện ở đây và đổi theo từng ô bạn nhập.'));
      previewState.textContent = '';
      return;
    }
    const mine = ++serial;
    previewState.textContent = 'Đang cập nhật bản xem trước…';
    try {
      const doc = await api.post<PaperDoc>('/api/contracts/preview', lenient());
      if (mine !== serial) return;
      previewState.textContent = '';
      render(doc, flash);
    } catch (e) {
      if (mine !== serial) return;
      previewState.replaceChildren(h('span', null, `Chưa xem trước được: ${errText(e)} `),
        h('button', { class: 'btn secondary sm', type: 'button', onclick: () => void loadPreview(null) }, 'Thử lại'));
    }
  };
  const schedule = (flash: string | null = null) => {
    echoes.forEach((paint) => paint());
    paintSummary();
    window.clearTimeout(timer);
    timer = window.setTimeout(() => void loadPreview(flash), 350);
  };

  // ---- tóm tắt tiền ----
  function paintSummary(): void {
    const r = num(rent) ?? 0;
    const d = num(dep) ?? 0;
    if (!(r > 0)) { summary.replaceChildren(h('span', null, 'Chọn phòng để tính tiền thuê và tiền cọc.')); return; }
    const lines: Array<string | Node> = [h('span', null, `Mỗi tháng ${money(r)} ₫ · cọc ${money(d)} ₫`)];
    if (start.value && r > 0) {
      const [y, mo, da] = start.value.split('-').map(Number);
      const len = new Date(y, mo, 0).getDate();
      const days = len - da + 1;
      lines.push(h('span', { class: 'cf-first' }, days >= len
        ? `Tháng đầu: đủ tháng ${String(mo).padStart(2, '0')}/${y}, tiền phòng ${money(r)} ₫`
        : `Tháng đầu: ${String(mo).padStart(2, '0')}/${y}, ở ${days}/${len} ngày, tiền phòng ${money(Math.round((r * days) / len))} ₫`));
    }
    summary.replaceChildren(...lines);
  }

  // ---- cọc nhanh ----
  const chipButtons: Array<{ months: number; btn: HTMLButtonElement }> = [];
  for (const [months, label] of [[1, 'Cọc 1 tháng'], [2, 'Cọc 2 tháng'], [3, 'Cọc 3 tháng'], [0, 'Không cọc']] as Array<[number, string]>) {
    const btn = h('button', { type: 'button', 'aria-pressed': 'false' }, label) as HTMLButtonElement;
    btn.addEventListener('click', () => {
      dirty.add('dep');
      dep.value = String(Math.round((num(rent) ?? 0) * months));
      syncChips();
      schedule('deposit');
    });
    chipButtons.push({ months, btn });
    chips.append(btn);
  }
  function syncChips(): void {
    const r = num(rent) ?? 0;
    const d = num(dep);
    for (const { months, btn } of chipButtons) btn.setAttribute('aria-pressed', String(d !== null && r > 0 && d === Math.round(r * months)));
  }

  // ---- giá trị mặc định ----
  function applyRoomDefaults(): void {
    if (roomDefaults) {
      if (!dirty.has('rent')) rent.value = String(roomDefaults.price);
      if (!dirty.has('dep')) dep.value = String(roomDefaults.deposit);
    }
    syncChips();
  }
  let ratesFor = '';
  async function loadRates(): Promise<void> {
    if (!start.value || ratesFor === start.value) return;
    ratesFor = start.value;
    try {
      const plan = await api.get<{ electricUnitPrice: number; waterUnitPrice: number } | null>(`/api/service-rate-plans/effective?date=${start.value}`);
      if (plan) {
        if (!dirty.has('electric')) electric.value = String(plan.electricUnitPrice);
        if (!dirty.has('water')) water.value = String(plan.waterUnitPrice);
        rateNote.textContent = 'Đã điền sẵn từ bảng giá của khu trọ. Bạn có thể sửa riêng cho hợp đồng này.';
      } else {
        rateNote.textContent = 'Khu trọ chưa có bảng giá điện nước. Nhập giá ở hai ô trên, hoặc khai bảng giá ở Cài đặt → Đơn giá điện nước.';
      }
    } catch {
      rateNote.textContent = 'Chưa tải được bảng giá của khu trọ. Nhập giá điện, nước ở hai ô trên.';
    }
    schedule();
  }
  void api.get<Array<{ serviceName: string; chargeType: string; unitPrice: number; active: boolean }>>(`/api/property-service-rates?propertyId=${PROPERTY_ID}`).then((list) => {
    const on = list.filter((x) => x.active);
    services.replaceChildren(on.length
      ? h('ul', null, ...on.map((x) => h('li', null, `${x.serviceName}: ${money(x.unitPrice)} ₫/${UNIT[x.chargeType] ?? 'đơn vị'}/tháng`)))
      : h('span', null, 'Khu trọ chưa có dịch vụ hàng tháng nào.'));
  }).catch(() => services.replaceChildren('Chưa tải được dịch vụ của khu trọ.'));

  // ---- gắn sự kiện ----
  const bind = (el: HTMLElement, key: string, previewKey: string | null, mark = true) => {
    el.addEventListener('input', () => {
      if (mark) dirty.add(key);
      if (key === 'rent' || key === 'dep') syncChips();
      schedule(previewKey);
    });
  };
  bind(rent, 'rent', 'rent'); bind(dep, 'dep', 'deposit'); bind(due, 'due', 'due', false); bind(method, 'method', 'method', false);
  bind(late, 'late', 'late', false); bind(electric, 'electric', 'electric'); bind(water, 'water', 'water');
  bind(notice, 'notice', 'notice', false); bind(hoElectric, 'hoE', 'handoverElectric', false); bind(hoWater, 'hoW', 'handoverElectric', false);
  bind(end, 'end', 'end', false);
  start.addEventListener('input', () => { void loadRates(); schedule('start'); });
  term.addEventListener('change', () => { endWrap.hidden = term.value !== 'custom'; schedule('end'); });

  const root = h('div', { class: `cf ${opts.layout === 'stack' ? 'cf-stack' : ''}` },
    h('div', { class: 'cf-form' },
      top,
      section('Thời hạn thuê', null,
        h('div', { class: 'cf-row' }, field('Ngày bắt đầu', start), field('Thời hạn', term)), endWrap),
      section('Tiền thuê và tiền cọc', null,
        moneyField('Giá thuê (₫/tháng)', rent),
        h('div', { class: 'field' }, h('label', null, 'Tiền cọc'), chips),
        moneyField('Số tiền cọc (₫)', dep, 'Nhập 0 nếu không thu cọc.'),
        h('label', { class: 'cf-check', for: 'cf-received' }, received,
          h('span', null, h('b', null, 'Đã nhận đủ tiền cọc lúc ký'), h('small', null, 'Bật nếu bạn đã cầm tiền cọc. Hệ thống sẽ lập phiếu thu cọc ngay sau khi lập hợp đồng. Để tắt thì thu ở bước bàn giao phòng.')))),
      section('Điện, nước', 'Tính theo chỉ số công tơ của phòng. Giá không được vượt mức quy định của pháp luật (Thông tư 60/2025 của Bộ Công Thương).',
        h('div', { class: 'cf-row' }, moneyField('Đơn giá điện (₫/kWh)', electric, undefined, '₫/kWh'), moneyField('Đơn giá nước (₫/m³)', water, undefined, '₫/m³')), rateNote, modeNote,
        h('div', { class: 'cf-row' }, field('Chỉ số điện lúc bàn giao', hoElectric), field('Chỉ số nước lúc bàn giao', hoWater)),
        h('p', { class: 'cf-hint' }, 'Đọc đồng hồ ngay lúc giao phòng và ghi vào đây. Có thể để trống và ghi ở bước nhận phòng.')),
      section('Thanh toán', null,
        h('div', { class: 'cf-row' }, field('Hạn đóng tiền hằng tháng (ngày)', due, 'Từ 1 đến 28.'), field('Phương thức thanh toán', method)),
        h('div', { class: 'cf-row' }, moneyField('Phạt chậm hạn (₫/ngày)', late, 'Nhập 0 nếu không phạt.', '₫/ngày'), field('Báo trước khi tăng giá (ngày)', notice, 'Thường là 30 ngày. Ghi vào Điều 2.'))),
      section('Dịch vụ hàng tháng', 'Tự cộng vào tiền hàng tháng, tính theo số người hoặc số xe thực tế. Sửa ở Cài đặt → Dịch vụ hàng tháng.', services)),
    h('aside', { class: 'cf-preview', 'aria-label': 'Xem trước hợp đồng' },
      h('div', { class: 'cf-preview-head' }, h('h3', null, 'Xem trước hợp đồng'), previewState), paper));

  const form: ContractForm = {
    root, top, summary,
    setRoom(room) { roomDefaults = room; applyRoomDefaults(); void loadModes(); schedule(); },
    refresh: () => { paintSummary(); void loadPreview(null); },
    collect() {
      const fail = (error: string, focus?: HTMLElement) => ({ error, focus });
      const roomId = opts.roomId();
      if (!roomId) return fail('Chưa chọn phòng. Chọn một phòng trống ở ô Phòng.');
      if (!start.value) return fail('Chưa chọn ngày bắt đầu thuê. Chọn ngày ở mục Thời hạn thuê.', start);
      const stop = endDate();
      if (!stop) return fail('Chưa chọn ngày kết thúc. Chọn ngày ở ô Ngày kết thúc, hoặc chọn thời hạn 6, 12, 24 tháng.', end);
      if (stop <= start.value) return fail('Ngày kết thúc phải sau ngày bắt đầu. Chọn ngày kết thúc muộn hơn hoặc chọn thời hạn dài hơn.', term);
      const r = num(rent);
      if (r === null || !(r > 0)) return fail('Giá thuê phải lớn hơn 0. Nhập số tiền thuê mỗi tháng vào ô Giá thuê.', rent);
      const d = num(dep);
      if (d === null || d < 0) return fail('Tiền cọc không được để trống hoặc âm. Nhập 0 nếu không thu cọc.', dep);
      const dueDay = num(due);
      if (dueDay === null || !Number.isInteger(dueDay) || dueDay < 1 || dueDay > 28) return fail('Hạn đóng tiền phải là ngày từ 1 đến 28 của tháng. Sửa ở ô Hạn đóng tiền hằng tháng.', due);
      const e = num(electric);
      if (meteredElectric() && (e === null || !(e > 0))) return fail('Chưa có đơn giá điện. Nhập số đồng/kWh vào ô Đơn giá điện (ví dụ 3.800), hoặc khai bảng giá ở Cài đặt → Đơn giá điện nước.', electric);
      const w = num(water);
      if (meteredWater() && (w === null || !(w > 0))) return fail('Chưa có đơn giá nước. Nhập số đồng/m³ vào ô Đơn giá nước (ví dụ 16.000), hoặc khai bảng giá ở Cài đặt → Đơn giá điện nước.', water);
      const n = num(notice);
      if (n === null || !Number.isInteger(n) || n < 0 || n > 365) return fail('Số ngày báo trước khi tăng giá phải từ 0 đến 365 (thường là 30). Sửa ở ô Báo trước khi tăng giá.', notice);
      const meters = [[hoElectric, 'điện'], [hoWater, 'nước']] as Array<[HTMLInputElement, string]>;
      for (const [el, name] of meters) {
        const v = num(el);
        if (v !== null && (!Number.isInteger(v) || v < 0)) return fail(`Chỉ số ${name} lúc bàn giao phải là số nguyên từ 0 trở lên. Đọc lại đồng hồ hoặc để trống ô này.`, el);
      }
      const lateFee = num(late) ?? 0;
      if (lateFee < 0) return fail('Phạt chậm hạn không được âm. Nhập 0 nếu không phạt.', late);
      return {
        payload: {
          roomId, tenantId: opts.tenantId(), templateId: opts.templateId(), bookingId: opts.bookingId(),
          startDate: start.value, endDate: stop, monthlyRentPrice: r, depositAmount: d,
          paymentCycleMonths: 1, paymentDueDay: dueDay, lateFeePerDay: lateFee, paymentMethod: method.value,
          electricUnitPrice: e, waterUnitPrice: w, rentIncreaseNoticeDays: n,
          handoverElectricMeter: num(hoElectric), handoverWaterMeter: num(hoWater),
        },
      };
    },
    async afterCreate(contractId) {
      const amount = num(dep) ?? 0;
      if (!received.checked || amount <= 0) return null;
      try {
        await api.post(`/api/contracts/${contractId}/deposit`, { amount });
        return null;
      } catch (e) {
        return `Hợp đồng đã lập nhưng chưa ghi nhận được tiền cọc (${errText(e)}). Thu cọc lại ở bước bàn giao phòng.`;
      }
    },
  };
  applyRoomDefaults();
  echoes.forEach((paint) => paint());
  paintSummary();
  void loadRates();
  void loadModes();
  void loadPreview(null);
  return form;
}
