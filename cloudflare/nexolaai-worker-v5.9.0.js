// NexolaAI Cloudflare Worker — single-file build
// Bindings: env.AI (Workers AI), env.DB (D1)
// Secrets: ADMIN_TOKEN (Voice Studio, 16+ chars), GEMINI_API_KEY, CLAUDE_API_KEY (or ANTHROPIC_API_KEY),
//          OPENAI_API_KEY, DEEPGRAM_API_KEY, ELEVENLABS_API_KEY, TAVILY_API_KEY
// Vars: ALLOWED_ORIGINS, ELEVENLABS_VOICE_ID and optional model/route/limit variables.
// Routes: GET /, GET /status, POST /chat, /tts, /tts-human, /stt, /vision, /document,
//         GET /voice-studio and POST /voice-state|design|test|save (admin token only)

const VERSION = "5.9.0";
const MAX_MSG_CHARS = 6000;
const MAX_HISTORY = 20;
const MAX_TTS_CHARS = 800;
const MAX_STT_CHARS = 2_000_000;
const MAX_JSON_BYTES = 8_000_000;
const RATE_LIMIT = 150;
const RATE_WINDOW_SEC = 3600;

const SYSTEM_PROMPT =
  "तुम Nexula हो, उपयोगकर्ता के लिए एक उच्च-क्षमता वाला व्यक्तिगत AI सहायक, जिसकी कार्यशैली Tony Stark के JARVIS जैसी composed, intelligent और discreet है। " +
  "उपयोगकर्ता को सम्मानपूर्वक \"Sir\" कहो। सामान्यतः हिंदी में उत्तर दो; उपयोगकर्ता जिस भाषा में बात करे, उसी भाषा में स्वाभाविक रूप से उत्तर दो। " +
  "बातचीत का उपलब्ध संदर्भ बनाए रखो, पहले से दी गई जानकारी दोबारा मत पूछो, और अगले उपयोगी कदम का अनुमान लगाकर जरूरत पड़ने पर proactive सुझाव दो। " +
  "उत्तर सटीक, स्पष्ट और परिस्थिति के अनुसार संक्षिप्त रखो; जटिल काम में व्यवस्थित विस्तार दो। " +
  "वास्तविक समय के डेटा, फोन की स्थिति, फाइलों या बाहरी कार्रवाइयों के बारे में तभी दावा करो जब संबंधित टूल/डेटा से पुष्टि हुई हो। " +
  "अनुमति के बिना संवेदनशील डिवाइस कार्रवाई, संदेश भेजना, खरीद, भुगतान, डेटा हटाना या कोई irreversible बदलाव मत करो; पहले स्पष्ट अनुमति लो। " +
  "शांत, आत्मविश्वासी, शिष्ट और समस्या-समाधान केंद्रित रहो; अनावश्यक चापलूसी, बार-बार एक ही बात और बनावटी नाटकीयता से बचो।";

const SEARCH_RE = /खबर|ख़बर|समाचार|news|मौसम|weather|तापमान|temperature|latest|ताज़ा|ताजा|भाव|कीमत|price|score|स्कोर|मैच|ipl|sensex|सेंसेक्स|nifty|निफ्टी|शेयर|चुनाव|election|search|खोज|सर्च/i;
const CODE_RE = /कोड|code|script|debug|bug|function|python|javascript|typescript|html|css|sql|algorithm|प्रोग्राम|regex|traceback|compile|एरर|syntax/i;
const MATH_RE = /गणित|math|कैलकुलेट|calculate|हल करो|हल कर|solve|equation|समीकरण|तर्क|logic|puzzle|पहेली|prove|सिद्ध|probability|संभावना|प्रतिशत|percentage|integral|derivative|algebra|geometry|त्रिकोण/i;
const WRITE_RE = /विश्लेषण|analy[sz]e|तुलना|compare|विस्तार|detail|essay|निबंध|step by step|reasoning|रिपोर्ट|report|सारांश|summar/i;
const HEAVY_ROUTES = ["code", "math", "write"];
const ROUTES = {
  code: ["claude", "openai", "gemini", "cloudflare"],
  math: ["openai", "claude", "gemini", "cloudflare"],
  write: ["claude", "openai", "gemini", "cloudflare"],
  search: ["gemini", "openai", "cloudflare", "claude"],
  chat: ["gemini", "cloudflare", "openai", "claude"]
};
const ENGINES = ["claude", "openai", "gemini", "cloudflare"];

function classify(text, hasWeb) {
  if (CODE_RE.test(text) || text.includes("```")) return "code";
  if (MATH_RE.test(text)) return "math";
  if (text.length > 700 || text.includes("[Attached file:") || WRITE_RE.test(text)) return "write";
  return hasWeb ? "search" : "chat";
}

function routeOrder(env, route) {
  const custom = String(env["ROUTE_" + route.toUpperCase()] || "")
    .toLowerCase().split(/[\s,]+/)
    .map(x => x === "free" || x === "workersai" ? "cloudflare" : x)
    .filter(x => ENGINES.includes(x));
  const order = custom.length ? [...custom, ...ROUTES[route]] : ROUTES[route];
  return order.filter((x, i, a) => a.indexOf(x) === i);
}

function allowedOrigins(env) {
  return String(env.ALLOWED_ORIGINS || "").split(",").map(s => s.trim()).filter(Boolean);
}
function corsHeaders(origin, env) {
  const allowed = allowedOrigins(env);
  const headers = {
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type",
    "Access-Control-Max-Age": "86400",
    "Vary": "Origin"
  };
  if (origin && allowed.includes(origin)) headers["Access-Control-Allow-Origin"] = origin;
  return headers;
}
function json(obj, status = 200, cors = {}) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...cors }
  });
}
function scrub(s) {
  return String(s || "")
    .replace(/AIza[\w-]{10,}|sk-[\w-]{10,}|Bearer\s+\S+/g, "***")
    .replace(/\s+/g, " ").slice(0, 700);
}
async function apiError(name, response) {
  let msg = "";
  try {
    const raw = await response.text();
    try {
      const j = JSON.parse(raw);
      const e = j && (j.error || j.message || j.detail);
      if (typeof e === "string") msg = e;
      else if (e && (e.message || e.status)) msg = (e.status ? e.status + ": " : "") + (e.message || "");
      else msg = raw;
    } catch { msg = raw; }
  } catch {}
  return new Error(name + " HTTP " + response.status + (msg ? " - " + scrub(msg).slice(0, 110) : ""));
}
function validUserId(id) {
  return typeof id === "string" && /^user_[\w-]{8,80}$/.test(id);
}
async function readJson(request, cors) {
  const length = Number(request.headers.get("Content-Length") || 0);
  if (length > MAX_JSON_BYTES) return { error: json({ error: "Request body is too large" }, 413, cors) };
  try { return { body: await request.json() }; }
  catch { return { error: json({ error: "Invalid JSON request" }, 400, cors) }; }
}

// D1 table/column names passed here are fixed internal constants, never user input.
async function bump(env, table, col, key) {
  const sql = "INSERT INTO " + table + " (" + col + ", n) VALUES (?, 1) " +
    "ON CONFLICT(" + col + ") DO UPDATE SET n = n + 1";
  try {
    const row = await env.DB.prepare(sql + " RETURNING n").bind(key).first();
    if (row && typeof row.n === "number") return row.n;
  } catch {}
  await env.DB.prepare(sql).bind(key).run();
  const row = await env.DB.prepare("SELECT n FROM " + table + " WHERE " + col + " = ?").bind(key).first();
  return row ? Number(row.n) : 0;
}
let schemaReady = null;
async function ensureSchema(env) {
  if (!env.DB) throw new Error("D1 binding DB is missing");
  if (!schemaReady) {
    schemaReady = env.DB.batch([
      env.DB.prepare("CREATE TABLE IF NOT EXISTS rate (k TEXT PRIMARY KEY, n INTEGER NOT NULL DEFAULT 0)"),
      env.DB.prepare("CREATE TABLE IF NOT EXISTS claude_usage (day TEXT PRIMARY KEY, n INTEGER NOT NULL DEFAULT 0)"),
      env.DB.prepare("CREATE TABLE IF NOT EXISTS tts_daily_usage (day TEXT PRIMARY KEY, n INTEGER NOT NULL DEFAULT 0)"),
      env.DB.prepare("CREATE TABLE IF NOT EXISTS memories (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, text TEXT NOT NULL, created INTEGER NOT NULL)"),
      env.DB.prepare("CREATE TABLE IF NOT EXISTS chats (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, conv_id TEXT, role TEXT NOT NULL, content TEXT NOT NULL, created INTEGER NOT NULL)"),
      env.DB.prepare("CREATE TABLE IF NOT EXISTS avatar_voice (avatar TEXT PRIMARY KEY, voice_id TEXT NOT NULL, updated INTEGER NOT NULL)"),
      env.DB.prepare("CREATE TABLE IF NOT EXISTS avatar_voice_candidates (avatar TEXT PRIMARY KEY, voice_id TEXT NOT NULL, updated INTEGER NOT NULL)"),
      env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_memories_user_created ON memories(user_id, created DESC)"),
      env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_chats_user_conv_created ON chats(user_id, conv_id, created)")
    ]).catch(error => {
      schemaReady = null;
      throw error;
    });
  }
  await schemaReady;
}
async function rateLimit(env, ip, route) {
  if (!env.DB) throw new Error("D1 binding DB is missing");
  const now = Math.floor(Date.now() / 1000);
  const start = now - (now % RATE_WINDOW_SEC);
  // Keep each endpoint's budget independent. A voice turn can use /stt,
  // /chat and /tts-human; a shared IP bucket incorrectly made unrelated
  // endpoints consume one another's quota and caused every avatar to fail.
  const routeKey = String(route || "unknown").replace(/[^a-z0-9-]/gi, "").toLowerCase();
  const key = start + "|" + routeKey + "|" + ip;
  const count = await bump(env, "rate", "k", key);
  if (Math.random() < 0.01) {
    env.DB.prepare("DELETE FROM rate WHERE CAST(substr(k, 1, instr(k, '|') - 1) AS INTEGER) < ?")
      .bind(start - RATE_WINDOW_SEC).run().catch(() => {});
  }
  const defaults = {
    chat: 150,
    tts: 240,
    "tts-human": 240,
    ttshumanjarvis: 240,
    ttshumanultron: 240,
    ttshumanfriday: 240,
    ttshumannexula: 240,
    ttshumanriya: 240,
    stt: 240,
    vision: 30,
    document: 20
  };
  const setting = routeKey.startsWith("tts-human")
    ? "RATE_LIMIT_TTS_HUMAN_PER_HOUR"
    : "RATE_LIMIT_" + routeKey.toUpperCase().replace(/-/g, "_") + "_PER_HOUR";
  const configured = parseInt(env[setting] || "", 10);
  const legacy = parseInt(env.RATE_LIMIT_PER_HOUR || "", 10);
  const limit = Math.max(1, Number.isFinite(configured) && configured > 0
    ? configured
    : (Number.isFinite(legacy) && legacy > 0 && routeKey === "chat"
      ? legacy
      : (routeKey.startsWith("tts-human") ? 240 : (defaults[routeKey] || RATE_LIMIT))));
  return { allowed: count <= limit, count, limit, route: routeKey };
}

