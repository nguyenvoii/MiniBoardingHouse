import { h } from '../lib/dom';
import { icon, IconName } from '../lib/icons';
import { Role, Session, can, logout, loadSession, myAvatarUrl, onMyProfile } from '../lib/api';
import { getMonth, setMonth, onMonth } from '../lib/ctx';
import { PROPERTY_ID, setProperty } from '../lib/api';
import { loadProperties } from '../data/live';
import { monthLabel, shiftMonth, initials } from '../lib/format';
import { notificationBell } from './bell';

export function logo(size = 32): HTMLElement {
  // Ngôi nhà vàng, chữ S là một tuyến đi qua hai trạm: dấu hiệu của Stayly (cùng hình với favicon trong index.html)
  const el = h('span', { 'aria-hidden': 'true', style: `display:inline-block;flex:none;width:${size}px;height:${size}px;line-height:0` });
  el.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="100%" height="100%"><path d="M32 5 58 25.5V52a7 7 0 0 1-7 7H13a7 7 0 0 1-7-7V25.5Z" fill="#F4C20D" stroke="#F4C20D" stroke-width="5" stroke-linejoin="round"/><path d="M43 31H29a5.5 5.5 0 0 0 0 11h6a5.5 5.5 0 0 1 0 11H21" fill="none" stroke="#16231D" stroke-width="5" stroke-linecap="round"/><circle cx="43" cy="31" r="4.6" fill="#16231D"/><circle cx="43" cy="31" r="1.9" fill="#F4C20D"/><circle cx="21" cy="53" r="4.6" fill="#16231D"/><circle cx="21" cy="53" r="1.9" fill="#F4C20D"/></svg>';
  return el;
}

