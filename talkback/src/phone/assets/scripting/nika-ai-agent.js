// ШІ-агент для Ніки.
// Кожен крок: агент читає екран, ШІ обирає дії, агент питає підтвердження і виконує їх.

export const manifest = {
  "id": "ai-agent",
  "name": "Nika AI",
  "version": "2.9",
  "author": "Nika",
  "description": "Виконує задачу на телефоні: ШІ читає екран і по одній дії натискає, вводить текст, прокручує й відкриває програми. Перед кожною дією питає підтвердження. Працює з Claude, Gemini, GPT, Grok, DeepSeek, Mistral, Groq, OpenRouter, власним сервісом і Vivo. Потрібен ключ вибраного сервісу.",
  "permissions": [
    "screen",
    "actions",
    "input",
    "system",
    "speech",
    "network",
    "dialogs",
    "clipboard"
  ],
  "commands": [
    {
      "id": "agentVoice",
      "title": "Задача голосом (повторно: зупинити)",
      "gesture": "twoFingerDoubleTapAndHold",
      "menu": true
    },
    {
      "id": "agent",
      "title": "Задача текстом (повторно: зупинити)",
      "gesture": "twoFingerTripleTapAndHold",
      "menu": true
    },
    {
      "id": "agentStop",
      "title": "Примусово зупинити агента",
      "gesture": "threeFingerTapAndHold",
      "menu": true
    },
    {
      "id": "createPlugin",
      "title": "Створити плагін з опису",
      "menu": true
    },
    {
      "id": "adaptFile",
      "title": "Переробити скрипт з файлу або буфера",
      "menu": true
    },
    {
      "id": "cancelPlugin",
      "title": "Скасувати створення плагіна",
      "menu": true
    },
    {
      "id": "shareScreenshot",
      "title": "Поділитися знімком екрана",
      "menu": true
    }
  ],
  "settings": [
    {
      "key": "provider",
      "type": "list",
      "title": "Штучний інтелект",
      "default": "claude",
      "options": [
        {
          "value": "claude",
          "label": "Claude (Anthropic)"
        },
        {
          "value": "gemini",
          "label": "Gemini (Google)"
        },
        {
          "value": "openai",
          "label": "GPT (OpenAI)"
        },
        {
          "value": "grok",
          "label": "Grok (xAI)"
        },
        {
          "value": "deepseek",
          "label": "DeepSeek"
        },
        {
          "value": "mistral",
          "label": "Mistral"
        },
        {
          "value": "groq",
          "label": "Groq"
        },
        {
          "value": "openrouter",
          "label": "OpenRouter (багато моделей з одним ключем)"
        },
        {
          "value": "custom",
          "label": "Свій сервіс (сумісний з OpenAI)"
        },
        {
          "value": "vivo",
          "label": "Vivo BlueLM (через акаунт NVDACN)"
        },
        {
          "value": "local",
          "label": "На телефоні, без інтернету (Gemma з «Автоматичних описів»)"
        }
      ]
    },
    {
      "key": "pluginProvider",
      "type": "list",
      "title": "ШІ для створення плагінів",
      "default": "same",
      "summary": "Окремо від агента. Наприклад, агент працює на телефоні без інтернету, а плагіни пише GPT чи Gemini з вашим ключем. Ключі вписуються в «Ключах ШІ»",
      "options": [
        {
          "value": "same",
          "label": "Той самий, що в агента"
        },
        {
          "value": "local",
          "label": "На телефоні, без інтернету (Gemma)"
        },
        {
          "value": "claude",
          "label": "Claude (Anthropic)"
        },
        {
          "value": "gemini",
          "label": "Gemini (Google)"
        },
        {
          "value": "openai",
          "label": "GPT (OpenAI)"
        },
        {
          "value": "grok",
          "label": "Grok (xAI)"
        },
        {
          "value": "deepseek",
          "label": "DeepSeek"
        },
        {
          "value": "mistral",
          "label": "Mistral"
        },
        {
          "value": "groq",
          "label": "Groq"
        },
        {
          "value": "openrouter",
          "label": "OpenRouter"
        },
        {
          "value": "custom",
          "label": "Свій сервіс (сумісний з OpenAI)"
        }
      ]
    },
    {
      "key": "confirmAll",
      "type": "switch",
      "title": "Питати підтвердження перед кожною дією",
      "default": true,
      "summary": "Якщо вимкнути, агент питатиме лише перед небезпечними діями: надсилання, оплата, видалення"
    },
    {
      "key": "voiceConfirm",
      "type": "switch",
      "title": "Підтверджувати голосом, коли задачу дано голосом",
      "default": true,
      "summary": "Скажіть «так» або «ні». Якщо відповідь не розпізнано, з’явиться вікно з кнопками"
    },
    {
      "key": "speakSteps",
      "type": "switch",
      "title": "Озвучувати кроки",
      "default": true
    },
    {
      "key": "history",
      "type": "switch",
      "title": "Пам’ятати останні задачі",
      "default": true,
      "summary": "Агент бачить 3 останні задачі й розуміє продовження"
    },
    {
      "key": "maxSteps",
      "type": "number",
      "title": "Найбільше кроків",
      "default": 30
    },
    {
      "key": "testConnection",
      "type": "button",
      "title": "Перевірити з’єднання з вибраним сервісом"
    },
    {
      "key": "claudeKey",
      "type": "text",
      "title": "Ключ: Claude",
      "summary": "Ключ створюється на console.anthropic.com"
    },
    {
      "key": "claudeModel",
      "type": "text",
      "title": "Модель: Claude",
      "default": "claude-sonnet-5-5",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "geminiKey",
      "type": "text",
      "title": "Ключ: Gemini",
      "summary": "Ключ створюється в Google AI Studio: aistudio.google.com"
    },
    {
      "key": "geminiModel",
      "type": "text",
      "title": "Модель: Gemini",
      "default": "gemini-3.8-flash",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "openaiKey",
      "type": "text",
      "title": "Ключ: GPT",
      "summary": "Ключ створюється на platform.openai.com"
    },
    {
      "key": "openaiModel",
      "type": "text",
      "title": "Модель: GPT",
      "default": "gpt-6-luna",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "grokKey",
      "type": "text",
      "title": "Ключ: Grok",
      "summary": "Ключ створюється на console.x.ai"
    },
    {
      "key": "grokModel",
      "type": "text",
      "title": "Модель: Grok",
      "default": "grok-4",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "deepseekKey",
      "type": "text",
      "title": "Ключ: DeepSeek",
      "summary": "Ключ створюється на platform.deepseek.com"
    },
    {
      "key": "deepseekModel",
      "type": "text",
      "title": "Модель: DeepSeek",
      "default": "deepseek-chat",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "mistralKey",
      "type": "text",
      "title": "Ключ: Mistral",
      "summary": "Ключ створюється на console.mistral.ai"
    },
    {
      "key": "mistralModel",
      "type": "text",
      "title": "Модель: Mistral",
      "default": "mistral-large-latest",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "groqKey",
      "type": "text",
      "title": "Ключ: Groq",
      "summary": "Ключ створюється на console.groq.com"
    },
    {
      "key": "groqModel",
      "type": "text",
      "title": "Модель: Groq",
      "default": "llama-3.3-70b-versatile",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "openrouterKey",
      "type": "text",
      "title": "Ключ: OpenRouter",
      "summary": "Ключ створюється на openrouter.ai"
    },
    {
      "key": "openrouterModel",
      "type": "text",
      "title": "Модель: OpenRouter",
      "default": "openrouter/auto",
      "summary": "Назви моделей змінюються, за потреби впишіть актуальну"
    },
    {
      "key": "customBase",
      "type": "text",
      "title": "Свій сервіс: адреса API",
      "summary": "Адреса до /chat/completions, без нього: https://api.example.com/v1"
    },
    {
      "key": "customKey",
      "type": "text",
      "title": "Свій сервіс: ключ"
    },
    {
      "key": "customModel",
      "type": "text",
      "title": "Свій сервіс: модель"
    },
    {
      "key": "nvdacnUser",
      "type": "text",
      "title": "NVDACN: логін",
      "summary": "Акаунт на nvdacn.com, потрібен для Vivo"
    },
    {
      "key": "nvdacnPass",
      "type": "text",
      "title": "NVDACN: пароль"
    },
    {
      "key": "vivoModel",
      "type": "text",
      "title": "Модель Vivo",
      "default": "BlueLM-Vision-Aid"
    }
  ]
};

// ---------------------------------------------------------------- налаштування
const PROVIDER_NAMES = {
  claude: 'Claude', gemini: 'Gemini', openai: 'GPT', grok: 'Grok', deepseek: 'DeepSeek',
  mistral: 'Mistral', groq: 'Groq', openrouter: 'OpenRouter', custom: 'свій сервіс', vivo: 'Vivo', local: 'модель на телефоні',
};
// OpenAI вимкнула ці моделі 11 грудня 2026.
const DEAD_GPT = ['gpt-5', 'gpt-5-mini', 'gpt-5-nano'];
const DEFAULT_MODELS = {
  claude: 'claude-sonnet-5-5', gemini: 'gemini-3.8-flash', openai: 'gpt-6-luna', grok: 'grok-4',
  deepseek: 'deepseek-chat', mistral: 'mistral-large-latest', groq: 'llama-3.3-70b-versatile',
  openrouter: 'openrouter/auto', vivo: 'BlueLM-Vision-Aid',
};
// Сервіси, що приймають запити у форматі OpenAI chat/completions.
const OPENAI_BASES = {
  openai: 'https://api.openai.com/v1',
  grok: 'https://api.x.ai/v1',
  deepseek: 'https://api.deepseek.com',
  mistral: 'https://api.mistral.ai/v1',
  groq: 'https://api.groq.com/openai/v1',
  openrouter: 'https://openrouter.ai/api/v1',
};

