
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

const sourceRoot = 'src/main/java/com/qaryati';
const output = fileURLToPath(new URL('./openapi.json', import.meta.url));
function walk(dir) {
  return readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = join(dir, entry.name);
    return entry.isDirectory() ? walk(path) : [path];
  }).sort();
}
const sources = walk(sourceRoot).filter(path => path.endsWith('.java')).map(path => ({
  path: relative('.', path).replaceAll('\\', '/'),
  java: readFileSync(path, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, ''),
}));
const types = new Map();
const schemas = {};
const recordPattern = /\bpublic record (\w+)(?:<(\w+)>)?\s*\(/g;

function endParen(text, open) {
  let depth = 1, quoted = false;
  for (let i = open + 1; i < text.length; i++) {
    const char = text[i];
    if (char === '\\' && quoted) { i++; continue; }
    if (char === '"') quoted = !quoted;
    if (!quoted && char === '(') depth++;
    if (!quoted && char === ')' && --depth === 0) return i;
  }
  throw Error('Unbalanced Java declaration');
}

function splitFields(text) {
  let start = 0, angle = 0, paren = 0, quoted = false;
  const result = [];
  for (let i = 0; i < text.length; i++) {
    const char = text[i];
    if (char === '\\' && quoted) { i++; continue; }
    if (char === '"') quoted = !quoted;
    if (quoted) continue;
    if (char === '<') angle++;
    if (char === '>') angle--;
    if (char === '(') paren++;
    if (char === ')') paren--;
    if (char === ',' && angle === 0 && paren === 0) {
      result.push(text.slice(start, i).trim());
      start = i + 1;
    }
  }
  if (text.slice(start).trim()) result.push(text.slice(start).trim());
  return result;
}

function field(declaration) {
  const generic = declaration.indexOf('<');
  const top = generic < 0 ? declaration : declaration.slice(0, generic);
  const annotations = [...declaration.matchAll(/@(\w+)(?:\(((?:"(?:\\.|[^"])*"|[^")])*)\))?/g)];
  const annotationPattern = /@\w+(?:\((?:"(?:\\.|[^"])*"|[^")])*\))?/g;
  const bare = (top.replace(annotationPattern, '') + (generic < 0 ? '' : declaration.slice(generic))).trim();
  const match = /^(.+?)\s+(\w+)$/.exec(bare);
  assert(match, declaration);
  return { type: match[1].trim(), name: match[2],
    annotations: Object.fromEntries(annotations.filter(m => m.index < top.length).map(m => [m[1], m[2] ?? ''])) };
}

for (const source of sources) {
  const pkg = /\bpackage ([\w.]+)/.exec(source.java)?.[1];
  if (!pkg) continue;
  source.pkg = pkg;
  source.imports = [...source.java.matchAll(/^import ([\w.*]+);/gm)].map(m => m[1]);
  for (const match of source.java.matchAll(recordPattern)) {
    const open = match.index + match[0].length - 1;
    types.set(pkg + '.' + match[1], { source, name: match[1], param: match[2],
      fields: splitFields(source.java.slice(open + 1, endParen(source.java, open))).map(field) });
  }
  for (const match of source.java.matchAll(/\bpublic enum (\w+)\s*\{([^;}]+)[;}]/g)) {
    const values = match[2].split(',').map(x => x.trim());
    if (values.every(x => /^[A-Z_0-9]+$/.test(x))) types.set(pkg + '.' + match[1], { source, name: match[1], values });
  }
}

