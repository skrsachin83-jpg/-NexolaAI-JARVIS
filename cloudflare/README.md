# NexolaAI Cloudflare Worker

**Source of truth:** [worker.js](./worker.js) is the complete, currently deployed single-file Cloudflare Worker. Make Worker code changes there first, review them, then deploy that exact file to the `nexolaai` Worker.

## Deploy

From the repository root, with Wrangler authenticated to the correct Cloudflare account:

```sh
npx wrangler deploy cloudflare/worker.js --name nexolaai
```

If using the Cloudflare Dashboard, open Workers & Pages → `nexolaai` → Edit code, replace the editor contents with `cloudflare/worker.js`, and deploy. Keep the existing bindings, variables, and secrets configured in Cloudflare; never commit secret values.

The Worker expects the existing `AI` Workers AI binding, `DB` D1 binding, plain-text `ALLOWED_ORIGINS` variable, and configured secret bindings. This repository file contains no secret values.

## Additional route references

- `vision-route.js` and `document-route.js` are historical standalone route implementations retained for reference. Their handlers are already integrated in `worker.js`; do not separately add duplicate routes.


## Version 5.9.0 quota-fallback candidate

This is a separate review candidate at [nexolaai-worker-v5.9.0.js](./nexolaai-worker-v5.9.0.js). It does not replace `worker.js` and has not been deployed.

### Manual Cloudflare Dashboard deployment (only after approval)

1. Open Cloudflare Dashboard → **Workers & Pages** → **nexolaai**.
2. Open **Edit code**.
3. Replace the editor contents with the complete contents of `cloudflare/nexolaai-worker-v5.9.0.js`.
4. Save and deploy. Keep existing D1/AI bindings and secrets; never paste secret values into source code.
5. Open `https://nexolaai.skrsachin83.workers.dev/status` and confirm the JSON contains `"version":"5.9.0"`.
6. For a controlled test deployment only, set `TTS_DAILY_LIMIT=1`. Default: 400 Gemini TTS calls per IST day.

**Rollback:** In the same Dashboard editor, paste the previous `cloudflare/worker.js` contents and deploy that prior version again.
