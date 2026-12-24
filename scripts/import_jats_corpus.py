"""Convert published JATS XML files into a new local ResearchDesk corpus directory."""
import argparse
import json
import re
from pathlib import Path
from xml.etree import ElementTree as ET
from refresh_methods import plain, from_article


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("source",type=Path)
    parser.add_argument("destination",type=Path)
    args=parser.parse_args()
    if not args.source.is_dir() or args.destination.exists():
        parser.error("Choose an existing XML source and a new output directory")
    catalog, methods={},{}
    skipped=0
    for path in sorted(args.source.rglob("*.xml")):
        try:
            root=ET.parse(path).getroot()
        except ET.ParseError:
            skipped+=1
            continue
        for node in root.iter():
            node.tag=node.tag.split("}")[-1]
        articles=[root] if root.tag=="article" else root.findall("./article")
        for article in articles:
            meta=article.find("./front/article-meta")
            if meta is None:continue
            ids={n.get("pub-id-type"):plain(n) for n in meta.findall("article-id")}
            pmid=ids.get("pmid","")
            title=plain(meta.find("title-group/article-title"))
            if not pmid.isdigit() or not title or pmid in catalog:
                skipped+=1
                continue
            catalog[pmid]=dict(id=pmid,title=title,year=plain(meta.find("pub-date/year")),
                types=[article.get("article-type","article")],terms=sorted({plain(n) for n in meta.findall("kwd-group/kwd") if plain(n)}),
                journal=plain(article.find("front/journal-meta/journal-title-group/journal-title")))
            pmc=ids.get("pmcid") or ids.get("pmc","")
            pmc=pmc.removeprefix("PMC")
            if pmc.isdigit():
                author=", ".join(plain(n.find("surname"))+" "+plain(n.find("given-names")) for n in meta.findall("contrib-group/contrib/name"))
                evidence=from_article(article,dict(id=pmid,authorString=author),"PMC"+pmc)
                if evidence:methods[pmid]=evidence
    if not catalog:parser.error("No articles with PMID and title")
    args.destination.mkdir(parents=True)
    for name,records in [("oncology",catalog),("clinical-methods",methods)]:
        (args.destination/(name+".json")).write_text(json.dumps(list(records.values()),ensure_ascii=False),encoding="utf8")
    print(f"{len(catalog)} distinct PMID records; {len(methods)} with reusable clinical passages; {skipped} skipped entries")

if __name__=="__main__":main()
