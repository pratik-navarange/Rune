package com.rune.app

/**
 * Online AI is optional. Deploy server/worker.js (see server/README.md), then paste its address and key here.
 * While AI_URL is empty the app stays fully offline and sentences show a short notice.
 */
object Config {
    const val AI_URL = ""   // for example "https://rune-ai.yourname.workers.dev"
    const val AI_KEY = ""   // the same value as the RUNE_KEY secret on the worker
}
