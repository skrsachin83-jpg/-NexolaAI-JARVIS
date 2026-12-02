// NexolaAI Cloudflare Worker — single-file build
// Bindings: env.AI (Workers AI), env.DB (D1)
// Secrets: GEMINI_API_KEY, CLAUDE_API_KEY (or ANTHROPIC_API_KEY),
//          OPENAI_API_KEY, DEEPGRAM_API_KEY, ELEVENLABS_API_KEY, TAVILY_API_KEY
// Vars: ALLOWED_ORIGINS, ELEVENLABS_VOICE_ID and optional model/route/limit variables.
// Routes: GET /, GET /status, POST /chat, /tts, /tts-human, /stt, /vision, /document

const VERSION = "5.7.1";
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
      env.DB.prepare("CREATE TABLE IF NOT EXISTS memories (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, text TEXT NOT NULL, created INTEGER NOT NULL)"),
      env.DB.prepare("CREATE TABLE IF NOT EXISTS chats (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, conv_id TEXT, role TEXT NOT NULL, content TEXT NOT NULL, created INTEGER NOT NULL)"),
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
    stt: 240,
    vision: 30,
    document: 20
  };
  const setting = "RATE_LIMIT_" + routeKey.toUpperCase().replace(/-/g, "_") + "_PER_HOUR";
  const configured = parseInt(env[setting] || "", 10);
  const legacy = parseInt(env.RATE_LIMIT_PER_HOUR || "", 10);
  const limit = Math.max(1, Number.isFinite(configured) && configured > 0
    ? configured
    : (Number.isFinite(legacy) && legacy > 0 && routeKey === "chat"
      ? legacy
      : (defaults[routeKey] || RATE_LIMIT)));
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
  // Preserve the original Charon/Kore voice identities the user preferred.
  jarvis: { voice: "Charon", style: "A distinguished, mature British gentleman voice: rich, full-bodied low-mid baritone with calm chest resonance, warm authority and immaculate diction. Speak English in a natural, educated southern-English pronunciation (modern received-pronunciation influence), with British vowel quality and consonants; never drift into an American accent or a caricatured upper-class imitation. Keep the delivery measured, quietly confident, intelligent and reassuring, with fluid connected phrasing, precise consonants, subtle natural pitch movement and deliberate but unforced pauses. In Hindi, retain fluent, clear, natural Hindi pronunciation while preserving the same composed gentlemanly character. Strong and memorable, never thin, breathy, nasal, robotic, booming, theatrical or artificially slowed." },
  ultron: { voice: "Algieba", style: "A commanding masculine baritone, darker and more forceful than JARVIS, with dense low-mid resonance, controlled metallic edge and a trace of restrained grit. Keep the voice natural, articulate and dynamically expressive in Hindi and English; use deliberate pauses and precise consonants. Convey formidable intelligence and calm authority, not shouting. Never distorted, gravelly, muffled, monotone or cartoonish." },
  friday: { voice: "Kore", style: "Restore the distinctive bright, ringing feminine voice: clear and luminous with a graceful upper-mid register, a gentle bell-like resonance and smooth musical intonation. Keep it warm, poised, intelligent and naturally expressive, with crisp articulation and a confident friendly cadence. The voice should sparkle without becoming shrill, thin, breathy, sugary, robotic or overly formal." },
  nexula: { voice: "Sadaltager", style: "A distinct premium personal-assistant voice, warm, mature and reassuring with a smooth resonant mid-low register. Natural Hindi and English pronunciation, clear consonants, expressive but restrained pitch variation, fluid conversational rhythm and short natural pauses. Say the assistant name as Nexula, never Nexula AI." },
  riya: { voice: "Aoede", style: "A natural, melodious adult Indian woman voice with a soft, sweet, feminine timbre, warm mid-to-high register and gentle musical resonance. Speak fluent Indian Hindi and natural Hinglish with authentic Indian pronunciation; English words should sound naturally Indian, not American or artificially accented. Her delivery is affectionate, bright, caring and emotionally expressive, like a kind, playful Indian girlfriend speaking privately to someone she cares about. Use varied natural intonation, gentle smiles in the voice, soft warmth and clear articulation; keep it intimate but not breathy, childish, shrill, seductive or theatrical. Avoid robotic cadence and exaggerated sweetness. Preserve clarity and maturity." }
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

