import './pager.css';
import { h } from '../lib/dom';
import { select } from './kit';

export const PAGE_SIZES = [20, 50, 100];

interface PagerOptions {
  /** Chỉ số trang bắt đầu từ 0, giống Page<T>. */
  page: number;
  size: number;
  totalElements: number;
  onChange: (page: number, size: number) => void;
}

export function pager({ page, size, totalElements, onChange }: PagerOptions): HTMLElement {
  const totalPages = Math.max(1, Math.ceil(totalElements / size));
  const firstRow = totalElements ? page * size + 1 : 0;
  const lastRow = Math.min((page + 1) * size, totalElements);
  const sizes = PAGE_SIZES.includes(size) ? PAGE_SIZES : [...PAGE_SIZES, size].sort((a, b) => a - b);
  const perPage = select(sizes.map((n) => [String(n), String(n)]), String(size), {
    onchange: () => onChange(0, Number(perPage.value)),
  });
  const button = (text: string, label: string, target: number, disabled = false, current = false) => h('button', {
    type: 'button', class: `btn${current ? '' : ' secondary'}`, disabled,
    'aria-label': label, 'aria-current': current ? 'page' : null,
    onclick: () => { if (target !== page) onChange(target, size); },
  }, text);

  const visible = totalPages <= 7
    ? Array.from({ length: totalPages }, (_, n) => n)
    : [0, page - 1, page, page + 1, totalPages - 1];
  const numbers = [...new Set(visible.filter((n) => n >= 0 && n < totalPages))].sort((a, b) => a - b);
  const links = numbers.flatMap((n, i) => [
    i > 0 && n - numbers[i - 1] > 1 ? h('span', { class: 'pager-gap', 'aria-hidden': 'true' }, '…') : null,
    button(String(n + 1), `Trang ${n + 1}`, n, false, page === n),
  ]);

  return h('nav', { class: 'pager', 'aria-label': 'Phân trang' },
    h('div', { class: 'pager-info' },
      h('span', { class: 'pager-range', role: 'status' }, `Hiển thị ${firstRow}–${lastRow} / ${totalElements}`),
      h('label', { class: 'pager-size' }, 'Số dòng mỗi trang', perPage)),
    h('div', { class: 'pager-controls' },
      h('div', { class: 'pager-buttons' }, button('Đầu', 'Trang đầu', 0, page === 0),
        button('Trước', 'Trang trước', page - 1, page === 0)),
      h('div', { class: 'pager-buttons pager-numbers' }, links),
      h('div', { class: 'pager-buttons' }, button('Sau', 'Trang sau', page + 1, page === totalPages - 1),
        button('Cuối', 'Trang cuối', totalPages - 1, page === totalPages - 1))));
}
