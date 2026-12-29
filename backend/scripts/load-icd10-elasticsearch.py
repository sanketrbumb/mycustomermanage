#!/usr/bin/env python3
"""Create an Elasticsearch index from the bundled FY2027 ICD-10 CSV and move alias."""
import csv, json, os, sys, urllib.request, urllib.error

base = os.environ.get("ELASTICSEARCH_URL", "http://localhost:9200").rstrip("/")
index = os.environ.get("ICD10_INDEX", "icd10-cm-fy2027")
alias = os.environ.get("ICD10_ALIAS", "icd10-cm-current")
csv_path = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "icd10", "icd10_fy2027_classified.csv")

mapping = {
  "settings": {"number_of_shards": 1, "number_of_replicas": 1},
  "mappings": {"dynamic": "strict", "properties": {
    "code": {"type": "keyword"}, "display_code": {"type": "keyword"},
    "short_description": {"type": "text", "fields": {"keyword": {"type": "keyword"}}},
    "long_description": {"type": "text", "fields": {"keyword": {"type": "keyword"}}},
    "search_text": {"type": "text"}, "chapter_number": {"type": "byte"},
    "chapter_name": {"type": "keyword"}, "chapter_range": {"type": "keyword"},
    "category_code": {"type": "keyword"}, "nf_exclusion": {"type": "boolean"},
    "source_fiscal_year": {"type": "keyword"}, "source_sheet": {"type": "keyword"},
    "start_date": {"type": "date"}, "expiry_date": {"type": "date"},
    "source_format_review": {"type": "boolean"}
  }}
}

def request(path, data=None, method=None, content_type="application/json"):
    raw = None if data is None else (data if isinstance(data, bytes) else json.dumps(data).encode())
    req = urllib.request.Request(base + path, data=raw, method=method, headers={"Content-Type": content_type})
    with urllib.request.urlopen(req, timeout=120) as response:
        return response.read()

try:
    request("/" + index, mapping, "PUT")
except urllib.error.HTTPError as e:
    if e.code != 400: raise
    # Existing index: replace it for a deterministic full fiscal-year refresh.
    request("/" + index, None, "DELETE")
    request("/" + index, mapping, "PUT")

bulk = bytearray()
count = 0
with open(csv_path, newline="", encoding="utf-8-sig") as f:
    for row in csv.DictReader(f):
        code = row["code"]
        doc = {k: row[k] for k in ["code", "display_code", "short_description", "long_description", "chapter_name", "chapter_range", "category_code", "source_fiscal_year", "source_sheet", "search_text"]}
        fy = int(row["source_fiscal_year"].replace("FY", ""))
        doc["start_date"] = f"{fy - 1}-10-01"
        doc["expiry_date"] = f"{fy}-09-30"
        doc["chapter_number"] = int(row["chapter_number"])
        doc["nf_exclusion"] = row["nf_exclusion"].lower() == "true"
        doc["source_format_review"] = row["source_format_review"].lower() == "true"
        bulk.extend((json.dumps({"index": {"_index": index, "_id": code}}, ensure_ascii=False) + "\n").encode())
        bulk.extend((json.dumps(doc, ensure_ascii=False) + "\n").encode())
        count += 1
        if len(bulk) >= 8 * 1024 * 1024:
            request("/_bulk", bytes(bulk), "POST", "application/x-ndjson")
            bulk.clear()
if bulk:
    request("/_bulk", bytes(bulk), "POST", "application/x-ndjson")

# Atomically repoint the read alias after the new index has been loaded.
actions = []
try:
    existing = json.loads(request("/_alias/" + alias).decode())
    for old_index in existing.keys():
        if old_index != index:
            actions.append({"remove": {"index": old_index, "alias": alias}})
except urllib.error.HTTPError as e:
    if e.code != 404: raise
if not any("add" in action for action in actions):
    actions.append({"add": {"index": index, "alias": alias}})
request("/_aliases", {"actions": actions}, "POST")
print(f"Loaded {count:,} FY2027 ICD-10 records into {index}; alias {alias}.")
