// Hồi quy hợp đồng cũ (ACTIVE trước patch 24): vẫn thấy được, có phiên bản 1 + chữ ký LEGACY, khách thấy hợp đồng của mình, không đòi ký lại.
import { start, assert, tenantToken, log } from './lib.mjs';
const s = await start();
try {
  const page = await s.api('GET', '/api/contracts?status=ACTIVE&size=100');
  const list = page.items ?? page.content ?? page;
  assert.ok(list.length > 0, 'có hợp đồng ACTIVE cũ');
  let checked = 0;
  for (const c of list.slice(0, 5)) {
    const d = (await s.api('GET', `/api/contracts/${c.contractId}`)).contract;
    assert.equal(d.status, 'ACTIVE');
    const v = await s.api('GET', `/api/contracts/${c.contractId}/versions`);
    assert.ok(v.length >= 1, `hợp đồng #${c.contractId} có phiên bản`);
    assert.ok(v[0].signatures.some((x) => x.method === 'LEGACY' || x.party), 'có chữ ký (LEGACY)');
    checked++;
  }
  const c0 = list[0];
  const tok = await tenantToken(s, c0.tenantId);
  const mine = await (await s.raw('GET', '/api/me/contracts', undefined, tok)).json();
  const mc = (mine.data ?? mine);
  assert.ok(mc.some((x) => x.contractId === c0.contractId && x.status === 'ACTIVE'), 'khách thấy hợp đồng ACTIVE cũ của mình');
  const exp = await s.raw('GET', '/api/contracts/expiring?days=60');
  assert.ok(exp.ok(), 'danh sách sắp hết hạn vẫn chạy');
  log(`hồi quy hợp đồng cũ OK: ${checked} hợp đồng ACTIVE có phiên bản/chữ ký, khách thấy hợp đồng, danh sách sắp hết hạn chạy`);
} finally { await s.browser.close(); }
