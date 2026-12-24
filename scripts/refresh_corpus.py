"""Refresh the EGFR bibliographic snapshot from Europe PMC's public metadata API."""
import json
import os
import time
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import urlopen

QUERY = 'SRC:MED AND (TITLE_ABS:osimertinib OR TITLE_ABS:gefitinib) AND FIRST_PDATE:[2015-01-01 TO 2025-12-31]'
DEST = Path(__file__).resolve().parents[1] / 'src/main/resources/corpus/oncology.json'

def fetch(records, query, limit):
    cursor = '*'
    while len(records) < limit:
        params = urlencode(dict(query=query, format='json', resultType='core', pageSize=300, cursorMark=cursor))
        with urlopen('https://www.ebi.ac.uk/europepmc/webservices/rest/search?' + params, timeout=120) as response:
            data = json.load(response)
        for paper in data['resultList']['result']:
            if paper.get('pmid') and paper.get('title'):
                records[paper['pmid']] = dict(id=paper['pmid'], title=paper['title'], year=paper.get('pubYear',''),
                    types=paper.get('pubTypeList',{}).get('pubType',[]),
                    terms=[h['descriptorName'] for h in paper.get('meshHeadingList',{}).get('meshHeading',[]) if h.get('descriptorName')],
                    journal=paper.get('journalTitle') or paper.get('journalInfo',{}).get('journal',{}).get('title',''))
        nxt = data.get('nextCursorMark')
        if not nxt or cursor == nxt or not data['resultList']['result']:
            break
        cursor = nxt
        time.sleep(.2)
def main():
    records = {}
    fetch(records, QUERY, 12000)
    fetch(records, QUERY.replace('osimertinib','erlotinib').replace('gefitinib','afatinib'), 10000)
    if not records:
        raise RuntimeError('Europe PMC returned no records')
    tmp = DEST.with_suffix('.tmp')
    tmp.write_text(json.dumps(list(records.values()),ensure_ascii=False,separators=(',',':')),encoding='utf8')
    os.replace(tmp, DEST)
    print(len(records), 'unique PMIDs')

if __name__ == '__main__':
    main()
