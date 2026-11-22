# ARKA - Poori Guide (Start se Last tak, sirf mobile se)

Arka = tumhara dost jaisa AI assistant (Android). Wake word, call/SMS/torch/brightness/volume/music/app control, incoming call announce, real-time search, English coaching, license key + auto payment.

## 0. Zip mein kya hai
- `app/` : Android app (Kotlin). Chat, voice, "Hey Arka" service, phone actions, key screen, buy button.
- `worker/` : Cloudflare server (`src/index.js`, `schema.sql`). Isme Claude ki key, personality, license, payment, limit sab hai.
- `.github/workflows/build.yml` : GitHub pe APK banata hai (Android Studio nahi chahiye).
- `PRIVACY_POLICY_TEMPLATE.md` : Razorpay live karne ke liye policy ka draft.

**Sachchi baat:** ye poora code maine phone pe chalake test nahi kiya (yahan Android build nahi ho sakta). Server ki payment logic nakli database se test hui hai. Isliye pehle khud test karo (Part 7). Koi error aaye to yahin Claude ko paste karo.

---
## 1. Accounts banao (ek baar)
1. **Anthropic API**: console.anthropic.com -> account -> Billing mein thoda credit daalo (shuru mein $5 kaafi) -> API Keys -> Create key. Key copy karke rakho.
2. **Cloudflare**: dash.cloudflare.com (free).
3. **GitHub**: github.com (free).
4. **Razorpay**: razorpay.com (pehle sirf Test mode).
Browser mein "Desktop site" on rakho.

## 2. Server (Cloudflare)
1. Storage & Databases -> D1 -> Create database, naam `arka`.
2. Us database ka **Console** kholo, `worker/schema.sql` ka poora text paste karke Execute karo.
3. Workers & Pages -> Create -> Worker, naam `arka-api` -> Deploy -> Edit code -> purana code hatao -> `worker/src/index.js` ka text paste -> Deploy.
4. Worker -> Settings -> Bindings -> Add -> D1 database -> variable name **DB** (bade akshar) -> database `arka`.
5. Settings -> Variables and Secrets -> **Secret** banao:
   - `ANTHROPIC_API_KEY` = Claude key
   - `ADMIN_SECRET` = lamba random password
   - `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` (Razorpay Test keys), `RAZORPAY_WEBHOOK_SECRET` = koi lamba password
6. Worker ka URL copy karo: `https://arka-api.<naam>.workers.dev`
7. Check: `URL/admin` kholo -> admin secret daalo -> Create key. Key aa gayi to server theek hai.

## 2A. Worker ko GitHub se deploy karo (phone mein code paste mat karo)
Cloudflare ke phone wale code editor mein lamba code paste karne par aksar syntax error aata hai. Isliye server GitHub se deploy hota hai (APK bhi wahin se banta hai):
1. Cloudflare se 3 cheezein lo: **Account ID** (dashboard URL ka pehla hissa, `dash.cloudflare.com/<ye>`), **D1 Database ID** (D1 -> arka -> Settings, ya URL ka aakhri hissa), **API Token** (profile icon -> My Profile -> API Tokens -> Create Token -> template "Edit Cloudflare Workers" -> account chuno -> Create. D1 ki permission na ho to "D1: Edit" jod do).
2. GitHub repo ke Settings -> Secrets and variables -> Actions mein 3 secrets: `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`, `D1_DATABASE_ID`.
3. Code push karte hi "Deploy server" workflow Worker `arka-api` deploy kar deta hai. Worker ke secrets (API keys) Cloudflare dashboard mein hi rehte hain.

## 2B. AI dimaag setup (Haiku + free chain)
Server har customer ke liye 2 tarah ka dimaag chalata hai:
- **paid key** = Claude **Haiku** pehle (bharosemand, web search, action tags theek). Agar Claude fail ho to free models backup banate hain.
- **free key** = sirf free models (Groq, Cerebras, Gemini, OpenRouter, Cloudflare), mix order mein. Ek ki limit khatam to agla. Sab fail ho to "brains are busy, try in a minute".

