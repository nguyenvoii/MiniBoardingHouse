import { optionPicker, roomOption } from '../ui/roomPicker';
import { contractTemplateField } from './contractTemplates';
import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, can, PROPERTY_ID } from '../lib/api';
import { money, isoDay, date } from '../lib/format';
import { contractsByStatus, loadLive, loadProperties } from '../data/live';
import { tenantPicker } from '../ui/tenantPicker';
import type { Contract, ContractDetail, ContractSubmit } from '../data/types';
import { card, dl, field, formError, input, pageHead, plate, select, searchablePicker, statusBadge, toast, confirmDialog } from '../ui/kit';
import { addTenant, showPassword } from './tenants';
import { contractError, editTerms, PAYMENT_METHODS, PRE_EFFECTIVE, signPad } from './contracts';
import { residentsBox, vehiclesBox } from '../ui/occupancy';
import { roomFurnishings } from './roomFurnishings';

const STEPS = ['Chọn khách và phòng', 'Lập hợp đồng và ký', 'Bàn giao và thu cọc', 'Tài khoản'];
type Booking = { bookingId: number; roomId: number; tenantId: number; depositPaid: number | null };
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
  depositPaid: boolean; depositCollected: number; accountDone: boolean;
  accountLocked: boolean;
  progressLoadFailed: boolean;
}

