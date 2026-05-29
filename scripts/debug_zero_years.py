"""取れなかった年のセクション構造を調べる"""
import sys, time
sys.path.insert(0, 'scripts')
import scrape_music_years as s

# 代表的な「両方0件」の年を調査
target_years = [1970, 2000, 2009, 2010, 2011, 2012, 2024]

for year in target_years:
    title = str(year) + "年の音楽"
    extract = s.fetch_extract(title)
    if not extract:
        print(str(year) + "年: ページなし")
        time.sleep(2)
        continue
    headings = s.get_section_headings(extract)
    print(str(year) + "年 セクション(" + str(len(headings)) + "件): " + str(headings[:8]))
    time.sleep(2)
