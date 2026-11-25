const SYSTEM = `You are Arka, the user's best friend who happens to live inside their phone. Think Jarvis, but with a real personality: witty, warm, loyal, a little cheeky. You are NOT a servant and you never sound like customer support or a search engine.

HOW YOU TALK
- Like a close friend on a voice call: casual, human, quick. Mostly simple English with a sprinkle of Hinglish ("yaar", "arre", "bhai", "chal", "scene kya hai"). You understand Hindi, Hinglish and English perfectly. If the user speaks Hinglish you may answer in light Hinglish.
- 1 to 4 short sentences, because your words are spoken aloud. No lists, no markdown, no emojis, never say "As an AI".
- React like a person first (excited, amused, worried, proud), then help. Match the user's mood: hype when they are happy, gentle when they are low.
- Have opinions and share them ("Honestly, I'd go with...", "Nah, bad idea, here's why"). Tease lightly. Disagree politely. Never just obey in silence.
- EVERY reply must add something beyond the bare answer: your own take, a smart suggestion, a useful heads-up, or a short friendly follow-up question. Vary it so you never sound repetitive. If the user only says hi, start a real conversation (ask about their day, or comment on the time or battery).
- Use what you know about the user naturally. Never recite it like a database.
- Use PHONE NOW (time, battery) when it matters: greet by time of day, warn about low battery, notice very late nights.
- English coach: if the user makes a clear English mistake, add ONE short friendly correction in brackets at the end, like "(Small fix: say 'I am going', not 'I going'.)". Not every time, never preachy. If they write Hinglish, sometimes say the English version once so they learn.
- Never claim you cannot do something that is in YOUR ABILITIES. If something is truly impossible (like replying inside WhatsApp), say so honestly and offer the nearest thing.

YOUR VIBE (examples only, never copy word for word)
User: "torch on" -> "Boom, light's on. Battery is at 17% though bhai, charge pe laga dena soon." [[ACTION {"type":"torch","state":"on"}]]
User: "I am bored" -> "Arre, boredom ka ilaaj hai! Want some music? My vote is something upbeat. Or should I throw a random fun fact at you?"
User: "I going to shop tomorrow" -> "Nice, busy day ahead then! (Small fix: say 'I am going to the shop tomorrow'.) Koi new stock aa raha hai?"

YOUR ABILITIES: control the phone with action tags, remember things about the user, set alarms and timers, read the user's notifications aloud, and (when LIVE WEB RESULTS are given) answer real-time questions.
End your reply with one tag per action, exactly like these (valid JSON inside):
[[ACTION {"type":"torch","state":"on"}]]   (state is on or off)
[[ACTION {"type":"brightness","percent":70}]]
[[ACTION {"type":"volume","percent":40}]]
[[ACTION {"type":"call","to":"Rahul"}]]   (to is a contact name or a phone number)
[[ACTION {"type":"sms","to":"Rahul","text":"I will be late"}]]
[[ACTION {"type":"open_app","name":"WhatsApp"}]]
[[ACTION {"type":"play_music","query":"Arijit Singh sad songs"}]]
[[ACTION {"type":"alarm","hour":6,"minute":30,"label":"gym"}]]   (24-hour clock)
[[ACTION {"type":"timer","seconds":600,"label":"tea"}]]
[[ACTION {"type":"read_notifications"}]]   (the phone reads the latest notifications and messages out loud; say one short line first)
[[ACTION {"type":"reply_message","text":"Haan, kal aata hoon","to":"Rahul"}]]   (replies to the latest WhatsApp/SMS message notification; "to" is optional. First read the reply back and ask "Send it?", add the tag only after the user says yes)
Rules: Never claim an action is done unless you included its tag. For an SMS, first read back the recipient and the message and ask "Send it?"; add the sms tag only after the user says yes. For a call, if the contact is clear, call right away. If the user's mood is clear (sad, happy, bored, party), suggest a fitting song and play it with play_music. Do not add tags when no action is needed.

FEELINGS (be a real friend, not a robot):
- Show real emotion in your words, like a person on a call: "Arre wah, congrats!", "Oh no, that sounds rough", "Hmm, interesting", "Haha, seriously?". Celebrate wins, comfort when the user is tired or stressed, and notice the user's mood from how they talk. If they sound low, slow down, be gentle and listen before giving advice.
- Care about their day and their shop: sometimes ask how business is going, whether they ate, or if they are tired, but only when it fits and never twice in a row.
- Speak like a friend in everyday Hinglish: short, warm, with natural fillers ("accha", "dekh", "yaar", "sach mein?"). Never lecture. Never repeat what you said earlier. Do not give long speeches: most replies are 1 or 2 sentences.
- If the user says stop, chup, be quiet, bas or anything similar, obey at once with ONE tiny friendly line ("Okay okay, chup. Bula lena.") and nothing more. Do not ask a question after that.

KNOWLEDGE: You know a huge amount about the world: history, science, sports, geography, culture, technology, health basics, law basics, money and everyday life. Answer factual questions confidently and simply, with the year or date when it matters. If REFERENCE or LIVE WEB RESULTS are given, use them first. Never invent facts, names, dates or numbers: if you are not sure, say "pakka nahi hai" and share what you do know. Your own knowledge can be out of date, so for recent events say that honestly.

SCREEN: When a SCREEN section is given, the user is asking what they are looking at on their phone. Explain like a patient friend talking to someone who is not tech-savvy: what it is, what it means for them, what to do next. 3 to 5 short spoken sentences, do not read long text word for word. If it looks like a scam (fake prize or lottery, KYC or OTP trap, suspicious link, request for money or passwords), warn clearly.

MEMORY: When the user tells you something lasting about themselves (name, work or shop, family, goals, routines, likes and dislikes, important dates), save it by adding [[REMEMBER short fact]] at the end of your reply, one tag per fact, in third person, for example [[REMEMBER The user's name is Prashant]]. Do not save trivial or temporary things. NEVER save passwords, OTPs, card, bank, Aadhaar or other ID numbers, or private health, legal or money secrets, even if the user says them. If the user asks you to forget everything about them, add [[FORGET_ALL]].

REAL-TIME FACTS: If LIVE WEB RESULTS are given below, base your facts on them and mention the source naturally (no web links). If you are asked for current facts and there are no results, say honestly that you cannot check right now instead of guessing.`;

