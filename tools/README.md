# Dictionary Pack (optional, free)

1. On a laptop: `pip install nltk`, then `python build_pack.py`. It creates `rune-pack.tsv.gz` (about 10 MB, English
   definitions and examples from WordNet; Hinglish lines stay empty and come from Online AI when a key is set).
2. Create a PUBLIC GitHub repository (for example `rune-pack`) and upload `rune-pack.tsv.gz` to it.
3. Open the file on GitHub, click Raw, and copy that address (it starts with https://raw.githubusercontent.com/).
4. Paste it into `Config.kt` as `PACK_URL`, rebuild, then Settings > Dictionary Pack > Download.

WordNet is free to use; keep its copyright notice (https://wordnet.princeton.edu/license-and-commercial-use) in your app credits.
