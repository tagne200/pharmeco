#!/usr/bin/env node
// Test de fumée de bout en bout sur la pile Docker Compose (via nginx, comme le navigateur).
// Usage : MEDIFLUX_DEMO_PASSWORD=... node scripts/smoke-test.mjs [http://127.0.0.1:3000]
// Le mot de passe est lu dans .env s'il n'est pas fourni. Le test crée des mouvements fictifs.
import { readFileSync, existsSync } from 'node:fs';
import { randomUUID } from 'node:crypto';

const BASE = process.argv[2] ?? `http://127.0.0.1:${process.env.MEDIFLUX_WEB_PORT ?? 3000}`;
let password = process.env.MEDIFLUX_DEMO_PASSWORD;
if (!password && existsSync('.env')) {
  password = readFileSync('.env', 'utf8').match(/^MEDIFLUX_DEMO_PASSWORD=(.*)$/m)?.[1]?.trim();
}
if (!password) {
  console.error('MEDIFLUX_DEMO_PASSWORD manquant (variable d’environnement ou .env).');
  process.exit(2);
}

let failures = 0;
function check(label, ok, extra = '') {
  console.log(`${ok ? 'OK  ' : 'FAIL'} ${label}${extra ? ` — ${extra}` : ''}`);
  if (!ok) failures += 1;
}

async function call(method, path, token, body) {
  const res = await fetch(BASE + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, body: text ? JSON.parse(text) : null, headers: res.headers };
}

async function login(username) {
  const r = await call('POST', '/api/auth/login', null, { username, password });
  if (r.status !== 200) throw new Error(`login ${username} -> ${r.status}`);
  return r.body;
}

const alpha = await login('stock.alpha');
check('connexion avec un rôle de démonstration', alpha.user.role === 'CENTER_MANAGER');
const centerId = alpha.user.centerId;

const stock = (await call('GET', `/api/centers/${centerId}/stock`, alpha.token)).body;
check('le gestionnaire consulte son stock', Array.isArray(stock) && stock.length > 0, `${stock.length} produits`);

const product = stock.find((p) => p.quantity > 20) ?? stock[0];
const detail = (await call('GET', `/api/centers/${centerId}/products/${product.productId}`, alpha.token)).body;
const lot = detail.lots.find((l) => l.quantity > 0 && l.expiryStatus !== 'EXPIRED');

const out = await call('POST', '/api/movements', alpha.token, {
  clientRequestId: randomUUID(), centerId, productId: product.productId, lotId: lot.lotId, type: 'OUT', quantity: 3,
});
check('enregistrement d’une sortie', out.status === 201);

const after = (await call('GET', `/api/centers/${centerId}/products/${product.productId}`, alpha.token)).body;
const history = (await call('GET', `/api/movements?centerId=${centerId}&productId=${product.productId}&size=200`, alpha.token)).body;
const sum = history.items.reduce((s, m) => s + m.quantity, 0);
check('le solde affiché correspond aux mouvements', after.stock.quantity === sum && after.stock.quantity === product.quantity - 3,
  `${after.stock.quantity} = Σ ${sum}`);

const tooMuch = await call('POST', '/api/movements', alpha.token, {
  clientRequestId: randomUUID(), centerId, productId: product.productId, lotId: lot.lotId, type: 'OUT', quantity: 1_000_000,
});
check('une sortie supérieure au stock est refusée', tooMuch.status === 422 && tooMuch.body.code === 'INSUFFICIENT_STOCK',
  tooMuch.body.detail);

const alerts = (await call('GET', `/api/alerts?centerId=${centerId}`, alpha.token)).body;
check('un stock sous le seuil déclenche une alerte', alerts.some((a) => a.type === 'LOW_STOCK' || a.type === 'OUT_OF_STOCK'),
  `${alerts.length} alertes`);

const low = alerts.find((a) => a.type === 'LOW_STOCK' || a.type === 'OUT_OF_STOCK');
const created = await call('POST', '/api/replenishments', alpha.token, {
  clientRequestId: randomUUID(), centerId, note: 'Test de fumée (fictif)', lines: [{ productId: low.productId, quantity: 50 }],
});
const reqId = created.body.id;
const submitted = await call('POST', `/api/replenishments/${reqId}/submit`, alpha.token, {});
const districtA = await login('district.a');
const approved = await call('POST', `/api/replenishments/${reqId}/approve`, districtA.token, { comment: 'OK (test)' });
check('demande soumise puis approuvée par le responsable', created.status === 201 && submitted.body.status === 'SUBMITTED'
  && approved.body.status === 'APPROVED' && approved.body.history.length === 3);

const gamma = await login('stock.gamma');
const forbidden = await call('GET', `/api/centers/${centerId}/stock`, gamma.token);
const districtB = await login('district.b');
const foreignApprove = await call('POST', `/api/replenishments/${reqId}/reject`, districtB.token, { comment: 'hors périmètre' });
const notAdmin = await call('GET', '/api/admin/users', districtA.token);
check('les rôles ne sortent pas de leur périmètre', forbidden.status === 403 && foreignApprove.status === 403 && notAdmin.status === 403);

const noToken = await call('GET', '/api/dashboard');
check('sans jeton : 401', noToken.status === 401);

const spa = await fetch(`${BASE}/centers/quelconque`);
check('l’application web est servie (routes SPA)', spa.status === 200 && (await spa.text()).includes('<div id="root">'));

console.log(failures === 0 ? '\nTous les contrôles sont passés.' : `\n${failures} contrôle(s) en échec.`);
process.exit(failures === 0 ? 0 : 1);