const REQUEST_TIMEOUT_MS = 60000;
const LONG_TIMEOUT_MS = 170000;
const MAX_NODES = 400;          // Ніка пам'ятає лише 500 останніх елементів екрана
const MAX_NODES_VIVO = 220;
const MAX_NODES_LOCAL = 120;  // a small model on the phone reads a shorter screen list
const MAX_DEPTH = 40;
const MAX_LABEL = 120;
const MAX_LOG = 14;
const MAX_ACTIONS_PER_STEP = 5;
const SCREEN_CHANGING = ['tap', 'long_press', 'scroll', 'back', 'home', 'recents', 'notifications', 'quick_settings', 'open_app'];
const HISTORY_KEY = 'history';
const MAX_HISTORY = 3;
const SENSITIVE_WORDS = [
  'надіслати', 'відправити', 'send', 'оплатити', 'сплатити', 'оплата', 'pay', 'buy', 'купити',
  'замовити', 'order', 'видалити', 'delete', 'remove', 'стерти', 'підтвердити', 'confirm',
  'переказ', 'transfer', 'вийти', 'sign out', 'log out', 'скинути', 'reset', 'форматувати',
];
const KNOWN_APPS = {
  whatsapp: 'com.whatsapp', telegram: 'org.telegram.messenger', viber: 'com.viber.voip',
  chrome: 'com.android.chrome', gmail: 'com.google.android.gm', youtube: 'com.google.android.youtube',
  maps: 'com.google.android.apps.maps', 'play store': 'com.android.vending',
  settings: 'com.android.settings', camera: 'com.android.camera', phone: 'com.google.android.dialer',
  messages: 'com.google.android.apps.messaging', calculator: 'com.google.android.calculator',
  clock: 'com.google.android.deskclock', contacts: 'com.google.android.contacts',
  photos: 'com.google.android.apps.photos', calendar: 'com.google.android.calendar',
};

const setting = (key, fallback) => {
  let value = backtalk.settings.get(key);
  // Version 845: a name of a model or an address may come with a line break from the clipboard.
  if (typeof value === 'string') value = value.trim();
  return value === undefined || value === null || value === '' ? fallback : value;
};
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
// ---------------------------------------------------------------- мова телефона
const PHONE_LANG = (() => {
  let tag = '';
  try { tag = String(backtalk.locale || '').toLowerCase(); } catch (e) { tag = ''; }
  if (tag.indexOf('uk') === 0) return 'uk';
  if (tag.indexOf('ru') === 0 || tag.indexOf('be') === 0) return 'ru';
  return tag ? 'en' : 'uk';
})();
const LANG_NAME = { uk: 'Ukrainian', ru: 'Russian', en: 'the phone language (English if unsure)' }[PHONE_LANG];
// Мова, якою користувач звернувся до агента (українська, російська, білоруська, польська, англійська). Фіксовані фрази
// агента є українською, російською й англійською: білоруська читається російською, польська англійською.
let LANG = PHONE_LANG;
function taskLanguage(text) {
  const t = String(text || '');
  if (/[ґєії]/i.test(t)) return 'uk';
  if (/ў/i.test(t)) return 'be';
  if (/[ąćęłńóśźż]/i.test(t)) return 'pl';
  if (/[ыэъё]/i.test(t)) return 'ru';
  // Назви на кшталт «Bluetooth» чи «Wi-Fi» стоять у будь-якій мові, тому якщо в задачі є хоч одне слово кирилицею, це не англійська.
  if (/[а-яё]/i.test(t)) return null; // кирилиця без ознак: лишаємо мову телефона (uk чи ru)
  if (/[a-z]/i.test(t)) return 'en';
  return null;
}
function applyTaskLanguage(task) {
  const found = taskLanguage(task);
  if (found === 'uk' || found === 'ru' || found === 'en') LANG = found;
  else if (found === 'be') LANG = 'ru';
  else if (found === 'pl') LANG = 'en';
  else LANG = (PHONE_LANG === 'en' ? 'uk' : PHONE_LANG);
  return found;
}
const OFF_INTENT = /(отключ|выключ|відключ|вимкн|вимик|вимкн|адключ|турн офф|turn off|switch off|disable|wyłącz|wylacz)/i;
const ON_INTENT = /(включ|увімкн|ввімкн|уключ|turn on|switch on|enable|włącz|wlacz)/i;
const TOGGLE_ROW = /^(.*?)\s+(вкл|выкл|увімк|вимк|on|off)\.?$/i;
function wantedState(task) {
  if (OFF_INTENT.test(task)) return 'off';
  if (ON_INTENT.test(task)) return 'on';
  return null;
}
function rowState(label) {
  const m = TOGGLE_ROW.exec(String(label || '').trim());
  if (!m) return null;
  return { name: m[1].trim(), on: /^(вкл|увімк|on)/i.test(m[2]) };
}
const STATE_LABEL = /^(вкл|выкл|увімк|вимк|включено|выключено|увімкнено|вимкнено|on|off|enabled|disabled)\.?$/i;
const PHRASES = [
  ["Модель відповіла не в тому форматі. Зупиняюсь. Вона написала:", "Модель ответила не в том формате. Останавливаюсь. Она написала:", "The model answered in the wrong format. Stopping. It wrote:"],
  ["Сервіс відповів, але не в потрібному форматі:", "Сервис ответил, но не в нужном формате:", "The service answered, but not in the needed format:"],
  ["З’єднання з ", "Соединение с ", "Connection to "],
  [" працює", " работает", " works"],
  ["Не вдалося: ", "Не удалось: ", "Failed: "],
  ["Помилка агента: ", "Ошибка агента: ", "Agent error: "],
  ["Помилка: ", "Ошибка: ", "Error: "],
  ["У цій збірці Ніки немає голосового вводу. Введіть задачу текстом.", "В этой сборке Ники нет голосового ввода. Введите задачу текстом.", "This Nika build has no voice input. Type the task."],
  ["У цій збірці Ніки немає голосового вводу", "В этой сборке Ники нет голосового ввода", "This Nika build has no voice input"],
  ["Голосовий ввід не вдався: ", "Голосовой ввод не удался: ", "Voice input failed: "],
  [". Введіть задачу текстом.", ". Введите задачу текстом.", ". Type the task."],
  ["Не почув. Введіть задачу текстом.", "Не расслышал. Введите задачу текстом.", "I did not hear. Type the task."],
  ["Слухаю задачу", "Слушаю задачу", "Listening for the task"],
  ["Зрозумів: ", "Понял: ", "Understood: "],
  ["Що зробити на телефоні?", "Что сделать на телефоне?", "What to do on the phone?"],
  ["Продиктуйте або введіть задачу", "Продиктуйте или введите задачу", "Say or type the task"],
  ["Агента примусово зупинено", "Агент принудительно остановлен", "Agent was force stopped"],
  ["Агент не працював", "Агент не работал", "The agent was not running"],
  ["Зупиняю", "Останавливаю", "Stopping"],
  ["Зупинено", "Остановлено", "Stopped"],
  [" у «", " в «", " into «"],
  ["Прокрутити вгору", "Прокрутить вверх", "Scroll up"],
  ["Прокрутити вниз", "Прокрутить вниз", "Scroll down"],
  ["Дія: назад", "Действие: назад", "Action: back"],
  ["Починаю", "Начинаю", "Starting"],
  ["Ви двічі відмовились. Зупиняюсь.", "Вы дважды отказались. Останавливаюсь.", "You declined twice. Stopping."],
  ["Досягнуто ліміту кроків.", "Достигнут лимит шагов.", "Step limit reached."],
  ["Не зрозумів відповідь", "Не понял ответ", "I did not understand the answer"],
  [" Скажіть так або ні.", " Скажите да или нет.", " Say yes or no."],
  ["Підтвердити дію", "Подтвердить действие", "Confirm the action"],
  ["Відкрити нещодавні програми", "Открыть недавние приложения", "Open recent apps"],
  ["Відкрити швидкі налаштування", "Открыть быстрые настройки", "Open quick settings"],
  ["Відкрити сповіщення", "Открыть уведомления", "Open notifications"],
  ["Відкрити програму ", "Открыть приложение ", "Open app "],
  ["На головний екран", "На главный экран", "Go to the home screen"],
  ["Довго натиснути ", "Долго нажать ", "Long press "],
  ["Натиснути ", "Нажать ", "Tap "],
  ["Ввести текст ", "Ввести текст ", "Type text "],
  ["Прокрутити ", "Прокрутить ", "Scroll "],
  ["елемент ", "элемент ", "item "],
  ["Питання", "Вопрос", "Question"],
  ["Відповідь", "Ответ", "Answer"],
  ["Не вказано ключ", "Не указан ключ", "No key set"],
  ["Не вказано модель", "Не указана модель", "No model set"],
  ["Не вказано адресу свого сервісу", "Не указан адрес своего сервиса", "No address of your own service"],
  ["Не вказано логін і пароль NVDACN", "Не указаны логин и пароль NVDACN", "NVDACN login and password are not set"],
  [" не дав відповіді", " не дал ответа", " gave no answer"],
  [": немає зв’язку (", ": нет связи (", ": no connection ("],
  [": помилка ", ": ошибка ", ": error "],
  [": відповідь не схожа на JSON. ", ": ответ не похож на JSON. ", ": the answer is not JSON. "],
  ["Невідомий сервіс: ", "Неизвестный сервис: ", "Unknown service: "],
  ["відмовлено", "отказано", "refused"],
  ["невідома помилка", "неизвестная ошибка", "unknown error"],
  [" (код ", " (код ", " (code "],
];
const PHRASES_LONGEST_FIRST = PHRASES.slice().sort((a, b) => b[0].length - a[0].length);
const L = (text) => {
  let out = String(text === undefined || text === null ? '' : text);
  if (LANG === 'uk') return out;
  const col = LANG === 'ru' ? 1 : 2;
  for (const row of PHRASES_LONGEST_FIRST) out = out.split(row[0]).join(row[col]);
  return out;
};

const lower = (text) => String(text === undefined || text === null ? '' : text).toLowerCase();
const clip = (text, limit) => {
  const flat = String(text === undefined || text === null ? '' : text).replace(/\s+/g, ' ').trim();
  return flat.length > limit ? flat.slice(0, limit - 1) + '…' : flat;
};
const say = (text, interrupt) => {
  try { backtalk.speak(L(text), { interrupt: interrupt !== false }); } catch (e) { /* без озвучення */ }
};
const T = (text) => { try { return backtalk._(text); } catch (e) { return text; } };

const state = { running: false, stop: false, plan: '', log: [], voice: false, gen: 0 };
let tokenBoost = false;

