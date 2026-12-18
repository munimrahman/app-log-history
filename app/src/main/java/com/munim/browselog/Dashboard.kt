package com.munim.browselog

/** The single-page HTML dashboard served at "/" by DashboardServer. */
object Dashboard {
    val PAGE = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Device Log</title>
<style>
  body { font-family: -apple-system, Roboto, Arial, sans-serif; margin: 0; background: #111; color: #eee; }
  header { padding: 14px 16px; background: #1b1b1b; border-bottom: 1px solid #333; position: sticky; top: 0; }
  h1 { font-size: 18px; margin: 0 0 10px 0; }
  .tabs { display: flex; gap: 6px; flex-wrap: wrap; }
  .tab { padding: 6px 12px; border-radius: 16px; background: #2a2a2a; cursor: pointer; font-size: 13px; border: 1px solid #3a3a3a; }
  .tab.active { background: #4a7dff; border-color: #4a7dff; }
  main { padding: 10px 14px 40px; }
  .row { background: #1b1b1b; border: 1px solid #2a2a2a; border-radius: 10px; padding: 10px 12px; margin-bottom: 8px; }
  .app { font-size: 11px; color: #8ab4ff; margin-bottom: 4px; }
  .title { font-weight: 600; font-size: 14px; }
  .text { font-size: 13px; color: #ccc; margin-top: 2px; white-space: pre-wrap; word-break: break-word; }
  .time { font-size: 11px; color: #888; margin-top: 6px; }
  .empty { color: #888; padding: 30px 0; text-align: center; }
  img.thumb { width: 100%; border-radius: 8px; display: block; }
  .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(110px, 1fr)); gap: 8px; }
</style>
</head>
<body>
<header>
  <h1>Device Log</h1>
  <div class="tabs" id="tabs"></div>
</header>
<main id="main"><div class="empty">Loading&hellip;</div></main>
<script>
const sections = [
  { key: 'notifications', label: 'Notifications' },
  { key: 'screentext', label: 'Screen Text' },
  { key: 'calls', label: 'Calls' },
  { key: 'sms', label: 'SMS' },
  { key: 'contacts', label: 'Contacts' },
  { key: 'photos', label: 'Photos' }
];
let active = 'notifications';

function fmtTime(ms) {
  if (!ms) return '';
  const d = new Date(ms);
  return d.toLocaleString();
}

function renderTabs() {
  const tabs = document.getElementById('tabs');
  tabs.innerHTML = '';
  for (const s of sections) {
    const el = document.createElement('div');
    el.className = 'tab' + (s.key === active ? ' active' : '');
    el.textContent = s.label;
    el.onclick = () => { active = s.key; renderTabs(); load(); };
    tabs.appendChild(el);
  }
}

async function load() {
  const main = document.getElementById('main');
  main.innerHTML = '<div class="empty">Loading&hellip;</div>';
  try {
    const res = await fetch('/api/' + active);
    const data = await res.json();
    render(active, data, main);
  } catch (e) {
    main.innerHTML = '<div class="empty">Could not load. Pull to refresh.</div>';
  }
}

function render(key, data, main) {
  if (!data || data.length === 0) {
    main.innerHTML = '<div class="empty">Nothing here yet.</div>';
    return;
  }
  if (key === 'photos') {
    const grid = document.createElement('div');
    grid.className = 'grid';
    for (const p of data) {
      const img = document.createElement('img');
      img.className = 'thumb';
      img.loading = 'lazy';
      img.src = '/api/photo/' + p.id;
      img.title = p.name + (p.screenshot ? ' (screenshot)' : '');
      grid.appendChild(img);
    }
    main.innerHTML = '';
    main.appendChild(grid);
    return;
  }
  main.innerHTML = '';
  for (const item of data) {
    const row = document.createElement('div');
    row.className = 'row';
    if (key === 'notifications') {
      row.innerHTML = '<div class="app">' + esc(item.app) + '</div>' +
        '<div class="title">' + esc(item.title) + '</div>' +
        '<div class="text">' + esc(item.text) + '</div>' +
        '<div class="time">' + fmtTime(item.time) + '</div>';
    } else if (key === 'screentext') {
      row.innerHTML = '<div class="app">' + esc(item.app) + '</div>' +
        '<div class="text">' + esc(item.text) + '</div>' +
        '<div class="time">' + fmtTime(item.time) + '</div>';
    } else if (key === 'calls') {
      row.innerHTML = '<div class="title">' + esc(item.name || item.number) + ' &middot; ' + esc(item.type) + '</div>' +
        '<div class="text">' + esc(item.number) + (item.duration ? ' &middot; ' + item.duration + 's' : '') + '</div>' +
        '<div class="time">' + fmtTime(item.time) + '</div>';
    } else if (key === 'sms') {
      row.innerHTML = '<div class="title">' + esc(item.address) + ' &middot; ' + esc(item.type) + '</div>' +
        '<div class="text">' + esc(item.body) + '</div>' +
        '<div class="time">' + fmtTime(item.time) + '</div>';
    } else if (key === 'contacts') {
      row.innerHTML = '<div class="title">' + esc(item.name) + '</div>' +
        '<div class="text">' + esc(item.number) + '</div>';
    }
    main.appendChild(row);
  }
}

function esc(s) {
  if (s === undefined || s === null) return '';
  return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

renderTabs();
load();
</script>
</body>
</html>
""".trimIndent()
}
