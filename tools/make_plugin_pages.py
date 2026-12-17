#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""从 plugin_repo/manifest.json 生成「网页启动器」插件页。

manifest 里带 `launch` 字段的插件会在 plugin_repo/p/<id>/index.html 生成一张启动页：
展示图标/说明/注意事项 + 一个大按钮，点击经 JS Bridge `UniHubPluginHost.openNative(id)`
调起本机原生模块。入口与说明都在网页上，改 manifest 或本脚本后重跑即可，
再执行 `python tools/plugin_repo_deploy.py` 发布；客户端不用重装。

不覆盖没有 launch 的纯网页插件（如 notes / countdown，它们的手写页面保持原样）。

用法：
    python tools/make_plugin_pages.py
"""
import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MANIFEST = os.path.join(ROOT, 'plugin_repo', 'manifest.json')

ICONS = {
    'lock': '<rect x="5" y="11" width="14" height="9" rx="2.5"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
    'map': '<path d="M9 4 3.5 6.2v13.3L9 17.3l6 2.2 5.5-2.2V4L15 6.2 9 4Z"/><path d="M9 4v13.3M15 6.2v13.3"/>',
    'package': '<path d="M4 8.2 12 4l8 4.2v7.6L12 20l-8-4.2V8.2Z"/><path d="M4 8.2 12 12.5l8-4.3M12 12.5V20"/>',
    'flask': '<path d="M9 3h6M10 3v6.2L5.3 18a2 2 0 0 0 1.7 3h10a2 2 0 0 0 1.7-3L14 9.2V3"/><path d="M7.5 15h9"/>',
    'course': '<path d="M4 5.5h6a3 3 0 0 1 3 3V20a3 3 0 0 0-3-3H4V5.5Z"/><path d="M20 5.5h-4a3 3 0 0 0-3 3V20a3 3 0 0 1 3-3h4V5.5Z"/>',
    'grade': '<circle cx="12" cy="9" r="6"/><path d="m8.6 14-1.2 6 4.6-2.6L16.6 20l-1.2-6"/><path d="m9.5 9 1.8 1.9L15 7.2"/>',
    'homework': '<path d="M6.4 3.4h8.8L19 7.2v13a.9.9 0 0 1-.9.9H6.4a.9.9 0 0 1-.9-.9V4.3a.9.9 0 0 1 .9-.9Z"/><path d="M15 3.6v3.8h3.8"/><path d="M8.2 11.2h5.4M8.2 14.2h4"/><path d="m14.4 17.1 1.2 1.2 2.6-2.8"/>',
    'geo': '<circle cx="12" cy="12" r="6.2"/><path d="M12 2.6V5.4M12 18.6v2.8M2.6 12H5.4M18.6 12h2.8"/><circle cx="12" cy="12" r="1.9"/>',
}

TPL = r'''<!DOCTYPE html>
<html lang="zh-CN" data-theme="light">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>__NAME__ · UniHub 插件</title>
<style>
  :root{--font:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif;
    --mono:ui-monospace,Menlo,Consolas,monospace;--paper:#fff;--ink:#111214;--ink-2:#4a4d52;--ink-3:#9a9ea5;
    --line:#e6e7ea;--stage:#f4f4f5;--fill:#f2f2f4;--accent:#e8663a;--accent-soft:#fbefe9;
    --hero-bg:#111214;--hero-fg:#fff;--text:var(--ink);--surface:var(--paper);--surface-2:var(--fill);
    --bg:var(--stage);--border:var(--line);--shadow:0 3px 14px rgba(17,18,20,.10)}
  html[data-theme="dark"]{--paper:#15181d;--ink:#f4f5f7;--ink-2:#a8adb6;--ink-3:#6d747e;--line:#2a2e35;
    --stage:#0c0e12;--fill:#1d2128;--accent:#f0784a;--accent-soft:#2b1c16;--hero-bg:#1a1e25;--hero-fg:#f4f5f7;
    --shadow:0 4px 18px rgba(0,0,0,.45)}
  *{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
  body{margin:0;font-family:var(--font);color:var(--text);background:var(--bg);-webkit-font-smoothing:antialiased}
  .topbar{position:sticky;top:0;z-index:20;height:58px;display:flex;align-items:center;gap:12px;padding:0 16px;
    background:color-mix(in srgb,var(--surface) 88%,transparent);backdrop-filter:saturate(160%) blur(18px);
    -webkit-backdrop-filter:saturate(160%) blur(18px);border-bottom:1px solid var(--border)}
  .back{appearance:none;width:34px;height:34px;border-radius:999px;border:1px solid var(--border);
    background:transparent;color:var(--text);font-size:15px;display:grid;place-items:center;padding:0}
  .title{font-size:16px;font-weight:600}
  .title span{margin-left:8px;font-size:10px;font-weight:400;color:var(--ink-3);font-family:var(--mono)}
  .wrap{max-width:640px;margin:0 auto;padding:18px 16px 40px}
  .hero{background:var(--hero-bg);color:var(--hero-fg);border-radius:16px;padding:22px;display:flex;gap:15px;align-items:center;margin-bottom:16px}
  .hero .picon{width:56px;height:56px;border-radius:13px;flex:0 0 auto;background:rgba(255,255,255,.1);display:grid;place-items:center;color:var(--accent)}
  .hero .picon svg{width:28px;height:28px}
  .hero h1{margin:0;font-size:20px;font-weight:600;letter-spacing:-.01em}
  .hero p{margin:6px 0 0;font-size:11px;color:rgba(255,255,255,.6);font-family:var(--mono)}
  .badge{display:inline-block;font-family:var(--mono);font-size:9.5px;letter-spacing:.1em;color:var(--accent);
    border:1px solid rgba(240,120,74,.5);border-radius:5px;padding:3px 7px;margin-bottom:9px}
  .card{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:18px;
    box-shadow:var(--shadow);margin-bottom:14px}
  .card h4{margin:0 0 10px;font-size:13px;font-weight:600}
  .card p{margin:0;font-size:13px;line-height:1.8;color:var(--ink-2)}
  .tags{display:flex;flex-wrap:wrap;gap:6px;margin-top:12px}
  .tags span{font-size:10.5px;padding:5px 9px;border-radius:6px;background:var(--surface-2);color:var(--ink-2)}
  .tips{margin:0;padding-left:18px;font-size:12.5px;line-height:1.9;color:var(--ink-2)}
  .launch{appearance:none;border:1px solid var(--accent);background:var(--accent);color:#fff;
    width:100%;height:50px;border-radius:12px;font-size:15px;font-weight:600;letter-spacing:.01em;margin-top:4px}
  .launch:active{transform:scale(.985)}
  .foot{text-align:center;font-family:var(--mono);font-size:9.5px;color:var(--ink-3);line-height:1.8;margin-top:20px}
</style>
</head>
<body>
<header class="topbar">
  <button class="back" id="back" aria-label="返回">←</button>
  <div class="title">__NAME__ <span>v__VERSION__ · 网页启动器</span></div>
</header>
<div class="wrap">
  <section class="hero">
    <div class="picon">__ICON__</div>
    <div>
      <span class="badge">WEB PLUGIN · __ID__</span>
      <h1>__NAME__</h1>
      <p>__DEV__ · __CAT__</p>
    </div>
  </section>
  <div class="card">
    <h4>关于这个插件</h4>
    <p>__DESC__</p>
    <div class="tags">__TAGS__</div>
  </div>
  __TIPS__
  <button class="launch" id="launch">打开 __NAME__ →</button>
  <p class="foot">UNIHUB ADD-ONS · __ID__.index.html<br>入口与说明从在线仓库下载，改网页即可更新，无需重装客户端</p>
</div>
<script>
(function(){
  var $=function(id){return document.getElementById(id)};
  function toast(msg){
    if(window.UniHubPluginHost&&window.UniHubPluginHost.toast){window.UniHubPluginHost.toast(msg);return}
    var t=document.createElement('div');t.textContent=msg;
    t.style.cssText='position:fixed;left:50%;bottom:30px;transform:translateX(-50%);background:var(--ink);color:var(--paper);padding:10px 18px;border-radius:9px;font-size:12.5px;z-index:99';
    document.body.appendChild(t);setTimeout(function(){t.remove()},1800);
  }
  $('launch').addEventListener('click',function(){
    if(window.UniHubPluginHost&&window.UniHubPluginHost.openNative){
      var r=window.UniHubPluginHost.openNative('__LAUNCH__');
      if(r!=='ok') toast('打开失败：'+String(r).replace(/^err:/,''));
    }else toast('请在 UniHub App 内打开此插件');
  });
  $('back').addEventListener('click',function(){
    if(window.UniHubPluginHost&&window.UniHubPluginHost.close)window.UniHubPluginHost.close();
    else if(history.length>1)history.back();
  });
  try{var q=new URLSearchParams(location.search).get('dark');document.documentElement.dataset.theme=q==='1'?'dark':'light'}catch(e){}
})();
</script>
</body>
</html>
'''


def esc(s):
    return (str(s or '').replace('&', '&amp;').replace('<', '&lt;')
            .replace('>', '&gt;').replace('"', '&quot;'))


def render(p):
    icon = ICONS.get(p.get('icon', ''), ICONS['package'])
    tags = ''.join('<span>%s</span>' % esc(t) for t in p.get('tags', []))
    tips = p.get('tips', [])
    tips_html = ''
    if tips:
        lis = ''.join('<li>%s</li>' % esc(t) for t in tips)
        tips_html = '<div class="card"><h4>使用前注意</h4><ul class="tips">%s</ul></div>' % lis
    return (TPL.replace('__NAME__', esc(p.get('name', p['id'])))
               .replace('__ID__', esc(p['id']))
               .replace('__VERSION__', str(p.get('version', 1)))
               .replace('__DEV__', esc(p.get('dev', 'UniHub 官方')))
               .replace('__CAT__', esc(p.get('cat', '实用工具')))
               .replace('__DESC__', esc(p.get('desc', '')))
               .replace('__ICON__', icon)
               .replace('__TAGS__', tags)
               .replace('__TIPS__', tips_html)
               .replace('__LAUNCH__', esc(p['launch'])))


def main():
    with open(MANIFEST, encoding='utf-8') as f:
        data = json.load(f)
    made = []
    for p in data.get('plugins', []):
        if not p.get('launch'):
            continue
        target = os.path.join(ROOT, 'plugin_repo', 'p', p['id'], 'index.html')
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, 'w', encoding='utf-8', newline='\n') as f:
            f.write(render(p))
        made.append((p['id'], len(render(p))))
    for pid, size in made:
        print('  %-16s %6d B  -> plugin_repo/p/%s/index.html' % (pid, size, pid))
    print('\n生成 %d 个启动器页；纯网页插件（notes/countdown）未改动。' % len(made))


if __name__ == '__main__':
    main()
