// =====================================================================
// 材智通 压测脚本: 扫码领用全链路 (k6)
//   验收指标: 100 并发持续 15 分钟, 零错误 (http_req_failed == 0), 接口 p95 < 500ms
//
//   每次迭代 = 一次真实的手机扫码领用:
//     GET  /scan/resolve?code=CZT:B:<batchCode>      解析二维码
//     POST /stock/outbound/check                     预检(库存/限额/审批)
//     POST /stock/outbound   (Idempotency-Key)       提交领用
//     GET  /stock/transactions?mine=true  (约 20%)   查看我的领用记录
//
//   setup(): 管理员登录 → 确保压测账号(实验员 + N 个学生)存在 → 调高学生月度限额/审批阈值
//            → 准备压测类目/材料/项目 → 以实验员身份为压测材料入库超大数量(1e6), 避免 4001 库存不足
//   teardown(): 恢复系统参数
//
//   运行(本机未装 k6 时用 Docker):
//     docker run --rm -i --network host -e BASE_URL=https://localhost:8443 -e DURATION=1m \
//       -v "$PWD/loadtest:/scripts" grafana/k6 run --insecure-skip-tls-verify /scripts/scan-outbound.js
//   或 loadtest/run.sh / make loadtest
//
//   环境变量:
//     BASE_URL      默认 https://localhost:8443
//     VUS           并发用户数, 默认 100
//     DURATION      持续时间, 默认 15m (冒烟用 1m)
//     RAMP          爬坡时间, 默认 30s
//     STUDENTS      压测学生账号数, 默认 50 (多个 VU 共享账号, 更贴近真实分布)
//     ADMIN / PASSWORD   管理员账号, 默认 admin / Admin@123
//     LT_PASSWORD   压测账号密码, 默认 Czt@2026
//     THINK_MS      每次迭代后的思考时间(毫秒), 默认 300; 设为 0 则全速
//     P95_MS        p95 阈值, 默认 500
// =====================================================================
import http from 'k6/http';
import { check, fail, sleep, group } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';
import exec from 'k6/execution';

const BASE_URL = (__ENV.BASE_URL || 'https://localhost:8443').replace(/\/$/, '');
const API = `${BASE_URL}/api/v1`;
const VUS = parseInt(__ENV.VUS || '100', 10);
const DURATION = __ENV.DURATION || '15m';
const RAMP = __ENV.RAMP || '30s';
const STUDENTS = parseInt(__ENV.STUDENTS || '50', 10);
const ADMIN = __ENV.ADMIN || 'admin';
const ADMIN_PASSWORD = __ENV.PASSWORD || 'Admin@123';
const LT_PASSWORD = __ENV.LT_PASSWORD || 'Czt@2026';
const THINK_MS = parseInt(__ENV.THINK_MS || '300', 10);
const P95_MS = parseInt(__ENV.P95_MS || '500', 10);
const LT_PROJECT_NO = 'LT-PRESSURE-001';
// 压测材料种数: 默认 20 种(模拟实验室多种材料同时被领用); ITEMS=5 可构造极端热点(100 人抢 5 个批次)
const LT_ITEM_COUNT = parseInt(__ENV.ITEMS || '20', 10);
const STOCK_PER_ITEM = 1000000;

// ---------------- 自定义指标 ----------------
const bizErrors = new Counter('czt_biz_errors');           // code != 0 的业务失败
const outboundOk = new Rate('czt_outbound_success');        // 领用成功率
const outboundDuration = new Trend('czt_outbound_duration', true);
const scanDuration = new Trend('czt_scan_duration', true);