**Haiku setup (Claude API):**
1. console.anthropic.com -> sign up -> Billing mein chhota credit daalo (shuru mein ~$5) -> Limits mein **monthly spend limit** lagao -> API Keys -> Create key -> copy.
2. Cloudflare Worker -> Settings -> Secrets -> `ANTHROPIC_API_KEY` = ye key. Model Haiku pehle se default hai (badalna ho to variable `MODEL`).
3. Dhyan: Claude app ka subscription alag hota hai, API ke paise alag (console pe). Price anthropic.com/pricing pe dekho.

**Free models setup (sab ke liye Cloudflare Secrets):**
| Provider | Key kahan se | Secret ka naam |
|---|---|---|
| Groq | console.groq.com | `GROQ_API_KEY` |
| Cerebras | cloud.cerebras.ai | `CEREBRAS_API_KEY` |
| Google Gemini | aistudio.google.com | `GEMINI_API_KEY` |
| OpenRouter (1 key, ~20 free models) | openrouter.ai -> Keys | `OPENROUTER_API_KEY` |
| Cloudflare AI | key nahi chahiye: Worker -> Settings -> Bindings -> Add -> Workers AI, variable name `AI` | - |
Jitne keys daalo utne hi use honge, baaki chhod do.
Model ke naam aksar badalte hain. Koi provider error de to uske docs mein naya model naam dekho aur variable set karo: `GROQ_MODEL`, `CEREBRAS_MODEL`, `GEMINI_MODEL`, `CF_MODEL`.

**OpenRouter ki chain (1 key, 20 free models tak):**
- Worker khud OpenRouter ke naye text `:free` models dhundh leta hai (6 ghante mein refresh), aur ek ke baad ek try karta hai. Apni pasand ki list chahiye to variable `OPENROUTER_MODELS` mein model ids comma se alag karke likho (max 20), jaise `meta-llama/llama-3.3-70b-instruct:free,google/gemma-3-27b-it:free`. Naam OpenRouter ke models page pe "free" filter se dekho.
- **Zaroori:** OpenRouter ki daily limit **poore account ki** hai, sab free models mila ke: free account pe **50 request/din**, aur $10 ka credit ek baar khareedne ke baad **1000/din** (permanent), 20/minute. 20 models lagane se limit 20 guna nahi hoti. Alag account ya alag key banane se bhi limit nahi badhti, aur limit todne ke liye aise karna terms ke khilaaf ho sakta hai.
- Fail hui koshish bhi limit mein ginti hai. Isliye Worker ek message pe sirf `OPENROUTER_MAX_TRIES` (default 3) models try karta hai, aur apna din ka counter rakhta hai: `OPENROUTER_DAILY_CAP` (default 45; $10 ka credit lene ke baad 950 kar do). Cap pe aate hi OpenRouter chhodke agle provider (Groq, Cerebras, Gemini, Cloudflare) pe chala jata hai.
- Asli multiplication alag **providers** se hoti hai (Groq, Cerebras, Gemini, Cloudflare, OpenRouter, sab ki apni alag limit). Isliye saari keys lagao.
- Abhi sirf free chain chalani hai to `ANTHROPIC_API_KEY` mat daalo. Paid customers bhi tab free chain se hi jawab paayenge. Jab customers badhein, Haiku ki key daal do, paid wale automatically pehle Haiku pe chale jayenge.

**Key ka tier:** `URL/admin` pe "paid" ya "free" chuno. Razorpay se kharidne wale hamesha paid. Free key dost-testers ya trial ke liye.
**Purana D1 database pehle bana chuke ho** to Console mein ek baar: `ALTER TABLE licenses ADD COLUMN tier TEXT DEFAULT 'paid';`

