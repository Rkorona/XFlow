import { api } from './api.js';
import { repoPath } from './canonicalize.js';
import { GitHub } from './github.js';
import { mergeItem } from './item.js';

const CONFIG_KEY = 'config';
const PENDING_KEY = 'pending';
const LAST_ERROR_KEY = 'lastError';

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** 瞬时错误（网络/限流/5xx）重试；其它错误立刻抛出。 */
async function retrying(fn, attempts = 3) {
  let last;
  for (let i = 1; i <= attempts; i += 1) {
    try {
      return await fn();
    } catch (e) {
      last = e;
      if (!e?.isTransient || i === attempts) throw e;
      await sleep(400 * 2 ** (i - 1));
    }
  }
  throw last;
}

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

/** 上一次推送失败的原因。失败后留在本地，下次进选项页就能看到，不用复现。 */
export async function getLastError() {
  const stored = await api.storage.local.get(LAST_ERROR_KEY);
  return stored?.[LAST_ERROR_KEY] ?? null;
}

async function recordError(error) {
  const entry = {
    at: new Date().toISOString(),
    message: error?.message ?? String(error),
    status: error?.status ?? null,
  };
  await api.storage.local.set({ [LAST_ERROR_KEY]: entry });
  return entry;
}

async function clearLastError() {
  await api.storage.local.remove(LAST_ERROR_KEY);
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

/**
 * 保存后立即推送。
 *
 * [flush] 可能会共享给"入队之前就已经开始"的那一轮（alarm 触发），那一轮读到的队列里
 * 没有刚存的这条。所以推完再查一次：条目还在队列里就补推一次。
 */
export async function flushUntilGone(item) {
  let result = await flush();
  const stillPending = (await readPending()).some(
    (p) => p.id === item.id && p.updated_at === item.updated_at,
  );
  if (stillPending) result = await flush();
  return result;
}

async function doFlush() {
  const config = await getConfig();
  if (!isConfigured(config)) return { pushed: 0, total: 0, reason: '未配置仓库' };

  const pending = await readPending();
  if (!pending.length) return { pushed: 0, total: 0 };

  const gh = new GitHub(config);

  try {
    const toPush = [];
    let unchanged = 0;

    for (const incoming of pending) {
      const path = repoPath(incoming.id);
      const existing = await retrying(() => gh.readItem(path));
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

    // 只移除"这一轮处理过、且期间没被重新入队"的条目。
    // 旧写法直接 writePending([])，会把 flush 期间新收藏的那条一起清掉（条目就丢了）。
    const handled = new Map(pending.map((p) => [p.id, p.updated_at]));
    const after = await readPending();
    await writePending(after.filter((p) => handled.get(p.id) !== p.updated_at));

    await clearLastError();
    return { pushed: toPush.length, unchanged, total: pending.length };
  } catch (error) {
    // 失败要留痕：条目还在队列里，下次重试；原因写下来给选项页看
    await recordError(error);
    throw error;
  }
}
