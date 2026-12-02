# Nexula Cloudflare Worker — Vision route

The Android app now sends image analysis requests to `POST /vision`. The API key remains on Cloudflare; it is never embedded in the APK.

## Add the route to the existing Worker

1. Add `vision-route.js` beside your existing Worker entry file.
2. In the existing module Worker entry file, import:

```js
import { handleVisionRequest } from "./vision-route.js";
```

3. Inside the existing `fetch(request, env, ctx)` handler, after you parse the URL and before the 404 fallback, add:

```js
if (url.pathname === "/vision") {
  return handleVisionRequest(request, env);
}
```

Keep your existing `/chat`, `/status`, CORS, D1, and fallback-provider logic unchanged.

## Cloudflare variables

- Reuse the existing secret `GEMINI_API_KEY`.
- Optional Worker variable: `GEMINI_VISION_MODEL=gemini-flash-latest`.
- Ensure `ALLOWED_ORIGINS` contains the app origin currently sent by Android: `https://nexolaai.web1337.net`.

## Request contract

```json
{
  "imageBase64": "BASE64_WITHOUT_DATA_URL_PREFIX",
  "mimeType": "image/jpeg",
  "question": "What is in this picture?"
}
```

Success response: `{ "ok": true, "reply": "...", "model": "..." }`.

Do not publish `GEMINI_API_KEY` in Android source, app assets, or GitHub.


## Add PDF document analysis

The Android file analysis screen supports plain text, Markdown, CSV, JSON, XML and PDF. Text files are sent through the existing `/chat` route; PDF files use `POST /document`.

1. Add `document-route.js` beside the existing Worker entry file.
2. Add this import:

```js
import { handleDocumentRequest } from "./document-route.js";
```

3. Add this route before the existing 404 fallback:

```js
if (url.pathname === "/document") {
  return handleDocumentRequest(request, env);
}
```

The route reuses `GEMINI_API_KEY` and `ALLOWED_ORIGINS`; optional model override: `GEMINI_DOCUMENT_MODEL`. Keep the PDF limit at 5 MB in the Android client.


## Deploy the v5.5.0 single-file Worker (ULTRON voice refinement)

Use `cloudflare/nexolaai-worker-v5.5.0.js` as the complete single-file Worker source. In the Cloudflare dashboard, open the existing NexolaAI Worker, replace the editor contents with this file, and deploy. Keep the existing bindings and secrets unchanged (`AI`, `DB`, `GEMINI_API_KEY`, and the other already configured provider secrets).

This version preserves the existing routes and provider routing. Its ULTRON neural voice changes from the rougher Algenib profile to Gemini's smoother Algieba voice, with a more natural masculine baritone style, clearer Hindi/English diction, controlled grit, pitch variation and conversational pauses. JARVIS, FRIDAY and NEXULA voice mappings remain unchanged.

After deployment, verify `GET /status` reports version `5.5.0`, then test `POST /tts-human` with `{"avatar":"ultron","text":"ULTRON ऑनलाइन है। बताइए, आज किस समस्या को मात देनी है?"}`. A successful status check confirms deployment/configuration, not the subjective audio quality; listen to the generated audio on the phone.


## Deploy the v5.6.0 voice restoration Worker

Use `cloudflare/nexolaai-worker-v5.6.0.js` as the complete single-file Worker source. Replace the existing Worker editor contents and deploy without changing existing bindings or secrets.

This version keeps the ULTRON Algieba voice and restores the classic JARVIS Charon gentleman direction and FRIDAY Kore feminine direction. NEXULA uses its own Sadaltager voice direction and is named only “Nexula” in spoken output. Existing routes, provider routing, CORS, D1 and API fallback logic are preserved.

After deployment, verify `GET /status` reports version `5.6.0`. Then test each persona through `POST /tts-human` and listen on the phone; a configured status alone does not establish voice quality.

## Fix Gemini 3.8 avatar TTS authentication (v5.7.1)

The /tts-human route uses Gemini 3.8 Flash TTS. This model is served by Gemini Enterprise Agent Platform, not the Gemini Developer API endpoint. Do not send GEMINI_API_KEY to generativelanguage.googleapis.com for this model.

### One-time Google Cloud setup

1. In Google Cloud Console, select/create a project and enable Vertex AI API (aiplatform.googleapis.com) and Gemini Enterprise access for the project.
2. Enable billing for the project (Agent Platform TTS is pay-as-you-go).
3. Create a service account and grant it Vertex AI User (roles/aiplatform.user).
4. Create/download a JSON key for that service account. Keep the JSON private; never commit it or paste it into chat.
5. In Cloudflare Worker > Settings > Variables and Secrets, add the JSON file contents as a secret named GCP_SERVICE_ACCOUNT_JSON.
6. Optionally set Worker variable GEMINI_TTS_LOCATION=global (default is global). Keep GEMINI_TTS_MODEL=gemini-3.8-flash-tts unless deliberately changing the model.

The Worker signs a short-lived RS256 service-account assertion, exchanges it for an OAuth access token, caches that token in the Worker isolate, and calls the documented Agent Platform generateContent endpoint. The private key is used only inside the Worker and is never sent to the Android app.

### Verify

- Deploy the updated single-file Worker.
- Check GET /status: configured.geminiTts should be true only when GCP_SERVICE_ACCOUNT_JSON exists.
- Test POST /tts-human separately for jarvis, ultron, friday, nexula, and riya.
- Each avatar retains its existing voice ID and style. On provider failure, Strict Voice Lock still fails closed; there is no alternate voice.

Billing note: enabling this route can incur Google Cloud charges. Do not enable billing or deploy it until the account owner approves the expected usage/cost.
## Dedicated Strict Voice Lock TTS routes

The Android client now calls a character-specific route instead of sending every avatar to the generic /tts-human path:

- POST /tts-human/jarvis
- POST /tts-human/ultron
- POST /tts-human/friday
- POST /tts-human/nexula
- POST /tts-human/riya

Each route pins the avatar server-side and rejects a conflicting avatar in the request body. This prevents cross-avatar routing mistakes and gives each character its own route-level rate-limit bucket and endpoint in logs. The old POST /tts-human route remains for backward compatibility.

Important architecture note: these are five dedicated API routes and locked voice profiles, not five separately provisioned TTS vendors or isolated Google Cloud projects. They still use the same Gemini Enterprise TTS model endpoint and the same GCP_SERVICE_ACCOUNT_JSON secret. Therefore a shared Google authentication, project billing, model availability, or provider outage can still affect all five characters. Keeping the backend provider shared is intentional so the five existing voice identities are not silently changed.