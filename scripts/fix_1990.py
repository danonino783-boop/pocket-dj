"""1990年など『』形式のランキングを修正取得"""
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
    s.headers["User-Agent"] = "PocketDJ/1.0 (fix1990; taketoc3@gmail.com)"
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

# 「」『』両方に対応した正規表現
RANK_RE_COLON = re.compile(r'(\d+)位\s*(.+?)[:：][「『](.+?)[」』]')
RANK_RE_DIRECT = re.compile(r'(\d+)位\s*(.+?)[「『](.+?)[」』]')

def parse_li_ranking(section_html):
    results = []
    li_items = re.findall(r'<li[^>]*>(.*?)</li>', section_html, re.DOTALL)
    for li in li_items:
        text = re.sub(r'<[^>]+>', '', li).strip()
        text = re.sub(r'\[\d+\]', '', text)
        text = html_lib.unescape(text)
        m = RANK_RE_COLON.search(text) or RANK_RE_DIRECT.search(text)
        if m:
            artist = m.group(2).strip()
            artist = re.sub(r'^[はがをにもでや]', '', artist)
            artist = re.sub(r'の$', '', artist)
            title = re.sub(r'^[「『]+|[」』]+$', '', m.group(3).strip())
            results.append({"rank": int(m.group(1)), "artist": artist, "title": title})
    return results

def get_section(html, heading_keywords, exclude_keywords=None):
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
        if not any(k in heading_text for k in heading_keywords):
            continue
        if exclude_keywords and any(k in heading_text.lower() for k in exclude_keywords):
            continue
        end_match = re.search(r'<h[23]', section_content)
        if end_match:
            section_content = section_content[:end_match.start()]
        return section_content, heading_text
    return None, None

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)

    # 全年のliランキングを「」『』両対応で再パース
    # 特に 1990年、1980年台
    targets = ['1980','1981','1982','1983','1984','1985','1986','1987','1988','1989','1990']

    for y in targets:
        year = int(y)
        print("\n{}年 処理中...".format(year))
        html = fetch_html("{}年の音楽".format(year))
        if not html:
            print("  取得失敗"); time.sleep(2); continue

        section, heading = get_section(
            html,
            ("年間ランキング","年間TOP50","年間シングル","シングル年間","邦楽年間","総合年間",
             "邦楽シングル","総合シングル","シングル (日本)","オリコン年間"),
            exclude_keywords=('インディーズ','アルバム','アーティスト','カラオケ','洋楽','配信')
        )
        if not section:
            print("  セクションなし"); time.sleep(2); continue

        print("  セクション: {}".format(heading))
        ranking = parse_li_ranking(section)

        if ranking:
            data[y]['ranking'] = ranking
            r1 = ranking[0]
            print("  {}件 1位: {}「{}」".format(len(ranking), r1['artist'], r1['title']))
        else:
            print("  取得できず")
        time.sleep(2.5)

    # 全データの「」修正
    for year, v in data.items():
        for r in v.get('ranking', []):
            r['title'] = re.sub(r'^[「『]+|[」』]+$', '', r['title'])

    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    # 確認
    print("\n=== 最終確認 ===")
    no_r = [y for y,v in sorted_data.items() if not v['ranking']]
    print("ランキングなし残り: {}".format(no_r))
    for y in ['1985','1988','1990','1993','1994']:
        v = sorted_data.get(y,{})
        rk = v.get('ranking',[])
        r1 = rk[0] if rk else None
        tag = " 1位: {}「{}」".format(r1['artist'],r1['title']) if r1 else " (なし)"
        print("{}年: {}件{}".format(y, len(rk), tag))

    import os
    print("ファイルサイズ: {} KB".format(round(os.path.getsize(DATA_PATH)/1024,1)))

if __name__ == "__main__":
    main()
