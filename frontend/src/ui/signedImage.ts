import { api, ApiError, errText } from '../lib/api';
import { h } from '../lib/dom';
import { field, formError, openDialog } from './kit';

export function signedImagePicker() {
  const input = h('input', { type: 'file', class: 'input', accept: 'image/png,image/jpeg' });
  const img = h('img', { alt: 'Xem trước ảnh bản ký', style: 'display:block;max-width:100%;max-height:240px;object-fit:contain' });
  const preview = h('div');
  let url: string | undefined;
  const release = () => {
    if (url) URL.revokeObjectURL(url);
    url = undefined;
    img.removeAttribute('src');
    preview.replaceChildren();
  };
  input.addEventListener('change', () => {
    release();
    const file = input.files?.[0];
    if (!file || !['image/png', 'image/jpeg'].includes(file.type) || file.size > 5 * 1024 * 1024) return;
    url = URL.createObjectURL(file);
    img.src = url;
    preview.append(img);
  });
  img.addEventListener('error', () => {
    preview.replaceChildren(h('p', { class: 'muted' }, 'Không xem trước được ảnh đã chọn.'));
  });
  return { input, release, view: h('div', { class: 'stack' }, field('Ảnh bản ký (PNG hoặc JPEG, tối đa 5 MB)', input), preview) };
}

export function signedImageError(error: unknown): HTMLElement {
  return formError(error instanceof ApiError ? error.message : errText(error));
}

export function viewSignedImage(path: string, title: string, filename?: string): void {
  let url: string | null = null;
  let closed = false;
  const d = openDialog(title, { onClose: () => {
    closed = true;
    if (url) URL.revokeObjectURL(url);
  } });
  const content = h('div', { role: 'status' }, 'Đang tải ảnh…');
  d.body.append(content);
  d.foot.append(h('button', { class: 'btn secondary', type: 'button', onclick: d.close }, 'Đóng ảnh'));
  void (async () => {
    try {
      url = await api.blobUrl(path);
      if (!url) throw new Error('Không tải được ảnh bản ký.');
      if (closed) { URL.revokeObjectURL(url); return; }
      content.replaceChildren(h('img', { src: url, alt: title, style: 'display:block;max-width:100%;max-height:65vh;object-fit:contain' }));
      if (filename) d.foot.prepend(h('a', { class: 'btn secondary', href: url, download: filename }, 'Tải ảnh xuống'));
    } catch (error) {
      if (!closed) content.replaceChildren(signedImageError(error));
    }
  })();
}
