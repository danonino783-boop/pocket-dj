"""最終クリーンアップ: 残り問題の修正"""
import json, re, time, html as html_lib
from pathlib import Path
import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

BASE_URL = "https://ja.wikipedia.org/w/api.php"
DATA_PATH = Path("app/src/main/assets/music_year_data.json")

def make_session():
    s = requests.Session()
    s.mount("https://", HTTPAdapter(max_retries=Retry(total=3, backoff_factor=3)))
    s.headers["User-Agent"] = "PocketDJ/1.0 (fix_last; taketoc3@gmail.com)"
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

def clean_title(t):
    """タイトルの先頭「 を除去"""
    return re.sub(r'^[「『]+', '', t.strip())

def debug_1990(html):
    """1990年の総合シングルセクションを詳しく確認"""
    # h2/h3 で分割して "総合シングル" セクションを探す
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
        if '総合シングル' not in heading_text:
            continue
        section_content = body[close_tag.end():]
        end_match = re.search(r'<h[23]', section_content)
        if end_match:
            section_content = section_content[:end_match.start()]
        print("セクション: " + heading_text)
        # テーブルのヘッダを表示
        table_re = re.compile(r'<table[^>]*wikitable[^>]*>(.*?)</table>', re.DOTALL)
        for j, t in enumerate(table_re.finditer(section_content)):
            headers_raw = re.findall(r'<th[^>]*>(.*?)</th>', t.group(1), re.DOTALL)
            headers = [re.sub(r'<[^>]+>', '', h).strip() for h in headers_raw[:6]]
            print("  table{}: {}".format(j+1, headers))
            # 最初の3データ行を確認
            rows = re.findall(r'<tr[^>]*>(.*?)</tr>', t.group(1), re.DOTALL)[1:4]
            for row in rows:
                cells = re.findall(r'<t[dh][^>]*>(.*?)</t[dh]>', row, re.DOTALL)
                cells = [re.sub(r'<[^>]+>', '', c).strip()[:30] for c in cells[:5]]
                print("    row: {}".format(cells))

def parse_1990_ranking(html):
    """1990年の総合シングルランキングをli形式で取得"""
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
        if '総合シングル' not in heading_text:
            continue
        section_content = body[close_tag.end():]
        end_match = re.search(r'<h[23]', section_content)
        if end_match:
            section_content = section_content[:end_match.start()]

        # li 形式でパース
        ul_re = re.compile(r'(\d+)位\s*(.+?)[:：]「(.+?)」')
        direct_re = re.compile(r'(\d+)位\s*(.+?)「(.+?)」')
        results = []
        li_items = re.findall(r'<li[^>]*>(.*?)</li>', section_content, re.DOTALL)
        for li in li_items:
            text = re.sub(r'<[^>]+>', '', li).strip()
            text = re.sub(r'\[\d+\]', '', text)
            m = ul_re.search(text) or direct_re.search(text)
            if m:
                results.append({
                    "rank": int(m.group(1)),
                    "artist": html_lib.unescape(m.group(2).strip()),
                    "title": clean_title(html_lib.unescape(m.group(3).strip())),
                })
        if results:
            return results
    return []

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)

    # 1. タイトル先頭の「 を全データで修正
    fixed_titles = 0
    for year, v in data.items():
        for r in v.get('ranking', []):
            cleaned = clean_title(r['title'])
            if cleaned != r['title']:
                r['title'] = cleaned
                fixed_titles += 1
    print("タイトル修正: {}件".format(fixed_titles))

    # 2. 1975年のゴミデータをクリア
    if data.get('1975', {}).get('ranking'):
        r = data['1975']['ranking']
        if len(r) <= 2 or (r and not r[0]['artist']):
            data['1975']['ranking'] = []
            print("1975年: 不正ランキングをクリア")

    # 3. 1990年のランキングをクリアして再取得
    print("\n1990年 再取得...")
    html_1990 = fetch_html("1990年の音楽")
    if html_1990:
        debug_1990(html_1990)
        ranking_1990 = parse_1990_ranking(html_1990)
        if ranking_1990:
            data['1990']['ranking'] = ranking_1990
            r1 = ranking_1990[0]
            print("取得成功: {}件 1位: {}「{}」".format(len(ranking_1990), r1['artist'], r1['title']))
        else:
            data['1990']['ranking'] = []
            print("取得できず → クリア")
    time.sleep(2)

    # 保存
    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    # 最終確認
    print("\n=== 最終サマリー ===")
    no_r = [y for y,v in sorted_data.items() if not v['ranking']]
    print("ランキングなし残り: {}".format(no_r))

    import os
    print("ファイルサイズ: {} KB".format(round(os.path.getsize(DATA_PATH)/1024, 1)))

    for y in ['1975','1976','1977','1978','1979','1990','1994']:
        v = sorted_data.get(y, {})
        rk = v.get('ranking', [])
        r1 = rk[0] if rk else None
        tag = " 1位: {}「{}」".format(r1['artist'], r1['title']) if r1 else " (なし)"
        print("{}年: {}件{}".format(y, len(rk), tag))

if __name__ == "__main__":
    main()
