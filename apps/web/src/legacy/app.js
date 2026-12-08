/* ---------------- 空工作区 ---------------- */
function seedData(){
  return { me: "我", projects: [] };
}

const LS_KEY = "worktrail.ledger.v2";
let S = null;
let UI = {
  pid: "all", tab: "workbench",
  logFilter: "全部", fileFilter: "全部", projFilter: "全部",
  fileState: "在库", arcProj: "全部", arcType: "全部", arcQ: ""
};

function load(){
  try{
    const raw = localStorage.getItem(LS_KEY);
    if(raw){
      const d = JSON.parse(raw);
      if(d && d.projects && d.projects.length){ S = d; return; }
    }
  }catch(e){}
  S = seedData();
  save();
}
function save(){
  try{ localStorage.setItem(LS_KEY, JSON.stringify(S)); }catch(e){}
  scheduleSync();
}
function isAll(){ return UI.pid === "all"; }
function cur(){
  if(isAll()) return S.projects[0];
  return S.projects.find(p=>p.id===UI.pid) || S.projects[0];
}
function activeProjects(){ return S.projects.filter(p=>!p.archived); }
function archivedProjects(){ return S.projects.filter(p=>p.archived); }

/* ---------------- 工具 ---------------- */
function esc(s){
  return String(s==null?"":s)
    .replace(/&/g,"&amp;").replace(/</g,"&lt;").replace(/>/g,"&gt;")
    .replace(/"/g,"&quot;");
}
function pad(n){ return String(n).padStart(2,"0"); }
function nowStr(){
  const d = new Date();
  return d.getFullYear()+"-"+pad(d.getMonth()+1)+"-"+pad(d.getDate())+" "+pad(d.getHours())+":"+pad(d.getMinutes());
}
function today(){ return nowStr().slice(0,10); }
function md(s){
  if(!s) return "—";
  return s.length >= 10 ? s.slice(5) : s;
}
function daysBetween(a, b){
  return Math.round((new Date(b) - new Date(a)) / 86400000);
}
function isOverdue(t){
  if(!t || t.status === "已完成") return false;
  if(!t.due || t.due === "待定" || t.due.length < 10) return false;
  return t.due < today();
}
function daysLeft(t){
  if(!t.due || t.due.length < 10) return null;
  return daysBetween(today(), t.due);
}
function waitDays(t){
  if(!t.waitingOn || !t.waitingSince || t.waitingSince.length < 10) return 0;
  return Math.max(0, daysBetween(t.waitingSince, today()));
}
function overdueDays(t){
  if(!isOverdue(t)) return 0;
  return Math.max(1, daysBetween(t.due, today()));
}
const AV_COLORS = ["#4f5ed7","#0f8f68","#c2681f","#7c4dd6","#0e7fa8","#b0455c","#3f7a3f","#8a5a2b"];
function hashName(n){
  let h = 0;
  for(let i=0;i<(n||"").length;i++){ h = (h*31 + n.charCodeAt(i)) % 99991; }
  return h;
}
function av(name, size){
  size = size || 22;
  const c = AV_COLORS[hashName(name||"?") % AV_COLORS.length];
  const ch = (name||"?").slice(0,1);
  return '<span class="av" style="width:'+size+'px;height:'+size+'px;background:'+c+';font-size:'+Math.round(size*0.44)+'px">'+esc(ch)+'</span>';
}
function avrow(name){
  return '<span class="avrow">'+av(name)+'<span>'+esc(name)+'</span></span>';
}
function healthBadge(h){
  const m = {"正常":"green","有风险":"amber","高风险":"red"};
  return '<span class="b '+(m[h]||"gray")+'"><span class="pt"></span>'+esc(h)+'</span>';
}
function statusBadge(s){
  const m = {"进行中":"blue","已交付":"green","已暂停":"gray","待启动":"gray"};
  return '<span class="b '+(m[s]||"gray")+'">'+esc(s)+'</span>';
}
function progClass(p){
  if(p >= 100) return "done";
  if(p.health === "高风险") return "bad";
  if(p.health === "有风险") return "warn";
  return "";
}
function toast(msg){
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.add("on");
  clearTimeout(el._t);
  el._t = setTimeout(()=>el.classList.remove("on"), 1900);
}
function addLog(p, kind, text){
  p.logs.unshift({ t: nowStr(), a: "我", k: kind, x: text });
  save();
}
function openTasksOf(p){ return (p.tasks||[]).filter(t=>t.status !== "已完成"); }
function overdueOf(p){ return (p.tasks||[]).filter(isOverdue); }
function waitingOf(p){ return (p.tasks||[]).filter(t=>t.status!=="已完成" && t.waitingOn); }
function unwrittenOf(p){ return (p.agreements||[]).filter(a=>!a.written); }
function liveFilesOf(p){ return (p.files||[]).filter(f=>!f.archived); }
function arcFilesOf(p){ return (p.files||[]).filter(f=>f.archived); }

function allTasks(){
  const arr = [];
  activeProjects().forEach(p=>{
    (p.tasks||[]).forEach(t=>{
      arr.push(Object.assign({}, t, {pid:p.id, pname:p.name, pcode:p.code}));
    });
  });
  return arr;
}
function allAgreements(){
  const arr = [];
  activeProjects().forEach(p=>{
    (p.agreements||[]).forEach(a=>{
      arr.push(Object.assign({}, a, {pid:p.id, pname:p.name}));
    });
  });
  return arr;
}
function allFiles(){
  const arr = [];
  S.projects.forEach(p=>{
    (p.files||[]).forEach(f=>{
      arr.push(Object.assign({}, f, {pid:p.id, pname:p.name, pcode:p.code, pArchived:!!p.archived}));
    });
  });
  return arr;
}

/* ---------------- 侧栏 ---------------- */
function renderSidebar(){
  const act = activeProjects();
  const arc = archivedProjects();
  const avg = act.length ? Math.round(act.reduce((s,p)=>s+p.progress,0)/act.length) : 0;
  const openTotal = act.reduce((s,p)=>s+openTasksOf(p).length,0);

  const one = p =>
    '<button class="pitem '+(p.id===UI.pid?"on":"")+'" data-action="enter" data-pid="'+p.id+'">'
      + '<span class="pname">'+esc(p.name)+'</span>'
      + '<span class="pmeta"><span class="pbar"><i class="'+progClass(p)+'" style="width:'+p.progress+'%"></i></span>'
      + '<span class="ppct">'+p.progress+'%</span></span>'
    + '</button>';

  document.getElementById("sidebar").innerHTML =
    '<div class="brand">'
      + '<div class="logo">留</div>'
      + '<div><span class="brand-t">项目留痕台</span><span class="brand-s">个人版 · PERSONAL</span></div>'
    + '</div>'
    + '<button class="pitem home '+(isAll()?"on":"")+'" data-action="enter" data-pid="all">'
      + '<span class="pname">全部项目 · 工作台</span>'
      + '<span class="pmeta"><span class="pbar"><i style="width:'+avg+'%"></i></span><span class="ppct">'+openTotal+'</span></span>'
    + '</button>'
    + '<div class="side-label"><span>在管项目</span><span class="cnt">'+act.length+'</span></div>'
    + '<div class="plist">'+act.map(one).join("")+'</div>'
    + (arc.length
        ? '<div class="side-label" style="margin-top:10px"><span>已归档</span><span class="cnt">'+arc.length+'</span></div>'
          + '<div class="plist" style="flex:0 0 auto;max-height:180px">'+arc.map(p=>
              '<button class="pitem arc '+(p.id===UI.pid?"on":"")+'" data-action="enter" data-pid="'+p.id+'">'
                + '<span class="pname">'+esc(p.name)+'</span>'
                + '<span class="pmeta"><span class="b gray" style="font-size:10px">'+esc(p.archivedAt)+'</span></span>'
              + '</button>').join("")+'</div>'
        : '')
    + '<div class="side-foot">'
      + '<button class="ghost-btn" data-action="new-project">＋ 新建项目</button>'
      + '<button class="ghost-btn" data-action="backup">导出备份（JSON）</button>'
      + '<button class="ghost-btn" data-action="restore">从备份恢复</button>'
      + '<button class="ghost-btn" data-action="reset">清空所有数据</button>'
      + '<button class="ghost-btn" data-action="sync-connect" id="syncBtn">'+(SYNC.token?"重新连接后端":"连接后端")+'</button>'
      + '<div class="sync-note '+syncClass()+'" id="syncNote"><span class="sync-dot"></span><span>'+esc(syncLabel())+'</span></div>'
      + '<div class="local-note"><span class="dot-live"></span><span>'+(SYNC.state==="connected"?"任务与约定已同步到后端":"数据只存在本机浏览器；连接后写入后端")+'</span></div>'
    + '</div>';
}

/* ---------------- 头部 ---------------- */
function renderHead(){
  if(isAll()){
    const act = activeProjects();
    const avg = act.length ? Math.round(act.reduce((s,p)=>s+p.progress,0)/act.length) : 0;
    const od = allTasks().filter(isOverdue).length;
    const waiting = allTasks().filter(t=>t.status!=="已完成" && t.waitingOn).length;
    const unwritten = allAgreements().filter(a=>!a.written).length;
    const arcN = allFiles().filter(f=>f.archived).length;

    document.getElementById("phead").innerHTML =
      '<div class="phead-l">'
        + '<div class="ptitle"><h1>全部项目</h1><span class="code">个人工作台</span></div>'
        + '<div class="psub">'
          + '<span>在管 '+act.length+' 个 · 整体 '+avg+'%</span><span class="dot"></span>'
          + '<span'+(od?' style="color:#b02a20"':'')+'>逾期 '+od+' 项</span><span class="dot"></span>'
          + '<span>卡在别人手里 '+waiting+' 项</span><span class="dot"></span>'
          + '<span'+(unwritten?' style="color:#a2660a"':'')+'>口头约定待补 '+unwritten+' 条</span><span class="dot"></span>'
          + '<span>已归档文件 '+arcN+' 份</span>'
        + '</div>'
      + '</div>'
      + '<div class="phead-r">'
        + '<button class="btn" data-action="agreement-new">＋ 记约定</button>'
        + '<button class="btn" data-action="note-new">＋ 快速留痕</button>'
        + '<button class="btn" data-action="export-all">导出总览</button>'
        + '<button class="btn primary" data-action="new-project">＋ 新建项目</button>'
      + '</div>';
    return;
  }

  const p = cur();
  const parties = (p.parties||[]).slice(0,5).map(m=>av(m.name,24)).join("");
  const extra = (p.parties||[]).length > 5 ? '<span class="b gray">+'+(p.parties.length-5)+'</span>' : "";

  const right = p.archived
    ? '<button class="btn" data-action="enter" data-pid="all">← 全部项目</button>'
      + '<button class="btn" data-action="export">导出报告</button>'
      + '<button class="btn primary" data-action="unarchive-project" data-id="'+p.id+'">恢复项目</button>'
    : '<button class="btn" data-action="enter" data-pid="all">← 全部项目</button>'
      + '<button class="btn" data-action="note-new">＋ 快速留痕</button>'
      + '<button class="btn" data-action="export">导出报告</button>'
      + '<button class="btn" data-action="archive-project" data-id="'+p.id+'">归档项目</button>'
      + '<button class="btn primary" data-action="task-new">＋ 新建任务</button>';

  document.getElementById("phead").innerHTML =
    '<div class="phead-l">'
      + '<div class="ptitle"><h1>'+esc(p.name)+'</h1><span class="code">'+esc(p.code)+'</span>'
        + statusBadge(p.status)+healthBadge(p.health)
        + (p.archived? '<span class="b gray"><span class="pt"></span>已归档 '+esc(p.archivedAt)+'</span>' : '')
      + '</div>'
      + '<div class="psub">'
        + '<span>我负责</span><span class="dot"></span>'
        + '<span>周期 '+esc(p.start)+' → '+esc(p.due)+'</span><span class="dot"></span>'
        + '<span class="avstack">'+parties+'</span>'+extra
        + '<span class="dim">相关方</span>'
      + '</div>'
    + '</div>'
    + '<div class="phead-r">'+right+'</div>';
}

/* ---------------- 标签页 ---------------- */
const PROJ_TABS = [
  {k:"overview",   n:"概览"},
  {k:"tasks",      n:"任务"},
  {k:"agreements", n:"关键约定"},
  {k:"changes",    n:"变更记录"},
  {k:"decisions",  n:"决策档案"},
  {k:"files",      n:"文件归档"},
  {k:"timeline",   n:"时间线"}
];
const ALL_TABS = [
  {k:"workbench", n:"工作台"},
  {k:"mytasks",   n:"我的待办"},
  {k:"archive",   n:"归档库"},
  {k:"alllog",    n:"全部动态"}
];
function renderTabs(){
  const all = isAll();
  const list = all ? ALL_TABS : PROJ_TABS;
  let counts = {};
  if(all){
    counts.mytasks = allTasks().filter(t=>t.status!=="已完成").length;
    counts.archive = allFiles().filter(f=>f.archived).length;
    counts.alllog = S.projects.reduce((s,p)=>s+p.logs.length,0);
  }else{
    const p = cur();
    counts = {
      tasks: openTasksOf(p).length,
      agreements: (p.agreements||[]).length,
      changes: p.changes.length,
      decisions: p.decisions.length,
      files: p.files.length,
      timeline: p.logs.length
    };
  }
  document.getElementById("tabs").innerHTML = list.map(t=>
    '<button class="tab '+(UI.tab===t.k?"on":"")+'" data-action="tab" data-tab="'+t.k+'">'
      + esc(t.n) + (counts[t.k] ? '<span class="n">'+counts[t.k]+'</span>' : '')
    + '</button>'
  ).join("");
}

/* ================= 工作台 ================= */
function viewWorkbench(){
  const act = activeProjects();
  const tasks = allTasks();
  const openN = tasks.filter(t=>t.status!=="已完成").length;
  const od = tasks.filter(isOverdue);
  const waiting = tasks.filter(t=>t.status!=="已完成" && t.waitingOn);
  const unwritten = allAgreements().filter(a=>!a.written);
  const avg = act.length ? Math.round(act.reduce((s,p)=>s+p.progress,0)/act.length) : 0;
  const arcFiles = allFiles().filter(f=>f.archived);

  const stats =
    '<div class="stats">'
      + '<div class="stat"><span class="k">在管项目</span><span class="v">'+act.length+'<span class="u">个</span></span>'
        + '<span class="x">'+act.filter(p=>p.status==="进行中").length+' 进行中 · '+act.filter(p=>p.status==="已暂停").length+' 暂停 · 归档 '+archivedProjects().length+'</span></div>'
      + '<div class="stat"><span class="k">我未完成的任务</span><span class="v">'+openN+'<span class="u">项</span></span>'
        + '<span class="x">整体进度 '+avg+'%</span></div>'
      + '<div class="stat"><span class="k">逾期 / 卡在别人手里</span><span class="v">'+od.length+'<span class="u">/ '+waiting.length+'</span></span>'
        + '<span class="x">'+(od.length?'<em>有 '+od.length+' 项已过截止日</em>':'暂无逾期')+'</span></div>'
      + '<div class="stat"><span class="k">已归档文件</span><span class="v">'+arcFiles.length+'<span class="u">份</span></span>'
        + '<span class="x">共 '+allFiles().length+' 份文件 · 口头约定待补 '+unwritten.length+' 条</span></div>'
    + '</div>';

  const filters = ["全部","进行中","已交付","已暂停","有风险"];
  const chips = filters.map(f=>'<button class="chip '+(UI.projFilter===f?"on":"")+'" data-action="proj-filter" data-v="'+f+'">'+f+'</button>').join("");

  let list = act.slice();
  if(UI.projFilter === "有风险") list = list.filter(p=>p.health !== "正常");
  else if(UI.projFilter !== "全部") list = list.filter(p=>p.status === UI.projFilter);

  const rank = s => ({"进行中":0,"已暂停":1,"已交付":2})[s] !== undefined ? ({"进行中":0,"已暂停":1,"已交付":2})[s] : 3;
  list.sort((a,b)=> rank(a.status)!==rank(b.status) ? rank(a.status)-rank(b.status) : b.progress-a.progress);

  const cards = list.map(p=>{
    const open = openTasksOf(p);
    const odc = overdueOf(p).length;
    const wt = waitingOf(p).length;
    const ar = arcFilesOf(p).length;
    const last = p.logs[0];
    return '<div class="pcard" data-action="enter" data-pid="'+p.id+'">'
      + '<div class="pc-h"><span class="pc-name">'+esc(p.name)+'</span><span class="code">'+esc(p.code)+'</span></div>'
      + '<div class="pc-m">'+statusBadge(p.status)+healthBadge(p.health)+'</div>'
      + '<div class="pc-bar"><span class="prog"><i class="'+progClass(p)+'" style="width:'+p.progress+'%"></i></span>'
        + '<span class="pc-pct">'+p.progress+'%</span></div>'
      + '<div class="pc-mini">'
        + '<span class="m"><b>'+open.length+'</b><span>待办</span></span>'
        + '<span class="m"><b class="'+(odc?"r":"")+'">'+odc+'</b><span>逾期</span></span>'
        + '<span class="m"><b class="'+(wt?"a":"")+'">'+wt+'</b><span>等对方</span></span>'
        + '<span class="m"><b>'+ar+'</b><span>已归档</span></span>'
      + '</div>'
      + '<div class="pc-last">'+av("我",16)+'<span class="tx">'+(last ? esc(last.x) : "暂无留痕记录")+'</span></div>'
    + '</div>';
  }).join("") || (act.length
    ? '<div class="card"><div class="empty"><b>没有符合条件的项目</b>换个筛选条件试试</div></div>'
    : '<div class="card"><div class="empty"><b>还没有项目</b>先新建一个项目，再记录任务、约定和文件'
      + '<div style="margin-top:12px"><button class="btn primary" data-action="new-project">＋ 新建项目</button></div></div></div>');

  const focus = [];
  od.forEach(t=>focus.push({p:0, t:t, why:'<span class="b red"><span class="pt"></span>逾期 '+overdueDays(t)+' 天</span>'}));
  waiting.filter(t=>!isOverdue(t)).forEach(t=>focus.push({p:1, t:t, why:'<span class="b amber"><span class="pt"></span>等 '+esc(t.waitingOn)+' '+waitDays(t)+' 天</span>'}));
  tasks.filter(t=>{
    if(t.status==="已完成"||isOverdue(t)) return false;
    const d = daysLeft(t);
    return d !== null && d >= 0 && d <= 7;
  }).forEach(t=>focus.push({p:2, t:t, why:'<span class="b gray">'+daysLeft(t)+' 天后到期</span>'}));

  const focusHtml = focus.slice(0,6).map(x=>
    '<div class="todo">'
      + '<div class="todo-b"><span class="todo-t">'+esc(x.t.title)+'</span>'
        + '<span class="todo-m">'+x.why+'<span>'+esc(x.t.pname)+'</span><span>·</span><span>截止 '+md(x.t.due)+'</span></span></div>'
      + '<button class="btn sm" data-action="enter-task" data-pid="'+x.t.pid+'" data-id="'+x.t.id+'">打开</button>'
    + '</div>'
  ).join("") || '<div class="empty"><b>没有紧急事项</b>今天可以安心推进主线</div>';

  const unwHtml = allAgreements().filter(a=>!a.written).slice(0,5).map(a=>
    '<div class="todo">'
      + '<div class="todo-b"><span class="todo-t">'+esc(a.topic)+'</span>'
        + '<span class="todo-m"><span class="b amber">'+esc(a.channel)+'</span><span>'+esc(a.who)+'</span><span>·</span><span>'+esc(md(a.when))+'</span><span>·</span><span>'+esc(a.pname)+'</span></span></div>'
      + '<button class="btn sm" data-action="enter-agreement" data-pid="'+a.pid+'" data-id="'+a.id+'">去补</button>'
    + '</div>'
  ).join("") || '<div class="empty"><b>所有约定都有书面记录</b>这一点很关键，继续保持</div>';

  return stats
    + '<div class="bar"><span class="chips">'+chips+'</span><span class="spacer"></span>'
      + '<span class="dim" style="font-size:12px">按状态排序 · 点卡片进入项目</span></div>'
    + '<div class="pgrid">'+cards+'</div>'
    + '<div class="grid2" style="margin-top:16px">'
      + '<div class="card"><div class="card-h"><span class="t"><i></i>今日聚焦</span>'
        + '<span class="b '+(focus.length?"red":"green")+'">'+focus.length+'</span></div>'
        + '<div class="card-b" style="padding-top:4px">'+focusHtml+'</div></div>'
      + '<div class="card"><div class="card-h"><span class="t"><i></i>口头约定待补书面</span>'
        + '<span class="b '+(unwritten.length?"amber":"green")+'">'+unwritten.length+'</span></div>'
        + '<div class="card-b" style="padding-top:4px">'+unwHtml+'</div></div>'
    + '</div>'
    + '<div class="hint" style="margin-top:16px">个人版的判断标准很简单：<b>如果明天有人翻脸说“我从来没这么说过”，你能不能在十分钟内翻出一条带日期的记录和一份归档文件。</b>所以“补书面”和“归档”比“记得住”重要得多。</div>';
}

/* ================= 我的待办 ================= */
function viewMyTasks(){
  const tasks = allTasks().filter(t=>t.status!=="已完成");

  const groups = [
    {k:"已逾期",       test:t=>isOverdue(t)},
    {k:"卡在别人手里", test:t=>!isOverdue(t) && t.waitingOn},
    {k:"7 天内到期",   test:t=>!isOverdue(t) && !t.waitingOn && daysLeft(t)!==null && daysLeft(t)>=0 && daysLeft(t)<=7},
    {k:"之后到期",     test:t=>!isOverdue(t) && !t.waitingOn && daysLeft(t)!==null && daysLeft(t)>7},
    {k:"没有截止日",   test:t=>daysLeft(t)===null}
  ];

  let html = "";
  groups.forEach(g=>{
    const list = tasks.filter(g.test);
    if(!list.length) return;
    html += '<div class="card" style="margin-bottom:14px">'
      + '<div class="card-h"><span class="t"><i></i>'+g.k+'</span><span class="b gray">'+list.length+'</span></div>'
      + '<div class="card-b" style="padding-top:4px">'
      + list.map(t=>{
          let badge;
          if(isOverdue(t)) badge = '<span class="b red"><span class="pt"></span>逾期 '+overdueDays(t)+' 天</span>';
          else if(t.waitingOn) badge = '<span class="b amber"><span class="pt"></span>等 '+esc(t.waitingOn)+' '+waitDays(t)+' 天</span>';
          else if(daysLeft(t)!==null) badge = '<span class="b gray">'+daysLeft(t)+' 天后到期</span>';
          else badge = '<span class="b gray">无期限</span>';
          return '<div class="todo">'
            + '<div class="todo-b"><span class="todo-t">'+esc(t.title)+'</span>'
              + '<span class="todo-m">'+badge+'<span>'+esc(t.pname)+'</span><span>·</span><span>截止 '+md(t.due)+'</span></span></div>'
            + '<button class="btn sm" data-action="enter-task" data-pid="'+t.pid+'" data-id="'+t.id+'">处理</button>'
          + '</div>';
        }).join("")
      + '</div></div>';
  });

  return '<div class="bar"><span class="sub" style="font-size:12px">所有在管项目拉平，按紧急程度分组</span>'
      + '<span class="spacer"></span>'
      + '<button class="btn primary" data-action="task-new">＋ 新建任务</button></div>'
    + (html || '<div class="card"><div class="empty"><b>待办清空了</b>所有任务都已完成</div></div>')
    + '<div class="hint" style="margin-top:6px">「卡在别人手里」这一组是最该写清楚的地方：谁、从哪天开始等、等了几天。真到复盘时，这几行字比十句解释都有用。</div>';
}

/* ================= 归档库（跨项目） ================= */
function viewArchive(){
  const all = allFiles();
  const arc = all.filter(f=>f.archived);
  const projects = Array.from(new Set(arc.map(f=>f.pname)));
  const types = Array.from(new Set(arc.map(f=>f.type)));
  const q = (UI.arcQ||"").trim().toLowerCase();

  let list = arc.slice();
  if(UI.arcProj !== "全部") list = list.filter(f=>f.pname === UI.arcProj);
  if(UI.arcType !== "全部") list = list.filter(f=>f.type === UI.arcType);
  if(q) list = list.filter(f=>
    (f.name+" "+f.note+" "+f.pcode+" "+f.by).toLowerCase().indexOf(q) >= 0
  );
  list.sort((a,b)=> (b.archivedAt||"").localeCompare(a.archivedAt||""));

  const chips = (arr, key, v) => arr.map(x=>
    '<button class="chip '+(v===x?"on":"")+'" data-action="'+key+'" data-v="'+esc(x)+'">'+esc(x)+'</button>'
  ).join("");

  const rows = list.map(f=>
    '<tr>'
      + '<td><span style="font-weight:500">'+esc(f.name)+'</span>'
        + (f.note?'<div class="hint">'+esc(f.note)+'</div>':'')+'</td>'
      + '<td><span class="b blue">'+esc(f.ver)+'</span></td>'
      + '<td><span style="font-size:12px">'+esc(f.pname)+'</span><div class="tb-id">'+esc(f.pcode)+'</div></td>'
      + '<td><span class="b gray">'+esc(f.type)+'</span></td>'
      + '<td>'+avrow(f.by)+'</td>'
      + '<td><span class="tb-id">'+esc(f.date)+'</span></td>'
      + '<td><span class="tb-id">'+esc(f.archivedAt||"—")+'</span></td>'
      + '<td style="text-align:right;white-space:nowrap">'
        + '<button class="btn sm plain" data-action="unarchive-file" data-pid="'+f.pid+'" data-id="'+f.id+'">恢复</button>'
      + '</td>'
    + '</tr>'
  ).join("");

  const projChip = '<button class="chip '+(UI.arcProj==="全部"?"on":"")+'" data-action="arc-proj" data-v="全部">全部项目</button>'
    + chips(projects, "arc-proj", UI.arcProj);
  const typeChip = '<button class="chip '+(UI.arcType==="全部"?"on":"")+'" data-action="arc-type" data-v="全部">全部类型</button>'
    + chips(types, "arc-type", UI.arcType);

  return '<div class="arcbar"><span>归档区</span><b>'+arc.length+'</b><span>份文件 · 涉及</span><b>'+projects.length+'</b><span>个项目 ·</span>'
      + '<span>归档后仍可查看、恢复，不占在库视图</span></div>'
    + '<div class="bar">'
      + '<span class="search"><span>🔍</span><input id="arcQ" placeholder="搜索文件名 / 备注 / 编号" value="'+esc(UI.arcQ)+'"></span>'
      + '<span class="spacer"></span>'
      + '<button class="btn" data-action="export-archive">导出归档清单（CSV）</button>'
    + '</div>'
    + '<div class="bar" style="margin-bottom:8px"><span class="chips">'+projChip+'</span></div>'
    + '<div class="bar"><span class="chips">'+typeChip+'</span><span class="spacer"></span>'
      + '<span class="dim" style="font-size:11.5px">共 '+list.length+' 条</span></div>'
    + '<div class="tbwrap"><table><thead><tr>'
      + '<th>文件</th><th style="width:66px">版本</th><th style="width:180px">所属项目</th>'
      + '<th style="width:76px">类型</th><th style="width:110px">来源</th>'
      + '<th style="width:96px">文件日期</th><th style="width:96px">归档时间</th><th style="width:70px"></th>'
    + '</tr></thead><tbody>'+(rows || '<tr><td colspan="8"><div class="empty"><b>没有匹配的归档文件</b>在项目里点「文件归档」把定稿版本存进来</div></td></tr>')+'</tbody></table></div>'
    + '<div class="hint" style="margin-top:12px">建议归档时机：<b>文件定稿、发给对方、上线验收</b>。归档相当于给这一版钉个钉子——以后有人说“你当时给的不是这版”，直接把归档时间和版本号甩出去。</div>';
}

/* ================= 全部动态 ================= */
function viewAllLogs(){
  const kinds = ["全部","任务","约定","变更","决策","文件","归档","风险","沟通"];
  const chips = kinds.map(k=>'<button class="chip '+(UI.logFilter===k?"on":"")+'" data-action="log-filter" data-v="'+k+'">'+k+'</button>').join("");

  let all = [];
  S.projects.forEach(p=>{
    (p.logs||[]).forEach(l=>{
      if(UI.logFilter !== "全部" && l.k !== UI.logFilter) return;
      all.push({t:l.t, k:l.k, x:l.x, pid:p.id, pname:p.name, pcode:p.code});
    });
  });
  all.sort((a,b)=> b.t.localeCompare(a.t));

  let html = "";
  let lastDay = "";
  all.forEach(l=>{
    const d = l.t.slice(0,10);
    if(d !== lastDay){ lastDay = d; html += '<div class="day-h"><span>'+esc(d)+'</span></div>'; }
    html += '<div class="tli t-'+l.k+'" data-action="enter" data-pid="'+l.pid+'" style="cursor:pointer">'
      + '<div class="tl-h"><span class="tl-x">'+esc(l.x)+'</span>'
        + '<span class="b gray">'+esc(l.k)+'</span>'
        + '<span class="b blue">'+esc(l.pcode)+'</span></div>'
      + '<div class="tl-m"><span>'+esc(l.t.slice(11))+'</span><span>·</span><span>'+esc(l.pname)+'</span></div>'
    + '</div>';
  });

  return '<div class="bar"><span class="chips">'+chips+'</span><span class="spacer"></span>'
      + '<span class="dim" style="font-size:12px">'+all.length+' 条</span></div>'
    + '<div class="card"><div class="card-h"><span class="t"><i></i>全部项目操作时间线</span>'
      + '<span class="sub" style="font-size:11.5px">合并 '+S.projects.length+' 个项目 · 只追加不修改</span></div>'
      + '<div class="card-b">'+(html ? '<div class="tl">'+html+'</div>' : '<div class="empty">该类型下暂无记录</div>')+'</div></div>';
}

/* ================= 项目概览 ================= */
function viewOverview(){
  const p = cur();
  const openTasks = openTasksOf(p);
  const od = overdueOf(p);
  const wt = waitingOf(p);
  const uw = unwrittenOf(p);
  const highRisk = openTasks.filter(t=>t.pri==="high").length;

  const stats =
    '<div class="stats">'
      + '<div class="stat"><span class="k">整体进度</span><span class="v">'+p.progress+'<span class="u">%</span></span>'
        + '<span class="x">'+p.milestones.filter(m=>m.v>=100).length+' / '+p.milestones.length+' 个里程碑完成</span></div>'
      + '<div class="stat"><span class="k">我未完成的任务</span><span class="v">'+openTasks.length+'<span class="u">项</span></span>'
        + '<span class="x">高优先级 '+highRisk+' 项'+(od.length? ' · <em>逾期 '+od.length+' 项</em>':'')+'</span></div>'
      + '<div class="stat"><span class="k">卡在别人手里</span><span class="v">'+wt.length+'<span class="u">项</span></span>'
        + '<span class="x">'+(wt.length ? '最长已等 '+Math.max.apply(null, wt.map(waitDays))+' 天' : '没有等待中的事项')+'</span></div>'
      + '<div class="stat"><span class="k">文件 / 已归档</span><span class="v">'+liveFilesOf(p).length+'<span class="u">/ '+arcFilesOf(p).length+'</span></span>'
        + '<span class="x">'+(uw.length? '<em>'+uw.length+' 条约定仅口头</em>' : '约定均有书面记录')+'</span></div>'
    + '</div>';

  const ms = p.milestones.map(m=>{
    const cls = m.v>=100 ? "done" : "";
    return '<div class="ms">'
      + '<span class="ms-n '+cls+'">'+esc(m.name)+'</span>'
      + '<span class="ms-b"><span class="prog"><i style="width:'+m.v+'%"></i></span></span>'
      + '<span class="ms-p">'+m.v+'%</span>'
      + '<span class="ms-p" style="width:44px">'+esc(m.date)+'</span>'
      + '</div>';
  }).join("");

  const feed = p.logs.slice(0,8).map(l=>
    '<div class="fitem" data-action="tab" data-tab="timeline">'
      + '<span class="ftime">'+esc(l.t.slice(5,10))+'</span>'
      + '<span class="fbody">'
        + '<span class="ftext">'+esc(l.x)+'</span>'
        + '<span class="fmeta"><span>'+esc(l.t.slice(11))+'</span><span class="b gray">'+esc(l.k)+'</span></span>'
      + '</span>'
    + '</div>'
  ).join("") || '<div class="empty">暂无记录</div>';

  let todos = "";
  od.forEach(t=>{
    todos += '<div class="todo">'
      + '<div class="todo-b"><span class="todo-t">已逾期 '+overdueDays(t)+' 天 · '+esc(t.title)+'</span>'
        + '<span class="todo-m"><span class="b red">截止 '+md(t.due)+'</span>'+(t.waitingOn?'<span>等 '+esc(t.waitingOn)+'</span>':'')+'</span></div>'
      + '<button class="btn sm" data-action="task-open" data-id="'+t.id+'">处理</button>'
    + '</div>';
  });
  uw.forEach(a=>{
    todos += '<div class="todo">'
      + '<div class="todo-b"><span class="todo-t">约定仅口头 · '+esc(a.topic)+'</span>'
        + '<span class="todo-m"><span>'+esc(a.who)+'</span><span class="b amber">'+esc(a.channel)+'</span></span></div>'
      + '<button class="btn sm" data-action="agreement-fill" data-id="'+a.id+'">补书面</button>'
    + '</div>';
  });
  if(!todos) todos = '<div class="empty"><b>没有悬空事项</b>任务不逾期，约定都有书面</div>';

  const mech = [
    {n:"1", t:"一切留痕只追加", d:"每条记录带时间和上下文，写错只能补一条更正，历史链条不会被抹掉。"},
    {n:"2", t:"把对方的话原样记下来", d:"谁、什么时候、在什么场合、原话是什么、有没有书面——关键约定单独存一份。"},
    {n:"3", t:"区分「我在等」和「我在做」", d:"任务可标“等某某”，等待天数自动累计，责任不在你时一眼看得出。"},
    {n:"4", t:"定稿就归档", d:"文件归档后版本被钉住，以后有人说“给的不是这版”，翻归档记录即可。"}
  ].map(m=>'<div class="mech-i"><span class="mech-ic">'+m.n+'</span><span><span class="mech-t">'+m.t+'</span><span class="mech-d">'+m.d+'</span></span></div>').join("");

  return stats
    + '<div class="grid2">'
      + '<div style="display:flex;flex-direction:column;gap:14px">'
        + '<div class="card"><div class="card-h"><span class="t"><i></i>阶段进度</span><span class="sub" style="font-size:11.5px">截止 '+esc(p.due)+'</span></div>'
          + '<div class="card-b" style="padding-top:6px">'+ms+'</div></div>'
        + '<div class="card"><div class="card-h"><span class="t"><i></i>最近留痕</span>'
          + '<button class="btn sm plain" data-action="tab" data-tab="timeline">查看全部 →</button></div>'
          + '<div class="card-b" style="padding-top:4px"><div class="feed">'+feed+'</div></div></div>'
      + '</div>'
      + '<div style="display:flex;flex-direction:column;gap:14px">'
        + '<div class="card"><div class="card-h"><span class="t"><i></i>需要处理</span><span class="b red">'+(od.length+uw.length)+'</span></div>'
          + '<div class="card-b" style="padding-top:4px">'+todos+'</div></div>'
        + '<div class="card"><div class="card-h"><span class="t"><i></i>个人版怎么防甩锅</span></div>'
          + '<div class="card-b"><div class="mech">'+mech+'</div></div></div>'
      + '</div>'
    + '</div>';
}

/* ================= 任务 ================= */
const COLS = [
  {k:"待办", c:"gray"},
  {k:"进行中", c:"blue"},
  {k:"待验收", c:"amber"},
  {k:"已完成", c:"green"}
];
function taskCard(t){
  const priText = {high:"高", mid:"中", low:"低"}[t.pri] || "中";
  const od = isOverdue(t);
  let tag;
  if(od) tag = '<span class="b red">逾期 '+overdueDays(t)+' 天</span>';
  else if(t.waitingOn && t.status!=="已完成") tag = '<span class="b amber">等 '+esc(t.waitingOn)+' '+waitDays(t)+' 天</span>';
  else if(!t.confirmed) tag = '<span class="b gray">未确认</span>';
  else tag = '<span class="b green">推进中</span>';

  return '<div class="tc" data-action="task-open" data-id="'+t.id+'">'
    + '<div class="tc-top"><span class="pri '+t.pri+'"></span><span class="tc-t">'+esc(t.title)+'</span></div>'
    + '<div class="tc-m">'+tag+'</div>'
    + '<div class="tc-f"><span class="tb-id">'+esc(t.id)+'</span>'
      + '<span'+(od?' style="color:#b02a20;font-weight:500"':'')+'>截止 '+md(t.due)+' · '+priText+'</span></div>'
  + '</div>';
}
function viewTasks(){
  const p = cur();
  if(p.archived){
    return '<div class="card"><div class="empty"><b>项目已归档</b>归档项目为只读，恢复项目后可继续编辑</div></div>';
  }
  const cols = COLS.map(c=>{
    const list = p.tasks.filter(t=>t.status===c.k);
    const body = list.length ? list.map(taskCard).join("") : '<div class="kb-empty">暂无任务</div>';
    return '<div class="kb">'
      + '<div class="kb-h"><span class="n">'+c.k+'<span class="c">'+list.length+'</span></span>'
        + '<button class="ad" data-action="task-new" title="新建任务">＋</button></div>'
      + '<div class="kb-b">'+body+'</div>'
    + '</div>';
  }).join("");

  const openN = openTasksOf(p).length;
  const od = overdueOf(p).length;
  const wt = waitingOf(p).length;
  return '<div class="bar">'
      + '<span class="sub" style="font-size:12px">未完成 '+openN+' 项'+(od? '，<span style="color:#b02a20">逾期 '+od+' 项</span>':'')+(wt? '，等对方 '+wt+' 项':'')+'</span>'
      + '<span class="spacer"></span>'
      + '<button class="btn primary" data-action="task-new">＋ 新建任务</button>'
    + '</div>'
    + '<div class="kanban">'+cols+'</div>'
    + '<div class="hint" style="margin-top:14px">点卡片可改状态、标记「等谁」或追加说明。标记等待后，等待天数会自动累加。</div>';
}

/* ================= 关键约定 ================= */
function viewAgreements(){
  const p = cur();
  const list = p.agreements || [];
  if(!list.length){
    return '<div class="card"><div class="empty"><b>还没有记录任何约定</b>口头承诺最容易反悔，记一条只要 20 秒</div></div>';
  }
  const ok = list.filter(a=>a.written).length;
  const cards = list.map(a=>
    '<div class="acard '+(a.written?"ok":"no")+'">'
      + '<div class="ah"><span class="at">'+esc(a.topic)+'</span>'
        + '<span class="b '+(a.written?"green":"amber")+'"><span class="pt"></span>'+(a.written?"已书面":"仅口头")+'</span></div>'
      + '<div class="aquote">“'+esc(a.quote)+'”'
        + '<span class="who">—— '+esc(a.who)+' · '+esc(a.when)+' · '+esc(a.scene)+'</span></div>'
      + '<div class="af">'
        + '<span class="dim" style="font-size:11px">载体：'+esc(a.channel)+' · 我方动作：'+esc(a.action||"—")+'</span>'
        + '<span style="display:flex;gap:6px">'
          + (a.written? '<span class="dim" style="font-size:11px">已归档</span>'
                     : '<button class="btn sm" data-action="agreement-fill" data-id="'+a.id+'">标记已补书面</button>')
          + '<button class="btn sm plain" data-action="agreement-log" data-id="'+a.id+'">留痕</button>'
        + '</span>'
      + '</div>'
    + '</div>'
  ).join("");

  return '<div class="bar">'
      + '<span class="sub" style="font-size:12px">共 '+list.length+' 条 · 已书面 '+ok+' 条 · <span style="color:#a2660a">仅口头 '+(list.length-ok)+' 条</span></span>'
      + '<span class="spacer"></span>'
      + '<button class="btn primary" data-action="agreement-new">＋ 记一条约定</button>'
    + '</div>'
    + '<div class="agrid">'+cards+'</div>'
    + '<div class="hint" style="margin-top:14px">判断一条约定值不值得记：<b>如果对方将来否认，会不会让你返工或被追责。</b>会，就记；并尽量补一封“按刚才沟通，我理解是……”的邮件。</div>';
}

/* ================= 变更 ================= */
function viewChanges(){
  const p = cur();
  if(!p.changes.length){
    return '<div class="card"><div class="empty"><b>还没有变更记录</b>需求一变就留一条，比事后解释有用得多</div></div>';
  }
  const rows = p.changes.map(c=>{
    const weak = /口头|电话|群/.test(c.channel) || !c.evidence || /没有|无|未/.test(c.evidence);
    const st = weak ? '<span class="b amber"><span class="pt"></span>书面偏弱</span>' : '<span class="b green"><span class="pt"></span>有据可查</span>';
    return '<tr>'
      + '<td><span class="tb-id">'+esc(c.id)+'</span></td>'
      + '<td><span style="font-weight:500">'+esc(c.title)+'</span>'
        + '<div class="diff" style="margin-top:6px">'
          + '<span class="row"><b>前</b><span class="old">'+esc(c.before)+'</span></span>'
          + '<span class="row"><b>后</b><span class="new">'+esc(c.after)+'</span></span>'
        + '</div>'
        + '<div class="hint" style="margin-top:6px">理由：'+esc(c.reason)+'</div>'
        + '<div class="hint">影响：'+esc(c.impact)+'</div>'
      + '</td>'
      + '<td>'+avrow(c.by)+'<div class="hint">'+esc(c.channel)+'</div></td>'
      + '<td><span style="font-size:11.5px">'+esc(c.evidence||"—")+'</span></td>'
      + '<td>'+st+'<div class="tb-id" style="margin-top:4px">'+esc(md(c.date))+'</div></td>'
    + '</tr>';
  }).join("");

  return '<div class="bar">'
      + '<span class="sub" style="font-size:12px">谁提的、在哪提的、有没有书面，三样都要写清楚</span>'
      + '<span class="spacer"></span>'
      + '<button class="btn primary" data-action="change-new">＋ 登记变更</button>'
    + '</div>'
    + '<div class="tbwrap"><table><thead><tr>'
      + '<th style="width:78px">编号</th><th>变更内容</th><th style="width:130px">谁提出 / 场合</th>'
      + '<th style="width:180px">书面材料</th><th style="width:96px">可信度</th>'
    + '</tr></thead><tbody>'+rows+'</tbody></table></div>';
}

/* ================= 决策 ================= */
function viewDecisions(){
  const p = cur();
  if(!p.decisions.length){
    return '<div class="card"><div class="empty"><b>还没有决策档案</b>“当时口头说好了”是最容易被推翻的说法</div></div>';
  }
  const cards = p.decisions.map(d=>{
    const others = (d.attendees||[]).filter(n=>n!=="我");
    const who = others.map(n=>av(n,18)).join("");
    return '<div class="dcard">'
      + '<div class="dh"><span class="dt">'+esc(d.title)+'</span><span class="tb-id">'+esc(d.id)+'</span></div>'
      + '<div class="dq"><span class="lbl">争议点 </span>'+esc(d.question)+'</div>'
      + '<div class="dn"><span class="lbl">结论 </span>'+esc(d.answer)+'</div>'
      + '<div class="df">'
        + '<span style="display:flex;align-items:center;gap:8px"><span class="avstack">'+who+'</span>'
          + '<span class="dim" style="font-size:11px">在场 '+(others.length+1)+' 人</span></span>'
        + '<span class="dim" style="font-size:11px">'+esc(d.date)+'</span>'
      + '</div>'
      + '<div class="hint" style="margin-top:8px">依据：'+esc(d.evidence)+'</div>'
    + '</div>';
  }).join("");

  return '<div class="bar">'
      + '<span class="sub" style="font-size:12px">每次拍板都落一条：争议点、结论、在场人、依据文件</span>'
      + '<span class="spacer"></span>'
      + '<button class="btn primary" data-action="decision-new">＋ 记录决策</button>'
    + '</div>'
    + '<div class="grid2" style="grid-template-columns:1fr 1fr">'+cards+'</div>';
}

/* ================= 文件归档（项目内） ================= */
function storedFileKey(f){
  return (f && (f.storageKey || f.objectKey)) || "";
}

async function downloadStoredFile(id){
  const p = cur();
  const f = p && (p.files || []).find(x => x.id === id);
  const key = storedFileKey(f);
  if(!f || !key){ toast("这条文件记录没有对象存储内容"); return; }
  if(!SYNC.token){ toast("请先连接后端"); return; }
  toast("正在生成下载链接…");
  try{
    const res = await fetch(apiUrl("/api/v1/vaults/" + encodeURIComponent(SYNC.vaultId)
        + "/presign"), {
      method: "POST",
      headers: {"Content-Type": "application/json", "Authorization": "Bearer " + SYNC.token},
      body: JSON.stringify({operation: "GET", key: key, filename: f.name})
    });
    let data = null; try{ data = await res.json(); }catch(e){}
    if(!res.ok) throw new Error((data && data.message) || ("生成下载链接失败（" + res.status + "）"));
    if(!data || !data.url) throw new Error("下载链接为空");
    const a = document.createElement("a");
    a.href = data.url;
    a.download = f.name || "download";
    a.rel = "noopener";
    a.style.display = "none";
    document.body.appendChild(a);
    a.click();
    setTimeout(()=>a.remove(), 1000);
    toast("已开始下载");
  }catch(e){
    toast(e.message || "下载失败");
  }
}

function viewFiles(){
  const p = cur();
  const types = ["全部"].concat(Array.from(new Set(p.files.map(f=>f.type))));
  const chips = types.map(t=>'<button class="chip '+(UI.fileFilter===t?"on":"")+'" data-action="file-filter" data-v="'+esc(t)+'">'+esc(t)+'</button>').join("");

  const states = ["在库","已归档","全部"];
  const sChips = states.map(s=>'<button class="chip '+(UI.fileState===s?"on":"")+'" data-action="file-state" data-v="'+s+'">'+s+'</button>').join("");

  let list = p.files.slice();
  if(UI.fileFilter !== "全部") list = list.filter(f=>f.type === UI.fileFilter);
  if(UI.fileState === "在库") list = list.filter(f=>!f.archived);
  if(UI.fileState === "已归档") list = list.filter(f=>f.archived);

  const liveN = liveFilesOf(p).length;
  const arcN = arcFilesOf(p).length;

  const rows = list.map(f=>
    '<tr class="'+(f.archived?"arc":"")+'">'
      + '<td><span style="font-weight:500'+(f.archived?';color:#69707f':'')+'">'+esc(f.name)+'</span>'
        + (f.note?'<div class="hint">'+esc(f.note)+'</div>':'')
        + (f.path?'<div class="hint">存放：'+esc(f.path)+'</div>':'')+'</td>'
      + '<td><span class="b blue">'+esc(f.ver)+'</span></td>'
      + '<td><span class="b gray">'+esc(f.type)+'</span></td>'
      + '<td>'+avrow(f.by)+'</td>'
      + '<td><span class="tb-id">'+esc(md(f.date))+'</span></td>'
      + '<td>'+(f.archived
            ? '<span class="b green"><span class="pt"></span>已归档</span><div class="tb-id" style="margin-top:3px">'+esc(f.archivedAt)+'</div>'
            : '<span class="b gray">在库</span>')+'</td>'
      + '<td style="text-align:right;white-space:nowrap">'
        + (storedFileKey(f) ? '<button class="btn sm plain" data-action="file-download" data-id="'+f.id+'">下载</button>' : '')
        + (f.archived
            ? '<button class="btn sm plain" data-action="unarchive-file" data-pid="'+p.id+'" data-id="'+f.id+'">恢复</button>'
            : '<button class="btn sm" data-action="archive-file" data-pid="'+p.id+'" data-id="'+f.id+'">归档</button>')
        + '<button class="btn sm plain" data-action="file-log" data-id="'+f.id+'">留痕</button>'
      + '</td>'
    + '</tr>'
  ).join("");

  return '<div class="bar">'
      + '<span class="chips">'+sChips+'</span>'
      + '<span class="chips" style="margin-left:6px">'+chips+'</span>'
      + '<span class="spacer"></span>'
      + (p.archived? '' : '<button class="btn" data-action="file-upload">上传文件</button>'
          + '<button class="btn primary" data-action="file-new">＋ 登记文件</button>')
    + '</div>'
    + '<div class="arcbar"><span>在库</span><b>'+liveN+'</b><span>份 · 已归档</span><b>'+arcN+'</b><span>份 · 归档后仍在库中，可随时恢复</span>'
      + '<span class="spacer"></span>'
      + '<button class="btn sm plain" data-action="tab" data-tab="archive">没有这个项目？看跨项目归档库 →</button>'
    + '</div>'
    + '<div class="tbwrap files-table"><table><thead><tr>'
      + '<th>文件</th><th style="width:70px">版本</th><th style="width:76px">类型</th>'
      + '<th style="width:110px">来源</th><th style="width:96px">日期</th>'
      + '<th style="width:110px">状态</th><th style="width:190px"></th>'
    + '</tr></thead><tbody>'+(rows || '<tr><td colspan="7"><div class="empty">该条件下暂无文件</div></td></tr>')+'</tbody></table></div>'
    + '<div class="hint" style="margin-top:12px">归档 ≠ 删除：归档是把定稿版本“钉住”，在库视图里不占位置；需要时一键恢复。版本号只增不减，同一份文件更新时登记新版本，旧版本记录保留。</div>';
}

/* ================= 时间线 ================= */
function viewTimeline(){
  const p = cur();
  const kinds = ["全部","任务","约定","变更","决策","文件","归档","风险","沟通"];
  const chips = kinds.map(k=>'<button class="chip '+(UI.logFilter===k?"on":"")+'" data-action="log-filter" data-v="'+k+'">'+k+'</button>').join("");
  const list = p.logs.filter(l=>UI.logFilter==="全部" || l.k===UI.logFilter);

  let html = "";
  let lastDay = "";
  list.forEach(l=>{
    const day = l.t.slice(0,10);
    if(day !== lastDay){
      lastDay = day;
      html += '<div class="day-h"><span>'+esc(day)+'</span></div>';
    }
    html += '<div class="tli t-'+l.k+'">'
      + '<div class="tl-h"><span class="tl-x">'+esc(l.x)+'</span><span class="b gray">'+esc(l.k)+'</span></div>'
      + '<div class="tl-m"><span>'+esc(l.t.slice(11))+'</span></div>'
    + '</div>';
  });

  return '<div class="bar">'
      + '<span class="chips">'+chips+'</span><span class="spacer"></span>'
      + (p.archived? '' : '<button class="btn" data-action="note-new">＋ 快速留痕</button>')
    + '</div>'
    + '<div class="card"><div class="card-h"><span class="t"><i></i>全量操作时间线</span>'
      + '<span class="sub" style="font-size:11.5px">'+list.length+' 条 · 只追加不修改</span></div>'
      + '<div class="card-b">'+(html ? '<div class="tl">'+html+'</div>' : '<div class="empty">该类型下暂无记录</div>')+'</div></div>'
    + '<div class="hint" style="margin-top:12px">时间线是这个系统里唯一的事实来源：任务流转、约定登记、变更登记、文件上传与归档都会自动落到这里，不能单独删除或编辑。</div>';
}

/* ---------------- 主渲染 ---------------- */
function renderView(){
  let fn;
  if(isAll()){
    fn = {workbench: viewWorkbench, mytasks: viewMyTasks, archive: viewArchive, alllog: viewAllLogs}[UI.tab] || viewWorkbench;
  }else{
    fn = {
      overview: viewOverview, tasks: viewTasks, agreements: viewAgreements,
      changes: viewChanges, decisions: viewDecisions, files: viewFiles, timeline: viewTimeline
    }[UI.tab] || viewOverview;
  }
  document.getElementById("view").innerHTML = fn();
}
function renderAll(){
  if(!isAll() && !S.projects.find(p=>p.id===UI.pid)){
    UI.pid = "all"; UI.tab = "workbench";
  }
  renderSidebar();
  renderHead();
  renderTabs();
  renderView();
}

/* ---------------- 弹窗 ---------------- */
function openModal(opts){
  document.getElementById("modalRoot").innerHTML =
    '<div class="mask">'
      + '<div class="modal '+(opts.wide?"wide":"")+'" data-stop="1">'
        + '<div class="mh"><div><h3>'+opts.title+'</h3>'
          + (opts.sub?'<span class="ms-sub">'+opts.sub+'</span>':'')+'</div>'
          + '<button class="mx" data-action="modal-close">✕</button></div>'
        + '<div class="mb">'+opts.body+'</div>'
        + (opts.footer ? '<div class="mf">'+opts.footer+'</div>' : '')
      + '</div>'
    + '</div>';
  document.body.style.overflow = "hidden";
}
function closeModal(){
  document.getElementById("modalRoot").innerHTML = "";
  document.body.style.overflow = "";
}
function partyOptions(sel, placeholder){
  const p = cur();
  const list = (p.parties||[]).map(m=>'<option value="'+esc(m.name)+'"'+(m.name===sel?" selected":"")+'>'+esc(m.name)+'（'+esc(m.org)+'）</option>').join("");
  return '<option value=""'+(!sel?" selected":"")+'>'+(placeholder||"不指定")+'</option>' + list;
}
function projectOptions(sel){
  return activeProjects().map(p=>'<option value="'+p.id+'"'+(p.id===sel?" selected":"")+'>'+esc(p.name)+'</option>').join("");
}

/* --- 任务 --- */
function openTaskForm(){
  const projField = isAll()
    ? '<div class="field"><label>所属项目</label><select name="pid">'+projectOptions(activeProjects()[0].id)+'</select></div>'
    : '';
  openModal({
    title:"新建任务",
    sub:"先确认这是你要做的，还是你正在等别人",
    body:'<form data-form="task" id="fTask">'
      + projField
      + '<div class="field"><label>任务标题</label><input name="title" placeholder="例：支付回调幂等改造" required></div>'
      + '<div class="f2">'
        + '<div class="field"><label>截止日期</label><input name="due" value="'+today()+'"></div>'
        + '<div class="field"><label>优先级</label><select name="pri">'
          + '<option value="high">高</option><option value="mid" selected>中</option><option value="low">低</option>'
        + '</select></div>'
      + '</div>'
      + '<div class="field"><label>卡在谁那里（可选）</label><select name="waitingOn">'+partyOptions("", "我自己负责")+'</select>'
        + '<div class="hint">填了之后，等待天数会自动累计，用来证明“不是我在拖”。</div></div>'
      + '<div class="field"><label>任务说明（可选）</label><textarea name="note" placeholder="验收标准、依赖项、注意事项"></textarea></div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-task">创建并留痕</button>'
  });
}
function submitTask(){
  const f = document.getElementById("fTask");
  const pid = f.pid ? f.pid.value : UI.pid;
  const p = S.projects.find(x=>x.id===pid) || cur();
  const title = f.title.value.trim();
  if(!title){ toast("请填写任务标题"); return; }
  const wait = f.waitingOn ? f.waitingOn.value : "";
  const t = {
    id: "T-" + String(100 + p.tasks.length + 1),
    title: title, status:"待办", pri: f.pri.value,
    due: f.due.value || "待定",
    confirmed: !wait,
    waitingOn: wait, waitingSince: wait ? today() : "",
    note: f.note.value.trim(), thread: []
  };
  p.tasks.push(t);
  addLog(p, "任务", "创建任务 " + t.id + "「" + t.title + "」" + (wait ? "，标记为等待 " + wait : ""));
  closeModal();
  UI.pid = pid; UI.tab = "tasks";
  renderAll();
  toast(wait ? "已创建，正在等 " + wait : "任务已创建");
}
function openTaskDetail(id){
  const p = cur();
  const t = p.tasks.find(x=>x.id===id);
  if(!t) return;
  const priText = {high:"高", mid:"中", low:"低"}[t.pri] || "中";
  const thread = (t.thread||[]).length
    ? (t.thread||[]).map(x=>'<div class="th-i"><span class="th-b"><span class="th-t">'+esc(x.x)+'</span><span class="th-m">'+esc(x.t)+'</span></span></div>').join("")
    : '<div class="hint">暂无追加说明</div>';

  const nextMap = {"待办":"进行中","进行中":"待验收","待验收":"已完成"};
  const next = nextMap[t.status];
  const actions = next
    ? '<button class="btn primary" data-action="do-advance" data-id="'+t.id+'">推进到「'+next+'」</button>'
    : '<span class="b green">已闭环</span>';

  openModal({
    title: t.title,
    sub: t.id + " · " + t.status + (isOverdue(t) ? " · 已逾期 " + overdueDays(t) + " 天" : ""),
    body:'<div class="kv">'
        + '<span class="k">状态</span><span>'+esc(t.status)+'</span>'
        + '<span class="k">截止日期</span><span'+(isOverdue(t)?' style="color:#b02a20"':'')+'>'+esc(t.due||"—")+(isOverdue(t)?'（已逾期 '+overdueDays(t)+' 天）':'')+'</span>'
        + '<span class="k">优先级</span><span>'+priText+'</span>'
        + '<span class="k">等谁</span><span>'+(t.waitingOn? '<span class="b amber">'+esc(t.waitingOn)+' · 已等 '+waitDays(t)+' 天</span>' : '<span class="dim">我自己负责</span>')+'</span>'
        + (t.note?'<span class="k">说明</span><span>'+esc(t.note)+'</span>':'')
      + '</div>'
      + '<div class="sep"></div>'
      + '<div style="font-size:12.5px;font-weight:600;margin-bottom:8px">过程记录</div>'
      + '<div class="thread">'+thread+'</div>'
      + '<div class="sep"></div>'
      + '<form data-form="task-note" id="fTaskNote">'
        + '<div class="field" style="margin-bottom:8px"><label>追加说明（不可修改已有记录）</label>'
        + '<textarea name="text" placeholder="例：已完成 60%，卡在历史标签映射，预计延后 1 天"></textarea></div>'
      + '</form>'
      + '<div class="field" style="margin-bottom:0"><label>调整等待对象</label><select id="fWait">'+partyOptions(t.waitingOn, "我自己负责")+'</select></div>',
    footer:'<button class="btn" data-action="modal-close">关闭</button>'
      + '<button class="btn" data-action="save-wait" data-id="'+t.id+'">保存等待对象</button>'
      + '<button class="btn" data-action="submit-tasknote" data-id="'+t.id+'">追加说明</button>'
      + actions
  });
}
function doAdvance(id){
  const p = cur();
  const t = p.tasks.find(x=>x.id===id);
  if(!t) return;
  const nextMap = {"待办":"进行中","进行中":"待验收","待验收":"已完成"};
  const to = nextMap[t.status];
  if(!to) return;
  const from = t.status;
  t.status = to;
  if(to === "已完成"){ t.waitingOn = ""; t.waitingSince = ""; }
  addLog(p, "任务", "任务 " + t.id + "「" + t.title + "」状态 " + from + " → " + to);
  closeModal(); renderAll();
  toast("已推进到「" + to + "」");
}
function saveWait(id){
  const p = cur();
  const t = p.tasks.find(x=>x.id===id);
  const sel = document.getElementById("fWait");
  if(!t || !sel) return;
  const v = sel.value;
  if(v === t.waitingOn){ closeModal(); return; }
  t.waitingOn = v;
  t.waitingSince = v ? today() : "";
  addLog(p, "任务", v ? ("任务 " + t.id + " 标记为等待 " + v) : ("任务 " + t.id + " 取消等待，回到我这边"));
  closeModal(); renderAll();
  toast(v ? "已标记为等待 " + v : "已取消等待");
}
function submitTaskNote(id){
  const p = cur();
  const t = p.tasks.find(x=>x.id===id);
  const f = document.getElementById("fTaskNote");
  const text = f.text.value.trim();
  if(!t || !text){ toast("请填写说明内容"); return; }
  t.thread = t.thread || [];
  t.thread.push({t: nowStr(), a:"我", x: text});
  addLog(p, "任务", "对任务 " + t.id + " 追加说明：" + text);
  closeModal(); renderAll();
  toast("已追加并留痕");
}

/* --- 约定 --- */
function requireProject(){
  if(activeProjects().length) return true;
  toast("先新建一个项目");
  openProjectForm();
  return false;
}

function openAgreementForm(){
  if(!requireProject()) return;
  const projField = isAll()
    ? '<div class="field"><label>所属项目</label><select name="pid">'+projectOptions(activeProjects()[0].id)+'</select></div>'
    : '';
  openModal({
    title:"记一条约定",
    sub:"对方说了什么、什么时候说的、有没有书面",
    wide:true,
    body:'<form data-form="agreement" id="fAgr">'
      + projField
      + '<div class="field"><label>约定事项（一句话）</label><input name="topic" placeholder="例：上线日期 12-30 不变，不因标签改造延期" required></div>'
      + '<div class="f2">'
        + '<div class="field"><label>谁说的</label><select name="who">'+partyOptions("", "请选择相关方")+'</select></div>'
        + '<div class="field"><label>日期</label><input name="when" value="'+today()+'"></div>'
      + '</div>'
      + '<div class="field"><label>场合</label><input name="scene" placeholder="例：部门周会 / 需求评审会 / 电话"></div>'
      + '<div class="field"><label>原话（尽量照抄，别改写）</label><textarea name="quote" placeholder="例：年底必须上线，标签那块做不完就先砍，日期不动。"></textarea></div>'
      + '<div class="f2">'
        + '<div class="field"><label>载体</label><select name="channel">'
          + '<option>口头</option><option>会议纪要</option><option>群聊</option><option>邮件</option><option>电话</option><option>文档批注</option>'
        + '</select></div>'
        + '<div class="field"><label>是否有书面</label><select name="written">'
          + '<option value="0" selected>仅口头，待补</option><option value="1">已有书面记录</option>'
        + '</select></div>'
      + '</div>'
      + '<div class="field"><label>我方已做的动作</label><input name="action" placeholder="例：已发邮件复述，未获回复"></div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-agreement">保存约定</button>'
  });
}
function submitAgreement(){
  const f = document.getElementById("fAgr");
  const pid = f.pid ? f.pid.value : UI.pid;
  const p = S.projects.find(x=>x.id===pid) || cur();
  const topic = f.topic.value.trim();
  if(!topic){ toast("请填写约定事项"); return; }
  const a = {
    id: "A-" + String(10 + (p.agreements||[]).length + 1),
    topic: topic,
    who: f.who.value || "未指定",
    when: f.when.value || today(),
    scene: f.scene.value.trim() || "未注明场合",
    quote: f.quote.value.trim() || "（未记录原话）",
    written: f.written.value === "1",
    channel: f.channel.value,
    action: f.action.value.trim()
  };
  p.agreements = p.agreements || [];
  p.agreements.unshift(a);
  addLog(p, "约定", "记录约定 " + a.id + "：" + a.topic + "（" + a.who + "，" + (a.written?"已书面":"仅口头") + "）");
  closeModal(); UI.pid = pid; UI.tab = "agreements"; renderAll();
  toast(a.written ? "约定已归档" : "约定已记录，记得补书面");
}
function agreeFill(id){
  const p = cur();
  const a = (p.agreements||[]).find(x=>x.id===id);
  if(!a) return;
  a.written = true;
  a.channel = "已补书面（邮件）";
  addLog(p, "约定", a.id + " 已补充书面记录：「" + a.topic + "」");
  renderAll();
  toast("已标记为有书面记录");
}
function agreeLog(id){
  const p = cur();
  const a = (p.agreements||[]).find(x=>x.id===id);
  if(!a) return;
  const related = p.logs.filter(l=>l.x.indexOf(a.topic) >= 0 || l.x.indexOf(a.id) >= 0);
  const rows = related.length
    ? related.map(l=>'<div class="th-i"><span class="th-b"><span class="th-t">'+esc(l.x)+'</span><span class="th-m">'+esc(l.t)+'</span></span></div>').join("")
    : '<div class="hint">暂无其他关联记录</div>';
  openModal({
    title: a.topic,
    sub: a.id + " · " + a.who + " · " + a.when,
    body:'<div class="aquote">“'+esc(a.quote)+'”<span class="who">—— '+esc(a.who)+' · '+esc(a.when)+' · '+esc(a.scene)+'</span></div>'
      + '<div class="kv" style="margin-top:14px">'
        + '<span class="k">书面状态</span><span>'+(a.written?'<span class="b green">已书面</span>':'<span class="b amber">仅口头</span>')+'</span>'
        + '<span class="k">载体</span><span>'+esc(a.channel)+'</span>'
        + '<span class="k">我方动作</span><span>'+esc(a.action||"—")+'</span>'
      + '</div><div class="sep"></div>'
      + '<div style="font-size:12.5px;font-weight:600;margin-bottom:8px">相关留痕</div>'
      + '<div class="thread">'+rows+'</div>',
    footer:'<button class="btn" data-action="modal-close">关闭</button>'
      + (a.written ? '' : '<button class="btn primary" data-action="agreement-fill" data-id="'+a.id+'">标记已补书面</button>')
  });
}

/* --- 变更 --- */
function openChangeForm(){
  openModal({
    title:"登记变更",
    sub:"写清前后差异，以及这次变更是谁、在哪、怎么提的",
    wide:true,
    body:'<form data-form="change" id="fChange">'
      + '<div class="field"><label>变更标题</label><input name="title" placeholder="例：灰度范围由 5% 扩至 20%" required></div>'
      + '<div class="f2">'
        + '<div class="field"><label>变更前</label><input name="before" placeholder="原方案 / 原数值"></div>'
        + '<div class="field"><label>变更后</label><input name="after" placeholder="新方案 / 新数值"></div>'
      + '</div>'
      + '<div class="f2">'
        + '<div class="field"><label>谁提出的</label><select name="by">'+partyOptions("", "我自己决定")+'</select></div>'
        + '<div class="field"><label>在哪提的</label><input name="channel" placeholder="例：周会 / 甲方电话 / 邮件"></div>'
      + '</div>'
      + '<div class="field"><label>书面材料情况</label><input name="evidence" placeholder="例：无邮件，仅口头；或“邮件已存档”"></div>'
      + '<div class="field"><label>变更理由</label><textarea name="reason" placeholder="为什么要改？触发因素是什么？"></textarea></div>'
      + '<div class="field"><label>影响范围</label><textarea name="impact" placeholder="涉及哪些模块 / 需要谁回归"></textarea></div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-change">保存变更</button>'
  });
}
function submitChange(){
  const f = document.getElementById("fChange");
  const p = cur();
  const title = f.title.value.trim();
  if(!title){ toast("请填写变更标题"); return; }
  const c = {
    id: "CR-" + String(10 + p.changes.length + 1),
    title: title,
    before: f.before.value.trim() || "—",
    after: f.after.value.trim() || "—",
    by: f.by.value || "我",
    channel: f.channel.value.trim() || "未注明",
    date: today(),
    evidence: f.evidence.value.trim() || "未记录",
    reason: f.reason.value.trim() || "—",
    impact: f.impact.value.trim() || "—"
  };
  p.changes.unshift(c);
  addLog(p, "变更", "登记 " + c.id + "「" + c.title + "」，来源：" + c.channel);
  closeModal(); UI.tab = "changes"; renderAll();
  toast("变更已登记");
}

/* --- 决策 --- */
function openDecisionForm(){
  const p = cur();
  const checks = (p.parties||[]).map(m=>'<label><input type="checkbox" name="who" value="'+esc(m.name)+'">'+esc(m.name)+'</label>').join("");
  openModal({
    title:"记录决策",
    sub:"把“当时说好的”变成可查的档案",
    wide:true,
    body:'<form data-form="decision" id="fDecision">'
      + '<div class="field"><label>决策事项</label><input name="title" placeholder="例：灰度期间是否关闭旧库写入" required></div>'
      + '<div class="field"><label>争议点 / 背景</label><textarea name="question" placeholder="当时在纠结什么？"></textarea></div>'
      + '<div class="field"><label>结论</label><textarea name="answer" placeholder="最终定了什么？边界条件是什么？"></textarea></div>'
      + '<div class="field"><label>在场的人（除我之外）</label><div class="checks">'+checks+'</div></div>'
      + '<div class="field"><label>依据（文档 / 数据 / 会议纪要）</label><input name="evidence" placeholder="例：《容量评估报告 v2》第 3 章"></div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-decision">保存决策</button>'
  });
}
function submitDecision(){
  const f = document.getElementById("fDecision");
  const p = cur();
  const title = f.title.value.trim();
  if(!title){ toast("请填写决策事项"); return; }
  const who = ["我"].concat(Array.from(f.querySelectorAll('input[name="who"]:checked')).map(i=>i.value));
  const d = {
    id: "D-" + String(20 + p.decisions.length + 1),
    title: title, date: today(), owner:"我", attendees: who,
    question: f.question.value.trim() || "—",
    answer: f.answer.value.trim() || "—",
    evidence: f.evidence.value.trim() || "—"
  };
  p.decisions.unshift(d);
  addLog(p, "决策", "记录决策 " + d.id + "：「" + d.title + "」");
  closeModal(); UI.tab = "decisions"; renderAll();
  toast("决策已归档");
}

/* --- 文件 --- */
function openFileForm(){
  const p = cur();
  openModal({
    title:"登记文件 / 资源",
    sub:"我提交的和别人给我的，都记在这里",
    body:'<form data-form="file" id="fFile">'
      + '<div class="field"><label>文件名称</label><input name="name" placeholder="例：数据库迁移脚本" required></div>'
      + '<div class="f2">'
        + '<div class="field"><label>版本号</label><input name="ver" value="v1"></div>'
        + '<div class="field"><label>类型</label><select name="type">'
          + '<option>文档</option><option>脚本</option><option>方案</option><option>契约</option><option>设计稿</option><option>其他</option>'
        + '</select></div>'
      + '</div>'
      + '<div class="field"><label>来源</label><select name="by">'
        + '<option value="我" selected>我提交的</option>'
        + (p.parties||[]).map(m=>'<option value="'+esc(m.name)+'">'+esc(m.name)+' 给我的</option>').join("")
      + '</select></div>'
      + '<div class="field"><label>存放位置</label><input name="path" placeholder="例：项目云盘 /db/migrate"></div>'
      + '<div class="field"><label>备注</label><input name="note" placeholder="例：含回滚脚本"></div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-file">登记</button>'
  });
}
function submitFile(){
  const f = document.getElementById("fFile");
  const p = cur();
  const name = f.name.value.trim();
  if(!name){ toast("请填写文件名称"); return; }
  const file = {
    id: "F-" + String(40 + p.files.length + 1),
    name: name,
    ver: f.ver.value.trim() || "v1",
    type: f.type.value,
    by: f.by.value || "我",
    date: today(),
    size: "—",
    note: f.note.value.trim(),
    path: f.path.value.trim(),
    archived: false, archivedAt: ""
  };
  p.files.unshift(file);
  addLog(p, "文件", (file.by==="我" ? "登记《" : "收到 " + file.by + " 的《") + file.name + " " + file.ver + "》" + (file.note ? "，" + file.note : ""));
  closeModal(); UI.tab = "files"; renderAll();
  toast("文件已登记");
}
/* --- 后端上传 --- */
const PAIR_STORAGE_KEY = "worktrail.pairing.v1";
const API_BASE = ((import.meta.env && import.meta.env.VITE_API_BASE) || "").replace(/\/+$/, "");
const apiUrl = path => API_BASE + path;

/* ---------------- 后端同步：任务 / 约定 / 项目文档 ---------------- */
const SYNC = {
  vaultId: "vault-main",
  token: null,
  versions: {},
  ready: false,
  applying: false,
  timer: null,
  state: "local"
};
try{
  const rec = JSON.parse(localStorage.getItem(PAIR_STORAGE_KEY) || "null");
  if(rec && rec.vaultId) SYNC.vaultId = rec.vaultId;
}catch(e){}

function syncLabel(){
  if(SYNC.state === "connected") return "后端已连接";
  if(SYNC.state === "syncing") return "正在同步…";
  if(SYNC.state === "error") return "后端同步失败";
  return "本机模式";
}
function syncClass(){
  if(SYNC.state === "connected") return "on";
  if(SYNC.state === "syncing") return "syncing";
  if(SYNC.state === "error") return "err";
  return "off";
}
function setSyncState(state){
  SYNC.state = state;
  const el = document.getElementById("syncNote");
  if(el){
    el.className = "sync-note " + syncClass();
    el.innerHTML = '<span class="sync-dot"></span><span>'+esc(syncLabel())+'</span>';
  }
  const btn = document.getElementById("syncBtn");
  if(btn) btn.textContent = SYNC.token ? "重新连接后端" : "连接后端";
}

function scheduleSync(){
  if(!SYNC.ready || !SYNC.token || SYNC.applying) return;
  clearTimeout(SYNC.timer);
  SYNC.timer = setTimeout(()=>{
    const p = cur();
    if(!p || !p.id) return;
    pushProject(p).catch(()=>setSyncState("error"));
  }, 500);
}

async function pullProject(p){
  const res = await fetch(apiUrl("/api/v1/vaults/" + encodeURIComponent(SYNC.vaultId)
      + "/projects/" + encodeURIComponent(p.id)), {
    headers: {"Authorization": "Bearer " + SYNC.token}
  });
  if(res.status === 404) return false;
  if(!res.ok){
    let data = null; try{ data = await res.json(); }catch(e){}
    throw new Error((data && data.message) || ("读取项目失败（" + res.status + "）"));
  }
  const data = await res.json();
  if(!data || !data.project) throw new Error("项目数据为空");
  SYNC.applying = true;
  try{
    for(const k of Object.keys(p)) delete p[k];
    Object.assign(p, data.project);
    if(!p.id) p.id = data.projectId;
    // 服务端快照可能来自旧版本/手工写入，补齐数组字段，避免上传登记时 undefined。
    ["parties","milestones","tasks","changes","decisions","agreements","files","logs"].forEach(k=>{
      if(!Array.isArray(p[k])) p[k] = [];
    });
  }finally{
    SYNC.applying = false;
  }
  SYNC.versions[p.id] = data.version;
  return true;
}

async function pushProject(p, baseVersion){
  if(!SYNC.token || !p || !p.id) return false;
  const body = {
    baseVersion: baseVersion !== undefined ? baseVersion : (SYNC.versions[p.id] || null),
    project: p
  };
  const res = await fetch(apiUrl("/api/v1/vaults/" + encodeURIComponent(SYNC.vaultId)
      + "/projects/" + encodeURIComponent(p.id)), {
    method: "PUT",
    headers: {"Content-Type": "application/json", "Authorization": "Bearer " + SYNC.token},
    body: JSON.stringify(body)
  });
  if(res.status === 409){
    // 其他设备先写了；以服务端为准，避免静默覆盖。
    try{
      await pullProject(p);
      renderAll();
      toast("后端有更新，已重新加载");
    }catch(e){ setSyncState("error"); }
    return false;
  }
  let data = null; try{ data = await res.json(); }catch(e){}
  if(!res.ok) throw new Error((data && data.message) || ("保存项目失败（" + res.status + "）"));
  SYNC.versions[p.id] = data.version;
  return true;
}

async function fetchProjectVersion(p){
  if(!SYNC.token || !p || !p.id) return "";
  const res = await fetch(apiUrl("/api/v1/vaults/" + encodeURIComponent(SYNC.vaultId)
      + "/projects/" + encodeURIComponent(p.id)), {
    headers: {"Authorization": "Bearer " + SYNC.token}
  });
  if(res.status === 404) return "";
  if(!res.ok) throw new Error("读取项目版本失败（" + res.status + "）");
  const data = await res.json();
  return data.version || "";
}

// 重置 / 从备份恢复时，用本地数据覆盖服务端：
// 先取服务端当前 version 作为 baseVersion，再逐个项目推送，避免 409 把本地覆盖回去。
async function pushAllLocalToServer(){
  if(!SYNC.token || !S.projects.length) return;
  setSyncState("syncing");
  SYNC.applying = true;
  try{
    for(const p of S.projects){
      try{
        const base = await fetchProjectVersion(p);
        await pushProject(p, base);
      }catch(e){ /* 单个项目失败不阻塞其他项目 */ }
    }
    SYNC.ready = true;
    setSyncState("connected");
  }finally{
    SYNC.applying = false;
  }
  renderAll();
}

async function listServerProjects(vaultId, token){
  const res = await fetch(apiUrl("/api/v1/vaults/" + encodeURIComponent(vaultId)
      + "/projects"), {
    headers: {"Authorization": "Bearer " + token}
  });
  if(!res.ok){
    let data = null; try{ data = await res.json(); }catch(e){}
    throw new Error((data && data.message) || ("读取项目列表失败（" + res.status + "）"));
  }
  const data = await res.json();
  return Array.isArray(data) ? data : [];
}

async function startSync(vaultId, token){
  SYNC.vaultId = vaultId;
  SYNC.token = token;
  SYNC.versions = {};
  SYNC.ready = false;
  setSyncState("syncing");
  let failed = 0;
  let imported = 0;
  // 新设备/清空缓存后，本地没有任何项目 ID；先从服务端发现项目并导入。
  try{
    const remote = await listServerProjects(vaultId, token);
    const ids = new Set(S.projects.map(p=>p.id));
    for(const item of remote){
      if(!item || !item.projectId || !item.project || ids.has(item.projectId)) continue;
      const project = item.project;
      if(!project.id) project.id = item.projectId;
      ["parties","milestones","tasks","changes","decisions","agreements","files","logs"].forEach(k=>{
        if(!Array.isArray(project[k])) project[k] = [];
      });
      S.projects.push(project);
      ids.add(item.projectId);
      imported++;
    }
    if(imported) save();
  }catch(e){
    // 旧后端没有项目列表接口时，保持原来的“只同步本机已有项目”行为。
  }
  for(const p of S.projects){
    try{
      const existed = await pullProject(p);
      if(!existed) await pushProject(p, "");
    }catch(e){
      failed++;
    }
  }
  SYNC.ready = true;
  setSyncState(failed ? "error" : "connected");
  renderAll();
  if(imported) toast("已从后端载入 " + imported + " 个项目");
}

async function initSync(){
  let saved = savedPairing(SYNC.vaultId);
  if(saved){
    SYNC.token = saved.token;
  }else if((location.hostname === "localhost" || location.hostname === "127.0.0.1")
      && import.meta.env && import.meta.env.DEV){
    // 本地演示：自动用开发配对码连接；生产构建不会走这里。
    try{
      SYNC.token = await ensurePairing(SYNC.vaultId, "浏览器", "dev-pairing-code");
    }catch(e){
      setSyncState("local");
      return;
    }
  }else{
    setSyncState("local");
    return;
  }
  await startSync(SYNC.vaultId, SYNC.token);
}

function openSyncForm(){
  const rec = (()=>{ try{ return JSON.parse(localStorage.getItem(PAIR_STORAGE_KEY) || "null"); }catch(e){ return null; } })();
  const vaultId = (rec && rec.vaultId) || SYNC.vaultId || "vault-main";
  openModal({
    title:"连接后端工作区",
    sub:"连接后，任务、约定和项目留痕会写入对象存储，并在多设备间同步",
    body:'<form data-form="sync" id="fSync">'
      + '<div class="field"><label>工作区 ID</label><input name="vaultId" value="'+esc(vaultId)+'" required></div>'
      + '<div class="field"><label>设备名称</label><input name="deviceName" value="浏览器" required></div>'
      + '<div class="field"><label>配对码</label><input name="pairingCode" type="password" placeholder="由管理员提供；演示环境为 dev-pairing-code" required></div>'
      + '<div class="hint">token 只保存在本机浏览器；过期后重新配对即可。</div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-sync">连接并同步</button>'
  });
}

async function submitSyncConnect(){
  const f = document.getElementById("fSync");
  const vaultId = f.vaultId.value.trim();
  const deviceName = f.deviceName.value.trim() || "浏览器";
  const code = f.pairingCode.value.trim();
  if(!/^[a-z0-9][a-z0-9-]{2,63}$/.test(vaultId)){ toast("工作区 ID 格式不正确"); return; }
  if(!code){ toast("请填写配对码"); return; }
  try{
    const token = await ensurePairing(vaultId, deviceName, code, true);
    closeModal();
    await startSync(vaultId, token);
    toast("已连接后端，任务和约定开始同步");
  }catch(e){
    toast(e.message || "连接失败");
  }
}

function fmtBytes(n){
  if(n < 1024) return n + " B";
  if(n < 1024*1024) return (n/1024).toFixed(1) + " KB";
  return (n/1024/1024).toFixed(1) + " MB";
}

async function sha256Hex(blob){
  const buf = await blob.arrayBuffer();
  // crypto.subtle 只在 HTTPS / localhost 等安全上下文可用；
  // 局域网 IP 通过 http 访问时是 undefined，直接调用会报
  // "Cannot read properties of undefined (reading 'digest')"。
  if(window.crypto && window.crypto.subtle && window.crypto.subtle.digest){
    const digest = await window.crypto.subtle.digest("SHA-256", buf);
    return Array.from(new Uint8Array(digest)).map(b=>b.toString(16).padStart(2,"0")).join("");
  }
  return sha256Fallback(new Uint8Array(buf));
}

function sha256Fallback(bytes){
  const K = [
    0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
    0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
    0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
    0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
    0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
    0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
    0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
    0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
  ];
  const rotr = (x,n) => (x >>> n) | (x << (32-n));
  const H = [0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19];
  const len = bytes.length;
  const total = ((len + 9 + 63) >> 6) << 6;
  const buf = new Uint8Array(total);
  buf.set(bytes);
  buf[len] = 0x80;
  const view = new DataView(buf.buffer);
  const bits = len * 8;
  view.setUint32(total - 8, Math.floor(bits / 0x100000000));
  view.setUint32(total - 4, bits >>> 0);
  const w = new Uint32Array(64);
  for(let off=0; off<total; off+=64){
    for(let t=0;t<16;t++) w[t] = view.getUint32(off + t*4);
    for(let t=16;t<64;t++){
      const s0 = rotr(w[t-15],7) ^ rotr(w[t-15],18) ^ (w[t-15] >>> 3);
      const s1 = rotr(w[t-2],17) ^ rotr(w[t-2],19) ^ (w[t-2] >>> 10);
      w[t] = (w[t-16] + s0 + w[t-7] + s1) >>> 0;
    }
    let a=H[0],b=H[1],c=H[2],d=H[3],e=H[4],f=H[5],g=H[6],h=H[7];
    for(let t=0;t<64;t++){
      const S1 = rotr(e,6) ^ rotr(e,11) ^ rotr(e,25);
      const ch = (e & f) ^ (~e & g);
      const t1 = (h + S1 + ch + K[t] + w[t]) >>> 0;
      const S0 = rotr(a,2) ^ rotr(a,13) ^ rotr(a,22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (S0 + maj) >>> 0;
      h=g; g=f; f=e; e=(d + t1) >>> 0; d=c; c=b; b=a; a=(t1 + t2) >>> 0;
    }
    H[0]=(H[0]+a)>>>0; H[1]=(H[1]+b)>>>0; H[2]=(H[2]+c)>>>0; H[3]=(H[3]+d)>>>0;
    H[4]=(H[4]+e)>>>0; H[5]=(H[5]+f)>>>0; H[6]=(H[6]+g)>>>0; H[7]=(H[7]+h)>>>0;
  }
  return H.map(x=>x.toString(16).padStart(8,"0")).join("");
}

function savedPairing(vaultId){
  try{
    const p = JSON.parse(localStorage.getItem(PAIR_STORAGE_KEY) || "null");
    if(p && p.vaultId === vaultId && p.token && Date.parse(p.expiresAt) > Date.now() + 60*1000){
      return p;
    }
  }catch(e){}
  return null;
}

async function ensurePairing(vaultId, deviceName, pairingCode, force){
  if(!force){
    const saved = savedPairing(vaultId);
    if(saved) return saved.token;
  }

  const res = await fetch(apiUrl("/api/v1/pair"), {
    method:"POST",
    headers:{"Content-Type":"application/json"},
    body: JSON.stringify({vaultId, deviceName, pairingCode})
  });
  let data = null;
  try{ data = await res.json(); }catch(e){}
  if(!res.ok){
    throw new Error((data && data.message) || ("配对失败（" + res.status + "）"));
  }
  localStorage.setItem(PAIR_STORAGE_KEY, JSON.stringify({
    vaultId, deviceId:data.deviceId, token:data.token, expiresAt:data.expiresAt
  }));
  return data.token;
}

const UPLOAD_CONTENT_TYPES = new Set([
  "application/octet-stream", "application/pdf", "application/zip",
  "image/png", "image/jpeg", "image/webp", "image/gif",
  "text/plain", "text/csv", "text/markdown", "text/x-markdown",
  "text/xml", "text/yaml", "text/x-yaml", "text/log",
  "application/json", "application/xml", "application/yaml", "application/x-yaml",
  "application/rtf", "application/vnd.rar", "application/x-7z-compressed",
  "application/gzip", "application/x-tar", "application/x-gzip",
  "application/msword",
  "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
  "application/vnd.ms-excel",
  "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  "application/vnd.ms-powerpoint",
  "application/vnd.openxmlformats-officedocument.presentationml.presentation"
]);

const EXTENSION_CONTENT_TYPES = {
  md: "text/markdown", markdown: "text/markdown",
  json: "application/json", xml: "application/xml",
  yaml: "application/yaml", yml: "application/yaml",
  log: "text/log", csv: "text/csv", txt: "text/plain",
  pdf: "application/pdf", zip: "application/zip",
  png: "image/png", jpg: "image/jpeg", jpeg: "image/jpeg", webp: "image/webp", gif: "image/gif",
  doc: "application/msword", docx: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
  xls: "application/vnd.ms-excel", xlsx: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  ppt: "application/vnd.ms-powerpoint", pptx: "application/vnd.openxmlformats-officedocument.presentationml.presentation",
  rtf: "application/rtf", rar: "application/vnd.rar", "7z": "application/x-7z-compressed",
  gz: "application/gzip", tar: "application/x-tar"
};

function uploadContentType(file){
  const declared = String(file.type || "").toLowerCase();
  if (UPLOAD_CONTENT_TYPES.has(declared)) return declared;
  const ext = String(file.name || "").split(".").pop().toLowerCase();
  return EXTENSION_CONTENT_TYPES[ext] || "application/octet-stream";
}

function uploadObject({vaultId, token, file, key, contentType, onProgress}){
  return new Promise((resolve, reject)=>{
    const xhr = new XMLHttpRequest();
    xhr.open("POST", apiUrl("/api/v1/vaults/" + encodeURIComponent(vaultId) + "/objects/upload"));
    xhr.setRequestHeader("Authorization", "Bearer " + token);
    xhr.upload.onprogress = e => {
      if(e.lengthComputable && onProgress) onProgress(e.loaded / e.total);
    };
    xhr.onload = () => {
      let body = null;
      try{ body = JSON.parse(xhr.responseText); }catch(e){}
      if(xhr.status >= 200 && xhr.status < 300){
        resolve(body || {});
      }else{
        reject(new Error((body && body.message) || ("上传失败（" + xhr.status + "）")));
      }
    };
    xhr.onerror = () => reject(new Error("网络错误，后端是否已启动？"));
    const fd = new FormData();
    fd.append("key", key);
    fd.append("file", file, file.name);
    fd.append("contentType", contentType);
    xhr.send(fd);
  });
}

function openUploadForm(){
  const p = cur();
  const saved = (()=>{ try{ return JSON.parse(localStorage.getItem(PAIR_STORAGE_KEY) || "null"); }catch(e){ return null; } })();
  const vaultId = (saved && saved.vaultId) || "vault-main";
  openModal({
    title:"上传文件到对象存储",
    sub:"文件由后端校验 SHA-256 后写入；成功后自动登记到文件归档",
    wide:true,
    body:'<form data-form="upload" id="fUpload">'
      + '<div class="field"><label>选择文件</label><input type="file" name="file" required></div>'
      + '<div class="f2">'
        + '<div class="field"><label>文件名称</label><input name="name" id="uName" placeholder="默认使用原文件名"></div>'
        + '<div class="field"><label>版本号</label><input name="ver" value="v1"></div>'
      + '</div>'
      + '<div class="f2">'
        + '<div class="field"><label>类型</label><select name="type">'
          + '<option>文档</option><option>脚本</option><option>方案</option><option>契约</option><option>设计稿</option><option>其他</option>'
        + '</select></div>'
        + '<div class="field"><label>备注</label><input name="note" placeholder="例：含回滚脚本"></div>'
      + '</div>'
      + '<details class="upl-conn"><summary>连接设置（默认工作区 vault-main）</summary>'
        + '<div class="f2" style="margin-top:10px">'
          + '<div class="field"><label>工作区 ID</label><input name="vaultId" value="'+esc(vaultId)+'"></div>'
          + '<div class="field"><label>配对码</label><input name="pairingCode" type="password" value="dev-pairing-code"></div>'
        + '</div>'
        + '<div class="hint">正式使用时由管理员发放配对码；这里只是为了本地演示。</div>'
      + '</details>'
      + '<div class="hint" id="uStatus">文件只会经后端写入，不经过浏览器直传；单文件上限 64 MiB。</div>'
      + '<div class="upl-progress" id="uProgress" hidden><i id="uBar"></i></div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-upload">上传并登记</button>'
  });
  const input = document.querySelector('#fUpload input[name="file"]');
  input.addEventListener("change", ()=>{
    const f = input.files && input.files[0];
    const name = document.getElementById("uName");
    if(f && name && !name.value) name.value = f.name;
  });
}

async function submitUpload(){
  const f = document.getElementById("fUpload");
  const p = cur();
  if(!p){ toast("请先进入一个项目再上传"); return; }
  if(!Array.isArray(p.files)) p.files = [];
  if(!Array.isArray(p.logs)) p.logs = [];
  const input = f.querySelector('input[name="file"]');
  const file = input.files && input.files[0];
  if(!file){ toast("请选择文件"); return; }
  if(file.size > 64 * 1024 * 1024){ toast("文件 " + fmtBytes(file.size) + "，超过 64 MiB 上限"); return; }

  const vaultId = f.vaultId.value.trim();
  const pairingCode = f.pairingCode.value.trim();
  if(!/^[a-z0-9][a-z0-9-]{2,63}$/.test(vaultId)){ toast("工作区 ID 格式不正确"); return; }
  if(!pairingCode){ toast("请填写配对码"); return; }

  const name = f.name.value.trim() || file.name;
  const ver = f.ver.value.trim() || "v1";
  const type = f.type.value;
  const note = f.note.value.trim();
  const contentType = uploadContentType(file);
  const submit = document.querySelector('[data-action="submit-upload"]');
  const status = document.getElementById("uStatus");
  const progress = document.getElementById("uProgress");
  const bar = document.getElementById("uBar");
  const setStatus = (text, err) => { status.textContent = text; status.style.color = err ? "var(--red)" : "var(--dim)"; };
  submit.disabled = true;
  progress.hidden = false;
  bar.style.width = "0%";

  try{
    setStatus("正在计算 SHA-256…");
    const hash = await sha256Hex(file);
    setStatus("正在配对工作区…");
    let token = await ensurePairing(vaultId, "浏览器上传", pairingCode);
    const key = "vaults/" + vaultId + "/blobs/" + hash;
    setStatus("正在上传 " + fmtBytes(file.size) + "…");

    let res;
    try{
      res = await uploadObject({vaultId, token, file, key, contentType,
        onProgress: pct => {
          bar.style.width = Math.round(pct * 100) + "%";
          setStatus("上传中 " + Math.round(pct * 100) + "%");
        }});
    }catch(e){
      if(/401/.test(e.message)){
        localStorage.removeItem(PAIR_STORAGE_KEY);
        token = await ensurePairing(vaultId, "浏览器上传", pairingCode);
        res = await uploadObject({vaultId, token, file, key, contentType,
          onProgress: pct => {
            bar.style.width = Math.round(pct * 100) + "%";
            setStatus("上传中 " + Math.round(pct * 100) + "%");
          }});
      }else{
        throw e;
      }
    }

    const sha = (res && res.sha256) || hash;
    const entry = {
      id: "F-" + String(40 + p.files.length + 1),
      name: name,
      ver: ver,
      type: type,
      by: "我",
      date: today(),
      size: fmtBytes(file.size),
      note: note || ("原始文件：" + file.name),
      path: "对象存储 · " + key,
      archived: false, archivedAt: "",
      sha256: sha,
      etag: (res && res.etag) || "",
      objectKey: key
    };
    if(!SYNC.token || !SYNC.ready){
      // 先和服务端对齐版本，避免上传后第一次推送撞 409 把刚登记的文件覆盖掉。
      SYNC.vaultId = vaultId;
      SYNC.token = token;
      try{ await startSync(vaultId, token); }catch(e){ setSyncState("error"); }
    }
    p.files.unshift(entry);
    addLog(p, "文件", "上传《" + name + " " + ver + "》到对象存储，SHA-256 " + sha.slice(0,12) + "…");
    save(); closeModal(); UI.tab = "files"; renderAll();
    toast("上传成功，已登记到文件归档");
  }catch(e){
    setStatus(e.message || "上传失败", true);
    toast(e.message || "上传失败");
  }finally{
    submit.disabled = false;
    progress.hidden = false;
  }
}

function openFileLog(id){
  const p = cur();
  const f = p.files.find(x=>x.id===id);
  if(!f) return;
  const related = p.logs.filter(l=>l.x.indexOf(f.name) >= 0);
  const rows = related.length
    ? related.map(l=>'<div class="th-i"><span class="th-b"><span class="th-t">'+esc(l.x)+'</span><span class="th-m">'+esc(l.t)+'</span></span></div>').join("")
    : '<div class="hint">暂无关联记录</div>';
  openModal({
    title: f.name,
    sub: f.id + " · " + f.ver + " · " + f.type,
    body:'<div class="kv">'
        + '<span class="k">来源</span><span>'+esc(f.by==="我"?"我提交":f.by+' 提供')+'</span>'
        + '<span class="k">日期</span><span>'+esc(f.date)+'</span>'
        + '<span class="k">存放</span><span>'+esc(f.path||"—")+'</span>'
        + '<span class="k">状态</span><span>'+(f.archived? '<span class="b green">已归档 '+esc(f.archivedAt)+'</span>' : '<span class="b gray">在库</span>')+'</span>'
        + '<span class="k">备注</span><span>'+esc(f.note||"—")+'</span>'
      + '</div><div class="sep"></div>'
      + '<div style="font-size:12.5px;font-weight:600;margin-bottom:8px">关联留痕</div>'
      + '<div class="thread">'+rows+'</div>',
    footer:'<button class="btn" data-action="modal-close">关闭</button>'
  });
}

/* --- 归档动作 --- */
function archiveFile(pid, fid){
  const p = S.projects.find(x=>x.id===pid);
  if(!p) return;
  const f = p.files.find(x=>x.id===fid);
  if(!f || f.archived) return;
  f.archived = true;
  f.archivedAt = today();
  addLog(p, "归档", "归档《" + f.name + " " + f.ver + "》，版本定稿");
  renderAll();
  toast("已归档：" + f.name + " " + f.ver);
}
function unarchiveFile(pid, fid){
  const p = S.projects.find(x=>x.id===pid);
  if(!p) return;
  const f = p.files.find(x=>x.id===fid);
  if(!f || !f.archived) return;
  const v = f.ver;
  f.archived = false;
  f.archivedAt = "";
  addLog(p, "归档", "恢复《" + f.name + " " + v + "》到在库");
  renderAll();
  toast("已恢复到在库");
}
function archiveProject(id){
  const p = S.projects.find(x=>x.id===id);
  if(!p) return;
  if(confirm("归档后项目转为只读，可随时恢复。确定归档「" + p.name + "」吗？")){
    p.archived = true;
    p.archivedAt = today();
    if(p.status !== "已交付") p.status = "已交付";
    // 未归档的文件一并归档
    (p.files||[]).forEach(f=>{ if(!f.archived){ f.archived = true; f.archivedAt = today(); } });
    addLog(p, "归档", "归档项目「" + p.name + "」，全部文件已一并归档");
    UI.pid = "all"; UI.tab = "workbench";
    renderAll();
    toast("项目已归档");
  }
}
function unarchiveProject(id){
  const p = S.projects.find(x=>x.id===id);
  if(!p) return;
  p.archived = false;
  p.archivedAt = "";
  if(p.status === "已交付" && p.progress < 100) p.status = "进行中";
  addLog(p, "归档", "恢复项目「" + p.name + "」到在管列表");
  renderAll();
  toast("项目已恢复");
}

/* --- 快速留痕 --- */
function openNoteForm(){
  if(!requireProject()) return;
  openModal({
    title:"快速留痕",
    sub:"口头沟通、临时风险、临时要求，先记一条再说",
    body:'<form data-form="note" id="fNote">'
      + (isAll() ? '<div class="field"><label>所属项目</label><select name="pid">'+projectOptions(activeProjects()[0].id)+'</select></div>' : '')
      + '<div class="field"><label>类型</label><select name="kind">'
        + '<option>沟通</option><option>风险</option><option>任务</option><option>约定</option><option>文件</option>'
      + '</select></div>'
      + '<div class="field"><label>内容</label><textarea name="text" placeholder="例：下午李婉电话说标签口径改成按手机号维度，未发邮件，已在群里复述并 @ 她确认" required></textarea></div>'
      + '<div class="hint">会记录当前时间，写入后不可编辑。</div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-note">写入时间线</button>'
  });
}

/* --- 新建项目 --- */
function openProjectForm(){
  openModal({
    title:"新建项目",
    sub:"建好后可继续补充相关方、任务、约定与文件",
    body:'<form data-form="project" id="fProject">'
      + '<div class="field"><label>项目名称</label><input name="name" placeholder="例：订单中心重构" required></div>'
      + '<div class="f2">'
        + '<div class="field"><label>项目编号</label><input name="code" placeholder="例：ORD-V2"></div>'
        + '<div class="field"><label>计划完成</label><input name="due" placeholder="2027-03-31"></div>'
      + '</div>'
      + '<div class="field"><label>项目说明</label><textarea name="desc" placeholder="一句话说明目标和我的职责边界"></textarea></div>'
      + '</form>',
    footer:'<button class="btn" data-action="modal-close">取消</button>'
      + '<button class="btn primary" data-action="submit-project">创建项目</button>'
  });
}

/* ---------------- 导出 ---------------- */
function download(filename, text, mime){
  const blob = new Blob([text], {type: (mime||"text/markdown") + ";charset=utf-8"});
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  setTimeout(()=>URL.revokeObjectURL(a.href), 3000);
}
function exportReport(){
  const p = cur();
  let m = "# " + p.name + " · 项目留痕报告\n\n";
  m += "> 生成时间：" + nowStr() + "　｜　编号：" + p.code + (p.archived ? "　｜　已归档 " + p.archivedAt : "") + "\n\n";
  m += "## 一、概况\n\n";
  m += "- 状态：" + p.status + "　健康度：" + p.health + "　进度：" + p.progress + "%\n";
  m += "- 周期：" + p.start + " → " + p.due + "\n";
  m += "- 说明：" + p.desc + "\n\n";

  m += "## 二、任务\n\n| 编号 | 任务 | 状态 | 截止 | 等谁 |\n|---|---|---|---|---|\n";
  p.tasks.forEach(t=>{
    m += "| " + t.id + " | " + t.title + " | " + t.status + " | " + md(t.due) + " | " + (t.waitingOn||"—") + " |\n";
  });

  m += "\n## 三、关键约定\n\n";
  (p.agreements||[]).forEach(a=>{
    m += "### " + a.id + " " + a.topic + "\n\n";
    m += "> " + a.quote + "\n> —— " + a.who + " · " + a.when + " · " + a.scene + "\n\n";
    m += "- 书面：" + (a.written?"有":"无（仅口头）") + "（" + a.channel + "）\n";
    m += "- 我方动作：" + (a.action||"—") + "\n\n";
  });

  m += "\n## 四、变更记录\n\n";
  p.changes.forEach(c=>{
    m += "### " + c.id + " " + c.title + "\n\n";
    m += "- 变更前：" + c.before + "\n- 变更后：" + c.after + "\n";
    m += "- 提出：" + c.by + "（" + c.channel + "）　日期：" + c.date + "\n";
    m += "- 书面：" + c.evidence + "\n- 理由：" + c.reason + "\n- 影响：" + c.impact + "\n\n";
  });

  m += "\n## 五、决策档案\n\n";
  p.decisions.forEach(d=>{
    m += "### " + d.id + " " + d.title + "\n\n";
    m += "- 日期：" + d.date + "　在场：" + d.attendees.join("、") + "\n";
    m += "- 争议点：" + d.question + "\n- 结论：" + d.answer + "\n- 依据：" + d.evidence + "\n\n";
  });

  m += "\n## 六、文件与归档\n\n| 文件 | 版本 | 类型 | 来源 | 日期 | 状态 | 存放 |\n|---|---|---|---|---|---|---|\n";
  p.files.forEach(f=>{
    m += "| " + f.name + " | " + f.ver + " | " + f.type + " | " + f.by + " | " + f.date + " | "
      + (f.archived ? "已归档 " + f.archivedAt : "在库") + " | " + (f.path||"—") + " |\n";
  });

  m += "\n## 七、时间线\n\n";
  p.logs.slice().reverse().forEach(l=>{ m += "- [" + l.t + "] （" + l.k + "）" + l.x + "\n"; });

  download(p.code + "-留痕报告.md", m);
  toast("报告已导出");
}
function exportAll(){
  const act = activeProjects();
  let m = "# 个人项目留痕总览\n\n> 生成时间：" + nowStr() + "　｜　在管 " + act.length + " 个项目\n\n";
  m += "| 项目 | 状态 | 进度 | 待办 | 逾期 | 等对方 | 待补书面 | 归档文件 |\n|---|---|---|---|---|---|---|---|\n";
  act.forEach(p=>{
    m += "| " + p.name + " | " + p.status + " | " + p.progress + "% | " + openTasksOf(p).length + " | "
      + overdueOf(p).length + " | " + waitingOf(p).length + " | " + unwrittenOf(p).length + " | " + arcFilesOf(p).length + " |\n";
  });

  m += "\n## 逾期任务\n\n";
  const od = allTasks().filter(isOverdue);
  if(!od.length) m += "无\n";
  od.forEach(t=>{ m += "- [" + t.pname + "] " + t.id + " " + t.title + "（截止 " + md(t.due) + "，逾期 " + overdueDays(t) + " 天）\n"; });

  m += "\n## 卡在别人手里\n\n";
  const wt = allTasks().filter(t=>t.status!=="已完成" && t.waitingOn);
  if(!wt.length) m += "无\n";
  wt.forEach(t=>{ m += "- [" + t.pname + "] " + t.id + " " + t.title + "（等 " + t.waitingOn + " " + waitDays(t) + " 天）\n"; });

  m += "\n## 口头约定待补书面\n\n";
  const uw = allAgreements().filter(a=>!a.written);
  if(!uw.length) m += "无\n";
  uw.forEach(a=>{ m += "- [" + a.pname + "] " + a.topic + "（" + a.who + "，" + a.when + "，" + a.channel + "）\n"; });

  download("个人项目留痕总览.md", m);
  toast("总览已导出");
}
function exportArchive(){
  const rows = [["项目编号","项目名称","文件名称","版本","类型","来源","文件日期","归档时间","存放位置","备注"]];
  allFiles().filter(f=>f.archived).forEach(f=>{
    rows.push([f.pcode, f.pname, f.name, f.ver, f.type, f.by, f.date, f.archivedAt||"", f.path||"", f.note||""]);
  });
  const csv = rows.map(r=>r.map(x=>'"'+String(x).replace(/"/g,'""')+'"').join(",")).join("\r\n");
  download("归档清单-" + today() + ".csv", "\ufeff" + csv, "text/csv");
  toast("归档清单已导出");
}
function backup(){
  download("项目留痕备份-" + today() + ".json", JSON.stringify(S, null, 2), "application/json");
  toast("备份已下载");
}
function restore(){
  document.getElementById("restoreInput").click();
}

/* ---------------- 事件 ---------------- */
document.addEventListener("click", function(e){
  const mask = e.target.closest(".mask");
  if(mask && e.target === mask){ closeModal(); return; }
  const t = e.target.closest("[data-action]");
  if(!t) return;
  const a = t.dataset.action;
  const id = t.dataset.id;
  const pid = t.dataset.pid;

  switch(a){
    case "enter":
      if(pid === "all"){ UI.pid = "all"; UI.tab = "workbench"; }
      else { UI.pid = pid; UI.tab = t.dataset.tab || "overview"; }
      UI.logFilter = "全部"; UI.fileFilter = "全部"; UI.fileState = "在库";
      renderAll();
      break;
    case "enter-task":
      UI.pid = pid; UI.tab = "tasks"; renderAll();
      openTaskDetail(id);
      break;
    case "enter-agreement":
      UI.pid = pid; UI.tab = "agreements"; renderAll();
      agreeLog(id);
      break;
    case "tab": UI.tab = t.dataset.tab; renderAll(); break;
    case "proj-filter": UI.projFilter = t.dataset.v; renderView(); break;
    case "log-filter": UI.logFilter = t.dataset.v; renderView(); break;
    case "file-filter": UI.fileFilter = t.dataset.v; renderView(); break;
    case "file-state": UI.fileState = t.dataset.v; renderView(); break;
    case "arc-proj": UI.arcProj = t.dataset.v; renderView(); break;
    case "arc-type": UI.arcType = t.dataset.v; renderView(); break;
    case "modal-close": closeModal(); break;

    case "task-new": openTaskForm(); break;
    case "task-open": openTaskDetail(id); break;
    case "submit-task": submitTask(); break;
    case "submit-tasknote": submitTaskNote(id); break;
    case "do-advance": doAdvance(id); break;
    case "save-wait": saveWait(id); break;

    case "agreement-new": openAgreementForm(); break;
    case "submit-agreement": submitAgreement(); break;
    case "agreement-fill": agreeFill(id); break;
    case "agreement-log": agreeLog(id); break;

    case "change-new": openChangeForm(); break;
    case "submit-change": submitChange(); break;
    case "decision-new": openDecisionForm(); break;
    case "submit-decision": submitDecision(); break;
    case "file-new": openFileForm(); break;
    case "file-upload": openUploadForm(); break;
    case "submit-upload": submitUpload(); break;
    case "sync-connect": openSyncForm(); break;
    case "submit-sync": submitSyncConnect(); break;
    case "file-log": openFileLog(id); break;
    case "file-download": downloadStoredFile(id); break;
    case "submit-file": submitFile(); break;

    case "archive-file": archiveFile(pid, id); break;
    case "unarchive-file": unarchiveFile(pid, id); break;
    case "archive-project": archiveProject(id); break;
    case "unarchive-project": unarchiveProject(id); break;
    case "export-archive": exportArchive(); break;

    case "note-new": openNoteForm(); break;
    case "submit-note":
      (function(){
        const f = document.getElementById("fNote");
        const p = f.pid ? S.projects.find(x=>x.id===f.pid.value) : cur();
        const text = f.text.value.trim();
        if(!text){ toast("请填写内容"); return; }
        addLog(p || S.projects[0], f.kind.value, text);
        closeModal();
        UI.pid = (p||S.projects[0]).id; UI.tab = "timeline"; renderAll();
        toast("已写入时间线");
      })();
      break;

    case "new-project": openProjectForm(); break;
    case "submit-project":
      (function(){
        const f = document.getElementById("fProject");
        const name = f.name.value.trim();
        if(!name){ toast("请填写项目名称"); return; }
        const np = {
          id: "p" + (Date.now() % 100000),
          name: name,
          code: f.code.value.trim() || "PRJ-" + String(S.projects.length + 1),
          status: "进行中", health:"正常", progress: 0,
          start: today(), due: f.due.value.trim() || "待定",
          archived:false, archivedAt:"",
          desc: f.desc.value.trim() || "",
          parties: [],
          milestones: [
            {name:"需求确认", v:0, date:"—"},
            {name:"开发实施", v:0, date:"—"},
            {name:"验收上线", v:0, date:"—"}
          ],
          tasks: [], changes: [], decisions: [], agreements: [], files: [], logs: []
        };
        S.projects.push(np);
        np.logs.push({t: nowStr(), a:"我", k:"任务", x:"项目创建"});
        save();
        UI.pid = np.id; UI.tab = "overview";
        closeModal(); renderAll();
        toast("项目已创建");
      })();
      break;

    case "export": exportReport(); break;
    case "export-all": exportAll(); break;
    case "backup": backup(); break;
    case "restore": restore(); break;
    case "reset":
      if(confirm("确定清空所有数据吗？当前项目、任务、约定和文件记录都会删除，建议先导出备份。")){
        S = seedData();
        try{ localStorage.setItem(LS_KEY, JSON.stringify(S)); }catch(e){}
        UI = { pid:"all", tab:"workbench", logFilter:"全部", fileFilter:"全部", projFilter:"全部",
               fileState:"在库", arcProj:"全部", arcType:"全部", arcQ:"" };
        renderAll(); toast("已清空");
        // 连接状态下，把本地数据覆盖到服务端，避免刷新后又拉回旧快照。
        if(SYNC.token) pushAllLocalToServer();
      }
      break;
  }
});

/* 搜索框：输入后保持焦点 */
document.addEventListener("input", function(e){
  if(e.target && e.target.id === "arcQ"){
    UI.arcQ = e.target.value;
    const pos = e.target.selectionStart;
    renderView();
    const el = document.getElementById("arcQ");
    if(el){ el.focus(); try{ el.setSelectionRange(pos, pos); }catch(err){} }
  }
});

document.addEventListener("change", function(e){
  if(e.target && e.target.id === "restoreInput"){
    const file = e.target.files && e.target.files[0];
    if(!file) return;
    const reader = new FileReader();
    reader.onload = function(ev){
      try{
        const d = JSON.parse(ev.target.result);
        if(!d || !d.projects || !d.projects.length) throw new Error("bad");
        S = d;
        try{ localStorage.setItem(LS_KEY, JSON.stringify(S)); }catch(e){}
        UI = { pid:"all", tab:"workbench", logFilter:"全部", fileFilter:"全部", projFilter:"全部",
               fileState:"在库", arcProj:"全部", arcType:"全部", arcQ:"" };
        renderAll(); toast("已从备份恢复 " + S.projects.length + " 个项目");
        if(SYNC.token) pushAllLocalToServer();
      }catch(err){
        toast("备份文件无法识别");
      }
    };
    reader.readAsText(file);
    e.target.value = "";
  }
});

document.addEventListener("keydown", function(e){
  if(e.key === "Escape") closeModal();
});

load();
renderAll();
initSync();