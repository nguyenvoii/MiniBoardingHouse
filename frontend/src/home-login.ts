import { h } from './lib/dom';
import { buildLoginForm } from './pages/login';

const storageKey = 'stayly.audience';
const audiences = {
  staff: {
    label: 'Chủ trọ và nhân viên',
    tasks: [
      'Ghi chỉ số điện nước và tính tiền tháng',
      'Lập hóa đơn, thu tiền và theo dõi công nợ',
      'Quản lý hợp đồng, khách thuê và sửa chữa',
    ],
  },
  tenant: {
    label: 'Người thuê',
    tasks: [
      'Xem hóa đơn từng khoản và hạn thanh toán',
      'Trả tiền bằng mã QR chuyển khoản',
      'Ký hợp đồng và báo sự cố ngay trên điện thoại',
    ],
  },
};
type Audience = keyof typeof audiences;

function initialAudience(): Audience {
  try {
    const saved = localStorage.getItem(storageKey);
    if (saved === 'staff' || saved === 'tenant') return saved;
  } catch { /* Trình duyệt có thể chặn bộ nhớ. */ }
  return matchMedia('(max-width: 640px)').matches ? 'tenant' : 'staff';
}

export function mountHomeLogin(root: HTMLElement): void {
  const { form, setAudience } = buildLoginForm({ onDone: () => { location.hash = '#/login'; } });
  const group = h('div', { class: 'home-audience-switch', role: 'radiogroup', 'aria-label': 'Nhóm tài khoản' });
  const description = h('h3');
  const tasks = h('ul', { role: 'list' });
  const status = h('p', { class: 'sr-only', 'aria-live': 'polite', 'aria-atomic': 'true' });
  const contact = document.querySelector<HTMLAnchorElement>('#home-property a[href^="tel:"]');
  const radios = {
    staff: h('button', { type: 'button', role: 'radio' }, audiences.staff.label),
    tenant: h('button', { type: 'button', role: 'radio' }, audiences.tenant.label),
  };
  let selected = initialAudience();

  function showAudience(audience: Audience): void {
    const { label, tasks: items } = audiences[audience];
    setAudience(audience);
    radios.staff.setAttribute('aria-checked', String(audience === 'staff'));
    radios.tenant.setAttribute('aria-checked', String(audience === 'tenant'));
    radios.staff.tabIndex = audience === 'staff' ? 0 : -1;
    radios.tenant.tabIndex = audience === 'tenant' ? 0 : -1;
    description.textContent = `Dành cho ${label.toLocaleLowerCase('vi')}`;
    tasks.replaceChildren(...items.map((task) => h('li', null, task)));
  }

  function select(audience: Audience): void {
    if (selected === audience) return;
    selected = audience;
    showAudience(audience);
    try { localStorage.setItem(storageKey, audience); } catch { /* Vẫn đổi được nhóm. */ }
    status.textContent = `Đã chọn nhóm ${audiences[audience].label.toLocaleLowerCase('vi')}.`;
  }

  radios.staff.addEventListener('click', () => select('staff'));
  radios.tenant.addEventListener('click', () => select('tenant'));
  group.addEventListener('keydown', (e) => {
    // Hai lựa chọn nên cả hai hướng đều chuyển sang nút còn lại.
    if (!['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(e.key) || e.altKey || e.ctrlKey || e.metaKey) return; // Alt+Left là nút Back của trình duyệt
    e.preventDefault();
    select(selected === 'staff' ? 'tenant' : 'staff');
    radios[selected].focus();
  });
  group.append(radios.staff, radios.tenant);
  showAudience(selected);
  root.replaceChildren(
    h('h2', null, 'Đăng nhập'),
    group,
    status,
    form,
    h('p', { class: 'home-account-help' }, 'Chưa có tài khoản? Tài khoản do chủ trọ cấp, ',
      h('a', { href: contact?.getAttribute('href') ?? '#home-property' }, 'hãy liên hệ chủ trọ',
        contact ? ` qua ${contact.textContent}` : null), '.'),
    h('div', { class: 'home-audience-tasks' }, description, tasks),
  );
}
