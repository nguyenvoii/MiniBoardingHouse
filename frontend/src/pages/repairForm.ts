import { h, busy } from '../lib/dom';
import { icon, type IconName } from '../lib/icons';
import { api, errText } from '../lib/api';
import { money } from '../lib/format';
import { field, formError, input, openDialog, remotePicker, select, toast } from '../ui/kit';
import { liveContracts } from '../data/live';
import './repairForm.css';

export interface RepairCategory { categoryId: number; categoryCode: string; categoryName: string; isActive: boolean }
export interface RepairPrice {
  priceId: number; categoryId: number; categoryCode: string; categoryName: string; categoryActive: boolean;
  name: string; unitPrice: number; unit: string; payer: string; active: boolean;
}
export interface PricedItem {
  priceId: number; name: string; unitPrice: number; unit: string; payer: string; quantity: number; subtotal: number;
}
export const payerLabel = (payer: string) => payer === 'TENANT' ? 'Người thuê chịu' : 'Chủ trọ chịu';
const vnd = (amount: number) => `${money(amount)} ₫`;
const categoryIcon: Record<string, IconName> = {
  ELECTRIC_ISSUE: 'zap', WATER_ISSUE: 'water', AIR_CONDITIONER: 'snow', DOOR_LOCK: 'key',
  INTERNET: 'router', METER_CHECK: 'calc',
};
const normalize = (s: string) => s.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/g, 'd');

/** tenantView: người thuê chỉ thấy phần mình chịu; hạng mục chủ trọ chịu hiện 0 ₫ và không cộng vào chi phí dự kiến. */
export function repairEstimate(items: PricedItem[] | undefined, estimate?: number | null, tenantView = false): HTMLElement | null {
  if (!items?.length || estimate == null) return null;
  const total = tenantView ? items.filter((p) => p.payer === 'TENANT').reduce((sum, p) => sum + p.subtotal, 0) : estimate;
  return h('div', { class: 'repair-estimate' },
    h('strong', null, tenantView ? `Phần bạn chịu dự kiến ${vnd(total)}` : `Chi phí dự kiến ${vnd(total)}`),
    h('ul', null, ...items.map((p) => h('li', null, tenantView && p.payer !== 'TENANT'
      ? `${p.name} · ${p.quantity.toLocaleString('vi-VN')} ${p.unit} · Chủ trọ chịu: ${vnd(0)}`
      : `${p.name} · ${p.quantity.toLocaleString('vi-VN')} ${p.unit} × ${vnd(p.unitPrice)} · ${payerLabel(p.payer)} mặc định`))));
}

interface RoomChoice { roomId: number; roomCode: string; tenantId?: number; tenantName?: string }