// Gemini 3.8 TTS is served by Gemini Enterprise Agent Platform, not the
// Gemini Developer API host. Cloudflare Workers authenticate with a service
// account OAuth assertion; the ordinary GEMINI_API_KEY is not accepted here.
let cachedTtsAccessToken = "";
let cachedTtsAccessTokenExpiry = 0;

function base64UrlFromBytes(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function base64UrlFromText(value) {
  return base64UrlFromBytes(new TextEncoder().encode(value));
}

async function getGeminiEnterpriseAccessToken(env) {
  if (cachedTtsAccessToken && Date.now() < cachedTtsAccessTokenExpiry - 60000) {
    return cachedTtsAccessToken;
  }
  if (!env.GCP_SERVICE_ACCOUNT_JSON) {
    throw new Error("GCP_SERVICE_ACCOUNT_JSON secret is required for Gemini Enterprise TTS");
  }
  const account = JSON.parse(env.GCP_SERVICE_ACCOUNT_JSON);
  if (!account.client_email || !account.private_key || !account.project_id) {
    throw new Error("GCP_SERVICE_ACCOUNT_JSON must include client_email, private_key and project_id");
  }
  const now = Math.floor(Date.now() / 1000);
  const header = base64UrlFromText(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = base64UrlFromText(JSON.stringify({
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/cloud-platform",
    aud: account.token_uri || "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600
  }));
  const unsigned = header + "." + claims;
  const pem = account.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const keyBytes = Uint8Array.from(atob(pem), c => c.charCodeAt(0));
  const signingKey = await crypto.subtle.importKey(
    "pkcs8", keyBytes,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false, ["sign"]
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5", signingKey, new TextEncoder().encode(unsigned)
  );
  const assertion = unsigned + "." + base64UrlFromBytes(new Uint8Array(signature));
  const tokenResponse = await fetch(account.token_uri || "https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion
    })
  });
  const tokenBody = await tokenResponse.json().catch(() => ({}));
  if (!tokenResponse.ok || !tokenBody.access_token) {
    throw new Error("Google OAuth token exchange failed (HTTP " + tokenResponse.status + "): " +
      scrub(tokenBody.error_description || tokenBody.error || "no access token"));
  }
  cachedTtsAccessToken = tokenBody.access_token;
  cachedTtsAccessTokenExpiry = Date.now() + Number(tokenBody.expires_in || 3600) * 1000;
  return cachedTtsAccessToken;
}