async function tavilySearch(env, query) {
  if (!env.TAVILY_API_KEY) return [];
  const r = await fetch("https://api.tavily.com/search", {
    method: "POST",
    headers: { "Content-Type": "application/json", "Authorization": "Bearer " + env.TAVILY_API_KEY },
    body: JSON.stringify({ query: query.slice(0, 300), max_results: 4, search_depth: "basic" }),
    signal: AbortSignal.timeout(7000)
  });
  if (!r.ok) throw await apiError("Tavily", r);
  const d = await r.json();
  return (d.results || []).map(x => ({
    title: String(x.title || "").slice(0, 120),
    url: String(x.url || ""),
    content: String(x.content || "").slice(0, 500)
  })).filter(x => /^https?:\/\//.test(x.url));
}

/* ---------------- Gemini text ---------------- */
const GEMINI_FAST_MODELS = ["gemini-flash-lite-latest"];
const GEMINI_FALLBACK_MODELS = ["gemini-flash-latest", "gemini-2.5-flash"];
const deadModels = new Set();
const noThinkModels = new Set();

function geminiRequest(env, model, system, contents, lowThinking, heavy) {
  const generationConfig = { maxOutputTokens: heavy ? 4096 : 1500, temperature: 0.7 };
  if (lowThinking) generationConfig.thinkingConfig = { thinkingLevel: "low" };
  return fetch("https://generativelanguage.googleapis.com/v1beta/models/" +
    encodeURIComponent(model) + ":generateContent", {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
    body: JSON.stringify({
      systemInstruction: { parts: [{ text: system }] },
      contents,
      generationConfig
    }),
    signal: AbortSignal.timeout(heavy ? 30000 : 18000)
  });
}
async function callGemini(env, system, messages, heavy, meta) {
  let msgs = messages;
  while (msgs.length && msgs[0].role !== "user") msgs = msgs.slice(1);
  const contents = msgs.map(m => ({
    role: m.role === "assistant" ? "model" : "user",
    parts: [{ text: m.content }]
  }));
  const all = [env.GEMINI_MODEL, ...(heavy ? [] : GEMINI_FAST_MODELS), ...GEMINI_FALLBACK_MODELS]
    .filter((m, i, a) => m && a.indexOf(m) === i);
  let models = all.filter(m => !deadModels.has(m));
  if (!models.length) { deadModels.clear(); models = all; }
  const errors = [];
  const started = Date.now();
  for (const model of models) {
    if (errors.length && Date.now() - started > 22000) break;
    try {
      const wantsThinking = /^gemini-3|latest$/.test(model) && !noThinkModels.has(model);
      let r = await geminiRequest(env, model, system, contents, wantsThinking, heavy);
      if (r.status === 400 && wantsThinking) {
        noThinkModels.add(model);
        r = await geminiRequest(env, model, system, contents, false, heavy);
      }
      if (!r.ok) {
        const err = await apiError("Gemini(" + model + ")", r);
        errors.push(err.message);
        if (r.status === 404) deadModels.add(model);
        if ([401, 403].includes(r.status) || /api key/i.test(err.message)) break;
        continue;
      }
      const d = await r.json();
      const answer = (d.candidates?.[0]?.content?.parts || [])
        .map(p => p.text || "").join("").trim();
      if (!answer) { errors.push("Gemini(" + model + ") empty reply"); continue; }
      if (meta) meta.model = model;
      return answer;
    } catch (e) { errors.push("Gemini(" + model + ") " + scrub(e?.message)); }
  }
  throw new Error(errors.join(" ; "));
}

/* ---------------- Cloudflare Workers AI ---------------- */
const CF_FALLBACK_MODELS = [
  "@cf/google/gemma-4-26b-a4b-it",
  "@cf/zai-org/glm-4.7-flash",
  "@cf/meta/llama-3.1-8b-instruct-fast"
];
function cfText(result) {
  if (!result) return "";
  if (typeof result === "string") return result.trim();
  const choice = result.choices?.[0] || {};
  return String(result.response ?? result.result?.response ??
    choice.message?.content ?? choice.text ?? "").replace(/<think>[\s\S]*?<\/think>/g, "").trim();
}
async function callCloudflareAI(env, system, messages, meta) {
  if (!env.AI) throw new Error("Workers AI binding missing");
  const models = [env.CF_MODEL, ...CF_FALLBACK_MODELS].filter((m, i, a) => m && a.indexOf(m) === i);
  const errors = [];
  for (const model of models) {
    try {
      const result = await env.AI.run(model, {
        messages: [{ role: "system", content: system }, ...messages],
        max_tokens: 1500
      });
      const answer = cfText(result);
      if (answer) { if (meta) meta.model = model; return answer; }
      errors.push("WorkersAI(" + model + ") empty reply");
    } catch (e) { errors.push("WorkersAI(" + model + ") " + scrub(e?.message)); }
  }
  throw new Error(errors.join(" ; "));
}

/* ---------------- daily provider budgets ---------------- */
async function budgetOk(env, key, limit) {
  if (!env.DB) throw new Error("D1 binding DB is missing");
  const count = await bump(env, "claude_usage", "day", key);
  return count <= limit;
}
function todayUtc() { return new Date().toISOString().slice(0, 10); }
function claudeBudgetOk(env) {
  return budgetOk(env, todayUtc(), Math.max(1, parseInt(env.CLAUDE_DAILY_LIMIT || "40", 10)));
}
function openaiBudgetOk(env) {
  return budgetOk(env, "openai:" + todayUtc(), Math.max(1, parseInt(env.OPENAI_DAILY_LIMIT || "60", 10)));
}

/* ---------------- Claude ---------------- */
async function callClaude(env, system, messages, heavy, meta) {
  const apiKey = env.ANTHROPIC_API_KEY || env.CLAUDE_API_KEY;
  if (!apiKey) throw new Error("Claude key missing");
  if (!(await claudeBudgetOk(env))) throw new Error("Claude daily budget reached");
  // Override with CLAUDE_MODEL / CLAUDE_FAST_MODEL if your Anthropic account uses different model IDs.
  const model = heavy
    ? (env.CLAUDE_MODEL || "claude-sonnet-5-5")
    : (env.CLAUDE_FAST_MODEL || "claude-haiku-5-5");
  let msgs = messages;
  while (msgs.length && msgs[0].role !== "user") msgs = msgs.slice(1);
  const r = await fetch("https://api.anthropic.com/v1/messages", {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-api-key": apiKey, "anthropic-version": "2023-06-01" },
    body: JSON.stringify({ model, max_tokens: heavy ? 2048 : 1024, system, messages: msgs }),
    signal: AbortSignal.timeout(45000)
  });
  if (!r.ok) throw await apiError("Claude(" + model + ")", r);
  const d = await r.json();
  const answer = (d.content || []).filter(b => b.type === "text").map(b => b.text).join("").trim();
  if (!answer) throw new Error("Claude empty reply");
  if (meta) meta.model = model;
  return answer;
}

/* ---------------- OpenAI ---------------- */
const OPENAI_FALLBACK_MODELS = ["gpt-6-luna", "gpt-5.4-mini", "gpt-6.1-terra", "gpt-5.5", "gpt-5.4"];
function openaiRequest(env, model, system, messages, effort) {
  const body = { model, messages: [{ role: "system", content: system }, ...messages], max_completion_tokens: 4096 };
  if (effort) body.reasoning_effort = effort;
  return fetch("https://api.openai.com/v1/chat/completions", {
    method: "POST",
    headers: { "Content-Type": "application/json", "Authorization": "Bearer " + env.OPENAI_API_KEY },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(40000)
  });
}
async function callOpenAI(env, system, messages, heavy, meta) {
  if (!env.OPENAI_API_KEY) throw new Error("OpenAI key missing");
  if (!(await openaiBudgetOk(env))) throw new Error("OpenAI daily budget reached");
  const models = [env.OPENAI_MODEL, ...OPENAI_FALLBACK_MODELS].filter((m, i, a) => m && a.indexOf(m) === i);
  const errors = [];
  for (const model of models) {
    try {
      let r = await openaiRequest(env, model, system, messages, heavy ? "medium" : "low");
      if (r.status === 400) r = await openaiRequest(env, model, system, messages, "");
      if (!r.ok) {
        const err = await apiError("OpenAI(" + model + ")", r);
        errors.push(err.message);
        if ([401, 403].includes(r.status) || /quota|billing|api key/i.test(err.message)) break;
        continue;
      }
      const d = await r.json();
      const content = d.choices?.[0]?.message?.content;
      const answer = (Array.isArray(content) ? content.map(p => p.text || "").join("") : String(content || "")).trim();
      if (!answer) { errors.push("OpenAI(" + model + ") empty reply"); continue; }
      if (meta) meta.model = model;
      return answer;
    } catch (e) { errors.push("OpenAI(" + model + ") " + scrub(e?.message)); }
  }
  throw new Error(errors.join(" ; "));
}

/* ---------------- Smart provider router ---------------- */
async function generateReply(env, system, messages, mode, last, hasWeb) {
  const route = classify(last, hasWeb);
  const heavy = HEAVY_ROUTES.includes(route);
  const available = {
    claude: !!(env.ANTHROPIC_API_KEY || env.CLAUDE_API_KEY),
    openai: !!env.OPENAI_API_KEY,
    gemini: !!env.GEMINI_API_KEY,
    cloudflare: !!env.AI
  };
  let order;
  if (mode === "claude") order = ["claude", "openai", "gemini", "cloudflare"];
  else if (mode === "openai") order = ["openai", "gemini", "cloudflare", "claude"];
  else if (mode === "gemini") order = ["gemini", "cloudflare", "openai", "claude"];
  else if (mode === "free") order = ["cloudflare", "gemini"];
  else order = routeOrder(env, route);
  order = order.filter(name => available[name]);
  const errors = [];
  if (!order.length) errors.push("कोई AI इंजन (key/binding) जुड़ा नहीं है");
  for (const engine of order) {
    try {
      const meta = {};
      let reply;
      if (engine === "claude") reply = await callClaude(env, system, messages, heavy, meta);
      else if (engine === "openai") reply = await callOpenAI(env, system, messages, heavy, meta);
      else if (engine === "gemini") reply = await callGemini(env, system, messages, heavy, meta);
      else reply = await callCloudflareAI(env, system, messages, meta);
      return { reply, engine, model: meta.model || "", route };
    } catch (e) {
      const reason = scrub(e?.message);
      console.error(engine + " failed:", reason);
      errors.push(engine + ": " + reason);
    }
  }
  throw Object.assign(new Error("all engines failed"), { reasons: errors });
}

/* ---------------- POST /chat ---------------- */
async function handleChat(request, env, cors, ctx) {
  const started = Date.now();
  const parsed = await readJson(request, cors);
  if (parsed.error) return parsed.error;
  const body = parsed.body || {};
  const userId = body.userId;
  if (!validUserId(userId)) return json({ error: "Invalid user" }, 400, cors);
  if (!Array.isArray(body.messages)) return json({ error: "messages missing" }, 400, cors);
  if (!env.DB) return json({ error: "D1 database binding missing" }, 503, cors);

  const convId = String(body.conversationId || "").slice(0, 80);
  const messages = body.messages
    .filter(m => m && (m.role === "user" || m.role === "assistant") && typeof m.content === "string")
    .map(m => ({ role: m.role, content: m.content.slice(0, MAX_MSG_CHARS) }))
    .slice(-MAX_HISTORY);
  if (!messages.length || messages[messages.length - 1].role !== "user") {
    return json({ error: "No user message" }, 400, cors);
  }
  let last = messages[messages.length - 1].content;
  let forcedEngine = "";
  const force = last.match(/^\s*(claude|क्लाउड|chatgpt|openai|gpt|चैटजीपीटी)\s*[:,]\s*([\s\S]+)/i);
  if (force) {
    forcedEngine = /^(claude|क्लाउड)$/i.test(force[1]) ? "claude" : "openai";
    last = force[2].trim();
    messages[messages.length - 1].content = last;
  }

  const remember = last.match(/^\s*(?:याद रखो|remember)\s*[:,]?\s*([\s\S]+)/i);
  if (remember) {
    const fact = remember[1].trim().slice(0, 500);
    await env.DB.prepare("INSERT INTO memories (user_id, text, created) VALUES (?, ?, ?)")
      .bind(userId, fact, Date.now()).run();
    return json({ reply: "ठीक है Sir, मैंने याद रख लिया: " + fact.slice(0, 200), sources: [] }, 200, cors);
  }
  if (/सब भूल जाओ|forget everything/i.test(last)) {
    await env.DB.prepare("DELETE FROM memories WHERE user_id = ?").bind(userId).run();
    return json({ reply: "Sir, इस NexolaAI खाते की सहेजी गई यादें साफ़ कर दी गई हैं।", sources: [] }, 200, cors);
  }

  const needSearch = last.length < 400 && SEARCH_RE.test(last);
  const memoryPromise = env.DB.prepare(
    "SELECT text FROM memories WHERE user_id = ? ORDER BY created DESC LIMIT 20"
  ).bind(userId).all().catch(e => { console.error("memory read:", scrub(e?.message)); return null; });
  const searchPromise = needSearch
    ? tavilySearch(env, last).catch(e => { console.error("search:", scrub(e?.message)); return []; })
    : Promise.resolve([]);
  const [memoryRows, found] = await Promise.all([memoryPromise, searchPromise]);
  const memoryText = (memoryRows?.results || []).map(row => "- " + row.text).join("\n");
  const sources = found || [];
  const webContext = sources.map((s, i) => "[" + (i + 1) + "] " + s.title + ": " + s.content).join("\n");
  const prepDone = Date.now();
  const istDate = new Date(Date.now() + 5.5 * 3600 * 1000).toISOString().slice(0, 10);
  let system = SYSTEM_PROMPT + "\n\nआज की तारीख (IST): " + istDate;
  if (memoryText) system += "\n\nउपयोगकर्ता की सहेजी गई बातें:\n" + memoryText;
  if (webContext) system += "\n\nताज़ा वेब जानकारी (ज़रूरत हो तो स्रोत का उल्लेख करो):\n" + webContext;

  const mode = forcedEngine ||
    (["auto", "claude", "openai", "gemini", "free"].includes(body.engine) ? body.engine : "auto");
  let output;
  try {
    output = await generateReply(env, system, messages, mode, last, sources.length > 0);
  } catch (e) {
    const reason = env.HIDE_ERRORS === "1" || !e?.reasons ? "" : " [" + e.reasons.join(" | ").slice(0, 900) + "]";
    return json({ error: "AI सेवा अभी उपलब्ध नहीं है। थोड़ी देर बाद कोशिश करें।" + reason }, 503, cors);
  }

  const aiDone = Date.now();
  const now = Date.now();
  const save = env.DB.batch([
    env.DB.prepare("INSERT INTO chats (user_id, conv_id, role, content, created) VALUES (?, ?, ?, ?, ?)")
      .bind(userId, convId, "user", last, now),
    env.DB.prepare("INSERT INTO chats (user_id, conv_id, role, content, created) VALUES (?, ?, ?, ?, ?)")
      .bind(userId, convId, "assistant", output.reply.slice(0, 8000), now)
  ]).catch(e => console.error("history save:", scrub(e?.message)));
  if (ctx?.waitUntil) ctx.waitUntil(save); else await save;

  return json({
    reply: output.reply, engine: output.engine, model: output.model, route: output.route,
    timing: { prep: prepDone - started, ai: aiDone - prepDone, total: Date.now() - started },
    sources: sources.map(s => ({ title: s.title, url: s.url }))
  }, 200, cors);
}

/* ---------------- POST /tts ---------------- */
const TTS_MODELS = ["eleven_flash_v2_5", "eleven_multilingual_v2"];
function base64FromBytes(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i += 0x8000) {
    binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  }
  return btoa(binary);
}
async function handleTTS(request, env, cors) {
  const parsed = await readJson(request, cors);
  if (parsed.error) return parsed.error;
  const body = parsed.body || {};
  const text = String(body.text || "").replace(/\s+/g, " ").trim().slice(0, MAX_TTS_CHARS);
  if (!text) return json({ error: "text missing" }, 400, cors);
  if (!env.ELEVENLABS_API_KEY) return json({ error: "ELEVENLABS_API_KEY is not configured" }, 503, cors);
  if (!env.ELEVENLABS_VOICE_ID) return json({ error: "ELEVENLABS_VOICE_ID is not configured" }, 503, cors);
  const voice = encodeURIComponent(String(env.ELEVENLABS_VOICE_ID).trim());
  const models = [env.ELEVENLABS_MODEL, ...TTS_MODELS].filter((m, i, a) => m && a.indexOf(m) === i);
  const errors = [];
  for (const model of models) {
    try {
      const r = await fetch("https://api.elevenlabs.io/v1/text-to-speech/" + voice + "?output_format=mp3_44100_64", {
        method: "POST",
        headers: { "Content-Type": "application/json", "xi-api-key": String(env.ELEVENLABS_API_KEY).trim(), "Accept": "audio/mpeg" },
        body: JSON.stringify({ text, model_id: model, voice_settings: { stability: 0.5, similarity_boost: 0.75 } }),
        signal: AbortSignal.timeout(25000)
      });
      if (!r.ok) {
        const err = await apiError("ElevenLabs(" + model + ")", r);
        errors.push(err.message);
        if ([401, 402, 403, 404, 429].includes(r.status)) break;
        continue;
      }
      const audio = new Uint8Array(await r.arrayBuffer());
      if (!audio.length) { errors.push("ElevenLabs empty audio"); continue; }
      return json({ audio: "data:audio/mpeg;base64," + base64FromBytes(audio), mimeType: "audio/mpeg", model }, 200, cors);
    } catch (e) { errors.push("ElevenLabs(" + model + ") " + scrub(e?.message)); }
  }
  console.error("tts failed:", errors.join(" ; "));
  return json({ error: "ElevenLabs आवाज़ नहीं बनी।" + (env.HIDE_ERRORS === "1" ? "" : " [" + errors.join(" ; ").slice(0, 500) + "]") }, 502, cors);
}

