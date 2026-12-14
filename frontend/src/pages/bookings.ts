import { optionPicker, roomOption } from '../ui/roomPicker';
import type { LiveRoom } from '../data/live';
import { busy, h } from '../lib/dom';
import { api, errText } from '../lib/api';
import { date, dateTime, isoDay, money } from '../lib/format';
import { confirmDialog, field, formError, input, openDialog, statusBadge, table, toast } from '../ui/kit';
import { tenantLink } from './tenants';

interface AvailableRoom { roomId: number; roomCode: string; maxOccupants: number; roomTypeName?: string | null }
interface Booking {
  bookingId: number;
  roomId: number;
  roomCode: string;
  tenantId: number | null;
  tenantName: string;
  tenantPhone: string;
  expectedStartDate: string;
  occupantsCount: number;
  depositPaid: number;
  status: string;
  rejectionReason: string | null;
  holdUntil: string | null;
  depositOutcome?: string | null;
  depositOutcomeNote?: string | null;
}

const OUTCOME_LABEL: Record<string, string> = {
  REFUNDED: 'Đã hoàn lại cọc', FORFEITED: 'Đã tịch thu cọc (khách bỏ)', REFUNDED_WITH_PENALTY: 'Hoàn cọc kèm bồi thường',
};
const OUTCOME_CHOICES: Array<[string, string, string]> = [
  ['REFUNDED', 'Hoàn lại cọc', 'Trả lại đủ tiền cọc cho khách.'],
  ['FORFEITED', 'Tịch thu cọc (khách bỏ)', 'Khách tự bỏ giữ chỗ nên bạn giữ lại tiền cọc (Điều 328 Bộ luật Dân sự: bên đặt cọc từ chối thì mất cọc).'],
  ['REFUNDED_WITH_PENALTY', 'Hoàn cọc kèm bồi thường (chủ trọ hủy)', 'Bạn hủy hoặc từ chối sau khi đã nhận cọc: hoàn lại cọc và trả thêm một khoản tương đương, trừ khi hai bên đã thỏa thuận khác.'],
];

/** Chọn cách xử lý tiền cọc khi hủy hoặc từ chối giữ chỗ đã nhận cọc. Trả về nơi đặt vào hộp thoại và hàm lấy lựa chọn. */
function depositOutcomePicker(booking: Booking, allowed: string[]): { node: HTMLElement; value: () => { depositOutcome: string; depositOutcomeNote: string | null } | string } {
  const name = 'outcome-' + booking.bookingId;
  const note = input({ maxlength: '255', placeholder: 'Ví dụ: đã chuyển khoản hoàn ngày 10/12' });
  const radios = OUTCOME_CHOICES.filter(([v]) => allowed.includes(v)).map(([v, label, help]) => {
    const r = h('input', { type: 'radio', name, value: v, id: `${name}-${v}` }) as HTMLInputElement;
    return { v, r, row: h('label', { class: 'cf-check', for: r.id }, r, h('span', null, h('b', null, label), h('small', null, help))) };
  });
  const node = h('div', { class: 'field' },
    h('p', null, h('b', null, `Phòng ${booking.roomCode} đã nhận cọc ${money(booking.depositPaid)} ₫. Chọn cách xử lý tiền cọc:`)),
    h('div', { style: 'display:grid;gap:8px' }, ...radios.map((x) => x.row)),
    field('Ghi chú xử lý cọc (không bắt buộc)', note));
  return {
    node,
    value: () => {
      const chosen = radios.find((x) => x.r.checked);
      if (!chosen) return 'Chưa chọn cách xử lý tiền cọc. Chọn một trong các lựa chọn phía trên.';
      return { depositOutcome: chosen.v, depositOutcomeNote: note.value.trim() || null };
    },
  };
}

