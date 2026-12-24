const API = window.location.origin + "/api";

// ===== 全局状态 =====
const state = {
  projects: [],
  selectedProjectId: null,
  papers: [],
  selectedPaperId: null,
  currentPage: null,
  currentPageNumber: 1,
  currentPaperPageCount: 0,
  tasks: [],
  claims: []
};

// ===== 工具 =====
const $ = (id) => document.getElementById(id);
function setStatus(msg) { $("status-bar").textContent = msg; }
function fmtTime(ts) {
  if (!ts) return "";
  const d = new Date(ts);
  return d.toLocaleString("zh-CN", { hour12: false });
}

async function api(path, opts = {}) {
  const headers = { ...(opts.headers || {}) };
  if (opts.body && !(opts.body instanceof FormData)) {
    headers["Content-Type"] = "application/json";
    opts.body = JSON.stringify(opts.body);
  }
  const res = await fetch(API + path, { ...opts, headers });
  const text = await res.text();
  let data = null;
  if (text) { try { data = JSON.parse(text); } catch { data = text; } }
  if (!res.ok) {
    const msg = (data && data.error) ? data.error : (typeof data === "string" ? data : res.statusText);
    throw new Error(msg + " (" + res.status + ")");
  }
  return data;
}

// ===== 健康检查 =====
async function checkHealth() {
  try {
    const h = await fetch(window.location.origin + "/actuator/health").then(r => r.json());
    const b = $("health-badge");
    b.textContent = "● 后端正常 · " + (h.status || "UP");
    b.className = "badge ok";
  } catch {
    const b = $("health-badge");
    b.textContent = "⚠ 后端未就绪";
    b.className = "badge err";
  }
}

// ===== 项目 =====
async function loadProjects() {
  state.projects = await api("/projects");
  renderProjects();
}

function renderProjects() {
  const ul = $("project-list"); ul.innerHTML = "";
  state.projects.forEach(p => {
    const li = document.createElement("li");
    li.className = p.id === state.selectedProjectId ? "active" : "";
    li.textContent = p.name;
    li.title = (p.description || "") + " · 创建于 " + fmtTime(p.createdAt);
    li.onclick = () => selectProject(p.id);
    ul.appendChild(li);
  });
}

async function selectProject(id) {
  state.selectedProjectId = id;
  state.selectedPaperId = null;
  state.currentPage = null;
  state.claims = [];
  renderProjects();
  await loadPapers();
  await loadTasks();
  await renderClaims();
}

async function createProject() {
  const name = $("new-project-name").value.trim();
  if (!name) { alert("请填写项目名称"); return; }
  const desc = $("new-project-desc").value.trim();
  const p = await api("/projects", { method: "POST", body: { name, description: desc } });
  $("new-project-name").value = ""; $("new-project-desc").value = "";
  $("project-form").classList.add("hidden");
  await loadProjects(); selectProject(p.id);
}

// ===== 文献 =====
async function loadPapers() {
  if (!state.selectedProjectId) { state.papers = []; renderPapers(); return; }
  state.papers = await api("/projects/" + state.selectedProjectId + "/papers");
  renderPapers(); refreshVerifyPaperSelect();
}

function renderPapers() {
  const ul = $("paper-list"); ul.innerHTML = "";
  $("paper-count").textContent = "(" + state.papers.length + ")";
  state.papers.forEach(pp => {
    const li = document.createElement("li");
    li.className = pp.id === state.selectedPaperId ? "active" : "";
    li.innerHTML = "<b>" + pp.title + "</b>" +
      "<div class=paper-meta>" + pp.originalFilename + " · " + pp.pageCount + " 页 · 解析: " + pp.parseStatus + (pp.year ? " · " + pp.year : "") + "</div>";
    li.onclick = () => selectPaper(pp);
    ul.appendChild(li);
  });
}

function selectPaper(pp) {
  state.selectedPaperId = pp.id;
  state.currentPaperPageCount = pp.pageCount || 0;
  state.currentPageNumber = 1;
  renderPapers(); showPage(pp.id, 1);
}

function refreshVerifyPaperSelect() {
  const sel = $("verify-paper"); const prev = sel.value;
  sel.innerHTML = "<option value="">选文献…</option>" +
    state.papers.map(p => "<option value="" + p.id + "">" + p.title + "</option>").join("");
  sel.value = prev;
}

