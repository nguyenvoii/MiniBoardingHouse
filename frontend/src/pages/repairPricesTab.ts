import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText } from '../lib/api';
import { money } from '../lib/format';
import { confirmDialog, emptyState, field, formError, input, openDialog, select, table, toast } from '../ui/kit';
import { payerLabel, type RepairCategory, type RepairPrice } from './repairForm';

const PATH = '/api/repair-prices';

export async function repairPricesTab(reload: () => void): Promise<HTMLElement> {
  const [prices, categories] = await Promise.all([
    api.get<RepairPrice[]>(`${PATH}/manage`),
    api.get<RepairCategory[]>('/api/incident-categories?type=INCIDENT'),
  ]);
  return h('div', null,
    h('div', { class: 'toolbar' }, h('span', { class: 'grow' }),
      h('button', { class: 'btn', onclick: () => editPrice(null, categories, reload) }, icon('plus', 16), 'Thêm hạng mục')),
    table<RepairPrice>([
      { key: 'name', label: 'Hạng mục', render: (p) => p.name },
      { key: 'category', label: 'Nhóm sự cố', render: (p) => p.categoryName },
      { key: 'price', label: 'Đơn giá', render: (p) => `${money(p.unitPrice)} ₫/${p.unit}` },
      { key: 'payer', label: 'Chịu phí mặc định', render: (p) => payerLabel(p.payer) },
      { key: 'status', label: 'Trạng thái', render: (p) => h('span', { class: `st ${p.active && p.categoryActive ? 'ok' : 'off'}` },
        !p.active ? 'Đã ẩn' : p.categoryActive ? 'Đang niêm yết' : 'Nhóm đã tắt') },
      { key: 'actions', label: 'Thao tác', render: (p) => {
        const toggle = h('button', { class: 'btn secondary sm' }, p.active ? 'Ẩn' : 'Hiện');
        toggle.addEventListener('click', async () => {
          const label = p.active ? 'Ẩn hạng mục' : 'Niêm yết hạng mục';
          if (!await confirmDialog(label, `${label} “${p.name}” (${money(p.unitPrice)} ₫/${p.unit}). Thay đổi áp dụng cho yêu cầu sửa chữa mới.`,
            label, false, () => api.patch(`${PATH}/${p.priceId}/active?active=${!p.active}`))) return;
          toast(p.active ? 'Đã ẩn hạng mục' : 'Đã bật hạng mục'); reload();
        });
        return h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' },
          h('button', { class: 'btn secondary sm', onclick: () => editPrice(p, categories, reload) }, 'Sửa'), toggle);
      } },
    ], prices, { empty: emptyState('Chưa có bảng giá', 'Thêm hạng mục để nhân viên và người thuê tra giá khi tạo yêu cầu.') }),
  );
}

function editPrice(price: RepairPrice | null, categories: RepairCategory[], reload: () => void): void {
  const d = openDialog(price ? 'Sửa đơn giá' : 'Thêm hạng mục sửa chữa');
  const err = h('div');
  const name = input({ maxlength: 120, value: price?.name });
  const options = categories.map((c): [string, string] => [String(c.categoryId), c.categoryName]);
  const category = select([['', 'Chọn nhóm sự cố'], ...options], price ? String(price.categoryId) : '');
  const amount = input({ type: 'number', min: 0, max: 9999999999, step: 1, value: price?.unitPrice });
  const unit = select([['lần', 'Lần'], ['cái', 'Cái'], ['m²', 'm²']], price?.unit ?? 'lần');
  const payer = select([['LANDLORD', 'Chủ trọ'], ['TENANT', 'Người thuê']], price?.payer ?? 'LANDLORD');
  d.body.append(err, field('Tên hạng mục', name), field('Nhóm sự cố', category),
    h('div', { class: 'form-grid' }, field('Đơn giá (₫)', amount), field('Đơn vị', unit)), field('Bên chịu phí mặc định', payer));
  const save = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), save);
  save.addEventListener('click', () => void busy(save, async () => {
    if (!name.value.trim() || !category.value || !amount.value || !amount.checkValidity()) {
      err.replaceChildren(formError('Nhập tên, nhóm sự cố và đơn giá nguyên hợp lệ.'));
      return;
    }
    const body = { name: name.value.trim(), categoryId: Number(category.value), unitPrice: Number(amount.value), unit: unit.value, payer: payer.value };
    try {
      if (price) await api.put(`${PATH}/${price.priceId}`, body);
      else await api.post(PATH, body);
      d.close(); toast('Đã lưu hạng mục'); reload();
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}