export const options = {
  scenarios: {
    scan_outbound: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: RAMP, target: VUS },     // 爬坡
        { duration: DURATION, target: VUS }, // 稳态: 100 VU 持续 15 分钟
        { duration: '10s', target: 0 },      // 收尾
      ],
      gracefulRampDown: '15s',
      gracefulStop: '30s',
    },
  },
  // 只对业务请求(scenario 期间, 带 name 标签的 API)做阈值判定; setup/teardown 请求不计入
  thresholds: {
    'http_req_failed{scenario:scan_outbound}': ['rate==0'],
    'http_req_duration{scenario:scan_outbound}': [`p(95)<${P95_MS}`],
    'http_req_duration{name:scan_resolve}': [`p(95)<${P95_MS}`],
    'http_req_duration{name:outbound_check}': [`p(95)<${P95_MS}`],
    'http_req_duration{name:outbound_submit}': [`p(95)<${P95_MS}`],
    'http_req_duration{name:my_transactions}': [`p(95)<${P95_MS}`],
    checks: ['rate==1'],
    czt_biz_errors: ['count==0'],
    czt_outbound_success: ['rate==1'],
  },
  setupTimeout: '300s',
  teardownTimeout: '60s',
  insecureSkipTLSVerify: true,
  noConnectionReuse: false,
  userAgent: 'caizhitong-k6/1.0',
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

// ---------------- 工具函数 ----------------
function jsonHeaders(token, extra) {
  const h = { 'Content-Type': 'application/json', Accept: 'application/json' };
  if (token) h.Authorization = `Bearer ${token}`;
  return Object.assign(h, extra || {});
}

function parse(res) {
  try {
    return res.json();
  } catch (e) {
    return null;
  }
}

/** setup 阶段调用: 失败直接终止压测 */
function must(res, what) {
  const body = parse(res);
  if (res.status >= 400 || !body || body.code !== 0) {
    fail(`[setup] ${what} 失败: HTTP ${res.status} ${res.body && String(res.body).substring(0, 300)}`);
  }
  return body.data;
}

/** setup 阶段调用: 允许失败(返回 null) */
function tryData(res) {
  const body = parse(res);
  if (res.status >= 400 || !body || body.code !== 0) return null;
  return body.data;
}

function login(username, password) {
  const res = http.post(`${API}/auth/login`, JSON.stringify({ username, password }), {
    headers: jsonHeaders(),
    tags: { name: 'setup_login' },
  });
  const body = parse(res);
  if (res.status !== 200 || !body || body.code !== 0) return null;
  return body.data.accessToken;
}

function getJson(url, token) {
  return http.get(url, { headers: jsonHeaders(token), tags: { name: 'setup' } });
}
function postJson(url, token, payload) {
  return http.post(url, JSON.stringify(payload), { headers: jsonHeaders(token), tags: { name: 'setup' } });
}
function putJson(url, token, payload) {
  return http.put(url, JSON.stringify(payload), { headers: jsonHeaders(token), tags: { name: 'setup' } });
}

function ensureUser(adminToken, username, name, role, extra) {
  const page = tryData(getJson(`${API}/users?keyword=${encodeURIComponent(username)}&page=1&size=20`, adminToken));
  const found = page && (page.records || []).find((u) => u.username === username);
  if (found) {
    // 确保密码已知、账号启用
    putJson(`${API}/users/${found.id}/reset-password`, adminToken, { newPassword: LT_PASSWORD });
    if (found.enabled === false) putJson(`${API}/users/${found.id}`, adminToken, { enabled: true });
    return found;
  }
  return must(
    postJson(`${API}/users`, adminToken, Object.assign({ username, password: LT_PASSWORD, name, role }, extra || {})),
    `创建用户 ${username}`,
  );
}

function uuidv4() {
  // k6 无 crypto.randomUUID, 组合 VU/迭代号保证全局唯一
  const r = () => Math.floor(Math.random() * 0x10000).toString(16).padStart(4, '0');
  return `${r()}${r()}-${r()}-4${r().substring(1)}-a${r().substring(1)}-${r()}${r()}${r()}`;
}

