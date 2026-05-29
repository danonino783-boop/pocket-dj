"""
コンサート系データを誤取得した年のランキングを修正する。
ランキングセクション見出しの直後にある wikitable だけを対象にする。
"""
import json, re, time
from pathlib import Path
import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

BASE_URL = "https://ja.wikipedia.org/w/api.php"
DATA_PATH = Path("app/src/main/assets/music_year_data.json")
DELAY = 2.5

# アーティストが空 or コンサート系タイトルの怪しい年
BAD_YEARS = [1972, 1975, 1976, 1977, 1978, 1979,
             1985, 1986, 1987, 1988, 1989, 1990,
             1992, 1993, 1994, 1999]

# ランキングセクション見出しキーワード
RANK_HEADINGS = ("年間ランキング", "年間TOP50", "年間シングル", "シングル年間",
                 "邦楽年間", "総合年間", "オリコン年間",
                 "邦楽シングル", "総合シングル", "シングル (日本)")

def make_session():
    s = requests.Session()
    s.mount("https://", HTTPAdapter(max_retries=Retry(total=3, backoff_factor=3)))
    s.headers["User-Agent"] = "PocketDJ/1.0 (fix script; taketoc3@gmail.com)"
    return s

SESSION = make_session()

def fetch_html(title):
    for attempt in range(4):
        r = SESSION.get(BASE_URL, params={
            "action": "parse", "page": title,
            "prop": "text", "format": "json", "utf8": "1",
        }, timeout=20)
        if r.status_code == 429:
            wait = 15 * (attempt + 1)
            print("    429 - {}秒待機".format(wait))
            time.sleep(wait)
            continue
        r.raise_for_status()
        data = r.json()
        return data.get("parse", {}).get("text", {}).get("*")
    return None

def find_ranking_section_html(html):
    """ランキング見出し直後のセクションHTMLを返す。
    action=parse の HTML は <h3><span>見出し</span></h3> 形式。
    split すると [前の内容, <h3 ...>, <span>見出し</span></h3>本文, <h3...>, ...] となる。
    """
    parts = re.split(r'(<h[23][^>]*>)', html)
    for i, part in enumerate(parts):
        if not re.match(r'<h[23]', part):
            continue
        if i + 1 >= len(parts):
            continue
        body = parts[i + 1]
        # </h3> の前が見出しテキスト、後がセクション本文
        close_tag = re.search(r'</h[23]>', body)
        if not close_tag:
            continue
        heading_raw = body[:close_tag.start()]
        heading_text = re.sub(r'<[^>]+>', '', heading_raw).strip()
        section_content = body[close_tag.end():]

        heading_lower = heading_text.lower()
        is_ranking = any(k in heading_text for k in RANK_HEADINGS)
        is_excluded = any(k in heading_lower for k in ('インディーズ', 'アルバム', 'アーティスト', 'カラオケ'))
        if is_ranking and not is_excluded:
            end_match = re.search(r'<h[23]', section_content)
            if end_match:
                section_content = section_content[:end_match.start()]
            return section_content, heading_text
    return None, None