// ---------------------------------------------------------------- читання екрана
async function readScreen(limit) {
  const root = backtalk.screen.root();
  if (!root) return null;
  const entries = [];   // { node, line }
  const lines = [];
  let visited = 0;
  const stack = [{ node: root, depth: 0 }];
  while (stack.length > 0 && visited < limit + 20 && entries.length < limit) {
    const { node, depth } = stack.pop();
    visited += 1;
    if (visited % 40 === 0) await sleep(0);   // на один виклик 2 секунди на один виклик
    if (node.visible === false) continue;
    const label = clip(node.text || node.contentDescription || node.hint || node.stateDescription || '', MAX_LABEL);
    const flags = [];
    if (node.clickable) flags.push('tap');
    if (node.longClickable) flags.push('long');
    if (node.editable) flags.push('edit');
    if (node.scrollable) flags.push('scroll');
    if (node.checkable) flags.push(node.checked ? 'checked' : 'unchecked');
    if (node.enabled === false) flags.push('disabled');
    if (node.focused) flags.push('focused');
    if (node.password) flags.push('password');
    if (label || flags.length > 0) {
      const index = entries.length;
      const shortClass = String(node.className || '').split('.').pop();
      const indent = '  '.repeat(Math.min(depth, 6));
      const line = indent + '[' + index + '] ' + shortClass + (label ? ' "' + label + '"' : '')
        + (flags.length ? ' (' + flags.join(', ') + ')' : '');
      entries.push({ node, label, line });
      lines.push(line);
    }
    if (depth >= MAX_DEPTH) continue;
    let kids = node.children;
    if (typeof kids === 'function') kids = kids.call(node);
    if (!Array.isArray(kids)) {
      kids = [];
      const count = node.childCount || 0;
      for (let i = 0; i < count && i < 100; i += 1) {
        const kid = node.child(i);
        if (kid) kids.push(kid);
      }
    }
    for (let i = kids.length - 1; i >= 0; i -= 1) stack.push({ node: kids[i], depth: depth + 1 });
  }
  const app = backtalk.app || {};
  return { entries, text: lines.join('\n'), app: (app.package || '?') + (app.activity ? ' / ' + app.activity : '') };
}

function signature(screen) {
  if (!screen) return 'none';
  let hash = 0;
  const text = screen.text;
  for (let i = 0; i < text.length; i += 1) hash = (hash * 31 + text.charCodeAt(i)) | 0;
  return screen.entries.length + ':' + hash;
}

async function settle(before) {
  await sleep(500);
  let last = null;
  let stable = 0;
  const started = Date.now();
  while (Date.now() - started < 3500) {
    let screen = null;
    try { screen = await readScreen(120); } catch (e) { screen = null; }
    const now = signature(screen);
    if (now === last) stable += 1; else stable = 0;
    last = now;
    if (stable >= 1 && now !== before) return;
    if (stable >= 2) return;
    await sleep(350);
  }
}

// ---------------------------------------------------------------- запити до сервісів
function uuid() {
  const hex = '0123456789abcdef';
  let out = '';
  for (let i = 0; i < 36; i += 1) {
    if (i === 8 || i === 13 || i === 18 || i === 23) out += '-';
    else if (i === 14) out += '4';
    else if (i === 19) out += hex[(Math.random() * 4) | 8];
    else out += hex[(Math.random() * 16) | 0];
  }
  return out;
}
function nonce(length) {
  const chars = 'abcdefghijklmnopqrstuvwxyz0123456789';
  let out = '';
  for (let i = 0; i < length; i += 1) out += chars[(Math.random() * chars.length) | 0];
  return out;
}

async function httpJson(url, options, what, most = 3) {
  let response = null;
  let raw = '';
  // Version 836: a whole plugin is written longer than a short answer.
  const long = tokenBoost;
  for (let attempt = 1; attempt <= most; attempt += 1) {
    try {
      response = await fetch(url, Object.assign({ timeout: long ? LONG_TIMEOUT_MS : REQUEST_TIMEOUT_MS }, options));
      raw = await response.text();
    } catch (e) {
      if (attempt === 3 || (long && attempt === 2)) throw new Error(what + ': немає зв’язку (' + (e && e.message ? e.message : e) + ')');
      await sleep(1500 * attempt);
      continue;
    }
    if (response.status === 429 || response.status >= 500) {
      if (attempt >= most) break;
      await sleep(2000 * attempt);
      continue;
    }
    break;
  }
  if (response === null) throw new Error(what + ': немає зв\u2019язку');
  let parsed = null;
  try { parsed = JSON.parse(raw); } catch (e) { parsed = null; }
  if (!response.ok) {
    let detail = '';
    if (parsed && parsed.error) detail = typeof parsed.error === 'string' ? parsed.error : (parsed.error.message || JSON.stringify(parsed.error));
    else if (parsed && parsed.msg) detail = parsed.msg;
    else detail = clip(raw, 200);
    const failed = new Error(what + ': помилка ' + response.status + '. ' + clip(detail, 300));
    failed.status = response.status;
    throw failed;
  }
  if (parsed === null) throw new Error(what + ': відповідь не схожа на JSON. ' + clip(raw, 200));
  return parsed;
}

const GEMINI_SPARE = ['gemini-3.6-flash', 'gemini-3.5-flash-lite'];
function geminiAsk(model, key, system, user, most) {
  return httpJson('https://generativelanguage.googleapis.com/v1beta/models/' + encodeURIComponent(model) + ':generateContent', {
    method: 'POST',
    headers: { 'content-type': 'application/json', 'x-goog-api-key': key },
    body: JSON.stringify({
      systemInstruction: { parts: [{ text: system }] },
      contents: [{ role: 'user', parts: [{ text: user }] }],
      generationConfig: { temperature: 0, responseMimeType: 'application/json' },
    }),
  }, 'Gemini', most);
}

const PROVIDERS = {
  // The model that is installed on the phone (the same one as in the automatic descriptions). No network.
  async local(system, user) {
    if (!backtalk.ai || !backtalk.ai.available()) {
      throw new Error('На телефоні немає моделі. Завантажте її в налаштуваннях автоматичних описів');
    }
    const reply = await backtalk.ai.ask(system, user);
    if (!reply) throw new Error('Модель на телефоні не дала відповіді');
    return String(reply);
  },
  async claude(system, user) {
    const key = setting('claudeKey', '');
    if (!key) throw new Error('Не вказано ключ Claude');
    const data = await httpJson('https://api.anthropic.com/v1/messages', {
      method: 'POST',
      headers: { 'content-type': 'application/json', 'x-api-key': key, 'anthropic-version': '2023-06-01' },
      body: JSON.stringify({
        model: setting('claudeModel', DEFAULT_MODELS.claude), max_tokens: tokenBoost ? 8000 : 1500, system,
        messages: [{ role: 'user', content: user }],
      }),
    }, 'Claude');
    const parts = (data.content || []).filter((p) => p.type === 'text').map((p) => p.text);
    return parts.join('\n');
  },
  async gemini(system, user) {
    const key = setting('geminiKey', '');
    if (!key) throw new Error('Не вказано ключ Gemini');
    const model = setting('geminiModel', DEFAULT_MODELS.gemini);
    // Version 846: a busy model (503) or its limit (429) says nothing about the others: the next ones are asked, once each.
    const models = [model].concat(GEMINI_SPARE.filter((m) => m !== model));
    let data = null;
    let first = null;
    for (const m of models) {
      try {
        data = await geminiAsk(m, key, system, user, first === null ? 3 : 1);
        break;
      } catch (e) {
        if (first === null) first = e;
        const code = (first && first.status) || 0;
        if (code !== 429 && code < 500) break;
      }
    }
    if (data === null) throw first;
    const candidate = (data.candidates || [])[0];
    if (!candidate || !candidate.content) throw new Error('Gemini не дав відповіді' + (data.promptFeedback ? ': ' + JSON.stringify(data.promptFeedback) : ''));
    return (candidate.content.parts || []).map((p) => p.text || '').join('\n');
  },
  async openaiLike(id, system, user) {
    const custom = id === 'custom';
    const base = String(custom ? setting('customBase', '') : OPENAI_BASES[id]).replace(/\/+$/, '');
    const key = setting(id + 'Key', '');
    let model = setting(id + 'Model', DEFAULT_MODELS[id] || '');
    if (id === 'openai' && DEAD_GPT.includes(String(model).trim().toLowerCase())) model = DEFAULT_MODELS.openai;
    if (!base) throw new Error('Не вказано адресу свого сервісу');
    if (!key) throw new Error('Не вказано ключ: ' + PROVIDER_NAMES[id]);
    if (!model) throw new Error('Не вказано модель: ' + PROVIDER_NAMES[id]);
    const data = await httpJson(base + '/chat/completions', {
      method: 'POST',
      headers: { 'content-type': 'application/json', authorization: 'Bearer ' + key },
      body: JSON.stringify({
        model,
        messages: [{ role: 'system', content: system }, { role: 'user', content: user }],
      }),
    }, PROVIDER_NAMES[id]);
    const choice = (data.choices || [])[0];
    if (!choice || !choice.message) throw new Error(PROVIDER_NAMES[id] + ' не дав відповіді');
    const content = choice.message.content;
    return Array.isArray(content) ? content.map((p) => p.text || '').join('\n') : String(content || '');
  },
  async vivo(system, user) {
    const account = setting('nvdacnUser', '');
    const password = setting('nvdacnPass', '');
    if (!account || !password) throw new Error('Не вказано логін і пароль NVDACN');
    const appId = '3046775094';
    const uri = '/vivogpt/completions';
    const requestId = uuid();
    const timestamp = String(Math.floor(Date.now() / 1000));
    const nonceText = nonce(8);
    const signed = 'x-ai-gateway-app-id:' + appId + '\nx-ai-gateway-timestamp:' + timestamp + '\nx-ai-gateway-nonce:' + nonceText;
    const signing = 'POST\n' + uri + '\nrequestId=' + requestId + '\n' + appId + '\n' + timestamp + '\n' + signed;
    const signUrl = 'https://nvdacn.com/api/?user=' + encodeURIComponent(account) + '&pass=' + encodeURIComponent(password)
      + '&name=vivo&action=signature';
    const signResult = await httpJson(signUrl, {
      method: 'POST', headers: { 'content-type': 'text/plain' }, body: signing, timeout: 8000,
    }, 'NVDACN');
    if (signResult.code !== 200 || !signResult.data) {
      throw new Error('NVDACN: ' + (typeof signResult.data === 'string' ? signResult.data : 'відмовлено') + ' (код ' + signResult.code + ')');
    }
    const data = await httpJson('https://api-ai.vivo.com.cn' + uri + '?requestId=' + requestId, {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        'X-AI-GATEWAY-APP-ID': appId,
        'X-AI-GATEWAY-TIMESTAMP': timestamp,
        'X-AI-GATEWAY-NONCE': nonceText,
        'X-AI-GATEWAY-SIGNED-HEADERS': 'x-ai-gateway-app-id;x-ai-gateway-timestamp;x-ai-gateway-nonce',
        'X-AI-GATEWAY-SIGNATURE': String(signResult.data),
      },
      body: JSON.stringify({
        model: setting('vivoModel', DEFAULT_MODELS.vivo),
        sessionId: uuid(),
        provider: 'vivo',
        messages: [{ role: 'user', content: system + '\n\n' + user, contentType: 'text' }],
        extra: { temperature: 0, max_tokens: tokenBoost ? 4000 : 1024 },
      }),
    }, 'Vivo');
    if (data.code !== undefined && data.code !== 0) throw new Error('Vivo: ' + (data.msg || 'невідома помилка') + ' (код ' + data.code + ')');
    const content = data.data && data.data.content;
    if (!content) throw new Error('Vivo не дав відповіді');
    return String(content);
  },
};

