"""1975年: プレーンテキスト形式のランキングを取得"""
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
    s.headers["User-Agent"] = "PocketDJ/1.0 (fix1975; taketoc3@gmail.com)"
    return s

SESSION = make_session()

def fetch_html(title):
    for attempt in range(4):
        r = SESSION.get(BASE_URL, params={"action": "parse", "page": title,
            "prop": "text", "format": "json", "utf8": "1"}, timeout=20)
        if r.status_code == 429:
            wait = 15*(attempt+1); print("    429 - {}秒".format(wait)); time.sleep(wait); continue
        r.raise_for_status()
        return r.json().get("parse",{}).get("text",{}).get("*")
    return None

def parse_plaintext_ranking(text):
    """プレーンテキストから "N位 アーティスト：「曲名」" を全て抽出"""
    results = []
    for m in RANK_RE_COLON.finditer(text):
        artist = re.sub(r'^[はがをにもでや]', '', m.group(2).strip())
        artist = re.sub(r'の$', '', html_lib.unescape(artist))
        title  = re.sub(r'^[「『]+|[」』]+$', '', html_lib.unescape(m.group(3).strip()))
        if title:
            results.append({"rank": int(m.group(1)), "artist": artist, "title": title})
    return results

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)

    html = fetch_html("1975年の音楽")
    if not html:
        print("取得失敗"); return

    # HTML全体のテキストから「年間TOP50」を含む部分を抽出
    plain = re.sub(r'<[^>]+>', ' ', html)
    plain = html_lib.unescape(re.sub(r'\s+', ' ', plain))

    # 「年間TOP50」の直後からランキングを取得
    idx = plain.find('年間TOP50')
    if idx < 0:
        print("年間TOP50 見つからず"); return

    chunk = plain[idx:idx+3000]
    ranking = parse_plaintext_ranking(chunk)

    if ranking:
        data['1975']['ranking'] = ranking
        r1 = ranking[0]
        print("成功: {}件 1位: {}「{}」".format(len(ranking), r1['artist'], r1['title']))
    else:
        print("取得できず")

    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    no_r = [y for y,v in sorted_data.items() if not v['ranking']]
    print("ランキングなし残り: {}".format(no_r))
    import os
    print("ファイルサイズ: {} KB".format(round(os.path.getsize(DATA_PATH)/1024, 1)))

if __name__ == "__main__":
    main()