const primitive = {
  Long: { type: 'integer', format: 'int64' }, long: { type: 'integer', format: 'int64' },
  Integer: { type: 'integer', format: 'int32' }, int: { type: 'integer', format: 'int32' },
  BigDecimal: { type: 'number' }, double: { type: 'number', format: 'double' },
  Boolean: { type: 'boolean' }, boolean: { type: 'boolean' },
  String: { type: 'string' }, LocalDate: { type: 'string', format: 'date' },
  Instant: { type: 'string', format: 'date-time' }, OffsetDateTime: { type: 'string', format: 'date-time' },
  Object: {}, JsonNode: {}, CsrfToken: { type: 'object', properties: {
    token: { type: 'string' }, headerName: { type: 'string' }, parameterName: { type: 'string' },
  } },
};
const requiredErrors = ['timestamp', 'status', 'error', 'message', 'path'];
const validationNotes = {
  VillageRequest: 'Latitude and longitude must appear together. Decimal values must fit PostgreSQL precision without rounding.',
  PopulationRecordRequest: 'referenceDate, when supplied, must fall within referenceYear. Duplicate observations are rejected per village, year, methodology and source.',
  HistoricalEventRequest: 'Date fields must agree with datePrecision. The year range must be chronological.',
  HeritageSiteRequest: 'Latitude and longitude must appear together.',
  CommunityFacilityRequest: 'Latitude and longitude must appear together.',
  VillageRelationRequest: 'Supply exactly one target: relatedVillageId or relatedPlaceName as defined by the DTO.',
};
function resolve(name, context) {
  const { pkg, imports } = context;
  const candidates = [name, pkg + '.' + name, ...imports.map(i => i.endsWith('.*') ? i.slice(0, -1) + name : i)];
  const relevant = candidates.map(key => types.get(key)).find(value => value?.name === name.split('.').at(-1));
  if (relevant) return relevant;
  const sameModule = [...types.values()].filter(t => t.name === name && t.source.pkg.split('.')[2] === pkg.split('.')[2]);
  const matches = sameModule.length ? sameModule : [...types.values()].filter(t => t.name === name);
  assert.equal(matches.length, 1, 'Unknown or ambiguous schema ' + name + ' in ' + context.path);
  return matches[0];
}

function schema(type, context, bindings = {}) {
  type = type.trim().replace(/^@[\w.]+\s+/, '');
  if (bindings[type]) return bindings[type];
  if (primitive[type]) return { ...primitive[type] };
  const generic = /^([\w.]+)<([\s\S]+)>$/.exec(type);
  const name = (generic?.[1] ?? type).replace('java.util.', '');
  const args = generic ? splitFields(generic[2]) : [];
  if (name === 'List' || name === 'Set') return { type: 'array', items: constrained(field(args[0] + ' item'), context, bindings) };
  if (name === 'Map') return { type: 'object', additionalProperties: constrained(field(args[1] + ' value'), context, bindings) };
  const definition = resolve(name, context);
  const suffix = args.length ? '_' + args[0].replaceAll(/\W/g, '') : '';
  const collisions = [...types.values()].filter(t => t.name === definition.name);
  const key = definition.name + (collisions.length > 1 ? '_' + definition.source.pkg.split('.')[2] : '') + suffix;
  if (!schemas[key]) {
    const resolvedBinding = definition.param ? { [definition.param]: schema(args[0], context, bindings) } : {};
    if (definition.values) schemas[key] = { type: 'string', enum: definition.values };
    else {
      schemas[key] = {};
      const request = /Request$/.test(definition.name);
      const response = !request;
      const required = [];
      const properties = Object.fromEntries(definition.fields.map(f => {
        const value = constrained(f, definition.source, resolvedBinding);
        const mandatory = requiredErrors.includes(f.name) && definition.name === 'ApiErrorResponse'
          || !response && isRequired(f)
          || response && !definition.source.java.includes('@JsonInclude(JsonInclude.Include.NON_NULL)');
        if (mandatory) required.push(f.name);
        if (!isRequired(f) && definition.name !== 'ApiErrorResponse'
            && !['int', 'long', 'boolean', 'double'].includes(f.type)) {
          if (value.$ref || value.enum) return [f.name, { anyOf: [value, { type: 'null' }] }];
          if (value.type) value.type = [value.type, 'null'];
        }
        return [f.name, value];
      }));
      Object.assign(schemas[key], { type: 'object', properties,
        ...(required.length ? { required } : {}),
        ...(request && /\brejectUnknownField\b/.test(definition.source.java) ? { additionalProperties: false } : {}),
        ...(validationNotes[definition.name] ? { description: validationNotes[definition.name] } : {}),
        'x-java-source': definition.source.path });
    }
  }
  return { $ref: '#/components/schemas/' + key };
}

function isRequired(f) {
  return ['NotNull', 'NotBlank', 'NotEmpty'].some(key => key in f.annotations);
}