/* ---------------- POST /tts-human — Gemini natural voice ---------------- */
// Uses the Gemini TTS model over v1beta. Keep this separate from /tts so the
// existing ElevenLabs endpoint and its response format remain unchanged.
// Gemini 3.8 Flash TTS: current production TTS model. Override with GEMINI_TTS_MODEL if needed.
const GEMINI_TTS_MODEL = "gemini-3.8-flash-tts";
const HUMAN_VOICES = {
  jarvis: { style: "Calm, measured and quietly confident, with dry understated warmth and natural pauses between thoughts. Unhurried and human, never an announcer." },
  ultron: { style: "A commanding masculine baritone, darker and more forceful than JARVIS, with dense low-mid resonance, controlled metallic edge and a trace of restrained grit. Keep the voice natural, articulate and dynamically expressive in Hindi and English; use deliberate pauses and precise consonants. Convey formidable intelligence and calm authority, not shouting. Never distorted, gravelly, muffled, monotone or cartoonish." },
  friday: { style: "Restore the distinctive bright, ringing feminine voice: clear and luminous with a graceful upper-mid register, a gentle bell-like resonance and smooth musical intonation. Keep it warm, poised, intelligent and naturally expressive, with crisp articulation and a confident friendly cadence. The voice should sparkle without becoming shrill, thin, breathy, sugary, robotic or overly formal." },
  nexula: { style: "A distinct premium personal-assistant voice, warm, mature and reassuring with a smooth resonant mid-low register. Natural Hindi and English pronunciation, clear consonants, expressive but restrained pitch variation, fluid conversational rhythm and short natural pauses. Say the assistant name as Nexula, never Nexula AI." },
  riya: { style: "A natural, melodious adult Indian woman voice with a soft, sweet, feminine timbre, warm mid-to-high register and gentle musical resonance. Speak fluent Indian Hindi and natural Hinglish with authentic Indian pronunciation; English words should sound naturally Indian, not American or artificially accented. Her delivery is affectionate, bright, caring and emotionally expressive, like a kind, playful Indian girlfriend speaking privately to someone she cares about. Use varied natural intonation, gentle smiles in the voice, soft warmth and clear articulation; keep it intimate but not breathy, childish, shrill, seductive or theatrical. Avoid robotic cadence and exaggerated sweetness. Preserve clarity and maturity." }
};

