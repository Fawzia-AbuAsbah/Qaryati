import http from 'k6/http';
import exec from 'k6/execution';
import encoding from 'k6/encoding';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

function setting(name, allowed) {
  const value = __ENV['QARYATI_PERF_' + name];
  if (typeof value !== 'string' || !allowed.test(value)) throw new Error('Invalid performance setting: ' + name);
  return value;
}

setting('APPROVAL', /^verified-exclusive-synthetic-target$/);
setting('WRITE_APPROVAL', /^verified-disposable-write-target$/);
setting('DATABASE_NAME', /^qaryati_perf_[a-z0-9][a-z0-9_]{0,49}$/);
setting('DATASET_ID', /^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$/);
setting('ALLOW_HTTP_LOOPBACK', /^true$/);
if (['HTTP_PROXY', 'HTTPS_PROXY', 'ALL_PROXY', 'http_proxy', 'https_proxy', 'all_proxy']
  .some(name => __ENV[name])) throw new Error('Proxy settings are incompatible with a local performance target.');
const origin = setting('BASE_URL', /^http:\/\/(?:127\.0\.0\.1|\[::1\]):[1-9][0-9]{3,4}$/);
const port = Number(origin.split(':').at(-1));
if (port < 1024 || port > 65535 || [5432, 5433, 8080, 8081].includes(port)
    || origin !== __ENV.QARYATI_PERF_EXPECTED_BASE_URL) throw new Error('Performance origin rejected');

const runId = setting('WRITE_RUN_ID', /^[a-f0-9]{24}$/);
const governorateId = Number(setting('WRITE_GOVERNORATE_ID', /^[1-9][0-9]*$/));
if (!Number.isSafeInteger(governorateId)) throw new Error('Invalid synthetic governorate ID');
const token = setting('WRITE_TOKEN', /^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/);
if (token.length > 8192) throw new Error('Invalid write token');
let claims;
try { claims = JSON.parse(encoding.b64decode(token.split('.')[1], 'rawurl', 's')); }
catch (_) { throw new Error('Invalid write token claims'); }
const now = Math.ceil(Date.now() / 1000);
if (!Number.isSafeInteger(claims?.exp) || claims.exp <= now + 110
    || claims.nbf !== undefined && (!Number.isSafeInteger(claims.nbf) || claims.nbf > now)) {
  throw new Error('Write token does not meet timing requirements');
}

const attempts = new Counter('village_write_attempts');
const errors = new Rate('village_write_errors');
const duration = new Trend('village_write_duration', true);
export const options = {
  scenarios: { villages_write: { executor: 'constant-vus', vus: 1, duration: '30s', gracefulStop: '5s' } },
  setupTimeout: '30s',
  maxRedirects: 0,
  insecureSkipTLSVerify: false,
  discardResponseBodies: false,
  throw: false,
  systemTags: ['method', 'name', 'status', 'scenario', 'expected_response'],
  summaryTrendStats: ['avg', 'p(95)', 'max'],
  thresholds: {
    'village_write_attempts{endpoint:create}': ['count>0'],
    'village_write_attempts{endpoint:update}': ['count>0'],
    'http_req_failed{phase:load}': ['rate<0.01'],
    'checks{phase:load}': ['rate>0.99'],
    village_write_errors: ['rate<0.01'],
  },
};

function stop(message) {
  exec.test.abort(message);
  throw new Error(message);
}

function runtimePolicy() {
  const config = exec.test.options;
  const scenario = config?.scenarios?.villages_write;
  if (!scenario || Object.keys(config.scenarios).length !== 1 || scenario.executor !== 'constant-vus'
      || scenario.vus !== 1 || scenario.duration !== '30s' || scenario.gracefulStop !== '5s'
      || ![undefined, null, '0s'].includes(scenario.startTime)
      || ![undefined, null, 'default'].includes(scenario.exec)
      || Object.keys(scenario.env ?? {}).length || config.httpDebug || config.insecureSkipTLSVerify
      || config.throw || config.discardResponseBodies
      || __ENV.K6_HTTP_DEBUG && !['false', '0'].includes(__ENV.K6_HTTP_DEBUG)) {
    stop('Unsupported write runtime configuration');
  }
}

function call(method, route, payload, endpoint, status, matches, phase = 'setup') {
  if (claims.exp <= Math.ceil(Date.now() / 1000) + 35) stop('Write token is expiring');
  const tags = { endpoint, phase, name: endpoint };
  const headers = { Authorization: 'Bearer ' + token, Accept: 'application/json' };
  if (payload) headers['Content-Type'] = 'application/json';
  const measured = phase === 'load';
  if (measured) attempts.add(1, tags);
  let response;
  try {
    response = http.request(method, origin + route, payload ? JSON.stringify(payload) : null, {
      headers, tags, redirects: 0, timeout: '5s', responseType: 'text',
      responseCallback: http.expectedStatuses(status),
    });
  } catch (_) {
    if (measured) errors.add(true, tags);
    stop('Request failed; reconcile this run before retrying');
  }
  const contentType = Object.entries(response.headers).find(([name]) => name.toLowerCase() === 'content-type')?.[1];
  let body;
  if (/^application\/json(?:\s*;|$)/i.test(contentType ?? '')
      && typeof response.body === 'string' && response.body.length <= 100000) {
    try { body = JSON.parse(response.body); } catch (_) { /* Checked below. */ }
  }
  const ok = check(response, { 'expected status and owned response': r =>
    r.status === status && r.url === origin + route && body != null && matches(body) }, tags);
  if (measured) {
    errors.add(!ok, tags);
    duration.add(response.timings.duration, tags);
  }
  if (!ok) stop('Response rejected; reconcile this run before retrying');
  return body;
}

export function setup() {
  runtimePolicy();
  call('GET', '/api/v1/auth/me', null, 'profile', 200,
    body => Array.isArray(body.roles) && body.roles.length === 1 && body.roles[0] === 'EDITOR');
  call('GET', '/api/v1/governorates/' + governorateId, null, 'synthetic-governorate', 200,
    body => body.id === governorateId && typeof body.nameAr === 'string' && body.nameAr.startsWith('K6_SYNTHETIC_'));
}

function matchesVillage(body, request) {
  return Number.isSafeInteger(body.id) && body.id > 0 && body.governorateId === governorateId
    && body.nameAr === request.nameAr && body.locationDescription === request.locationDescription
    && body.status === 'DRAFT' && body.archivedAt === null
    && body.latitude === null && body.longitude === null;
}

export default function () {
  runtimePolicy();
  const iteration = exec.scenario.iterationInTest;
  if (!Number.isSafeInteger(iteration) || iteration < 0 || iteration >= 30) stop('Write record cap reached');
  const nameAr = 'K6_SYNTHETIC_' + runId + '_' + iteration;
  const create = { governorateId, nameAr, locationDescription: 'SYNTHETIC LOAD TEST ONLY' };
  const village = call('POST', '/api/v1/villages', create, 'create', 201,
    body => matchesVillage(body, create), 'load');
  const update = { ...create, locationDescription: 'SYNTHETIC LOAD TEST ONLY - UPDATED' };
  call('PUT', '/api/v1/villages/' + village.id, update, 'update', 200,
    body => body.id === village.id && matchesVillage(body, update), 'load');
  sleep(1);
}
