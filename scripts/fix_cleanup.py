"""
1. アーティスト名の後処理（HTMLエンティティデコード、先頭助詞・末尾「の」除去）
2. 残り未取得年（1972/1975-1978/1990）の追加調査と取得
"""
import json, re, time, html as html_lib
from pathlib import Path
import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

BASE_URL = "https://ja.wikipedia.org/w/api.php"
DATA_PATH = Path("app/src/main/assets/music_year_data.json")
DELAY = 2.5

MISSING_YEARS = [1972, 1975, 1976, 1977, 1978, 1990]

def make_session():
    s = requests.Session()
    s.mount("https://", HTTPAdapter(max_retries=Retry(total=3, backoff_factor=3)))
    s.headers["User-Agent"] = "PocketDJ/1.0 (cleanup; taketoc3@gmail.com)"
    return s

SESSION = make_session()

def fetch_html(title):
    for attempt in range(4):
        r = SESSION.get(BASE_URL, params={
            "action": "parse", "page": title,
            "prop": "text", "format": "json", "utf8": "1",
        }, timeout=20)
        if r.status_code == 429:
            wait = 15 * (attempt + 1); print("    429 - {}秒".format(wait)); time.sleep(wait); continue
        r.raise_for_status()
        return r.json().get("parse", {}).get("text", {}).get("*")
    return None

def clean_artist(artist):
    """アーティスト名の後処理"""
    a = html_lib.unescape(artist.strip())  # &amp; → & 等
    a = re.sub(r'^[はがをにもでや]', '', a)  # 先頭の助詞除去
    a = re.sub(r'の$', '', a)               # 末尾「の」除去
    return a.strip()

def clean_all_artists(data):
    """全データのアーティスト名を後処理"""
    count = 0
    for year, v in data.items():
        for r in v.get('ranking', []):
            cleaned = clean_artist(r['artist'])
            if cleaned != r['artist']:
                r['artist'] = cleaned
                count += 1
    print("アーティスト名修正: {}件".format(count))

def parse_table_from_html(html, section_keywords):
    """指定キーワードのセクション内テーブルをパース"""
    parts = re.split(r'(<h[23][^>]*>)', html)
    for i, part in enumerate(parts):
        if not re.match(r'<h[23]', part):
            continue
        if i + 1 >= len(parts):
            continue
        body = parts[i + 1]
        close_tag = re.search(r'</h[23]>', body)
        if not close_tag:
            continue
        heading_text = re.sub(r'<[^>]+>', '', body[:close_tag.start()]).strip()
        section_content = body[close_tag.end():]

        if not any(k in heading_text for k in section_keywords):
            continue
        if any(k in heading_text.lower() for k in ('インディーズ', 'アルバム', 'アーティスト', 'カラオケ', '洋楽')):
            continue

        end_match = re.search(r'<h[23]', section_content)
        if end_match:
            section_content = section_content[:end_match.start()]

        # テーブルをパース
        table_re = re.compile(r'<table[^>]*wikitable[^>]*>(.*?)</table>', re.DOTALL)
        for table_match in table_re.finditer(section_content):
            table_html = table_match.group(1)
            headers_raw = re.findall(r'<th[^>]*>(.*?)</th>', table_html, re.DOTALL)
            headers = [re.sub(r'<[^>]+>', '', h).strip() for h in headers_raw]

            rank_idx = title_idx = artist_idx = None
            for idx, h in enumerate(headers):
                hl = h.lower()
                if any(k in hl for k in ('順位', '位')) and rank_idx is None:
                    rank_idx = idx
                elif any(k in hl for k in ('曲名', 'タイトル', 'シングル', '作品名', 'title')) and title_idx is None:
                    title_idx = idx
                elif any(k in hl for k in ('アーティスト', '歌手', 'artist')) and artist_idx is None:
                    artist_idx = idx

            if title_idx is None:
                continue

            rows = re.findall(r'<tr[^>]*>(.*?)</tr>', table_html, re.DOTALL)[1:]
            results = []
            for row in rows:
                cells = re.findall(r'<t[dh][^>]*>(.*?)</t[dh]>', row, re.DOTALL)
                cells = [re.sub(r'<[^>]+>', '', c).strip() for c in cells]
                cells = [re.sub(r'\s+', ' ', c) for c in cells]
                max_needed = max(filter(lambda x: x is not None, [rank_idx or 0, title_idx, artist_idx or 0]))
                if len(cells) <= max_needed:
                    continue

                rank_m = re.search(r'(\d+)', cells[rank_idx] if rank_idx is not None else "")
                rank = int(rank_m.group(1)) if rank_m else len(results) + 1
                title_val = re.sub(r'^[「『]|[」』]$', '', cells[title_idx].strip())
                artist_val = cells[artist_idx].strip() if artist_idx is not None and artist_idx < len(cells) else ""
                artist_val = html_lib.unescape(artist_val)

                if title_val and len(title_val) >= 1 and not any(
                    k in title_val for k in ('FESTIVAL', 'フェスティバル', 'ROCK FESTIVAL', 'WIRE', 'ジャンボリー')
                ):
                    results.append({"rank": rank, "artist": artist_val, "title": title_val})

            if results:
                print("  セクション「{}」: {}件".format(heading_text, len(results)))
                return results

        # li形式も試みる
        li_re = re.compile(r'(\d+)位\s*(.+?)[:：「](.+?)[」]')
        li_items = re.findall(r'<li[^>]*>(.*?)</li>', section_content, re.DOTALL)
        results = []
        for li in li_items:
            text = re.sub(r'<[^>]+>', '', li).strip()
            m = li_re.search(text)
            if m:
                results.append({
                    "rank": int(m.group(1)),
                    "artist": html_lib.unescape(m.group(2).strip()),
                    "title": html_lib.unescape(m.group(3).strip()),
                })
        if results:
            print("  li形式「{}」: {}件".format(heading_text, len(results)))
            return results

    return []

