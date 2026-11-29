const JSON_HEADERS = { "Content-Type": "application/json; charset=utf-8" };

function cors(request, env) {
  const origin = request.headers.get("Origin") || "";
  const allowed = String(env.ALLOWED_ORIGINS || "").split(",").map(v => v.trim()).filter(Boolean);
  const headers = { ...JSON_HEADERS, "Vary": "Origin" };
  if (origin && allowed.includes(origin)) {
    headers["Access-Control-Allow-Origin"] = origin;
    headers["Access-Control-Allow-Methods"] = "POST, OPTIONS";
    headers["Access-Control-Allow-Headers"] = "Content-Type";
    headers["Access-Control-Max-Age"] = "86400";
  }
  return headers;
}

function reply(request, env, body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: cors(request, env) });
}

/** POST /image { prompt: string } -> { ok: true, image: base64, mimeType: "image/jpeg" } */
export async function handleImageGenerationRequest(request, env) {
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors(request, env) });
  if (request.method !== "POST") return reply(request, env, { error: "Method not allowed" }, 405);

  const origin = request.headers.get("Origin") || "";
  const allowed = String(env.ALLOWED_ORIGINS || "").split(",").map(v => v.trim()).filter(Boolean);
  if (origin && !allowed.includes(origin)) return reply(request, env, { error: "Origin is not allowed" }, 403);
  if (!env.AI || typeof env.AI.run !== "function") {
    return reply(request, env, { error: "Workers AI binding (AI) is not configured" }, 503);
  }

  let input;
  try { input = await request.json(); }
  catch { return reply(request, env, { error: "Invalid JSON request" }, 400); }

  const prompt = String(input.prompt || "").trim();
  if (!prompt) return reply(request, env, { error: "prompt is required" }, 400);
  if (prompt.length > 2048) return reply(request, env, { error: "Prompt must be 2048 characters or fewer" }, 413);

  try {
    const result = await env.AI.run("@cf/black-forest-labs/flux-1-schnell", {
      prompt,
      steps: 4
    });
    if (!result || typeof result.image !== "string" || !result.image) {
      return reply(request, env, { error: "Workers AI returned no image data" }, 502);
    }
    return reply(request, env, {
      ok: true,
      image: result.image,
      mimeType: "image/jpeg",
      model: "@cf/black-forest-labs/flux-1-schnell"
    });
  } catch (error) {
    return reply(request, env, {
      error: "Image generation failed",
      detail: String(error?.message || error).slice(0, 500)
    }, 502);
  }
}