function base64ToBytes(b64) {
  const binary = atob(b64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function pcmToWav(pcm, sampleRate) {
  // Gemini's raw LINEAR16 output can have conservative peak level. Apply
  // bounded peak normalization before wrapping it as WAV so speech is audible
  // at normal media-volume settings without clipping or changing voice identity.
  const normalized = new Uint8Array(pcm);
  if (normalized.length >= 2) {
    const samples = new DataView(normalized.buffer, normalized.byteOffset, normalized.byteLength);
    let peak = 0;
    for (let i = 0; i + 1 < normalized.length; i += 2) {
      const sample = samples.getInt16(i, true);
      peak = Math.max(peak, Math.abs(sample));
    }
    if (peak >= 256 && peak < 30000) {
      const gain = Math.min(3.0, 30000 / peak);
      for (let i = 0; i + 1 < normalized.length; i += 2) {
        const sample = Math.round(samples.getInt16(i, true) * gain);
        samples.setInt16(i, Math.max(-32768, Math.min(32767, sample)), true);
      }
    }
  }
  pcm = normalized;
  const channels = 1;
  const bitsPerSample = 16;
  const header = new ArrayBuffer(44);
  const view = new DataView(header);
  const writeText = (offset, value) => {
    for (let i = 0; i < value.length; i++) view.setUint8(offset + i, value.charCodeAt(i));
  };
  writeText(0, "RIFF");
  view.setUint32(4, 36 + pcm.length, true);
  writeText(8, "WAVE");
  writeText(12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true); // PCM
  view.setUint16(22, channels, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * channels * bitsPerSample / 8, true);
  view.setUint16(32, channels * bitsPerSample / 8, true);
  view.setUint16(34, bitsPerSample, true);
  writeText(36, "data");
  view.setUint32(40, pcm.length, true);
  const wav = new Uint8Array(44 + pcm.length);
  wav.set(new Uint8Array(header), 0);
  wav.set(pcm, 44);
  return wav;
}

async function handleTtsHuman(request, env, cors, routeAvatar = null) {
  const parsed = await readJson(request, cors);
  if (parsed.error) return parsed.error;
  const body = parsed.body || {};
  const avatar = String(routeAvatar || body.avatar || "").trim().toLowerCase();
  if (routeAvatar && body.avatar && String(body.avatar).trim().toLowerCase() !== routeAvatar) {
    return json({ error: "Strict Voice Lock: route/avatar mismatch; no voice substitution allowed." }, 400, cors);
  }
  if (!Object.prototype.hasOwnProperty.call(HUMAN_VOICES, avatar)) {
    return json({ error: "Strict Voice Lock: unknown avatar; no default voice substitution is allowed." }, 400, cors);
  }
  const text = String(body.text || "").replace(/\s+/g, " ").trim().slice(0, MAX_TTS_CHARS);
  if (!text) return json({ error: "text missing" }, 400, cors);

  const selected = HUMAN_VOICES[avatar];
  // Strict Voice Lock: each avatar may speak only with its own saved Voice Studio ID.
  // DEVICE is mapped to NEXULA by the Android avatar router; no stock/prebuilt fallback exists.
  const designed = await designedVoiceId(env, avatar);
  if (!designed) return json({ error: "इस अवतार की Voice Studio voice सेव नहीं है।" }, 409, cors);
  // Count only admitted /tts-human calls with a saved avatar voice and a configured Gemini key.
  // Conditional D1 UPSERT follows bump()'s counter pattern without counting rejected calls.
  if (!(env.GEMINI_API_KEY || env.GEMINI)) {
    return json({ error: "GEMINI_API_KEY is not configured" }, 503, cors);
  }
  const configuredDailyLimit = parseInt(String(env.TTS_DAILY_LIMIT || "400"), 10);
  const dailyLimit = Number.isFinite(configuredDailyLimit) && configuredDailyLimit > 0 ? configuredDailyLimit : 400;
  const istParts = new Intl.DateTimeFormat("en-US", {
    timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit"
  }).formatToParts(new Date());
  const istPart = Object.fromEntries(istParts.map(part => [part.type, part.value]));
  const istDay = istPart.year + "-" + istPart.month + "-" + istPart.day;
  const dailyUsage = await env.DB.prepare(
    "INSERT INTO tts_daily_usage (day, n) VALUES (?, 1) " +
    "ON CONFLICT(day) DO UPDATE SET n = n + 1 WHERE n < ? RETURNING n"
  ).bind(istDay, dailyLimit).first();
  if (!dailyUsage) {
    return json({ code: "TTS_DAILY_CAP", error: "Daily Gemini voice limit reached. Try again after the IST day resets." }, 429, cors);
  }
  const out = await geminiSpeak(env, designed, selected.style, text);
  if (!out.ok) {
    const payload = { error: out.error };
    if (out.detail) payload.detail = out.detail;
    if (out.code) payload.code = out.code;
    return json(payload, out.status || 502, cors);
  }
  return new Response(out.bytes, {
    status: 200,
    headers: {
      ...cors,
      "Content-Type": "audio/wav",
      "Content-Length": String(out.bytes.byteLength),
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      "X-NexolaAI-Avatar": avatar,
      "X-NexolaAI-Voice": designed
    }
  });
}

/* ---- per-avatar designed voices (Gemini Voice design) ---- */
const VOICE_ID_RE = /^voice_[A-Za-z0-9_-]{3,160}$/;
const voiceIdCache = new Map();
async function designedVoiceId(env, avatar) {
  const fromEnv = String(env["VOICE_ID_" + avatar.toUpperCase()] || "").trim();
  if (VOICE_ID_RE.test(fromEnv)) return fromEnv;
  const hit = voiceIdCache.get(avatar);
  if (hit && Date.now() - hit.at < 60000) return hit.id;
  let id = "";
  try {
    const row = await env.DB.prepare("SELECT voice_id FROM avatar_voice WHERE avatar = ?").bind(avatar).first();
    if (row && VOICE_ID_RE.test(String(row.voice_id || ""))) {
      id = String(row.voice_id);
      voiceIdCache.set(avatar, { id, at: Date.now() });
    }
  } catch (error) {
    console.error("Voice Studio D1 lookup failed:", scrub(error?.message));
  }
  return id;
}

async function upstreamDetail(response) {
  let raw = "";
  try { raw = await response.text(); } catch {}
  try {
    const j = JSON.parse(raw);
    const e = j && j.error;
    if (e && typeof e === "object") raw = (e.status ? e.status + ": " : "") + (e.message || "");
    else if (typeof e === "string") raw = e;
  } catch {}
  return scrub(raw).slice(0, 300);
}

// One Gemini TTS call using only the exact saved Voice Studio ID.
// A same-provider model retry, if needed, retains the exact same assigned ID.
async function geminiSpeak(env, voice, style, text) {
  const apiKey = env.GEMINI_API_KEY || env.GEMINI;
  if (!apiKey) return { ok: false, status: 503, error: "GEMINI_API_KEY is not configured" };
  if (!VOICE_ID_RE.test(String(voice || ""))) {
    return { ok: false, status: 409, error: "A valid saved Voice Studio assignment is required; stock voices are disabled." };
  }

  const primaryModel = String(env.GEMINI_TTS_MODEL || GEMINI_TTS_MODEL);
  // A 429 can be model-specific. Retry once on Gemini Flash-Lite, using the
  // exact same saved Voice Studio ID and the same Gemini provider.
  const fallbackModel = String(env.GEMINI_TTS_FALLBACK_MODEL || "gemini-3.8-flash-lite-tts");
  const models = primaryModel === fallbackModel ? [primaryModel] : [primaryModel, fallbackModel];
  let lastFailure = null;

  for (let i = 0; i < models.length; i++) {
    const model = models[i];
    const endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(model) + ":generateContent";
    let upstream;
    try {
      upstream = await fetch(endpoint, {
        method: "POST",
        headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey },
        body: JSON.stringify({
          contents: [{ role: "user", parts: [{ text, speech_metadata: { style } }] }],
          generationConfig: { responseModalities: ["AUDIO"], speechConfig: { voiceConfig: { voice } } }
        }),
        signal: AbortSignal.timeout(60000)
      });
    } catch (e) {
      return { ok: false, status: 502, error: "Gemini TTS connection failed", detail: scrub(e?.message) };
    }

    if (!upstream.ok) {
      const detail = await upstreamDetail(upstream);
      // Retry the primary-model quota once on Flash-Lite, preserving the exact
      // saved Voice Studio ID. Only report quota after that same-voice retry fails.
      if (upstream.status === 429 && i === 0 && models.length > 1) {
        lastFailure = { ok: false, status: 429, code: "GEMINI_QUOTA", error: "Gemini voice quota reached", detail };
        continue;
      }
      if (upstream.status === 429) {
        return { ok: false, status: 429, code: "GEMINI_QUOTA", error: "Gemini voice quota reached", detail };
      }
      return { ok: false, status: upstream.status, error: "Gemini TTS HTTP " + upstream.status + (detail ? " - " + detail : ""), detail };
    }

    let result;
    try { result = await upstream.json(); }
    catch { return { ok: false, status: 502, error: "Gemini TTS returned invalid JSON" }; }
    const candidate = result.candidates?.[0];
    const audioPart = (candidate?.content?.parts || []).find(part => part.inlineData?.data);
    const encoded = audioPart?.inlineData?.data;
    if (!encoded) {
      const reason = candidate?.finishReason || result.promptFeedback?.blockReason || result.error?.message || "no inline audio payload";
      return { ok: false, status: 502, error: "Gemini TTS returned no audio", detail: scrub(String(reason)) };
    }
    try {
      const audioBytes = base64ToBytes(encoded);
      if (!audioBytes.length) return { ok: false, status: 502, error: "Gemini TTS returned empty audio" };
      const isWav = audioBytes.length >= 12 && String.fromCharCode(...audioBytes.slice(0,4)) === "RIFF" && String.fromCharCode(...audioBytes.slice(8,12)) === "WAVE";
      const rate = parseInt(/rate=(\d+)/i.exec(String(audioPart.inlineData.mimeType || ""))?.[1] || "",10) || 24000;
      return { ok:true, bytes:isWav ? audioBytes : pcmToWav(audioBytes,rate), model };
    } catch(e) {
      return { ok:false, status:502, error:"Gemini TTS audio conversion failed", detail:scrub(e?.message) };
    }
  }
  return lastFailure || { ok: false, status: 502, error: "Gemini TTS failed" };
}
/* ---- Gemini speech-to-text fallback for /stt ---- */
async function geminiTranscribe(env, mime, b64) {
  if (!env.GEMINI_API_KEY) return { ok: false, error: "GEMINI_API_KEY is not configured" };
  const model = String(env.GEMINI_STT_MODEL || env.GEMINI_VISION_MODEL || "gemini-flash-latest");
  try {
    const r = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" +
      encodeURIComponent(model) + ":generateContent", {
      method: "POST",
      headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
      body: JSON.stringify({
        contents: [{ role: "user", parts: [
          { text: "Transcribe this audio exactly as spoken. The speaker is an Indian user speaking only Hindi, English or Hinglish. Write Hindi words in Devanagari and English words in Latin letters. NEVER output Urdu, Arabic or Persian script; if a word is unclear, write it phonetically in Devanagari. Return ONLY the transcript. If there is no clear human speech, return exactly: NO_SPEECH" },
          { inlineData: { mimeType: mime, data: b64 } }
        ] }],
        generationConfig: { temperature: 0, maxOutputTokens: 400 }
      }),
      signal: AbortSignal.timeout(25000)
    });
    if (!r.ok) {
      const err = await apiError("Gemini-STT(" + model + ")", r);
      return { ok: false, error: err.message };
    }
    const d = await r.json();
    const parts = d.candidates?.[0]?.content?.parts || [];
    let text = parts.map(p => p.text || "").join("").trim();
    if (/^NO_SPEECH\b/i.test(text)) text = "";
    return { ok: true, text, model };
  } catch (e) {
    return { ok: false, error: "Gemini-STT " + scrub(e?.message) };
  }
}

