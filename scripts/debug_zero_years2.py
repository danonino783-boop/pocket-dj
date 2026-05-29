"""ランキングなし年のセクション構造をさらに調べる"""
import sys, time
sys.path.insert(0, 'scripts')
import scrape_music_years as s

# ランキング0件の代表年（特に2000年代）
target_years = [1970, 1980, 1992, 1998, 2000, 2003, 2009, 2014, 2017, 2024]

for year in target_years:
    title = str(year) + "年の音楽"
    extract = s.fetch_extract(title)
    if not extract:
        print(str(year) + "年: ページなし"); time.sleep(2); continue
    headings = s.get_section_headings(extract)
    # ランキング関連のセクション名を探す
    rank_related = [h for h in headings if any(k in h for k in ('ランキング','TOP','チャート','シングル年間','年間','位'))]
    event_related = [h for h in headings if any(k in h for k in ('出来事','できごと','概要','動向','詳細','世界の','国内の'))]
    print(str(year) + "年 ランキング関連: " + str(rank_related[:5]))
    print(str(year) + "年 できごと関連: " + str(event_related[:5]))
    time.sleep(2)