def parse_table_in_section(section_html):
    """セクション内の wikitable からシングルランキングを取得"""
    table_re = re.compile(
        r'<table[^>]*class="[^"]*wikitable[^"]*"[^>]*>(.*?)</table>',
        re.DOTALL
    )
    for table_match in table_re.finditer(section_html):
        table_html = table_match.group(1)

        # ヘッダ行からカラムインデックスを特定
        header_row = re.search(r'<tr[^>]*>(.*?)</tr>', table_html, re.DOTALL)
        if not header_row:
            continue
        headers_raw = re.findall(r'<t[dh][^>]*>(.*?)</t[dh]>', header_row.group(1), re.DOTALL)
        headers = [re.sub(r'<[^>]+>', '', h).strip() for h in headers_raw]

        rank_idx = title_idx = artist_idx = None
        for i, h in enumerate(headers):
            hl = h.lower()
            if any(k in hl for k in ('順位', '位')) and rank_idx is None:
                rank_idx = i
            elif any(k in hl for k in ('曲名', 'タイトル', 'シングル', 'title', '作品')) and title_idx is None:
                title_idx = i
            elif any(k in hl for k in ('アーティスト', '歌手', 'artist')) and artist_idx is None:
                artist_idx = i

        if title_idx is None:
            continue

        rows = re.findall(r'<tr[^>]*>(.*?)</tr>', table_html, re.DOTALL)[1:]
        results = []
        for row in rows:
            cells = re.findall(r'<t[dh][^>]*>(.*?)</t[dh]>', row, re.DOTALL)
            cells = [re.sub(r'<[^>]+>', '', c).strip() for c in cells]
            cells = [re.sub(r'\s+', ' ', c) for c in cells]
            if len(cells) < max(filter(lambda x: x is not None,
                                       [rank_idx or 0, title_idx, artist_idx or 0])) + 1:
                continue

            rank_raw = cells[rank_idx] if rank_idx is not None and rank_idx < len(cells) else str(len(results)+1)
            rank_m = re.search(r'(\d+)', rank_raw)
            rank = int(rank_m.group(1)) if rank_m else len(results) + 1

            title_val = cells[title_idx] if title_idx < len(cells) else ""
            artist_val = cells[artist_idx] if artist_idx is not None and artist_idx < len(cells) else ""

            title_val = re.sub(r'^[「『]|[」』]$', '', title_val.strip())

            # コンサート・フェスティバル系を除外
            if any(k in title_val for k in ('FESTIVAL', 'フェスティバル', 'ROCK FESTIVAL',
                                             'WIRE', 'WE LOVE', 'ジャンボリー', 'サマーピクニック')):
                continue
            if title_val and len(title_val) >= 1:
                results.append({"rank": rank, "artist": artist_val, "title": title_val})

        if results:
            return results

    return []

def parse_li_ranking(section_html):
    """テーブルがない場合、li 形式でランキングを取得"""
    ul_re = re.compile(r'(\d+)位\s*(.+?)[:：]「(.+?)」')
    direct_re = re.compile(r'(\d+)位\s*(.+?)「(.+?)」')
    results = []
    li_items = re.findall(r'<li[^>]*>(.*?)</li>', section_html, re.DOTALL)
    for li in li_items:
        text = re.sub(r'<[^>]+>', '', li).strip()
        text = re.sub(r'\[\d+\]', '', text)
        m = ul_re.search(text) or direct_re.search(text)
        if m:
            title = re.sub(r'^[「『]|[」』]$', '', m.group(3).strip())
            results.append({
                "rank": int(m.group(1)),
                "artist": m.group(2).strip(),
                "title": title,
            })
    return results

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)

    fixed = 0
    for year in BAD_YEARS:
        y = str(year)
        title = str(year) + "年の音楽"
        print("\n" + str(year) + "年 再取得中...")

        html = fetch_html(title)
        if not html:
            print("  取得失敗")
            data[y]['ranking'] = []
            time.sleep(DELAY)
            continue

        section_html, heading = find_ranking_section_html(html)
        if not section_html:
            print("  ランキングセクション見つからず → クリア")
            data[y]['ranking'] = []
            time.sleep(DELAY)
            continue

        print("  セクション: " + heading)
        ranking = parse_table_in_section(section_html)
        if not ranking:
            ranking = parse_li_ranking(section_html)

        if ranking:
            data[y]['ranking'] = ranking
            r1 = ranking[0]
            print("  取得: " + str(len(ranking)) + "件 1位: " + r1['artist'] + chr(12300) + r1['title'] + chr(12301))
            fixed += 1
        else:
            print("  取得できず → クリア")
            data[y]['ranking'] = []

        time.sleep(DELAY)

    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    print("\n完了: " + str(fixed) + "年分修正")

    # 最終サマリー
    with open(DATA_PATH, encoding='utf-8') as f:
        d = json.load(f)
    no_r = [y for y,v in d.items() if not v['ranking']]
    no_e = [y for y,v in d.items() if not v['events']]
    print("ランキングなし残り: " + str(no_r))
    print("できごとなし残り: " + str(no_e))
    import os
    print("ファイルサイズ: " + str(round(os.path.getsize(DATA_PATH)/1024, 1)) + " KB")

if __name__ == "__main__":
    main()