async function uploadPdf(file) {
  if (!state.selectedProjectId) { alert("请先选择一个项目"); return; }
  const fd = new FormData(); fd.append("file", file);
  const paper = await api("/projects/" + state.selectedProjectId + "/papers", { method: "POST", body: fd });
  setStatus("已上传并解析：" + paper.title + "（" + paper.pageCount + " 页）");
  await loadPapers();
}

// ===== 检索 =====
async function doSearch() {
  const q = $("search-input").value.trim(); if (!q) return;
  if (!state.selectedProjectId) { alert("请先选择项目"); return; }
  const ul = $("search-results"); ul.innerHTML = "";
  const sp = document.createElement("span"); sp.className = "spinner"; ul.appendChild(sp);
  try {
    const list = await api("/projects/" + state.selectedProjectId + "/search?q=" + encodeURIComponent(q));
    ul.innerHTML = "";
    if (!list.length) { ul.innerHTML = "<li class=placeholder>未找到相关片段</li>"; return; }
    list.forEach(c => {
      const li = document.createElement("li");
      li.innerHTML = c.text + "<div class=src>📄 " + (c.paperTitle || "paper#" + c.paperId) + " · 第 " + c.pageNumber + " 页 · 偏移 " + c.startOffset + "</div>";
      li.onclick = () => {
        const paper = state.papers.find(p => p.id === c.paperId);
        if (paper) selectPaper(paper);
        showPage(c.paperId, c.pageNumber, c.text);
      };
      ul.appendChild(li);
    });
  } catch (e) { ul.innerHTML = "<li class=placeholder>检索失败：" + e.message + "</li>"; }
}

// ===== 原文页预览 =====
async function showPage(paperId, pageNum, highlightText) {
  state.currentPageNumber = pageNum;
  try {
    const page = await api("/papers/" + paperId + "/pages/" + pageNum);
    state.currentPage = page;
    const paper = state.papers.find(p => p.id === paperId);
    $("page-paper-name").textContent = paper ? paper.title : "paper#" + paperId;
    $("page-indicator").textContent = pageNum + " / " + (state.currentPaperPageCount || "?");
    $("page-body").textContent = page.text || "";
    if (highlightText) {
      const idx = (page.text || "").toLowerCase().indexOf(highlightText.toLowerCase());
      if (idx >= 0) {
        const mid = page.text.slice(idx, idx + highlightText.length);
        $("chunk-highlight").innerHTML = "<mark>" + mid + "</mark> —— 共 " + page.text.length + " 字符";
      } else { $("chunk-highlight").innerHTML = "片段在本页未直接命中"; }
    } else { $("chunk-highlight").innerHTML = ""; }
  } catch (e) { $("page-body").textContent = "加载失败：" + e.message; }
}
function prevPage() {
  if (!state.currentPage) return;
  if (state.currentPageNumber > 1) showPage(state.currentPage.paperId, state.currentPageNumber - 1);
}
function nextPage() {
  if (!state.currentPage) return;
  if (state.currentPageNumber < (state.currentPaperPageCount || 999)) showPage(state.currentPage.paperId, state.currentPageNumber + 1);
}

// ===== 核验 =====
async function doVerify() {
  const paperId = parseInt($("verify-paper").value, 10);
  const page = parseInt($("verify-page").value, 10);
  const quote = $("verify-quote").value.trim();
  const out = $("verify-result");
  if (!state.selectedProjectId || !paperId || !page || !quote) {
    out.innerHTML = "<span class="status-tag wrong_page">缺少参数</span>"; return;
  }
  out.innerHTML = ""; const sp = document.createElement("span"); sp.className = "spinner"; out.appendChild(sp);
  try {
    const r = await api("/verify?projectId=" + state.selectedProjectId + "&paperId=" + paperId + "&page=" + page + "&quote=" + encodeURIComponent(quote));
    out.innerHTML = "<span class="status-tag " + (r.status || "").toLowerCase() + "">" + (r.status || "?") + "</span> " + (r.message || "");
    if (r.correctPage) $("verify-page").value = r.correctPage;
  } catch (e) { out.innerHTML = "<span class="status-tag wrong_paper">失败：" + e.message + "</span>"; }
}

