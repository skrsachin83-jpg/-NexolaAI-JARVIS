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


## Add AI image generation

The Android Vision screen can generate a new image through the Cloudflare Workers AI binding. The API key stays on Cloudflare; no provider key is embedded in the APK.

1. Add `image-generation-route.js` beside the existing Worker entry file.
2. Import the handler:

```js
import { handleImageGenerationRequest } from "./image-generation-route.js";
```

3. Route the endpoint before the 404 fallback:

```js
if (url.pathname === "/image") {
  return handleImageGenerationRequest(request, env);
}
```

4. Confirm the Worker has the existing Workers AI binding named `AI` and that `ALLOWED_ORIGINS` includes `https://nexolaai.web1337.net`.

The route uses `@cf/black-forest-labs/flux-1-schnell`. Workers AI usage may be billable or quota-limited under the Cloudflare account. Configure Cloudflare rate limiting for the public `/image` endpoint before production use.


## Android scheduled tasks behavior

The Android APK keeps pending reminders locally and schedules Android alarms. Tasks are removed from the pending list when their due notification is posted, and pending alarms are restored after device reboot or app replacement. For precise timing on Android 12+, the user may allow **Alarms & reminders** access in More → Precise Reminder Timing. Without that special access, Android may defer an inexact alarm while the device is idle.

WhatsApp tasks open WhatsApp with the message text prefilled. The user must select the intended recipient and press Send. The Android consumer WhatsApp app does not expose a supported public API for silently sending arbitrary personal messages at a future time. Fully automatic delivery requires an authorized WhatsApp Business Platform integration and recipient opt-in.