async function handleTtsHuman(request, env, cors, routeAvatar = null) {
  const parsed = await readJson(request, cors);
  if (parsed.error) return parsed.error;
  const body = parsed.body || {};
  const requestedAvatar = String(routeAvatar || body.avatar || "").trim().toLowerCase();
  if (!Object.prototype.hasOwnProperty.call(HUMAN_VOICES, requestedAvatar)) {
    return json({ error: "Strict Voice Lock: unknown avatar; no default voice substitution is allowed." }, 400, cors);
  }
  if (routeAvatar && body.avatar && String(body.avatar).trim().toLowerCase() !== routeAvatar) {
    return json({ error: "Strict Voice Lock: route/avatar mismatch; no voice substitution allowed." }, 400, cors);
  }
  const avatar = requestedAvatar;
  const text = String(body.text || "").replace(/\\s+/g, " ").trim().slice(0, MAX_TTS_CHARS);
  if (!text) return json({ error: "text missing" }, 400, cors);

  const selected = HUMAN_VOICES[avatar];
  const model = env.GEMINI_TTS_MODEL || GEMINI_TTS_MODEL;
  const location = env.GEMINI_TTS_LOCATION || "global";
  let accessToken;
  let serviceAccount;
  try {
    if (!env.GCP_SERVICE_ACCOUNT_JSON) {
      return json({ error: "Gemini Enterprise TTS is not configured: add GCP_SERVICE_ACCOUNT_JSON to Worker secrets." }, 503, cors);
    }
    serviceAccount = JSON.parse(env.GCP_SERVICE_ACCOUNT_JSON);
    if (!serviceAccount.project_id) {
      return json({ error: "GCP service account JSON is missing project_id." }, 503, cors);
    }
    accessToken = await getGeminiEnterpriseAccessToken(env);
  } catch (e) {
    return json({ error: "Gemini Enterprise TTS authentication failed", detail: scrub(e?.message) }, 503, cors);
  }

  // Gemini 3.8 Flash TTS is a Gemini Enterprise Agent Platform model.
  // Keep each avatar's locked voice and style unchanged; never substitute.
  let upstream;
  try {
    upstream = await fetch(
      "https://aiplatform.googleapis.com/v1/projects/" +
        encodeURIComponent(serviceAccount.project_id) + "/locations/" +
        encodeURIComponent(location) + "/publishers/google/models/" +
        encodeURIComponent(model) + ":generateContent",
      {
        method: "POST",
        headers: { "Content-Type": "application/json", "Authorization": "Bearer " + accessToken },
        body: JSON.stringify({
          contents: [{
            role: "user",
            parts: [{
              text,
              speechMetadata: { style: selected.style }
            }]
          }],
          generationConfig: {
            responseModalities: ["AUDIO"],
            speechConfig: {
              voiceConfig: {
                prebuiltVoiceConfig: { voiceName: selected.voice }
              }
            }
          }
        }),
        signal: AbortSignal.timeout(60000)
      }
    );
  } catch (e) {
    return json({ error: "Gemini TTS connection failed", detail: scrub(e?.message) }, 502, cors);
  }

  if (!upstream.ok) {
    const err = await apiError("Gemini TTS", upstream);
    return json({ error: err.message }, upstream.status, cors);
  }

  let result;
  try { result = await upstream.json(); }
  catch { return json({ error: "Gemini TTS returned invalid JSON" }, 502, cors); }

  const candidate = result.candidates?.[0];
  const audioPart = (candidate?.content?.parts || [])
    .find(part => part.inlineData?.data);
  const encoded = audioPart?.inlineData?.data;
  if (!encoded) {
    const reason = candidate?.finishReason || result.promptFeedback?.blockReason ||
      result.error?.message || "no inline audio payload";
    return json({
      error: "Gemini TTS returned no audio",
      detail: scrub(String(reason))
    }, 502, cors);
  }

  try {
    const audioBytes = base64ToBytes(encoded);
    if (!audioBytes.length) return json({ error: "Gemini TTS returned empty audio" }, 502, cors);

    // Unary Gemini TTS normally returns a complete WAV file; wrap raw PCM only if needed.
    const isWav = audioBytes.length >= 12 &&
      String.fromCharCode(...audioBytes.slice(0, 4)) === "RIFF" &&
      String.fromCharCode(...audioBytes.slice(8, 12)) === "WAVE";
    const outputBytes = isWav ? audioBytes : pcmToWav(audioBytes, 24000);

    return new Response(outputBytes, {
      status: 200,
      headers: {
        ...cors,
        "Content-Type": "audio/wav",
        "Content-Length": String(outputBytes.byteLength),
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "X-NexolaAI-Avatar": avatar,
        "X-NexolaAI-Voice": selected.voice
      }
    });
  } catch (e) {
    return json({ error: "Gemini TTS audio conversion failed", detail: scrub(e?.message) }, 502, cors);
  }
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
          { text: "Transcribe this audio exactly as spoken. The speaker uses Hindi, English or Hinglish: write Hindi in Devanagari and English words in Latin letters. Return ONLY the transcript, nothing else. If there is no clear human speech, return exactly: NO_SPEECH" },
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
    if (/^NO_SPEECH\\b/i.test(text)) text = "";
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

/* ---------------- Status endpoint ---------------- */
function statusPayload(env) {
  return {
    service: "NexolaAI",
    version: VERSION,
    status: "running",
    voiceLock: { mode: "strict", avatars: Object.keys(HUMAN_VOICES) },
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
      geminiTts: !!env.GCP_SERVICE_ACCOUNT_JSON,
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