"""Build a redistributable index of clinical study-design excerpts from Europe PMC JATS."""
import concurrent.futures
import json
import re
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import urlopen
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/corpus"
API = "https://www.ebi.ac.uk/europepmc/webservices/rest/"
QUERY = ("SRC:MED AND OPEN_ACCESS:y AND LICENSE:cc-by AND TITLE_ABS:osimertinib "
         "AND (TITLE:cohort OR TITLE:trial OR TITLE:retrospective) "
         "AND FIRST_PDATE:[2015-01-01 TO 2025-12-31]")
CLINICAL = re.compile(r"retrospective|prospective|randomi[sz]|primary end.?point|eligible patients|inclusion criteria|overall survival|progression.free survival|Kaplan.Meier", re.I)

def plain(node):
    return " ".join("".join(node.itertext()).split()) if node is not None else ""

def extract(record):
    pmc = record["pmcid"]
    with urlopen(API + pmc + "/fullTextXML", timeout=25) as response:
        root = ET.fromstring(response.read())
    return from_article(root,record,pmc)

def from_article(root,record,pmc):
    license_node = root.find(".//article-meta/permissions/license")
    if license_node is None:
        return None
    urls = [v for n in license_node.iter() for v in n.attrib.values()]
    license_url = next((v for v in urls if re.match(r"https?://creativecommons.org/licenses/by/[0-9.]+/?$", v)), None)
    if not license_url:
        return None
    paragraphs = []
    for sec in root.findall("./body/sec"):
        if not re.search("method|patient|study design", plain(sec.find("title")), re.I):
            continue
        for subsection in sec.iter("sec"):
            for number, p in enumerate(subsection.findall("p"), 1):
                quote = plain(p)
                if not CLINICAL.search(quote) or len(quote) > 6000:
                    continue
                paragraphs.append(dict(section=plain(subsection.find("title")), paragraph=number,
                                       anchor=subsection.get("id",""), quote=quote))
    if paragraphs:
        return dict(id=record["id"], pmc=pmc, author=record.get("authorString",""), license=license_url, passages=paragraphs)

def main():
    with urlopen(API+"search?"+urlencode(dict(query=QUERY,format="json",pageSize=1000)),timeout=40) as response:
        result=json.load(response)
    known={r["id"] for r in json.loads((ROOT/"oncology.json").read_text(encoding="utf8"))}
    candidates=[r for r in result["resultList"]["result"] if r["id"] in known and r.get("pmcid")]
    records=[]
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        jobs={pool.submit(extract,r):r["id"] for r in candidates}
        for job in concurrent.futures.as_completed(jobs):
            try:
                row=job.result()
                if row: records.append(row)
            except Exception as exc: print(jobs[job],str(exc),flush=True)
    if not records: raise RuntimeError("No verified open-license clinical methods sections")
    output=ROOT/"clinical-methods.json"
    output.with_suffix(".tmp").write_text(json.dumps(sorted(records,key=lambda r:r["id"]),ensure_ascii=False),encoding="utf8")
    output.with_suffix(".tmp").replace(output)
    print(len(records),sum(len(r["passages"]) for r in records),flush=True)
if __name__=="__main__":main()
