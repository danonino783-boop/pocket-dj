"""各年のランキングrawアイテムを確認"""
import sys, time, re
sys.path.insert(0, 'scripts')
import scrape_music_years as s

target = [1970, 1980, 1992, 1998, 2000, 2009, 2017, 2024]

for year in target:
    title = str(year) + "年の音楽"
    extract = s.fetch_extract(title)
    if not extract:
        print(str(year) + "年: ページなし"); time.sleep(2); continue
    lines = s.extract_to_lines(extract)
    in_rk = False
    count = 0
    for line in lines:
        if line.startswith("##SECTION##"):
            sec = line.replace("##SECTION##","").strip()
            rank_kw = any(k in sec for k in ("ランキング","TOP50","TOP25","TOP10","シングル上位","Hot 100"))
            excl_kw = any(k in sec.lower() for k in ("インディーズ","アルバム","アーティスト","カラオケ","ビデオ","配信"))
            was = in_rk
            in_rk = rank_kw and not excl_kw
            if was and not in_rk:
                break
            if in_rk:
                print(str(year) + "年 [" + sec + "]")
                count = 0
        elif in_rk and line.startswith("- ") and count < 3:
            print("  " + repr(line[:70]))
            count += 1
    time.sleep(2)