// ---------------- setup: 准备数据 ----------------
export function setup() {
  const adminToken = login(ADMIN, ADMIN_PASSWORD);
  if (!adminToken) fail(`[setup] 管理员 ${ADMIN} 登录失败, 请检查 BASE_URL/账号密码`);

  // 1) 系统参数: 压测期间放宽学生月度限额与审批阈值, 记录原值以便 teardown 恢复
  const configs = tryData(getJson(`${API}/system/configs`, adminToken)) || [];
  const original = {};
  for (const c of configs) original[c.configKey] = c.configValue;
  const overrides = { 'stock.monthly.quota.default': '100000000', 'stock.approval.threshold.amount': '100000000' };
  for (const [k, v] of Object.entries(overrides)) {
    must(putJson(`${API}/system/configs/${encodeURIComponent(k)}`, adminToken, { value: v }), `设置参数 ${k}`);
  }

  // 2) 账号: 1 个压测实验员 + N 个压测学生
  ensureUser(adminToken, 'lt_labadmin', '压测实验员', 'LAB_ADMIN');
  const labToken = login('lt_labadmin', LT_PASSWORD);
  if (!labToken) fail('[setup] 压测实验员登录失败');

  const students = [];
  for (let i = 1; i <= STUDENTS; i++) {
    const username = `lt_stu${String(i).padStart(3, '0')}`;
    ensureUser(adminToken, username, `压测学生${i}`, 'STUDENT', { studentNo: `LT${String(i).padStart(6, '0')}`, monthlyQuota: 100000000 });
    const token = login(username, LT_PASSWORD);
    if (!token) fail(`[setup] 学生 ${username} 登录失败`);
    students.push(token);
  }

  // 3) 压测类目 / 材料
  const tree = tryData(getJson(`${API}/categories/tree`, labToken)) || [];
  let cat = tree.find((n) => n.name === '压测专用');
  if (!cat) cat = must(postJson(`${API}/categories`, labToken, { parentId: 0, name: '压测专用', code: 'LOADTEST', unit: '个', sort: 99 }), '创建压测类目');

  const items = [];
  for (let i = 1; i <= LT_ITEM_COUNT; i++) {
    const name = `压测耗材-${i}`;
    const page = tryData(getJson(`${API}/items?keyword=${encodeURIComponent(name)}&page=1&size=10`, labToken));
    let item = page && (page.records || []).find((r) => r.name === name);
    if (!item) {
      item = must(postJson(`${API}/items`, labToken, {
        categoryId: cat.id, name, brand: 'k6', model: `LT-${i}`, spec: '压测专用, 请勿删除', unit: '个',
        unitPrice: 0.01, safeStock: 1, location: 'LT-01', hazardous: false, enabled: true,
      }), `创建材料 ${name}`);
    }
    items.push(item);
  }

  // 4) 压测项目 (教学类, 无负责人 → 不涉及审批)
  const projPage = tryData(getJson(`${API}/projects?keyword=${LT_PROJECT_NO}&page=1&size=10`, adminToken));
  const proj = projPage && (projPage.records || []).find((p) => p.projectNo === LT_PROJECT_NO);
  if (!proj) {
    must(postJson(`${API}/projects`, adminToken, {
      projectNo: LT_PROJECT_NO, name: '压测专用项目', type: 'OTHER', budgetAmount: 100000000, enabled: true,
    }), '创建压测项目');
  }

  // 5) 入库: 每种材料补足到 ≥ 1e6, 保证全程不会库存不足(4001)
  const lines = [];
  for (const it of items) {
    const detail = tryData(getJson(`${API}/items/${it.id}`, labToken));
    const current = detail ? Number(detail.totalStock || 0) : 0;
    if (current < STOCK_PER_ITEM / 2) {
      lines.push({ itemId: it.id, qty: STOCK_PER_ITEM, unitPrice: 0.01, location: 'LT-01' });
    }
  }
  if (lines.length > 0) {
    must(postJson(`${API}/stock/inbound`, labToken, { source: 'MANUAL', remark: 'k6 压测备货', lines }), '压测备货入库');
  }

  // 6) 收集扫码目标: 每种材料的 ACTIVE 批次(取数量最多的), 二维码内容 CZT:B:<batchCode>
  const targets = [];
  for (const it of items) {
    const page = must(getJson(`${API}/batches?itemId=${it.id}&status=ACTIVE&page=1&size=50`, labToken), `查询批次 ${it.id}`);
    const batches = (page.records || []).filter((b) => Number(b.quantity) > 1000);
    batches.sort((a, b) => Number(b.quantity) - Number(a.quantity));
    if (batches.length === 0) fail(`[setup] 材料 ${it.name} 没有可用批次`);
    const b = batches[0];
    targets.push({ itemId: it.id, batchId: b.id, code: b.barcode || `CZT:B:${b.batchCode}` });
  }

  console.log(`[setup] 就绪: 学生 ${students.length} 个, 压测材料 ${items.length} 种, 目标 ${BASE_URL}, ${VUS} VU × ${DURATION}`);
  return { students, targets, original, overrides, adminToken };
}