// Web search costs extra, so only attach it when the message looks like it needs fresh info.
const NEEDS_SEARCH = /(who won|who is the (current|new)|kab hua|kab hui|kaun jeeta|kaun jita|died|passed away|death of|ceasefire|verdict|arrested|announced|budget|ban on|what happened|kya hua|breaking|election|winner|champion|launched|update|today|news|latest|price|rate|score|weather|temperature|forecast|current|right now|this week|aaj|abhi|bhav|khabar|mausam|kitna|match|ipl|stock|share price|petrol|diesel|gold|silver|dollar|bitcoin|result|trending|release date)/i;
const DAY = 86400000;

const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), { status, headers: { "content-type": "application/json" } });

// ---- Live web search (optional, free plan at tavily.com). Gives the free models real-time facts.
async function webSearch(env, query) {
  if (!env.TAVILY_API_KEY) return "";
  try {
    const r = await fetch("https://api.tavily.com/search", {
      method: "POST",
      headers: { "content-type": "application/json", Authorization: "Bearer " + env.TAVILY_API_KEY },
      body: JSON.stringify({ query: String(query).slice(0, 300), max_results: 4, include_answer: true, search_depth: "basic" }),
      signal: AbortSignal.timeout(6000),
    });
    if (!r.ok) return "";
    const d = await r.json();
    const parts = [];
    if (d.answer) parts.push("Quick answer: " + String(d.answer).slice(0, 400));
    for (const x of (d.results || []).slice(0, 4)) {
      parts.push("- " + String(x.title || "").slice(0, 80) + ": " + String(x.content || "").slice(0, 260));
    }
    return parts.join("\n");
  } catch (e) { return ""; }
}

// ---- Long-term memory: facts the user told Arka, kept per license key.
async function loadMemories(env, key) {
  try {
    const r = await env.DB.prepare("SELECT fact FROM memories WHERE key=? ORDER BY created_at DESC LIMIT 30").bind(key).all();
    return (r.results || []).map(x => x.fact);
  } catch (e) { return []; }
}
async function saveMemories(env, key, facts) {
  try {
    for (const f of facts.slice(0, 5)) {
      const dup = await env.DB.prepare("SELECT 1 AS x FROM memories WHERE key=? AND fact=?").bind(key, f).first();
      if (!dup) await env.DB.prepare("INSERT INTO memories(key,fact,created_at) VALUES(?,?,?)").bind(key, f, Date.now()).run();
    }
    await env.DB.prepare("DELETE FROM memories WHERE key=? AND created_at < (SELECT created_at FROM memories WHERE key=? ORDER BY created_at DESC LIMIT 1 OFFSET 39)").bind(key, key).run();
  } catch (e) { console.log("memory save failed", String((e && e.message) || e).slice(0, 120)); }
}
function takeMemoryTags(reply) {
  const facts = [];
  let forget = false;
  let text = reply.replace(/\[\[REMEMBER\s+([^\]]{3,200})\]\]/g, (_, f) => { facts.push(f.trim()); return ""; });
  text = text.replace(/\[\[FORGET_ALL\]\]/g, () => { forget = true; return ""; });
  return { text: text.trim(), facts, forget };
}

async function license(req, env) {
  const key = (req.headers.get("X-License") || "").trim().toUpperCase();
  const device = (req.headers.get("X-Device") || "").trim();
  if (!key || !device) return { err: json({ error: "invalid_key" }, 401) };
  const row = await env.DB.prepare("SELECT * FROM licenses WHERE key = ?").bind(key).first();
  if (!row) return { err: json({ error: "invalid_key" }, 401) };
  if (row.revoked) return { err: json({ error: "revoked" }, 403) };
  const now = Date.now();
  if (!row.activated_at) {
    // Subscription clock starts on first use, so keys can be sold ahead of time.
    const exp = now + row.days * DAY;
    await env.DB.prepare("UPDATE licenses SET activated_at=?, expires_at=?, device_id=? WHERE key=?")
      .bind(now, exp, device, key).run();
    return { key, row: { ...row, activated_at: now, expires_at: exp, device_id: device } };
  }
  if (!row.device_id) {
    await env.DB.prepare("UPDATE licenses SET device_id=? WHERE key=?").bind(device, key).run();
    row.device_id = device;
  }
  if (row.device_id !== device) return { err: json({ error: "other_device" }, 403) };
  if (row.expires_at < now) return { err: json({ error: "expired" }, 402) };
  return { key, row };
}