**Free models ke catch (customer ko sach batao):**
- Limit poore account ki hoti hai, sab customers mil ke baant-te hain. Isliye free chain sirf shuru ke testers ke liye theek hai.
- Free tiers prototype ke liye hain, kabhi bhi kam ya band ho sakte hain. Har provider ki terms commercial use ke liye khud padho.
- Kuch free tiers aapke prompts se unka product sudhaarte hain. Privacy policy mein likha hai (template dekho).
- Chhote models Hinglish, attitude aur action tags mein Haiku se kamzor hote hain, aur inme web search nahi hota.

## 3. Razorpay (Test mode)
1. Dashboard -> Test Mode on -> Settings -> API Keys -> Key ID aur Secret lo (Cloudflare secrets mein daalo).
2. Settings -> Webhooks -> Add: URL `URL/webhook/razorpay`, event **payment.captured**, secret = `RAZORPAY_WEBHOOK_SECRET` wala.
3. `URL/buy` kholo, test payment karo (Razorpay test UPI/card details dashboard mein milte hain). Key dikhni chahiye.
4. Prices badalne ho to `worker/src/index.js` ke upar `PLANS` edit karke dobara Deploy.

## 4. APK banana (GitHub + Termux)
1. GitHub pe naya **private repo** `arka`.
2. GitHub -> Settings -> Developer settings -> Personal access tokens (classic) -> `repo` + `workflow` tick -> token copy.
3. F-Droid se **Termux** install karo. Zip ko Downloads mein rakho, Termux mein:
```
pkg update -y && pkg install -y git unzip
termux-setup-storage
cd ~/storage/downloads
unzip Arka-final.zip && cd Arka
git config --global user.name "tumhara naam"
git config --global user.email "tumhara@email.com"
git init && git add . && git commit -m init
git branch -M main
git remote add origin https://github.com/USERNAME/arka.git
git push -u origin main
```
(Password mein token paste karo.)
4. Repo -> Settings -> Secrets and variables -> Actions -> New secret `WORKER_URL` = Worker URL.
5. Repo -> Actions -> **Build APK** -> Run workflow (10-15 min lagenge, app bada hai). Phir **Releases** se `app-debug.apk` download -> install ("Install unknown apps" allow).
6. Update karna ho: nayi zip `unzip -o` karo, phir `git add . && git commit -m update && git push`.

## 5. Pehli baar chalana
1. App kholo -> key daalo (ya "Buy a subscription" se kharido). Test ke liye `URL/admin` se free key banao.
2. Upar **Setup (gear)** kholo, 4 buttons ek ek karke allow karo:
   - mic/phone/contacts/SMS, display over other apps, brightness, battery saver.
   - Oppo/Vivo/Xiaomi/Realme: Settings -> Apps -> Arka -> Auto-start ON, aur recent apps mein Arka ko lock karo.
3. **"Hey Arka (always listening)"** switch on karo. "Hey Arka" ka model app ke andar hi hai (koi download nahi). Notification aayega "Say Hey Arka".

## 6. Kaise use karna hai
Bolo "Arka" (ya "Hey Arka"), Arka "Yeah?" bolega, phir tum bolo:
- "Turn on the torch" / "Set brightness to 30" / "Volume 60"
- "Call Rahul" / "Message Rahul I will be late" (Arka pehle poochhega "Send it?")
- "Open WhatsApp" / "I am sad, play something" (mood ke hisab se gaana)
- "What is the gold rate today?" (real-time search)
- Koi English galti karo to ek line mein sudhaar dega.
- Baat khatam: "thanks" ya "bye". Call aaye to bolega "Rahul is calling, should I pick up?" -> "yes" ya "no".

## 7. Test checklist (is order mein)
1. Chat mein type karke baat. 2. Mic button se baat. 3. Torch. 4. Call (apne dusre number ko). 5. SMS. 6. "Hey Arka" screen on rehte hue. 7. Screen lock karke "Hey Arka". 8. Kisi se call karwao, announce check. 9. Test payment `URL/buy`.