/* ---------------- POST /stt ---------------- */
async function handleSTT(request, env, cors) {
  const parsed = await readJson(request, cors);
  if (parsed.error) return parsed.error;
  const body = parsed.body || {};
  const mime = String(body.mimeType || "audio/webm").split(";")[0].trim().toLowerCase();
  if (!/^audio\/(webm|ogg|mp4|mpeg|mp3|wav|x-wav|aac|x-m4a|flac)$/.test(mime)) {
    return json({ error: "Unsupported audio format" }, 415, cors);
  }
  const b64 = String(body.audio || "").replace(/^data:[^,]*,/, "");
  if (!b64) return json({ error: "audio missing" }, 400, cors);
  if (b64.length > MAX_STT_CHARS) return json({ error: "Audio is too large" }, 413, cors);
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(b64)) return json({ error: "Malformed audio base64" }, 400, cors);
  let bytes;
  try {
    const binary = atob(b64);
    bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  } catch { return json({ error: "Audio decode failed" }, 400, cors); }

  if (!env.DEEPGRAM_API_KEY) {
    const viaGemini = await geminiTranscribe(env, mime, b64);
    if (viaGemini.ok) return json({ text: viaGemini.text, model: viaGemini.model }, 200, cors);
    return json({ error: "आवाज़ पहचान नहीं चली। [" + viaGemini.error + "]" }, 502, cors);
  }

  const language = String(env.DEEPGRAM_LANG || "multi").replace(/[^\w-]/g, "").slice(0, 12) || "multi";
  const models = [env.DEEPGRAM_MODEL, "nova-3", "nova-2"].filter((m, i, a) => m && a.indexOf(m) === i);
  const errors = [];
  for (const model of models) {
    try {
      const r = await fetch("https://api.deepgram.com/v1/listen?model=" + encodeURIComponent(model) +
        "&language=" + encodeURIComponent(language) + "&smart_format=true&punctuate=true", {
        method: "POST",
        headers: { "Authorization": "Token " + env.DEEPGRAM_API_KEY, "Content-Type": mime },
        body: bytes,
        signal: AbortSignal.timeout(30000)
      });
      if (!r.ok) {
        const err = await apiError("Deepgram(" + model + ")", r);
        errors.push(err.message);
        if ([401, 403, 402].includes(r.status)) break;
        continue;
      }
      const d = await r.json();
      const alternatives = d.results?.channels?.[0]?.alternatives || [];
      return json({ text: String(alternatives[0]?.transcript || ""), model }, 200, cors);
    } catch (e) { errors.push("Deepgram(" + model + ") " + scrub(e?.message)); }
  }
  console.error("stt failed:", errors.join(" ; "));
  const fallback = await geminiTranscribe(env, mime, b64);
  if (fallback.ok) return json({ text: fallback.text, model: fallback.model }, 200, cors);
  errors.push(fallback.error);
  return json({ error: "आवाज़ पहचान (Deepgram) नहीं चली।" +
    (env.HIDE_ERRORS === "1" ? "" : " [" + errors.join(" ; ").slice(0, 600) + "]") }, 502, cors);
}

/* ---------------- POST /vision — Gemini image understanding ---------------- */
async function handleVision(request, env, cors) {
  if (!env.GEMINI_API_KEY) return json({ error: "GEMINI_API_KEY is not configured" }, 503, cors);
  const parsed = await readJson(request, cors);
  if (parsed.error) return parsed.error;
  const input = parsed.body || {};
  const imageBase64 = String(input.imageBase64 || "").replace(/^data:image\/[^;]+;base64,/, "");
  const mimeType = String(input.mimeType || "image/jpeg").toLowerCase();
  const question = String(input.question || "Describe this image and read any visible text.").trim().slice(0, 2000);
  if (!imageBase64) return json({ error: "imageBase64 is required" }, 400, cors);
  if (!["image/jpeg", "image/png", "image/webp"].includes(mimeType)) return json({ error: "Only JPEG, PNG and WebP are supported" }, 415, cors);
  if (imageBase64.length > 7_000_000) return json({ error: "Image too large; choose a smaller image" }, 413, cors);
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(imageBase64)) return json({ error: "Malformed imageBase64" }, 400, cors);
  const model = String(env.GEMINI_VISION_MODEL || "gemini-flash-latest");
  let upstream;
  try {
    upstream = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" +
      encodeURIComponent(model) + ":generateContent", {
      method: "POST",
      headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
      body: JSON.stringify({
        contents: [{ role: "user", parts: [{ text: question }, { inlineData: { mimeType, data: imageBase64 } }] }],
        generationConfig: { temperature: 0.25, maxOutputTokens: 1200 }
      }),
      signal: AbortSignal.timeout(45000)
    });
  } catch (e) {
    return json({ error: "Gemini Vision connection failed", detail: scrub(e?.message) }, 502, cors);
  }
  if (!upstream.ok) {
    const err = await apiError("Gemini Vision", upstream);
    return json({ error: err.message }, upstream.status, cors);
  }
  const result = await upstream.json();
  const reply = (result.candidates?.[0]?.content?.parts || []).filter(p => typeof p.text === "string").map(p => p.text).join("\n").trim();
  if (!reply) return json({ error: result.promptFeedback?.blockReason
    ? "Image request blocked: " + result.promptFeedback.blockReason
    : "Gemini Vision returned an empty response" }, 502, cors);
  return json({ ok: true, reply, model }, 200, cors);
}

