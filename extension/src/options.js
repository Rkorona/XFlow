import { GitHub } from './github.js';
import * as queue from './queue.js';

/**
 * 选项页是独立上下文（≠ popup，≠ service worker）。它直接 import queue 而不走消息转发：
 * `xflow:queue` / `xflow:flush` 两把 Web Lock 是跨上下文的，所以“在这里推送”与
 * “popup 同时收藏”不会互相覆盖，也不会各提交一次。
 */

const $ = (id) => document.getElementById(id);

function setStatus(text) {
  $('status').textContent = text;
}

function defaultDevice() {
  const ua = navigator.userAgent;
  const browser = /Firefox\//.test(ua) ? 'firefox' : 'chrome';
  const os = /Windows/.test(ua)
    ? 'win'
    : /Macintosh|Mac OS/.test(ua)
      ? 'mac'
      : /Linux/.test(ua)
        ? 'linux'
        : 'pc';
  return `${os}-${browser}`;
}

function readForm() {
  return {
    owner: $('owner').value.trim(),
    repo: $('repo').value.trim(),
    branch: $('branch').value.trim() || 'main',
    device: $('device').value.trim() || defaultDevice(),
    token: $('token').value.trim(),
  };
}

async function load() {
  const config = (await queue.getConfig()) ?? {};
  $('owner').value = config.owner ?? '';
  $('repo').value = config.repo ?? '';
  $('branch').value = config.branch ?? 'main';
  $('device').value = config.device ?? defaultDevice();
  $('token').value = config.token ?? '';
  await refreshPending();
}

/** 上一次推送失败的原因（失败时记在 storage.local，重启浏览器也还在）。 */
async function refreshLastError() {
  const lastError = await queue.getLastError();
  if (!lastError) {
    $('last-error').textContent = '';
    return;
  }
  const at = new Date(lastError.at);
  const time = Number.isNaN(at.getTime())
    ? ''
    : `${String(at.getHours()).padStart(2, '0')}:${String(at.getMinutes()).padStart(2, '0')}`;
  const status = lastError.status ? `（HTTP ${lastError.status}）` : '';
  $('last-error').textContent = `上次推送失败${time ? ` ${time}` : ''}${status}：${lastError.message}`;
}

async function refreshPending() {
  const pending = await queue.pendingCount();
  if (pending > 0) setStatus(`队列中有 ${pending} 条待推送`);
  await refreshLastError();
}

$('save').addEventListener('click', async () => {
  const config = readForm();
  if (!config.owner || !config.repo || !config.token) {
    setStatus('owner / 仓库名 / PAT 都不能为空');
    return;
  }
  await queue.saveConfig(config);
  setStatus('已保存');

  try {
    const result = await queue.flush();
    setStatus(`已保存，推送 ${result.pushed ?? 0} 条（队列剩 ${await queue.pendingCount()} 条）`);
  } catch (error) {
    setStatus(`已保存，但推送失败：${error?.message ?? error}`);
    await refreshLastError();
  }
});

$('test').addEventListener('click', async () => {
  setStatus('测试中…');
  try {
    const info = await new GitHub(readForm()).testConnection();
    const visibility = info.private ? '私有' : '公开';
    const branchNote =
      info.defaultBranch && info.defaultBranch !== readForm().branch
        ? `，注意默认分支是 ${info.defaultBranch}`
        : '';
    setStatus(`连通正常：${info.fullName}，${visibility}，分支 ${info.branch ?? readForm().branch}${branchNote}`);
  } catch (error) {
    setStatus(`连不通：${error?.message ?? error}`);
  }
});

$('flush').addEventListener('click', async () => {
  setStatus('推送中…');
  try {
    const result = await queue.flush();
    setStatus(
      `推送完成：新提交 ${result.pushed ?? 0} 条，无变化 ${result.unchanged ?? 0} 条，` +
        `队列剩 ${await queue.pendingCount()} 条`,
    );
  } catch (error) {
    setStatus(`推送失败：${error?.message ?? error}`);
    await refreshLastError();
  }
});

$('clear').addEventListener('click', async () => {
  await queue.clearPending();
  setStatus('队列已清空');
});

load().catch((error) => setStatus(`加载失败：${error?.message ?? error}`));