// ===== 阅读任务 =====
async function createTask() {
  if (!state.selectedProjectId) { alert("请先选择项目"); return; }
  const claim = $("claim-input").value.trim();
  if (!claim) { alert("请输入问题/主张"); return; }
  setStatus("正在创建任务…");
  try {
    const task = await api("/agents/tasks", { method: "POST", body: { projectId: state.selectedProjectId, claim: claim } });
    $("claim-input").value = "";
    setStatus("任务已创建 #" + task.id + "，正在执行…");
    await loadTasks(); pollTask(task.id);
  } catch (e) { alert("创建任务失败：" + e.message); }
}

async function pollTask(taskId, maxWaitMs = 30000) {
  const start = Date.now();
  while (Date.now() - start < maxWaitMs) {
    await new Promise(r => setTimeout(r, 1500));
    const all = await api("/agents/tasks?projectId=" + state.selectedProjectId);
    const t = all.find(x => x.id === taskId);
    if (t && (t.status === "completed" || t.status === "failed")) break;
    await loadTasks();
  }
  await loadTasks(); await renderClaims();
}

async function loadTasks() {
  if (!state.selectedProjectId) { state.tasks = []; renderTasks(); return; }
  try { state.tasks = await api("/agents/tasks?projectId=" + state.selectedProjectId); }
  catch { state.tasks = []; }
  renderTasks();
}

function renderTasks() {
  const c = $("tasks-container");
  if (!state.tasks.length) {
    c.innerHTML = "<div class=placeholder>暂无任务。去「💡 无证据提问」选项卡发起一次阅读。</div>"; return;
  }
  c.innerHTML = "";
  state.tasks.forEach(t => {
    const card = document.createElement("div"); card.className = "task-card";
    card.innerHTML = "<div class=task-head><span class=task-meta>#" + t.id + " · " + fmtTime(t.createdAt) + "</span><span class=status-tag " + (t.status || "") + ">" + (t.status || "?") + "</span></div>" +
      "<div class=task-claim>" + (t.question || t.claim || "") + "</div>";
    if (t.agentRuns && t.agentRuns.length) {
      t.agentRuns.forEach(r => {
        const step = document.createElement("div"); step.className = "agent-step";
        step.innerHTML = "<span class=agent-name>[" + r.agentName + "]</span>" + (r.status || "") + (r.outputText ? " — " + r.outputText.slice(0, 200) : "");
        card.appendChild(step);
      });
    }
    c.appendChild(card);
  });
}

async function fetchClaimsFromLastTask() {
  if (!state.selectedProjectId) return;
  try {
    const all = await api("/agents/tasks?projectId=" + state.selectedProjectId);
    if (!all.length) return;
    const csv = await api("/agents/tasks/" + all[0].id + "/export");
    if (csv && csv.claims) state.claims = csv.claims;
  } catch { /* ignore */ }
}

async function renderClaims() {
  await fetchClaimsFromLastTask();
  const ph = $("claims-placeholder"); const table = $("claims-table"); const tbody = table.querySelector("tbody");
  if (!state.claims || !state.claims.length) { ph.classList.remove("hidden"); table.classList.add("hidden"); return; }
  ph.classList.add("hidden"); table.classList.remove("hidden"); tbody.innerHTML = "";
  state.claims.forEach((cl, idx) => {
    const tr = document.createElement("tr");
    tr.innerHTML = "<td>" + (idx + 1) + "</td>" +
      "<td>" + (cl.statement || cl.claim || "") + "</td>" +
      "<td>" + (cl.category || "") + "</td>" +
      "<td><span class=status-tag " + (cl.supportStatus || "").toLowerCase() + ">" + (cl.supportStatus || "") + "</span></td>" +
      "<td class=evidence-links></td><td></td>";
    const evTd = tr.querySelector(".evidence-links");
    (cl.citations || cl.evidence || []).forEach(ev => {
      const a = document.createElement("a"); a.href = "#";
      a.textContent = (ev.paperTitle || "paper#" + ev.paperId) + ":p" + ev.pageNumber;
      a.style.marginRight = "8px";
      a.onclick = e => {
        e.preventDefault(); const pp = state.papers.find(p => p.id === ev.paperId);
        if (!pp) return; selectPaper(pp);
        showPage(ev.paperId, ev.pageNumber, ev.exactQuote || ev.quote || "");
      };
      evTd.appendChild(a);
    });
    tbody.appendChild(tr);
  });
}