// Version 843: the services of "AI keys" are asked one after another, each with all its keys.
async function askModel(system, user, forced) {
  const id = String(forced || setting('provider', 'claude'));
  let list = [id];
  if (id !== 'local' && !forced) {
    try { list = backtalk.ai.services(); } catch (e) { list = [id]; }
    if (!list.length) list = [id];
  }
  let first = null;
  for (const service of list) {
    for (let attempt = 0; attempt < 10; attempt += 1) {
      try {
        return await askService(service, system, user);
      } catch (e) {
        if (first === null) first = e;
        const code = (e && e.status) || 0;
        if (!code) throw first;
        const aboutKey = code === 400 || code === 401 || code === 402 || code === 403 || code === 429;
        let more = false;
        if (aboutKey) { try { more = backtalk.ai.refused(service, code); } catch (x) { more = false; } }
        if (!more) break;
      }
    }
  }
  throw first;
}
function askService(id, system, user) {
  if (id === 'claude' || id === 'gemini' || id === 'vivo' || id === 'local') return PROVIDERS[id](system, user);
  if (id === 'custom' || OPENAI_BASES[id]) return PROVIDERS.openaiLike(id, system, user);
  throw new Error('Невідомий сервіс: ' + id);
}

// ---------------------------------------------------------------- промпт і розбір відповіді
const SYSTEM_PROMPT = [
  'You operate an Android phone for a blind user through its accessibility tree. Each step you receive the task, your plan, a log of earlier actions and the current screen as a numbered list of elements.',
  'The user may write the task in Ukrainian, Russian, Belarusian, Polish or English. Write "say", "what", "summary" and "question" in the SAME language as the task text, even if the phone language is different (the phone language is ' + LANG_NAME + ', use it only if the task language is unclear). Never answer in a language the task is not written in.',
  'Answer ONLY with one JSON object, no other text, no code fences:',
  '{"plan": "<your short plan, updated each step>", "say": "<one short sentence for the user, in the user language, telling what you do now>", "actions": [ ... ]}',
  'Each action is an object with "tool" and its arguments. Tools:',
  '- {"tool":"tap","index":N}  press element N',
  '- {"tool":"long_press","index":N}',
  '- {"tool":"type_text","index":N,"text":"...","append":false}  set the text of the edit field N (replaces the text unless append is true)',
  '- {"tool":"scroll","index":N,"direction":"down"|"up"}  scroll element N (omit index to scroll the first scrollable element)',
  '- {"tool":"back"}, {"tool":"home"}, {"tool":"recents"}, {"tool":"notifications"}, {"tool":"quick_settings"}',
  '- {"tool":"open_app","package":"com.example.app"}  open an app by its package name',
  '- {"tool":"wait","ms":1000}',
  '- {"tool":"ask_user","question":"..."}  ask the user when you need a choice or information; the answer comes back in the log',
  '- {"tool":"finish","summary":"..."}  the task is done or cannot be done; summary is a short sentence in the user language',
  'Rules:',
  '1. Give 1 to ' + MAX_ACTIONS_PER_STEP + ' actions. Use several only when the screen will not change between them. After a tap that changes the screen give no more actions in that step.',
  '2. Use only element numbers from the current screen list. Numbers change every step.',
  '3. Flags in brackets: tap = clickable, edit = text field, scroll = scrollable, long = long-clickable. Text in quotes is the element label.',
  '4. If the screen did not change after your action, do not repeat it: try another element, scroll, or ask the user.',
  '5. Never enter passwords, card numbers or codes yourself: use ask_user. Never invent data.',
  '6. Finish with "finish" only when the screen confirms the task is done. Everything you say is in the language of the task.',
  '6a. As soon as the screen confirms that the task is done, call "finish" at once. Never ask the user whether to undo, turn back on, repeat or check an action that is already done. Do the task exactly as asked, nothing more.',
  '6b. A label such as "On", "Off", "ВКЛ", "Вкл.", "Выкл." or "Увімк." next to a switch is its CURRENT STATE, not a button to press. If the switch already has the state the task asks for, the task is done: call "finish" and do not press it again.',
  '6c. For the home screen use the "home" tool, and to go back use the "back" tool; never look for such buttons on the screen. If after "home" the screen shows the home screen (the launcher with app icons), the task is done: call "finish".',
  '6d. Before every step compare the screen with the task and the log. If the last action was done and the screen shows its result, call "finish". Never repeat an action that was already done unless the screen clearly did not change.',
  '8. Every tap, long_press, type_text, scroll and open_app action MUST have a "what" field: a short phrase in the user language that names what the user gets, as an infinitive, for example "Увімкнути Bluetooth", "Вимкнути Wi-Fi", "Відкрити налаштування", "Натиснути кнопку Надіслати". Name the setting, feature or button by its meaning. NEVER write element numbers, the word "element" or only a bare label such as "Вкл.". The phone asks the user "what?" before the action, so it must make sense without seeing the screen.',
  '9. "say" tells in the user language what you are doing in words of the task (for example "Вмикаю Bluetooth"), never "tap element 14".',
  '10. "summary" of "finish" must name the thing and its result, then say that the task is done, in the user language, for example "Bluetooth увімкнено. Завдання виконано." or "Wi-Fi вимкнено. Завдання виконано." If the task could not be done, say what exactly did not work.',
  '7. Known package names: ' + Object.keys(KNOWN_APPS).map((name) => name + '=' + KNOWN_APPS[name]).join(', ') + '.',
].join('\n');

function buildUserText(task, screen, step, maxSteps, history) {
  const parts = [];
  parts.push('Task: ' + task);
  if (history.length) parts.push('Earlier tasks (newest last):\n' + history.map((h) => '- ' + h).join('\n'));
  parts.push('Step ' + step + ' of at most ' + maxSteps + '.');
  parts.push('Your plan so far: ' + (state.plan || 'none yet'));
  parts.push('Log of recent actions:\n' + (state.log.length ? state.log.slice(-MAX_LOG).join('\n') : 'none yet'));
  parts.push('Front app: ' + (screen ? screen.app : 'unknown'));
  parts.push('Screen:\n' + (screen && screen.text ? screen.text : '(empty, the screen could not be read)'));
  return parts.join('\n\n');
}

function tryParse(chunk) {
  const variants = [chunk];
  const fixed = chunk
    .replace(/[\u201c\u201d\u201e\u00ab\u00bb]/g, '"')
    .replace(/[\u2018\u2019]/g, "'")
    .replace(/,\s*([}\]])/g, '$1');
  variants.push(fixed);
  for (const v of variants) {
    try { return JSON.parse(v); } catch (e) { /* next */ }
  }
  return null;
}

function balancedAt(body, start) {
  const open = body[start];
  const close = open === '{' ? '}' : ']';
  let depth = 0;
  let inString = false;
  let escaped = false;
  for (let i = start; i < body.length; i += 1) {
    const ch = body[i];
    if (inString) {
      if (escaped) escaped = false;
      else if (ch === '\\') escaped = true;
      else if (ch === '"') inString = false;
      continue;
    }
    if (ch === '"') inString = true;
    else if (ch === open) depth += 1;
    else if (ch === close) {
      depth -= 1;
      if (depth === 0) return body.slice(start, i + 1);
    }
  }
  return null;
}

