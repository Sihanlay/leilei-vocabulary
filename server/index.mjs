import { createHash, randomUUID, timingSafeEqual } from 'node:crypto';
import { chownSync, mkdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { dirname } from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { requestExplanation } from './dictionary.mjs';

const token = process.env.WORDBOOK_TOKEN;
const publicAccess = process.env.WORDBOOK_ACCESS === 'public';
if (!publicAccess && (!token || token.length < 24)) throw new Error('Set WORDBOOK_TOKEN to a random secret of at least 24 characters.');
const digest = value => createHash('sha256').update(value).digest();
const authorization = publicAccess ? null : digest(`Bearer ${token}`);
const webOrigin = process.env.WEB_ORIGIN;
if (webOrigin && new URL(webOrigin).origin !== webOrigin) throw new Error('WEB_ORIGIN must be an exact origin.');

const databasePath = process.env.DATABASE_PATH || './data/wordbook.sqlite';
if (process.env.INIT_DATA_OWNER === '1') {
  if (process.getuid?.() !== 0 || dirname(databasePath) !== '/data') {
    throw new Error('INIT_DATA_OWNER requires a root startup and a SQLite file in /data.');
  }
  mkdirSync('/data', { recursive: true });
  chownSync('/data', 1000, 1000);
  process.initgroups('node', 1000);
  process.setgid(1000);
  process.setuid(1000);
}
mkdirSync(dirname(databasePath), { recursive: true });
const db = new DatabaseSync(databasePath);
db.exec(`
  PRAGMA journal_mode = WAL;
  PRAGMA busy_timeout = 5000;
  PRAGMA foreign_keys = ON;
  CREATE TABLE IF NOT EXISTS categories (
    id TEXT PRIMARY KEY, name TEXT NOT NULL, name_key TEXT NOT NULL UNIQUE
  );
  CREATE TABLE IF NOT EXISTS words (
    id TEXT PRIMARY KEY, text TEXT NOT NULL, text_key TEXT NOT NULL UNIQUE,
    date TEXT NOT NULL, category_id TEXT REFERENCES categories(id) ON DELETE SET NULL,
    familiarity TEXT NOT NULL DEFAULT 'unmarked' CHECK(familiarity IN ('unmarked', 'unfamiliar', 'familiar')),
    explanation TEXT
  );
`);

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function cleanText(value, max, label) {
  const result = typeof value === 'string' ? value.trim().replace(/\s+/gu, ' ') : '';
  if (!result || result.length > max) throw new ApiError(400, `${label}需要 1 至 ${max} 个字符。`);
  return result;
}

const key = value => value.normalize('NFKC').toLowerCase();
const getCategory = db.prepare('SELECT id, name FROM categories WHERE id = ?');
const getWord = db.prepare('SELECT * FROM words WHERE id = ?');
const findWord = db.prepare('SELECT * FROM words WHERE text_key = ?');
const insertWord = db.prepare('INSERT INTO words VALUES (?, ?, ?, ?, ?, ?, ?)');
const insertCategory = db.prepare('INSERT INTO categories VALUES (?, ?, ?)');
const inFlight = new Map();

function categoryID(id) {
  if (id == null) return null;
  if (typeof id !== 'string' || !getCategory.get(id)) throw new ApiError(400, '分类不存在。');
  return id;
}

function familiarity(value) {
  if (!['unmarked', 'unfamiliar', 'familiar'].includes(value)) throw new ApiError(400, '熟悉度无效。');
  return value;
}

function explanation(value) {
  if (value === null) return null;
  const { pronunciation, meanings, usage, examples } = value || {};
  if (typeof pronunciation !== 'string' || typeof usage !== 'string' ||
      !Array.isArray(meanings) || meanings.some(item => typeof item !== 'string') ||
      !Array.isArray(examples) || examples.some(item => typeof item?.sentence !== 'string' || typeof item?.translation !== 'string')) {
    throw new ApiError(400, '释义格式无效。');
  }
  return JSON.stringify({ pronunciation, meanings, usage, examples: examples.map(({ sentence, translation }) => ({ sentence, translation })) });
}

function word(row) {
  return { id: row.id, text: row.text, date: row.date, categoryID: row.category_id,
    familiarity: row.familiarity, explanation: row.explanation ? JSON.parse(row.explanation) : null };
}

async function generateExplanation(id) {
  const row = getWord.get(id);
  if (!row) throw new ApiError(404, '单词不存在。');
  if (row.explanation) return word(row);
  if (!process.env.AI_GATEWAY_TOKEN) throw new ApiError(503, '服务尚未配置 AI 网关密钥。');
  if (!inFlight.has(id)) {
    if (inFlight.size >= 4) throw new ApiError(429, '正在生成其他释义，请稍后重试。');
    const pending = (async () => {
      try {
        const result = await requestExplanation(row.text, process.env.AI_GATEWAY_TOKEN);
        db.prepare('UPDATE words SET explanation = ? WHERE id = ? AND explanation IS NULL').run(explanation(result), id);
      } catch (error) {
        const details = /^AI 网关返回 HTTP \d+。$/.test(error.message) ? error.message : 'AI 网关未返回有效释义，请稍后重试。';
        throw new ApiError(502, details);
      } finally {
        inFlight.delete(id);
      }
    })();
    inFlight.set(id, pending);
  }
  await inFlight.get(id);
  const updated = getWord.get(id);
  if (!updated) throw new ApiError(404, '单词不存在。');
  return word(updated);
}

function categoryName(value, currentID = '') {
  const name = cleanText(value, 100, '分类名称');
  if (db.prepare('SELECT 1 FROM categories WHERE name_key = ? AND id <> ?').get(key(name), currentID)) {
    throw new ApiError(409, '这个分类名称已经存在。');
  }
  return name;
}

function object(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new ApiError(400, '需要 JSON 对象。');
  return value;
}

function importDate(value) {
  // Swift JSONEncoder uses seconds since 2001-01-01 by default.
  const date = typeof value === 'number' ? new Date((value + 978307200) * 1000) : new Date(value);
  return value != null && Number.isFinite(date.getTime()) ? date.toISOString() : new Date().toISOString();
}

function importWordbook(payload) {
  const { words, categories = [] } = Array.isArray(payload) ? { words: payload } : object(payload);
  if (!Array.isArray(words) || !Array.isArray(categories)) throw new ApiError(400, '无法识别单词本格式。');
  const ids = new Map();
  let imported = 0;
  db.exec('BEGIN IMMEDIATE');
  try {
    for (const entry of categories) {
      const { id, name: original } = object(entry);
      const name = cleanText(original, 100, '分类名称');
      const existing = db.prepare('SELECT id FROM categories WHERE name_key = ?').get(key(name));
      const target = existing?.id || randomUUID();
      if (!existing) insertCategory.run(target, name, key(name));
      if (typeof id === 'string') ids.set(id.toLowerCase(), target);
    }
    for (const entry of words) {
      const item = object(entry);
      const text = cleanText(item.text, 500, '单词');
      if (findWord.get(key(text))) continue;
      const id = typeof item.categoryID === 'string' ? ids.get(item.categoryID.toLowerCase()) : null;
      insertWord.run(randomUUID(), text, key(text), importDate(item.date), id ?? null,
        familiarity(item.familiarity ?? 'unmarked'), explanation(item.explanation ?? null));
      imported++;
    }
    db.exec('COMMIT');
  } catch (error) {
    db.exec('ROLLBACK');
    throw error;
  }
  return { imported, skipped: words.length - imported };
}

async function readJSON(req) {
  if (req.headers['content-type']?.split(';', 1)[0] !== 'application/json') throw new ApiError(415, '请发送 JSON。');
  const limit = req.url === '/api/import' ? 8 * 1024 * 1024 : 256 * 1024;
  let size = 0;
  const chunks = [];
  for await (const chunk of req.iterator({ destroyOnReturn: false })) {
    size += chunk.length;
    if (size > limit) {
      req.resume();
      throw new ApiError(413, '文件或请求过大。');
    }
    chunks.push(chunk);
  }
  try { return JSON.parse(Buffer.concat(chunks).toString('utf8')); }
  catch { throw new ApiError(400, 'JSON 格式无效。'); }
}

function reply(res, status, value) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(value === undefined ? '' : JSON.stringify(value));
}

