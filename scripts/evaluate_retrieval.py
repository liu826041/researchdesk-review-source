"""Evaluate known-item discovery against a running ResearchDesk release and its bundled corpus."""
import argparse
import json
import random
import re
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import urlopen

def evaluate(base):
    rows = json.loads((Path(__file__).resolve().parents[1] / "src/main/resources/corpus/oncology.json").read_text(encoding="utf8"))
    def words(text):
        return set(re.findall("[a-z0-9]+", text.lower()))
    indexed = [words(" ".join([r["title"], *r["terms"], *r["types"], r["id"]])) for r in rows]
    rng = random.Random(42)
    scores = {"source_order": [], "title_rerank": []}
    for row in rng.sample(rows, 200):
        terms = sorted(w for w in words(row["title"]) if len(w)>=4)
        if len(terms)<3:
            continue
        query = rng.sample(terms, 3)
        expected = row["id"]
        before = [r["id"] for r,t in zip(rows,indexed) if set(query)<=t][:10]
        with urlopen(base+"/api/corpus?"+urlencode({"q":" ".join(query)}),timeout=15) as response:
            after = [r["id"] for r in json.load(response)["papers"]][:10]
        for key,ids in (("source_order",before),("title_rerank",after)):
            scores[key].append(1/(1+ids.index(expected)) if expected in ids else 0)
    return {k:dict(queries=len(v),hits=sum(x>0 for x in v),mrr=sum(v)/len(v)) for k,v in scores.items()}

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--base",required=True)
    print(json.dumps(evaluate(parser.parse_args().base.rstrip("/"))))
