// Rune AI proxy for Cloudflare Workers. Keeps your Anthropic API key off the phone.
// Secrets to set on the worker: ANTHROPIC_API_KEY and RUNE_KEY (any long random string).
export default {
  async fetch(request, env) {
    if (request.method !== "POST") return new Response("Rune AI is running", { status: 200 });
    if (request.headers.get("X-Rune-Key") !== env.RUNE_KEY) return new Response("Forbidden", { status: 403 });
    let body;
    try { body = await request.json(); } catch { return new Response("Bad request", { status: 400 }); }
    const { text, length, hinglish } = body;
    if (!text || text.length > 600) return new Response("Bad request", { status: 400 });
    const size = length === "detailed" ? "3 to 4 sentences" : "1 to 2 sentences";
    const prompt =
      `Explain the text below for an English learner. Reply with ONLY a JSON object: {"en": "...", "hi": "..."}.\n` +
      `"en": a simple English explanation in ${size}.\n` +
      `"hi": ${hinglish ? "the same explanation in simple Hinglish (Hindi written in Roman letters mixed with English)" : "an empty string"}.\n\nText: ${text}`;
    const r = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: { "x-api-key": env.ANTHROPIC_API_KEY, "anthropic-version": "2023-06-01", "content-type": "application/json" },
      body: JSON.stringify({ model: "claude-haiku-5-5", max_tokens: 400, messages: [{ role: "user", content: prompt }] }),
    });
    if (!r.ok) return new Response("Upstream error", { status: 502 });
    const data = await r.json();
    const out = (data.content && data.content[0] && data.content[0].text || "").trim();
    let json;
    try { json = JSON.parse(out.replace(/^```json\s*|```$/g, "").trim()); } catch { json = { en: out, hi: "" }; }
    return new Response(JSON.stringify(json), { headers: { "content-type": "application/json" } });
  },
};