interface NavItem { href: string; label: string; icon: IconName; roles?: Role[]; badge?: boolean }
const TOP: NavItem = { href: '#/', label: 'Tổng quan', icon: 'dash', roles: ['LANDLORD', 'MANAGER', 'CASHIER'] };
// Menu chính theo việc chủ trọ làm hằng ngày; trang ít dùng gom vào "Nâng cao" (không xóa trang nào, URL giữ nguyên).
const GROUPS: Array<{ title: string; items: NavItem[] }> = [
  {
    title: 'Phòng trọ',
    items: [
      { href: '#/rooms', label: 'Phòng', icon: 'bed', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/checkin', label: 'Nhận khách', icon: 'key', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/contracts', label: 'Hợp đồng', icon: 'file', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/checkout', label: 'Trả phòng', icon: 'logout', roles: ['LANDLORD', 'MANAGER'] },
    ],
  },
  {
    title: 'Người ở và xe',
    items: [
      { href: '#/people', label: 'Đang ở và xe', icon: 'users', roles: ['LANDLORD', 'MANAGER', 'CASHIER'] },
      { href: '#/tenants', label: 'Khách hàng', icon: 'users', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/short-stays', label: 'Khách lưu trú', icon: 'users', roles: ['LANDLORD', 'MANAGER', 'CASHIER'] },
    ],
  },
  {
    title: 'Điện nước và dịch vụ',
    items: [
      { href: '#/meters', label: 'Chỉ số điện nước', icon: 'water', roles: ['LANDLORD', 'MANAGER', 'METER_READER'] },
      { href: '#/billing', label: 'Tính tiền tháng', icon: 'calc', roles: ['LANDLORD', 'MANAGER'] },
    ],
  },
  {
    title: 'Hóa đơn và thu tiền',
    items: [
      { href: '#/invoices', label: 'Hóa đơn', icon: 'receipt', roles: ['LANDLORD', 'MANAGER', 'CASHIER'], badge: true },
      { href: '#/payments', label: 'Thanh toán', icon: 'wallet', roles: ['LANDLORD', 'MANAGER', 'CASHIER'] },
      { href: '#/debts', label: 'Công nợ', icon: 'alert', roles: ['LANDLORD', 'MANAGER', 'CASHIER'] },
    ],
  },
  {
    title: 'Cài đặt',
    items: [
      { href: '#/settings', label: 'Cài đặt', icon: 'settings', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/staff', label: 'Nhân viên', icon: 'user', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/profile', label: 'Tài khoản của tôi', icon: 'key' },
    ],
  },
  {
    title: 'Nâng cao',
    items: [
      { href: '#/maintenance', label: 'Sửa chữa', icon: 'wrench', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/reports', label: 'Doanh thu và chi phí', icon: 'chart', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/expenses', label: 'Chi phí vận hành', icon: 'banknote', roles: ['LANDLORD', 'MANAGER'] },
      { href: '#/activity', label: 'Nhật ký thao tác', icon: 'history', roles: ['LANDLORD'] },
      { href: '#/status', label: 'Trạng thái server', icon: 'zap', roles: ['LANDLORD'] },
    ],
  },
];

export const ROLE_NAMES: Record<string, string> = {
  LANDLORD: 'Chủ trọ', MANAGER: 'Quản lý', CASHIER: 'Thu ngân', METER_READER: 'Ghi chỉ số', TENANT: 'Người thuê',
};

/** Ảnh đại diện nếu có, không thì chữ cái đầu của tên. */
function paintAvatar(el: HTMLElement, name: string): void {
  const url = myAvatarUrl();
  if (url) el.replaceChildren(h('img', { src: url, alt: '' }));
  else el.textContent = initials(name);
}

const INVOICE_SEARCH = '#/invoices?q=';
const SEARCH_TARGETS = [
  { label: 'Người ở', href: '#/people?q=' },
  { label: 'Xe', href: '#/people?tab=xe&q=' },
  { label: 'Hóa đơn', href: INVOICE_SEARCH },
];

function staffSearch(): [HTMLElement, HTMLButtonElement] {
  const search = h('input', { type: 'search', placeholder: 'Tìm người ở, xe, hóa đơn…', autocomplete: 'off',
    role: 'combobox', 'aria-label': 'Tìm kiếm toàn cục', 'aria-autocomplete': 'list', 'aria-expanded': 'false', 'aria-controls': 'staff-search-options' });
  const list = h('div', { class: 'search-picker-list', role: 'listbox', id: 'staff-search-options', 'aria-label': 'Nơi tìm kiếm', hidden: true });
  const box = h('div', { class: 'search', id: 'staff-search' }, icon('search', 16), search, list);
  const toggle = h('button', { class: 'icon-btn search-toggle', type: 'button', 'aria-label': 'Tìm kiếm',
    'aria-expanded': 'false', 'aria-controls': box.id }, icon('search'));
  let selected = -1;
  let options: HTMLElement[] = [];

  const selectOption = (index: number) => {
    selected = index;
    options.forEach((option, n) => {
      option.setAttribute('aria-selected', String(n === index));
      option.classList.toggle('selected', n === index);
    });
    if (options[index]) {
      search.setAttribute('aria-activedescendant', options[index].id);
      options[index].scrollIntoView({ block: 'nearest' });
    } else search.removeAttribute('aria-activedescendant');
  };
  const showList = (open: boolean) => {
    list.hidden = !open;
    search.setAttribute('aria-expanded', String(open));
    selectOption(-1);
  };
  const closeBox = () => {
    showList(false);
    box.classList.remove('open');
    toggle.setAttribute('aria-expanded', 'false');
  };
  const go = (href: string, term: string) => {
    closeBox();
    search.blur();
    location.hash = href + encodeURIComponent(term);
  };
  const suggest = () => {
    const term = search.value.trim();
    if (term.length < 2) { showList(false); return; }
    options = SEARCH_TARGETS.map(({ label, href }, n) => h('div', {
      class: 'search-picker-option', role: 'option', id: `staff-search-option-${n}`,
      onclick: () => go(href, term),
    }, `Tìm “${term}” trong ${label}`));
    list.replaceChildren(...options);
    showList(true);
  };

  // Giữ tiêu điểm trong ô nhập cho tới khi người dùng chọn xong.
  list.addEventListener('mousedown', (e) => e.preventDefault());
  search.addEventListener('focus', suggest);
  search.addEventListener('input', suggest);
  search.addEventListener('blur', () => showList(false));
  search.addEventListener('keydown', (e) => {
    if (e.isComposing) return;
    if (e.key === 'Escape' && (!list.hidden || box.classList.contains('open'))) {
      e.preventDefault();
      const mobile = box.classList.contains('open');
      closeBox();
      if (mobile) toggle.focus();
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      if (list.hidden) suggest();
      if (list.hidden) return;
      e.preventDefault();
      const step = e.key === 'ArrowDown' ? 1 : -1;
      const next = selected < 0 && step < 0 ? options.length - 1 : (selected + step + options.length) % options.length;
      selectOption(next);
    } else if (e.key === 'Enter' && search.value.trim()) {
      e.preventDefault();
      go(SEARCH_TARGETS[selected]?.href ?? INVOICE_SEARCH, search.value.trim());
    }
  });
  toggle.addEventListener('click', () => {
    if (box.classList.contains('open')) { closeBox(); return; }
    box.classList.add('open');
    toggle.setAttribute('aria-expanded', 'true');
    search.focus();
  });
  return [box, toggle];
}

export interface StaffShell { root: HTMLElement; view: HTMLElement; setActive(path: string): void }

export function buildStaffShell(s: Session): StaffShell {
  const view = h('main', { class: 'content', id: 'view', tabindex: '-1' });
  const links: HTMLAnchorElement[] = [];
  const rail = h('aside', { class: 'rail', 'aria-label': 'Điều hướng chính' },
    h('a', { class: 'brand', href: '#/' }, logo(36), h('div', null, h('b', null, 'Stayly'), h('small', null, 'Quản lý nhà trọ'))),
  );
  const nav = h('nav', { class: 'rail-nav', 'aria-label': 'Menu' });
  const mkLink = (it: NavItem) => {
    const a = h('a', { class: 'nav-link', href: it.href }, icon(it.icon), h('span', null, it.label),
      it.badge ? h('span', { class: 'count', 'data-overdue-count': '', hidden: true, title: 'Hóa đơn quá hạn' }, '0') : null) as HTMLAnchorElement;
    links.push(a);
    return a;
  };
  if (!TOP.roles || can(...TOP.roles)) nav.appendChild(mkLink(TOP));
  for (const g of GROUPS) {
    const items = g.items.filter((i) => !i.roles || can(...i.roles));
    if (!items.length) continue;
    const sec = h('details', { class: 'nav-sec' }, h('summary', { class: 'nav-group' }, h('span', null, g.title), icon('right', 14)));
    for (const it of items) sec.appendChild(mkLink(it));
    nav.appendChild(sec);
  }
  rail.appendChild(nav);
  const avatarEl = h('span', { class: 'avatar' });
  const whoName = h('b', null, s.name);
  const paintWho = () => { const n = loadSession()?.name ?? s.name; whoName.textContent = n; paintAvatar(avatarEl, n); };
  paintWho();
  const offProfile = onMyProfile(() => (rail.isConnected ? paintWho() : offProfile()));
  rail.appendChild(h('div', { class: 'rail-foot' },
    h('div', { class: 'rail-user' }, avatarEl, h('div', null, whoName, h('span', null, s.roles.map((r) => ROLE_NAMES[r] ?? r).join(', ')))),
    h('button', { class: 'nav-link', style: 'border:0;background:none;width:100%;text-align:left;font:inherit', onclick: logout }, icon('logout'), h('span', null, 'Đăng xuất')),
  ));

  const out = h('output', null, monthLabel(getMonth()));
  onMonth(() => (out.textContent = monthLabel(getMonth())));
  const bell = notificationBell();
  const [searchBox, searchBtn] = staffSearch();
  const topbar = h('header', { class: 'topbar' },
    h('button', { class: 'icon-btn menu-btn', 'aria-label': 'Mở menu', onclick: () => rail.classList.toggle('open') }, icon('menu')),
    h('div', { class: 'ctx' },
      propertyPicker(),
      h('div', { class: 'month-switch', role: 'group', 'aria-label': 'Chọn tháng', title: 'Tháng làm việc: áp dụng cho Tổng quan, Tính tiền, Hóa đơn, Thanh toán và Báo cáo' },
        h('button', { 'aria-label': 'Tháng trước', onclick: () => setMonth(shiftMonth(getMonth(), -1)) }, icon('left', 16)), out,
        h('button', { 'aria-label': 'Tháng sau', onclick: () => setMonth(shiftMonth(getMonth(), 1)) }, icon('right', 16))),
    ),
    searchBox,
    searchBtn,
    bell,
  );

  const skip = h('a', { class: 'skip-link', href: '#view', onclick: (e: Event) => { e.preventDefault(); document.getElementById('view')?.focus(); } }, 'Bỏ qua điều hướng');
  const root = h('div', { class: 'app' }, skip, rail, h('div', { class: 'main' }, topbar, view));
  rail.addEventListener('click', (e) => {
    if ((e.target as HTMLElement).closest('a')) rail.classList.remove('open');
  });
  return {
    root,
    view,
    setActive(path: string) {
      for (const a of links) {
        const href = a.getAttribute('href')!.slice(1);
        const cur = path === '/quick-checkin' ? '/checkin' : path; // Ghi nhanh là một lối của mục Nhận khách
        const on = href === '/' ? cur === '/' : cur === href || cur.startsWith(href + '/');
        if (on) a.setAttribute('aria-current', 'page');
        else a.removeAttribute('aria-current');
      }
      // Chỉ mở nhóm đang đứng để menu vừa màn 768px; ở Tổng quan (chưa thuộc nhóm nào) mở nhóm đầu.
      const secs = [...nav.querySelectorAll('details')];
      const here = secs.find((d) => d.querySelector('[aria-current]')) ?? (path === '/' ? secs[0] : undefined);
      for (const d of secs) d.open = d === here;
    },
  };
}

// ---------- Khung người thuê (điện thoại) ----------
export interface TenantShell { root: HTMLElement; view: HTMLElement; title: HTMLElement; setActive(path: string): void }

export function buildTenantShell(s: Session): TenantShell {
  const view = h('main', { class: 'm-body', id: 'view', tabindex: '-1' });
  const title = h('h1', null, 'Stayly');
  const tabs: Array<[string, string, IconName]> = [
    ['#/me', 'Trang chủ', 'home'],
    ['#/me/invoices', 'Hóa đơn', 'receipt'],
    ['#/me/contracts', 'Hợp đồng', 'file'],
    ['#/me/support', 'Hỗ trợ', 'settings'],
    ['#/me/notifications', 'Thông báo', 'bell'],
  ];
  const links = tabs.map(([href, label, ic]) => h('a', { href }, icon(ic, 22), label) as HTMLAnchorElement);
  const who = h('span', { class: 'm-who' }, s.name);
  const offProfile = onMyProfile(() => (root.isConnected ? (who.textContent = loadSession()?.name ?? s.name) : offProfile()));
  const root = h('div', { class: 'm-app' },
    h('header', { class: 'm-top' }, logo(28), h('b', { class: 'm-brand' }, 'Stayly'), title,
      who,
      h('button', { class: 'icon-btn', 'aria-label': `Đăng xuất ${s.name}`, onclick: logout }, icon('logout'))),
    view,
    h('nav', { class: 'm-tabs', 'aria-label': 'Điều hướng' }, ...links),
  );
  return {
    root, view, title,
    setActive(path: string) {
      for (const a of links) {
        const href = a.getAttribute('href')!.slice(1);
        const on = href === '/me' ? path === '/me' : path.startsWith(href);
        if (on) a.setAttribute('aria-current', 'page');
        else a.removeAttribute('aria-current');
      }
    },
  };
}

/** Ô chọn khu trọ đang làm việc. Đổi khu thì nhớ lựa chọn rồi tải lại trang để mọi màn lấy dữ liệu của khu mới. */
function propertyPicker(): HTMLElement {
  const sel = h('select', { class: 'ctx-chip prop-select', 'aria-label': 'Chọn khu trọ', title: 'Khu trọ đang quản lý' },
    h('option', { value: String(PROPERTY_ID) }, 'Khu trọ…')) as HTMLSelectElement;
  sel.addEventListener('change', () => {
    setProperty(Number(sel.value));
    location.reload(); // giữ nguyên màn đang xem, chỉ nạp lại dữ liệu của khu mới
  });
  loadProperties().then((list) => {
    if (!list.length) { sel.hidden = true; return; }
    if (!list.some((p) => p.propertyId === PROPERTY_ID)) { // khu đã lưu không còn: về khu đầu tiên
      setProperty(list[0].propertyId);
      location.reload();
      return;
    }
    sel.replaceChildren(...list.map((p) => h('option', { value: String(p.propertyId) }, `${p.propertyName} (${p.roomCount} phòng)`)));
    sel.value = String(PROPERTY_ID);
  }).catch(() => { sel.hidden = true; }); // người thuê không có quyền xem danh sách khu
  return sel;
}