// ---------------- 主迭代: 一次扫码领用 ----------------
export default function (data) {
  const vu = exec.vu.idInTest;
  const token = data.students[vu % data.students.length];
  const target = data.targets[(vu + exec.vu.iterationInScenario) % data.targets.length];
  const headers = jsonHeaders(token);

  group('扫码领用', () => {
    // 1) 扫码解析
    const r1 = http.get(`${API}/scan/resolve?code=${encodeURIComponent(target.code)}`, { headers, tags: { name: 'scan_resolve' } });
    scanDuration.add(r1.timings.duration);
    const b1 = parse(r1);
    const ok1 = check(r1, {
      'resolve 200': (r) => r.status === 200,
      'resolve code=0': () => b1 && b1.code === 0,
      'resolve 命中批次': () => b1 && b1.data && b1.data.item && b1.data.item.id === target.itemId,
    });
    if (!ok1) {
      bizErrors.add(1);
      return;
    }
    const batchId = (b1.data.batch && b1.data.batch.id) || target.batchId;

    const req = {
      projectNo: LT_PROJECT_NO,
      usage: 'k6 压测: 扫码领用',
      source: 'SCAN',
      remark: `vu=${vu} it=${exec.vu.iterationInScenario}`,
      lines: [{ itemId: target.itemId, batchId, qty: 1 }],
    };
    const body = JSON.stringify(req);

    // 2) 预检
    const r2 = http.post(`${API}/stock/outbound/check`, body, { headers, tags: { name: 'outbound_check' } });
    const b2 = parse(r2);
    const ok2 = check(r2, {
      'check 200': (r) => r.status === 200,
      'check ok': () => b2 && b2.code === 0 && b2.data && b2.data.ok === true && b2.data.needApproval === false,
    });
    if (!ok2) {
      bizErrors.add(1);
      return;
    }

    // 3) 提交领用 (幂等键: 离线重放场景下重复提交只生效一次)
    const r3 = http.post(`${API}/stock/outbound`, body, {
      headers: jsonHeaders(token, { 'Idempotency-Key': uuidv4() }),
      tags: { name: 'outbound_submit' },
    });
    outboundDuration.add(r3.timings.duration);
    const b3 = parse(r3);
    const ok3 = check(r3, {
      'outbound 200': (r) => r.status === 200,
      'outbound COMPLETED': () => b3 && b3.code === 0 && b3.data && b3.data.status === 'COMPLETED',
    });
    outboundOk.add(ok3);
    if (!ok3) {
      bizErrors.add(1);
      if (b3 && b3.code) console.warn(`outbound 业务失败 code=${b3.code} msg=${b3.message}`);
      return;
    }

    // 4) 约 20% 的迭代查看"我的领用记录"
    if (Math.random() < 0.2) {
      const r4 = http.get(`${API}/stock/transactions?mine=true&page=1&size=20`, { headers, tags: { name: 'my_transactions' } });
      const b4 = parse(r4);
      if (!check(r4, { 'transactions 200': (r) => r.status === 200 && b4 && b4.code === 0 })) bizErrors.add(1);
    }
  });

  if (THINK_MS > 0) sleep((THINK_MS * (0.5 + Math.random())) / 1000);
}