async function handleAPI(req, res, url) {
  const { pathname, searchParams } = url;
  const method = req.method;
  if (webOrigin && req.headers.origin === webOrigin) {
    res.setHeader('Access-Control-Allow-Origin', webOrigin);
    res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, PATCH, DELETE, OPTIONS');
    res.setHeader('Vary', 'Origin');
    if (method === 'OPTIONS') return reply(res, 204);
  }
  if (authorization && !timingSafeEqual(authorization, digest(req.headers.authorization || ''))) {
    res.setHeader('WWW-Authenticate', 'Bearer');
    return reply(res, 401, { error: '访问口令无效。' });
  }
  if (pathname === '/api/words' && method === 'GET') {
    const query = key(searchParams.get('q')?.trim() || '');
    const category = searchParams.get('category') || 'all';
    const status = searchParams.get('familiarity') || 'all';
    if (status !== 'all') familiarity(status);
    const rows = db.prepare(`SELECT * FROM words WHERE instr(text_key, ?) > 0
      AND (? = 'all' OR (? = 'uncategorized' AND category_id IS NULL) OR category_id = ?)
      AND (? = 'all' OR familiarity = ?) ORDER BY date DESC, rowid DESC`).all(query, category, category, category, status, status);
    return reply(res, 200, rows.map(word));
  }
  if (pathname === '/api/words' && method === 'POST') {
    const input = object(await readJSON(req));
    const text = cleanText(input.text, 500, '单词');
    const existing = findWord.get(key(text));
    if (existing) return reply(res, 200, { created: false, word: word(existing) });
    const id = randomUUID();
    insertWord.run(id, text, key(text), new Date().toISOString(), categoryID(input.categoryID), 'unmarked', explanation(input.explanation ?? null));
    return reply(res, 201, { created: true, word: word(getWord.get(id)) });
  }
  const explainMatch = /^\/api\/words\/([0-9a-f-]{36})\/explanation$/u.exec(pathname);
  if (explainMatch && method === 'POST') return reply(res, 200, await generateExplanation(explainMatch[1]));
  const wordMatch = /^\/api\/words\/([0-9a-f-]{36})$/u.exec(pathname);
  if (wordMatch && ['PATCH', 'DELETE'].includes(method)) {
    const id = wordMatch[1];
    if (method === 'DELETE') {
      db.prepare('DELETE FROM words WHERE id = ?').run(id);
      return reply(res, 204);
    }
    const input = object(await readJSON(req));
    const row = getWord.get(id);
    if (!row) throw new ApiError(404, '单词不存在。');
    db.prepare('UPDATE words SET category_id = ?, familiarity = ?, explanation = ? WHERE id = ?').run(
      Object.hasOwn(input, 'categoryID') ? categoryID(input.categoryID) : row.category_id,
      Object.hasOwn(input, 'familiarity') ? familiarity(input.familiarity) : row.familiarity,
      Object.hasOwn(input, 'explanation') ? explanation(input.explanation) : row.explanation, id);
    return reply(res, 200, word(getWord.get(id)));
  }
  if (pathname === '/api/categories' && method === 'GET') {
    return reply(res, 200, db.prepare('SELECT id, name FROM categories ORDER BY name_key').all());
  }
  if (pathname === '/api/categories' && method === 'POST') {
    const input = object(await readJSON(req));
    const name = categoryName(input.name);
    const id = randomUUID();
    insertCategory.run(id, name, key(name));
    return reply(res, 201, { id, name });
  }
  const categoryMatch = /^\/api\/categories\/([0-9a-f-]{36})$/u.exec(pathname);
  if (categoryMatch && ['PATCH', 'DELETE'].includes(method)) {
    const id = categoryMatch[1];
    if (method === 'DELETE') {
      db.prepare('DELETE FROM categories WHERE id = ?').run(id);
      return reply(res, 204);
    }
    const input = object(await readJSON(req));
    if (!getCategory.get(id)) throw new ApiError(404, '分类不存在。');
    const name = categoryName(input.name, id);
    db.prepare('UPDATE categories SET name = ?, name_key = ? WHERE id = ?').run(name, key(name), id);
    return reply(res, 200, { id, name });
  }
  if (pathname === '/api/import' && method === 'POST') return reply(res, 200, importWordbook(await readJSON(req)));
  throw new ApiError(404, '接口不存在。');
}

