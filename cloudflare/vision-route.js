const jsonHeaders = { "Content-Type": "application/json; charset=utf-8" };

function corsHeaders(request, env) {
  const origin = request.headers.get("Origin") || "";
  const allowed = String(env.ALLOWED_ORIGINS || "")
    .split(",")
    .map(value => value.trim())
    .filter(Boolean);
  const headers = { ...jsonHeaders, "Vary": "Origin" };
  if (origin && allowed.includes(origin)) {
    headers["Access-Control-Allow-Origin"] = origin;
    headers["Access-Control-Allow-Methods"] = "POST, OPTIONS";
    headers["Access-Control-Allow-Headers"] = "Content-Type";
    headers["Access-Control-Max-Age"] = "86400";
  }
  return headers;
}

function jsonResponse(request, env, body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: corsHeaders(request, env)
  });
}

/**
 * POST /vision
 * JSON: { imageBase64, mimeType, question }
 * Uses the existing GEMINI_API_KEY secret. No API key is exposed to Android.
 */
export async function handleVisionRequest(request, env) {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: corsHeaders(request, env) });
  }
  if (request.method !== "POST") {
    return jsonResponse(request, env, { error: "Method not allowed" }, 405);
  }
  const requestOrigin = request.headers.get("Origin") || "";
  const allowedOrigins = String(env.ALLOWED_ORIGINS || "")
    .split(",").map(value => value.trim()).filter(Boolean);
  if (requestOrigin && !allowedOrigins.includes(requestOrigin)) {
    return jsonResponse(request, env, { error: "Origin is not allowed" }, 403);
  }
  const declaredLength = Number(request.headers.get("Content-Length") || 0);
  if (declaredLength > 7_500_000) {
    return jsonResponse(request, env, { error: "Request body is too large" }, 413);
  }
  if (!env.GEMINI_API_KEY) {
    return jsonResponse(request, env, { error: "GEMINI_API_KEY is not configured" }, 503);
  }

  let input;
  try {
    input = await request.json();
  } catch {
    return jsonResponse(request, env, { error: "Invalid JSON request" }, 400);
  }

  const imageBase64 = String(input.imageBase64 || "").replace(/^data:image\/[^;]+;base64,/, "");
  const mimeType = String(input.mimeType || "image/jpeg").toLowerCase();
  const question = String(input.question || "Describe this image and read any visible text.").trim();

  if (!imageBase64) {
    return jsonResponse(request, env, { error: "imageBase64 is required" }, 400);
  }
  if (!["image/jpeg", "image/png", "image/webp"].includes(mimeType)) {
    return jsonResponse(request, env, { error: "Only JPEG, PNG and WebP images are supported" }, 415);
  }
  if (imageBase64.length > 7_000_000) {
    return jsonResponse(request, env, { error: "Image is too large. Please choose a smaller image." }, 413);
  }
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(imageBase64)) {
    return jsonResponse(request, env, { error: "imageBase64 is malformed" }, 400);
  }

  const preferredModel = String(env.GEMINI_VISION_MODEL || "gemini-2.5-flash");
  const models = [...new Set([preferredModel, "gemini-2.5-flash", "gemini-2.0-flash"])];
  let upstream = null;
  let result = {};
  let model = preferredModel;
  const failures = [];

  // Retry known Gemini vision models: a stale model alias or transient upstream
  // failure must not immediately make the whole Vision feature unavailable.
  for (const candidate of models) {
    model = candidate;
    try {
      const response = await fetch(
        "https://generativelanguage.googleapis.com/v1beta/models/" +
          encodeURIComponent(candidate) + ":generateContent",
        {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            "x-goog-api-key": env.GEMINI_API_KEY
          },
          body: JSON.stringify({
            contents: [{
              role: "user",
              parts: [
                { text: question },
                { inlineData: { mimeType, data: imageBase64 } }
              ]
            }],
            generationConfig: {
              temperature: 0.25,
              maxOutputTokens: 1200
            }
          })
        }
      );
      const parsed = await response.json().catch(() => ({}));
      if (response.ok) {
        upstream = response;
        result = parsed;
        break;
      }
      failures.push(candidate + " HTTP " + response.status + ": " +
        (parsed?.error?.message || "Gemini Vision request failed"));
    } catch (error) {
      failures.push(candidate + " connection: " + String(error?.message || error));
    }
  }

  if (!upstream) {
    return jsonResponse(request, env, {
      error: "All Gemini Vision model attempts failed",
      detail: failures.join(" | ")
    }, 502);
  }

  const reply = (result?.candidates?.[0]?.content?.parts || [])
    .filter(part => typeof part.text === "string")
    .map(part => part.text)
    .join("\n")
    .trim();

  if (!reply) {
    return jsonResponse(request, env, {
      error: result?.promptFeedback?.blockReason
        ? "Image request was blocked: " + result.promptFeedback.blockReason
        : "Gemini Vision returned an empty response"
    }, 502);
  }

  return jsonResponse(request, env, { ok: true, reply, model });
}