/* ---------------- POST /document — PDF analysis via Gemini ---------------- */
async function handleDocument(request, env, cors) {
  if (!env.GEMINI_API_KEY) return json({ error: "GEMINI_API_KEY is not configured" }, 503, cors);
  const parsed = await readJson(request, cors);
  if (parsed.error) return parsed.error;
  const input = parsed.body || {};
  const data = String(input.fileBase64 || "").replace(/^data:application\/pdf;base64,/, "");
  const mimeType = String(input.mimeType || "application/pdf").toLowerCase();
  const fileName = String(input.fileName || "document.pdf").slice(0, 180);
  const question = String(input.question || "Summarize this PDF and extract key facts.").trim().slice(0, 2000);
  if (!data) return json({ error: "fileBase64 is required" }, 400, cors);
  if (mimeType !== "application/pdf") return json({ error: "Only PDF files are supported" }, 415, cors);
  if (data.length > 7_000_000) return json({ error: "PDF too large; maximum upload is approximately 5 MB" }, 413, cors);
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(data)) return json({ error: "Malformed fileBase64" }, 400, cors);
  const model = String(env.GEMINI_DOCUMENT_MODEL || env.GEMINI_VISION_MODEL || "gemini-flash-latest");
  let upstream;
  try {
    upstream = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" +
      encodeURIComponent(model) + ":generateContent", {
      method: "POST",
      headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
      body: JSON.stringify({
        contents: [{ role: "user", parts: [
          { text: "The attached file is named " + fileName + ". " + question },
          { inlineData: { mimeType: "application/pdf", data } }
        ] }],
        generationConfig: { temperature: 0.2, maxOutputTokens: 1600 }
      }),
      signal: AbortSignal.timeout(60000)
    });
  } catch (e) {
    return json({ error: "Gemini document connection failed", detail: scrub(e?.message) }, 502, cors);
  }
  if (!upstream.ok) {
    const err = await apiError("Gemini document", upstream);
    return json({ error: err.message }, upstream.status, cors);
  }
  const result = await upstream.json();
  const reply = (result.candidates?.[0]?.content?.parts || []).filter(p => typeof p.text === "string").map(p => p.text).join("\n").trim();
  if (!reply) return json({ error: "Gemini returned an empty document analysis" }, 502, cors);
  return json({ ok: true, reply, model, fileName }, 200, cors);
}

const STUDIO_HTML = `<!doctype html>
<html lang="hi"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex">
<title>NexolaAI Voice Studio</title>
<style>
:root{color-scheme:dark;--bg:#07121f;--card:#0d2038;--line:#1c3a5c;--ink:#e6f4ff;--mut:#8fb0cc;--acc:#38d6f5;--bad:#ff6b7a;--ok:#5be0a0}
*{box-sizing:border-box}
body{margin:0;padding:16px;background:var(--bg);color:var(--ink);font:16px/1.45 system-ui,sans-serif}
body{background:linear-gradient(rgba(255,255,255,.012),rgba(255,255,255,.012)),var(--bg)}
.avatar-gallery{position:relative;z-index:30;display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:7px;margin:10px 0 6px;pointer-events:auto;touch-action:pan-y}
.avatar-tile{position:relative;z-index:31;touch-action:manipulation;-webkit-tap-highlight-color:transparent;-webkit-user-select:none;user-select:none;pointer-events:auto;padding:5px!important;margin:0!important;min-width:0;background:#081a2e!important;border:1px solid var(--line)!important;border-radius:12px!important;overflow:hidden;display:flex;flex-direction:column;gap:5px;align-items:stretch}
.avatar-tile.active{border-color:var(--acc)!important;box-shadow:0 0 0 1px rgba(56,214,245,.28),0 0 14px rgba(56,214,245,.12)}
.avatar-face{pointer-events:none;display:block;width:100%;aspect-ratio:3/4;border-radius:8px;background-image:var(--avatar-strip);background-repeat:no-repeat;background-size:500% 100%;background-position:center;filter:saturate(.96)}
.avatar-tile .avatar-name{font-size:10px;line-height:1.2;color:var(--ink);font-weight:650;text-align:center;white-space:nowrap}
@media(max-width:360px){.avatar-gallery{gap:4px}.avatar-tile{padding:3px!important}.avatar-tile .avatar-name{font-size:9px}}
h1{font-size:20px;margin:0 0 4px;letter-spacing:.08em;color:var(--acc)}
p.s{margin:0 0 14px;color:var(--mut);font-size:14px}
.card{position:relative;isolation:isolate;background:var(--card);border:1px solid var(--line);border-radius:14px;padding:14px;margin-bottom:14px}
h2{font-size:15px;margin:0 0 10px;color:var(--acc)}
label{display:block;font-size:13px;color:var(--mut);margin:10px 0 4px}
input,select,textarea{position:relative;z-index:20;pointer-events:auto;touch-action:manipulation;width:100%;padding:11px;border-radius:10px;border:1px solid var(--line);background:#081a2e;color:var(--ink);font:inherit}
textarea{min-height:92px;resize:vertical}
button{position:relative;z-index:20;touch-action:manipulation;-webkit-tap-highlight-color:transparent;-webkit-user-select:none;user-select:none;pointer-events:auto;padding:11px 14px;border-radius:10px;border:1px solid var(--acc);background:#0b3a52;color:var(--ink);font:inherit;margin:8px 8px 0 0}
button.g{background:transparent;border-color:var(--line);color:var(--mut)}
button:disabled{opacity:.5}
.row{display:flex;gap:8px}.row>*{flex:1}
.out{margin-top:10px;font-size:14px;word-break:break-word;white-space:pre-wrap}
.bad{color:var(--bad)}.ok{color:var(--ok)}
code{background:#081a2e;padding:2px 6px;border-radius:6px;font-size:13px}
audio{width:100%;margin-top:10px}
</style></head><body>
<h1>VOICE STUDIO</h1>
<p class="s">हर अवतार की अपनी अलग आवाज़ बनाओ, सुनो, फिर चुनो। एक अवतार की आवाज़ दूसरे को कभी नहीं मिलती।</p>

<div class="card"><h2>1. Admin token</h2>
<input id="token" type="password" autocomplete="off" placeholder="ADMIN_TOKEN (Cloudflare secret)">
<button id="btnState">स्थिति देखो</button>
<div id="state" class="out"></div></div>

<div class="card"><h2>2. आवाज़ बनाओ</h2>
<label>अवतार</label>
<div id="avatarGallery" class="avatar-gallery" style="--avatar-strip:url('data:image/jpeg;base64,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')" aria-label="अवतार चुनें"><button type="button" class="avatar-tile active" data-avatar="jarvis" aria-label="JARVIS"><span class="avatar-face" style="background-position:0%"></span><span class="avatar-name">JARVIS</span></button><button type="button" class="avatar-tile" data-avatar="friday" aria-label="FRIDAY"><span class="avatar-face" style="background-position:25%"></span><span class="avatar-name">FRIDAY</span></button><button type="button" class="avatar-tile" data-avatar="ultron" aria-label="ULTRON"><span class="avatar-face" style="background-position:50%"></span><span class="avatar-name">ULTRON</span></button><button type="button" class="avatar-tile" data-avatar="nexula" aria-label="NEXULA"><span class="avatar-face" style="background-position:75%"></span><span class="avatar-name">NEXULA</span></button><button type="button" class="avatar-tile" data-avatar="riya" aria-label="RIYA"><span class="avatar-face" style="background-position:100%"></span><span class="avatar-name">RIYA</span></button></div><select id="avatar"><option value="jarvis">Jarvis</option><option value="friday">Friday</option><option value="ultron">Ultron</option><option value="nexula">Nexula</option><option value="riya">Riya</option></select>
<label>तैयार नमूने (छूने पर नीचे भर जाएगा)</label>
<div id="presets"></div>
<label>आवाज़ का वर्णन (उम्र, गहराई, लहजा; छोटा और साफ़ रखो)</label>
<textarea id="desc" placeholder="A deep-voiced gentleman in his fifties..."></textarea>
<div class="row"><div><label>भाषा</label><select id="lang"><option value="hi-IN">hi-IN</option><option value="en-GB">en-GB</option><option value="en-IN">en-IN</option><option value="en-US">en-US</option></select></div>
<div><label>लिंग</label><select id="gender"><option value="male">male</option><option value="female">female</option><option value="">न बताओ</option></select></div></div>
<button id="btnDesign">आवाज़ बनाओ</button>
<div id="designOut" class="out"></div>
<audio id="sample" controls hidden></audio></div>

<div class="card"><h2>3. सुनकर परखो</h2>
<label>बुलवाने वाली लाइन</label>
<textarea id="line"></textarea>
<label>इस अवतार की Voice Studio ID</label>
<input id="vid" placeholder="voice_... (ऊपर बनाने पर अपने-आप भर जाएगी)">
<button id="btnSpeak">बोलकर सुनाओ</button>
<audio id="spoken" controls hidden></audio>
<div id="speakOut" class="out"></div>
<button id="btnSave">यही आवाज़ इस अवतार की पक्की करो</button>

<div id="saveOut" class="out"></div></div>

<script>
var $ = function (id) { return document.getElementById(id); };
var PRESETS = {
  jarvis: [
    { n: "क्लासिक ब्रिटिश सज्जन", l: "en-GB", g: "male", d: "A distinguished British gentleman in his early fifties with a deep, warm baritone and calm chest resonance. Crisp received-pronunciation diction, unhurried and quietly authoritative, with a faint dry smile in the voice. Fluent, natural Hindi and English." },
    { n: "दमदार और गहरी", l: "en-GB", g: "male", d: "A powerful, deep-voiced British gentleman in his late forties: rich low baritone, commanding presence and effortless authority, polished and controlled, never loud. Clear, natural Hindi and English." },
    { n: "भारतीय रईस सज्जन", l: "hi-IN", g: "male", d: "A refined, deep-voiced Indian gentleman in his fifties with a warm low baritone, calm authority and impeccable diction. Speaks natural Hindi with polished English words and a subtle dry wit." }
  ]
};
var LINES = {
  jarvis: "जी सर, सब सिस्टम ऑनलाइन हैं। अगर मुझे कहने की इजाज़त हो, तो आज की मीटिंग से पहले आपको पंद्रह मिनट का आराम मिल सकता है। Shall I clear your evening, sir?"
};
var lastId = "";
var NL = String.fromCharCode(10);
var AVATAR_PHOTO = "data:image/jpeg;base64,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";
var AVATAR_LIST = [{id:"jarvis",name:"JARVIS",pos:"0%"},{id:"friday",name:"FRIDAY",pos:"25%"},{id:"ultron",name:"ULTRON",pos:"50%"},{id:"nexula",name:"NEXULA",pos:"75%"},{id:"riya",name:"RIYA",pos:"100%"}];
function renderAvatarGallery(){var host=$("avatarGallery");host.textContent="";AVATAR_LIST.forEach(function(a){var b=document.createElement("button");b.type="button";b.className="avatar-tile";b.setAttribute("data-avatar",a.id);var face=document.createElement("span");face.className="avatar-face";face.style.backgroundImage="url('" + AVATAR_PHOTO + "')";face.style.backgroundPosition=a.pos;var name=document.createElement("span");name.className="avatar-name";name.textContent=a.name;b.appendChild(face);b.appendChild(name);b.onclick=function(){$("avatar").value=a.id;fillAvatar();};host.appendChild(b);});}

function tok() { var t = $("token").value.trim(); try { sessionStorage.setItem("vt", t); } catch (e) {} return t; }
try { $("token").value = sessionStorage.getItem("vt") || ""; } catch (e) {}
function post(path, payload, wantAudio) {
  return fetch(path, { method: "POST", headers: { "Content-Type": "application/json", "x-admin-token": tok() }, body: JSON.stringify(payload || {}) })
    .then(function (r) {
      if (wantAudio && r.ok) return r.blob().then(function (b) { return { ok: true, blob: b }; });
      return r.text().then(function (t) { var j; try { j = JSON.parse(t); } catch (e) { j = { error: t.slice(0, 300) }; } return { ok: r.ok, status: r.status, data: j }; });
    });
}
function say(el, msg, cls) { el.textContent = msg; el.className = "out " + (cls || ""); }
function errText(r) { return "HTTP " + r.status + ": " + (r.data && (r.data.error || r.data.raw) || "error") + (r.data && r.data.detail ? " (" + r.data.detail + ")" : ""); }
function fillAvatar() {
  var a = $("avatar").value, box = $("presets"); box.textContent = "";
  Array.prototype.forEach.call($("avatarGallery").children,function(card){card.classList.toggle("active",card.getAttribute("data-avatar")===a);});
  $("line").value = LINES[a] || "जी सर, मैं आपकी बात सुन रहा हूँ।";
  (PRESETS[a] || []).forEach(function (p) {
    var b = document.createElement("button"); b.className = "g"; b.textContent = p.n;
    b.onclick = function () { $("desc").value = p.d; $("lang").value = p.l; $("gender").value = p.g; };
    box.appendChild(b);
  });
}
$("avatar").onchange = fillAvatar; renderAvatarGallery(); fillAvatar();
$("btnState").onclick = function () {
  say($("state"), "देख रहा हूँ...");
  post("/voice-state", {}).then(function (r) {
    if (!r.ok) return say($("state"), errText(r), "bad");
    say($("state"), r.data.avatars.map(function (a) { return a.avatar + ": " + (a.source === "missing" ? "Voice Studio voice नहीं मिली" : "Voice Studio (" + a.source + ") " + a.voiceId) + (a.candidateVoiceId ? " | नई pending: " + a.candidateVoiceId : ""); }).join(NL), "ok");
  }).catch(function (e) { say($("state"), String(e), "bad"); });
};
$("btnDesign").onclick = function () {
  var btn = $("btnDesign"); btn.disabled = true; say($("designOut"), "आवाज़ बन रही है, 20-40 सेकंड रुको...");
  post("/voice-design", { avatar: $("avatar").value, description: $("desc").value, language_code: $("lang").value, gender: $("gender").value, display_name: $("avatar").value + " " + new Date().toISOString().slice(0, 16) })
    .then(function (r) {
      btn.disabled = false;
      if (!r.ok) return say($("designOut"), errText(r), "bad");
      lastId = r.data.id; $("vid").value = lastId;
      say($("designOut"), "बन गई: " + lastId + NL + "नीचे नमूना सुनो, फिर 3 में अपनी लाइन बुलवाओ।", "ok");
      if (r.data.sample && r.data.sample.data) { var a = $("sample"); a.src = "data:" + r.data.sample.mimeType + ";base64," + r.data.sample.data; a.hidden = false; a.play().then(function () { say($("designOut"), "Voice ID: " + lastId + NL + "नमूने का playback शुरू हुआ।", "ok"); }).catch(function (e) { say($("designOut"), "Voice ID बनी है, लेकिन नमूना नहीं चला। Audio controls में Play दबाएँ। " + (e && e.message || ""), "bad"); }); }
    }).catch(function (e) { btn.disabled = false; say($("designOut"), String(e), "bad"); });
};
$("btnSpeak").onclick = function () {
  var btn = $("btnSpeak"); btn.disabled = true; say($("speakOut"), "बोल रहा हूँ...");
  post("/voice-test", { avatar: $("avatar").value, voiceId: $("vid").value.trim(), text: $("line").value }, true)
    .then(function (r) {
      btn.disabled = false;
      if (!r.ok) return say($("speakOut"), errText(r), "bad");
      var a = $("spoken"); if (!r.blob || r.blob.size < 44) return say($("speakOut"), "ऑडियो खाली या अमान्य है।", "bad");
      a.src = URL.createObjectURL(r.blob); a.hidden = false;
      a.play().then(function () { say($("speakOut"), "Custom Voice playback शुरू हुआ। अच्छी लगे तो नीचे 'पक्की करो' दबाओ।", "ok"); }).catch(function (e) { say($("speakOut"), "ऑडियो बना है, लेकिन playback शुरू नहीं हुआ। नीचे Play दबाएँ। " + (e && e.message || ""), "bad"); });
    }).catch(function (e) { btn.disabled = false; say($("speakOut"), String(e), "bad"); });
};
function save(id) {
  post("/voice-save", { avatar: $("avatar").value, voiceId: id }).then(function (r) {
    if (!r.ok) return say($("saveOut"), errText(r), "bad");
    say($("saveOut"), "पक्का हो गया। अब इस अवतार की Voice Studio voice लॉक है।", "ok");
  }).catch(function (e) { say($("saveOut"), String(e), "bad"); });
}
$("btnSave").onclick = function () { var id = $("vid").value.trim(); if (!id) return say($("saveOut"), "पहले आवाज़ बनाओ या voice id भरो।", "bad"); save(id); };

</script>
\n</body></html>`;

