"""1972,1975,1980-1984,1990 の最終修正"""
import json, re, time, html as html_lib
from pathlib import Path
import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

BASE_URL = "https://ja.wikipedia.org/w/api.php"
DATA_PATH = Path("app/src/main/assets/music_year_data.json")

RANK_RE_COLON  = re.compile(r'(\d+)位\s*(.+?)[:：][「『](.+?)[」』]')
RANK_RE_DIRECT = re.compile(r'(\d+)位\s*(.+?)[「『](.+?)[」』]')

def make_session():
    s = requests.Session()
    s.mount("https://", HTTPAdapter(max_retries=Retry(total=3, backoff_factor=3)))
    s.headers["User-Agent"] = "PocketDJ/1.0 (fix_final; taketoc3@gmail.com)"
    return s

SESSION = make_session()

def fetch_html(title):
    for attempt in range(4):
        r = SESSION.get(BASE_URL, params={
            "action": "parse", "page": title,
            "prop": "text", "format": "json", "utf8": "1",
        }, timeout=20)
        if r.status_code == 429:
            wait = 15*(attempt+1); print("    429 - {}秒".format(wait)); time.sleep(wait); continue
        r.raise_for_status()
        return r.json().get("parse",{}).get("text",{}).get("*")
    return None

def get_ranking_section(html, year):
    """年ごとに適切なランキングセクションを探す"""
    parts = re.split(r'(<h[23][^>]*>)', html)
    best = None  # (priority, section_content, heading)

    # 優先度: 総合シングル > 年間TOP > シングル(日本)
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
        end_match = re.search(r'<h[23]', section_content)
        if end_match:
            section_content = section_content[:end_match.start()]

        hl = heading_text.lower()
        # 除外（インディーズ、アルバム、アーティスト等）
        if any(k in hl for k in ('インディーズ','アルバム','アーティスト','カラオケ','配信')):
            continue
        # 洋楽のみのセクションは除外（ただし邦楽・洋楽混合は許可）
        if heading_text == '洋楽シングル' or heading_text == 'シングル':
            continue

        # 優先度付け
        priority = 0
        if any(k in heading_text for k in ('総合シングル', '邦楽年間', 'シングル年間')):
            priority = 3
        elif any(k in heading_text for k in ('年間TOP50', '年間ランキング', '年間シングルTOP')):
            priority = 2
        elif any(k in heading_text for k in ('シングル (日本)', '邦楽シングル')):
            priority = 1

        if priority > 0:
            if best is None or priority > best[0]:
                best = (priority, section_content, heading_text)

    if best:
        return best[1], best[2]
    return None, None

def parse_li_ranking(section_html):
    results = []
    li_items = re.findall(r'<li[^>]*>(.*?)</li>', section_html, re.DOTALL)
    for li in li_items:
        text = re.sub(r'<[^>]+>', '', li).strip()
        text = re.sub(r'\[\d+\]|\[注\s*\d+\]', '', text)
        text = html_lib.unescape(text)
        m = RANK_RE_COLON.search(text) or RANK_RE_DIRECT.search(text)
        if m:
            artist = html_lib.unescape(m.group(2).strip())
            artist = re.sub(r'^[はがをにもでや]', '', artist)
            artist = re.sub(r'の$', '', artist)
            title  = re.sub(r'^[「『]+|[」』]+$', '', html_lib.unescape(m.group(3).strip()))
            if title:
                results.append({"rank": int(m.group(1)), "artist": artist, "title": title})
    return results

def parse_table_ranking(section_html):
    results = []
    table_re = re.compile(r'<table[^>]*wikitable[^>]*>(.*?)</table>', re.DOTALL)
    for table_match in table_re.finditer(section_html):
        table_html = table_match.group(1)
        headers_raw = re.findall(r'<th[^>]*>(.*?)</th>', table_html, re.DOTALL)
        headers = [re.sub(r'<[^>]+>', '', h).strip() for h in headers_raw]

        rank_idx = title_idx = artist_idx = None
        for idx, h in enumerate(headers):
            hl = h.lower()
            if any(k in hl for k in ('順位','位')) and rank_idx is None:
                rank_idx = idx
            elif any(k in hl for k in ('曲名','タイトル','シングル','作品','title')) and title_idx is None:
                title_idx = idx
            elif any(k in hl for k in ('アーティスト','歌手','artist')) and artist_idx is None:
                artist_idx = idx

        if title_idx is None:
            continue

        rows = re.findall(r'<tr[^>]*>(.*?)</tr>', table_html, re.DOTALL)[1:]
        for row in rows:
            cells_raw = re.findall(r'<t[dh][^>]*>(.*?)</t[dh]>', row, re.DOTALL)
            cells = [html_lib.unescape(re.sub(r'<[^>]+>', '', c).strip()) for c in cells_raw]
            cells = [re.sub(r'\s+', ' ', c) for c in cells]
            max_needed = max(filter(lambda x: x is not None, [rank_idx or 0, title_idx, artist_idx or 0]))
            if len(cells) <= max_needed:
                continue
            rank_m = re.search(r'(\d+)', cells[rank_idx] if rank_idx is not None else "")
            rank = int(rank_m.group(1)) if rank_m else len(results)+1
            title_val = re.sub(r'^[「『]+|[」』]+$', '', cells[title_idx].strip())
            artist_val = cells[artist_idx].strip() if artist_idx is not None and artist_idx < len(cells) else ""
            if title_val and not any(k in title_val for k in ('FESTIVAL','フェスティバル','WIRE','ジャンボリー')):
                results.append({"rank": rank, "artist": artist_val, "title": title_val})
        if results:
            return results
    return []

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)

    targets = [1972, 1975, 1980, 1981, 1982, 1983, 1984, 1990]

    for year in targets:
        y = str(year)
        print("\n{}年 処理中...".format(year))
        html = fetch_html("{}年の音楽".format(year))
        if not html:
            print("  取得失敗"); time.sleep(2); continue

        section, heading = get_ranking_section(html, year)
        if not section:
            print("  ランキングセクションなし"); time.sleep(2); continue

        print("  セクション: {}".format(heading))
        ranking = parse_li_ranking(section) or parse_table_ranking(section)

        if ranking:
            data[y]['ranking'] = ranking
            r1 = ranking[0]
            print("  {}件 1位: {}「{}」".format(len(ranking), r1['artist'], r1['title']))
        else:
            print("  取得できず")
        time.sleep(2.5)

    # 全データの最終クリーニング
    for year, v in data.items():
        for r in v.get('ranking', []):
            r['title']  = re.sub(r'^[「『]+|[」』]+$', '', html_lib.unescape(r.get('title','')))
            r['artist'] = html_lib.unescape(r.get('artist',''))

    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    print("\n=== 最終サマリー ===")
    no_r = [y for y,v in sorted_data.items() if not v['ranking']]
    print("ランキングなし残り: {}".format(no_r))
    for y in ['1972','1975','1980','1984','1990','2006','2021']:
        v = sorted_data.get(y,{})
        rk = v.get('ranking',[])
        ev = len(v.get('events',[]))
        r1 = rk[0] if rk else None
        tag = " 1位: {}「{}」".format(r1['artist'],r1['title']) if r1 else " (なし)"
        print("{}年: できごと{}件 ランキング{}件{}".format(y, ev, len(rk), tag))

    import os
    print("ファイルサイズ: {} KB".format(round(os.path.getsize(DATA_PATH)/1024, 1)))

if __name__ == "__main__":
    main()