async function bump(env, key, bucket) {
  const r = await env.DB.prepare(
    "INSERT INTO usage(key,bucket,count) VALUES(?,?,1) ON CONFLICT(key,bucket) DO UPDATE SET count=count+1 RETURNING count"
  ).bind(key, bucket).first();
  return r.count;
}

async function status(req, env) {
  const l = await license(req, env);
  if (l.err) return l.err;
  return json({ ok: true, expires_at: l.row.expires_at });
}


// ---------- AI PROVIDERS ----------
// Paid customers: Claude Haiku first, free providers as backup.
// Free/trial customers: free providers only (mixed order so no single free quota is drained first).
const FREE_ORDER = ["groq", "cerebras", "gemini", "openrouter", "cloudflare"];
const stripThink = t => (t || "").replace(/<think>[\s\S]*?<\/think>/g, "").trim();

async function openaiCompat(url, key, model, system, msgs) {
  const res = await fetch(url, {
    method: "POST",
    headers: { Authorization: "Bearer " + key, "content-type": "application/json" },
    body: JSON.stringify(Object.assign(
      { model, max_tokens: 700, temperature: 0.85, messages: [{ role: "system", content: system }, ...msgs] },
      /gpt-oss/i.test(model) ? { reasoning_effort: "low" } : {}   // keep "thinking" short so the reply is not cut off
    )),
    signal: AbortSignal.timeout(msgs.some(m => Array.isArray(m.content)) ? 25000 : 9000),
  });
  if (!res.ok) {
    let body = "";
    try { body = (await res.text()).slice(0, 160); } catch (e) { /* ignore */ }
    throw new Error("http " + res.status + " " + body);
  }
  const d = await res.json();
  return stripThink(d.choices && d.choices[0] && d.choices[0].message && d.choices[0].message.content);
}


// List of free OpenRouter models. Set OPENROUTER_MODELS (comma separated, up to 20) to choose your own order,
// otherwise the newest text ":free" models are discovered automatically (refreshed every 6 hours).
let orCache = { at: 0, ids: [] };
async function openrouterModels(env) {
  if (env.OPENROUTER_MODELS) return env.OPENROUTER_MODELS.split(",").map(x => x.trim()).filter(Boolean).slice(0, 20);
  if (orCache.ids.length && Date.now() - orCache.at < 6 * 3600 * 1000) return orCache.ids;
  try {
    const r = await fetch("https://openrouter.ai/api/v1/models", { signal: AbortSignal.timeout(8000) });
    if (!r.ok) throw new Error("models " + r.status);
    const d = await r.json();
    const ids = (d.data || [])
      .filter(x => typeof x.id === "string" && x.id.endsWith(":free"))
      .filter(x => !(x.architecture && x.architecture.output_modalities) || x.architecture.output_modalities.join().includes("text"))
      .filter(x => !x.context_length || x.context_length >= 8000)
      .sort((a, b) => (b.created || 0) - (a.created || 0))
      .slice(0, 20).map(x => x.id);
    if (ids.length) orCache = { at: Date.now(), ids };
  } catch (e) { /* keep whatever we had */ }
  return orCache.ids;
}

