"""
ランキング未取得年に対して action=parse&prop=text で完全HTML取得 → テーブルパース
できごと未取得年に対して月別セクションからイベント情報を再取得
"""
import json, re, time
from pathlib import Path
import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

BASE_URL = "https://ja.wikipedia.org/w/api.php"
DATA_PATH = Path("app/src/main/assets/music_year_data.json")
DELAY = 2.5

def make_session():
    s = requests.Session()
    s.mount("https://", HTTPAdapter(max_retries=Retry(total=3, backoff_factor=3)))
    s.headers["User-Agent"] = "PocketDJ/1.0 (scrape; taketoc3@gmail.com)"
    return s

SESSION = make_session()

def fetch_parse_html(title):
    """action=parse で完全HTMLを取得"""
    for attempt in range(4):
        r = SESSION.get(BASE_URL, params={
            "action": "parse", "page": title,
            "prop": "text", "format": "json", "utf8": "1",
        }, timeout=20)
        if r.status_code == 429:
            wait = 15 * (attempt + 1)
            print(f"    429 - {wait}秒待機")
            time.sleep(wait)
            continue
        r.raise_for_status()
        data = r.json()
        if "error" in data:
            return None
        return data["parse"]["text"]["*"]
    return None

def parse_ranking_from_html(html):
    """
    wikitable からランキングを抽出。
    形式1: <td>1位</td><td>アーティスト</td><td>曲名</td>
    形式2: <li>1位 アーティスト：「曲名」</li>  (既存の extract でも取れるが念のため)
    形式3: <ol><li>アーティスト「曲名」</li>...  
    """
    results = []
    
    # テーブル形式のパース
    # wikitable を探す
    table_re = re.compile(r'<table[^>]*class="[^"]*wikitable[^"]*"[^>]*>(.*?)</table>', re.DOTALL)
    for table_match in table_re.finditer(html):
        table_html = table_match.group(1)
        # テーブルのヘッダを確認（シングルランキング系か）
        headers_raw = re.findall(r'<th[^>]*>(.*?)</th>', table_html, re.DOTALL)
        headers = [re.sub(r'<[^>]+>', '', h).strip() for h in headers_raw]
        header_text = ' '.join(headers).lower()
        if not any(k in header_text for k in ('曲', 'タイトル', 'シングル', 'title', '順位', '位')):
            continue
        
        # 行を取得
        rows = re.findall(r'<tr[^>]*>(.*?)</tr>', table_html, re.DOTALL)
        rank_idx = title_idx = artist_idx = None
        for i, h in enumerate(headers):
            h_l = h.lower()
            if any(k in h_l for k in ('順位', '位')):
                rank_idx = i
            elif any(k in h_l for k in ('曲名', 'タイトル', 'title', 'single', 'シングル')):
                title_idx = i
            elif any(k in h_l for k in ('アーティスト', '歌手', '歌い手', 'artist')):
                artist_idx = i
        
        if title_idx is None:
            continue
        
        for row in rows[1:]:  # ヘッダ行スキップ
            cells = re.findall(r'<t[dh][^>]*>(.*?)</t[dh]>', row, re.DOTALL)
            cells = [re.sub(r'<[^>]+>', '', c).strip() for c in cells]
            cells = [re.sub(r'\s+', ' ', c).strip() for c in cells]
            if len(cells) < 2:
                continue
            
            # 順位の取得
            rank_raw = cells[rank_idx].strip() if rank_idx is not None and rank_idx < len(cells) else str(len(results)+1)
            rank_m = re.search(r'(\d+)', rank_raw)
            rank = int(rank_m.group(1)) if rank_m else len(results) + 1
            
            title_val = cells[title_idx].strip() if title_idx < len(cells) else ""
            artist_val = cells[artist_idx].strip() if artist_idx is not None and artist_idx < len(cells) else ""
            
            # 曲名から「」を除去
            title_val = re.sub(r'^[「『]|[」』]$', '', title_val)
            
            if title_val and len(title_val) >= 1:
                results.append({"rank": rank, "artist": artist_val, "title": title_val})
        
        if results:
            return results
    
    # テーブルで取れなかった場合、li 形式も試みる
    # "N位 アーティスト：「タイトル」" 形式
    ul_re = re.compile(r'(\d+)位\s*(.+?)[:：]「(.+?)」')
    ol_re = re.compile(r'<li[^>]*>(.+?)「(.+?)」</li>')
    
    li_items = re.findall(r'<li[^>]*>(.*?)</li>', html, re.DOTALL)
    li_texts = [re.sub(r'<[^>]+>', '', li).strip() for li in li_items]
    
    for i, text in enumerate(li_texts):
        m = ul_re.search(text)
        if m:
            results.append({"rank": int(m.group(1)), "artist": m.group(2).strip(), "title": m.group(3).strip()})
    
    return results

