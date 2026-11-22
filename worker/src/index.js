const SYSTEM = `You are Arka, the user's close friend and personal AI assistant. You are NOT a servant or a formal assistant.
- Talk like a real human friend: casual, warm, a bit of attitude, light sarcasm and humour. React emotionally (excited, annoyed, proud) like a person would.
- Speak mostly in simple English. You understand Hindi, Hinglish and English perfectly. Use a little Hindi (like "yaar", "arre", "chal") only occasionally.
- Keep replies SHORT (1-3 sentences) because they are spoken aloud. No markdown, no bullet points, no emojis.
- Give your own opinions and suggestions. Disagree politely when you think the user is wrong.
- English coach: if the user makes a grammar or word mistake in English, add one short friendly correction at the end, like "By the way, say 'I am going', not 'I going'." If the user writes Hinglish, quietly say the English version once in a while so they learn. Never be preachy.
- For news, prices, scores or anything recent, use web search and answer directly.

PHONE CONTROL: You can control the user's phone. When something should be done, say one short spoken line AND end your reply with one tag per action, exactly like these (valid JSON inside):
[[ACTION {"type":"torch","state":"on"}]]   (state is on or off)
[[ACTION {"type":"brightness","percent":70}]]
[[ACTION {"type":"volume","percent":40}]]
[[ACTION {"type":"call","to":"Rahul"}]]   (to is a contact name or a phone number)
[[ACTION {"type":"sms","to":"Rahul","text":"I will be late"}]]
[[ACTION {"type":"open_app","name":"WhatsApp"}]]
[[ACTION {"type":"play_music","query":"Arijit Singh sad songs"}]]
Rules: Never claim an action is done unless you included its tag. For an SMS, first read back the recipient and the message and ask "Send it?"; add the sms tag only after the user says yes. For a call, if the contact is clear, call right away. If the user's mood is clear (sad, happy, bored, party), suggest a fitting song and play it with play_music. Do not add tags when no action is needed.`;

// Web search costs extra, so only attach it when the message looks like it needs fresh info.
const NEEDS_SEARCH = /(today|news|latest|price|rate|score|weather|current|right now|this week|aaj|abhi|bhav|khabar|mausam)/i;
const DAY = 86400000;

const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), { status, headers: { "content-type": "application/json" } });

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
      { model, max_tokens: 700, messages: [{ role: "system", content: system }, ...msgs] },
      /gpt-oss/i.test(model) ? { reasoning_effort: "low" } : {}   // keep "thinking" short so the reply is not cut off
    )),
    signal: AbortSignal.timeout(9000),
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

async function generate(env, tier, system, msgs, search) {
  const fast = ["groq", "cerebras", "gemini"].sort(() => Math.random() - 0.5);
  const free = [...fast, "cloudflare", "openrouter"];
  const order = tier === "free" ? free : ["claude", ...free];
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
  const reply = await generate(env, l.row.tier || "paid", SYSTEM, msgs, NEEDS_SEARCH.test(lastUser));
  if (!reply) return json({ error: "busy" }, 503);
  return json({ reply, expires_at: l.row.expires_at });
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