function constrained(f, context, bindings) {
  const result = schema(f.type, context, bindings);
  const a = f.annotations;
  const range = a.Size ?? '';
  const lengthKey = result.type === 'array' ? 'Items' : result.type === 'object' ? 'Properties' : 'Length';
  for (const bound of ['min', 'max']) {
    const length = new RegExp('\\b' + bound + '\\s*=\\s*(\\d+)').exec(range);
    if (length) result[bound + lengthKey] = Number(length[1]);
  }
  if ('NotBlank' in a && result.type === 'string') {
    result.minLength = Math.max(result.minLength ?? 0, 1);
    result.pattern = '\\S';
  }
  if ('NotEmpty' in a) result['min' + lengthKey] = 1;
  if ('Positive' in a) result.exclusiveMinimum = 0;
  if ('PositiveOrZero' in a) result.minimum = 0;
  for (const [suffix, key] of [['Min', 'minimum'], ['Max', 'maximum']]) {
    const value = /^-?\d+/.exec(a[suffix] ?? '');
    if (value) result[key] = Number(value[0]);
    const decimal = /"(-?[\d.]+)"/.exec(a['Decimal' + suffix] ?? '');
    if (decimal) result[/inclusive\s*=\s*false/.test(a['Decimal' + suffix]) ? 'exclusive' + suffix + 'imum' : key] = Number(decimal[1]);
  }
  if (a.Pattern) {
    const literal = /=\s*("(?:\\.|[^"])*")/.exec(a.Pattern);
    if (literal) result.pattern = JSON.parse(literal[1]);
  }
  if ('URL' in a) result.format = 'uri';
  const decimalPlaces = /fraction\s*=\s*(\d+)/.exec(a.Digits ?? '');
  if (decimalPlaces) result.multipleOf = 10 ** -Number(decimalPlaces[1]);
  return result;
}

