const get = id => document.getElementById(id);
const apiBase = document.querySelector('meta[name="wordbook-api"]').content.replace(/\/$/, '');
const labels = { unmarked: '未标记', unfamiliar: '不熟悉', familiar: '熟悉' };
let token = sessionStorage.getItem('wordbook-token') || '';
let words = [];
let categories = [];
let study = [];
let studyPosition = 0;
let wordRequest = 0;
let view = 'list';

async function api(path, method = 'GET', data) {
  const headers = { Authorization: `Bearer ${token}` };
  if (data !== undefined) headers['Content-Type'] = 'application/json';
  const response = await fetch(`${apiBase}/api/${path}`, {
    method, headers, body: data === undefined ? undefined : JSON.stringify(data),
  });
  if (response.status === 204) return;
  const payload = await response.json();
  if (!response.ok) throw new Error(payload.error || `请求失败（${response.status}）`);
  return payload;
}

function message(text, error = false) {
  const output = get('message');
  output.textContent = text;
  output.classList.toggle('error', error);
  output.hidden = !text;
}

function action(control, run) {
  return async event => {
    event.preventDefault();
    if (control.disabled) return;
    control.disabled = true;
    message('');
    try { await run(); }
    catch (error) { message(error.message, true); }
    finally { control.disabled = false; }
  };
}

function submit(id, run) {
  const form = get(id);
  form.addEventListener('submit', action(form.querySelector('button[type="submit"]'), run));
}

function node(tag, text, className) {
  const element = document.createElement(tag);
  if (text) element.textContent = text;
  if (className) element.className = className;
  return element;
}

function button(text, run) {
  const item = node('button', text);
  item.type = 'button';
  item.addEventListener('click', action(item, run));
  return item;
}

function categoryOptions(select, selected, filter = false) {
  select.replaceChildren();
  if (filter) select.add(new Option('所有分类', 'all'));
  select.add(new Option('未分类', 'uncategorized'));
  for (const { name, id } of categories) select.add(new Option(name, id));
  select.value = [...select.options].some(option => option.value === selected)
    ? selected : filter ? 'all' : 'uncategorized';
}

function showWords() {
  const list = get('words');
  const open = new Set([...list.querySelectorAll('details[open]')].map(item => item.dataset.id));
  const rows = words.map(item => {
    const details = node('details', '', 'word');
    details.dataset.id = item.id;
    details.open = open.has(item.id);
    const summary = node('summary');
    summary.append(node('span', item.text, 'term'), node('span', labels[item.familiarity], 'badge'));
    const content = node('div', '', 'word-content form-stack');
    const meaning = node('textarea', '', 'meaning');
    meaning.rows = 2;
    meaning.value = item.explanation?.meanings.join('\n') || '';
    meaning.setAttribute('aria-label', `${item.text} 的释义`);
    meaning.placeholder = '每行一条释义';
    const category = node('select');
    category.setAttribute('aria-label', `${item.text} 的分类`);
    categoryOptions(category, item.categoryID);
    const status = node('select');
    status.setAttribute('aria-label', `${item.text} 的熟悉度`);
    for (const [value, label] of Object.entries(labels)) status.add(new Option(label, value));
    status.value = item.familiarity;
    const controls = node('div', '', 'row wrap');
    controls.append(category, status, button('保存修改', async () => {
      const meanings = meaning.value.split(/\r?\n/).map(line => line.trim()).filter(Boolean);
      const existing = item.explanation || { pronunciation: '', usage: '', examples: [] };
      await api(`words/${item.id}`, 'PATCH', {
        categoryID: category.value === 'uncategorized' ? null : category.value,
        familiarity: status.value,
        explanation: item.explanation || meanings.length ? { ...existing, meanings } : null,
      });
      await loadWords();
      message('已保存。');
    }), button('删除', async () => {
      if (!confirm(`删除「${item.text}」？`)) return;
      await api(`words/${item.id}`, 'DELETE');
      await loadWords();
      message('已删除。');
    }));
    if (!item.explanation) controls.prepend(button('生成 AI 释义', async () => {
      message('正在生成释义…');
      await api(`words/${item.id}/explanation`, 'POST');
      await loadWords();
      message('释义已保存。');
    }));
    content.append(meaning, controls);
    if (item.explanation?.pronunciation) content.prepend(node('div', item.explanation.pronunciation));
    if (item.explanation?.usage) content.append(node('div', item.explanation.usage, 'meaning'));
    for (const example of item.explanation?.examples ?? []) {
      content.append(node('div', `${example.sentence}\n${example.translation}`, 'meaning'));
    }
    details.append(summary, content);
    return details;
  });
  list.replaceChildren(...(rows.length ? rows : [node('p', '没有符合条件的单词。', 'empty')]));
}

