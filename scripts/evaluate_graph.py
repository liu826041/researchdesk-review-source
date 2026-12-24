from pathlib import Path
import json,math,collections,random,statistics,hashlib
path=Path('src/main/resources/corpus/oncology.json')
rows=json.loads(path.read_bytes())
generic=set('Humans Female Male Adult Aged Animals'.split())|{'Middle Aged'}
terms={r['id']:set(r['terms'])-generic for r in rows}
idx=collections.defaultdict(set)
for i,ts in terms.items():
 for t in ts:idx[t].add(i)
rng=random.Random(42)
sample=rng.sample(sorted(i for i,t in terms.items() if len(t)>=4),100)
counts=[[],[]]
for i in sample:
 withheld=rng.choice(sorted(terms[i]))
 scores=collections.defaultdict(lambda:[0,0.])
 for t in sorted(terms[i]-{withheld}):
  for j in idx[t]:
   if j!=i:
    scores[j][0]+=1
    scores[j][1]+=math.log1p(len(terms)/len(idx[t]))
 for k in range(2):
  top=sorted(scores,key=lambda j:(-scores[j][k],j))[:5]
  counts[k].append(sum(withheld in terms[j] for j in top))
print('counts',[(sum(x),sum(bool(v) for v in x)) for x in counts])
