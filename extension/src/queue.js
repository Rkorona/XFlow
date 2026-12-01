import { api } from './api.js';
import { repoPath } from './canonicalize.js';
import { GitHub } from './github.js';
import { mergeItem } from './item.js';

const CONFIG_KEY = 'config';
const PENDING_KEY = 'pending';

export async function getConfig() {
  const stored = await api.storage.local.get(CONFIG_KEY);
  return stored?.[CONFIG_KEY] ?? null;
}

export async function saveConfig(config) {
  await api.storage.local.set({ [CONFIG_KEY]: config });
}

export function isConfigured(config) {
  return Boolean(config?.owner && config?.repo && config?.token);
}

export async function readPending() {
  const stored = await api.storage.local.get(PENDING_KEY);
  const list = stored?.[PENDING_KEY];
  return Array.isArray(list) ? list : [];
}

async function writePending(list) {
  if (list.length) await api.storage.local.set({ [PENDING_KEY]: list });
  else await api.storage.local.remove(PENDING_KEY);
  await updateBadge(list.length);
}

export async function pendingCount() {
  return (await readPending()).length;
}

export async function clearPending() {
  await writePending([]);
}

async function updateBadge(count) {
  try {
    await api.action.setBadgeText({ text: count > 0 ? String(count) : '' });
    if (count > 0) await api.action.setBadgeBackgroundColor({ color: '#4F46E5' });
  } catch {
    // 某些环境下 action 不可用，忽略
  }
}

/**
 * 先落本地队列再推送。
 *
 * 队列存在的意义：推送可能因为网络/限流/仓库被改写而失败，
 * 但"收藏"这个动作绝不能因此丢掉。失败就留在队列里，等 alarm 重试。
 */
export async function enqueue(item) {
  const pending = await readPending();
  const next = pending.filter((p) => p.id !== item.id);
  next.push(item);
  await writePending(next);
  return next.length;
}

let flushing = null;

/** 并发调用会共享同一次 flush，避免两个提交互相打架。 */
export function flush() {
  if (!flushing) {
    flushing = doFlush().finally(() => {
      flushing = null;
    });
  }
  return flushing;
}

async function doFlush() {
  const config = await getConfig();
  if (!isConfigured(config)) return { pushed: 0, total: 0, reason: '未配置仓库' };

  const pending = await readPending();
  if (!pending.length) return { pushed: 0, total: 0 };

  const gh = new GitHub(config);
  const toPush = [];
  let unchanged = 0;

  for (const incoming of pending) {
    const path = repoPath(incoming.id);
    const existing = await gh.readItem(path);
    if (!existing) {
      toPush.push({ path, item: incoming });
      continue;
    }
    const { item: merged, changed } = mergeItem(existing, incoming);
    if (changed) toPush.push({ path, item: merged });
    else unchanged += 1; // 什么都没变就不要产生 commit（ADR D7）
  }

  if (toPush.length) {
    await gh.pushItems(toPush, `xflow: ${toPush.length} item(s) from ${config.device || 'extension'}`);
  }

  await writePending([]);
  return { pushed: toPush.length, unchanged, total: pending.length };
}