export function requestBooking(guest = false): void {
  const dialog = openDialog('Gửi yêu cầu thuê phòng');
  const error = h('div', { role: 'alert' }, 'Đang tải phòng trống…');
  let options: Array<[string, string]> = [];
  const room = optionPicker(() => options, 'Tìm phòng trống');
  const name = input({ maxlength: '100', required: true, autocomplete: 'name' });
  const phone = input({ type: 'tel', maxlength: '20', required: true, autocomplete: 'tel' });
  const start = input({ type: 'date', min: isoDay(), required: true });
  const occupants = input({ type: 'number', min: '1', step: '1', value: '1', required: true });
  const send = h('button', { class: 'btn', disabled: true }, 'Gửi yêu cầu');
  dialog.body.append(error, field('Phòng trống', room.root), ...(guest ? [field('Họ tên khách', name), field('Số điện thoại khách', phone)] : []), field('Ngày dự kiến thuê', start), field('Số người ở', occupants));
  dialog.foot.append(h('button', { class: 'btn secondary', onclick: dialog.close }, 'Đóng'), send);
  void api.get<AvailableRoom[]>(guest ? '/api/public/booking/rooms' : '/api/me/bookings/available-rooms').then((rooms) => {
    options = rooms.map((item) => [String(item.roomId), [item.roomCode, item.roomTypeName, 'Tối đa ' + item.maxOccupants + ' người'].filter(Boolean).join(' · ')]);
    error.textContent = rooms.length ? '' : 'Hiện chưa có phòng trống.';
    send.disabled = !rooms.length;
  }).catch((e) => error.replaceChildren(formError(errText(e))));
  send.addEventListener('click', () => busy(send, async () => {
    if (!room.value() || !start.checkValidity() || !occupants.checkValidity() || (guest && (!name.value.trim() || !phone.value.trim()))) {
      error.replaceChildren(formError(guest ? 'Nhập phòng, họ tên, số điện thoại, ngày thuê và số người ở.' : 'Chọn phòng, ngày thuê và số người ở.'));
      return;
    }
    try {
      await api.post(guest ? '/api/public/booking' : '/api/me/bookings', {
        ...(guest ? { fullName: name.value.trim(), phoneNumber: phone.value.trim() } : {}),
        roomId: Number(room.value()), expectedStartDate: start.value, occupantsCount: occupants.valueAsNumber,
      });
      dialog.close();
      toast('Đã gửi yêu cầu. Chủ trọ sẽ xem xét và liên hệ.');
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
}

export function manageBookings(rooms: LiveRoom[]): void {
  const dialog = openDialog('Yêu cầu thuê phòng', { width: 900 });
  const roomIds = new Set(rooms.map((room) => room.roomId));
  const body = h('div', null, 'Đang tải yêu cầu…');
  const vacant = rooms.filter((room) => room.status === 'VACANT' && !room.holdUntil);
  dialog.body.append(h('div', { class: 'toolbar' }, h('button', { class: 'btn secondary', disabled: !vacant.length, onclick: () => createGuestBooking(vacant, reload) }, 'Nhập yêu cầu của khách')), body);
  dialog.foot.append(h('button', { class: 'btn secondary', onclick: dialog.close }, 'Đóng'));
  const reload = async () => {
    try {
      const all = await api.get<Booking[]>('/api/chi/bookings');
      body.replaceChildren(table<Booking>([
        { key: 'room', label: 'Phòng', render: (b) => b.roomCode },
        { key: 'tenant', label: 'Khách', render: (b) => h('div', null, tenantLink(b.tenantName, b.tenantId), h('div', { class: 'muted' }, b.tenantPhone)) },
        { key: 'day', label: 'Ngày thuê', render: (b) => date(b.expectedStartDate) },
        { key: 'people', label: 'Số người', render: (b) => String(b.occupantsCount) },
        { key: 'deposit', label: 'Đã cọc (₫)', render: (b) => money(b.depositPaid) },
        { key: 'status', label: 'Trạng thái', render: (b) => h('div', null, statusBadge(b.status), b.holdUntil ? h('p', null, 'Giữ đến ' + dateTime(b.holdUntil)) : null, b.depositOutcome ? h('p', null, OUTCOME_LABEL[b.depositOutcome] ?? b.depositOutcome) : null, b.rejectionReason ? h('p', null, b.rejectionReason) : null) },
        { key: 'action', label: '', render: (b) => bookingActions(b, reload) ?? "" },
      ], all.filter((b) => roomIds.has(b.roomId))));
    } catch (e) { body.replaceChildren(formError(errText(e))); }
  };
  void reload();
}

function createGuestBooking(rooms: LiveRoom[], reload: () => Promise<void>): void {
  const dialog = openDialog('Nhập yêu cầu của khách');
  const error = h('div', { role: 'alert' });
  const room = optionPicker(() => rooms.map((r) => roomOption(r)), 'Tìm phòng trống');
  const name = input({ required: true, maxlength: '100', autocomplete: 'name' });
  const phone = input({ type: 'tel', required: true, maxlength: '20', autocomplete: 'tel' });
  const start = input({ type: 'date', min: isoDay(), required: true });
  const occupants = input({ type: 'number', min: '1', step: '1', value: '1', required: true });
  const save = h('button', { class: 'btn' }, 'Lưu yêu cầu');
  dialog.body.append(error, field('Phòng trống', room.root), field('Họ tên khách', name), field('Số điện thoại khách', phone),
    field('Ngày dự kiến thuê', start), field('Số người ở', occupants));
  dialog.foot.append(h('button', { class: 'btn secondary', onclick: dialog.close }, 'Hủy'), save);
  save.addEventListener('click', () => busy(save, async () => {
    if (!room.value() || !name.value.trim() || !phone.value.trim() || !start.checkValidity() || !occupants.checkValidity()) {
      error.replaceChildren(formError('Chọn phòng, nhập họ tên, số điện thoại, ngày thuê và số người ở.'));
      return;
    }
    try {
      await api.post('/api/chi/bookings/public-request', {
        roomId: Number(room.value()), fullName: name.value.trim(), phoneNumber: phone.value.trim(),
        expectedStartDate: start.value, occupantsCount: occupants.valueAsNumber,
      });
      dialog.close();
      await reload();
      toast('Đã lưu yêu cầu của khách');
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
}

function bookingActions(booking: Booking, reload: () => Promise<void>): HTMLElement | null {
  if (booking.status !== 'PENDING' && booking.status !== 'APPROVED') return null;
  const path = '/api/chi/bookings/' + booking.bookingId;
  const approve = h('button', { class: 'btn secondary sm', onclick: () => approveBooking(booking, reload) }, 'Duyệt');
  const cancel = h('button', { class: 'btn secondary sm' }, 'Hủy giữ chỗ');
  cancel.addEventListener('click', () => busy(cancel, async () => {
    if (booking.depositPaid > 0) { cancelWithDeposit(booking, reload); return; }
    if (!await confirmDialog('Hủy giữ chỗ',
      `Hủy giữ chỗ phòng ${booking.roomCode} cho ${booking.tenantName}. Phòng có thể được giữ cho người khác; tiền đã nhận không tự hoàn.`,
      'Hủy giữ chỗ', true, () => api.patch(path + '/cancel'))) return;
    toast('Đã hủy giữ chỗ'); await reload();
  }));
  return h('div', { class: 'row-actions' },
    booking.status === 'PENDING' ? approve : null,
    booking.status === 'PENDING' ? h('button', { class: 'btn secondary sm', onclick: () => editBooking(booking, 'reject', reload) }, 'Từ chối') : null,
    h('button', { class: 'btn secondary sm', onclick: () => editBooking(booking, 'deposit', reload) }, 'Ghi nhận cọc'),
    booking.status === 'APPROVED' ? cancel : null);
}

function cancelWithDeposit(booking: Booking, reload: () => Promise<void>): void {
  const dialog = openDialog('Hủy giữ chỗ và xử lý tiền cọc', { width: 560 });
  const error = h('div', { role: 'alert' });
  const picker = depositOutcomePicker(booking, ['REFUNDED', 'FORFEITED', 'REFUNDED_WITH_PENALTY']);
  const save = h('button', { class: 'btn danger' }, 'Hủy giữ chỗ');
  dialog.body.append(h('p', null, `Hủy giữ chỗ phòng ${booking.roomCode} cho ${booking.tenantName}. Phòng có thể được giữ cho người khác.`), error, picker.node);
  dialog.foot.append(h('button', { class: 'btn secondary', onclick: dialog.close }, 'Quay lại'), save);
  save.addEventListener('click', () => busy(save, async () => {
    const chosen = picker.value();
    if (typeof chosen === 'string') { error.replaceChildren(formError(chosen)); return; }
    try {
      await api.patch('/api/chi/bookings/' + booking.bookingId + '/cancel', chosen);
      dialog.close(); toast('Đã hủy giữ chỗ'); await reload();
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
}

function approveBooking(booking: Booking, reload: () => Promise<void>): void {
  const dialog = openDialog('Duyệt yêu cầu thuê');
  const error = h('div', { role: 'alert' });
  const until = input({ type: 'datetime-local', required: true });
  const save = h('button', { class: 'btn' }, 'Giữ phòng');
  dialog.body.append(error,
    h('p', null, `Duyệt giữ phòng ${booking.roomCode} cho ${booking.tenantName} (${booking.tenantPhone}). Phòng sẽ được giữ đến thời điểm bạn chọn.`),
    field('Giữ phòng đến', until, 'Theo giờ địa phương của khu trọ'));
  dialog.foot.append(h('button', { class: 'btn secondary', onclick: dialog.close }, 'Hủy'), save);
  save.addEventListener('click', () => busy(save, async () => {
    if (!until.value) { error.replaceChildren(formError('Chọn thời điểm hết hạn.')); return; }
    try {
      await api.patch('/api/chi/bookings/' + booking.bookingId + '/approve', { holdUntil: until.value });
      dialog.close();
      await reload();
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
}

function editBooking(booking: Booking, action: 'reject' | 'deposit', reload: () => Promise<void>): void {
  const rejecting = action === 'reject';
  const dialog = openDialog(rejecting ? 'Từ chối yêu cầu thuê' : 'Ghi nhận cọc giữ chỗ');
  const error = h('div', { role: 'alert' });
  const value = rejecting ? input({ maxlength: '255', required: true })
    : input({ type: 'number', min: '0', step: '1', required: true, value: String(booking.depositPaid) });
  const save = h('button', { class: rejecting ? 'btn danger' : 'btn' }, rejecting ? 'Từ chối yêu cầu' : 'Ghi nhận cọc');
  const outcome = rejecting && booking.depositPaid > 0 ? depositOutcomePicker(booking, ['REFUNDED', 'REFUNDED_WITH_PENALTY']) : null;
  dialog.body.append(h('p', null, `${booking.tenantName}, phòng ${booking.roomCode}. ${rejecting
    ? 'Yêu cầu thuê sẽ dừng xử lý và khách có thể xem lý do.' : 'Số tiền này sẽ được ghi vào hồ sơ giữ chỗ. Mỗi phòng chỉ nhận cọc của một người; nếu phòng đang có yêu cầu khác chưa xử lý, hãy duyệt hoặc từ chối yêu cầu đó trước.'}`), error,
    field(rejecting ? 'Lý do từ chối' : 'Tổng tiền cọc đã nhận (₫)', value), ...(outcome ? [outcome.node] : []));
  const back = h('button', { class: 'btn secondary', onclick: dialog.close }, 'Hủy bỏ');
  dialog.foot.append(back, save);
  if (rejecting) back.focus();
  save.addEventListener('click', () => busy(save, async () => {
    if (!value.value.trim() || !value.checkValidity()) {
      error.replaceChildren(formError('Nhập giá trị hợp lệ.'));
      return;
    }
    let extra: { depositOutcome: string; depositOutcomeNote: string | null } | Record<string, never> = {};
    if (outcome) {
      const chosen = outcome.value();
      if (typeof chosen === 'string') { error.replaceChildren(formError(chosen)); return; }
      extra = chosen;
    }
    try {
      await api.patch('/api/chi/bookings/' + booking.bookingId + '/' + action,
        rejecting ? { rejectionReason: value.value.trim(), ...extra } : { depositPaid: value.valueAsNumber });
      dialog.close(); await reload();
    } catch (e) { error.replaceChildren(formError(errText(e))); }
  }));
}
