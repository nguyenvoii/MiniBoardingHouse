import { api, ApiError, errText } from '../lib/api';
import { busy, h } from '../lib/dom';
import { icon } from '../lib/icons';
import { confirmDialog, field, formError, input, openDialog, select, table, toast } from '../ui/kit';
import { invoiceMoney } from './invoiceStatementView';

export const CHARGE_TYPES: Record<string, string> = {
  DAMAGE: 'Hư hỏng/đập phá đồ đạc',
  LOST_ITEM: 'Mất chìa khóa/thẻ',
  CLEANING: 'Vệ sinh đặc biệt',
  OTHER: 'Khác',
  DISCOUNT: 'Giảm trừ một lần',
};

interface Charge {
  chargeId: number; type: string; description: string; amount: number; note: string | null;
  status: 'PENDING' | 'BILLED' | 'CANCELLED'; cancelReason: string | null; settled: boolean;
}

interface ChargeOverview { canCreate: boolean; charges: Charge[]; cancellableBilledIds: number[] }

const STATUS = {
  PENDING: ['Chờ tính tiền', 'wait'],
  BILLED: ['Đã vào kỳ tính tiền', 'ok'],
  CANCELLED: ['Đã hủy', 'off'],
};

const chargeError = (e: unknown) => formError(e instanceof ApiError ? e.message : errText(e));

export function contractCharges(contractPath: string, contract: { contractCode: string; roomCode: string; tenantName: string }): HTMLElement {
  const subject = `${contract.contractCode} của ${contract.tenantName}, phòng ${contract.roomCode}`;
  const path = `${contractPath}/charges`;
  const body = h('div');
  const actions = h('div');
  let loadSequence = 0;
  const load = async () => {
    const sequence = ++loadSequence;
    actions.replaceChildren();
    body.replaceChildren(h('p', { class: 'muted', role: 'status' }, 'Đang tải khoản phát sinh…'));
    try {
      const { canCreate, charges, cancellableBilledIds } = await api.get<ChargeOverview>(`${path}/overview`);
      if (sequence !== loadSequence) return;
      if (canCreate) actions.append(h('button', { class: 'btn', onclick: () => createCharge(path, subject, load) },
        icon('plus', 16), 'Ghi khoản phát sinh'));
      const cancellable = new Set(cancellableBilledIds);
      body.replaceChildren(table<Charge>([
        { key: 'description', label: 'Khoản', render: (c) => h('div', null,
          h('b', null, c.description), h('div', { class: 'muted' }, CHARGE_TYPES[c.type]),
          c.note ? h('div', { class: 'muted' }, c.note) : null,
          c.cancelReason ? h('div', { class: 'muted' }, `Lý do hủy: ${c.cancelReason}`) : null) },
        { key: 'amount', label: 'Số tiền', num: true,
          render: (c) => invoiceMoney(c.type === 'DISCOUNT' ? -c.amount : c.amount) },
        { key: 'status', label: 'Trạng thái',
          render: (c) => h('span', { class: `st ${STATUS[c.status][1]}` }, c.settled ? 'Đã quyết toán' : STATUS[c.status][0]) },
        { key: 'action', label: '',
          render: (c) => !c.settled && (c.status === 'PENDING' || (c.status === 'BILLED' && cancellable.has(c.chargeId))) ? h('button', {
            class: 'btn secondary sm', 'aria-label': `Hủy khoản ${c.description}`,
            onclick: () => cancelCharge(path, subject, c, load),
          }, 'Hủy khoản') : '' },
      ], charges, { empty: h('p', { class: 'muted' }, 'Chưa có khoản phát sinh.') }));
    } catch (e) {
      if (sequence !== loadSequence) return;
      body.replaceChildren(chargeError(e), h('button', { class: 'btn secondary sm', onclick: load }, 'Thử lại'));
    }
  };
  void load();
  return h('section', null,
    h('div', { class: 'toolbar' }, h('h3', null, 'Khoản phát sinh'), h('span', { class: 'grow' }), actions), body);
}

