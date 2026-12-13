import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText, PROPERTY_ID } from '../lib/api';
import { money } from '../lib/format';
import { field, formError, input, openDialog, select, toast } from './kit';

export interface UtilityConfig { electricMode: string; waterMode: string; waterFixedPrice: number | null; sharedAllocation?: string }
interface RoomConfig { electricMode: string | null; waterMode: string | null; waterFixedPrice: number | null; effective: { electricMode: string; waterMode: string; waterFixedPrice: number | null } }

const ELECTRIC: Array<[string, string]> = [['BY_METER', 'Theo công tơ của từng phòng'], ['SHARED', 'Chia theo công tơ tổng của khu']];
const WATER: Array<[string, string]> = [['BY_METER', 'Theo công tơ của từng phòng'], ['FIXED_ROOM', 'Cố định theo phòng'], ['PER_PERSON', 'Cố định theo người'], ['SHARED', 'Chia theo công tơ tổng của khu']];
const ALLOCATION: Array<[string, string]> = [['PER_RESIDENT', 'Theo số người ở'], ['PER_ROOM', 'Theo số phòng']];

const label = (list: Array<[string, string]>, v: string) => list.find(([k]) => k === v)?.[1] ?? v;
const needsPrice = (water: string) => water === 'FIXED_ROOM' || water === 'PER_PERSON';
const priceUnit = (water: string) => (water === 'PER_PERSON' ? '₫/người/tháng' : '₫/phòng/tháng');

/** Mô tả ngắn một cách tính để chủ trọ đọc nhanh. */
export function utilityText(c: { electricMode: string; waterMode: string; waterFixedPrice: number | null }): string {
  const water = needsPrice(c.waterMode) ? `${label(WATER, c.waterMode)} ${c.waterFixedPrice != null ? money(c.waterFixedPrice) : '?'} ${priceUnit(c.waterMode)}` : label(WATER, c.waterMode);
  return `Điện: ${label(ELECTRIC, c.electricMode).toLowerCase()} · Nước: ${water.charAt(0).toLowerCase() + water.slice(1)}`;
}

/** Các ô chọn dùng chung cho khu và phòng; allowInherit thêm lựa chọn "Theo khu" (phòng). */
function modeControls(initial: { electric: string; water: string; price: number | null; allocation?: string }, opts: { inherit: boolean; allocation: boolean }) {
  const inherit: Array<[string, string]> = opts.inherit ? [['', 'Theo cấu hình của khu']] : [];
  const electric = select([...inherit, ...ELECTRIC], initial.electric);
  const water = select([...inherit, ...WATER], initial.water);
  const price = input({ type: 'number', min: '0', step: '1000', value: initial.price == null ? '' : String(initial.price), class: 'input num-in' });
  const priceField = field('Giá nước cố định', price);
  const alloc = select(ALLOCATION, initial.allocation ?? 'PER_RESIDENT');
  const allocField = field('Cách chia công tơ tổng', alloc, 'Dùng cho điện hoặc nước chia theo công tơ tổng. Nhập số tiền cần chia ở Chi phí vận hành, nhóm "Điện công tơ tổng" hoặc "Nước công tơ tổng".');
  const sync = () => {
    const w = water.value;
    priceField.hidden = !needsPrice(w);
    (priceField.querySelector('label') as HTMLElement).textContent = `Giá nước cố định (${priceUnit(w)})`;
    allocField.hidden = !(opts.allocation && (electric.value === 'SHARED' || w === 'SHARED'));
  };
  water.addEventListener('change', sync); electric.addEventListener('change', sync);
  sync();
  return { electric, water, price, alloc, priceField, allocField, sync };
}

const NOTE = 'Chỉ áp dụng cho hợp đồng lập mới. Hợp đồng đang có và hóa đơn đã phát hành giữ nguyên cách tính đã thỏa thuận.';

