import { api, isFirefox } from './api.js';
import { buildItem } from './item.js';
import * as queue from './queue.js';

const ALARM = 'xflow-flush';
const FLUSH_PERIOD_MINUTES = 5;

api.runtime.onInstalled.addListener(() => {
  api.alarms.create(ALARM, { periodInMinutes: FLUSH_PERIOD_MINUTES });
});

api.runtime.onStartup.addListener(() => {
  api.alarms.create(ALARM, { periodInMinutes: FLUSH_PERIOD_MINUTES });
  queue.flush().catch(() => {});
});

api.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === ALARM) queue.flush().catch(() => {});
});

api.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  const type = message?.type;

  if (type === 'save') {
    handleSave(message.payload)
      .then(sendResponse)
      .catch((error) => sendResponse({ ok: false, error: error?.message ?? String(error) }));
    return true; // 保持消息通道打开以便异步回包
  }

  if (type === 'flush') {
    queue
      .flush()
      .then((result) => sendResponse({ ok: true, ...result }))
      .catch((error) => sendResponse({ ok: false, error: error?.message ?? String(error) }));
    return true;
  }

  if (type === 'status') {
    Promise.all([queue.getConfig(), queue.pendingCount()]).then(([config, pending]) => {
      sendResponse({
        ok: true,
        configured: queue.isConfigured(config),
        device: config?.device ?? null,
        pending,
        isFirefox,
      });
    });
    return true;
  }

  return false;
});

/**
 * 保存流程：建载荷 → 入队 → 尝试立即推送。
 *
 * 推送失败**不算保存失败** —— 条目已经在队列里，等 alarm 重试。
 */
async function handleSave(payload) {
  const url = payload?.url;
  if (!url) return { ok: false, error: '没有可收藏的地址' };

  const config = await queue.getConfig();
  const meta = payload.meta ?? {};

  const extra = {};
  if (typeof meta.scroll === 'number') extra.scroll = meta.scroll;

  const item = await buildItem({
    url,
    title: payload.title ?? meta.title,
    excerpt: meta.description,
    cover: meta.image,
    favicon: meta.icon,
    siteName: meta.siteName,
    tags: payload.tags ?? [],
    collections: payload.collections ?? [],
    source: payload.source ?? 'ext',
    device: config?.device ?? 'extension',
    // 选中文字属于状态 → 写 state.highlights（ADR 0010）。老版本写在 extra.highlight，
    // 读回来由 mergeItem / App 端 fromJson 迁移；新条目不要再产生 legacy 字段。
    highlight: meta.selection,
    extra,
  });

  const queued = await queue.enqueue(item);
  if (!queue.isConfigured(config)) {
    return { ok: true, item, queued, pushed: 0, message: '已暂存，配置仓库后会自动推送' };
  }

  try {
    // 不能只调 flush()：它可能共享到"入队之前就开始"的那一轮，会漏掉刚存的这条
    const result = await queue.flushUntilGone(item);
    // 这一轮有可能让路给另一个上下文（reason = 另一个上下文正在推送），
    // 那时条目仍在队列里，要如实告诉用户，不能报"已保存"。
    const stillQueued = (await queue.readPending()).length;
    return { ok: true, item, queued: stillQueued, ...result, message: result.reason };
  } catch (error) {
    return { ok: true, item, queued, message: `已暂存（推送失败：${error?.message ?? error}）` };
  }
}
