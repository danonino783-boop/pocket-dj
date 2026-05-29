"""1970/1980年のランキングセクション周辺のrawHTMLを確認"""
import sys, time, re
sys.path.insert(0, 'scripts')
import scrape_music_years as s

for year in [1970, 1980]:
    title = str(year) + "年の音楽"
    extract = s.fetch_extract(title)
    if not extract:
        print(str(year) + "年: ページなし"); time.sleep(2); continue

    # ランキングセクション周辺のHTMLを500文字抜き出す
    kw = "年間ランキング" if year == 1970 else "年間TOP50"
    idx = extract.find(kw)
    if idx >= 0:
        snippet = extract[idx:idx+800]
        # HTMLタグ含めて表示（tableタグの有無を確認）
        print("=== " + str(year) + "年 " + kw + " 周辺 ===")
        print(snippet[:600])
    time.sleep(2)