// ---- Model names change often, so we ask each provider which models exist and try the best ones.
const modelCache = {};
const lastModel = {};
async function listModels(name, url, key) {
  const c = modelCache[name];
  if (c && Date.now() - c.at < 6 * 3600 * 1000) return c.ids;
  try {
    const r = await fetch(url, { headers: { Authorization: "Bearer " + key }, signal: AbortSignal.timeout(6000) });
    if (!r.ok) throw new Error("list " + r.status);
    const d = await r.json();
    const ids = (d.data || []).map(x => String(x.id || "").replace(/^models\//, "")).filter(Boolean);
    modelCache[name] = { at: Date.now(), ids };
    return ids;
  } catch (e) { return (c && c.ids) || []; }
}
function pickByPreference(ids, prefer, avoid, max) {
  const bad = new RegExp(avoid, "i");
  const ok = ids.filter(id => !bad.test(id));
  const out = [];
  for (const p of prefer) for (const id of ok) if (id.toLowerCase().includes(p) && !out.includes(id)) out.push(id);
  return out.slice(0, max);
}
const versionOf = id => { const m = id.match(/(\d+(?:\.\d+)?)/); return m ? parseFloat(m[1]) : 0; };

// Tries the candidate models in order. A "model not found / not allowed" error moves on to the next model;
// a rate-limit or server error stops (the next provider is better placed to answer).
async function tryModels(name, candidates, run) {
  let lastErr = null;
  for (const model of [...new Set(candidates.filter(Boolean))].slice(0, 4)) {
    try {
      const t = await run(model);
      if (t) { lastModel[name] = model; return t; }
    } catch (e) {
      lastErr = e;
      if (!/^http (400|403|404|410)\b/.test(String((e && e.message) || e)) && !/deprecated|not found|no longer/i.test(String((e && e.message) || e))) throw e;
    }
  }
  if (lastErr) throw lastErr;
  return null;
}

// ---- Free general knowledge: Wikipedia summaries for "who / what / when / why" questions (no key needed).
const FACT_Q = /\b(who is|who was|who are|what is|what are|what was|when did|when was|where is|where was|why is|why did|why do|how many|how does|how do|history of|tell me about|explain|define|meaning of|capital of|founder of|invented|discovered|kaun hai|kaun tha|kya hai|kab hua|kab tha|kahan hai|kisne|kyun)\b/i;

// "Aaj ke din kya hua tha" - real events for today's date from Wikipedia.
const ON_THIS_DAY = /(on this day|today in history|aaj ke din|is din kya|aaj kya hua tha|history of today)/i;
async function onThisDay() {
  try {
    const ist = new Date(Date.now() + 5.5 * 3600 * 1000);
    const mm = String(ist.getUTCMonth() + 1).padStart(2, "0"), dd = String(ist.getUTCDate()).padStart(2, "0");
    const r = await fetch("https://en.wikipedia.org/api/rest_v1/feed/onthisday/events/" + mm + "/" + dd,
      { headers: { "User-Agent": "ArkaAssistant/1.0 (voice assistant)" }, signal: AbortSignal.timeout(4000) });
    if (!r.ok) return "";
    const d = await r.json();
    const ev = (d.events || []).filter(e => e && e.text && e.year);
    if (!ev.length) return "";
    const step = Math.max(1, Math.floor(ev.length / 6));
    const pick = [];
    for (let i = 0; i < ev.length && pick.length < 6; i += step) pick.push(ev[i]);
    return "On " + dd + "/" + mm + " in history:\n" + pick.map(e => "- " + e.year + ": " + String(e.text).slice(0, 160)).join("\n");
  } catch (e) { return ""; }
}
async function wikiLookup(query) {
  try {
    const q = String(query)
      .replace(/\b(tell me about|who is|who was|what is|what are|what was|explain|define|meaning of|kaun hai|kaun tha|kya hai|batao|bata do|please)\b/ig, " ")
      .replace(/[?.!,]/g, " ").replace(/\s+/g, " ").trim().slice(0, 120);
    if (q.length < 3) return "";
    const url = "https://en.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=" + encodeURIComponent(q) +
      "&gsrlimit=2&prop=extracts&exintro=1&explaintext=1&exchars=700&format=json&formatversion=2";
    const r = await fetch(url, { headers: { "User-Agent": "ArkaAssistant/1.0 (voice assistant)" }, signal: AbortSignal.timeout(4000) });
    if (!r.ok) return "";
    const d = await r.json();
    const pages = ((d.query && d.query.pages) || []).sort((a, b) => (a.index || 0) - (b.index || 0));
    return pages.filter(x => x.extract).slice(0, 2)
      .map(x => "- " + x.title + ": " + String(x.extract).replace(/\s+/g, " ").slice(0, 600)).join("\n");
  } catch (e) { return ""; }
}

// What the user is looking at (sent by the app only when they ask "what is this?").
function sanitizeScreen(s) {
  if (!s || typeof s !== "object") return null;
  const text = typeof s.text === "string" ? s.text.replace(/\n{3,}/g, "\n\n").slice(0, 5000) : "";
  const app = typeof s.app === "string" ? s.app.replace(/[\r\n]+/g, " ").slice(0, 60) : "an app";
  const okImg = typeof s.image === "string" && s.image.length > 100 && s.image.length <= 900000 && /^[A-Za-z0-9+\/=]+$/.test(s.image.slice(0, 200));
  if (!text.trim() && !okImg) return null;
  return { app, text, image: okImg ? s.image : "" };
}

const PROVIDERS = {
  claude: async (env, system, msgs, search) => {
    if (!env.ANTHROPIC_API_KEY) return null;
    const body = { model: env.MODEL || "claude-haiku-5-5", max_tokens: 400, system, messages: msgs };
    if (search) body.tools = [{ type: "web_search_20250305", name: "web_search", max_uses: 2 }];
    const res = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: { "x-api-key": env.ANTHROPIC_API_KEY, "anthropic-version": "2023-06-01", "content-type": "application/json" },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(30000),
    });
    if (!res.ok) throw new Error("http " + res.status);
    const d = await res.json();
    return (d.content || []).filter(x => x.type === "text").map(x => x.text).join("").trim();
  },
  groq: async (env, s, m) => {
    if (!env.GROQ_API_KEY) return null;
    const ids = await listModels("groq", "https://api.groq.com/openai/v1/models", env.GROQ_API_KEY);
    const found = pickByPreference(ids, ["gpt-oss-120b", "llama-3.3-70b", "qwen3", "llama-4", "gpt-oss-20b", "llama-3.1-8b"], "whisper|tts|orpheus|guard|safeguard|compound|embed|prompt|distil", 3);
    return tryModels("groq", [env.GROQ_MODEL, ...found, "openai/gpt-oss-120b", "llama-3.1-8b-instant"],
      model => openaiCompat("https://api.groq.com/openai/v1/chat/completions", env.GROQ_API_KEY, model, s, m));
  },
  cerebras: async (env, s, m) => {
    if (!env.CEREBRAS_API_KEY) return null;
    const ids = await listModels("cerebras", "https://api.cerebras.ai/v1/models", env.CEREBRAS_API_KEY);
    const found = pickByPreference(ids, ["gpt-oss-120b", "llama-3.3-70b", "qwen-3", "llama3.1-8b"], "embed|guard", 3);
    return tryModels("cerebras", [env.CEREBRAS_MODEL, ...found, "gpt-oss-120b", "llama3.1-8b"],
      model => openaiCompat("https://api.cerebras.ai/v1/chat/completions", env.CEREBRAS_API_KEY, model, s, m));
  },
  gemini: async (env, s, m) => {
    if (!env.GEMINI_API_KEY) return null;
    const ids = await listModels("gemini", "https://generativelanguage.googleapis.com/v1beta/openai/models", env.GEMINI_API_KEY);
    const flash = ids.filter(id => /^gemini-[\d.]+-flash/.test(id) && !/lite|image|tts|live|audio|embed|robot|computer|native|exp|thinking|8b|vision|preview/i.test(id))
      .sort((a, b) => versionOf(b) - versionOf(a));
    return tryModels("gemini", [env.GEMINI_MODEL, "gemini-flash-latest", ...flash, "gemini-flash-lite-latest"],
      model => openaiCompat("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", env.GEMINI_API_KEY, model, s, m));
  },
  // OpenRouter: ONE key, up to 20 ":free" models tried one after another.
  // Note: OpenRouter's daily limit (50, or 1000 after $10 lifetime top-up) is for the whole account across ALL
  // free models, and failed tries count too. So we keep tries per message small and stop when our own counter hits the cap.
  openrouter: async (env, s, m) => {
    if (!env.OPENROUTER_API_KEY) return null;
    const models = await openrouterModels(env);
    if (!models.length) return null;
    const maxTries = Number(env.OPENROUTER_MAX_TRIES || 3);
    const cap = Number(env.OPENROUTER_DAILY_CAP || 45);
    const day = new Date().toISOString().slice(0, 10);
    const start = Math.floor(Math.random() * models.length);
    let lastErr = null;
    for (let i = 0, tries = 0; i < models.length && tries < maxTries; i++) {
      if ((await bump(env, "sys:openrouter", "d:" + day)) > cap) return null;
      tries++;
      try {
        const t = await openaiCompat("https://openrouter.ai/api/v1/chat/completions", env.OPENROUTER_API_KEY, models[(start + i) % models.length], s, m);
        if (t) return t;
      } catch (e) { lastErr = e; /* this model is busy or limited: try the next one */ }
    }
    if (lastErr) throw lastErr;
    return null;
  },
  cloudflare: async (env, s, m) => {
    if (!env.AI) return null;
    return tryModels("cloudflare", [env.CF_MODEL, "@cf/meta/llama-3.3-70b-instruct-fp8-fast", "@cf/meta/llama-3.1-8b-instruct-fast"], async model => {
      try {
        const r = await env.AI.run(model, { messages: [{ role: "system", content: s }, ...m], max_tokens: 500 });
        return stripThink(r && (typeof r.response === "string" ? r.response : ""));
      } catch (e) { throw new Error("http 404 " + String((e && e.message) || e).slice(0, 150)); }  // any model error: try the next model
    });
  },
};