## 8. Bechna (customer)
- Customer app se Buy dabata -> Razorpay pay -> key auto -> app khud activate. Key ek phone se bandhi hai. Phone badle to `/admin/reset-device` ya admin page se help karo.
- **Live payment:** Razorpay KYC (PAN, bank, shop details) -> Live keys -> Cloudflare secrets badlo -> webhook live mode mein bhi banao. Privacy policy aur refund policy website pe daalo (template zip mein). Legal salah ke liye vakeel/CA se ek baar dikhao.
- **Price:** beta mein 5-10 log lagao, Cloudflare/Anthropic dashboard se ek user ka mahine ka kharcha dekho, uske upar margin rakho. Model sasta Haiku hai (`MODEL` variable).
- **Naam:** "Arka" ka trademark IP India ki site pe check karo (Class 9 aur 42, software). "Jarvis" naam marketing mein mat use karo, wo Marvel ka hai.
- **Play Protect:** SMS/call permissions wale app pe Android warning de sakta hai. Chhupane ki koshish mat karo; customer ko saaf batao ki permission kyun chahiye. Play Store pe ye permissions bahut restricted hain, isliye shuru mein apni website se APK do.
- Oppo/Vivo jaisi badi companies ke paas Breeno/Jovi pehle se hai. Pehle apne customers badhao.

## 9. Kharcha control
- Server pe hi hai: chhupi safety limit (20 msg/min, 1500/din), Haiku model, search sirf zaroorat pe.
- Anthropic dashboard mein monthly spend limit set karo (jaise $10) taaki kabhi bill na phate.
- Cloudflare free plan mein 1 lakh requests/din.

## 10. Dikkat aaye to
| Problem | Kya karein |
|---|---|
| "Hey Arka" nahi sunta | Saaf "Hey Arka" bolo; Setup ke 4 step; battery saver off; auto-start ON; baad mein custom model (Part 12) |
| Kuch der baad band ho jata | Recent apps mein lock, battery "Unrestricted" |
| Lock screen pe kaam nahi | Android 14+ pe app pehle khol ke switch on karo; phone restart ke baad dobara on |
| "License not valid" | Key galat ya Worker URL galat |
| 402 | Subscription khatam |
| Actions on ho jaate lekin call nahi lagta | Setup step 1 permissions |
| GitHub Actions red cross | Us step ka error Claude ko paste karo |
| Payment hua par key nahi dikhi | `/buy` page pe "Already paid?" mein `pay_...` id daalo |

## 11. Limits (honest)
- **Wake word** "Hey Arka" Heed model se hai (threshold 0.50). Door se ya shor mein kabhi miss ya galat trigger ho sakta hai. Behtar karne ke liye Part 12 se apni awaaz mein dobara train karo.
- Hindi bolna: speech recognition English (India) pe hai, Hinglish thoda galat sun sakta hai.
- Hamesha sunne se battery zyada khati hai.
- Call uthana/kaatna Android version aur company (Oppo/Vivo) pe depend karta hai.
- Android 14+ background mein mic start karne pe pabandi lagata hai; isliye reboot ke baad khud shuru nahi hota.

## 12. "Hey Arka" wake word model (app mein pehle se hai)
- Model: Heed (Apache-2.0, bechne layak). `app/src/main/assets/arka/wake.onnx` + `wake.json` (threshold 0.50, energy gate -60 dBFS).
- **Sensitivity badalna (bina dobara train kiye):** `wake.json` mein `threshold` kam = zyada sensitive (door se sunega par galat trigger badhenge); zyada = kam galat trigger. 0.40 bahut sensitive nikla, 0.50 theek laga.
- **Behtar model:** Heed ke Colab notebook `heed_train_your_voice_colab.ipynb` mein apni awaaz 15-20 baar record karo (20 cm, 1 m, 2-3 m door, shop ke shor mein) + galat awaazein ("hey Arjun", "are you"). Export karke `wake.onnx` aur `wake.json` lo.
- **App mein badalna:** Termux/GitHub mein nayi `wake.onnx` aur `wake.json` ko `app/src/main/assets/arka/` mein replace karo, phir `git add . && git commit -m wake && git push`. Actions naya APK bana dega.
- Test: pehle `heed.solenvo.com` ke "Test your own model" mein dono files daalke dekho.
