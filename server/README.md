# Rune AI server (optional)

Online AI explains selected sentences. The key stays on this server, never inside the app.

1. Create a free Cloudflare account, then Workers & Pages > Create > Hello World worker. Name it `rune-ai`.
2. Edit the code, paste everything from `worker.js`, Deploy.
3. Worker > Settings > Variables and Secrets: add secrets `ANTHROPIC_API_KEY` (from console.anthropic.com, needs
   billing) and `RUNE_KEY` (any long random text).
4. Copy the worker address (for example https://rune-ai.yourname.workers.dev).
5. In the app project open `Config.kt`, set `AI_URL` to that address and `AI_KEY` to your `RUNE_KEY`, then rebuild.

Notes: each explanation is a small paid API call. Check the model name and prices on docs.claude.com before use.
The key in `Config.kt` can be read from the APK, so keep the repository private and rotate `RUNE_KEY` if shared.
