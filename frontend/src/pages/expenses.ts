import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText } from '../lib/api';
import type { Page } from '../lib/api';
import { date, money, isoDay, vnd2 } from '../lib/format';
import { dateRangePicker, rangeLabel, rangeParams, thisMonth } from '../ui/dateRange';
import { confirmDialog, emptyState, errorState, field, formError, input, openDialog, pageHead, panel, select, skeletonRows, table, toast } from '../ui/kit';
import { pager } from '../ui/pager';

interface Expense { expenseId: number; expenseCategory: string; description: string | null; amount: number; expenseDate: string; receiptUrl: string | null; recordedByName: string | null }
interface Summary { totalAmount: number; count: number; byCategory: Array<{ expenseCategory: string; totalAmount: number; count: number }> }

const defaults = ['Điện nước chung', 'Dịch vụ chung', 'Điện công tơ tổng', 'Nước công tơ tổng', 'Bảo trì', 'Vệ sinh', 'Thuế', 'Khác'];

function categoryNote(category: string): string {
  switch (category) {
    case 'Điện nước chung':
    case 'Dịch vụ chung':
      return 'Nhà trọ thanh toán trước. Khi tính tiền, khoản này được chia vào hóa đơn theo phòng hoặc số người ở, tùy cách chia của kỳ.';
    case 'Bảo trì': return 'Nhà trọ chịu. Dùng cho khoản bảo trì ghi tay do chủ trọ chi trả.';
    case 'Vệ sinh': return 'Nhà trọ chịu tiền dọn dẹp khu trọ.';
    case 'Thuế': return 'Nhà trọ chịu các khoản thuế và phí phải nộp.';
    default: return 'Nhà trọ chịu khoản chi vận hành này.';
  }
}

export async function expensesPage(view: HTMLElement): Promise<void> {
  let range = thisMonth();
  let category = '', query = '';
  let index = 0, size = 20, generation = 0;
  let cats: string[] = defaults;
  const group = select([['', 'Tất cả nhóm']]);
  const search = input({ type: 'search', maxlength: 255, placeholder: 'Ví dụ: Thay bóng đèn hành lang' });
  const add = h('button', { class: 'btn', onclick: () => expenseDialog(null, cats, reload) }, icon('plus', 16), 'Thêm khoản chi');
  const result = h('div', { class: 'stack' });

  const load = async () => {
    const request = ++generation;
    const current = () => request === generation && result.isConnected;
    const p = rangeParams(range);
    if (category) p.set('category', category);
    if (query) p.set('q', query);
    result.replaceChildren(panel(null, skeletonRows()));
    try {
      const [list, sum, categories] = await Promise.all([
        api.get<Page<Expense>>(`/api/expenses?${p}&page=${index}&size=${size}`),
        api.get<Summary>(`/api/expenses/summary?${p}`),
        api.get<string[]>('/api/expenses/categories'),
      ]);
      if (!current()) return;
      if (index && !list.items.length) {
        index = Math.max(0, list.totalPages - 1);
        void load();
        return;
      }
      cats = [...new Set([...defaults, ...categories])];
      const selected = group.value;
      group.replaceChildren(h('option', { value: '' }, 'Tất cả nhóm'),
        ...[...new Set([...cats, ...(selected ? [selected] : [])])].map((c) => h('option', { value: c }, c)));
      group.value = selected;
      const rows = table<Expense>([
        { key: 'd', label: 'Ngày chi', render: (e) => date(e.expenseDate) },
        { key: 'c', label: 'Nhóm', render: (e) => e.expenseCategory },
        { key: 'n', label: 'Nội dung', render: (e) => e.description ?? '–' },
        { key: 'a', label: 'Số tiền (₫)', num: true, render: (e) => h('b', null, money(e.amount)) },
        { key: 'u', label: 'Người ghi', render: (e) => e.recordedByName ?? '–' },
        { key: 'x', label: '', render: (e) => h('div', { class: 'row-actions' },
          h('button', { class: 'btn secondary sm', onclick: () => expenseDialog(e, cats, reload) }, icon('edit', 14), 'Sửa'),
          h('button', { class: 'btn secondary sm', onclick: async () => {
            if (!await confirmDialog('Xóa khoản chi',
              `Xóa “${e.description ?? e.expenseCategory}” (${vnd2(e.amount)}). Khoản chi sẽ được bỏ khỏi báo cáo.`,
              'Xóa khoản chi', true, () => api.del(`/api/expenses/${e.expenseId}`))) return;
            toast('Đã xóa khoản chi');
            reload();
          } }, 'Xóa')) },
      ], list.items, { empty: emptyState(`Không có khoản chi phù hợp từ ${rangeLabel(range)}`,
        'Đổi khoảng ngày, nhóm hoặc từ khóa để tìm khoản chi khác.') });
      const summary = table<Summary['byCategory'][number]>([
        { key: 'c', label: 'Nhóm chi', render: (c) => c.expenseCategory },
        { key: 'note', label: 'Ai chịu khoản chi', render: (c) => categoryNote(c.expenseCategory) },
        { key: 'n', label: 'Số khoản', num: true, render: (c) => c.count },
        { key: 'a', label: 'Số tiền (₫)', num: true, render: (c) => money(c.totalAmount) },
      ], sum.byCategory);
      result.replaceChildren(
        panel('Các khoản chi', h('div', null, rows, list.items.length ? pager({ page: list.page, size: list.size,
          totalElements: list.totalElements, onChange: (p, n) => { index = p; size = n; void load(); } }) : null),
        { sub: rangeLabel(range), flush: true }),
        ...(sum.count ? [panel('Tổng theo nhóm', summary, { flush: true, sub: `${sum.count} khoản · ${vnd2(sum.totalAmount)}` })] : []),
      );
    } catch (e) {
      if (current()) result.replaceChildren(panel(null, errorState(errText(e), () => void load())));
    }
  };
  const reload = () => { if (view.isConnected) void load(); };
  const filters = h('form', { class: 'panel-body date-range-fields', onsubmit: (e: SubmitEvent) => {
    e.preventDefault();
    category = group.value;
    query = search.value.trim();
    index = 0;
    reload();
  } }, field('Nhóm chi phí', group), field('Tìm nội dung', search),
  h('button', { type: 'submit', class: 'btn secondary' }, 'Lọc khoản chi'));
  view.replaceChildren(pageHead('Chi phí vận hành', 'Các khoản nhà trọ đã chi. Điện nước chung và dịch vụ chung được phân bổ khi tính tiền.', [add]),
    h('div', { class: 'stack' },
      panel('Khoảng thời gian', dateRangePicker(range, (dates) => { range = dates; index = 0; reload(); })),
      panel('Lọc theo nhóm và nội dung', filters), result));
  await load();
}

