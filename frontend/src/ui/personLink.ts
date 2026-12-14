import { h } from '../lib/dom';
import { dl, openDialog } from './kit';

export function personLink(name: string, title: string, open: () => void): HTMLButtonElement {
  return h('button', { class: 'link-btn', type: 'button', title,
    onclick: (e: Event) => { e.stopPropagation(); open(); } }, name);
}

export function personProfileLink(
  name: string,
  details: () => Parameters<typeof dl>[0],
  title = 'Hồ sơ người ở',
): HTMLButtonElement {
  return personLink(name, `Xem ${title.toLocaleLowerCase('vi')}`, () => {
    const d = openDialog(title, { drawer: true });
    d.body.append(dl([['Họ tên', name], ...details()]));
    d.foot.append(h('button', { class: 'btn secondary', type: 'button', onclick: d.close }, 'Đóng'));
  });
}