const assets = new Map();
if (process.env.SERVE_WEB !== '0') {
  for (const [path, name, mime] of [
    ['/', 'index.html', 'text/html'], ['/app.js', 'app.js', 'text/javascript'], ['/style.css', 'style.css', 'text/css'],
  ]) {
    assets.set(path, [readFileSync(new URL(`../web/${name}`, import.meta.url)), `${mime}; charset=utf-8`]);
  }
}

const server = createServer(async (req, res) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('Content-Security-Policy', "default-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
  try {
    const url = new URL(req.url, 'http://localhost');
    if (req.method === 'GET' && url.pathname === '/healthz') {
      db.prepare('SELECT 1').get();
      return reply(res, 200, { ok: true });
    }
    if (url.pathname.startsWith('/api/')) return await handleAPI(req, res, url);
    const asset = assets.get(url.pathname);
    if (asset && ['GET', 'HEAD'].includes(req.method)) {
      res.writeHead(200, { 'Content-Type': asset[1], 'Cache-Control': 'no-cache' });
      return res.end(req.method === 'HEAD' ? undefined : asset[0]);
    }
    return reply(res, 404, { error: '页面不存在。' });
  } catch (error) {
    if (!(error instanceof ApiError)) console.error(error);
    if (!res.headersSent) reply(res, error.status || 500, { error: error.status ? error.message : '服务出错，请稍后重试。' });
  }
});

server.listen(Number(process.env.PORT || 8080), process.env.HOST || '0.0.0.0');