function expenseDialog(e: Expense | null, cats: string[], done: () => void): void {
  const d = openDialog(e ? 'Sửa khoản chi' : 'Thêm khoản chi');
  const err = h('div');
  const cat = input({ list: 'expense-category-options', maxlength: 50, value: e?.expenseCategory ?? 'Bảo trì',
    'aria-describedby': 'expense-category-note' });
  const names = h('datalist', { id: 'expense-category-options' }, cats.map((c) => h('option', { value: c })));
  const note = h('span', { id: 'expense-category-note', class: 'hint' }, categoryNote(cat.value));
  cat.addEventListener('input', () => { note.textContent = categoryNote(cat.value.trim()); });
  const categoryField = field('Nhóm chi phí', cat);
  categoryField.append(names, note);
  const desc = input({ value: e?.description ?? '', placeholder: 'Ví dụ: Thay bóng đèn hành lang' });
  const amount = input({ type: 'number', min: '1', step: '0.01', value: String(e?.amount ?? ''), class: 'input num-in' });
  const day = input({ type: 'date', value: e?.expenseDate ?? isoDay() });
  d.body.append(err, categoryField, field('Nội dung', desc),
    h('div', { class: 'form-grid' }, field('Số tiền (₫)', amount), field('Ngày chi', day)));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    const body = { expenseCategory: cat.value.trim(), description: desc.value.trim() || null, amount: Number(amount.value),
      expenseDate: day.value, receiptUrl: e?.receiptUrl ?? null };
    try {
      await (e ? api.put(`/api/expenses/${e.expenseId}`, body) : api.post('/api/expenses', body));
      d.close();
      toast('Đã lưu khoản chi');
      done();
    } catch (x) {
      err.replaceChildren(formError(errText(x)));
    }
  }));
}
