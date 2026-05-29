"""1972・1975年専用取得"""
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
    s.headers["User-Agent"] = "PocketDJ/1.0 (fix72; taketoc3@gmail.com)"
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

def get_all_sections(html):
    """全セクション (heading_text, section_content) のリストを返す"""
    parts = re.split(r'(<h[23][^>]*>)', html)
    sections = []
    for i, part in enumerate(parts):
        if not re.match(r'<h[23]', part):
            continue
        if i + 1 >= len(parts):
            continue
        body = parts[i + 1]
        close_tag = re.search(r'</h[23]>', body)
        if not close_tag:
            continue
        heading_text = html_lib.unescape(re.sub(r'<[^>]+>', '', body[:close_tag.start()])).strip()
        section_content = body[close_tag.end():]
        end_match = re.search(r'<h[23]', section_content)
        if end_match:
            section_content = section_content[:end_match.start()]
        sections.append((heading_text, section_content))
    return sections

def parse_li_ranking(section_html):
    results = []
    li_items = re.findall(r'<li[^>]*>(.*?)</li>', section_html, re.DOTALL)
    for li in li_items:
        text = re.sub(r'<[^>]+>', '', li).strip()
        text = re.sub(r'\[\d+\]|\[注\s*\d+\]', '', text)
        text = html_lib.unescape(text)
        m = RANK_RE_COLON.search(text) or RANK_RE_DIRECT.search(text)
        if m:
            artist = re.sub(r'^[はがをにもでや]', '', m.group(2).strip())
            artist = re.sub(r'の$', '', html_lib.unescape(artist))
            title  = re.sub(r'^[「『]+|[」』]+$', '', html_lib.unescape(m.group(3).strip()))
            if title:
                results.append({"rank": int(m.group(1)), "artist": artist, "title": title})
    return results

def parse_table_ranking(section_html):
    results = []
    table_re = re.compile(r'<table[^>]*wikitable[^>]*>(.*?)</table>', re.DOTALL)
    for table_match in table_re.finditer(section_html):
        table_html = table_match.group(1)
        # テーブルのデータ行から li形式ランキングを探す
        # セルのテキストを取得
        cells_text = re.sub(r'<[^>]+>', '', table_html)
        cells_text = html_lib.unescape(cells_text)
        # "N位 アーティスト「曲名」" パターンをテキスト全体から探す
        for m in RANK_RE_COLON.finditer(cells_text):
            artist = re.sub(r'^[はがをにもでや]', '', m.group(2).strip())
            title = re.sub(r'^[「『]+|[」』]+$', '', m.group(3).strip())
            if title:
                results.append({"rank": int(m.group(1)), "artist": artist.strip(), "title": title})
        for m in RANK_RE_DIRECT.finditer(cells_text):
            if any(r['rank'] == int(m.group(1)) for r in results):
                continue
            artist = re.sub(r'^[はがをにもでや]', '', m.group(2).strip())
            title = re.sub(r'^[「『]+|[」』]+$', '', m.group(3).strip())
            if title:
                results.append({"rank": int(m.group(1)), "artist": artist.strip(), "title": title})
        if results:
            results.sort(key=lambda x: x['rank'])
            return results
    return []

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)

    for year in [1972, 1975]:
        y = str(year)
        print("\n{}年 処理中...".format(year))
        html = fetch_html("{}年の音楽".format(year))
        if not html:
            print("  取得失敗"); time.sleep(2); continue

        sections = get_all_sections(html)
        # ランキング関連セクションを全て試す
        RANK_KW = ("ランキング","年間チャート","シングル（邦","シングル(邦","日本でのランキング","年間TOP")
        EXCL_KW = ('アルバム','アーティスト','カラオケ','配信','イベント','賞')

        for heading, section in sections:
            if not any(k in heading for k in RANK_KW):
                continue
            if any(k in heading for k in EXCL_KW):
                continue
            print("  試行: {}".format(heading))
            ranking = parse_li_ranking(section) or parse_table_ranking(section)
            if ranking:
                data[y]['ranking'] = ranking
                r1 = ranking[0]
                print("  成功: {}件 1位: {}「{}」".format(len(ranking), r1['artist'], r1['title']))
                break
        else:
            print("  ランキング取得できず")
        time.sleep(2.5)

    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    print("\n=== 最終確認 ===")
    no_r = [y for y,v in sorted_data.items() if not v['ranking']]
    print("ランキングなし残り: {}".format(no_r))
    for y in ['1972','1975']:
        v = sorted_data.get(y,{})
        rk = v.get('ranking',[])
        r1 = rk[0] if rk else None
        tag = " 1位: {}「{}」".format(r1['artist'],r1['title']) if r1 else " (なし)"
        print("{}年: {}件{}".format(y, len(rk), tag))

    import os
    print("ファイルサイズ: {} KB".format(round(os.path.getsize(DATA_PATH)/1024, 1)))

if __name__ == "__main__":
    main()