function extractJson(text) {
  const body = String(text || '').replace(/```(?:json)?/gi, ' ').trim();
  let fallback = null;
  for (let i = 0; i < body.length; i += 1) {
    if (body[i] !== '{' && body[i] !== '[') continue;
    const chunk = balancedAt(body, i);
    if (!chunk) continue;
    let parsed = tryParse(chunk);
    if (Array.isArray(parsed)) parsed = { actions: parsed };
    if (parsed && typeof parsed === 'object') {
      if (Array.isArray(parsed.actions)) return parsed;
      if (!fallback && typeof parsed.tool === 'string') fallback = { actions: [parsed] };
    }
  }
  return fallback;
}

// ---------------------------------------------------------------- голос
const YES_WORDS = ['так', 'да', 'yes', 'yeah', 'ok', 'окей', 'добре', 'давай', 'виконуй', 'виконати', 'підтверджую', 'звісно', 'ага', 'угу', 'згоден'];
const NO_WORDS = ['ні', 'нет', 'no', 'не', 'стоп', 'stop', 'відміна', 'скасувати', 'зупинись', 'відмінити', 'неа'];

const voiceAvailable = () => !!(backtalk.voice && typeof backtalk.voice.listen === 'function');

function beep() {
  try { backtalk.playTone(880, 120); } catch (e) { /* без звуку */ }
}

// Нічого не слухаємо, поки Ніка ще говорить: інакше розпізнавач почує її голос.
const speechPause = (text) => Math.min(700 + 60 * String(text || '').length, 6000);

async function listen(prompt, seconds) {
  if (!voiceAvailable()) throw new Error('У цій збірці Ніки немає голосового вводу');
  if (prompt) {
    say(prompt);
    await sleep(speechPause(prompt));
  }
  beep();
  await sleep(150);
  const heard = await backtalk.voice.listen({ seconds });
  return heard ? String(heard).trim() : null;
}

function answerOf(text) {
  const words = lower(text).split(/[^\p{L}]+/u).filter(Boolean);
  const yes = words.some((w) => YES_WORDS.includes(w));
  const no = words.some((w) => NO_WORDS.includes(w));
  if (yes && !no) return true;
  if (no && !yes) return false;
  return null;
}

// ---------------------------------------------------------------- підтвердження і виконання дій
function labelOf(entry) { return entry ? entry.label : ''; }

function describe(call, screen) {
  // The model names what the action means for the user ("Увімкнути Bluetooth"); a bare label or an element number is the last resort.
  if (typeof call.what === 'string' && call.what.trim().length > 1 && call.tool !== 'finish') {
    return clip(call.what.trim().replace(/[?.!]+$/, ''), 120);
  }
  const entry = screen && call.index !== undefined ? screen.entries[call.index] : null;
  const name = labelOf(entry);
  const target = name ? '«' + name + '»' : (call.index !== undefined ? 'елемент ' + call.index : '');
  switch (call.tool) {
    case 'tap': return 'Натиснути ' + target;
    case 'long_press': return 'Довго натиснути ' + target;
    case 'type_text': return 'Ввести текст «' + clip(call.text, 80) + '»' + (target ? ' у ' + target : '');
    case 'scroll': return (call.direction === 'up' ? 'Прокрутити вгору' : 'Прокрутити вниз');
    case 'back': return 'Дія: назад';
    case 'home': return 'На головний екран';
    case 'recents': return 'Відкрити нещодавні програми';
    case 'notifications': return 'Відкрити сповіщення';
    case 'quick_settings': return 'Відкрити швидкі налаштування';
    case 'open_app': return 'Відкрити програму ' + clip(call.package, 60);
    default: return call.tool;
  }
}

function needsConfirmation(call, screen) {
  if (call.tool === 'wait' || call.tool === 'finish' || call.tool === 'ask_user') return false;
  if (setting('confirmAll', true)) return true;
  const entry = screen && call.index !== undefined ? screen.entries[call.index] : null;
  const text = lower(labelOf(entry) + ' ' + (call.text || '') + ' ' + (call.package || ''));
  return SENSITIVE_WORDS.some((word) => text.includes(word));
}

async function confirmCall(call, screen) {
  const question = describe(call, screen) + '?';
  if (state.voice && setting('voiceConfirm', true) && voiceAvailable()) {
    try {
      const heard = await listen(question + ' Скажіть так або ні.', 6);
      const verdict = heard ? answerOf(heard) : null;
      if (verdict !== null) return verdict;
      say('Не зрозумів відповідь');
    } catch (e) {
      console.warn('Voice confirmation failed: ' + (e && e.message ? e.message : e));
    }
  } else {
    say(question);
  }
  const ok = await backtalk.ui.confirm(L(question), { title: L('Підтвердити дію'), ok: { uk: 'Так', ru: 'Да', en: 'Yes' }[LANG], cancel: { uk: 'Ні', ru: 'Нет', en: 'No' }[LANG] });
  await sleep(400);   // діалог закривається, екран застосунку знову активний
  return ok === true;
}

function clickableAncestor(node) {
  let current = node;
  for (let i = 0; i < 4 && current; i += 1) {
    if (current.clickable) return current;
    let up = current.parent;
    if (typeof up === 'function') up = up.call(current);
    current = up;
  }
  return node;
}

async function performCall(call, screen) {
  const entries = screen ? screen.entries : [];
  const entry = call.index !== undefined ? entries[call.index] : null;
  const needsNode = ['tap', 'long_press', 'type_text'].includes(call.tool);
  if (needsNode && !entry) return 'failed: there is no element ' + call.index;
  switch (call.tool) {
    case 'tap': {
      const node = clickableAncestor(entry.node);
      return (await node.click()) ? 'done' : 'failed: the element did not react';
    }
    case 'long_press': {
      return (await entry.node.longClick()) ? 'done' : 'failed: the element did not react';
    }
    case 'type_text': {
      let text = String(call.text === undefined ? '' : call.text);
      if (call.append && entry.node.text) text = entry.node.text + text;
      return (await entry.node.setText(text)) ? 'done' : 'failed: could not set the text';
    }
    case 'scroll': {
      let target = entry;
      if (!target) target = entries.find((item) => item.node.scrollable);
      if (!target) return 'failed: nothing to scroll';
      const forward = call.direction !== 'up' && call.direction !== 'back';
      const worked = forward ? await target.node.scrollForward() : await target.node.scrollBackward();
      return worked ? 'done' : 'failed: cannot scroll further';
    }
    case 'back': backtalk.system.back(); return 'done';
    case 'home': backtalk.system.home(); return 'done';
    case 'recents': backtalk.system.recents(); return 'done';
    case 'notifications': backtalk.system.notifications(); return 'done';
    case 'quick_settings': backtalk.system.quickSettings(); return 'done';
    case 'open_app': {
      const wanted = String(call.package || '').trim();
      const pkg = KNOWN_APPS[lower(wanted)] || wanted;
      if (!pkg) return 'failed: no package name';
      return (await backtalk.system.openApp(pkg)) ? 'done' : 'failed: the app was not found or did not open';
    }
    case 'wait': await sleep(Math.min(Math.max(Number(call.ms) || 1000, 200), 5000)); return 'done';
    default: return 'failed: unknown tool ' + call.tool;
  }
}

function addLog(text) {
  state.log.push(text);
  if (state.log.length > 40) state.log.splice(0, state.log.length - 40);
}

// ---------------------------------------------------------------- головний цикл
async function runTask(task) {
  applyTaskLanguage(task);
  state.task = String(task || '');
  const myGen = state.gen;
  const halted = () => state.stop || myGen !== state.gen;
  const maxSteps = Math.max(1, Math.min(Number(setting('maxSteps', 30)) || 30, 100));
  const history = setting('history', true) ? (backtalk.storage.get(HISTORY_KEY, []) || []) : [];
  const providerNow = String(setting('provider', 'claude'));
  const limit = providerNow === 'vivo' ? MAX_NODES_VIVO : (providerNow === 'local' ? MAX_NODES_LOCAL : MAX_NODES);
  state.plan = '';
  state.log = [];
  let outcome = 'зупинено';
  let declinedInRow = 0;
  let stateRefusals = 0;
  let badAnswers = 0;
  let idleSteps = 0;
  let lastSay = '';
  let sameSay = 0;
  for (let step = 1; step <= maxSteps; step += 1) {
    if (halted()) break;
    let screen = null;
    try { screen = await readScreen(limit); } catch (e) {
      addLog('could not read the screen: ' + (e && e.message ? e.message : e));
    }
    let reply = '';
    try {
      reply = await askModel(SYSTEM_PROMPT, buildUserText(task, screen, step, maxSteps, history));
    } catch (e) {
      say('Помилка: ' + (e && e.message ? e.message : e));
      outcome = 'помилка: ' + (e && e.message ? e.message : e);
      break;
    }
    if (halted()) break;
    const decision = extractJson(reply);
    if (!decision || !Array.isArray(decision.actions)) {
      badAnswers += 1;
      addLog('your last answer was not valid JSON with an "actions" list; answer only with the JSON object, nothing before or after it. Your answer was: ' + clip(reply, 300));
      if (badAnswers >= 3) { outcome = 'модель відповіла не в тому форматі'; say('Модель відповіла не в тому форматі. Зупиняюсь. Вона написала: ' + clip(reply, 150)); break; }
      continue;
    }
    badAnswers = 0;
    if (typeof decision.plan === 'string') state.plan = clip(decision.plan, 800);
    if (decision.say && setting('speakSteps', true)) say(clip(decision.say, 300), false);
    const before = signature(screen);
    let finished = false;
    let acted = 0;
    for (const call of decision.actions.slice(0, MAX_ACTIONS_PER_STEP)) {
      if (halted() || !call || typeof call.tool !== 'string') break;
      if (call.tool === 'finish') {
        outcome = String(call.summary || 'готово');
        say(outcome);
        state.finishedOk = true;
        finished = true;
        break;
      }
      if (call.tool === 'ask_user') {
        let answer = null;
        let asked = false;
        if (state.voice && voiceAvailable()) {
          try {
            answer = await listen(String(call.question || ''), 12);
            asked = answer !== null;
          } catch (e) {
            console.warn('Voice answer failed: ' + (e && e.message ? e.message : e));
          }
        }
        if (!asked) {
          say(String(call.question || ''));
          answer = await backtalk.ui.prompt(L(String(call.question || 'Питання')), { hint: L('Відповідь') });
          await sleep(400);
        }
        addLog('asked the user "' + clip(call.question, 200) + '" and the answer was: ' + (answer === null ? '(cancelled)' : answer));
        if (answer === null) { state.stop = true; outcome = 'ви скасували питання'; }
        break;
      }
      if (call.tool === 'tap' && screen && screen.entries[call.index]) {
        // Рядок перемикача з його станом («Bluetooth ВЫКЛ»): якщо він уже в потрібному стані, повторне натискання перемкнуло б його назад.
        const row = rowState(screen.entries[call.index].label);
        const want = wantedState(state.task);
        if (row && row.name && want && (row.on === (want === 'on'))) {
          const words = {
            uk: [row.name + (row.on ? ' вже увімкнено.' : ' вже вимкнено.') + ' Завдання виконано.'],
            ru: [row.name + (row.on ? ' уже включён.' : ' уже выключен.') + ' Задача выполнена.'],
            en: [row.name + (row.on ? ' is already on.' : ' is already off.') + ' The task is done.'],
          };
          outcome = words[LANG][0];
          addLog('step ' + step + ': "' + screen.entries[call.index].label + '" is already in the wanted state, finishing');
          say(outcome);
          state.finishedOk = true;
          finished = true;
          break;
        }
      }
      if (call.tool === 'tap' && screen && screen.entries[call.index] && !screen.entries[call.index].node.checkable
          && STATE_LABEL.test(String(screen.entries[call.index].label || '').trim())) {
        // Слово «Вкл./Выкл.» біля перемикача є його станом, а не кнопкою (слабка модель на телефоні цього не розрізняє).
        stateRefusals += 1;
        acted += 1;
        addLog('step ' + step + ': ' + describe(call, screen) + ' -> refused: "' + screen.entries[call.index].label
          + '" is only the CURRENT STATE of a switch, not a button. If the task wants exactly this state, call finish now and say so; otherwise tap the switch itself (checkable) or the row with its name.');
        if (stateRefusals >= 3) {
          outcome = 'не вдалося зрозуміти стан перемикача';
          say(({ uk: 'Не вдалося зрозуміти стан перемикача. Зупиняюсь.', ru: 'Не удалось понять состояние переключателя. Останавливаюсь.', en: 'I could not tell the state of the switch. Stopping.' })[LANG]);
          finished = true;
        }
        break;
      }
      if (needsConfirmation(call, screen)) {
        const allowed = await confirmCall(call, screen);
        if (!allowed) {
          declinedInRow += 1;
          addLog('the user declined: ' + describe(call, screen));
          break;
        }
        declinedInRow = 0;
      }
      let result = '';
      try { result = await performCall(call, screen); } catch (e) { result = 'failed: ' + (e && e.message ? e.message : e); }
      addLog('step ' + step + ': ' + describe(call, screen) + ' -> ' + result);
      if (call.tool !== 'wait') acted += 1;
      if (result !== 'done') break;
      if (SCREEN_CHANGING.includes(call.tool)) {
        // Екран змінився: наступні дії цього кроку вже не відповідають номерам, модель отримає новий екран.
        await settle(before);
        break;
      }
      await sleep(300);   // введення тексту й очікування не міняють номерів елементів
    }
    if (finished) break;
    // Захист від зациклення: модель кілька разів поспіль лише говорить те саме й нічого не робить (так було з «Bluetooth уже включен»).
    const saidNow = String(decision.say || '').trim().toLowerCase();
    if (saidNow && saidNow === lastSay) sameSay += 1; else sameSay = 0;
    lastSay = saidNow;
    if (acted === 0 && declinedInRow === 0) idleSteps += 1; else idleSteps = 0;
    if (idleSteps >= 2 || sameSay >= 2) {
      const said = String(decision.say || '').trim();
      // Це не підтверджений результат: слабка модель може помилятися, тому «Завдання виконано» тут не кажемо.
      outcome = said || 'модель більше не пропонує дій';
      say((said ? said + ' ' : '') + ({ uk: 'Модель більше не пропонує дій. Зупиняюсь. Перевірте результат самі.', ru: 'Модель больше не предлагает действий. Останавливаюсь. Проверьте результат сами.', en: 'The model proposes no more actions. Stopping. Please check the result yourself.' })[LANG]);
      state.finishedOk = false;
      break;
    }
    if (declinedInRow >= 2) { outcome = 'ви двічі відхилили дії'; say('Ви двічі відмовились. Зупиняюсь.'); break; }
    if (step === maxSteps) { outcome = 'досягнуто ліміту кроків'; say('Досягнуто ліміту кроків.'); }
  }
  if (setting('history', true)) {
    const saved = backtalk.storage.get(HISTORY_KEY, []) || [];
    saved.push(clip(task, 200) + ' → ' + clip(outcome, 200));
    backtalk.storage.set(HISTORY_KEY, saved.slice(-MAX_HISTORY));
  }
  return outcome;
}

async function askTask(byVoice) {
  if (byVoice) {
    if (!voiceAvailable()) {
      say('У цій збірці Ніки немає голосового вводу. Введіть задачу текстом.');
    } else {
      try {
        const heard = await listen('Слухаю задачу', 15);
        if (heard) {
          state.voice = true;
          say('Зрозумів: ' + clip(heard, 200), true);
          await sleep(speechPause('Зрозумів: ' + clip(heard, 200)));
          return heard;
        }
        say('Не почув. Введіть задачу текстом.');
      } catch (e) {
        say('Голосовий ввід не вдався: ' + (e && e.message ? e.message : e) + '. Введіть задачу текстом.');
      }
    }
  }
  const typed = await backtalk.ui.prompt(L('Що зробити на телефоні?'), { hint: L('Продиктуйте або введіть задачу') });
  await sleep(400);
  return typed;
}

// Після виконаної задачі: «Дію виконано. Продовжимо чи ні?» Відповідь голосом або текстом.
async function askContinue() {
  const question = 'Дію виконано. Продовжимо чи ні?';
  if (state.voice && voiceAvailable()) {
    for (let tries = 0; tries < 2; tries += 1) {
      try {
        const heard = await listen(tries === 0 ? question : 'Скажіть так або ні', 8);
        const verdict = heard ? answerOf(heard) : null;
        if (verdict !== null) return verdict;
      } catch (e) {
        console.warn('Voice answer failed: ' + (e && e.message ? e.message : e));
        break;
      }
    }
  }
  say(question);
  const ok = await backtalk.ui.confirm(L(question));
  await sleep(400);
  return !!ok;
}

async function askNext() {
  const question = 'Що робити далі?';
  if (state.voice && voiceAvailable()) {
    try {
      const heard = await listen(question, 15);
      if (heard) {
        say('Зрозумів: ' + clip(heard, 200), true);
        await sleep(speechPause('Зрозумів: ' + clip(heard, 200)));
        return heard;
      }
    } catch (e) {
      console.warn('Voice answer failed: ' + (e && e.message ? e.message : e));
    }
  }
  say(question);
  const typed = await backtalk.ui.prompt(L(question), { hint: L('Продиктуйте або введіть задачу') });
  await sleep(400);
  return typed;
}

async function startAgent(byVoice) {
  const myGen = state.gen;
  try {
    state.voice = false;
    const task = await askTask(byVoice);
    if (myGen !== state.gen) return;
    if (state.stop) { say('Зупинено', true); return; }
    if (!task || !String(task).trim()) { return; }
    let current = String(task).trim();
    for (let round = 0; round < 20; round += 1) {
      say('Починаю');
      state.finishedOk = false;
      const outcome = await runTask(current);
      if (myGen !== state.gen) return;
      if (state.stop) { say('Зупинено', true); break; }
      if (!state.finishedOk) break;   // помилка, ліміт кроків або відмова вже озвучені
      const goOn = await askContinue();
      if (myGen !== state.gen) return;
      if (!goOn) break;
      const next = await askNext();
      if (myGen !== state.gen) return;
      if (state.stop || !next || !String(next).trim()) break;
      current = String(next).trim();
    }
  } catch (e) {
    say('Помилка агента: ' + (e && e.message ? e.message : e));
    console.error(e && e.stack ? e.stack : String(e));
  } finally {
    if (myGen === state.gen) {
      state.running = false;
      state.stop = false;
      state.voice = false;
    }
  }
}

// ---------------------------------------------------------------- створення плагінів
const P = (uk, ru, en) => (LANG === 'ru' ? ru : LANG === 'en' ? en : uk);
const PLUGIN_PROMPT = [
  'You write plugins for the Android screen reader Nika. A plugin is ONE JavaScript file that runs in QuickJS (modern JavaScript, async and await work). It has no require, no file system and no Java classes: everything goes through the global object "backtalk".',
  'When the user wants to adapt or convert a script from another screen reader (Jieshuo, Commentary, a Lua script, or any other), do NOT refuse just because Nika has no Java and no Lua. Work out what the original does and rewrite the same behaviour with the backtalk API below. Only the specific parts that truly need raw Android or Java that backtalk does not expose are impossible: name just those parts in the note and still write everything else.',
  'The file MUST start with: export const manifest = { ... };  The manifest holds only plain values (strings, numbers, booleans, arrays, objects): no variables, no function calls, no template strings with expressions.',
  'Manifest fields: id (required, lowercase letters, digits, dots, dashes, underscores, starts with a letter or digit), name (required), author (required, write "Nika user"), version (text, "1.0"), description (one or two sentences), apps (optional list of package names; leave it out for a plugin that works in every app), permissions (list), commands (list), settings (optional list).',
  'Permissions, ask only for what is needed: screen (read the screen, the focused item, the app in front), actions (click, type, scroll), speech (backtalk.speak, changing what is spoken), input (commands, gestures), network (fetch, https only), clipboard, system (back, home, notifications, openApp), notifications (the onNotification hook), dialogs (backtalk.ui).',
  'Commands: { id: "name", title: "Title", menu: true }. Every command must have menu: true so the user can start it from the Nika menu; a gesture can be added with gesture: "twoFingerTap" (optional). Handle it with backtalk.onCommand("name", (event) => { ... }); event.node is the focused item. A plugin with commands needs the input permission.',
  'API: backtalk.speak(text, { interrupt: true }); backtalk.onAppEnter((info) => ...) with info = { package, activity, window }; backtalk.onFocus((node, text) => ...) may return a text to say instead; backtalk.onNotification((info, text) => ...) with info = { package, title, text }, may return a text or false for silence; backtalk.screen.focused(), backtalk.screen.root(), backtalk.screen.find({ textContains: "..." }), backtalk.screen.findAll(query, limit); an item has text, contentDescription, id, className, clickable, editable, parent, children and the methods click(), longClick(), setText(text), focus(); backtalk.storage.get(key, fallback), backtalk.storage.set(key, value); backtalk.settings.get(key); await backtalk.ui.prompt(title, { hint }) gives text or null; await backtalk.ui.confirm(message) gives true or false; await backtalk.ui.alert(message); await backtalk.ui.choose(title, options); backtalk.clipboard.get(), backtalk.clipboard.set(text); backtalk.system.openApp(packageName), back(), home(), notifications(), shareScreenshot() (takes a screenshot of the whole screen and opens the system share sheet), shareScreenshot(item) (the same with the picture of only this item, for example event.node or backtalk.screen.focused(); use it when the user wants the focused element; the item must be read before the screenshot), shareScreenshot(item, { app: "com.example.app" }) (sends the picture straight to this app; item may be null for the whole screen; if the app cannot take it, the share sheet opens); fetch(url, { method, headers, body }) with https only, response.json() and response.text(); setTimeout, setInterval; backtalk.playTone(frequency, ms); backtalk.vibrate(ms).',
  'Settings, optional: { key: "name", type: "switch" | "text" | "number" | "list", title: "Title", default: value }. A script can only read them with backtalk.settings.get(key).',
  'Rules for the code: keep it short and simple; wrap risky calls in try/catch and say the error with backtalk.speak; never ask for or store passwords; never send the screen or the user data over the network unless the user asked for exactly that.',
  'Write the names, titles, descriptions and spoken texts of the plugin in the language of the user request.',
  'Answer ONLY with one JSON object, no other text, no code fences: {"code": "<the whole JavaScript file as one JSON string>", "note": "<one short sentence in the language of the user request: what the plugin does>"}',
].join('\n');

function extractPlugin(text) {
  const body = String(text || '').replace(/```(?:json|javascript|js)?/gi, ' ').trim();
  for (let i = 0; i < body.length; i += 1) {
    if (body[i] !== '{') continue;
    const chunk = balancedAt(body, i);
    if (!chunk) continue;
    const parsed = tryParse(chunk);
    if (parsed && typeof parsed.code === 'string' && parsed.code.indexOf('manifest') >= 0) {
      return { code: parsed.code.trim(), note: typeof parsed.note === 'string' ? parsed.note.trim() : '' };
    }
  }
  const at = body.indexOf('export const manifest');
  if (at >= 0) return { code: body.slice(at).trim(), note: '' };
  return null;
}