def debug_sections(year):
    """特定年のセクション見出しを確認"""
    html = fetch_html(str(year) + "年の音楽")
    if not html:
        return
    parts = re.split(r'<h[23][^>]*>(.*?)</h[23]>', html, flags=re.DOTALL)
    headings = parts[1::2]  # 奇数インデックスが見出し
    clean_h = [re.sub(r'<[^>]+>', '', h).strip() for h in headings]
    rank_h = [h for h in clean_h if any(k in h for k in ('ランキング','TOP','シングル','年間','位'))]
    print("  {}年 ランキング関連見出し: {}".format(year, rank_h[:8]))

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)

    # Step 1: 全データのアーティスト名後処理
    clean_all_artists(data)

    # Step 2: 未取得年を調査・取得
    print("\n=== 未取得年の追加取得 ===")
    for year in MISSING_YEARS:
        y = str(year)
        print("\n{}年 調査中...".format(year))
        html = fetch_html(str(year) + "年の音楽")
        if not html:
            print("  取得失敗")
            time.sleep(DELAY)
            continue

        # セクション確認
        debug_sections(year)

        # ランキング取得試行（広いキーワードで）
        keywords = ("年間", "シングル", "TOP50", "TOP25", "ランキング", "オリコン", "邦楽")
        ranking = parse_table_from_html(html, keywords)
        if ranking:
            data[y]['ranking'] = ranking
            r1 = ranking[0]
            print("  取得成功: {}件 1位: {}「{}」".format(len(ranking), r1['artist'], r1['title']))
        else:
            print("  取得できず（ページにランキングデータなし）")

        time.sleep(DELAY)

    # 保存
    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    # 最終確認
    print("\n=== 最終サマリー ===")
    no_r = [y for y,v in sorted_data.items() if not v['ranking']]
    no_e = [y for y,v in sorted_data.items() if not v['events']]
    print("ランキングなし残り: {}".format(no_r))
    print("できごとなし残り: {}".format(no_e))

    import os
    print("ファイルサイズ: {} KB".format(round(os.path.getsize(DATA_PATH)/1024, 1)))

    # サンプル確認
    print("\n=== サンプル ===")
    for y in ['1979','1985','1990','1992','1994','1999']:
        v = sorted_data.get(y, {})
        rk = v.get('ranking', [])
        r1 = rk[0] if rk else None
        tag = " 1位: {}「{}」".format(r1['artist'], r1['title']) if r1 else " (なし)"
        print("{}年: {}件{}".format(y, len(rk), tag))

if __name__ == "__main__":
    main()
