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
  if (meta.selection) extra.highlight = meta.selection;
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
    extra,
  });

  const queued = await queue.enqueue(item);
  if (!queue.isConfigured(config)) {
    return { ok: true, item, queued, pushed: 0, message: '已暂存，配置仓库后会自动推送' };
  }

  try {
    // 不能只调 flush()：它可能共享到"入队之前就开始"的那一轮，会漏掉刚存的这条
    const result = await queue.flushUntilGone(item);
    return { ok: true, item, queued: 0, ...result };
  } catch (error) {
    return { ok: true, item, queued, message: `已暂存（推送失败：${error?.message ?? error}）` };
  }
}