function pluginFacts(code) {
  const pick = (key) => {
    const m = new RegExp(key + '\\s*:\\s*[\'"]([^\'"]*)[\'"]').exec(code);
    return m ? m[1] : '';
  };
  const perms = /permissions\s*:\s*\[([^\]]*)\]/.exec(code);
  return {
    name: pick('name'),
    description: pick('description'),
    permissions: perms ? perms[1].replace(/['"\s]/g, '').split(',').filter(Boolean) : [],
  };
}

const PERMISSION_TEXTS = {
  screen: ['читати екран', 'читать экран', 'read the screen'],
  actions: ['натискати, вводити текст і прокручувати', 'нажимать, вводить текст и прокручивать', 'click, type and scroll'],
  speech: ['говорити і змінювати те, що вимовляється', 'говорить и менять то, что произносится', 'speak and change what is spoken'],
  input: ['команди, жести і пункти меню', 'команды, жесты и пункты меню', 'commands, gestures and menu items'],
  network: ['ходити в інтернет', 'ходить в интернет', 'use the internet'],
  clipboard: ['буфер обміну', 'буфер обмена', 'the clipboard'],
  system: ['системні дії: назад, додому, відкрити додаток', 'системные действия: назад, домой, открыть приложение', 'system actions: back, home, open an app'],
  notifications: ['читати сповіщення', 'читать уведомления', 'read notifications'],
  events: ['бачити всі події екрана', 'видеть все события экрана', 'see all screen events'],
  passwords: ['бачити текст паролів', 'видеть текст паролей', 'see password text'],
  dialogs: ['показувати вікна', 'показывать окна', 'show dialogs'],
};

async function askPluginWish(byVoice) {
  if (byVoice && voiceAvailable()) {
    try {
      const heard = await listen(P('Слухаю, який плагін створити', 'Слушаю, какой плагин создать', 'Listening, which plugin to create'), 20);
      if (heard) return heard;
    } catch (e) { /* далі текстом */ }
  }
  const typed = await backtalk.ui.prompt(P('Який плагін створити?', 'Какой плагин создать?', 'Which plugin to create?'),
    { hint: P('Опишіть своїми словами, що він має робити', 'Опишите своими словами, что он должен делать', 'Describe in your words what it should do') });
  await sleep(400);
  return typed;
}

// Version 188: the check of the manifest as Nika will read it (plain values only), and a quiet repair of a text with stray backslashes.
function manifestChunk(code) {
  const m = /export\s+const\s+manifest\s*=\s*\{/.exec(code);
  if (!m) return null;
  const start = m.index + m[0].length - 1;
  let depth = 0;
  let quote = '';
  for (let i = start; i < code.length; i += 1) {
    const ch = code[i];
    if (quote) {
      if (ch === '\\') i += 1;
      else if (ch === quote) quote = '';
      continue;
    }
    if (ch === '"' || ch === "'" || ch === '`') quote = ch;
    else if (ch === '{') depth += 1;
    else if (ch === '}') {
      depth -= 1;
      if (depth === 0) return code.slice(start, i + 1);
    }
  }
  return null;
}

function checkManifest(code) {
  const chunk = manifestChunk(code);
  if (!chunk) return P('початок файлу не схожий на manifest', 'начало файла не похоже на manifest', 'the start of the file is not a manifest');
  let obj;
  try {
    obj = (new Function('return (' + chunk + ');'))();
  } catch (e) {
    return P('manifest має бути простими значеннями: ', 'manifest должен быть простыми значениями: ', 'the manifest must be plain values: ') + (e && e.message ? e.message : e);
  }
  if (!obj || typeof obj !== 'object') return P('manifest порожній', 'manifest пустой', 'the manifest is empty');
  for (const k of ['id', 'name', 'author']) {
    if (typeof obj[k] !== 'string' || !obj[k].trim()) return P('у manifest немає поля ', 'в manifest нет поля ', 'the manifest has no field ') + k;
  }
  if (!/^[a-z0-9][a-z0-9._-]*$/.test(obj.id)) return P('id має бути з малих літер, цифр, крапок і дефісів: ', 'id должен быть из строчных букв, цифр, точек и дефисов: ', 'the id must be lowercase letters, digits, dots and dashes: ') + obj.id;
  if (obj.permissions !== undefined) {
    if (!Array.isArray(obj.permissions)) return P('permissions має бути списком', 'permissions должен быть списком', 'permissions must be a list');
    for (const p of obj.permissions) {
      if (!Object.prototype.hasOwnProperty.call(PERMISSION_TEXTS, p)) return P('невідомий дозвіл ', 'неизвестное разрешение ', 'unknown permission ') + String(p);
    }
  }
  return '';
}

function repairCode(code) {
  let t = String(code);
  if (t.indexOf('\\"') >= 0 || t.indexOf('\\n') >= 0) {
    t = t.replace(/\\"/g, '"').replace(/\\n/g, '\n').replace(/\\t/g, '\t');
  }
  return t;
}

// Version 836: the work on a plugin that can be seen, heard and cancelled.
const LOCAL_MAX_WISH = 4000;          // a longer script does not fit into the model on the phone with its answer
const LOCAL_LIMIT_MS = 5 * 60000;
const CLOUD_LIMIT_MS = 8 * 60000;
const TICK_MS = 30000;
const CLOUD_ORDER = ['gemini', 'claude', 'openai', 'grok', 'deepseek', 'openrouter', 'mistral', 'groq'];
let pluginBusy = false;
let pluginWork = null;

const pluginTitle = () => P('Створення плагіна', 'Создание плагина', 'Creating a plugin');
function showWork(name) {
  try { backtalk.plugins.progress(name); } catch (e) { /* an older Nika */ }
}
function timePassed(ms) {
  const sec = Math.round(ms / 1000);
  const min = Math.floor(sec / 60);
  const rest = sec % 60;
  const parts = [];
  if (min) parts.push(min + P(' хв', ' мин', ' min'));
  if (rest || !min) parts.push(rest + P(' с', ' с', ' s'));
  return parts.join(' ');
}
function beginWork() {
  const work = { since: Date.now(), timer: null, stop: null, stopped: null };
  work.stopped = new Promise((resolve, reject) => { work.stop = reject; });
  work.stopped.catch(() => {});
  work.timer = setInterval(() => {
    if (pluginWork !== work) { clearInterval(work.timer); return; }
    say(P('Ще створюю плагін, минуло ', 'Ещё создаю плагин, прошло ', 'Still creating the plugin, ') + timePassed(Date.now() - work.since)
      + (LANG === 'en' ? ' passed' : ''), false);
  }, TICK_MS);
  pluginWork = work;
  showWork('start');
  return work;
}
function endWork(work, name) {
  clearInterval(work.timer);
  if (pluginWork !== work) return;
  pluginWork = null;
  showWork(name);
}
function stopModel() {
  try { backtalk.ai.cancel(); } catch (e) { /* an older Nika */ }
}
// The answer of the model, or an error when the work is cancelled or takes too long.
async function askForPlugin(work, user, forced, local) {
  let limit = null;
  const late = new Promise((resolve, reject) => {
    limit = setTimeout(() => {
      if (local) stopModel();
      reject(new Error(P('відповіді немає надто довго', 'ответа нет слишком долго', 'there is no answer for too long')));
    }, local ? LOCAL_LIMIT_MS : CLOUD_LIMIT_MS);
  });
  tokenBoost = true;
  try {
    return await Promise.race([askModel(PLUGIN_PROMPT, user, forced), work.stopped, late]);
  } finally {
    tokenBoost = false;
    clearTimeout(limit);
  }
}
async function tellPlugin(text) {
  await backtalk.ui.alert(text, { title: pluginTitle() });
}
// The model on the phone did not manage. Offers a service whose key is set; returns its id, or an empty string.
async function offerCloud(reason) {
  const cloud = CLOUD_ORDER.find((id) => String(setting(id + 'Key', '')).trim());
  if (!cloud) {
    await tellPlugin(reason + '\n\n' + P(
      'Краще створювати плагіни через Gemini, там є безкоштовний ключ. Впишіть його в налаштуваннях Ніки: «Штучний інтелект», «Ключі ШІ», «Gemini».',
      'Лучше создавать плагины через Gemini, там есть бесплатный ключ. Впишите его в настройках Ники: «Искусственный интеллект», «Ключи ИИ», «Gemini».',
      'It is better to create plugins with Gemini, it has a free key. Enter it in the Nika settings: Artificial intelligence, AI keys, Gemini.'));
    return '';
  }
  const name = PROVIDER_NAMES[cloud];
  const ok = await backtalk.ui.confirm(reason + '\n\n' + P(
    'Створити через ' + name + '? Ключ уже є. Текст скрипта буде надіслано цьому сервісу.',
    'Создать через ' + name + '? Ключ уже есть. Текст скрипта будет отправлен этому сервису.',
    'Create it with ' + name + '? The key is set. The text of the script will be sent to this service.'), {
    title: pluginTitle(),
    ok: P('Створити через ', 'Создать через ', 'Use ') + name,
    cancel: P('Скасувати', 'Отмена', 'Cancel'),
  });
  return ok ? cloud : '';
}
function cancelPlugin() {
  const work = pluginWork;
  if (!work) { say(P('Плагін зараз не створюється', 'Плагин сейчас не создаётся', 'No plugin is being created now')); showWork('stop'); return; }
  endWork(work, 'stop');
  pluginBusy = false;
  if (work.local) stopModel();
  work.stop({ cancelled: true });
  say(P('Створення плагіна скасовано', 'Создание плагина отменено', 'Creating the plugin is cancelled'));
}

async function createPlugin(byVoice, presetWish, service) {
  if (pluginBusy) { say(P('Плагін уже створюється', 'Плагин уже создаётся', 'A plugin is already being created')); return; }
  pluginBusy = true;
  let work = null;
  let again = '';
  let local = false;
  let wish = '';
  try {
    wish = (presetWish != null && String(presetWish).trim()) ? String(presetWish) : await askPluginWish(byVoice);
    if (!wish || !String(wish).trim()) return;
    const chosen = String(setting('pluginProvider', 'same'));
    const forced = service || (chosen === 'same' ? '' : chosen);
    const usedId = forced || String(setting('provider', 'claude'));
    local = usedId === 'local';
    if (local && String(wish).length > LOCAL_MAX_WISH) {
      again = await offerCloud(P('Цей скрипт завеликий для моделі на телефоні.', 'Этот скрипт слишком большой для модели на телефоне.', 'This script is too long for the model on the phone.'));
      return;
    }
    say(local
      ? P('Створюю плагін моделлю на телефоні, це може тривати кілька хвилин', 'Создаю плагин моделью на телефоне, это может занять несколько минут', 'Creating the plugin with the model on the phone, it may take a few minutes')
      : P('Створюю плагін, це може тривати до хвилини', 'Создаю плагин, это может занять до минуты', 'Creating the plugin, it may take up to a minute'));
    work = beginWork();
    work.local = local;
    const reply = await askForPlugin(work, 'User request: ' + String(wish).trim(), forced, local);
    let made = extractPlugin(reply);
    if (made && made.code.indexOf('export const manifest') >= 0) {
      // Version 188: the start of the file (the manifest) is checked before the install is offered; a small model often
      // writes it with stray backslashes or unknown permissions. First a quiet repair, then one more try of the model.
      let problem = checkManifest(made.code);
      if (problem) {
        const fixed = repairCode(made.code);
        if (fixed !== made.code && !checkManifest(fixed)) { made.code = fixed; problem = ''; }
      }
      if (problem) {
        say(P('У плагіні є помилка, пробую виправити', 'В плагине есть ошибка, пробую исправить', 'The plugin has a mistake, trying to fix it'));
        try {
          const reply2 = await askForPlugin(work, 'User request: ' + String(wish).trim()
            + '\n\nYour previous answer was rejected by the checker: ' + problem
            + '. Write the whole plugin again. The manifest must hold only plain values in double quotes, with no backslashes outside strings; permissions only from the list; the JSON string must be escaped correctly.', forced, local);
          const made2 = extractPlugin(reply2);
          if (made2 && made2.code.indexOf('export const manifest') >= 0) {
            let p2 = checkManifest(made2.code);
            if (p2) {
              const f2 = repairCode(made2.code);
              if (f2 !== made2.code && !checkManifest(f2)) { made2.code = f2; p2 = ''; }
            }
            if (!p2) { made = made2; problem = ''; }
            else problem = p2;
          }
        } catch (e) {
          if (e && e.cancelled) throw e;
          problem = problem + ' / ' + (e && e.message ? e.message : e);
        }
      }
      if (problem) {
        endWork(work, 'stop');
        if (local) {
          again = await offerCloud(P('Модель на телефоні не змогла написати робочий плагін.', 'Модель на телефоне не смогла написать рабочий плагин.', 'The model on the phone could not write a working plugin.'));
          return;
        }
        await tellPlugin(P('Не вдалося створити робочий плагін: ' + problem + '. Спробуйте ще раз або виберіть іншу модель у налаштуваннях ІІ-агента',
          'Не удалось создать рабочий плагин: ' + problem + '. Попробуйте ещё раз или выберите другую модель в настройках ИИ-агента',
          'Could not create a working plugin: ' + problem + '. Try again or choose another model in the AI agent settings'));
        return;
      }
    }
    if (!made || made.code.indexOf('export const manifest') < 0) {
      endWork(work, 'stop');
      if (local) {
        again = await offerCloud(P('Модель на телефоні не змогла написати плагін.', 'Модель на телефоне не смогла написать плагин.', 'The model on the phone could not write the plugin.'));
        return;
      }
      await tellPlugin(P('Не вдалося створити плагін: відповідь не схожа на плагін. Спробуйте описати простіше', 'Не удалось создать плагин: ответ не похож на плагин. Попробуйте описать проще', 'Could not create the plugin: the answer is not a plugin. Try a simpler description'));
      return;
    }
    endWork(work, 'ready');
    const facts = pluginFacts(made.code);
    const col = LANG === 'ru' ? 1 : LANG === 'en' ? 2 : 0;
    const permLines = facts.permissions.map((p) => '- ' + (PERMISSION_TEXTS[p] ? PERMISSION_TEXTS[p][col] : p));
    const message = [
      facts.name ? P('Назва: ', 'Название: ', 'Name: ') + facts.name : '',
      made.note || facts.description,
      permLines.length ? P('Плагін просить дозволи:', 'Плагин просит разрешения:', 'The plugin asks for:') + '\n' + permLines.join('\n') : P('Плагін не просить дозволів', 'Плагин не просит разрешений', 'The plugin asks for no permissions'),
      usedId === 'local' ? P('Плагін написала модель на телефоні. Вона може помилятися: перевірте плагін після встановлення.', 'Плагин написала модель на телефоне. Она может ошибаться: проверьте плагин после установки.', 'The plugin was written by the model on the phone. It can make mistakes: check the plugin after it is installed.') : '',
      P('Встановити плагін зараз? Перед встановленням дозволи покажуть ще раз.', 'Установить плагин сейчас? Перед установкой разрешения покажут ещё раз.', 'Install the plugin now? The permissions are shown again before it is installed.'),
    ].filter(Boolean).join('\n\n');
    const ok = await backtalk.ui.confirm(message, {
      title: P('Плагін створено', 'Плагин создан', 'Plugin created'),
      ok: P('Встановити', 'Установить', 'Install'),
      cancel: P('Не встановлювати', 'Не устанавливать', 'Do not install'),
    });
    if (ok) {
      let started = false;
      try {
        started = !!(backtalk.plugins && typeof backtalk.plugins.install === 'function' && backtalk.plugins.install(made.code));
      } catch (e) { started = false; }
      if (started) {
        say(P('Відкриваю встановлення. Перевірте дозволи й підтвердьте', 'Открываю установку. Проверьте разрешения и подтвердите', 'Opening the installation. Check the permissions and confirm'));
        return;
      }
      backtalk.clipboard.set(made.code);
      say(P('Не вдалося відкрити встановлення. Код плагіна скопійовано: у налаштуваннях, Скрипти, натисніть «Встановити плагін з буфера обміну»',
        'Не удалось открыть установку. Код плагина скопирован: в настройках, Скрипты, нажмите «Установить плагин из буфера обмена»',
        'Could not open the installation. The plugin code is copied: in settings, Scripts, choose "Install plugin from clipboard"'));
      return;
    }
    const copy = await backtalk.ui.confirm(P('Скопіювати код плагіна в буфер обміну?', 'Скопировать код плагина в буфер обмена?', 'Copy the plugin code to the clipboard?'), {
      title: P('Плагін створено', 'Плагин создан', 'Plugin created'),
      ok: P('Скопіювати', 'Скопировать', 'Copy'),
      cancel: P('Скасувати', 'Отмена', 'Cancel'),
    });
    if (!copy) { say(P('Скасовано', 'Отменено', 'Cancelled')); return; }
    backtalk.clipboard.set(made.code);
    say(P('Код плагіна скопійовано. Встановити його можна в налаштуваннях: Скрипти, Встановити плагін з буфера обміну',
      'Код плагина скопирован. Установить его можно в настройках: Скрипты, Установить плагин из буфера обмена',
      'The plugin code is copied. Install it in settings: Scripts, Install plugin from clipboard'));
  } catch (e) {
    if (e && e.cancelled) return;
    if (work) endWork(work, 'stop');
    console.error(e && e.stack ? e.stack : String(e));
    const reason = P('Не вдалося створити плагін: ', 'Не удалось создать плагин: ', 'Could not create the plugin: ') + L(e && e.message ? e.message : e);
    try {
      if (local) again = await offerCloud(reason);
      else await tellPlugin(reason);
    } catch (e2) {
      say(reason);
    }
  } finally {
    if (!pluginWork) pluginBusy = false;
    if (again) setTimeout(() => createPlugin(false, wish, again), 0);
  }
}
async function adaptFromClipboard() {
  if (pluginBusy) { say(P('Плагін уже створюється', 'Плагин уже создаётся', 'A plugin is already being created')); return; }
  let src = '';
  try { src = (backtalk.clipboard.get() || '').toString().trim(); } catch (e) { src = ''; }
  if (!src || src.length < 10) {
    say(P('Немає скрипта для переробки. Відкрийте налаштування, Скрипти, «Переробити скрипт з файлу» і виберіть файл.',
          'Нет скрипта для переделки. Откройте настройки, Скрипты, «Переделать скрипт из файла» и выберите файл.',
          'No script to adapt. Open settings, Scripts, "Adapt a script from a file" and choose a file.'));
    return;
  }
  const wish = P('Нижче скрипт з іншого скрінрідера або інструмента. Переробіть його на плагін Ніки (backtalk), щоб він робив те саме. Не відмовляйтеся через відсутність Java чи Lua.',
                 'Ниже скрипт из другого скринридера или инструмента. Переделайте его в плагин Ники (backtalk), чтобы он делал то же самое. Не отказывайтесь из-за отсутствия Java или Lua.',
                 'Below is a script from another screen reader or tool. Rewrite it as a Nika plugin (backtalk) that does the same thing. Do not refuse because there is no Java or Lua.')
    + '\n\n' + src;
  createPlugin(false, wish);
}
async function shareScreenshot() {
  try {
    say(P('Роблю знімок екрана', 'Делаю снимок экрана', 'Taking a screenshot'));
    await backtalk.system.shareScreenshot();
  } catch (e) {
    say(P('Не вдалося поділитися знімком екрана: ', 'Не удалось поделиться снимком экрана: ', 'Could not share the screenshot: ') + (e && e.message ? e.message : e));
  }
}
backtalk.onCommand('adaptFile', () => { setTimeout(() => adaptFromClipboard(), 0); });
backtalk.onCommand('cancelPlugin', () => cancelPlugin());
backtalk.onCommand('shareScreenshot', () => { setTimeout(() => shareScreenshot(), 0); });
backtalk.onCommand('createPlugin', () => { setTimeout(() => createPlugin(false), 0); });

const toggle = (byVoice) => {
  if (state.running) {
    state.stop = true;
    say('Зупиняю');
    return;
  }
  state.running = true;
  state.stop = false;
  setTimeout(() => startAgent(byVoice), 0);
};
backtalk.onCommand('agent', () => toggle(false));
backtalk.onCommand('agentVoice', () => toggle(true));
// Примусова зупинка: старий запуск відкидається (навіть якщо він чекає відповіді), стан скидається.
backtalk.onCommand('agentStop', () => {
  const was = state.running;
  state.gen += 1;
  state.stop = false;
  state.running = false;
  state.voice = false;
  say(was ? 'Агента примусово зупинено' : 'Агент не працював', true);
});

backtalk.onButton((key) => {
  if (key !== 'testConnection') return;
  setTimeout(async () => {
    const id = String(setting('provider', 'claude'));
    try {
      const reply = await askModel('Answer only with this JSON object: {"ok": true}', 'Reply now.', id);
      const parsed = extractJson(reply);
      say(parsed ? 'З’єднання з ' + PROVIDER_NAMES[id] + ' працює' : 'Сервіс відповів, але не в потрібному форматі: ' + clip(reply, 120));
    } catch (e) {
      say('Не вдалося: ' + (e && e.message ? e.message : e));
    }
  }, 0);
});