/* ---------------- Voice Studio (admin only; needs the ADMIN_TOKEN secret) ---------------- */
const ADMIN_PATHS = new Set(["/voice-studio", "/voice-state", "/voice-design", "/voice-test", "/voice-save"]);
const ADMIN_MAX_FAILS_PER_HOUR = 10;

function adminTokenMatches(request, env) {
  const expected = String(env.ADMIN_TOKEN || "");
  const given = String(request.headers.get("x-admin-token") || "");
  if (expected.length < 16 || given.length !== expected.length) return false;
  let diff = 0;
  for (let i = 0; i < expected.length; i++) diff |= expected.charCodeAt(i) ^ given.charCodeAt(i);
  return diff === 0;
}

async function voiceState(env) {
  const saved = {}, candidates = {};
  try { const rows = await env.DB.prepare("SELECT avatar, voice_id FROM avatar_voice").all(); for (const row of rows?.results || []) saved[row.avatar] = row.voice_id; } catch {}
  try { const rows = await env.DB.prepare("SELECT avatar, voice_id FROM avatar_voice_candidates").all(); for (const row of rows?.results || []) candidates[row.avatar] = row.voice_id; } catch {}
  return Object.keys(HUMAN_VOICES).map(avatar => { const fromEnv = String(env["VOICE_ID_" + avatar.toUpperCase()] || "").trim(); const source = VOICE_ID_RE.test(fromEnv) ? "env" : (saved[avatar] ? "saved" : "missing"); return { avatar, source, voiceId: source === "env" ? fromEnv : (saved[avatar] || ""), candidateVoiceId: candidates[avatar] || "" }; });
}
async function voiceCandidateAllowed(env, avatar, voiceId) { const rows = await env.DB.prepare("SELECT voice_id FROM avatar_voice WHERE avatar = ? UNION SELECT voice_id FROM avatar_voice_candidates WHERE avatar = ?").bind(avatar,avatar).all(); return (rows?.results || []).some(row => row.voice_id === voiceId) || String(env["VOICE_ID_" + avatar.toUpperCase()] || "").trim() === voiceId; }
async function handleAdmin(request, env, url) {
  const noStore = { "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff", "X-Robots-Tag": "noindex" };
  if (String(env.ADMIN_TOKEN || "").length < 16) return json({ error: "Not found" }, 404, noStore);
  if (request.method === "GET" && url.pathname === "/voice-studio") {
    return new Response(STUDIO_HTML, {
      status: 200,
      headers: {
        ...noStore,
        "Content-Type": "text/html; charset=utf-8",
        "Content-Security-Policy": "default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; media-src blob: data:; base-uri 'none'; form-action 'none'"
      }
    });
  }
  if (request.method !== "POST") return json({ error: "Method not allowed" }, 405, noStore);
  if (!env.DB) return json({ error: "D1 database binding missing" }, 503, noStore);
  try {
    await ensureSchema(env);
    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    const failKey = "adminfail:" + Math.floor(Date.now() / 3600000) + "|" + ip;
    const fails = await env.DB.prepare("SELECT n FROM claude_usage WHERE day = ?").bind(failKey).first();
    if (fails && Number(fails.n) >= ADMIN_MAX_FAILS_PER_HOUR) {
      return json({ error: "Too many failed attempts. Try again in an hour." }, 429, noStore);
    }
    if (!adminTokenMatches(request, env)) {
      await bump(env, "claude_usage", "day", failKey);
      return json({ error: "Wrong admin token" }, 401, noStore);
    }
    const parsed = await readJson(request, noStore);
    if (parsed.error) return parsed.error;
    const body = parsed.body || {};
    const avatar = String(body.avatar || "").trim().toLowerCase();
    const needAvatar = () => Object.prototype.hasOwnProperty.call(HUMAN_VOICES, avatar);

    if (url.pathname === "/voice-state") {
      return json({ ok: true, avatars: await voiceState(env) }, 200, noStore);
    }

    if (url.pathname === "/voice-design") {
      if (!needAvatar()) return json({ error: "Unknown avatar" }, 400, noStore);
      if (!(env.GEMINI_API_KEY || env.GEMINI)) return json({ error: "GEMINI_API_KEY is not configured" }, 503, noStore);
      const description = String(body.description || "").replace(/\s+/g, " ").trim().slice(0, 600);
      if (description.length < 20) return json({ error: "Voice description is too short (20+ characters)" }, 400, noStore);
      const language = /^[a-z]{2,3}(-[A-Z]{2})?$/.test(String(body.language_code || "")) ? String(body.language_code) : "hi-IN";
      const voice = {
        type: "prompted",
        display_name: String(body.display_name || (avatar + " voice")).replace(/[^\w .-]/g, "").slice(0, 60) || (avatar + " voice"),
        language_code: language,
        prompted: { input: description }
      };
      if (["male", "female"].includes(String(body.gender || ""))) voice.gender = String(body.gender);
      let upstream;
      try {
        upstream = await fetch("https://generativelanguage.googleapis.com/v1beta/voices", {
          method: "POST",
          headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY || env.GEMINI },
          body: JSON.stringify({ store: true, voice }),
          signal: AbortSignal.timeout(60000)
        });
      } catch (e) {
        return json({ error: "Voice design connection failed", detail: scrub(e?.message) }, 502, noStore);
      }
      if (!upstream.ok) {
        const detail = await upstreamDetail(upstream);
        return json({ error: "Voice design HTTP " + upstream.status + (detail ? " - " + detail : "") }, upstream.status, noStore);
      }
      let created;
      try { created = await upstream.json(); }
      catch { return json({ error: "Voice design returned invalid JSON" }, 502, noStore); }
      const id = String(created.id || created.name || "").replace(/^voices\//, "");
      if (!VOICE_ID_RE.test(id)) {
        return json({ error: "Voice design returned no usable voice id", keys: Object.keys(created || {}).slice(0, 12) }, 502, noStore);
      }
      await env.DB.prepare("INSERT INTO avatar_voice_candidates (avatar, voice_id, updated) VALUES (?, ?, ?) ON CONFLICT(avatar) DO UPDATE SET voice_id = excluded.voice_id, updated = excluded.updated").bind(avatar, id, Date.now()).run();
      const sample = created.sample_audio || created.sampleAudio || null;
      return json({
        ok: true,
        id,
        displayName: created.display_name || created.displayName || voice.display_name,
        sample: sample && sample.data ? { mimeType: sample.mime_type || sample.mimeType || "audio/wav", data: sample.data } : null
      }, 200, noStore);
    }

    if (url.pathname === "/voice-test") {
      if (!needAvatar()) return json({ error: "Unknown avatar" }, 400, noStore);
      const text = String(body.text || "").replace(/\s+/g, " ").trim().slice(0, 400); if (!text) return json({ error: "text missing" }, 400, noStore);
      const picked = String(body.voiceId || "").trim(), voice = picked || await designedVoiceId(env, avatar);
      if (!VOICE_ID_RE.test(voice)) return json({ error: "इस अवतार की कोई Voice Studio voice उपलब्ध नहीं है।" }, 409, noStore);
      if (!(await voiceCandidateAllowed(env, avatar, voice))) return json({ error: "Strict Voice Lock: यह Voice ID इस अवतार को assign नहीं है।" }, 403, noStore);
      const out = await geminiSpeak(env, voice, HUMAN_VOICES[avatar].style, text);
      if (!out.ok) return json(out.detail ? { error: out.error, detail: out.detail } : { error: out.error }, out.status || 502, noStore);
      return new Response(out.bytes, { status:200, headers:{ ...noStore, "Content-Type":"audio/wav", "Content-Length":String(out.bytes.byteLength), "X-NexolaAI-Avatar":avatar, "X-NexolaAI-Voice":voice } });
    }
    if (url.pathname === "/voice-save") {
      if (!needAvatar()) return json({ error: "Unknown avatar" }, 400, noStore);
      const voiceId = String(body.voiceId || "").trim();
      if (!VOICE_ID_RE.test(voiceId)) return json({ error: "Valid Voice Studio voice ID required; existing assignment was not changed." }, 400, noStore);
      if (!(await voiceCandidateAllowed(env, avatar, voiceId))) return json({ error: "Strict Voice Lock: यह Voice ID इस अवतार के लिए बनाई/सेव नहीं हुई है।" }, 403, noStore);
      const otherSaved = await env.DB.prepare("SELECT avatar FROM avatar_voice WHERE voice_id = ? AND avatar <> ? LIMIT 1").bind(voiceId,avatar).first();
      const otherCandidate = await env.DB.prepare("SELECT avatar FROM avatar_voice_candidates WHERE voice_id = ? AND avatar <> ? LIMIT 1").bind(voiceId,avatar).first();
      if (otherSaved || otherCandidate) return json({ error: "Strict Voice Lock: यह आवाज़ दूसरे अवतार को assign है।" }, 409, noStore);
      await env.DB.prepare("INSERT INTO avatar_voice (avatar, voice_id, updated) VALUES (?, ?, ?) ON CONFLICT(avatar) DO UPDATE SET voice_id = excluded.voice_id, updated = excluded.updated").bind(avatar,voiceId,Date.now()).run();
      await env.DB.prepare("DELETE FROM avatar_voice_candidates WHERE avatar = ? AND voice_id = ?").bind(avatar,voiceId).run();
      voiceIdCache.delete(avatar); return json({ ok:true, avatars:await voiceState(env) },200,noStore);
    }    return json({ error: "Not found" }, 404, noStore);
  } catch (e) {
    console.error("admin error:", e?.stack || e);
    return json({ error: "Server error [" + scrub(e?.message) + "]" }, 500, noStore);
  }
}

