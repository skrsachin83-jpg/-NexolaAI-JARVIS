const responseHeaders = { "Content-Type": "application/json; charset=utf-8" };

function headersFor(request, env) {
  const origin = request.headers.get("Origin") || "";
  const allowed = String(env.ALLOWED_ORIGINS || "").split(",").map(v => v.trim()).filter(Boolean);
  const headers = { ...responseHeaders, "Vary": "Origin" };
  if (origin && allowed.includes(origin)) {
    headers["Access-Control-Allow-Origin"] = origin;
    headers["Access-Control-Allow-Methods"] = "POST, OPTIONS";
    headers["Access-Control-Allow-Headers"] = "Content-Type";
  }
  return headers;
}

function respond(request, env, payload, status = 200) {
  return new Response(JSON.stringify(payload), { status, headers: headersFor(request, env) });
}

/** POST /document — PDF analysis using the existing Cloudflare GEMINI_API_KEY secret. */
export async function handleDocumentRequest(request, env) {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: headersFor(request, env) });
  }
  if (request.method !== "POST") return respond(request, env, { error: "Method not allowed" }, 405);
  const origin = request.headers.get("Origin") || "";
  const allowed = String(env.ALLOWED_ORIGINS || "").split(",").map(v => v.trim()).filter(Boolean);
  if (origin && !allowed.includes(origin)) return respond(request, env, { error: "Origin is not allowed" }, 403);
  if (!env.GEMINI_API_KEY) return respond(request, env, { error: "GEMINI_API_KEY is not configured" }, 503);
  if (Number(request.headers.get("Content-Length") || 0) > 7_500_000) {
    return respond(request, env, { error: "Request body is too large" }, 413);
  }

  let input;
  try { input = await request.json(); }
  catch { return respond(request, env, { error: "Invalid JSON request" }, 400); }

  const data = String(input.fileBase64 || "");
  const mimeType = String(input.mimeType || "application/pdf").toLowerCase();
  const fileName = String(input.fileName || "document.pdf").slice(0, 180);
  const question = String(input.question || "Summarize this PDF and extract key facts.").trim();
  if (!data) return respond(request, env, { error: "fileBase64 is required" }, 400);
  if (mimeType !== "application/pdf") return respond(request, env, { error: "Only PDF files are supported by this route" }, 415);
  if (data.length > 7_000_000) return respond(request, env, { error: "PDF is too large; maximum upload is 5 MB" }, 413);
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(data)) return respond(request, env, { error: "fileBase64 is malformed" }, 400);

  const model = String(env.GEMINI_DOCUMENT_MODEL || env.GEMINI_VISION_MODEL || "gemini-flash-latest");
  let upstream;
  try {
    upstream = await fetch(
      "https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(model) + ":generateContent",
      {
        method: "POST",
        headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
        body: JSON.stringify({
          contents: [{
            role: "user",
            parts: [
              { text: "The attached file is named " + fileName + ". " + question },
              { inlineData: { mimeType: "application/pdf", data } }
            ]
          }],
          generationConfig: { temperature: 0.2, maxOutputTokens: 1600 }
        })
      }
    );
  } catch (error) {
    return respond(request, env, { error: "Gemini document connection failed", detail: String(error?.message || error) }, 502);
  }

  const result = await upstream.json().catch(() => ({}));
  if (!upstream.ok) {
    return respond(request, env, { error: result?.error?.message || "Gemini document request failed" }, upstream.status);
  }
  const reply = (result?.candidates?.[0]?.content?.parts || [])
    .filter(part => typeof part.text === "string")
    .map(part => part.text)
    .join("\n")
    .trim();
  if (!reply) return respond(request, env, { error: "Gemini returned an empty document analysis" }, 502);
  return respond(request, env, { ok: true, reply, model, fileName });
}