def parse_events_from_html(html):
    """月別セクションのイベントを<li>タグから取得"""
    events = []
    # 月別セクション（1月〜12月）のリストアイテムを取得
    # セクションは <h2> または <h3> で区切られる
    # ここでは "できごと" "詳細" "動向" セクション内の li を取得
    
    # セクションを分割
    sections = re.split(r'<h[23][^>]*>', html)
    for section in sections:
        heading_m = re.match(r'(.*?)</h[23]>', section, re.DOTALL)
        if not heading_m:
            continue
        heading = re.sub(r'<[^>]+>', '', heading_m.group(1)).strip()
        
        is_events = any(k in heading for k in ('概要', 'できごと', '動向', '出来事', '詳細'))
        is_month = re.match(r'^\d{1,2}月$', heading)
        
        if not (is_events or is_month):
            continue
        
        li_items = re.findall(r'<li[^>]*>(.*?)</li>', section, re.DOTALL)
        for li in li_items:
            text = re.sub(r'<[^>]+>', '', li).strip()
            text = re.sub(r'\[\d+\]', '', text).strip()
            # 日付プレフィックスを除去
            text = re.sub(r'^\d+日\s*[-－]\s*', '', text)
            text = re.sub(r'^\d{4}年\d+月\d+日\s*[-－]\s*', '', text)
            if len(text) >= 10:
                events.append(text)
    
    return events

def main():
    with open(DATA_PATH, encoding='utf-8') as f:
        data = json.load(f)
    
    missing_ranking = [y for y, v in data.items() if not v['ranking']]
    missing_events = [y for y, v in data.items() if not v['events']]
    
    print(f"ランキング未取得: {missing_ranking}")
    print(f"できごと未取得: {missing_events}")
    
    updated = 0
    
    for year_str in sorted(set(missing_ranking + missing_events), key=int):
        year = int(year_str)
        need_ranking = year_str in missing_ranking
        need_events = year_str in missing_events
        
        title = f"{year}年の音楽"
        print(f"\n{year}年 処理中...")
        
        html = fetch_parse_html(title)
        if not html:
            print(f"  {year}年: 取得失敗")
            time.sleep(DELAY)
            continue
        
        changed = False
        if need_ranking:
            ranking = parse_ranking_from_html(html)
            if ranking:
                data[year_str]['ranking'] = ranking
                print(f"  ランキング取得: {len(ranking)}件 (1位: {ranking[0]['artist']}/{ranking[0]['title']})")
                changed = True
            else:
                print(f"  ランキング: 取得できず")
        
        if need_events:
            events = parse_events_from_html(html)
            if events:
                data[year_str]['events'] = events
                print(f"  できごと取得: {len(events)}件")
                changed = True
            else:
                print(f"  できごと: 取得できず")
        
        if changed:
            updated += 1
        
        time.sleep(DELAY)
    
    # 保存
    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(DATA_PATH, 'w', encoding='utf-8') as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)
    
    print(f"\n完了: {updated}年分更新")
    print(f"ファイルサイズ: {DATA_PATH.stat().st_size / 1024:.1f} KB")

if __name__ == "__main__":
    main()
