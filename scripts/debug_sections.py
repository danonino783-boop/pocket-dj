import sys, time, re
sys.path.insert(0, 'scripts')
import scrape_music_years as s

for year in [1996, 2006, 2016, 2021]:
    title = str(year) + "年の音楽"
    extract = s.fetch_extract(title)
    if not extract:
        print(str(year) + "年: ページなし")
        continue
    headings = s.get_section_headings(extract)
    print(str(year) + "年 セクション: " + repr(headings[:12]))
    parsed = s.parse_music_year(year, extract)
    print("  できごと" + str(len(parsed["events"])) + "件 ランキング" + str(len(parsed["ranking"])) + "件")
    if parsed["events"]:
        print("  できごと[0]: " + parsed["events"][0][:60])
    if parsed["ranking"]:
        r = parsed["ranking"][0]
        print("  1位: rank=" + str(r["rank"]) + " artist=" + r["artist"] + " title=" + r["title"])
    time.sleep(3)
