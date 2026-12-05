import { optionPicker, roomOption } from '../ui/roomPicker';
import { contractTemplateField } from './contractTemplates';
import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText } from '../lib/api';
import { money, isoDay, date } from '../lib/format';
import { loadLive } from '../data/live';
import { tenantPicker } from '../ui/tenantPicker';
import type { Contract } from '../data/types';
import { card, dl, field, formError, input, pageHead, plate, select, searchablePicker, toast } from '../ui/kit';
import { addTenant, showPassword } from './tenants';
import { signPad } from './contracts';
import { primaryResidenceBox, primaryResidences, residentsBox, tempBadge, vehiclesBox, type Resident, type TempResidencePerson } from '../ui/occupancy';

const STEPS = ['Chọn khách thuê', 'Lập hợp đồng', 'Bàn giao phòng', 'Thu cọc và cấp tài khoản'];
type MeterReference = { value: number; recordedOn: string | null; source: 'READING' | 'CHECKOUT' | 'CHECKIN' | 'REPLACEMENT' | 'INITIAL' };
type RoomMeters = { electric: MeterReference; water: MeterReference };
const today = () => isoDay();
/** Ngày kết thúc = cùng ngày sau m tháng trừ 1 ngày (12 tháng từ 01/01 hết 31/12), không tràn tháng (31/08 + 6 tháng ra 28/02). */
const addMonths = (iso: string, m: number): string => {
  const [y, mo, da] = iso.split('-').map(Number);
  const last = new Date(y, mo - 1 + m + 1, 0).getDate();
  const d = new Date(y, mo - 1 + m, Math.min(da, last));
  d.setDate(d.getDate() - 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};

interface State {
  step: number;
  tenantId: number | null; tenantName: string; tenantPhone: string;
  roomId: number | null; roomCode: string;
  contract: Contract | null;
  handedOver: boolean;
  depositPaid: boolean; depositCollected: number; signed: boolean; accountDone: boolean;
  accountLocked: boolean;
  progressLoadFailed: boolean;
}

export async function checkinPage(view: HTMLElement, _p: Record<string, string>, query: URLSearchParams): Promise<void> {
  const live = await loadLive();
  const st: State = {
    step: 0, tenantId: null, tenantName: '', tenantPhone: '', roomId: null, roomCode: '', contract: null,
    handedOver: false, depositPaid: false, depositCollected: 0, signed: false, accountDone: false, accountLocked: false,
    progressLoadFailed: false,
  };
  const preTenant = Number(query.get('tenant')) || null;
  const preRoom = Number(query.get('room')) || null;
  const preContract = Number(query.get('contract')) || null;

  const pick = async (id: number): Promise<boolean> => {
    try {
      const t = await api.get<{ tenantId: number; fullName: string; phoneNumber: string }>(`/api/chi/tenants/${id}`);
      st.tenantId = t.tenantId; st.tenantName = t.fullName; st.tenantPhone = t.phoneNumber;
      return true;
    } catch (e) { toast(errText(e), 'err'); return false; }
  };
  if (preTenant && !preContract) await pick(preTenant);
  if (preRoom) { const r = live.rooms.find((x) => x.roomId === preRoom); if (r) { st.roomId = r.roomId; st.roomCode = r.code; } }
  if (preContract) {
    const c = await api.get<{ contract: Contract }>(`/api/contracts/${preContract}`).then((r) => r.contract).catch(() => null);
    if (!c) { view.replaceChildren(formError('Không tải được hợp đồng.'), h('button', { class: 'btn secondary sm', onclick: () => checkinPage(view, _p, query) }, 'Thử lại')); return; }
    if (['ACTIVE', 'EXPIRING_SOON', 'EXPIRED'].includes(c.status)) {
      st.contract = c; st.tenantId = c.tenantId; st.tenantName = c.tenantName; st.roomId = c.roomId; st.roomCode = c.roomCode;
      await loadProgress();
    }
  } else if (st.tenantId) st.step = 1;

  /** Hợp đồng đã lập từ trước: xem đã làm tới đâu (biên bản, cọc, ký, tài khoản) để tiếp tục đúng chỗ. */
  async function loadProgress(): Promise<void> {
    const c = st.contract;
    if (!c) return;
    const [dep, ins, acct] = await Promise.allSettled([
      api.get<{ collected: number; remaining: number; paidInFull?: boolean }>(`/api/contracts/${c.contractId}/deposit`),
      api.get<Array<{ contractId: number | null }>>(`/api/chi/checkin-inspections?roomId=${c.roomId}`),
      api.get<{ exists: boolean; phoneNumber: string | null; status: string | null }>(`/api/tenants/${c.tenantId}/account`),
    ]);
    st.progressLoadFailed = [dep, ins, acct].some((r) => r.status === 'rejected');
    const depValue = dep.status === 'fulfilled' ? dep.value : null;
    const insValue = ins.status === 'fulfilled' ? ins.value : [];
    const acctValue = acct.status === 'fulfilled' ? acct.value : null;
    st.depositCollected = depValue?.collected ?? 0;
    st.depositPaid = c.depositAmount <= 0 || (!!depValue && (depValue.paidInFull ?? depValue.remaining <= 0));
    st.handedOver = insValue.some((x) => x.contractId === c.contractId);
    st.signed = !!c.digitalSignatureUrl;
    st.accountDone = !!acctValue?.exists;
    st.accountLocked = acctValue?.status === 'LOCKED';
    st.tenantPhone = acctValue?.phoneNumber ?? st.tenantPhone;
    st.step = st.handedOver ? 3 : 2;
  }

  const body = h('div', { class: 'stack', style: 'gap:16px' });
  const side = h('aside', { class: 'sum' });
  let primary: TempResidencePerson | null = null;
  let roommates: Resident[] | null = null;
  const updateResidenceSummary = () => side.replaceChildren(summary());
  const pendingCount = () => primary && roommates
    ? Number(primary.residence.status === 'PENDING') + roommates.filter((r) => r.tempResidence.status === 'PENDING').length
    : null;

  const stepsEl = h('ol', { class: 'steps', 'aria-label': 'Các bước nhận khách' });

  const paint = () => {
    stepsEl.replaceChildren(...STEPS.map((s, i) => h('li', { class: i < st.step ? 'done' : i === st.step ? 'now' : '', 'aria-current': i === st.step ? 'step' : null },
      h('span', { class: 'n' }, i < st.step ? icon('check', 12) : String(i + 1)), s)));
    body.replaceChildren(st.progressLoadFailed ? progressError() : [step1, step2, step3, step4, completed][st.step]());
    if (st.step === 0 && !st.contract) body.append(resumeList());
    side.replaceChildren(summary());
  };
  const go = (n: number) => { st.step = n; paint(); window.scrollTo({ top: 0 }); };

  const checklistStatus = () => [
    ['Lập hợp đồng', !!st.contract], ['Bàn giao phòng', st.handedOver],
    ['Thu đủ cọc', st.contract?.depositAmount === 0 ? null : st.depositPaid],
    ['Khách ký hợp đồng', st.signed], ['Cấp tài khoản', st.accountDone],
  ] as const;
  const nextAction = () => {
    if (st.progressLoadFailed) return 'Tải lại tiến độ';
    if (!st.tenantId) return 'Chọn hoặc thêm khách thuê';
    if (!st.contract) return 'Chọn phòng trống và lập hợp đồng';
    if (!st.handedOver) return 'Kiểm tra phòng cùng khách và lưu biên bản';
    if (!st.depositPaid) return `Thu phần cọc còn thiếu (${money(st.contract.depositAmount - st.depositCollected)} ₫)`;
    if (st.step !== 4) return 'Chọn Hoàn tất nhận phòng. Có thể ký và cấp tài khoản ngay hoặc làm sau.';
    if (!st.signed) return 'Có thể ký bổ sung ở mục Hợp đồng';
    if (!st.accountDone || st.accountLocked) return 'Kiểm tra tài khoản ở mục Khách hàng';
    return 'Bàn giao thông tin đăng nhập cho khách';
  };
  function progressError(): HTMLElement {
    const retry = h('button', { class: 'btn', onclick: () => busy(retry, async () => { await loadProgress(); paint(); }) }, 'Tải lại tiến độ');
    return card('Tiếp tục hồ sơ', [formError('Không thể kiểm tra tiến độ nhận phòng. Tải lại trước khi tiếp tục.'), retry]);
  }

  function resumeList(): HTMLElement {
    const contracts = [...live.contracts].sort((a, b) => b.contractId - a.contractId);
    const picker = searchablePicker(contracts.map((c) => [String(c.contractId), `${c.roomCode} · ${c.tenantName} · ${c.contractCode}`]), '', { label: 'Tìm hồ sơ đã lập' });
    return card('Tiếp tục hồ sơ đã lập', [
      preContract ? formError('Không mở được hợp đồng này. Chọn một hồ sơ trong danh sách hoặc tải lại trang.') : null,
      contracts.length ? h('p', { class: 'muted' }, 'Tìm theo phòng, tên khách hoặc mã hợp đồng. Hồ sơ sẽ mở ở bước còn thiếu.')
        : h('p', { class: 'muted' }, 'Danh sách hiện chưa có hồ sơ để mở.'),
      contracts.length ? field('Hồ sơ', picker.root) : null,
      contracts.length ? h('button', { class: 'btn secondary', onclick: () => {
        if (picker.value()) window.location.hash = `/checkin?contract=${picker.value()}`;
        else toast('Chọn hồ sơ cần mở', 'err');
      } }, 'Mở hồ sơ') : null,
    ].filter((node): node is HTMLElement => node !== null));
  }

  const summary = () => card('Hồ sơ nhận phòng', [
    dl([
      ['Khách hàng', st.tenantId ? h('b', null, st.tenantName) : '–'],
      ['Điện thoại', st.tenantPhone || '–'],
      ['Phòng', st.roomCode ? plate(st.roomCode) : '–'],
      ['Hợp đồng', st.contract ? st.contract.contractCode : 'Chưa lập'],
      ['Tiền cọc', st.contract ? `${money(st.contract.depositAmount)} ₫` : '–'],
      ['Giá thuê', st.contract ? `${money(st.contract.monthlyRentPrice)} ₫/tháng` : '–'],
    ]),
    h('ul', { class: 'checklist', style: 'list-style:none;margin:12px 0 0;padding:0;display:grid;gap:6px' },
      ...checklistStatus().map(([label, ok], i) => {
        const unknown = st.progressLoadFailed && i > 0 && i !== 3 && ok !== null;
        return h('li', { style: 'display:flex;gap:8px;align-items:center' }, icon(ok && !unknown ? 'check' : 'clock', 14),
          `${label} · ${unknown ? 'Chưa xác minh' : i === 4 && st.accountLocked ? 'Đã cấp, đang khóa' : ok === null ? 'Không cần' : ok ? 'Đã xong' : 'Chưa xong'}`);
      }),
      h('li', { style: 'display:flex;gap:8px;align-items:center' }, icon(pendingCount() === 0 ? 'check' : 'clock', 14),
        `Khai báo tạm trú · ${pendingCount() === null ? 'Kiểm tra ở bước 4' : pendingCount() === 0 ? 'Đã cập nhật đủ' : `Còn ${pendingCount()} người chưa khai`}`)),
    h('p', { class: 'muted' }, h('b', null, 'Việc tiếp theo. '), nextAction()),
    st.contract ? h('p', { class: 'muted' }, 'Có thể rời màn hình và mở lại hồ sơ. Dữ liệu đã lưu vẫn được giữ.') : null,
    st.contract ? h('a', { href: '#/checkin' }, 'Về danh sách hồ sơ') : null,
  ].filter(Boolean) as Node[]);

  // ---- Bước 1: chọn hoặc thêm khách ----
  function step1(): HTMLElement {
    if (st.contract) return doneBox('Đã chọn khách thuê', st.tenantName, 1, 'Xem hợp đồng');
    const picker = tenantPicker({ available: true });
    const next = h('button', { class: 'btn' }, 'Chọn khách và tiếp tục', icon('right', 16));
    next.addEventListener('click', () => busy(next, async () => {
      if (!picker.value()) { toast('Hãy chọn khách hoặc thêm khách mới', 'err'); return; }
      if (await pick(Number(picker.value()))) go(1);
    }));
    return card('1. Chọn khách thuê', [
      h('p', { class: 'muted' }, 'Bắt buộc. Chủ trọ hoặc quản lý chọn khách chưa thuê phòng. Nếu là khách mới, chuẩn bị họ tên, số điện thoại và CCCD để tạo hồ sơ.'),
      st.tenantId ? h('p', null, `Đang chọn ${st.tenantName}`, ' ', h('button', { class: 'btn secondary sm', onclick: () => go(1) }, 'Dùng khách này')) : null,
      field('Khách hàng', picker.root),
      h('div', { class: 'row', style: 'display:flex;gap:10px;flex-wrap:wrap' },
        h('button', { class: 'btn secondary', onclick: () => addTenant((c) => {
          if (!c) return;
          void pick(c.tenantId).then((ok) => { if (ok) go(1); });
        }) }, icon('plus', 16), 'Thêm khách mới'), next),
    ].filter((node): node is HTMLElement => node !== null));
  }

  // ---- Bước 2: phòng và hợp đồng ----
  function step2(): HTMLElement {
    if (st.contract) return doneBox('Đã lập hợp đồng ' + st.contract.contractCode, `Phòng ${st.roomCode} đã chuyển sang Đang thuê.`, 2, st.handedOver ? 'Xem bàn giao' : 'Bàn giao phòng');
    const err = h('div');
    const start = input({ type: 'date', value: today() });
    const months = select([['6', '6 tháng'], ['12', '12 tháng'], ['24', '24 tháng']], '12');
    const rent = input({ type: 'number', min: '0', step: '0.01', class: 'input num-in' });
    const dep = input({ type: 'number', min: '0', step: '0.01', class: 'input num-in' });
    const cycle = select([['1', 'Mỗi tháng']]); // hóa đơn luôn lập theo tháng
    const due = input({ type: 'number', min: '1', max: '28', step: '1', required: true, value: '5', class: 'input num-in' });
    const late = input({ type: 'number', min: '0', step: '0.01', value: '10000', class: 'input num-in' });
    const info = h('p', { class: 'muted' });
    // giữ chỗ đã duyệt đúng phòng và khách: chọn thì tiền giữ chỗ thành tiền cọc
    const template = contractTemplateField();
    const booking = select([['', 'Không gắn giữ chỗ']], '');
    type Bk = { bookingId: number; roomId: number; tenantId: number; depositPaid: number | null };
    let bookings: Bk[] | null = null;
    const options = () => live.rooms.filter((r) => r.status === 'VACANT' && (!r.holdUntil || bookings?.some((b) => b.roomId === r.roomId && b.tenantId === st.tenantId)))
      .map((r) => roomOption(r, money(r.price) + ' ₫/tháng'));
    const roomPicker = optionPicker(options, 'Tìm phòng', options().find(([id]) => Number(id) === st.roomId));
    const bookingStatus = h('div');
    const syncBooking = () => {
      const fit = (bookings ?? []).filter((b) => b.roomId === Number(roomPicker.value()) && b.tenantId === st.tenantId);
      booking.replaceChildren(...[['', !bookings ? 'Đang tải giữ chỗ' : fit.length ? 'Không gắn giữ chỗ' : 'Không có giữ chỗ đã duyệt cho phòng và khách này'], ...fit.map((b) => [String(b.bookingId), `Giữ chỗ #${b.bookingId}${b.depositPaid ? ` · đã giữ ${money(b.depositPaid)} ₫` : ''}`])].map(([v, l]) => h('option', { value: v }, l)));
    };
    const loadBookings = async () => {
      try { bookings = await api.get<Bk[]>('/api/chi/bookings?status=APPROVED'); syncBooking(); bookingStatus.replaceChildren(); }
      catch { booking.replaceChildren(h('option', { value: '' }, 'Không tải được giữ chỗ')); bookingStatus.replaceChildren(formError('Không tải được danh sách giữ chỗ.'), h('button', { class: 'btn secondary sm', onclick: loadBookings }, 'Thử lại')); }
    };
    syncBooking();
    void loadBookings();
    const onRoom = () => {
      const r = live.rooms.find((x) => String(x.roomId) === roomPicker.value());
      if (r) { rent.value = String(r.price); dep.value = String(r.deposit); info.textContent = `Phòng ${r.code}: ${r.area} m², tối đa ${r.maxPeople} người. Có thể điều chỉnh giá và cọc cho hợp đồng này.`; } else info.textContent = '';
    };
    roomPicker.onChange(() => { syncBooking(); onRoom(); }); onRoom();
    const ok = h('button', { class: 'btn' }, 'Lập hợp đồng và tiếp tục');
    const back = h('button', { class: 'btn secondary', onclick: () => go(0) }, icon('left', 16), 'Quay lại');
    ok.addEventListener('click', () => busy(ok, async () => {
      err.replaceChildren();
      if (!roomPicker.value()) { err.replaceChildren(formError('Chọn phòng cho khách.')); return; }
      const chosen = live.rooms.find((r) => r.roomId === Number(roomPicker.value()));
      if (chosen?.holdUntil && !booking.value) { err.replaceChildren(formError('Chọn giữ chỗ đã duyệt của khách cho phòng này.')); return; }
      if (![rent, dep, due, late].every((control) => control.checkValidity())) { err.replaceChildren(formError('Kiểm tra giá thuê, tiền cọc và hạn thanh toán.')); return; }
      back.setAttribute('disabled', '');
      try {
        const c = await api.post<Contract>('/api/contracts', {
          roomId: Number(roomPicker.value()), tenantId: st.tenantId, startDate: start.value, endDate: addMonths(start.value, Number(months.value)),
          monthlyRentPrice: Number(rent.value), depositAmount: Number(dep.value),
          paymentCycleMonths: Number(cycle.value), paymentDueDay: Number(due.value), lateFeePerDay: Number(late.value),
          templateId: template.value(), bookingId: booking.value ? Number(booking.value) : null,
        });
        st.contract = c; st.roomId = c.roomId; st.roomCode = c.roomCode;
        if (body.isConnected) history.replaceState(null, '', `#/checkin?contract=${c.contractId}`);
        await loadProgress();
        if (body.isConnected) {
          toast(`Đã lập hợp đồng ${c.contractCode}`);
          go(st.step);
        }
      } catch (e) { err.replaceChildren(formError(errText(e))); }
      finally { back.removeAttribute('disabled'); }
    }));
    return card('2. Lập hợp đồng', [
      err,
      h('p', { class: 'muted' }, `Bắt buộc. Chủ trọ hoặc quản lý chọn phòng trống, chốt thời hạn, giá thuê và tiền cọc với ${st.tenantName}. Lập xong, phòng chuyển sang Đang thuê.`),
      h('div', { class: 'form-grid' }, field('Phòng (chỉ phòng trống)', roomPicker.root), field('Ngày bắt đầu thuê', start), field('Thời hạn', months),
        field('Giá thuê (₫/tháng)', rent), field('Tiền cọc (₫)', dep), field('Chu kỳ thanh toán', cycle),
        field('Hạn trả mỗi kỳ (ngày trong tháng)', due, 'Hóa đơn phát hành sau khi chốt điện nước, hạn trả vào ngày này'), field('Phạt trễ hạn (₫/ngày)', late), template.root, bookingStatus, field('Giữ chỗ đã duyệt', booking, 'Tiền giữ chỗ được tính vào tiền cọc')),
      info,
      h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' }, back, ok),
    ]);
  }

  // ---- Bước 3: biên bản bàn giao phòng ----
  function step3(): HTMLElement {
    if (st.handedOver) return doneBox('Đã bàn giao phòng ' + st.roomCode, 'Biên bản đã lưu và sẽ hiện ở màn Trả phòng để đối chiếu chỉ số, chìa khóa và đồ đạc.', 3, 'Xem cọc và tài khoản');
    const err = h('div');
    const el = input({ type: 'number', min: '0', required: true, class: 'input num-in' });
    const wa = input({ type: 'number', min: '0', required: true, class: 'input num-in' });
    const meterStatus = h('div', { 'aria-live': 'polite' });
    const electricHint = h('small', { class: 'muted', 'aria-live': 'polite' });
    const waterHint = h('small', { class: 'muted', 'aria-live': 'polite' });
    let meters: RoomMeters | null = null;
    let furnishingsReady = false;
    const renderMeterHint = (control: HTMLInputElement, hint: HTMLElement, meter: MeterReference) => {
      const label = { INITIAL: 'Số khởi đầu của phòng', READING: 'Số cuối kỳ trước / lần ghi gần nhất',
        CHECKOUT: 'Số cuối khi trả phòng', CHECKIN: 'Số lúc nhận phòng lần trước', REPLACEMENT: 'Số lúc lắp công tơ mới' }[meter.source];
      const low = meter.recordedOn && control.value !== '' && Number(control.value) < meter.value;
      hint.replaceChildren(`${label} ${meter.value}${meter.recordedOn ? ` (ghi ngày ${date(meter.recordedOn)})` : ''}`);
      if (low) hint.append(h('span', { class: 'form-error' }, `Thấp hơn số gần nhất ${meter.value}. Nếu đã thay công tơ, hãy ghi lịch sử thay trước.`));
      control.setAttribute('aria-invalid', low ? 'true' : 'false');
    };
    const refreshMeterHints = () => {
      if (!meters) return;
      renderMeterHint(el, electricHint, meters.electric);
      renderMeterHint(wa, waterHint, meters.water);
    };
    el.setAttribute('aria-describedby', electricHint.id = 'checkin-electric-reference');
    wa.setAttribute('aria-describedby', waterHint.id = 'checkin-water-reference');
    el.addEventListener('input', refreshMeterHints);
    wa.addEventListener('input', refreshMeterHints);
    const keys = input({ type: 'number', min: '0', value: '2', class: 'input num-in' });
    // Đồ đạc của phòng: mỗi món một ô tick (có, nguyên vẹn) kèm ghi chú; không tick thì phải ghi chú lý do (thiếu/hỏng)
    const items: Array<{ line: string; tick: HTMLInputElement; note: HTMLInputElement }> = [];
    const checklist = h('div', { class: 'stack', style: 'gap:6px' }, h('p', { class: 'muted' }, 'Đang tải danh sách đồ đạc…'));
    const cond = h('textarea', { class: 'textarea', placeholder: 'Phòng chưa khai báo đồ đạc: ghi tay, ví dụ 1 giường, 1 tủ, 1 điều hòa; tường sạch' }) as HTMLTextAreaElement;
    const ok = h('button', { class: 'btn', disabled: true }, 'Lưu biên bản và tiếp tục');
    const back = h('button', { class: 'btn secondary', onclick: () => go(1) }, icon('left', 16), 'Quay lại');
    const updateSave = () => { ok.toggleAttribute('disabled', !meters || !furnishingsReady); };
    async function loadMeters(): Promise<void> {
      meterStatus.replaceChildren(h('p', { class: 'muted' }, 'Đang tải chỉ số điện nước gần nhất…'));
      try {
        meters = await api.get<RoomMeters>(`/api/chi/checkin-inspections/room-meters?roomId=${st.roomId}`);
        if (el.value === '') el.value = String(meters.electric.value);
        if (wa.value === '') wa.value = String(meters.water.value);
        refreshMeterHints();
        meterStatus.replaceChildren();
      } catch {
        meterStatus.replaceChildren(formError('Không tải được chỉ số gần nhất.'),
          h('button', { class: 'btn secondary sm', onclick: loadMeters }, 'Tải lại chỉ số'));
      }
      updateSave();
    }
    void loadMeters();
    void api.get<Array<{ itemName: string; quantity: number | null; conditionStatus: string | null }>>(`/api/chi/furnishings/room/${st.roomId}`).then((list) => {
      if (!list.length) { checklist.replaceChildren(h('p', { class: 'muted' }, 'Phòng này chưa khai báo đồ đạc (mục Phòng > Thiết bị). Ghi tay ở ô bên dưới.'), cond); return; }
      checklist.replaceChildren(...list.map((f) => {
        const tick = h('input', { type: 'checkbox', 'aria-label': `${f.itemName}: có và nguyên vẹn` }) as HTMLInputElement;
        const note = input({ placeholder: 'Ghi chú (bắt buộc nếu thiếu hoặc hỏng)', maxlength: '150', 'aria-label': `Ghi chú ${f.itemName}` });
        items.push({ line: `${f.itemName}${f.quantity && f.quantity > 1 ? ` (x${f.quantity})` : ''}`, tick, note });
        return h('div', { style: 'display:grid;grid-template-columns:minmax(150px,1fr) minmax(0,2fr);gap:10px;align-items:center' },
          h('label', { style: 'display:flex;gap:8px;align-items:center' }, tick, h('span', null, h('b', null, f.itemName), f.quantity && f.quantity > 1 ? ` ×${f.quantity}` : '', f.conditionStatus ? h('span', { class: 'muted' }, ` · ${f.conditionStatus}`) : null)), note);
      }));
    }).catch(() => checklist.replaceChildren(h('p', { class: 'muted' }, 'Không tải được danh sách đồ đạc. Ghi tình trạng thực tế ở ô bên dưới.'), cond))
      .finally(() => { furnishingsReady = true; updateSave(); });
    const notes = h('textarea', { class: 'textarea', placeholder: 'Không bắt buộc' }) as HTMLTextAreaElement;
    const confirmed = h('input', { type: 'checkbox', id: 'ck' }) as HTMLInputElement; // không tick sẵn: chỉ tick khi khách có mặt đồng ý
    ok.addEventListener('click', () => busy(ok, async () => {
      err.replaceChildren();
      if (!meters || !el.reportValidity() || !wa.reportValidity() || !keys.reportValidity()) return;
      if ([el, wa].some((control) => control.getAttribute('aria-invalid') === 'true')) {
        err.replaceChildren(formError('Kiểm tra chỉ số thấp hơn số gần nhất trước khi lưu.')); return;
      }
      if (items.length) {
        const bad = items.find((i) => !i.tick.checked && !i.note.value.trim());
        if (bad) { err.replaceChildren(formError(`Chưa kiểm "${bad.line}": tick nếu có và nguyên vẹn, nếu không thì ghi chú thiếu hoặc hỏng.`)); bad.note.focus(); return; }
      } else if (!cond.value.trim()) { err.replaceChildren(formError('Ghi tình trạng phòng và đồ đạc lúc bàn giao để sau này đối chiếu khi trả phòng.')); return; }
      const condition = items.length
        ? items.map((i) => `${i.tick.checked ? '✔' : '✖'} ${i.line}${i.note.value.trim() ? `: ${i.note.value.trim()}` : ''}`).join('\n')
        : cond.value.trim();
      back.setAttribute('disabled', '');
      try {
        await api.post('/api/chi/checkin-inspections', {
          roomId: st.roomId, tenantId: st.tenantId, contractId: st.contract!.contractId, checkinDate: isoDay(),
          initialElectricMeter: Number(el.value), initialWaterMeter: Number(wa.value), keyHandedCount: Number(keys.value),
          furnishingsCondition: condition, notes: notes.value.trim() || null, tenantConfirmed: confirmed.checked,
        });
        st.handedOver = true; toast('Đã lưu biên bản bàn giao'); go(3);
      } catch (e) { err.replaceChildren(formError(errText(e))); }
      finally { back.removeAttribute('disabled'); }
    }));
    return card(`3. Bàn giao phòng ${st.roomCode} cho ${st.tenantName}`, [
      err,
      h('p', { class: 'muted' }, 'Bắt buộc. Chủ trọ hoặc quản lý cùng khách kiểm tra công tơ, chìa khóa và đồ đạc. Lưu biên bản để đối chiếu khi trả phòng.'),
      meterStatus,
      h('div', { class: 'form-grid' }, h('div', null, field('Chỉ số điện lúc nhận (kWh)', el), electricHint),
        h('div', null, field('Chỉ số nước lúc nhận (m³)', wa), waterHint), field('Số chìa khóa bàn giao', keys)),
      field('Tình trạng đồ đạc (bắt buộc)', checklist), field('Ghi chú chung (tùy chọn)', notes),
      h('label', { style: 'display:flex;gap:8px;align-items:center' }, confirmed, 'Khách đã xem và đồng ý với biên bản (tùy chọn)'),
      h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' }, back, ok),
    ]);
  }

  // ---- Bước 4: thu cọc, ký hợp đồng, cấp tài khoản, người ở cùng và xe ----
  function step4(): HTMLElement {
    const c = st.contract!;
    const remaining = Math.max(c.depositAmount - st.depositCollected, 0);
    const todo = (title: string, text: string, done: boolean, action: HTMLElement) =>
      h('div', { class: 'panel', style: 'padding:14px;display:flex;gap:12px;align-items:center;justify-content:space-between;flex-wrap:wrap' },
        h('div', { style: 'flex:1;min-width:220px' }, h('b', null, title), h('p', { class: 'muted', style: 'margin:2px 0 0' }, text)),
        done ? h('span', { class: 'st ok' }, icon('check', 14), 'Xong') : action);
    const amount = input({ type: 'number', min: '0.01', step: '0.01', required: true, value: String(remaining), class: 'input num-in', 'aria-label': 'Số tiền cọc vừa nhận (₫)', style: 'width:150px' });
    const deposit = h('button', { class: 'btn' }, icon('wallet', 16), 'Ghi nhận thu cọc');
    deposit.addEventListener('click', () => busy(deposit, async () => {
      try {
        const r = await api.post<{ collected: number; remaining: number; paidInFull?: boolean }>(`/api/contracts/${c.contractId}/deposit`, { amount: Number(amount.value) });
        st.depositCollected = r.collected; st.depositPaid = r.paidInFull ?? r.remaining <= 0;
        toast('Đã lập phiếu thu cọc'); paint();
      } catch (e) { toast(errText(e), 'err'); }
    }));
    const sign = h('button', { class: 'btn secondary' }, icon('sign', 16), 'Khách ký');
    sign.addEventListener('click', () => signPad(c.contractId, () => { st.signed = true; paint(); }));
    const acct = h('button', { class: 'btn secondary' }, icon('key', 16), 'Cấp tài khoản');
    acct.addEventListener('click', () => busy(acct, async () => {
      try {
        const r = await api.post<{ phoneNumber: string; temporaryPassword: string }>(`/api/tenants/${st.tenantId}/account`);
        st.accountDone = true; st.tenantPhone = r.phoneNumber;
        showPassword(r.phoneNumber, r.temporaryPassword, st.tenantId!); paint();
      } catch (e) { toast(errText(e), 'err'); }
    }));
    const room = live.rooms.find((r) => r.roomId === st.roomId);
    const finish = h('button', { class: 'btn', disabled: !st.depositPaid || !st.handedOver,
      onclick: () => go(4) }, 'Hoàn tất nhận phòng', icon('right', 16));
    const depositText = c.depositAmount <= 0 ? 'Hợp đồng này không có tiền cọc, không cần thu.' : st.depositCollected > 0
      ? `Đã thu ${money(st.depositCollected)} ₫ trên ${money(c.depositAmount)} ₫. Khi trả phòng chỉ hoàn phần cọc đã thu ở đây.`
      : `Cần thu ${money(c.depositAmount)} ₫ (tiền mặt hoặc chuyển khoản). Khi trả phòng chỉ hoàn phần cọc đã thu ở đây.`;
    return card('4. Thu cọc và cấp tài khoản', [
      h('p', { class: 'muted' }, 'Chủ trọ hoặc quản lý ghi khoản cọc đã nhận để lưu phiếu thu. Tiền thuê thu theo hóa đơn tháng. Khách có thể ký và nhận tài khoản ngay hoặc làm sau.'),
      todo(c.depositAmount > 0 ? 'Thu tiền cọc (bắt buộc)' : 'Thu tiền cọc (không cần)', depositText, st.depositPaid, h('div', { style: 'display:flex;gap:8px;align-items:center;flex-wrap:wrap' }, amount, deposit)),
      todo('Khách ký hợp đồng (tùy chọn)', 'Khách ký trên màn hình. Mỗi hợp đồng ký một lần.', st.signed, sign),
      todo('Cấp tài khoản cho khách (tùy chọn)', st.accountLocked ? 'Tài khoản đang khóa. Mở khóa trong mục Khách hàng để khách đăng nhập.'
        : 'Khách dùng số điện thoại để đăng nhập, xem hóa đơn và báo sự cố.', st.accountDone && !st.accountLocked,
        st.accountLocked ? h('a', { class: 'btn secondary', href: '#/tenants' }, 'Mở mục Khách hàng') : acct),
      h('div', { class: 'panel', style: 'padding:14px;display:flex;flex-direction:column;gap:10px' },
        h('div', null, h('b', null, 'Khai báo tạm trú'), h('p', { class: 'muted', style: 'margin:2px 0 0' }, 'Kiểm tra tình trạng của từng người. Có thể hoàn tất nhận phòng và khai sau.')),
        primaryResidenceBox(c.tenantId, c.contractId, (rows) => { primary = rows?.[0] ?? null; updateResidenceSummary(); }),
        h('b', null, 'Người ở cùng'),
        residentsBox(c.roomId, room?.maxPeople ?? 2, (rows) => { roommates = rows; updateResidenceSummary(); })),
      h('div', null, h('b', null, 'Xe đăng ký'), vehiclesBox(c.tenantId)),
      !st.depositPaid ? h('p', { style: 'color:var(--danger);font-weight:600' }, `Cần thu thêm ${money(remaining)} ₫ tiền cọc để hoàn tất.`) : null,
      h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' }, h('button', { class: 'btn secondary', onclick: () => go(2) }, icon('left', 16), 'Quay lại'), finish),
    ].filter(Boolean) as Node[]);
  }

  function doneBox(title: string, text: string, next: number, action: string): HTMLElement {
    return card(title, [h('p', null, text), h('div', { class: 'row' },
      st.step > 0 ? h('button', { class: 'btn secondary', onclick: () => go(st.step - 1) }, icon('left', 16), 'Quay lại') : null,
      h('button', { class: 'btn', onclick: () => go(next) }, action, icon('right', 16)))]);
  }

  function remainingResidence(c: Contract): HTMLElement {
    const result = h('div', { class: 'stack', style: 'gap:8px' });
    const load = async () => {
      result.replaceChildren(h('p', { class: 'muted' }, 'Đang kiểm tra việc tạm trú…'));
      try {
        const [primaryRows, residents] = await Promise.all([
          primaryResidences(c.tenantId), api.get<Resident[]>(`/api/rooms/${c.roomId}/residents`),
        ]);
        primary = primaryRows.find((row) => row.contractId === c.contractId) ?? null;
        if (!primary) throw new Error('Không tìm thấy tình trạng tạm trú của hợp đồng');
        roommates = residents;
        const remaining = [
          { name: primary.fullName, role: 'Người đứng tên', residence: primary.residence },
          ...residents.map((r) => ({ name: r.fullName, role: 'Người ở cùng', residence: r.tempResidence })),
        ].filter((r) => r.residence.status === 'PENDING');
        updateResidenceSummary();
        result.replaceChildren(remaining.length
          ? h('div', null, h('b', null, 'Việc tạm trú còn lại'), h('ul', null, ...remaining.map((r) =>
              h('li', { class: 'list-row' }, h('span', { class: 'grow' }, `${r.name} · ${r.role}`), tempBadge(r.residence)))))
          : h('p', null, 'Đã cập nhật đủ tình trạng tạm trú.'));
      } catch {
        primary = null;
        roommates = null;
        updateResidenceSummary();
        result.replaceChildren(formError('Chưa tải được việc tạm trú còn lại.'),
          h('button', { class: 'btn secondary sm', onclick: () => void load() }, 'Tải lại tạm trú'));
      }
    };
    void load();
    return result;
  }

  function completed(): HTMLElement {
    const c = st.contract!;
    return card('Đã nhận phòng xong', [
      h('p', null, `${st.tenantName} đã nhận phòng ${st.roomCode}. Hợp đồng ${c.contractCode} và biên bản bàn giao đã lưu.`),
      h('p', null, c.depositAmount > 0 ? `Đã thu đủ ${money(st.depositCollected)} ₫ tiền cọc.` : 'Hợp đồng không có tiền cọc.',
        st.signed ? ' Khách đã ký hợp đồng.' : ' Khách có thể ký bổ sung trong mục Hợp đồng.'),
      h('p', null, st.accountLocked ? 'Tài khoản đã cấp đang khóa. Mở khóa trong mục Khách hàng trước khi hướng dẫn khách đăng nhập.'
        : st.accountDone ? `Khách chọn Đăng nhập trên Stayly, dùng số điện thoại ${st.tenantPhone || 'đã đăng ký'} và mật khẩu. Với tài khoản mới, đưa mật khẩu tạm đã hiển thị cho khách.`
          : 'Khách chưa có tài khoản. Có thể cấp sau trong mục Khách hàng để khách đăng nhập bằng số điện thoại.'),
      remainingResidence(c),
      h('div', { class: 'row' }, h('button', { class: 'btn secondary', onclick: () => go(3) }, icon('left', 16), 'Quay lại'),
        h('a', { class: 'btn', href: `#/contracts?open=${c.contractId}` }, 'Mở hợp đồng')),
    ]);
  }

  view.replaceChildren(
    pageHead('Nhận khách thuê phòng', 'Chọn khách, lập hợp đồng, bàn giao phòng rồi thu đủ cọc nếu có. Từ lúc lập hợp đồng, bạn có thể quay lại tiếp tục hồ sơ đã lưu.'),
    stepsEl,
    h('div', { class: 'wizard' }, body, side),
  );
  paint();
}


