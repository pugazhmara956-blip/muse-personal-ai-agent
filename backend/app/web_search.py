"""Multi-provider web search for current information (Tavily, Serper, or DuckDuckGo fallback)."""
from html import unescape
import re
from typing import Dict, List
import httpx

from .config import get_settings


def active_provider_name() -> str:
    s = get_settings()
    if s.tavily_api_key.strip():
        return "tavily"
    if s.serper_api_key.strip():
        return "serper"
    return "duckduckgo"


async def search_web(query: str, max_results: int = 5) -> Dict[str, object]:
    """Perform a web search and return structured results."""
    settings = get_settings()
    query = query.strip()
    if not query:
        return {"provider": "none", "query": query, "results": [], "error": "Empty query"}

    try:
        if settings.tavily_api_key.strip():
            return await _search_tavily(query, settings.tavily_api_key.strip(), max_results)
        if settings.serper_api_key.strip():
            return await _search_serper(query, settings.serper_api_key.strip(), max_results)
        return await _search_duckduckgo(query, max_results)
    except Exception as exc:
        return {
            "provider": active_provider_name(),
            "query": query,
            "results": [],
            "error": str(exc),
        }


async def _search_tavily(query: str, api_key: str, max_results: int) -> Dict[str, object]:
    async with httpx.AsyncClient(timeout=15.0) as client:
        resp = await client.post(
            "https://api.tavily.com/search",
            json={
                "api_key": api_key,
                "query": query,
                "max_results": max_results,
                "include_answer": True,
            },
        )
        resp.raise_for_status()
        data = resp.json()
    results = [
        {
            "title": item.get("title", ""),
            "url": item.get("url", ""),
            "snippet": item.get("content", ""),
        }
        for item in data.get("results", [])[:max_results]
    ]
    return {
        "provider": "tavily",
        "query": query,
        "answer": data.get("answer", ""),
        "results": results,
    }


async def _search_serper(query: str, api_key: str, max_results: int) -> Dict[str, object]:
    async with httpx.AsyncClient(timeout=15.0) as client:
        resp = await client.post(
            "https://google.serper.dev/search",
            headers={"X-API-KEY": api_key, "Content-Type": "application/json"},
            json={"q": query, "num": max_results},
        )
        resp.raise_for_status()
        data = resp.json()
    results = [
        {
            "title": item.get("title", ""),
            "url": item.get("link", ""),
            "snippet": item.get("snippet", ""),
        }
        for item in data.get("organic", [])[:max_results]
    ]
    return {"provider": "serper", "query": query, "results": results}


_DDG_LINK_RE = re.compile(
    r'<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>',
    re.S | re.I,
)
_DDG_SNIPPET_RE = re.compile(
    r'<a[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</a>|<div[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</div>',
    re.S | re.I,
)
_TAG_RE = re.compile(r"<[^>]+>")


def _strip_html(text: str) -> str:
    return re.sub(r"\s+", " ", unescape(_TAG_RE.sub("", text))).strip()


async def _search_duckduckgo(query: str, max_results: int) -> Dict[str, object]:
    results: List[Dict[str, str]] = []
    headers = {
        "User-Agent": "Mozilla/5.0 (compatible; MUSE-Agent/1.0; +https://github.com/muse-personal-ai-agent)"
    }
    async with httpx.AsyncClient(timeout=12.0, follow_redirects=True, headers=headers) as client:
        resp = await client.get("https://html.duckduckgo.com/html/", params={"q": query})
        resp.raise_for_status()
        html = resp.text

    links = _DDG_LINK_RE.findall(html)
    snippets = _DDG_SNIPPET_RE.findall(html)
    for idx, (href, raw_title) in enumerate(links[:max_results]):
        title = _strip_html(raw_title)
        snippet_raw = ""
        if idx < len(snippets):
            snippet_raw = snippets[idx][0] or snippets[idx][1]
        url = href
        # Decode DuckDuckGo redirect URLs (uddg param) when present
        m = re.search(r"[?&]uddg=([^&]+)", url)
        if m:
            from urllib.parse import unquote
            url = unquote(m.group(1))
        results.append({"title": title, "url": url, "snippet": _strip_html(snippet_raw)})

    return {"provider": "duckduckgo", "query": query, "results": results}
