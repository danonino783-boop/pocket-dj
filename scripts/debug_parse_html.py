"""parse API の HTML でセクション見出しとランキング関連テキストを確認"""
import re, sys, time
sys.path.insert(0, 'scripts')
import fix_ranking as f

for year in [1980, 1990, 1999]:
    html = f.fetch_html(str(year) + "年の音楽")
    if not html:
        print(str(year) + "年: 取得失敗"); time.sleep(2); continue

    # h2/h3 の見出しテキストを全部抽出
    headings = re.findall(r'<h[23][^>]*>(.*?)</h[23]>', html, re.DOTALL)
    clean_h = [re.sub(r'<[^>]+>', '', h).strip() for h in headings]
    rank_h = [h for h in clean_h if any(k in h for k in ('ランキング','TOP','チャート','年間','シングル','オリコン'))]
    print(str(year) + "年 全見出し(" + str(len(clean_h)) + "件)")
    print("  ランキング関連: " + str(rank_h[:8]))

    # 最初の wikitable のヘッダを確認
    tables = re.findall(r'<table[^>]*wikitable[^>]*>(.*?)</table>', html, re.DOTALL)
    for i, t in enumerate(tables[:3]):
        headers_raw = re.findall(r'<th[^>]*>(.*?)</th>', t, re.DOTALL)
        headers = [re.sub(r'<[^>]+>', '', h).strip() for h in headers_raw[:5]]
        print("  テーブル" + str(i+1) + " ヘッダ: " + str(headers))
    time.sleep(2.5)