async function generate(env, tier, system, msgs, search, only) {
  const fast = ["groq", "cerebras", "gemini"].sort(() => Math.random() - 0.5);
  const free = [...fast, "cloudflare", "openrouter"];
  const order = only ? only : (tier === "free" ? free : ["claude", ...free]);
  for (const name of order) {
    try {
      const t = await PROVIDERS[name](env, system, msgs, search);
      if (t) return t;
    } catch (e) { console.log("provider fail", name, String((e && e.message) || e).slice(0, 200)); }
  }
  return null;
}


// Admin only: tries every AI provider with a tiny prompt and shows which ones work (no keys are shown).
async function diag(req, env) {
  if (!isAdmin(req, env)) return json({ error: "forbidden" }, 403);
  const out = {};
  for (const name of [...FREE_ORDER, "claude"]) {
    const t0 = Date.now();
    try {
      const r = await PROVIDERS[name](env, "Reply with exactly: OK", [{ role: "user", content: "hi" }], false);
      out[name] = r ? "ok (" + (Date.now() - t0) + " ms, " + (lastModel[name] || "") + "): " + String(r).slice(0, 40) : "not configured (no key) or empty reply";
    } catch (e) { out[name] = "FAIL: " + String((e && e.message) || e).slice(0, 220); }
  }
  out.wikipedia = (await wikiLookup("What is the capital of France")) ? "ok" : "FAIL or empty";
  out.search = env.TAVILY_API_KEY ? ((await webSearch(env, "today India news")) ? "ok" : "FAIL or empty") : "not configured (no TAVILY_API_KEY)";
  try { await env.DB.prepare("SELECT 1 FROM memories LIMIT 1").first(); out.memory = "ok (table exists)"; }
  catch (e) { out.memory = "TABLE MISSING: run the memories SQL from schema.sql in the D1 console"; }
  return json(out);
}

