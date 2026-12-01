/**
 * `chrome.*` 与 `browser.*` 的统一入口。
 *
 * Chrome 的 MV3 `chrome.*` 已经返回 Promise；Firefox 的 `browser.*` 也返回 Promise。
 * 所以只要取到其中一个全局对象就够了 —— 不需要再包一层回调兼容层。
 */
export const api = globalThis.browser ?? globalThis.chrome;

export const isFirefox = typeof globalThis.browser !== 'undefined' && !!globalThis.browser.runtime;

export function runtimeLastError() {
  return api?.runtime?.lastError?.message ?? null;
}
