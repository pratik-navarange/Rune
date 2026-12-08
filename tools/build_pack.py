# Builds rune-pack.tsv.gz from WordNet (English definitions, examples, parts of speech).
# Run on a laptop:  pip install nltk   then   python build_pack.py
import gzip
import nltk

nltk.download("wordnet")
from nltk.corpus import wordnet as wn

POS = {"n": "noun", "v": "verb", "a": "adj", "s": "adj", "r": "adv"}
rows = []
for lemma in sorted(set(wn.all_lemma_names())):
    if not lemma.isalpha() or not lemma.islower():
        continue
    senses, seen = [], set()
    for syn in wn.synsets(lemma)[:3]:
        d = syn.definition().strip().capitalize()
        if d in seen:
            continue
        seen.add(d)
        ex = syn.examples()[0] if syn.examples() else ""
        senses.append("|".join([POS[syn.pos()], d.replace("|", "/"), "", ex.replace("|", "/")]))
    if senses:
        rows.append("\t".join([lemma, ""] + senses))
with gzip.open("rune-pack.tsv.gz", "wt", encoding="utf-8") as f:
    f.write("\n".join(rows))
print(len(rows), "words written to rune-pack.tsv.gz")