export async function checkinPage(view: HTMLElement, _p: Record<string, string>, query: URLSearchParams): Promise<void> {
  const live = await loadLive();
  const preTenant = Number(query.get('tenant')) || null;
  const preRoom = Number(query.get('room')) || null;
  const preContract = Number(query.get('contract')) || null;
  const st: State = {
    step: 0, tenantId: null, tenantName: '', tenantPhone: '', roomId: null, roomCode: '', contract: null,
    handedOver: false, depositPaid: false, depositCollected: 0, accountDone: false, accountLocked: false,
    progressLoadFailed: false,
  };
  let roomChoices: { occupied: Set<number>; bookings: Booking[] } | null = null;
  let progressErrors: string[] = [];
  let workflowError = '';

  const pick = async (id: number): Promise<boolean> => {
    try {
      const t = await api.get<{ tenantId: number; fullName: string; phoneNumber: string }>(`/api/chi/tenants/${id}`);
      st.tenantId = t.tenantId; st.tenantName = t.fullName; st.tenantPhone = t.phoneNumber;
      return true;
    } catch (e) { toast(contractError(e), 'err'); return false; }
  };
  if (preTenant && !preContract) await pick(preTenant);
  if (preContract) {
    try {
      await restoreContract(preContract);
    } catch (e) {
      view.replaceChildren(formError(`Không tải được hợp đồng. ${contractError(e)}`),
        h('button', { class: 'btn secondary sm', onclick: () => checkinPage(view, _p, query) }, 'Thử lại'));
      return;
    }
  } else if (st.tenantId && preRoom) {
    try {
      await loadRoomChoices();
      const room = live.rooms.find((r) => r.roomId === preRoom && roomAvailable(r));
      if (room) { st.roomId = room.roomId; st.roomCode = room.code; st.step = 1; }
    } catch (e) { toast(contractError(e), 'err'); }
  }

  async function loadRoomChoices(): Promise<void> {
    const [occupied, bookings] = await Promise.all([
      api.get<number[]>('/api/contracts/occupied-room-ids'),
      api.get<Booking[]>('/api/chi/bookings?status=APPROVED'),
    ]);
    roomChoices = { occupied: new Set(occupied), bookings };
  }

  function roomAvailable(r: (typeof live.rooms)[number], tenantId = st.tenantId): boolean {
    return !!roomChoices && r.status === 'VACANT' && !roomChoices.occupied.has(r.roomId)
      && (!r.holdUntil || roomChoices.bookings.some((b) => b.roomId === r.roomId && b.tenantId === tenantId));
  }

  async function restoreContract(id: number): Promise<void> {
    const { contract: c } = await api.get<ContractDetail>(`/api/contracts/${id}`);
    st.contract = c; st.tenantId = c.tenantId; st.tenantName = c.tenantName;
    st.roomId = c.roomId; st.roomCode = c.roomCode;
    workflowError = '';
    st.step = c.status === 'ACTIVE' ? 2 : 1;
    if (c.status === 'ACTIVE') await loadProgress();
  }

  /** Đọc biên bản, cọc và tài khoản đã lưu trước khi tiếp tục bàn giao. */
  async function loadProgress(): Promise<void> {
    const c = st.contract;
    if (!c) return;
    const [dep, ins, acct] = await Promise.allSettled([
      api.get<{ collected: number; remaining: number; paidInFull?: boolean }>(`/api/contracts/${c.contractId}/deposit`),
      api.get<Array<{ contractId: number | null }>>(`/api/chi/checkin-inspections?roomId=${c.roomId}`),
      api.get<{ exists: boolean; phoneNumber: string | null; status: string | null }>(`/api/tenants/${c.tenantId}/account`),
    ]);
    progressErrors = [];
    if (dep.status === 'rejected') progressErrors.push(`Tiền cọc. ${contractError(dep.reason)}`);
    if (ins.status === 'rejected') progressErrors.push(`Biên bản bàn giao. ${contractError(ins.reason)}`);
    if (acct.status === 'rejected') progressErrors.push(`Tài khoản. ${contractError(acct.reason)}`);
    st.progressLoadFailed = progressErrors.length > 0;
    const depValue = dep.status === 'fulfilled' ? dep.value : null;
    const insValue = ins.status === 'fulfilled' ? ins.value : [];
    const acctValue = acct.status === 'fulfilled' ? acct.value : null;
    st.depositCollected = depValue?.collected ?? 0;
    st.depositPaid = c.depositAmount <= 0 || (!!depValue && (depValue.paidInFull ?? depValue.remaining <= 0));
    st.handedOver = insValue.some((x) => x.contractId === c.contractId);
    st.accountDone = !!acctValue?.exists;
    st.accountLocked = acctValue?.status === 'LOCKED';
    st.tenantPhone = acctValue?.phoneNumber ?? st.tenantPhone;
  }

  const body = h('div', { class: 'stack', style: 'gap:16px' });
  const side = h('aside', { class: 'sum' });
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
    ['Hợp đồng đã có hiệu lực', st.contract?.status === 'ACTIVE'], ['Bàn giao phòng', st.handedOver],
    ['Thu đủ cọc', st.contract?.depositAmount === 0 ? null : st.depositPaid],
    ['Khách ký hợp đồng', ['PENDING_LANDLORD_SIGN', 'ACTIVE'].includes(st.contract?.status ?? '')], ['Tài khoản', st.accountDone],
  ] as const;
  const nextAction = () => {
    if (st.progressLoadFailed) return 'Tải lại tiến độ';
    if (!st.tenantId) return 'Chọn hoặc thêm khách thuê';
    if (!st.contract) return 'Chọn phòng trống và lập hợp đồng';
    if (st.contract.status !== 'ACTIVE') return 'Hoàn tất chữ ký của hai bên trước khi bàn giao';
    if (!st.handedOver) return 'Kiểm tra phòng cùng khách và lưu biên bản';
    if (!st.depositPaid) return `Thu phần cọc còn thiếu (${money(st.contract.depositAmount - st.depositCollected)} ₫)`;
    if (st.step === 2) return 'Kiểm tra tài khoản của khách';
    if (!st.accountDone || st.accountLocked) return 'Kiểm tra tài khoản ở mục Khách hàng';
    if (st.step === 3) return 'Xác nhận hoàn tất nhận phòng';
    return 'Bàn giao thông tin đăng nhập cho khách';
  };
  function progressError(): HTMLElement {
    const retry = h('button', { class: 'btn', onclick: () => busy(retry, async () => { await loadProgress(); paint(); }) }, 'Tải lại tiến độ');
    return card('Tiếp tục hồ sơ', [formError('Không thể kiểm tra tiến độ nhận phòng. Tải lại trước khi tiếp tục.'),
      h('ul', null, ...progressErrors.map((message) => h('li', null, message))), retry]);
  }

  function resumeList(): HTMLElement {
    const results = h('div', { class: 'stack', style: 'gap:8px' });
    const load = async () => {
      results.replaceChildren(h('p', { class: 'muted' }, 'Đang tải hồ sơ…'));
      try {
        const pending = await Promise.all(PRE_EFFECTIVE.map(contractsByStatus));
        const contracts = [...pending.flat(), ...live.contracts].sort((a, b) => b.contractId - a.contractId);
        if (!contracts.length) { results.replaceChildren(h('p', { class: 'muted' }, 'Chưa có hồ sơ để mở.')); return; }
        const picker = searchablePicker(contracts.map((c) => [String(c.contractId), `${c.roomCode} · ${c.tenantName} · ${c.contractCode}`]), '', { label: 'Tìm hồ sơ đã lập' });
        results.replaceChildren(field('Hồ sơ', picker.root), h('button', { class: 'btn secondary', onclick: () => {
          if (picker.value()) window.location.hash = `/checkin?contract=${picker.value()}`;
          else toast('Chọn hồ sơ cần mở', 'err');
        } }, 'Mở hồ sơ'));
      } catch (e) {
        results.replaceChildren(formError(contractError(e)), h('button', { class: 'btn secondary sm', onclick: load }, 'Thử lại'));
      }
    };
    void load();
    return card('Tiếp tục hồ sơ đã lập', [results]);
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
      })),
    h('p', { class: 'muted' }, h('b', null, 'Việc tiếp theo. '), nextAction()),
    st.contract ? h('p', { class: 'muted' }, 'Có thể rời màn hình và mở lại hồ sơ. Dữ liệu đã lưu vẫn được giữ.') : null,
    st.contract ? h('a', { href: '#/checkin' }, 'Về danh sách hồ sơ') : null,
  ].filter(Boolean) as Node[]);

  /** Thông tin nền còn thiếu để lập hợp đồng, kèm chỗ để bổ sung. */
  function missingBlock(missing: string[]): HTMLElement {
    const where = (m: string): [string, string] =>
      /bên thuê/.test(m) ? ['#/tenants', 'Sửa hồ sơ khách']
        : /Số phòng|Diện tích|Thiết bị|Số người/.test(m) ? ['#/rooms', 'Sửa phòng']
          : ['#/settings?tab=property', 'Cài đặt → Khu trọ → Sửa khu trọ'];
    return h('div', { class: 'form-error', role: 'alert', style: 'display:block' },
      h('b', null, 'Chưa đủ thông tin để lập hợp đồng. Bổ sung rồi bấm tiếp tục lại:'),
      h('ul', null, ...missing.map((m) => h('li', null, `${m} → `, h('a', { href: where(m)[0] }, where(m)[1])))));
  }

  // ---- Bước 1: chọn khách và phòng ----
  function step1(): HTMLElement {
    if (st.contract) return card('Đã chọn khách và phòng', [
      h('p', null, `${st.tenantName} · ${st.roomCode}`),
      h('button', { class: 'btn', onclick: () => go(1) }, 'Xem hợp đồng', icon('right', 16)),
    ]);
    const picker = tenantPicker({ available: true });
    const options = () => live.rooms.filter((r) => roomAvailable(r, Number(picker.value()) || st.tenantId))
      .map((r) => roomOption(r, money(r.price) + ' ₫/tháng'));
    const room = optionPicker(options, 'Tìm phòng', options().find(([id]) => Number(id) === (st.roomId ?? preRoom)));
    const roomStatus = h('div', { role: 'status' });
    const next = h('button', { class: 'btn', disabled: !roomChoices }, 'Chọn và tiếp tục', icon('right', 16));
    const load = async () => {
      roomStatus.replaceChildren(h('p', { class: 'muted' }, 'Đang tải phòng trống…'));
      next.disabled = true;
      try {
        await loadRoomChoices();
        roomStatus.replaceChildren();
        next.disabled = false;
      } catch (e) {
        roomStatus.replaceChildren(formError(`Không tải được phòng trống. ${contractError(e)}`),
          h('button', { class: 'btn secondary sm', onclick: load }, 'Thử lại'));
      }
    };
    if (!roomChoices) void load();
    next.addEventListener('click', () => busy(next, async () => {
      if (picker.input.value.trim() && !picker.value()) { toast('Chọn khách từ kết quả tìm kiếm.', 'err'); return; }
      const tenantId = Number(picker.value()) || st.tenantId;
      if (!tenantId) { toast('Hãy chọn khách hoặc thêm khách mới', 'err'); return; }
      const chosen = live.rooms.find((r) => String(r.roomId) === room.value() && roomAvailable(r, tenantId));
      if (!chosen) { toast('Chọn phòng trống cho khách.', 'err'); return; }
      const missing = await api.get<string[]>(`/api/contracts/preflight?roomId=${chosen.roomId}&tenantId=${tenantId}`);
      const blocking = missing.filter((m) => !m.startsWith('Thiết bị')); // thiết bị thêm/sửa ngay ở bước 2
      if (blocking.length) { roomStatus.replaceChildren(missingBlock(blocking)); return; }
      roomStatus.replaceChildren();
      if (!(await pick(tenantId))) return;
      st.roomId = chosen.roomId; st.roomCode = chosen.code;
      go(1);
    }));
    return card('1. Chọn khách và phòng', [
      st.tenantId ? h('p', null, `Khách đã chọn: ${st.tenantName}`) : null,
      h('div', { class: 'form-grid' }, field('Khách hàng', picker.root), field('Phòng trống', room.root)),
      roomStatus,
      h('div', { class: 'row', style: 'display:flex;gap:10px;flex-wrap:wrap' },
        h('button', { class: 'btn secondary', onclick: () => addTenant((c) => {
          if (!c) return;
          void pick(c.tenantId).then((ok) => { if (ok) paint(); });
        }) }, icon('plus', 16), 'Thêm khách mới'), next),
    ].filter(Boolean) as Node[]);
  }

  // ---- Bước 2: soạn hợp đồng, gửi và ký ----
  function step2(): HTMLElement {
    if (st.contract) return signingStep(st.contract);
    const err = h('div');
    const room = live.rooms.find((r) => r.roomId === st.roomId)!;
    const start = input({ type: 'date', value: today(), required: true });
    const months = select([['6', '6 tháng'], ['12', '12 tháng'], ['24', '24 tháng']], '12');
    const rent = input({ type: 'number', min: '0', step: '0.01', value: String(room.price), required: true, class: 'input num-in' });
    const dep = input({ type: 'number', min: '0', step: '0.01', value: String(room.deposit), required: true, class: 'input num-in' });
    const cycle = select([['1', 'Mỗi tháng']]); // hóa đơn luôn lập theo tháng
    const due = input({ type: 'number', min: '1', max: '28', step: '1', required: true, value: '5', class: 'input num-in' });
    const late = input({ type: 'number', min: '0', step: '0.01', value: '10000', class: 'input num-in' });
    const method = select(PAYMENT_METHODS.filter(([v]) => v), 'CASH');
    const electric = input({ required: true, placeholder: 'Đặt mặc định ở Cài đặt → Khu trọ và tầng' });
    const water = input({ required: true, placeholder: 'Đặt mặc định ở Cài đặt → Khu trọ và tầng' });
    void loadProperties().then((list) => { // điền sẵn từ khu trọ, người dùng vẫn sửa được
      const p = list.find((x) => x.propertyId === PROPERTY_ID);
      if (!electric.value) electric.value = p?.defaultElectricTerms ?? '';
      if (!water.value) water.value = p?.defaultWaterTerms ?? '';
    }).catch(() => undefined);
    const services = h('div', { class: 'muted' }, 'Đang tải dịch vụ…');
    let serviceText = '';
    const UNIT: Record<string, string> = { FIXED_ROOM: 'phòng', PER_PERSON: 'người', PER_VEHICLE: 'xe' };
    void api.get<Array<{ serviceName: string; chargeType: string; unitPrice: number; active: boolean }>>(`/api/property-service-rates?propertyId=${PROPERTY_ID}`).then((list) => {
      const on = list.filter((x) => x.active && UNIT[x.chargeType]);
      const lines = on.map((x) => `${x.serviceName} ${money(x.unitPrice)} ₫/${UNIT[x.chargeType]}/tháng`);
      serviceText = lines.join('; ').slice(0, 255);
      services.replaceChildren(on.length ? h('ul', null, ...lines.map((l) => h('li', null, l)))
        : h('span', null, 'Khu trọ chưa có dịch vụ nào.'), h('p', { class: 'muted' }, 'Các dịch vụ này tự cộng vào tiền hàng tháng và ghi vào hợp đồng. Sửa ở Cài đặt → Dịch vụ.'));
    }).catch(() => services.replaceChildren('Chưa tải được dịch vụ của khu trọ.'));
    const template = contractTemplateField();
    const fit = roomChoices?.bookings.filter((b) => b.roomId === room.roomId && b.tenantId === st.tenantId) ?? [];
    const booking = select([['', fit.length ? 'Không gắn giữ chỗ' : 'Không có giữ chỗ đã duyệt'],
      ...fit.map((b): [string, string] => [String(b.bookingId), `Giữ chỗ #${b.bookingId}${b.depositPaid ? ` · đã giữ ${money(b.depositPaid)} ₫` : ''}`])]);
    const ok = h('button', { class: 'btn' }, 'Lập hợp đồng và tiếp tục');
    const back = h('button', { class: 'btn secondary', onclick: () => go(0) }, icon('left', 16), 'Quay lại');
    ok.addEventListener('click', () => busy(ok, async () => {
      err.replaceChildren();
      if (room.holdUntil && !booking.value) { err.replaceChildren(formError('Chọn giữ chỗ đã duyệt của khách cho phòng này.')); return; }
      if (![start, rent, dep, due, late, electric, water].every((control) => control.reportValidity())) return;
      if (!template.value()) { err.replaceChildren(formError('Chọn mẫu hợp đồng (quyền, nghĩa vụ và cam kết của các bên).')); return; }
      back.setAttribute('disabled', '');
      try {
        const c = await api.post<Contract>('/api/contracts', {
          roomId: room.roomId, tenantId: st.tenantId, startDate: start.value, endDate: addMonths(start.value, Number(months.value)),
          monthlyRentPrice: Number(rent.value), depositAmount: Number(dep.value),
          paymentCycleMonths: Number(cycle.value), paymentDueDay: Number(due.value), lateFeePerDay: Number(late.value),
          templateId: template.value(), bookingId: booking.value ? Number(booking.value) : null, paymentMethod: method.value || null,
        });
        st.contract = c; st.roomId = c.roomId; st.roomCode = c.roomCode;
        if (body.isConnected) history.replaceState(null, '', `#/checkin?contract=${c.contractId}`);
        st.contract = await api.put<Contract>(`/api/contracts/${c.contractId}/utility-terms`, {
          electricTerms: electric.value.trim(), waterTerms: water.value.trim(), serviceTerms: serviceText,
        });
        if (body.isConnected) paint();
        await submitContract(st.contract);
      } catch (e) {
        if (st.contract) { workflowError = contractError(e); if (body.isConnected) paint(); }
        else err.replaceChildren(formError(contractError(e)));
      }
      finally { back.removeAttribute('disabled'); }
    }));
    return card('2. Lập hợp đồng và ký', [
      err,
      h('p', null, `Chốt điều khoản với ${st.tenantName} cho phòng ${room.code}. Phòng chuyển sang Đang thuê khi hai bên ký xong.`),
      h('div', { class: 'form-grid' }, field('Ngày bắt đầu thuê', start), field('Thời hạn', months),
        field('Giá thuê (₫/tháng)', rent), field('Tiền cọc (₫)', dep), field('Chu kỳ thanh toán', cycle),
        field('Hạn trả mỗi kỳ (ngày trong tháng)', due), field('Phạt trễ hạn (₫/ngày)', late),
        field('Phương thức thanh toán *', method), template.root, field('Điều khoản điện *', electric), field('Điều khoản nước *', water),
        field('Dịch vụ chung của khu trọ', services),
        ...(fit.length || room.holdUntil ? [field('Khách đã đặt giữ chỗ phòng này', booking, 'Chọn để tiền khách đã đặt giữ chỗ được tính vào tiền cọc')] : [])),
      roomFurnishings(room.roomId),
      h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' }, back, ok),
    ]);
  }

  async function submitContract(c: Contract): Promise<void> {
    let submitted: ContractSubmit | undefined;
    if (!await confirmDialog('Gửi hợp đồng cho khách',
      `Gửi hợp đồng ${c.contractCode} cho ${c.tenantName}, phòng ${c.roomCode}. Bản nháp sẽ chuyển sang Chờ khách ký.`,
      'Gửi hợp đồng', false, async () => {
        submitted = await api.post<ContractSubmit>(`/api/contracts/${c.contractId}/submit`);
      }) || !submitted) return;
    st.contract = submitted.contract;
    st.accountDone = true;
    workflowError = '';
    if (submitted.temporaryPassword && !st.tenantPhone) await pick(c.tenantId);
    if (!body.isConnected) return;
    paint();
    toast('Đã gửi hợp đồng cho khách');
    if (submitted.temporaryPassword) showPassword(st.tenantPhone || 'Số điện thoại đã đăng ký', submitted.temporaryPassword, c.tenantId);
  }

  function signingStep(c: Contract): HTMLElement {
    const path = `/api/contracts/${c.contractId}`;
    const canSignLandlord = can('LANDLORD', 'MANAGER');
    const blocked = c.status !== 'ACTIVE';
    const explanation = c.status === 'PENDING_LANDLORD_SIGN'
      ? 'Chờ chủ trọ hoặc quản lý ký để mở bước bàn giao.'
      : PRE_EFFECTIVE.includes(c.status) ? 'Chỉ bàn giao phòng khi hợp đồng đã có hiệu lực.'
        : blocked ? 'Hợp đồng này không ở trạng thái Đang hiệu lực để bàn giao.' : '';
    const action = (label: string, run: () => Promise<void>) => {
      const button = h('button', { class: 'btn secondary' }, label);
      button.addEventListener('click', () => busy(button, async () => {
        try { await run(); }
        catch (e) { workflowError = contractError(e); if (body.isConnected) paint(); }
      }));
      return button;
    };
    const acceptSigned = async (signed: Contract) => {
      st.contract = signed;
      workflowError = '';
      if (signed.status === 'ACTIVE') {
        await loadProgress();
        if (body.isConnected) go(2);
      } else if (body.isConnected) paint();
    };
    return card('2. Lập hợp đồng và ký', [
      h('div', { style: 'display:flex;gap:8px;align-items:center;flex-wrap:wrap' }, h('b', null, c.contractCode), statusBadge(c.status)),
      ...(workflowError ? [formError(workflowError)] : []),
      ...(c.status === 'CHANGE_REQUESTED' && c.openChangeRequest ? [dl([
        ['Điều khoản muốn sửa', c.openChangeRequest.clauseText], ['Lý do', c.openChangeRequest.reason],
      ])] : []),
      ...(blocked ? [h('p', { class: 'muted' }, explanation)] : []),
      h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' },
        h('button', { class: 'btn secondary', onclick: () => go(0) }, 'Quay lại'),
        c.status === 'DRAFT' ? action('Gửi khách', () => submitContract(c)) : null,
        canSignLandlord && ['DRAFT', 'CHANGE_REQUESTED'].includes(c.status) ? h('button', { class: 'btn secondary',
          onclick: () => editTerms(c, (updated) => { st.contract = updated; workflowError = ''; paint(); }) },
          c.status === 'DRAFT' ? 'Sửa điều khoản' : 'Sửa theo yêu cầu') : null,
        c.status === 'PENDING_TENANT_SIGN' ? h('button', { class: 'btn',
          onclick: () => signPad<Contract>(`${path}/sign-in-person`, 'Ký tại quầy', (signed) => void acceptSigned(signed),
            { paperContractId: c.contractId, versionNo: c.version ?? undefined }) }, 'Ký tại quầy') : null,
        c.status === 'PENDING_LANDLORD_SIGN' && canSignLandlord ? h('button', { class: 'btn',
          onclick: () => signPad<Contract>(`${path}/landlord-sign`, 'Chủ trọ ký', (signed) => void acceptSigned(signed),
            { paperContractId: c.contractId, versionNo: c.version ?? undefined }) }, 'Chủ trọ ký') : null,
        blocked ? action('Tải lại trạng thái', async () => { await restoreContract(c.contractId); if (body.isConnected) paint(); }) : null,
        h('button', { class: 'btn', disabled: blocked, title: explanation || null, onclick: () => go(2) }, 'Bàn giao phòng')),
    ]);
  }

  // ---- Bước 3: biên bản bàn giao và thu cọc ----
  function step3(): HTMLElement {
    if (st.handedOver) return depositStep(st.contract!);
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
        st.handedOver = true; toast('Đã lưu biên bản bàn giao'); paint();
      } catch (e) { err.replaceChildren(formError(contractError(e))); }
      finally { back.removeAttribute('disabled'); }
    }));
    return card(`3. Bàn giao phòng ${st.roomCode} cho ${st.tenantName}`, [
      err,
      h('p', { class: 'muted' }, 'Cùng khách kiểm tra công tơ, chìa khóa và đồ đạc. Lưu biên bản trước khi ghi nhận tiền cọc.'),
      meterStatus,
      h('div', { class: 'form-grid' }, h('div', null, field('Chỉ số điện lúc nhận (kWh)', el), electricHint),
        h('div', null, field('Chỉ số nước lúc nhận (m³)', wa), waterHint), field('Số chìa khóa bàn giao', keys)),
      field('Tình trạng đồ đạc (bắt buộc)', checklist), field('Ghi chú chung (tùy chọn)', notes),
      h('label', { style: 'display:flex;gap:8px;align-items:center' }, confirmed, 'Khách đã xem và đồng ý với biên bản (tùy chọn)'),
      h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' }, back, ok),
    ]);
  }

  function depositStep(c: Contract): HTMLElement {
    const remaining = Math.max(c.depositAmount - st.depositCollected, 0);
    const err = h('div');
    const amount = input({ type: 'number', min: '0.01', step: '0.01', required: true, value: String(remaining), class: 'input num-in', 'aria-label': 'Số tiền cọc vừa nhận (₫)', style: 'width:150px' });
    const deposit = h('button', { class: 'btn' }, icon('wallet', 16), 'Ghi nhận thu cọc');
    deposit.addEventListener('click', () => busy(deposit, async () => {
      err.replaceChildren();
      if (!amount.reportValidity()) return;
      try {
        const r = await api.post<{ collected: number; remaining: number; paidInFull?: boolean }>(`/api/contracts/${c.contractId}/deposit`, { amount: Number(amount.value) });
        st.depositCollected = r.collected; st.depositPaid = r.paidInFull ?? r.remaining <= 0;
        toast('Đã lập phiếu thu cọc'); paint();
      } catch (e) { err.replaceChildren(formError(contractError(e))); }
    }));
    return card('3. Bàn giao và thu cọc', [
      h('p', null, `Đã lưu biên bản bàn giao phòng ${st.roomCode}.`),
      h('p', null, c.depositAmount <= 0 ? 'Hợp đồng này không có tiền cọc.'
        : `Đã thu ${money(st.depositCollected)} ₫ trên ${money(c.depositAmount)} ₫. Khi trả phòng chỉ hoàn phần cọc thực thu.`),
      err,
      ...(!st.depositPaid ? [
        h('div', { style: 'display:flex;gap:8px;align-items:end;flex-wrap:wrap' }, field('Số tiền cọc vừa nhận (₫)', amount), deposit),
        h('p', { class: 'st danger' }, `Cần thu thêm ${money(remaining)} ₫ tiền cọc để tiếp tục.`),
      ] : []),
      h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' },
        h('button', { class: 'btn secondary', onclick: () => go(1) }, icon('left', 16), 'Quay lại'),
        h('button', { class: 'btn', disabled: !st.depositPaid, onclick: () => go(3) }, 'Tiếp tục đến tài khoản', icon('right', 16))),
    ]);
  }

  // ---- Bước 4: bàn giao tài khoản, kiểm tra người ở cùng và xe ----
  function step4(): HTMLElement {
    const c = st.contract!;
    const room = live.rooms.find((r) => r.roomId === st.roomId);
    return card('4. Tài khoản', [
      h('p', null, st.accountLocked ? 'Tài khoản đang khóa. Mở khóa trong mục Khách hàng để khách đăng nhập.'
        : st.accountDone ? `Khách đăng nhập bằng số điện thoại ${st.tenantPhone || 'đã đăng ký'}. Nếu vừa cấp tài khoản, đưa mật khẩu tạm đã hiển thị cho khách.`
          : 'Khách chưa có tài khoản. Có thể cấp tài khoản trong mục Khách hàng.'),
      !st.accountDone || st.accountLocked ? h('a', { class: 'btn secondary', href: '#/tenants' }, 'Mở mục Khách hàng') : null,
      h('div', { class: 'panel', style: 'padding:14px;display:flex;flex-direction:column;gap:10px' },
        h('p', { class: 'muted', style: 'margin:0' }, 'Hợp đồng đã có điều khoản yêu cầu người thuê tự đăng ký tạm trú; hệ thống tự ghi đã nhắc khi khách ký.'),
        h('b', null, 'Người ở cùng'),
        residentsBox(c.roomId, room?.maxPeople ?? 2)),
      h('div', null, h('b', null, 'Xe đăng ký'), vehiclesBox(c.tenantId)),
      h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' },
        h('button', { class: 'btn secondary', onclick: () => go(2) }, icon('left', 16), 'Quay lại'),
        h('button', { class: 'btn', disabled: !st.depositPaid || !st.handedOver, onclick: () => go(4) }, 'Hoàn tất nhận phòng', icon('right', 16))),
    ].filter(Boolean) as Node[]);
  }

  function completed(): HTMLElement {
    const c = st.contract!;
    return card('Đã nhận phòng xong', [
      h('p', null, `${st.tenantName} đã nhận phòng ${st.roomCode}. Hợp đồng ${c.contractCode} và biên bản bàn giao đã lưu.`),
      h('p', null, c.depositAmount > 0 ? `Đã thu đủ ${money(st.depositCollected)} ₫ tiền cọc.` : 'Hợp đồng không có tiền cọc.'),
      h('p', null, st.accountLocked ? 'Tài khoản đã cấp đang khóa. Mở khóa trong mục Khách hàng trước khi hướng dẫn khách đăng nhập.'
        : st.accountDone ? `Khách chọn Đăng nhập trên Stayly, dùng số điện thoại ${st.tenantPhone || 'đã đăng ký'} và mật khẩu. Với tài khoản mới, đưa mật khẩu tạm đã hiển thị cho khách.`
          : 'Khách chưa có tài khoản. Có thể cấp sau trong mục Khách hàng để khách đăng nhập bằng số điện thoại.'),
      h('div', { class: 'row' }, h('button', { class: 'btn secondary', onclick: () => go(3) }, icon('left', 16), 'Quay lại'),
        h('a', { class: 'btn', href: `#/contracts?open=${c.contractId}` }, 'Mở hợp đồng')),
    ]);
  }

  view.replaceChildren(
    pageHead('Nhận khách thuê phòng', 'Chọn khách và phòng, ký hợp đồng, bàn giao và thu cọc, rồi giao thông tin tài khoản.'),
    stepsEl,
    h('div', { class: 'wizard' }, body, side),
  );
  paint();
}