function createCharge(path: string, subject: string, reload: () => Promise<void>): void {
  const d = openDialog('Ghi khoản phát sinh');
  const error = h('div');
  const type = select(Object.entries(CHARGE_TYPES), 'DAMAGE');
  const description = input({ required: true, minlength: '3', maxlength: '200' });
  const amount = input({ type: 'number', min: '0.01', max: '100000000', step: '0.01', required: true });
  const note = h('textarea', { class: 'textarea', maxlength: '255' }) as HTMLTextAreaElement;
  d.body.append(error, field('Loại khoản', type), field('Mô tả', description),
    field('Số tiền (₫)', amount, 'Nhập số dương. Hệ thống tự trừ nếu chọn giảm trừ.'), field('Ghi chú', note));
  const save = h('button', { class: 'btn' }, 'Tiếp tục');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), save);
  save.addEventListener('click', () => void busy(save, async () => {
    error.replaceChildren();
    if (description.value.trim().length < 3 || !amount.checkValidity()) {
      error.append(formError('Nhập mô tả từ 3 đến 200 ký tự và số tiền từ 0,01 đến 100.000.000 đồng.'));
      return;
    }
    const payload = { type: type.value, description: description.value, amount: Number(amount.value), note: note.value };
    const effect = payload.type === 'DISCOUNT'
      ? 'Khoản này sẽ được giảm trừ trên hóa đơn kỳ tính tiền gần nhất từ tháng này trở đi.'
      : 'Khoản này sẽ cộng vào hóa đơn kỳ tính tiền gần nhất từ tháng này trở đi.';
    if (!await confirmDialog('Xác nhận ghi khoản phát sinh',
      `${payload.description} · ${invoiceMoney(payload.amount)} · Hợp đồng ${subject}. ${effect}`, 'Xác nhận ghi khoản')) return;
    try {
      await api.post<Charge>(path, payload);
      d.close();
      toast('Đã ghi khoản phát sinh');
      void reload();
    } catch (e) {
      if (e instanceof ApiError && e.status === 409 && e.message.startsWith('Giảm trừ vượt tổng tiền của phòng trong kỳ ')) {
        error.replaceChildren(chargeError(e));
        save.remove(); // Máy chủ đã lưu khoản ở trạng thái Chờ tính tiền.
        void reload();
        return;
      }
      error.replaceChildren(chargeError(e));
    }
  }));
}

function cancelCharge(path: string, subject: string, charge: Charge, reload: () => Promise<void>): void {
  const d = openDialog('Hủy khoản phát sinh');
  const error = h('div');
  const reason = h('textarea', { class: 'textarea', required: true, minlength: '10', maxlength: '255' }) as HTMLTextAreaElement;
  const effect = charge.status === 'BILLED' ? 'Dòng tương ứng sẽ bị xóa khỏi bảng tính nháp và tổng tiền được tính lại.'
    : 'Khoản chờ này sẽ không được đưa vào kỳ tính tiền.';
  d.body.append(h('p', null, `Hủy “${charge.description}” (${invoiceMoney(charge.type === 'DISCOUNT' ? -charge.amount : charge.amount)}) của hợp đồng ${subject}. ${effect}`),
    error, field('Lý do hủy', reason, 'Ít nhất 10 ký tự.'));
  const save = h('button', { class: 'btn danger' }, 'Xác nhận hủy khoản');
  const back = h('button', { class: 'btn secondary', onclick: d.close }, 'Quay lại');
  d.foot.append(back, save);
  back.focus();
  save.addEventListener('click', () => void busy(save, async () => {
    error.replaceChildren();
    if (reason.value.trim().length < 10) {
      error.append(formError('Lý do hủy phải từ 10 đến 255 ký tự.'));
      return;
    }
    try {
      await api.post<Charge>(`${path}/${charge.chargeId}/cancel`, { reason: reason.value });
      d.close();
      toast('Đã hủy khoản phát sinh');
      void reload();
    } catch (e) { error.replaceChildren(chargeError(e)); }
  }));
}
