/**
 * canonicalize v1 —— ADR 0002 / D3。
 *
 * 规则一旦上线就冻结。改动会让同一 URL 产生新 ID，导致重复条目。
 * 需要改时必须把 ID_ALGO 递增并写一次性迁移。
 *
 * 这是规范在 JS 端的第三份实现（Kotlin / Python / JS）。三份都必须逐条通过
 * `docs/spec/canonicalize-v1.tsv`，否则同一个页面在不同端会被存成两条。
 */

export const ID_ALGO = 1;

const TRACKING_EXACT = new Set([
  'fbclid', 'gclid', 'msclkid', 'yclid', 'mc_cid', 'mc_eid', 'igshid',
  'spm', 'from', 'share_source', 'ref', 'ref_src', '__twitter_impression',
]);

const SCHEME_AUTHORITY = /^([A-Za-z][A-Za-z0-9+.-]*):\/\//;
const HEX2 = /^[0-9A-Fa-f]{2}$/;
const UNRESERVED = /[A-Za-z0-9\-._~]/;

function isUnreserved(ch) {
  return ch.length === 1 && UNRESERVED.test(ch);
}

/** 规则 7：只解码 unreserved，保留 `%2F` 等保留字符的编码。 */
function decodeUnreserved(s) {
  if (!s.includes('%')) return s;
  let out = '';
  let i = 0;
  while (i < s.length) {
    const hex = s.slice(i + 1, i + 3);
    if (s[i] === '%' && HEX2.test(hex)) {
      const ch = String.fromCharCode(parseInt(hex, 16));
      // 只处理单字节范围内可判定的字符；多字节 UTF-8 编码原样保留
      out += isUnreserved(ch) ? ch : '%' + hex.toUpperCase();
      i += 3;
    } else {
      out += s[i];
      i += 1;
    }
  }
  return out;
}

function isTracking(key) {
  const k = key.toLowerCase();
  return k.startsWith('utm_') || TRACKING_EXACT.has(k);
}

/** 非 ASCII 主机名转 punycode，交给 WHATWG URL 实现处理。 */
function toAsciiHost(host) {
  if (!/[^\x00-\x7F]/.test(host)) return host;
  try {
    return new URL(`http://${host}/`).hostname;
  } catch {
    return host;
  }
}

/**
 * 归一化 URL。不是绝对 URL 时抛错（对应 Kotlin 版的 IllegalArgumentException）。
 */
export function canonicalize(raw) {
  const url = String(raw ?? '').trim();
  const m = SCHEME_AUTHORITY.exec(url);
  if (!m) throw new Error(`not an absolute url: ${raw}`);
  const scheme = m[1].toLowerCase();
  let rest = url.slice(m[0].length);

  // 切开 authority / path / query / fragment
  let authority;
  const sepIdx = rest.search(/[/?#]/);
  if (sepIdx >= 0) {
    authority = rest.slice(0, sepIdx);
    rest = rest.slice(sepIdx);
  } else {
    authority = rest;
    rest = '';
  }

  // 规则 2：丢 fragment
  rest = rest.split('#')[0];

  const qIdx = rest.indexOf('?');
  const pathRaw = qIdx >= 0 ? rest.slice(0, qIdx) : rest;
  const queryRaw = qIdx >= 0 ? rest.slice(qIdx + 1) : '';

  // 规则 1：host 小写 + IDNA
  const at = authority.lastIndexOf('@');
  const userinfo = at >= 0 ? authority.slice(0, at) : '';
  const hostPort = at >= 0 ? authority.slice(at + 1) : authority;

  let host = hostPort;
  let port = null;
  if (host.startsWith('[')) {
    const close = host.indexOf(']');
    if (close >= 0 && host[close + 1] === ':') {
      port = host.slice(close + 2);
      host = host.slice(0, close + 1);
    }
  } else {
    const colon = host.lastIndexOf(':');
    if (colon >= 0) {
      port = host.slice(colon + 1);
      host = host.slice(0, colon);
    }
  }
  host = toAsciiHost(host).toLowerCase();

  // 规则 5：默认端口
  if ((scheme === 'http' && port === '80') || (scheme === 'https' && port === '443')) {
    port = null;
  }

  // 规则 6/7：path
  let path = decodeUnreserved(pathRaw);
  if (path === '') path = '/';
  if (path.length > 1 && path.endsWith('/')) path = path.replace(/\/+$/, '') || '/';

  // 规则 3/4：去追踪参数、去重、排序、丢空 query
  const pairs = [];
  const seen = new Set();
  if (queryRaw !== '') {
    for (const part of queryRaw.split('&')) {
      if (part === '') continue;
      const eq = part.indexOf('=');
      const key = decodeUnreserved(eq >= 0 ? part.slice(0, eq) : part);
      const value = eq >= 0 ? decodeUnreserved(part.slice(eq + 1)) : '';
      const eqStr = eq >= 0 ? '=' : '';
      if (isTracking(key)) continue;
      const dedupeKey = `${key}\u0000${value}`;
      if (seen.has(dedupeKey)) continue;
      seen.add(dedupeKey);
      pairs.push([key, value, eqStr]);
    }
    pairs.sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : a[1] < b[1] ? -1 : a[1] > b[1] ? 1 : 0));
  }
  const query = pairs.map(([k, v, eq]) => `${k}${eq}${v}`).join('&');

  const netloc = (userinfo ? userinfo + '@' : '') + host + (port ? ':' + port : '');
  return `${scheme}://${netloc}${path}${query ? '?' + query : ''}`;
}

/** id = lowercase(hex(sha256(canonical_url)))[0:12] */
export async function itemId(canonicalUrl) {
  const bytes = new TextEncoder().encode(canonicalUrl);
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  const hex = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
  return hex.slice(0, 12);
}

export async function idOf(rawUrl) {
  return itemId(canonicalize(rawUrl));
}

/** `items/3f/3fa8c1d2e4b5.json` */
export function repoPath(id) {
  return `items/${id.slice(0, 2)}/${id}.json`;
}
