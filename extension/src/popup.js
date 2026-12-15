import { api } from './api.js';
import { extractMeta, grabPage } from './extract.js';

const $ = (id) => document.getElementById(id);

function splitList(raw) {
  return raw
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
}

function sourceFor() {
  return /Firefox\//.test(navigator.userAgent) ? 'ext-firefox' : 'ext-chrome';
}

function send(message) {
  return api.runtime.sendMessage(message);
}

async function activeTab() {
  const [tab] = await api.tabs.query({ active: true, currentWindow: true });
  return tab ?? null;
}

/**
 * 在页面里跑 grabPage。chrome:// 、扩展商店、PDF 阅读器等页面不允许注入，
 * 这种情况下退化成"只有 URL 和 tab.title"，收藏照样能成。
 */
async function grab(tab) {
  try {
    const [injection] = await api.scripting.executeScript({
      target: { tabId: tab.id },
      func: grabPage,
    });
    return injection?.result ?? null;
  } catch {
    return null;
  }
}

async function main() {
  const tab = await activeTab();
  const settingsLink = $('open-options');
  settingsLink.addEventListener('click', (event) => {
    event.preventDefault();
    api.runtime.openOptionsPage();
  });

  if (!tab?.url || !/^https?:\/\//.test(tab.url)) {
    $('title').textContent = '这个页面不能收藏';
    $('host').textContent = tab?.url ?? '';
    $('save').disabled = true;
    return;
  }

  const raw = await grab(tab);
  const meta = extractMeta(raw ?? {}, tab.url);

  $('title').textContent = meta.title || tab.title || tab.url;
  try {
    $('host').textContent = new URL(tab.url).host;
  } catch {
    $('host').textContent = '';
  }

  if (meta.icon) {
    $('favicon').src = meta.icon;
    $('favicon').hidden = false;
  }
  if (meta.description) {
    $('description').textContent = meta.description;
    $('description').hidden = false;
  }
  if (meta.image) {
    $('cover').src = meta.image;
    $('cover').hidden = false;
    // 封面挂了就不要留一块空白
    $('cover').addEventListener('error', () => {
      $('cover').hidden = true;
    });
  }

  const status = await send({ type: 'status' });
  if (!status?.configured) $('unconfigured').hidden = false;

  const button = $('save');
  button.addEventListener('click', async () => {
    button.disabled = true;
    $('status').textContent = '保存中…';

    let result;
    try {
      result = await send({
        type: 'save',
        payload: {
          url: tab.url,
          title: meta.title || tab.title || null,
          meta,
          tags: splitList($('tags').value),
          collections: splitList($('collections').value),
          source: sourceFor(),
        },
      });
    } catch (error) {
      $('status').textContent = `失败：${error?.message ?? error}`;
      button.disabled = false;
      return;
    }

    if (!result?.ok) {
      $('status').textContent = `失败：${result?.error ?? '未知错误'}`;
      button.disabled = false;
      return;
    }

    if (result.pushed) {
      $('status').textContent = `已保存并推送（${result.pushed} 条 → 一个 commit）`;
    } else if (result.queued) {
      $('status').textContent = result.message ?? `已暂存（队列 ${result.queued} 条）`;
    } else if (result.unchanged) {
      $('status').textContent = '这条已经在收藏里了，没有变化';
    } else {
      $('status').textContent = '已保存';
    }
    setTimeout(() => window.close(), 900);
  });
}

main().catch((error) => {
  $('title').textContent = '出错了';
  $('status').textContent = error?.message ?? String(error);
});
