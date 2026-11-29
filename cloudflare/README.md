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
