"""从公开配置表生成单层 TVBox 多仓。依赖 requests 和 beautifulsoup4。"""

import argparse
import json
import re
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import requests
from bs4 import BeautifulSoup


def valid_site_config(entry):
    try:
        with requests.get(entry["url"], timeout=(4, 8), stream=True) as response:
            response.raise_for_status()
            body = bytearray()
            for block in response.iter_content(65536):
                body.extend(block)
                if len(body) > 4_000_000:
                    return False
            config = json.loads(body)
        sites = config.get("sites") if isinstance(config, dict) else None
        return isinstance(sites, list) and bool(sites) and all(
            isinstance(site, dict) and all(site.get(k) for k in ("key", "name", "api"))
            for site in sites
        )
    except (requests.RequestException, ValueError, UnicodeError):
        return False


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--match", default=".", help="按名称或 URL 正则筛选")
    parser.add_argument("--output", type=Path, default=Path("collection.json"))
    args = parser.parse_args()
    pattern = re.compile(args.match, re.I)
    page = requests.get("https://tvbox.clbug.com/user.php", timeout=30)
    page.raise_for_status()
    entries = {}
    for row in BeautifulSoup(page.content, "html.parser").select("tr[data-url]"):
        url = row["data-url"].strip()
        name = row.select_one(".td-name").get_text(strip=True) or url
        if url.startswith(("https://", "http://")) and pattern.search(name + " " + url):
            entries.setdefault(url, {"name": name, "url": url})
    with ThreadPoolExecutor(max_workers=8) as pool:
        results = pool.map(valid_site_config, entries.values())
        urls = [entry for entry, valid in zip(entries.values(), results) if valid]
    if not urls:
        raise SystemExit("没有通过校验的配置，保留原文件")
    content = json.dumps({"urls": urls}, ensure_ascii=False, indent=2)
    args.output.write_text(content + "\n", encoding="utf-8")
    print(f"候选 {len(entries)} 条，通过 {len(urls)} 条")


if __name__ == "__main__":
    main()
