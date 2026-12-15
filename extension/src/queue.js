import { api } from './api.js';
import { repoPath } from './canonicalize.js';
import { GitHub } from './github.js';
import { mergeItem } from './item.js';

const CONFIG_KEY = 'config';
const PENDING_KEY = 'pending';
const LAST_ERROR_KEY = 'lastError';

/**
 * 队列的互斥锁名。
 *
 * `storage.local` 的“读-改-写”不是原子的：两个 popup 窗口、popup 与 service worker 的
 * alarm flush、选项页都是不同上下文，各自 `readPending()` 拿到同一份旧快照再写回，
 * 后写的会把先写的覆盖掉 —— **丢收藏**。这是全项目唯一会真正丢数据的口子，所以必须用
 * 跨上下文的真锁。
 *
 * Web Locks（`navigator.locks`）在 Chrome MV3 service worker 和 Firefox 96+ 都有，
 * 而且互斥范围是同一个 origin 下**所有**扩展上下文，正好是这里要的。
 */
const QUEUE_LOCK = 'xflow:queue';

/** 推送轮次锁：同一时刻只让一个上下文真的去提交（见 withFlushLock）。 */
const FLUSH_LOCK = 'xflow:flush';

/**
 * 没有 `navigator.locks` （旧浏览器 / node 单测）时的退化方案：同上下文串行。
 *
 * 每个锁名一条独立的 promise 链 —— 不同锁名之间不会互相阻塞（否则 flush 持链、
 * 内部的 enqueue 等链，就成了自己等自己）。
 */
const localChains = new Map();

function withLocalLock(name, fn) {
  const previous = localChains.get(name) ?? Promise.resolve();
  const run = previous.then(() => fn());
  // 链上只关心“前一个跑完了”；失败不能把整条链弄断
  localChains.set(name, run.catch(() => {}));
  return run;
}

function webLocks() {
  const locks = globalThis.navigator?.locks;
  return typeof locks?.request === 'function' ? locks : null;
}

/**
 * 在 `xflow:queue` 锁内执行 `fn`。
 *
 * ⚠️ Web Locks 不可重入：**锁内不要再调 withQueueLock / enqueue / clearPending**，
 * 会死锁。需要连续读改写时，在同一个回调里把两步都做完。
 */
export function withQueueLock(fn) {
  const locks = webLocks();
  if (locks) return locks.request(QUEUE_LOCK, { mode: 'exclusive' }, () => fn());
  return withLocalLock(QUEUE_LOCK, fn);
}

/**
 * 推送轮次锁。
 *
 * 用 `ifAvailable` 而不是排队：另一个上下文正在推送时，后来者直接让路。
 * 若排队，两个上下文会先后拿到同一份待推快照，把同一批文件提交两次（白烧配额，ADR D7）。
 *
 * 锁的获取顺序永远是 flush → queue（doFlush 持 flush 锁时再去拿 queue 锁）；
 * enqueue / clearPending 只拿 queue 锁，所以不存在反向顺序，不会死锁。
 */
async function withFlushLock(fn) {
  const locks = webLocks();
  if (!locks) return withLocalLock(FLUSH_LOCK, fn);
  return locks.request(FLUSH_LOCK, { mode: 'exclusive', ifAvailable: true }, (lock) =>
    lock ? fn() : { pushed: 0, total: 0, reason: '另一个上下文正在推送' });
}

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
  // clear 也是读改写（要先知道清完之后 badge 是几），必须在锁内
  await withQueueLock(() => writePending([]));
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
 *
 * 入队的整个读改写都在 `xflow:queue` 锁里，否则两个上下文同时收藏会互相覆盖。
 */
export async function enqueue(item) {
  return withQueueLock(async () => {
    const pending = await readPending();
    const next = pending.filter((p) => p.id !== item.id);
    next.push(item);
    await writePending(next);
    return next.length;
  });
}

let flushing = null;

/**
 * 并发调用会共享同一次 flush，避免两个提交互相打架。
 *
 * `flushing` 与 `withFlushLock` 管的是两件事：
 * - `flushing`：**同上下文**去重（popup 连点两下、alarm 与保存路径重叠），共享同一个 promise；
 * - `withFlushLock`：**跨上下文**互斥（两个 popup / 选项页 / service worker），谁抢不到就这轮让路。
 */
export function flush() {
  if (!flushing) {
    flushing = withFlushLock(() => doFlush()).finally(() => {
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

  // 快照读在锁内，网络 I/O 不在锁内：锁只保护"读改写 storage"这一小段。
  // 把网络 I/O 也塞进锁里会让 popup 的 enqueue 在整轮推送期间一直等待。
  const pending = await withQueueLock(() => readPending());
  if (!pending.length) return { pushed: 0, total: 0 };

  const gh = new GitHub(config);

  try {
    // 每次（包括冲突重试）都重新读远端 + 合并，不能拿第一次的旧快照覆盖别人的提交。
    const resolveEntries = async () => {
      const toPush = [];
      let unchanged = 0;
      const readRef = await gh.resolveExistingBranch();
      for (const incoming of pending) {
        const path = repoPath(incoming.id);
        const existing = await retrying(() => gh.readItem(path, readRef));
        if (!existing) {
          toPush.push({ path, item: incoming });
          continue;
        }
        const { item: merged, changed } = mergeItem(existing, incoming);
        if (changed) toPush.push({ path, item: merged });
        else unchanged += 1; // 什么都没变就不要产生 commit（ADR D7）
      }
      return { toPush, unchanged };
    };

    let built = await resolveEntries();
    let pushedCount = 0;
    if (built.toPush.length) {
      const result = await gh.pushItems(
        built.toPush,
        `xflow: ${built.toPush.length} item(s) from ${config.device || 'extension'}`,
        {
          refresh: async () => {
            built = await resolveEntries();
            return built.toPush;
          },
        },
      );
      pushedCount = result.count;
    }
    const unchanged = built.unchanged;

    // 只移除"这一轮处理过、且期间没被重新入队"的条目。
    // 旧写法直接 writePending([])，会把 flush 期间新收藏的那条一起清掉（条目就丢了）。
    // 收尾的读改写同样在锁内：否则会和同一时刻的 enqueue 互相覆盖。
    const handled = new Map(pending.map((p) => [p.id, p.updated_at]));
    await withQueueLock(async () => {
      const after = await readPending();
      await writePending(after.filter((p) => handled.get(p.id) !== p.updated_at));
    });

    await clearLastError();
    return { pushed: pushedCount, unchanged, total: pending.length };
  } catch (error) {
    // 失败要留痕：条目还在队列里，下次重试；原因写下来给选项页看
    await recordError(error);
    throw error;
  }
}
