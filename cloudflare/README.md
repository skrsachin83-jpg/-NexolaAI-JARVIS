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