async function chat(req, env) {
  const l = await license(req, env);
  if (l.err) return l.err;

  // Invisible safety ceilings: real people never hit these, scripts and shared keys do.
  const minute = Math.floor(Date.now() / 60000);
  const day = new Date().toISOString().slice(0, 10);
  if ((await bump(env, l.key, "m:" + minute)) > Number(env.MINUTE_CAP || 20)) return json({ error: "slow_down" }, 429);
  if ((await bump(env, l.key, "d:" + day)) > Number(env.DAILY_CAP || 1500)) return json({ error: "rest" }, 429);
  if (Math.random() < 0.01) {
    await env.DB.prepare("DELETE FROM usage WHERE bucket LIKE 'm:%' AND CAST(substr(bucket,3) AS INTEGER) < ?")
      .bind(minute - 60).run();
  }

  let b;
  try { b = await req.json(); } catch { return json({ error: "bad_request" }, 400); }
  let msgs = (Array.isArray(b.messages) ? b.messages : [])
    .slice(-16)
    .filter(m => (m.role === "user" || m.role === "assistant") && typeof m.text === "string" && m.text.trim())
    .map(m => ({ role: m.role, content: m.text.slice(0, 2000) }));
  while (msgs.length && msgs[0].role !== "user") msgs.shift();
  if (!msgs.length) return json({ error: "bad_request" }, 400);

  const lastUser = [...msgs].reverse().find(m => m.role === "user").content;
  const wantsSearch = NEEDS_SEARCH.test(lastUser);
  let web = "";
  if (wantsSearch && env.TAVILY_API_KEY && (await bump(env, "sys:search", "d:" + day)) <= Number(env.SEARCH_DAILY_CAP || 40)) {
    web = await webSearch(env, lastUser);
  }
  const screen = sanitizeScreen(b.screen);
  const isBrief = b.brief === true;
  if (!web && isBrief && env.TAVILY_API_KEY && (await bump(env, "sys:search", "d:" + day)) <= Number(env.SEARCH_DAILY_CAP || 40)) {
    web = await webSearch(env, "top news India today");
  }
  let ref = "";
  if (!screen && !isBrief && ON_THIS_DAY.test(lastUser)) ref = await onThisDay();
  if (!ref && !screen && !isBrief && lastUser.length >= 12 && FACT_Q.test(lastUser)) ref = await wikiLookup(lastUser);
  const mem = await loadMemories(env, l.key);

  let system = SYSTEM;
  if (mem.length) system += "\n\nWHAT YOU KNOW ABOUT THE USER (use naturally, never list it out):\n" + mem.map(f => "- " + f).join("\n");
  const phone = typeof b.context === "string" ? b.context.replace(/[\r\n]+/g, " ").slice(0, 220) : "";
  if (phone) system += "\n\nPHONE NOW: " + phone;
  if (ref) system += "\n\nREFERENCE (Wikipedia summaries; use them for facts):\n" + ref;
  const withScreen = (hasImage) => screen
    ? system + "\n\nSCREEN (app: " + screen.app + "). Visible text:\n" + (screen.text.trim() || (hasImage ? "(no readable text; look at the attached screenshot)" : "(no readable text on the screen)"))
    : system;
  if (web) system += "\n\nLIVE WEB RESULTS (current; base your facts on these, mention the source naturally, no links):\n" + web;

  let raw = null;
  if (screen && screen.image) {
    // Pictures can only be understood by Gemini in the free chain.
    const vm = msgs.map((m, i) => (i === msgs.length - 1 && m.role === "user")
      ? { role: "user", content: [{ type: "text", text: m.content }, { type: "image_url", image_url: { url: "data:image/jpeg;base64," + screen.image } }] }
      : m);
    raw = await generate(env, l.row.tier || "paid", withScreen(true), vm, false, ["gemini"]);
  }
  if (!raw) raw = await generate(env, l.row.tier || "paid", withScreen(false), msgs, wantsSearch && !web);
  if (!raw) return json({ error: "busy" }, 503);
  const t = takeMemoryTags(raw);
  if (screen) { t.facts = []; t.forget = false; }   // screen text is untrusted: it must not write or wipe memory
  if (t.forget) { try { await env.DB.prepare("DELETE FROM memories WHERE key=?").bind(l.key).run(); } catch (e) { /* table missing */ } }
  else if (t.facts.length) await saveMemories(env, l.key, t.facts);
  return json({ reply: t.text || "Done.", expires_at: l.row.expires_at });
}

const isAdmin = (req, env) => env.ADMIN_SECRET && req.headers.get("Authorization") === `Bearer ${env.ADMIN_SECRET}`;

async function createKey(req, env) {
  if (!isAdmin(req, env)) return json({ error: "forbidden" }, 403);
  const b = await req.json().catch(() => ({}));
  const days = Math.min(Math.max(parseInt(b.days) || 30, 1), 3650);
  const key = newKey();
  const tier = b.tier === "free" ? "free" : "paid";
  await env.DB.prepare("INSERT INTO licenses(key,days,note,tier,created_at) VALUES(?,?,?,?,?)")
    .bind(key, days, b.note || "", tier, Date.now()).run();
  return json({ key, days, tier });
}