export function openRepairForm(tenant: boolean, done: () => void): void {
  const title = tenant ? 'Báo sự cố' : 'Tạo yêu cầu sửa chữa';
  const prefix = tenant ? '/api/me' : '/api';
  const d = openDialog(title, { width: 680 });
  const content = h('div', { class: 'repair-form' });
  const error = h('div');
  d.body.append(error, content);
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'));
  const submit = h('button', { class: 'btn', disabled: true }, tenant ? 'Gửi yêu cầu' : 'Tạo yêu cầu');
  d.foot.append(submit);

  async function load(): Promise<void> {
    error.replaceChildren();
    content.replaceChildren(h('p', { class: 'muted', role: 'status' }, 'Đang tải phòng và bảng giá…'));
    try {
      const [rooms, prices, categories] = await Promise.all([
        tenant ? api.get<RoomChoice[]>('/api/me/rooms') : liveContracts(),
        api.get<RepairPrice[]>(`${prefix}/repair-prices`),
        api.get<RepairCategory[]>(`${prefix}/incident-categories?type=INCIDENT&active=true`),
      ]);
      const eligible = [...new Map(rooms.map((r) => [r.roomId, r])).values()];
      if (!eligible.length || !categories.length) {
        content.replaceChildren(formError(!eligible.length ? 'Chưa có phòng đang thuê.' : 'Chưa có nhóm sự cố đang dùng.'));
        return;
      }
      render(eligible, prices, categories);
      submit.disabled = false;
    } catch (e) {
      content.replaceChildren(formError(errText(e)), h('button', { class: 'btn secondary', onclick: load }, 'Tải lại'));
    }
  }

  function render(rooms: RoomChoice[], prices: RepairPrice[], categories: RepairCategory[]): void {
    const room = remotePicker(async (q) => rooms.filter((r) => normalize(`${r.roomCode} ${r.tenantName ?? ''}`).includes(normalize(q)))
      .slice(0, 12).map((r) => [String(r.roomId), r.tenantName ? `${r.roomCode} · ${r.tenantName}` : r.roomCode]),
    { label: 'Phòng', placeholder: tenant ? 'Tìm theo mã phòng…' : 'Tìm mã phòng hoặc tên người thuê…' });
    room.input.id = 'repair-room';
    const ownRoom = tenant && rooms.length === 1 ? rooms[0] : undefined;
    const quantities = new Map<number, HTMLInputElement>();
    const estimate = h('div', { class: 'repair-total', 'aria-live': 'polite' });
    const desc = h('textarea', { class: 'textarea', rows: 2, maxlength: 1000, placeholder: 'Ví dụ: Vòi lavabo bị rò nước' });
    const photo = input({ type: 'file', accept: 'image/*' });
    const priority = select([['NORMAL', 'Bình thường'], ['URGENT', 'Khẩn cấp'], ['LOW', 'Thấp']], 'NORMAL');
    const other = select([['', 'Chọn nhóm sự cố'], ...categories.map((c): [string, string] => [c.categoryCode, c.categoryName])]);
    const otherDetails = h('details', { open: !prices.length }, h('summary', null, 'Báo sự cố ngoài bảng giá'),
      field('Nhóm sự cố', other));
    const cards = prices.map((p) => {
      const count = input({ type: 'number', value: 1, min: p.unit === 'm²' ? '0.01' : '1', max: 1000,
        step: p.unit === 'm²' ? '0.01' : '1', 'aria-label': `${p.name} · Số lượng (${p.unit})` });
      const countField = field(`Số lượng (${p.unit})`, count);
      countField.hidden = true;
      const b = h('button', { type: 'button', class: 'btn secondary repair-card', 'aria-pressed': 'false' },
        icon(categoryIcon[p.categoryCode] ?? 'wrench', 20),
        h('span', null, h('strong', null, p.name),
          h('span', null, tenant && p.payer !== 'TENANT' ? `${vnd(0)}/${p.unit}` : `${vnd(p.unitPrice)}/${p.unit}`),
          h('small', { class: 'muted' }, `Mặc định: ${payerLabel(p.payer).toLowerCase()}`)));
      b.addEventListener('click', () => {
        error.replaceChildren();
        if (quantities.has(p.priceId)) {
          quantities.delete(p.priceId);
        } else {
          const selectedGroup = prices.find((item) => quantities.has(item.priceId))?.categoryCode;
          if (selectedGroup && selectedGroup !== p.categoryCode) {
            error.replaceChildren(formError('Mỗi yêu cầu chỉ gồm một nhóm sự cố. Bỏ chọn hạng mục cũ để đổi nhóm.'));
            error.scrollIntoView({ block: 'nearest' });
            return;
          }
          quantities.set(p.priceId, count);
          other.value = '';
        }
        sync();
      });
      count.addEventListener('input', () => updateEstimate());
      return { p, b, countField, root: h('div', null, b, countField) };
    });
    const grid = h('div', { class: 'repair-cards' }, cards.map((c) => c.root));
    const search = input({ type: 'search', placeholder: 'Tìm theo tên hạng mục…', 'aria-label': 'Tìm hạng mục' });
    const noMatch = h('p', { class: 'muted', hidden: true }, 'Không tìm thấy hạng mục.');
    search.addEventListener('input', () => {
      for (const c of cards) c.root.hidden = !quantities.has(c.p.priceId) && !normalize(c.p.name).includes(normalize(search.value.trim()));
      noMatch.hidden = cards.some((c) => !c.root.hidden);
    });
    other.addEventListener('change', () => { if (other.value) quantities.clear(); sync(); });
    const selected = () => prices.filter((p) => quantities.has(p.priceId));
    function updateEstimate() {
      const chosen = selected();
      const valid = [...quantities.values()].every((q) => q.value !== '' && q.checkValidity());
      const total = chosen.reduce((sum, p) => {
        if (tenant && p.payer !== 'TENANT') return sum; // chủ trọ chịu thì người thuê thấy 0 ₫
        const hundredths = Math.round(Number(quantities.get(p.priceId)!.value) * 100);
        return sum + Math.round(p.unitPrice * hundredths / 100);
      }, 0);
      estimate.replaceChildren(h('strong', null, tenant ? 'Phần bạn chịu dự kiến' : 'Chi phí dự kiến'), h('strong', null,
        valid && chosen.length ? vnd(total) : 'Chưa xác định'));
    }
    function sync() {
      for (const c of cards) {
        const checked = quantities.has(c.p.priceId);
        c.b.setAttribute('aria-pressed', String(checked));
        c.countField.hidden = !checked;
      }
      search.dispatchEvent(new Event('input'));
      updateEstimate();
    }
    content.replaceChildren(ownRoom
      ? h('div', { class: 'repair-room' }, h('strong', null, 'Phòng'), h('span', null, ownRoom.roomCode))
      : h('div', { class: 'field' }, h('label', { for: 'repair-room' }, 'Phòng'), room.root),
      h('section', { 'aria-label': 'Bảng giá sửa chữa' }, h('h3', null, 'Hạng mục sửa chữa'),
        prices.length > 8 ? search : null, prices.length ? grid : h('p', { class: 'muted' }, 'Chưa có hạng mục niêm yết.'),
        prices.length ? noMatch : null, otherDetails),
      field('Mô tả ngắn', desc, 'Có thể để trống khi đã chọn hạng mục niêm yết.'), estimate,
      h('details', null, h('summary', null, 'Thêm chi tiết'), field('Ảnh sự cố (tùy chọn)', photo), field('Mức độ', priority)));
    updateEstimate();

    submit.addEventListener('click', () => void busy(submit, async () => {
      const fail = (message: string) => { error.replaceChildren(formError(message)); error.scrollIntoView({ block: 'nearest' }); };
      error.replaceChildren();
      const target = ownRoom ?? rooms.find((r) => String(r.roomId) === room.value());
      if (!target) { fail('Chọn phòng cần sửa chữa.'); room.input.focus(); return; }
      const chosen = selected();
      const category = chosen[0]?.categoryCode ?? other.value;
      if (!category) { fail('Chọn hạng mục hoặc nhóm sự cố.'); return; }
      if (!desc.value.trim() && !chosen.length) { fail('Nhập mô tả ngắn về sự cố.'); desc.focus(); return; }
      for (const q of quantities.values()) {
        if (!q.value || !q.reportValidity()) { fail('Nhập số lượng hợp lệ cho hạng mục.'); return; }
      }
      const body = { roomId: target.roomId, tenantId: target.tenantId, category,
        description: desc.value.trim(), priority: priority.value,
        items: chosen.map((p) => ({ priceId: p.priceId, quantity: Number(quantities.get(p.priceId)!.value), unitPrice: p.unitPrice })) };
      const path = `${prefix}/maintenance-requests`;
      try {
        const file = photo.files?.[0];
        if (file) {
          if (file.size > 5 * 1024 * 1024) { fail('Ảnh tối đa 5 MB.'); return; }
          const form = new FormData();
          form.append('request', new Blob([JSON.stringify(body)], { type: 'application/json' }));
          form.append('file', file);
          await api.uploadForm(path, form);
        } else {
          await api.post(path, body);
        }
        d.close();
        toast(tenant ? 'Đã gửi yêu cầu' : 'Đã tạo yêu cầu');
        done();
      } catch (e) { fail(errText(e)); }
    }));
  }
  void load();
}