const controllers = sources.filter(s => /@RestController\b/.test(s.java));
const paths = {};
const viaService = {
  PopulationRecordController: 'crud', HistoricalEventController: 'crud', HeritageSiteController: 'crud',
  CulturalHeritageCrudController: 'crud', VillageHistoricalOverviewController: 'crud',
  DataConflictController: 'conflict',
};
const allRoles = ['VIEWER', 'EDITOR', 'ADMIN'];
const editing = ['EDITOR', 'ADMIN'];
const heritageRead = {
  'village-historical-overviews': 'VillageHistoricalOverviewResponse', 'historical-events': 'HistoricalEventResponse',
  'heritage-sites': 'HeritageSiteResponse', 'cultural-heritage': 'CulturalHeritageCrudResponse',
};
const publicPaths = new Set([...sources.find(s => s.path.endsWith('/SecurityConfig.java')).java.matchAll(/"(\/api\/v1\/public\/[^"]+)"/g)].map(m => m[1]));
const errorRef = { $ref: '#/components/schemas/ApiErrorResponse' };
schema('ApiErrorResponse', sources.find(s => s.path.endsWith('/ApiErrorResponse.java')));
const json = schema => ({ 'application/json': { schema } });
const headers = (...names) => Object.fromEntries(names.map(name => [name, { schema: { type: 'string' } }]));
const statusNames = { '200': 'Successful response', '201': 'Created', '204': 'No content', '400': 'Invalid request', '401': 'Unauthorized', '403': 'Forbidden', '404': 'Resource unavailable', '409': 'Domain conflict', '429': 'Too many requests', '500': 'Unable to cache geocoding result', '502': 'Geocoding provider failure', '503': 'Geocoding service unavailable', '504': 'Geocoding provider timed out' };
let mappings = 0;
for (const source of controllers) {
  const name = /public class (\w+)/.exec(source.java)?.[1];
  assert(name, source.path);
  const prefix = /@RequestMapping\("([^"]+)"\)/.exec(source.java)?.[1] ?? '';
  const profile = /@Profile\("([^"]+)"\)/.exec(source.java)?.[1];
  const classRoles = /@PreAuthorize\("([^"]+)"\)\s*public class/.exec(source.java)?.[1];
  const expanded = /\{module:([^}]+)\}/.exec(prefix);
  const matches = [...source.java.matchAll(/@(Get|Post|Put|Patch|Delete)Mapping(?:\("([^"]+)"\))?/g)];
  for (const [index, match] of matches.entries()) {
    mappings++;
    const block = source.java.slice(match.index + match[0].length, matches[index + 1]?.index);
    const signature = /\bpublic\s+([\w.<>,? ]+?)\s+(\w+)\s*\(/.exec(block);
    assert(signature, source.path + ' ' + match[0]);
    const open = signature.index + signature[0].length - 1;
    const parameters = splitFields(block.slice(open + 1, endParen(block, open))).map(field);
    const namedRoles = /@PreAuthorize\("([^"]+)"\)/.exec(block.slice(0, signature.index))?.[1] ?? classRoles;
    const method = match[1].toLowerCase();
    for (const part of expanded ? expanded[1].split('|') : [null]) {
      const path = (part ? prefix.replace(expanded[0], part) : prefix) + (match[2] ?? '');
      const anonymous = publicPaths.has(path) && method === 'get' || path === '/api/v1/auth/login';
      const roles = namedRoles ? [...namedRoles.matchAll(/'(VIEWER|EDITOR|ADMIN)'/g)].map(m => m[1])
        : viaService[name] === 'crud' ? method === 'get' ? allRoles : editing
        : viaService[name] === 'conflict' ? method === 'patch' ? ['ADMIN'] : method === 'post' || path.endsWith('/status/{status}') ? editing : []
        : [];
      const responseType = signature[1].replace(/^ResponseEntity<(.+)>$/, '$1');
      let bodySchema;
      if (path.endsWith('/auth/me')) bodySchema = { type: 'object', additionalProperties: false, required: ['username', 'roles'],
        properties: { username: { type: 'string' }, roles: { type: 'array', items: { type: 'string', enum: allRoles } } } };
      else if (part) bodySchema = schema('HeritageReviewResponse<' + heritageRead[part] + '>', source);
      else if (!/^void$/i.test(responseType)) bodySchema = schema(responseType, source);
      const status = /@ResponseStatus\(HttpStatus.CREATED\)|\.created\(|\.status\(HttpStatus.CREATED\)/.test(block) ? '201'
        : /@ResponseStatus\(HttpStatus.NO_CONTENT\)|\.noContent\(/.test(block) ? '204' : '200';
      const response = { description: statusNames[status],
        ...(bodySchema && status !== '204' ? { content: json(bodySchema) } : {}),
        ...(/\.created\(/.test(block) ? { headers: headers('Location') } : {}),
        ...(profile ? { headers: headers('Cache-Control') } : {}),
      };
      const responses = { [status]: response };
      const error = (code, hdr = [], message) => {
        responses[code] = { description: statusNames[code], ...(hdr.length ? { headers: headers(...hdr) } : {}),
          content: { 'application/json': { schema: errorRef, ...(message ? { examples: { illustrative: {
            summary: 'Illustrative HTTP error, no real data',
            value: { timestamp: '2026-01-01T00:00:00Z', status: Number(code), error: statusNames[code],
              message, path: path.replace(/\{[^}]+\}/g, '1'),
              ...(code === '429' ? { error: 'Too Many Requests' } : {}) },
          } } } : {}) } } };
      };
      const input = parameters.find(p => 'RequestBody' in p.annotations);
      const query = parameters.filter(p => 'RequestParam' in p.annotations && !p.type.includes('Map'));
      const pathParams = parameters.filter(p => 'PathVariable' in p.annotations && !(part && p.name === 'module'));
      if (input || query.length || pathParams.some(p => p.type !== 'String') || path.includes('/public/')) error('400');
      if (!anonymous) { error('401', ['WWW-Authenticate']); error('403', ['WWW-Authenticate']); }
      if (path === '/api/v1/auth/login') { error('401', [], 'Invalid credentials'); error('429', ['Retry-After'], 'Too many login attempts'); }
      if (pathParams.some(p => p.type === 'Long') || input && path !== '/api/v1/auth/login') error('404');
      if (method !== 'get' && path !== '/api/v1/auth/login') error('409');
      if (name === 'GeocodingController') for (const code of ['429', '500', '502', '503', '504']) error(code);
      const parameter = (f, location) => {
        const annotation = f.annotations[location === 'path' ? 'PathVariable' : 'RequestParam'];
        const wireName = /^(?:(?:name|value)\s*=\s*)?"([^"]+)"/.exec(annotation)?.[1] ?? f.name;
        const defaultValue = /defaultValue\s*=\s*"([^"]+)"/.exec(annotation)?.[1];
        const value = constrained(f, source);
        if (defaultValue !== undefined) value.default = ['integer', 'number'].includes(value.type) ? Number(defaultValue) : defaultValue;
        if (f.name === 'page') value.minimum = 0;
        if (f.name === 'size') { value.minimum = 1; value.maximum = 100; }
        if (f.name === 'sortDir') value.enum = ['asc', 'desc'];
        if (f.name === 'sortBy') value.enum = anonymous ? ['id', 'nameAr', 'nameEn'] : ['id', 'nameAr', 'nameEn', 'createdAt', 'updatedAt'];
        if (f.name === 'search') value.maxLength = 180;
        if (name === 'GeocodingController' && f.name === 'query') { value.minLength = 1; value.maxLength = 500; }
        if (name === 'GeocodingController' && wireName === 'lat') { value.minimum = -90; value.maximum = 90; }
        if (name === 'GeocodingController' && wireName === 'lon') { value.minimum = -180; value.maximum = 180; }
        if (f.name === 'status' && name === 'VillageController') value.enum = ['DRAFT', 'UNDER_REVIEW', 'VERIFIED', 'REJECTED'];
        return { name: wireName, in: location, required: location === 'path' || defaultValue === undefined && !/required\s*=\s*false/.test(annotation), schema: value };
      };
      const params = [...pathParams.map(p => parameter(p, 'path')), ...query.map(p => parameter(p, 'query'))];
      const pathNames = [...path.matchAll(/\{(\w+)\}/g)].map(m => m[1]);
      assert.deepEqual(params.filter(p => p.in === 'path').map(p => p.name).sort(), pathNames.sort(), path);
      const scope = anonymous ? 'Anonymous' : roles.length ? roles.join(', ') : 'Authenticated';
      const summary = signature[2].replace(/([a-z])([A-Z])/g, '$1 $2').replace(/^./, c => c.toUpperCase());
      const description = [
        'Access: ' + scope + '.',
        profile ? 'Available only when the ' + profile + ' Spring profile is active.' : '',
        viaService[name] === 'crud' && method === 'get' ? 'VIEWER reads are restricted to verified records.' : '',
        params.some(p => p.name === 'page') ? 'Zero-based pagination, size 1–100, with a signed 32-bit maximum offset.' : '',
        path === '/api/v1/villages/{id}' && method === 'delete' ? 'Soft archive retains the village row.' : '',
        part ? 'Admin workflow; verification and reopening use a current review token.' : '',
        path === '/api/v1/auth/login' ? 'Send username and password. Use the returned accessToken as a Bearer token on protected operations. The configured default lifetime is 15 minutes.' : '',
      ].filter(Boolean).join(' ');
      paths[path] ??= {};
      assert(!paths[path][method], 'Duplicate operation ' + method + ' ' + path);
      const body = input && json(constrained(input, source));
      if (body && path === '/api/v1/villages') body['application/json'].examples = {
        illustrative: { summary: 'Synthetic contract example for a disposable environment only',
          value: { governorateId: 1, nameAr: 'SYNTHETIC EXAMPLE', locationDescription: 'Test data only' } },
      };
      paths[path][method] = { summary, description, operationId: [name, part?.replaceAll('-', '_'), signature[2]].filter(Boolean).join('_'),
        tags: [source.pkg.split('.')[2]], security: anonymous ? [] : [{ bearerAuth: [] }],
        'x-qaryati-roles': roles, 'x-java-source': source.path + '#' + signature[2],
        ...(profile ? { 'x-spring-profile': profile } : {}),
        ...(params.length ? { parameters: params } : {}),
        ...(body ? { requestBody: { required: true, content: body } } : {}),
        responses,
      };
    }
  }
}
const spec = { openapi: '3.1.0', info: { title: 'Qaryati API', version: '1.0.0',
  description: 'Source-derived REST contract. Configure an approved local API environment in Apidog. Authorization is enforced by the server.' },
  paths: Object.fromEntries(Object.entries(paths).sort(([a], [b]) => a.localeCompare(b))),
  components: { securitySchemes: { bearerAuth: { type: 'http', scheme: 'bearer', bearerFormat: 'JWT' } },
    schemas: Object.fromEntries(Object.entries(schemas).sort(([a], [b]) => a.localeCompare(b))) },
};
const operations = Object.values(paths).flatMap(value => Object.values(value));
assert.equal(operations.length, mappings + 9);
assert.equal(new Set(operations.map(op => op.operationId)).size, operations.length);
for (const path of publicPaths) assert.deepEqual(paths[path].get.security, [], path);
for (const match of JSON.stringify(spec).matchAll(/"#\/components\/schemas\/([^"]+)"/g)) assert(schemas[match[1]], match[1]);
const rendered = JSON.stringify(spec, null, 2) + '\n';
if (process.argv.includes('--check')) assert.equal(readFileSync(output, 'utf8').replaceAll('\r\n', '\n'), rendered, 'OpenAPI output differs from source');
else writeFileSync(output, rendered);
console.log(controllers.length + ' controllers, ' + mappings + ' mappings, ' + operations.length + ' expanded operations, ' + Object.keys(schemas).length + ' schemas.');