// ===== 导出 =====
async function exportCsv() {
  if (!state.selectedProjectId) { alert("请先选择项目"); return; }
  setStatus("导出中…");
  try {
    const text = await api("/agents/tasks/export?projectId=" + state.selectedProjectId + "&format=csv");
    const blob = new Blob([text], { type: "text/csv;charset=utf-8" });
    triggerDownload(blob, "medevidence-export-" + Date.now() + ".csv"); setStatus("已导出 CSV");
  } catch (e) { alert("导出失败：" + e.message); }
}
async function exportExcel() {
  if (!state.selectedProjectId) { alert("请先选择项目"); return; }
  setStatus("导出 Excel…");
  try {
    const text = await api("/agents/tasks/export?projectId=" + state.selectedProjectId + "&format=xlsx");
    const blob = new Blob([text], { type: "application/vnd.ms-excel" });
    triggerDownload(blob, "medevidence-export-" + Date.now() + ".xls"); setStatus("已导出 Excel 兼容文件");
  } catch (e) { alert("导出失败：" + e.message); }
}
function triggerDownload(blob, fname) {
  const url = URL.createObjectURL(blob); const a = document.createElement("a");
  a.href = url; a.download = fname; document.body.appendChild(a); a.click(); document.body.removeChild(a);
  setTimeout(() => URL.revokeObjectURL(url), 500);
}

// ===== 一键演示数据 =====
async function demoSeed() {
  setStatus("一键生成演示数据中，请稍候…"); $("btn-demo").disabled = true;
  try {
    const r = await fetch(API + "/demo/seed", { method: "POST" }).then(r => r.json());
    setStatus(r.message); await loadProjects(); selectProject(r.projectId);
  } catch (e) { alert("一键演示失败：" + e.message); }
  finally { $("btn-demo").disabled = false; }
}

// ===== Tab =====
function switchTab(name) {
  document.querySelectorAll(".tab").forEach(t => t.classList.toggle("active", t.dataset.tab === name));
  $("tab-query").classList.toggle("hidden", name !== "query");
  $("tab-tasks").classList.toggle("hidden", name !== "tasks");
}

// ===== 跨项目对比 =====
async function compareProjects() {
  setStatus("正在请求跨项目对比…");
  try {
    const r = await api("/agents/compare?projectId=" + state.selectedProjectId,
      { method: "POST", body: { claim: $("claim-input").value.trim() || "对比所有结论" } });
    alert("对比完成：\n" + JSON.stringify(r, null, 2).slice(0, 1500));
  } catch (e) { alert("对比失败：" + e.message); }
}

// ===== 初始化 =====
function init() {
  $("btn-demo").onclick = demoSeed;
  $("btn-refresh").onclick = async () => { await loadProjects(); await loadPapers(); await loadTasks(); await renderClaims(); };
  $("btn-new-project").onclick = () => $("project-form").classList.toggle("hidden");
  $("btn-create-project").onclick = createProject;
  $("pdf-input").onchange = e => { const f = e.target.files && e.target.files[0]; if (f) uploadPdf(f); };
  $("btn-search").onclick = doSearch;
  $("search-input").addEventListener("keydown", e => { if (e.key === "Enter") doSearch(); });
  $("btn-prev-page").onclick = prevPage;
  $("btn-next-page").onclick = nextPage;
  $("btn-verify").onclick = doVerify;
  $("verify-paper").addEventListener("change", () => {
    const id = parseInt($("verify-paper").value, 10);
    if (id) { const pp = state.papers.find(p => p.id === id); if (pp) $("verify-page").value = Math.max(1, Math.round(pp.pageCount / 2)); }
  });
  $("btn-create-task").onclick = createTask;
  $("btn-compare").onclick = compareProjects;
  $("btn-export-csv").onclick = exportCsv;
  $("btn-export-excel").onclick = exportExcel;
  document.querySelectorAll(".tab").forEach(t => { t.onclick = () => switchTab(t.dataset.tab); });
  $("verify-meta").textContent = "提示：输入错误页码再核验，会返回 WRONG_PAGE 并提示正确页码";
  checkHealth(); loadProjects();
  setStatus("工作台就绪 — 点击右上角「一键生成演示数据」快速体验");
}

document.addEventListener("DOMContentLoaded", init);