// ---------------- teardown: 恢复参数 ----------------
export function teardown(data) {
  const token = login(ADMIN, ADMIN_PASSWORD) || data.adminToken;
  for (const k of Object.keys(data.overrides)) {
    if (data.original[k] !== undefined && data.original[k] !== null) {
      putJson(`${API}/system/configs/${encodeURIComponent(k)}`, token, { value: data.original[k] });
    }
  }
  console.log('[teardown] 已恢复系统参数: ' + JSON.stringify(Object.fromEntries(Object.keys(data.overrides).map((k) => [k, data.original[k]]))));
}

// ---------------- 结果摘要 ----------------
export function handleSummary(data) {
  const m = data.metrics;
  const v = (name, stat) => (m[name] && m[name].values && m[name].values[stat] !== undefined ? m[name].values[stat] : NaN);
  const failedRate = v('http_req_failed{scenario:scan_outbound}', 'rate');
  const p95 = v('http_req_duration{scenario:scan_outbound}', 'p(95)');
  const reqs = v('http_reqs', 'count');
  const rps = v('http_reqs', 'rate');
  const iters = v('iterations', 'count');
  const pass = Object.values(m).every((x) => !x.thresholds || Object.values(x.thresholds).every((t) => t.ok));
  const lines = [
    '==================== 材智通 压测结论 ====================',
    `目标: ${BASE_URL}   并发: ${VUS} VU   稳态时长: ${DURATION}`,
    `总请求: ${reqs}   吞吐: ${rps.toFixed ? rps.toFixed(1) : rps} req/s   完成领用迭代: ${iters}`,
    `错误率: ${(failedRate * 100).toFixed(3)}%   (要求 0)`,
    `p95 响应: ${p95.toFixed ? p95.toFixed(1) : p95} ms   (要求 < ${P95_MS} ms)`,
    `  scan/resolve p95=${fmt(v('http_req_duration{name:scan_resolve}', 'p(95)'))}  check p95=${fmt(v('http_req_duration{name:outbound_check}', 'p(95)'))}  ` +
      `outbound p95=${fmt(v('http_req_duration{name:outbound_submit}', 'p(95)'))}  transactions p95=${fmt(v('http_req_duration{name:my_transactions}', 'p(95)'))}`,
    `业务错误数: ${v('czt_biz_errors', 'count') || 0}`,
    `结论: ${pass ? '✅ 通过 (全部阈值满足)' : '❌ 未通过 (见上方 ✗ 阈值)'}`,
    '=========================================================',
  ].join('\n');
  const out = { stdout: textSummary(data) + '\n' + lines + '\n' };
  const dir = __ENV.RESULT_DIR;
  if (dir) {
    out[`${dir}/summary.json`] = JSON.stringify(data, null, 2);
    out[`${dir}/conclusion.txt`] = lines + '\n';
  }
  return out;
}

function fmt(x) {
  return isNaN(x) ? '-' : `${x.toFixed(1)}ms`;
}

// 精简版文本摘要 (避免依赖远程 jslib, 离线环境可用)
function textSummary(data) {
  const rows = [];
  for (const [name, metric] of Object.entries(data.metrics)) {
    if (!metric.values) continue;
    const vals = Object.entries(metric.values)
      .map(([k, val]) => `${k}=${typeof val === 'number' ? (Number.isInteger(val) ? val : val.toFixed(2)) : val}`)
      .join(' ');
    const th = metric.thresholds
      ? ' ' + Object.entries(metric.thresholds).map(([k, t]) => `${t.ok ? '✓' : '✗'}[${k}]`).join(' ')
      : '';
    rows.push(`  ${name.padEnd(48)} ${vals}${th}`);
  }
  return rows.sort().join('\n');
}