/** Tab Cài đặt: cách tính điện nước mặc định của khu. */
export async function utilityModeTab(): Promise<HTMLElement> {
  const cfg = await api.get<UtilityConfig>(`/api/properties/${PROPERTY_ID}/utility-config`);
  const c = modeControls({ electric: cfg.electricMode, water: cfg.waterMode, price: cfg.waterFixedPrice, allocation: cfg.sharedAllocation }, { inherit: false, allocation: true });
  const err = h('div');
  const save = h('button', { class: 'btn', type: 'button' }, 'Lưu cách tính');
  save.addEventListener('click', () => busy(save, async () => {
    err.replaceChildren();
    if (needsPrice(c.water.value) && !(Number(c.price.value) > 0)) { err.replaceChildren(formError('Nhập giá nước cố định lớn hơn 0.')); return; }
    try {
      await api.put(`/api/properties/${PROPERTY_ID}/utility-config`, {
        electricMode: c.electric.value, waterMode: c.water.value, waterFixedPrice: needsPrice(c.water.value) ? Number(c.price.value) : null, sharedAllocation: c.alloc.value,
      });
      toast('Đã lưu cách tính điện nước');
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
  return h('div', { class: 'panel-body stack', style: 'gap:14px;max-width:640px' },
    h('p', { class: 'muted' }, NOTE),
    err,
    field('Tiền điện', c.electric, 'Điện không có giá cố định: tổng tiền điện thu của khách không được vượt hóa đơn của đơn vị bán điện.'),
    field('Tiền nước', c.water),
    c.priceField, c.allocField,
    h('div', null, save));
}

/** Khung trong chi tiết phòng: cách tính điện nước của phòng (ghi đè khu) và nút đổi. */
export function roomUtilityBox(roomId: number): HTMLElement {
  const box = h('div', { class: 'stack', style: 'gap:8px' }, h('p', { class: 'muted' }, 'Đang tải…'));
  const load = async () => {
    try {
      const r = await api.get<RoomConfig>(`/api/rooms/${roomId}/utility-config`);
      const own = r.electricMode !== null || r.waterMode !== null;
      box.replaceChildren(
        h('p', null, utilityText(r.effective), h('span', { class: 'muted' }, own ? ' (riêng cho phòng này)' : ' (theo khu)')),
        h('button', { class: 'btn secondary sm', type: 'button', style: 'align-self:flex-start', onclick: () => edit(r) }, icon('edit', 14), 'Đổi cách tính của phòng'));
    } catch (e) { box.replaceChildren(formError(errText(e))); }
  };
  const edit = (r: RoomConfig) => {
    const d = openDialog('Cách tính điện nước của phòng', { width: 520 });
    const c = modeControls({ electric: r.electricMode ?? '', water: r.waterMode ?? '', price: r.waterFixedPrice }, { inherit: true, allocation: false });
    const err = h('div');
    const ok = h('button', { class: 'btn', type: 'button' }, 'Lưu');
    d.body.append(h('p', { class: 'muted' }, NOTE), err, field('Tiền điện', c.electric), field('Tiền nước', c.water), c.priceField);
    d.foot.append(h('button', { class: 'btn secondary', type: 'button', onclick: d.close }, 'Hủy'), ok);
    ok.addEventListener('click', () => busy(ok, async () => {
      err.replaceChildren();
      const water = c.water.value || null;
      if (water && needsPrice(water) && !(Number(c.price.value) > 0)) { err.replaceChildren(formError('Nhập giá nước cố định lớn hơn 0.')); return; }
      try {
        await api.put(`/api/rooms/${roomId}/utility-config`, { electricMode: c.electric.value || null, waterMode: water, waterFixedPrice: water && needsPrice(water) ? Number(c.price.value) : null });
        d.close(); toast('Đã lưu cách tính của phòng'); void load();
      } catch (e) { err.replaceChildren(formError(errText(e))); }
    }));
  };
  void load();
  return box;
}