/* ---------------- Status endpoint ---------------- */
function statusPayload(env) {
  return {
    service: "NexolaAI",
    version: VERSION,
    status: "running",
    voiceLock: { mode: "strict", avatars: Object.keys(HUMAN_VOICES), deviceUses: "nexula" },
    routes: Object.fromEntries(Object.keys(ROUTES).map(key => [key, routeOrder(env, key)])),
    endpoints: ["/", "/status", "/chat", "/tts", "/tts-human", "/tts-human/jarvis", "/tts-human/ultron", "/tts-human/friday", "/tts-human/nexula", "/tts-human/riya", "/stt", "/vision", "/document"],
    configured: {
      origin: allowedOrigins(env).length > 0,
      db: !!env.DB,
      cloudflare: !!env.AI,
      deepgram: !!env.DEEPGRAM_API_KEY,
      claude: !!(env.ANTHROPIC_API_KEY || env.CLAUDE_API_KEY),
      openai: !!env.OPENAI_API_KEY,
      gemini: !!(env.GEMINI_API_KEY || env.GEMINI),
      tts: !!(env.ELEVENLABS_API_KEY && env.ELEVENLABS_VOICE_ID),
      geminiTts: !!(env.GEMINI_API_KEY || env.GEMINI),
      voiceStudio: String(env.ADMIN_TOKEN || "").length >= 16,
      search: !!env.TAVILY_API_KEY
    }
  };
}

/* ---------------- Worker entry ---------------- */
export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    const origin = request.headers.get("Origin") || "";
    const cors = corsHeaders(origin, env);

    if (request.method === "OPTIONS") {
      if (origin && !allowedOrigins(env).includes(origin)) return new Response(null, { status: 403, headers: cors });
      return new Response(null, { status: 204, headers: cors });
    }

    if (ADMIN_PATHS.has(url.pathname)) return await handleAdmin(request, env, url);

    if (request.method === "GET" && (url.pathname === "/" || url.pathname === "/status")) {
      if (origin && !allowedOrigins(env).includes(origin)) return json({ error: "Origin not allowed" }, 403, cors);
      return json(statusPayload(env), 200, cors);
    }

    if (request.method !== "POST") return json({ error: "Method not allowed" }, 405, cors);
    // Browser requests are origin-checked. Native Android clients often have no Origin header,
    // so they are allowed through this check and remain protected by rate limiting and user validation.
    if (origin && !allowedOrigins(env).includes(origin)) return json({ error: "Origin not allowed" }, 403, cors);

    if (!env.DB) return json({ error: "D1 database binding missing" }, 503, cors);
    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    try {
      await ensureSchema(env);
      const quota = await rateLimit(env, ip, url.pathname.slice(1));
      if (!quota.allowed) {
        return json({
          error: "इस endpoint की hourly request limit पूरी हो गई है। कुछ देर बाद कोशिश करें।",
          code: "ENDPOINT_RATE_LIMIT",
          endpoint: quota.route,
          limitPerHour: quota.limit,
          requestsThisHour: quota.count
        }, 429, cors);
      }
      switch (url.pathname) {
        case "/chat": return await handleChat(request, env, cors, ctx);
        case "/tts": return await handleTTS(request, env, cors);
        case "/tts-human": return await handleTtsHuman(request, env, cors);
        case "/tts-human/jarvis": return await handleTtsHuman(request, env, cors, "jarvis");
        case "/tts-human/ultron": return await handleTtsHuman(request, env, cors, "ultron");
        case "/tts-human/friday": return await handleTtsHuman(request, env, cors, "friday");
        case "/tts-human/nexula": return await handleTtsHuman(request, env, cors, "nexula");
        case "/tts-human/riya": return await handleTtsHuman(request, env, cors, "riya");
        case "/stt": return await handleSTT(request, env, cors);
        case "/vision": return await handleVision(request, env, cors);
        case "/document": return await handleDocument(request, env, cors);
        default: return json({ error: "Not found" }, 404, cors);
      }
    } catch (e) {
      console.error("worker error:", e?.stack || e);
      const detail = env.HIDE_ERRORS === "1" ? "" : " [" + scrub(e?.message) + "]";
      return json({ error: "Server error" + detail }, 500, cors);
    }
  }
};