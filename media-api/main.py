import re
from typing import Optional

import requests
from fastapi import FastAPI, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse

app = FastAPI(title="Sonicly Licensed Audio API", version="1.0.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        "https://sonicly-cvyk86.v2.appdeploy.ai",
        "http://localhost:5173",
    ],
    allow_methods=["GET"],
    allow_headers=["*"],
)

IA_SEARCH = "https://archive.org/advancedsearch.php"
IA_METADATA = "https://archive.org/metadata/"
IDENTIFIER_RE = re.compile(r"^[A-Za-z0-9._-]{1,120}$")
session = requests.Session()
session.headers.update({"User-Agent": "Sonicly/1.0 (licensed-audio-search)"})


def is_downloadable_license(value: Optional[str]) -> bool:
    if not value:
        return False
    license_text = value.lower()
    return "creativecommons.org" in license_text or "publicdomain" in license_text or "creativecommons" in license_text


@app.get("/health")
def health():
    return {"ok": True, "service": "sonicly-licensed-audio"}


@app.get("/search")
def search(q: str = Query(..., min_length=1, max_length=160), limit: int = Query(15, ge=1, le=30)):
    params = {
        "q": f'mediatype:audio AND ({q})',
        "fl[]": ["identifier", "title", "creator", "licenseurl", "year", "runtime"],
        "rows": limit,
        "page": 1,
        "output": "json",
    }
    try:
        response = session.get(IA_SEARCH, params=params, timeout=20)
        response.raise_for_status()
        docs = response.json().get("response", {}).get("docs", [])
    except (requests.RequestException, ValueError):
        raise HTTPException(status_code=502, detail="Audio catalogue is temporarily unavailable")

    results = []
    for item in docs:
        identifier = item.get("identifier")
        license_url = item.get("licenseurl")
        if not identifier or not is_downloadable_license(license_url):
            continue
        results.append({
            "id": identifier,
            "title": item.get("title") or identifier,
            "artist": item.get("creator") or "Unknown creator",
            "year": item.get("year"),
            "duration": item.get("runtime"),
            "license": license_url,
            "thumbnail": f"https://archive.org/services/img/{identifier}",
            "downloadable": True,
        })
    return {"query": q, "count": len(results), "results": results}


@app.get("/download/{identifier}")
def download(identifier: str, file: str = Query(..., min_length=1, max_length=240)):
    if not IDENTIFIER_RE.fullmatch(identifier) or "/" in file or "\\" in file or ".." in file:
        raise HTTPException(status_code=400, detail="Invalid media reference")

    try:
        meta_response = session.get(f"{IA_METADATA}{identifier}", timeout=20)
        if meta_response.status_code == 404:
            raise HTTPException(status_code=404, detail="Audio item not found")
        meta_response.raise_for_status()
        metadata = meta_response.json()
    except requests.RequestException:
        raise HTTPException(status_code=502, detail="Audio catalogue is temporarily unavailable")

    license_url = metadata.get("metadata", {}).get("licenseurl")
    if not is_downloadable_license(license_url):
        raise HTTPException(status_code=403, detail="This item is not marked with a Creative Commons or public-domain license")

    matching = [
        entry for entry in metadata.get("files", [])
        if entry.get("name") == file and not entry.get("source") == "metadata"
    ]
    if not matching:
        raise HTTPException(status_code=404, detail="Audio file not found")

    entry = matching[0]
    if entry.get("private") == "true":
        raise HTTPException(status_code=403, detail="This audio file is not public")

    upstream_url = f"https://archive.org/download/{identifier}/{requests.utils.quote(file, safe='')}"
    try:
        upstream = session.get(upstream_url, stream=True, timeout=(15, 60))
        upstream.raise_for_status()
    except requests.RequestException:
        raise HTTPException(status_code=502, detail="Could not retrieve the licensed audio file")

    media_type = entry.get("format") or "application/octet-stream"
    headers = {"Content-Disposition": f'attachment; filename="{file.replace(chr(34), "")}"'}
    return StreamingResponse(upstream.iter_content(chunk_size=1024 * 256), media_type=media_type, headers=headers)