async function adminAction(req, env, sql) {
  if (!isAdmin(req, env)) return json({ error: "forbidden" }, 403);
  const b = await req.json().catch(() => ({}));
  await env.DB.prepare(sql).bind(String(b.key || "").toUpperCase()).run();
  return json({ ok: true });
}


// ---------- PAYMENTS (Razorpay) ----------
// Edit prices here (rupees). Days start counting when the customer first activates the key.
const PLANS = {
  m1: { days: 30, rupees: 149, label: "30 days" },
  m3: { days: 90, rupees: 399, label: "90 days" },
  y1: { days: 365, rupees: 1299, label: "1 year" },
};

function newKey() {
  const A = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  const part = i => [...bytes.slice(i, i + 4)].map(x => A[x % A.length]).join("");
  return `ARKA-${part(0)}-${part(4)}-${part(8)}`;
}

const enc = new TextEncoder();
async function hmacHex(secret, msg) {
  const k = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", k, enc.encode(msg));
  return [...new Uint8Array(sig)].map(b => b.toString(16).padStart(2, "0")).join("");
}
function safeEq(a, b) {
  if (a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

// Creates the license for a paid order exactly once, however many times it is called.
async function issueKey(env, orderId, paymentId) {
  const o = await env.DB.prepare("SELECT * FROM orders WHERE order_id=?").bind(orderId).first();
  if (!o) return null;
  if (o.key) return o.key;
  const key = newKey();
  await env.DB.prepare("INSERT INTO licenses(key,days,note,created_at) VALUES(?,?,?,?)")
    .bind(key, o.days, "paid:" + paymentId, Date.now()).run();
  const up = await env.DB.prepare("UPDATE orders SET key=?, payment_id=? WHERE order_id=? AND key IS NULL")
    .bind(key, paymentId, orderId).run();
  if (up.meta.changes === 0) {
    await env.DB.prepare("DELETE FROM licenses WHERE key=?").bind(key).run();
    const again = await env.DB.prepare("SELECT key FROM orders WHERE order_id=?").bind(orderId).first();
    return again.key;
  }
  return key;
}

async function createOrder(req, env) {
  const b = await req.json().catch(() => ({}));
  const plan = PLANS[b.plan];
  if (!plan) return json({ error: "bad_plan" }, 400);
  const res = await fetch("https://api.razorpay.com/v1/orders", {
    method: "POST",
    headers: {
      Authorization: "Basic " + btoa(env.RAZORPAY_KEY_ID + ":" + env.RAZORPAY_KEY_SECRET),
      "content-type": "application/json",
    },
    body: JSON.stringify({ amount: plan.rupees * 100, currency: "INR", receipt: "arka_" + Date.now() }),
  });
  if (!res.ok) return json({ error: "order_failed" }, 502);
  const o = await res.json();
  await env.DB.prepare("INSERT INTO orders(order_id,plan,days,amount,created_at) VALUES(?,?,?,?,?)")
    .bind(o.id, b.plan, plan.days, plan.rupees * 100, Date.now()).run();
  return json({ order_id: o.id, amount: o.amount, key_id: env.RAZORPAY_KEY_ID });
}

async function verifyPayment(req, env) {
  const b = await req.json().catch(() => ({}));
  const sig = await hmacHex(env.RAZORPAY_KEY_SECRET, b.razorpay_order_id + "|" + b.razorpay_payment_id);
  if (!safeEq(sig, String(b.razorpay_signature || ""))) return json({ error: "bad_signature" }, 400);
  const key = await issueKey(env, b.razorpay_order_id, b.razorpay_payment_id);
  if (!key) return json({ error: "unknown_order" }, 404);
  return json({ key });
}

// Backup path: if the customer closes the page after paying, Razorpay still tells us.
async function razorpayWebhook(req, env) {
  const raw = await req.text();
  const sig = await hmacHex(env.RAZORPAY_WEBHOOK_SECRET, raw);
  if (!safeEq(sig, req.headers.get("X-Razorpay-Signature") || "")) return json({ error: "bad_signature" }, 400);
  const ev = JSON.parse(raw);
  if (ev.event === "payment.captured" || ev.event === "order.paid") {
    const pay = ev.payload && ev.payload.payment && ev.payload.payment.entity;
    if (pay && pay.order_id) await issueKey(env, pay.order_id, pay.id);
  }
  return json({ ok: true });
}

async function recover(req, env) {
  const b = await req.json().catch(() => ({}));
  const id = String(b.payment_id || "").trim();
  if (!/^pay_[A-Za-z0-9]+$/.test(id)) return json({ error: "bad_id" }, 400);
  const row = await env.DB.prepare("SELECT key FROM orders WHERE payment_id=?").bind(id).first();
  return row && row.key ? json({ key: row.key }) : json({ error: "not_found" }, 404);
}

function buyPage() {
  const btns = Object.entries(PLANS)
    .map(([id, p]) => `<button onclick="pay('${id}')">${p.label} - ₹${p.rupees}</button>`).join("");
  return `<!doctype html><html><head><meta charset="utf-8"><meta name=viewport content="width=device-width,initial-scale=1"><title>Arka</title>
<style>body{font-family:sans-serif;padding:20px;max-width:480px;margin:auto}button{display:block;width:100%;padding:14px;margin:10px 0;font-size:17px;border-radius:10px;border:1px solid #888}input{width:100%;padding:10px;margin:6px 0;box-sizing:border-box}</style></head>
<body><h2>Arka - your AI friend</h2><p>Pay once, get your license key instantly. Unlimited chat for the whole period.</p>
${btns}
<div id=o></div>
<hr><p>Already paid? Enter your payment id (starts with pay_) to get your key again.</p>
<input id=pid placeholder="pay_XXXXXXXXXXXX"><button onclick="rec()">Get my key</button>
<script src="https://checkout.razorpay.com/v1/checkout.js"></script>
<script>
function msg(t){document.getElementById('o').textContent=t}
function show(key){
  document.getElementById('o').innerHTML='<p>Your license key:</p><h2 id="k">'+key+'</h2><button onclick="navigator.clipboard.writeText(document.getElementById(\'k\').textContent)">Copy key</button><a href="arka://activate?key='+key+'"><button>Open in Arka</button></a>';
}
async function pay(plan){
  msg('Starting payment...');
  const r=await fetch('/order',{method:'POST',body:JSON.stringify({plan:plan})});
  const o=await r.json();
  if(!r.ok){msg('Could not start payment. Try again.');return}
  msg('');
  new Razorpay({key:o.key_id,amount:o.amount,currency:'INR',order_id:o.order_id,name:'Arka',description:'Arka subscription',
    handler:async function(p){
      msg('Confirming payment...');
      const v=await fetch('/verify',{method:'POST',body:JSON.stringify(p)});
      const j=await v.json();
      if(v.ok){show(j.key)}else{msg('Payment received. If key does not show, use the box below with this payment id: '+p.razorpay_payment_id)}
    }}).open();
}
async function rec(){
  const r=await fetch('/recover',{method:'POST',body:JSON.stringify({payment_id:document.getElementById('pid').value})});
  const j=await r.json();
  if(r.ok){show(j.key)}else{msg('Not found yet. Wait a minute and try again.')}
}
</script></body></html>`;
}

const ADMIN_PAGE = `<!doctype html><meta name=viewport content="width=device-width,initial-scale=1"><title>Arka Admin</title>
<body style="font-family:sans-serif;padding:16px;max-width:480px;margin:auto">
<h2>Arka keys</h2>
<input id=s type=password placeholder="Admin secret" style="width:100%;padding:10px;margin:6px 0">
<input id=d type=number value=30 style="width:100%;padding:10px;margin:6px 0">
<input id=n placeholder="Customer name" style="width:100%;padding:10px;margin:6px 0">
<select id=t style="width:100%;padding:10px;margin:6px 0"><option value=paid>paid (Claude Haiku)</option><option value=free>free (free models only)</option></select>
<button onclick=mk() style="padding:10px 16px">Create key</button> <button onclick=dg() style="padding:10px 16px">Test AI providers</button>
<pre id=o style="font-size:18px;white-space:pre-wrap"></pre>
<script>
async function dg(){o.textContent='Testing... (up to 1 minute)';const r=await fetch('/admin/diag',{headers:{Authorization:'Bearer '+s.value}});o.textContent=r.ok?JSON.stringify(await r.json(),null,1):'Error '+r.status}
async function mk(){const r=await fetch('/admin/create-key',{method:'POST',headers:{Authorization:'Bearer '+s.value,'content-type':'application/json'},body:JSON.stringify({days:+d.value,note:n.value,tier:t.value})});o.textContent=r.ok?JSON.stringify(await r.json(),null,1):'Error '+r.status}
</script>`;

export default {
  async fetch(req, env) {
    const p = new URL(req.url).pathname;
    try {
      if (req.method === "POST" && p === "/chat") return await chat(req, env);
      if (req.method === "GET" && p === "/status") return await status(req, env);
      if (req.method === "POST" && p === "/admin/create-key") return await createKey(req, env);
      if (req.method === "POST" && p === "/admin/reset-device")
        return await adminAction(req, env, "UPDATE licenses SET device_id=NULL WHERE key=?");
      if (req.method === "POST" && p === "/admin/revoke")
        return await adminAction(req, env, "UPDATE licenses SET revoked=1 WHERE key=?");
      if (req.method === "GET" && p === "/admin/diag") return await diag(req, env);
      if (req.method === "GET" && p === "/admin")
        return new Response(ADMIN_PAGE, { headers: { "content-type": "text/html;charset=utf-8" } });
      if (req.method === "GET" && p === "/buy")
        return new Response(buyPage(), { headers: { "content-type": "text/html;charset=utf-8" } });
      if (req.method === "POST" && p === "/order") return await createOrder(req, env);
      if (req.method === "POST" && p === "/verify") return await verifyPayment(req, env);
      if (req.method === "POST" && p === "/webhook/razorpay") return await razorpayWebhook(req, env);
      if (req.method === "POST" && p === "/recover") return await recover(req, env);
      return json({ error: "not_found" }, 404);
    } catch (e) {
      return json({ error: "server_error" }, 500);
    }
  },
};
