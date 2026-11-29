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


Android CI is configured to run JVM tests and build the debug APK for every pull request update.


This route bundle is maintained alongside the Android client; keep the deployed Worker route versions in sync with the app.
