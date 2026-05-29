import sys, time
sys.path.insert(0, 'scripts')
import scrape_music_years as s

for year in [1996, 2006, 2016, 2021]:
    title = str(year) + "年の音楽"
    extract = s.fetch_extract(title)
    if not extract:
        print(str(year) + "年: ページなし"); continue
    parsed = s.parse_music_year(year, extract)
    print(str(year) + "年: できごと" + str(len(parsed["events"])) + "件 ランキング" + str(len(parsed["ranking"])) + "件")
    for e in parsed["events"][:3]:
        print("  EV: " + e[:70])
    for r in parsed["ranking"][:3]:
        print("  RK: " + str(r["rank"]) + "位 " + r["artist"] + "「" + r["title"] + "」")
    time.sleep(3)