async function loadWords() {
  const request = ++wordRequest;
  const params = new URLSearchParams({ q: get('query').value, category: get('category').value,
    familiarity: get('familiarity').value });
  const result = await api(`words?${params}`);
  if (request !== wordRequest) return;
  words = result;
  showWords();
}

async function loadCategories() {
  categories = await api('categories');
  categoryOptions(get('category'), get('category').value, true);
  get('categories').replaceChildren(...categories.map(item => {
    const row = node('div', '', 'row');
    const input = node('input');
    input.value = item.name;
    input.maxLength = 100;
    input.setAttribute('aria-label', `${item.name} 的分类名称`);
    row.append(input, button('改名', async () => {
      await api(`categories/${item.id}`, 'PATCH', { name: input.value });
      await refresh();
    }), button('删除', async () => {
      if (!confirm(`删除「${item.name}」分类？词条会移到未分类。`)) return;
      await api(`categories/${item.id}`, 'DELETE');
      await refresh();
    }));
    return row;
  }));
}

async function refresh() {
  await loadCategories();
  await loadWords();
}

function renderStudy() {
  const current = study[studyPosition];
  get('study-word').textContent = current?.text || (study.length ? '复习完成' : '没有可复习的单词');
  get('progress').textContent = current ? `${studyPosition + 1} / ${study.length}` : '';
  const meaning = get('study-meaning');
  meaning.textContent = current?.explanation?.meanings.join(' · ') || '还没有释义。';
  meaning.hidden = true;
  get('flip').textContent = '显示释义';
  get('study-controls').hidden = !current;
  get('restart').hidden = !!current || !study.length;
}

function startStudy() {
  study = Array.from(words);
  studyPosition = 0;
  renderStudy();
}

async function signIn() {
  await refresh();
  sessionStorage.setItem('wordbook-token', token);
  get('token').value = '';
  get('login').hidden = true;
  get('book').hidden = false;
  get('logout').hidden = false;
}

submit('login', async () => {
  token = get('token').value;
  await signIn();
});
get('logout').addEventListener('click', () => {
  sessionStorage.removeItem('wordbook-token');
  location.reload();
});
submit('add', async () => {
  const input = get('text');
  const { created } = await api('words', 'POST', { text: input.value });
  input.value = '';
  await loadWords();
  message(created ? '已收藏。' : '这个单词已收藏。');
});
submit('add-category', async () => {
  const input = get('category-name');
  await api('categories', 'POST', { name: input.value });
  input.value = '';
  await refresh();
});
submit('import', async () => {
  const input = get('file');
  const file = input.files[0];
  if (file.size > 8 * 1024 * 1024) throw new Error('请选择 8 MB 以内的 JSON 文件。');
  let payload;
  try { payload = JSON.parse(await file.text()); }
  catch { throw new Error('这个文件不是有效的 JSON。'); }
  const result = await api('import', 'POST', payload);
  input.value = '';
  await refresh();
  message(`导入 ${result.imported} 个单词，跳过 ${result.skipped} 个重复项。`);
});

let searchTimer;
const search = () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => loadWords().catch(error => message(error.message, true)), 150);
};
get('query').addEventListener('input', search);
get('category').addEventListener('change', search);
get('familiarity').addEventListener('change', search);
const tabs = [...document.querySelectorAll('[data-view]')];
for (const tab of tabs) tab.addEventListener('click', action(tab, async () => {
  const next = tab.dataset.view;
  if (view === next) return;
  if (next === 'study') await loadWords();
  get(view).hidden = true;
  view = next;
  get(view).hidden = false;
  for (const item of tabs) item.removeAttribute('aria-current');
  tab.setAttribute('aria-current', 'page');
  if (view === 'study') startStudy();
}));
get('flip').addEventListener('click', () => {
  const meaning = get('study-meaning');
  meaning.hidden = !meaning.hidden;
  get('flip').textContent = meaning.hidden ? '显示释义' : '隐藏释义';
});
get('restart').addEventListener('click', startStudy);
const ratings = [...document.querySelectorAll('[data-rate]')];
let ratingPending = false;
for (const rating of ratings) rating.addEventListener('click', action(rating, async () => {
  if (ratingPending || !study[studyPosition]) return;
  ratingPending = true;
  const other = ratings.find(item => item !== rating);
  other.disabled = true;
  try {
    await api(`words/${study[studyPosition].id}`, 'PATCH', { familiarity: rating.dataset.rate });
    studyPosition++;
    renderStudy();
    await loadWords();
  } finally {
    ratingPending = false;
    other.disabled = false;
  }
}));

if (token) signIn().catch(error => message(error.message, true));
